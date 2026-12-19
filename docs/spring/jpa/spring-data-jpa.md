# Spring Data JPA / Hibernate – Senior Interview Q&A (with examples & diagrams)

Related: [Transactions](../transaction/spring-transaction.md) · [Question bank](../spring-senior-interview-questions.md) · [Spring proxies](../core/proxy.md)

Examples use this model:

```
 Customer 1 ──── * Order 1 ──── * OrderItem * ──── 1 Product
```

```java
@Entity @Table(name = "orders")
class Order {
    @Id @GeneratedValue(strategy = GenerationType.SEQUENCE) Long id;
    @ManyToOne(fetch = FetchType.LAZY) Customer customer;
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    List<OrderItem> items = new ArrayList<>();
    @Version Long version;
    OrderStatus status;
}
```

---

## Big picture – where Spring Data JPA sits

```
 OrderService ──► OrderRepository (interface)
                       │  Spring creates a proxy → SimpleJpaRepository + query methods
                       ▼
                  EntityManager  (JPA API)
                       │
                  Hibernate Session ── Persistence Context (1st-level cache, dirty checking)
                       │
                  JDBC ── HikariCP connection pool ── Database
```

Most senior questions are about **what Hibernate does behind your repository call** —
how many SQL statements, when, and on which connection.

---

## Q1. ⭐ What is the N+1 problem? How do you detect and fix it?

```java
List<Order> orders = orderRepo.findAll();               // 1 query
for (Order o : orders) {
    o.getItems().size();                                // +1 query PER order (lazy load)
}
```

```
 SELECT * FROM orders                                   ← 1
 SELECT * FROM order_item WHERE order_id = 1            ← N
 SELECT * FROM order_item WHERE order_id = 2
 ... (100 orders = 101 queries)
```
It also happens silently in **Jackson serialization** (returning entities from a controller) and
with **EAGER `@ManyToOne`** (Q4).

### Detect
```properties
spring.jpa.properties.hibernate.generate_statistics=true      # logs "N JDBC statements executed"
logging.level.org.hibernate.SQL=DEBUG                          # see every SQL
logging.level.org.hibernate.orm.jdbc.bind=TRACE                # bound params (Hibernate 6)
```
Production-grade: `datasource-proxy` / `p6spy`, APM (count of DB calls per request), or assert
the query count in tests (e.g. Hypersistence Utils `SQLStatementCountValidator`).

### Fix – options compared

| Fix | Code | SQL | Notes |
|---|---|---|---|
| **JOIN FETCH** | `@Query("select o from Order o join fetch o.items where o.status = :s")` | 1 query with join | Row duplication; Hibernate 6 de-duplicates parents automatically |
| **@EntityGraph** | `@EntityGraph(attributePaths = {"items", "customer"}) List<Order> findByStatus(..)` | 1 query with join | Declarative, reusable on derived queries |
| **Batch fetching** | `spring.jpa.properties.hibernate.default_batch_fetch_size=50` | 1 + N/50 queries (`WHERE order_id IN (...)`) | Global safety net, works with pagination |
| **DTO projection** | `select new com.x.OrderSummary(o.id, c.name) from Order o join o.customer c` | 1 query, only needed columns | Best for read APIs (Q6) |

### Two traps with fetch joins
```
 ✘ Pagination + collection fetch:
   findAll(Pageable) with join fetch o.items
   → HHH90003004: firstResult/maxResults specified with collection fetch; applying in memory!
     (loads ALL rows into memory, then pages)

   ✔ Fix: two queries
     1) Page<Long> ids = select o.id from Order o where ... (paged)
     2) select o from Order o join fetch o.items where o.id in :ids

 ✘ Fetching two List collections at once
   → MultipleBagFetchException (cartesian product)
   ✔ Fix: use Set, or fetch one collection per query, or batch fetching
```

---

## Q2. ⭐ What is the persistence context? Explain entity states and dirty checking.

