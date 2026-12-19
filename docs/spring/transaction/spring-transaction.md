# Spring Transactions – Interview Questions (with examples & diagrams)

Related: [Spring proxies](../core/proxy.md) · [Outbox pattern](../../microservices/concepts/outbox-pattern.md) · [Saga orchestration](../../microservices/concepts/saga-orchestration.md)

---

## Q1. What is a transaction? What is ACID?

A transaction is a group of DB operations that succeed **all together** or fail **all together**.

| Letter | Meaning      | Example (money transfer A → B)                          |
|--------|--------------|---------------------------------------------------------|
| A      | Atomicity    | Debit A and credit B both happen, or neither            |
| C      | Consistency  | Total money before = total money after; constraints hold |
| I      | Isolation    | Another transaction never sees "A debited, B not credited yet" |
| D      | Durability   | Once committed, survives a crash                        |

---

## Q2. How does `@Transactional` work internally?

Spring wraps your bean in a **proxy** (JDK dynamic proxy or CGLIB). The proxy's
`TransactionInterceptor` starts/commits/rolls back around your method.

```
  Controller
      │ orderService.placeOrder()
      ▼
 ┌──────────────────────────── Proxy (OrderService$$SpringCGLIB) ───────────────────────────┐
 │ TransactionInterceptor                                                                    │
 │   1. txManager.getTransaction(def)   → get Connection from pool, setAutoCommit(false)     │
 │                                        bind Connection to current THREAD (ThreadLocal)    │
 │   2. call real method ──────────────────────────────┐                                     │
 │                                                     ▼                                     │
 │                                  ┌─────────── Real OrderService ───────────┐              │
 │                                  │ orderRepo.save(..)   ─┐ all repositories │              │
 │                                  │ stockRepo.update(..) ─┘ reuse the SAME   │              │
 │                                  │                         thread-bound conn│              │
 │                                  └──────────────────────────────────────────┘             │
 │   3a. returned normally            → commit()                                             │
 │   3b. RuntimeException / Error     → rollback()                                           │
 │   4. unbind + return Connection to pool                                                   │
 └───────────────────────────────────────────────────────────────────────────────────────────┘
```

Key pieces:
- `@EnableTransactionManagement` (auto-enabled by Spring Boot)
- `PlatformTransactionManager` → `JpaTransactionManager` / `DataSourceTransactionManager` / `KafkaTransactionManager`
- `TransactionSynchronizationManager` → holds the connection in a **ThreadLocal**

Consequences of this design (frequent interview follow-ups): Q6, Q7, Q14.

---

## Q3. What are propagation types?

Propagation = "what to do if a transaction **already exists** when this method is called".

| Propagation       | Existing tx?  → behaviour                         | No tx? → behaviour |
|-------------------|---------------------------------------------------|--------------------|
| **REQUIRED** (default) | join it                                      | create new         |
| **REQUIRES_NEW**  | suspend it, create a brand-new independent tx     | create new         |
| NESTED            | savepoint inside existing tx (JDBC only)          | create new         |
| SUPPORTS          | join it                                           | run without tx     |
| NOT_SUPPORTED     | suspend it, run without tx                        | run without tx     |
| MANDATORY         | join it                                           | **throw exception**|
| NEVER             | **throw exception**                               | run without tx     |

### REQUIRED vs REQUIRES_NEW – the classic audit-log example

Requirement: *"Even if the order fails, the audit record must be saved."*

```java
@Service
class OrderService {
    @Transactional
    public void placeOrder(Order o) {
        orderRepo.save(o);
        auditService.log("ORDER_ATTEMPT " + o.getId());   // different bean → goes through proxy
        paymentService.charge(o);                          // throws PaymentFailedException
    }
}

@Service
class AuditService {
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void log(String msg) { auditRepo.save(new Audit(msg)); }
}
```

```
REQUIRED (default) on log()                 REQUIRES_NEW on log()
───────────────────────────                 ─────────────────────────────
Tx-1 ┌ save order                           Tx-1 ┌ save order
     │ save audit   (joined Tx-1)                │   ── Tx-1 suspended ──
     │ charge ✘                                  │   Tx-2 ┌ save audit
     └ ROLLBACK → order ✘, audit ✘               │        └ COMMIT ✔  (independent)
                                                 │   ── Tx-1 resumed ──
                                                 │ charge ✘
                                                 └ ROLLBACK → order ✘, audit ✔ kept
```

⚠️ REQUIRES_NEW takes a **second DB connection** while the first is held. Heavy use under load can
exhaust the pool (deadlock waiting for connections).

---

## Q4. What are isolation levels? Which problems do they prevent?