The **persistence context** = per-transaction map of `(EntityType, id) → managed entity`.
It is the **first-level cache**.

```
                    new Order()
                        │
                        ▼
                 ┌─────────────┐   persist()   ┌─────────────┐
                 │  TRANSIENT  │──────────────►│   MANAGED   │◄─── find() / query result
                 │ (not known) │               │ (tracked)   │
                 └─────────────┘               └──┬───────┬──┘
                                     remove()     │       │  tx ends / clear() / detach()
                                          ┌───────┘       └──────┐
                                          ▼                      ▼
                                   ┌─────────────┐        ┌─────────────┐
                                   │   REMOVED   │        │  DETACHED   │── merge() ──► back to MANAGED
                                   │ (DELETE on  │        │ (not tracked│      (copy)
                                   │   flush)    │        │  anymore)   │
                                   └─────────────┘        └─────────────┘
```

### Dirty checking – no `save()` needed!
```java
@Transactional
public void ship(Long id) {
    Order o = orderRepo.findById(id).orElseThrow();   // MANAGED + snapshot taken
    o.setStatus(SHIPPED);                             // just a field change
}                                                     // flush: compare with snapshot → UPDATE
```

```
 load ─► entity + snapshot copy ─► you change fields ─► FLUSH: entity vs snapshot
                                                           differs? → UPDATE orders SET ...
```

### When is SQL flushed? (`FlushMode.AUTO`)
1. Before **commit**.
2. Before a **JPQL/HQL query** whose tables have pending changes (so the query sees them).
3. On explicit `flush()` / `saveAndFlush()`.

So `save()` usually does **not** execute an INSERT/UPDATE immediately.

### First-level cache demo
```java
@Transactional
void demo() {
    orderRepo.findById(1L);   // SELECT
    orderRepo.findById(1L);   // no SQL – served from persistence context
}
```
⚠️ Cost: every managed entity + snapshot stays in memory until the tx ends → large batch jobs
must `flush()` + `clear()` periodically (Q5). `readOnly = true` skips snapshots.

---

## Q3. `save()` vs `saveAndFlush()` vs `persist()` vs `merge()` – why does `save()` sometimes run a SELECT first?

`SimpleJpaRepository.save()`:
```java
if (entityInformation.isNew(entity)) { em.persist(entity); return entity; }
else                                 { return em.merge(entity); }
```

`isNew()` = `@Version` field is null, otherwise ID is null (for non-primitive IDs).

```
 Generated ID (null)    → isNew = true  → persist → INSERT on flush            ✔ 1 statement
 Assigned ID (UUID set) → isNew = false → merge   → SELECT by id, then INSERT  ✘ extra SELECT
```

Fixes for assigned IDs: add a `@Version` field (null = new), or implement `Persistable<ID>`:
```java
@Entity
class Payment implements Persistable<UUID> {
    @Id UUID id = UUID.randomUUID();
    @Transient boolean isNew = true;
    @PostLoad @PostPersist void markNotNew() { isNew = false; }
    public boolean isNew() { return isNew; }
}
```

| Method | Behaviour |
|---|---|
| `persist` | Makes a transient entity managed. Throws if detached. |
| `merge` | Copies state of a detached object into a managed instance; **returns the managed copy** (use the return value!) |
| `save` | persist or merge (above) |
| `saveAndFlush` | save + immediate flush – use when you need DB-generated values / constraint errors now |
| `saveAll` | loops over `save()` – not a JDBC batch by itself (Q5) |

---

## Q4. LAZY vs EAGER – why is EAGER dangerous?

**JPA defaults:** `@ManyToOne` and `@OneToOne` = **EAGER**, `@OneToMany` and `@ManyToMany` = LAZY.

```java
@ManyToOne                 // EAGER by default!
Customer customer;

orderRepo.findByStatus(NEW);   // JPQL ignores EAGER join →
// SELECT * FROM orders WHERE status='NEW'       (1)
// SELECT * FROM customer WHERE id=?             (N)  ← N+1 you never asked for
```

Rule: **make every association LAZY** and fetch what each use case needs (Q1):
```java
@ManyToOne(fetch = FetchType.LAZY)
```

How LAZY works: Hibernate gives you a **proxy** (`Customer$HibernateProxy`) or a
`PersistentBag` collection that loads on first access — which requires an open session:

```java
Order o = orderService.find(1L);   // tx closed
o.getCustomer().getName();          // ✘ LazyInitializationException: could not initialize proxy - no Session
```
Fixes: fetch in the query, map to DTO inside the transaction. Don't "fix" it with EAGER or
`hibernate.enable_lazy_load_no_trans` (opens a new connection per lazy load).

**Open Session In View** (`spring.jpa.open-in-view`, default **true**, Boot logs a warning):
keeps the session open during view/JSON rendering → hides lazy loading, causes N+1 in
serialization, holds the DB connection for the whole request. **Set `false` in microservices.**

---

## Q5. ⭐ How do you insert 1 million rows efficiently?

Naive `saveAll(list)` = 1M `INSERT`s, 1M managed entities in memory, possible OOM.

### Step 1 – enable JDBC batching
```properties
spring.jpa.properties.hibernate.jdbc.batch_size=50
spring.jpa.properties.hibernate.order_inserts=true
spring.jpa.properties.hibernate.order_updates=true
# driver-level rewrite into multi-row inserts:
# MySQL:    jdbc:mysql://...?rewriteBatchedStatements=true
# Postgres: jdbc:postgresql://...?reWriteBatchedInserts=true
```

### Step 2 – don't use IDENTITY
```
 GenerationType.IDENTITY → DB generates id on INSERT → Hibernate must execute each INSERT
                           immediately to know the id → INSERT BATCHING DISABLED ✘
 GenerationType.SEQUENCE + allocationSize=50 → Hibernate pre-fetches 50 ids per DB call ✔
```
```java
@Id
@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "order_seq")
@SequenceGenerator(name = "order_seq", sequenceName = "order_seq", allocationSize = 50)
Long id;
```

### Step 3 – keep the persistence context small
```java
@Transactional
public void importAll(List<OrderRow> rows) {
    for (int i = 0; i < rows.size(); i++) {
        em.persist(toEntity(rows.get(i)));
        if (i % 50 == 0) { em.flush(); em.clear(); }   // send batch, release memory
    }
}
```
Better still: commit in chunks (e.g. 1,000 rows per tx) so one failure doesn't roll back everything
and locks/undo logs stay small — this is exactly what **Spring Batch** chunk processing does.

### Step 4 – for really large loads, skip the ORM
| Approach | Speed |
|---|---|
| `saveAll`, no batching | 🐢 slowest |
| Hibernate batching + flush/clear | ok |
| `StatelessSession` (no persistence context) | faster |
| `JdbcTemplate.batchUpdate` / `NamedParameterJdbcTemplate` | fast |
| DB-native bulk load (Postgres `COPY`, MySQL `LOAD DATA`) | 🚀 fastest |

---

## Q6. Projections – which one and why DTOs for read APIs?

```java
// 1) Interface (closed) projection – SELECT only these columns
interface OrderView { Long getId(); OrderStatus getStatus(); String getCustomerName(); }
List<OrderView> findByStatus(OrderStatus s);

// 2) Class / record DTO
record OrderSummary(Long id, String customerName, BigDecimal total) {}
@Query("""
   select new com.shop.order.OrderSummary(o.id, c.name, sum(i.price * i.qty))
   from Order o join o.customer c join o.items i
   group by o.id, c.name""")
List<OrderSummary> summaries();

// 3) Dynamic projection – caller chooses
<T> List<T> findByCustomerId(Long id, Class<T> type);
```

| | Entity | Projection/DTO |
|---|---|---|
| Columns fetched | all | only needed |
| Persistence context / snapshots | yes (memory + dirty check) | no |
| Lazy loading surprises | yes | no |
| Use for | **writes** (load → modify → flush) | **reads** (APIs, reports) |