| Anomaly             | What happens                                                         |
|---------------------|----------------------------------------------------------------------|
| Dirty read          | Read another tx's **uncommitted** data (which may roll back)         |
| Non-repeatable read | Read same row twice → different value (someone updated + committed)  |
| Phantom read        | Run same query twice → **new rows** appear (someone inserted)        |

| Isolation          | Dirty | Non-repeatable | Phantom | Note                              |
|--------------------|:-----:|:--------------:|:-------:|-----------------------------------|
| READ_UNCOMMITTED   |  ✘    |      ✘         |   ✘     | almost never used                 |
| READ_COMMITTED     |  ✔    |      ✘         |   ✘     | default: PostgreSQL, Oracle, SQL Server |
| REPEATABLE_READ    |  ✔    |      ✔         |  ✘ *    | default: MySQL InnoDB (*InnoDB also blocks most phantoms) |
| SERIALIZABLE       |  ✔    |      ✔         |   ✔     | safest, slowest                   |

(✔ = prevented)

```java
@Transactional(isolation = Isolation.REPEATABLE_READ)
public Report generateMonthlyReport() { ... }
```
`Isolation.DEFAULT` = use the database's default.

---

## Q5. When does Spring roll back? Why didn't my checked exception roll back?

**Default rule:** rollback on `RuntimeException` and `Error`. **Commit** on checked exceptions!

```java
@Transactional
public void transfer(...) throws InsufficientFundsException {   // checked exception
    accountRepo.debit(a, amt);
    if (balance < 0) throw new InsufficientFundsException();      // ✘ debit is COMMITTED!
}
```

Fix:
```java
@Transactional(rollbackFor = Exception.class)          // roll back on any exception
@Transactional(noRollbackFor = EmailFailedException.class)  // keep data even if this happens
```

Also: if you **catch** the exception inside the method, the proxy never sees it → commit.
To roll back without throwing:
```java
TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
```

---

## Q6. Why doesn't `@Transactional` work when I call the method from the same class? (Self-invocation)

```java
@Service
class OrderService {
    public void process(List<Order> orders) {
        for (Order o : orders) saveOne(o);     // this.saveOne() → bypasses the proxy ✘
    }

    @Transactional(propagation = REQUIRES_NEW)
    public void saveOne(Order o) { ... }        // annotation IGNORED
}
```

```
 caller ──► [ Proxy ] ──► process()  ──this.saveOne()──► saveOne()
              ▲                                │
              └── interceptor only runs here   └── direct call, no proxy, no tx
```

Fixes (best first):
1. Move `saveOne()` into **another bean** (e.g. `OrderWriter`) and inject it.
2. Use `TransactionTemplate` programmatically (Q10).
3. Inject self (`@Lazy @Autowired OrderService self; self.saveOne(o)`) – works, but a code smell.

---

## Q7. Does `@Transactional` work on private / final / static methods?

**No.** The proxy can only intercept methods it can override/call externally.
- `private`, `static`, `final` → silently ignored (no error!)
- Spring 6+: works on `public`, `protected` and package-private with CGLIB proxies; keep it `public` to be safe.

---

## Q8. What does `readOnly = true` do?

```java
@Transactional(readOnly = true)
public List<OrderDto> findAll() { ... }
```
- Hibernate sets `FlushMode.MANUAL` → **no dirty checking** → no snapshots, faster, less memory.
- JDBC `Connection.setReadOnly(true)` → driver/DB may optimize; can route to a **read replica**
  (with `AbstractRoutingDataSource` / `LazyConnectionDataSourceProxy`).
- It is a **hint**, not a security guarantee – some DBs still allow writes.

Common pattern: `@Transactional(readOnly = true)` on the class, `@Transactional` on write methods.

---

## Q9. What is `UnexpectedRollbackException: Transaction silently rolled back because it has been marked as rollback-only`?

```java
@Transactional
public void placeOrder(Order o) {
    orderRepo.save(o);
    try {
        couponService.apply(o);        // @Transactional (REQUIRED) → joins same tx, throws
    } catch (Exception e) {
        log.warn("coupon failed, continue");   // we "handled" it...
    }
}                                       // ✘ commit attempt → UnexpectedRollbackException
```

```
 Tx-1 ─ placeOrder ──┬── couponService.apply() (joined Tx-1)
                     │      throws RuntimeException
                     │      → interceptor marks Tx-1 ROLLBACK-ONLY  ◄── the damage is done
                     └── caught in outer method
 outer tries commit → Tx-1 is rollback-only → rollback + UnexpectedRollbackException
```