⚠️ *Open* interface projections (`@Value("#{target.a + target.b}")`) load the full entity — no gain.

---

## Q7. Optimistic locking with `@Version` – how do you handle the conflict?

```
 T1 read order (version=3) ─── update ... WHERE id=1 AND version=3  ✔ → version=4
 T2 read order (version=3) ─────────── update ... WHERE id=1 AND version=3 → 0 rows
                                       → ObjectOptimisticLockingFailureException
```

Retry must wrap the **whole transaction** (re-read fresh data), so put the retry *outside*:
```java
@Retryable(retryFor = ObjectOptimisticLockingFailureException.class, maxAttempts = 3,
           backoff = @Backoff(delay = 50, multiplier = 2))
public void reserveStock(Long productId, int qty) {
    stockTxService.reserve(productId, qty);    // separate bean with @Transactional
}
```
For a REST API, expose the version as an `ETag` and require `If-Match` → return `412 Precondition Failed`
on conflict so the client can re-read. Pessimistic locking (`SELECT ... FOR UPDATE`) – see
[transactions Q13](../transaction/spring-transaction.md#q13-optimistic-vs-pessimistic-locking).

---

## Q8. Second-level cache and query cache – when are they worth it?

```
 em.find(Product, 7)
    ├─ 1st-level (persistence context, per tx) ── hit? return
    ├─ 2nd-level (per SessionFactory, shared across tx – Ehcache/Caffeine/Infinispan via JCache) ── hit? return
    └─ DB
```
```java
@Entity @Cacheable
@org.hibernate.annotations.Cache(usage = CacheConcurrencyStrategy.READ_WRITE)
class Product { ... }
```
```properties
spring.jpa.properties.hibernate.cache.use_second_level_cache=true
spring.jpa.properties.hibernate.cache.region.factory_class=jcache
```

Worth it: **read-mostly reference data** (countries, product catalog) loaded by ID.
Risks:
- In a **multi-pod** deployment, a local L2 cache on each pod goes stale when another pod (or another service / a SQL script) updates the row → need a clustered cache or short TTL.
- **Query cache** is invalidated whenever *any* row of the involved tables changes → useless for write-heavy tables.
- Bulk JPQL updates bypass it.

In microservices it's often simpler to cache **DTOs at the service layer** with Spring Cache + Redis.

---

## Q9. Dynamic search with many optional filters – how?

```java
interface OrderRepository extends JpaRepository<Order, Long>, JpaSpecificationExecutor<Order> {}

class OrderSpecs {
    static Specification<Order> hasStatus(OrderStatus s) {
        return (root, q, cb) -> s == null ? null : cb.equal(root.get("status"), s);
    }
    static Specification<Order> createdAfter(Instant t) {
        return (root, q, cb) -> t == null ? null : cb.greaterThan(root.get("createdAt"), t);
    }
}

Page<Order> page = orderRepo.findAll(
    Specification.where(hasStatus(req.status())).and(createdAfter(req.from())), pageable);
```
Alternatives: **Querydsl** (type-safe, nicer API), Criteria API directly, `Example` (Query by Example)
for simple equality, or **jOOQ** for complex SQL. Avoid string-concatenated JPQL (injection risk).

---

## Q10. How should `equals()` / `hashCode()` be implemented for entities?

The problem: the ID is null before persist, and Hibernate may hand you a **proxy subclass**.
```java
Set<OrderItem> items = new HashSet<>();
items.add(item);        // hashCode computed with id = null
em.persist(item);       // id now = 42 → hashCode changes
items.contains(item);   // ✘ false – object "lost" in the set
```

Safe implementation (ID-based, stable hashCode):
```java
@Override public boolean equals(Object o) {
    if (this == o) return true;
    if (o == null || Hibernate.getClass(this) != Hibernate.getClass(o)) return false;
    return id != null && id.equals(((OrderItem) o).id);
}
@Override public int hashCode() { return getClass().hashCode(); }   // constant per class
```
Or use an immutable **natural/business key** (e.g. `isbn`, `orderNumber`) in both methods.

⚠️ Avoid Lombok `@Data` / `@EqualsAndHashCode` / `@ToString` on entities: they touch lazy
associations (LazyInitializationException, accidental N+1) and can recurse infinitely on
bidirectional relations.

---

## Q11. ⭐ How do you size the HikariCP connection pool?

Bigger is **not** better – the DB has limited CPU cores; extra connections just wait and context-switch.

Starting point (from the HikariCP / PostgreSQL guidance):
```
 pool size ≈ (DB core count × 2) + effective spindle count
```
Then the microservices constraint:
```
 pods × maximumPoolSize  ≤  DB max_connections − headroom (admin, migrations, other services)
 e.g. 10 pods × 20 = 200  →  DB must allow > 200
```

```properties
spring.datasource.hikari.maximum-pool-size=20
spring.datasource.hikari.minimum-idle=20               # fixed-size pool recommended
spring.datasource.hikari.connection-timeout=3000       # fail fast (default 30s!)
spring.datasource.hikari.max-lifetime=1740000          # < DB/firewall idle timeout
spring.datasource.hikari.leak-detection-threshold=20000
```

| Symptom | Likely cause |
|---|---|
| `Connection is not available, request timed out after 30000ms` | connections held too long: remote calls inside `@Transactional`, OSIV, slow queries, leaks, too many `REQUIRES_NEW` |
| DB CPU 100%, many active sessions | pool(s) too big / missing indexes |
| `Apparent connection leak detected` | connection borrowed but not returned (manual JDBC without close) |

Monitor `hikaricp.connections.active / pending / usage` via Micrometer.

---

## Q12. How do you manage schema changes? How do you do them with zero downtime?

- Use **Flyway** or **Liquibase** – versioned migrations in Git, run on startup or in CI/CD.
- `spring.jpa.hibernate.ddl-auto` = `validate` (or `none`) in prod – **never** `update`.

Zero-downtime = old and new app versions run **at the same time** during a rolling deploy, so every
migration must be compatible with both → **expand / contract**:

```
 Rename column  name → full_name

 Release 1 (EXPAND)   add column full_name; app writes BOTH, reads name
                      backfill full_name in batches
 Release 2 (MIGRATE)  app reads full_name, still writes both
 Release 3 (CONTRACT) app stops using name; migration drops name

 ✘ Never in one release: ALTER TABLE RENAME COLUMN → old pods crash instantly
```
Also: create indexes concurrently (`CREATE INDEX CONCURRENTLY` in Postgres), backfill large tables
in chunks, avoid long table locks.

---

## Q13. Relationship mapping pitfalls – `mappedBy`, cascade, `orphanRemoval`

### Owning side
```
 Order.items  @OneToMany(mappedBy = "order")   ← inverse side (ignored for FK writes)
 OrderItem.order  @ManyToOne @JoinColumn(order_id) ← OWNING side (writes the FK)
```
If you only do `order.getItems().add(item)` without `item.setOrder(order)`, the FK is **null**.
Keep both sides in sync with helper methods:
```java
public void addItem(OrderItem i)    { items.add(i); i.setOrder(this); }
public void removeItem(OrderItem i) { items.remove(i); i.setOrder(null); }
```

### Cascade & orphanRemoval
| Setting | Effect |
|---|---|
| `cascade = ALL` on `@OneToMany` (parent → children) | ✔ save/delete order saves/deletes items |
| `orphanRemoval = true` | ✔ `removeItem(i)` → item row DELETED (not just FK set to null) |
| `cascade = ALL / REMOVE` on **`@ManyToOne`** | ✘ deleting one item deletes the **Order** (and its other items) |
| `cascade = REMOVE` on `@ManyToMany` | ✘ deletes shared rows used by others |

### Other gotchas
- Unidirectional `@OneToMany` without `@JoinColumn` → creates a **join table** + extra statements; prefer bidirectional or `@ManyToOne` only.
- `@ManyToMany` with `List` → removing one element deletes **all** join rows and re-inserts the rest; use `Set`.
- Huge collections (e.g. `Customer.orders` with 100k rows) – don't map them; query with paging instead.

---

## Q14. `@Modifying` bulk updates – what's the catch?

```java
@Modifying(clearAutomatically = true, flushAutomatically = true)
@Query("update Order o set o.status = 'EXPIRED' where o.createdAt < :cutoff")
int expireOld(Instant cutoff);
```
Bulk JPQL goes **straight to the DB** and bypasses the persistence context:
- Managed entities in memory still show old values → `clearAutomatically = true`.
- Pending changes may not be flushed first → `flushAutomatically = true`.
- No `@Version` increment, no lifecycle callbacks / auditing (`@PreUpdate`, `@LastModifiedDate`), L2 cache region evicted.
- Needs a transaction.

---

## Q15. Pagination – `Page` vs `Slice` vs keyset (scrolling)

```
 Page<T>   → SELECT ... LIMIT 20 OFFSET 100000   + SELECT COUNT(*)   (2 queries, count is expensive)
 Slice<T>  → SELECT ... LIMIT 21 OFFSET 100000   (fetch one extra to know hasNext, no count)
 Keyset    → SELECT ... WHERE id > :lastSeenId ORDER BY id LIMIT 20   (uses index, constant speed)
```
Deep `OFFSET` makes the DB read and discard all skipped rows → page 5,000 is slow.

```java
// Spring Data 3.1+ keyset scrolling
Window<Order> first = orderRepo.findFirst20ByStatusOrderById(NEW, ScrollPosition.keyset());
Window<Order> next  = orderRepo.findFirst20ByStatusOrderById(NEW, first.positionAt(first.size() - 1));
```
Use `Page` for admin UIs needing "page X of Y", **keyset** for infinite scroll, feeds and batch exports.

---

## Q16. ⭐ Troubleshooting checklist – "this JPA endpoint is slow / broken"

```
 Slow endpoint
   ├─ How many SQL statements per request?   (statistics / APM)
   │     many similar SELECTs → N+1 (Q1) / EAGER (Q4)
   ├─ One slow query?                         EXPLAIN ANALYZE → missing index, deep OFFSET (Q15)
   ├─ Fetching full entities for a read API?  → DTO projection (Q6)
   ├─ Waiting for a connection?               → Hikari pending > 0 (Q11), long transactions
   └─ High memory / GC?                       → huge persistence context (Q5), findAll() without paging

 Data issue
   ├─ Change not saved?             entity detached / no transaction / merge() return value ignored (Q3)
   ├─ Child FK is null?             owning side not set (Q13)
   ├─ Parent deleted unexpectedly?  cascade on @ManyToOne (Q13)
   ├─ Stale data after bulk update? clearAutomatically (Q14)
   └─ LazyInitializationException?  fetch in query / DTO (Q4)
```

Logging setup for local debugging:
```properties
spring.jpa.open-in-view=false
logging.level.org.hibernate.SQL=DEBUG
logging.level.org.hibernate.orm.jdbc.bind=TRACE
spring.jpa.properties.hibernate.generate_statistics=true
logging.level.org.hibernate.stat=DEBUG
```

---

### Interview one-liner
Spring Data JPA repositories are proxies over Hibernate's `EntityManager`. Entities loaded in a
transaction are **managed** in the persistence context, so changes are flushed automatically via
dirty checking. Most production issues come from **how and when SQL is generated**: N+1 from lazy
or EAGER associations, missing batching (IDENTITY IDs), huge persistence contexts, long transactions
starving the Hikari pool, and deep OFFSET pagination. Use LAZY everywhere, fetch per use case
(fetch join / entity graph / batch size), DTO projections for reads, `@Version` for concurrency,
and Flyway with expand/contract for schema changes.