Fix: give the inner call its own transaction (`REQUIRES_NEW` or `NESTED`), or
`noRollbackFor = CouponException.class` on the inner method, or don't make the inner method transactional.

---

## Q10. Declarative vs programmatic transactions?

| Declarative (`@Transactional`)       | Programmatic (`TransactionTemplate`)               |
|--------------------------------------|----------------------------------------------------|
| Clean, annotation-based              | Explicit control, fine-grained boundaries          |
| Whole method is the tx               | Only a block is the tx                             |
| Proxy pitfalls (Q6, Q7)              | No proxy pitfalls                                  |

```java
@Service
class ImportService {
    private final TransactionTemplate tx;

    public void importFile(List<Row> rows) {
        List<Data> parsed = parse(rows);            // slow, no DB connection held
        tx.executeWithoutResult(status -> {
            repo.saveAll(parsed);                   // only this part is transactional
            if (invalid) status.setRollbackOnly();
        });
        notifyDownstream();                          // after commit, outside tx
    }
}
```

---

## Q11. Why should you NOT call remote services (HTTP / Kafka) inside a transaction?

```
 @Transactional placeOrder()
   ├─ save order                     ← DB connection held from here...
   ├─ restClient.call(payment) 3s    ← connection idle but LOCKED for 3s
   ├─ kafka.send(OrderCreated)       ← sent... but what if commit fails next?
   └─ commit                         ← ...to here
```

Problems:
1. **Connection pool exhaustion** – slow remote call × many requests = Hikari pool empty.
2. **Dual-write inconsistency** – Kafka message sent, then DB rollback → consumers see an order that doesn't exist (or vice versa).

Fixes:
- Keep the transaction short: do remote calls **before** or **after** it (Q10).
- Publish events only **after commit** – `@TransactionalEventListener` (Q12).
- For guaranteed delivery use the **Outbox pattern** – see [outbox-pattern.md](../../microservices/concepts/outbox-pattern.md).

---

## Q12. What is `@TransactionalEventListener`?

Runs a listener at a specific transaction phase – default `AFTER_COMMIT`.

```java
@Transactional
public void placeOrder(Order o) {
    orderRepo.save(o);
    publisher.publishEvent(new OrderCreatedEvent(o.getId()));   // queued, not delivered yet
}

@Component
class OrderEvents {
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCreated(OrderCreatedEvent e) {
        emailService.sendConfirmation(e.orderId());   // only if order really committed
    }
}
```
Phases: `BEFORE_COMMIT`, `AFTER_COMMIT`, `AFTER_ROLLBACK`, `AFTER_COMPLETION`.
⚠️ In `AFTER_COMMIT` the tx is finished – DB writes there need `REQUIRES_NEW`.
⚠️ If the app crashes right after commit, the event is lost → use Outbox when it must not be lost.

---

## Q13. Optimistic vs pessimistic locking?

Problem – **lost update**: two users read stock=10, both buy 1, both write 9 (should be 8).

**Optimistic** (assume conflicts are rare – best for most web apps):
```java
@Entity
class Product {
    @Id Long id;
    int stock;
    @Version Long version;     // UPDATE ... SET stock=?, version=6 WHERE id=? AND version=5
}
```
```
 T1 read (v5) ───────────── update WHERE version=5 ✔ → v6
 T2 read (v5) ──────────────────────── update WHERE version=5 → 0 rows
                                       → ObjectOptimisticLockingFailureException → retry
```

**Pessimistic** (lock the row – for hot rows with frequent conflicts):
```java
@Lock(LockModeType.PESSIMISTIC_WRITE)            // SELECT ... FOR UPDATE
@Query("select p from Product p where p.id = :id")
Optional<Product> findForUpdate(Long id);
```
Must be called inside a transaction; other writers wait until commit.

---

## Q14. Does the transaction propagate to `@Async` methods or new threads?

**No.** The transaction is bound to the **ThreadLocal** of the calling thread.

```
 Thread-1 (Tx-1) ── placeOrder() ── @Async sendInvoice() ──► Thread-2 (NO tx / its own tx)
```
- The async method can't see uncommitted data of Tx-1 (it may run before Tx-1 commits!).
- Combine with `@TransactionalEventListener(AFTER_COMMIT)` + `@Async` to start async work only after commit.
- Same applies to `CompletableFuture.supplyAsync`, parallel streams, and reactive code
  (WebFlux uses `ReactiveTransactionManager` + Reactor context instead of ThreadLocal).

---

## Q15. What is `LazyInitializationException`? How is it related to transactions?

```java
Order o = orderService.findById(1);   // tx (and Hibernate session) closed on return
o.getItems().size();                  // ✘ LazyInitializationException: no Session
```
Fixes:
- Fetch what you need inside the transaction: `JOIN FETCH` / `@EntityGraph`.
- Map to a DTO inside the `@Transactional(readOnly = true)` service method.
- `spring.jpa.open-in-view` (default **true**, logs a warning) keeps the session open until the
  view renders – hides the problem and holds connections longer. Set it to **false** in microservices.

---

## Q16. How do you handle transactions across multiple microservices?

A local `@Transactional` covers **one database**. Across services there is no shared transaction.

| Approach               | How                                                  | Use?                         |
|------------------------|------------------------------------------------------|------------------------------|
| 2PC / XA (JTA)         | Coordinator: prepare all → commit all                | Rarely – blocking, slow, poor support in Kafka/NoSQL |
| **Saga**               | Sequence of local txs + **compensating** actions     | ✔ standard choice            |
| **Outbox**             | Save business row + event row in the SAME local tx; relay publishes later | ✔ reliable events |

```
 Saga (orchestration) – place order
 Order-svc        Payment-svc        Inventory-svc
 [create PENDING]─►[charge ✔]───────►[reserve ✘ out of stock]
        ▲               │ compensate: refund
        └───────────────┴── mark order CANCELLED
```
Details: [saga-orchestration.md](../../microservices/concepts/saga-orchestration.md),
[outbox-pattern.md](../../microservices/concepts/outbox-pattern.md).

---

## Q17. Multiple data sources – which transaction manager is used?

With two DBs you get two `PlatformTransactionManager` beans; mark one `@Primary` and name the other:

```java
@Transactional("reportingTxManager")
public void buildReport() { ... }
```
A single `@Transactional` does **not** make two databases atomic. Need both atomic → XA/JTA
(Atomikos/Narayana) or redesign with Saga/Outbox. (`ChainedTransactionManager` is deprecated –
it is "best effort", not atomic.)

---

## Q18. How do transactions behave in tests?

```java
@DataJpaTest            // or @SpringBootTest + @Transactional
class OrderRepoTest {
    @Test void saves() { repo.save(order); ... }   // rolled back automatically after each test
}
```
- `@Commit` / `@Rollback(false)` to keep data.
- ⚠️ `@SpringBootTest(webEnvironment = RANDOM_PORT)` + HTTP call: the server runs on another
  thread → the test's transaction does **not** cover it, so data is **not** rolled back.
- Test's open transaction can hide `LazyInitializationException` and flush issues – call
  `entityManager.flush()` / `clear()` to test realistically.

---

## Q19. Where should `@Transactional` go – controller, service or repository?

- **Service layer** – a business use case = one transaction (e.g. "place order" touches 3 repos).
- Not on controllers (mixes HTTP with tx, longer connection hold).
- Spring Data repository methods are already transactional (`readOnly = true` for reads, `@Transactional` for `save/delete`).
- Prefer `org.springframework.transaction.annotation.Transactional` (supports propagation/isolation/readOnly/rollbackFor) over `jakarta.transaction.Transactional`.

---

## Q20. Quick troubleshooting – "my transaction is not working"

```
 Data not rolled back / not saved?
   ├─ Called from the same class?             → self-invocation (Q6)
   ├─ Method private/final/static?            → not proxied (Q7)
   ├─ Bean not a Spring bean (created with new)? → no proxy
   ├─ Checked exception thrown?               → commits by default (Q5)
   ├─ Exception caught inside the method?     → proxy never sees it (Q5)
   ├─ Work done in @Async / another thread?   → different tx (Q14)
   ├─ Wrong transaction manager (2 DBs)?      → specify name (Q17)
   └─ MySQL MyISAM table?                     → engine has no transactions
```

Turn on logs to see begin/commit/rollback:
```properties
logging.level.org.springframework.transaction=DEBUG
logging.level.org.springframework.orm.jpa.JpaTransactionManager=DEBUG
```
```
Creating new transaction with name [com.example.OrderService.placeOrder]: PROPAGATION_REQUIRED,ISOLATION_DEFAULT
Participating in existing transaction
Suspending current transaction, creating new transaction with name [...AuditService.log]
Initiating transaction rollback
```

---

### Interview one-liner
`@Transactional` works through a proxy that gets a connection, binds it to the current thread,
runs your method, and commits or rolls back (rollback on unchecked exceptions by default).
Because it's a proxy + ThreadLocal, it does not apply to self-invocation, private methods or other
threads. Propagation defines how nested calls share transactions, isolation defines what concurrent
transactions can see, and across microservices you replace distributed transactions with Saga + Outbox.
