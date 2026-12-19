# Map & Set — All Implementations, Compared

HashMap internals in full detail are in [hashmap-deep-dive.md](hashmap-deep-dive.md).
This file is the **map of the whole Map/Set family**: what each one is, how it works inside, and when to pick it.

---

## 1. Hierarchy

```
                Map<K,V>  (NOT a Collection)
                   │
     ┌─────────────┼──────────────────┬────────────────────┐
  HashMap      SortedMap         Hashtable (legacy)   ConcurrentMap
     │             │                                       │
LinkedHashMap  NavigableMap                     ConcurrentHashMap
                   │                            ConcurrentSkipListMap
                TreeMap
Others: EnumMap, WeakHashMap, IdentityHashMap

              Collection<E>
                   │
                 Set<E>
                   │
     ┌─────────────┼───────────────┐
  HashSet      SortedSet         EnumSet
     │             │
LinkedHashSet  NavigableSet
                   │
                TreeSet
Concurrent: CopyOnWriteArraySet, ConcurrentHashMap.newKeySet(), ConcurrentSkipListSet
```

**Why is `Map` not a `Collection`?** A Map stores *pairs*, so `add(E)` makes no sense for it. You get collection *views* instead: `keySet()`, `values()`, `entrySet()`.

---

## 2. Set Is Built on a Map ⭐

```java
// Inside HashSet
private transient HashMap<E, Object> map;
private static final Object PRESENT = new Object();

public boolean add(E e) { return map.put(e, PRESENT) == null; }
```

| Set | Backed by |
|---|---|
| `HashSet` | `HashMap` |
| `LinkedHashSet` | `LinkedHashMap` |
| `TreeSet` | `TreeMap` (a `NavigableMap`) |

So everything about the maps below is also true for the sets. **Set elements = map keys.**

---

## 3. Map Implementations Compared ⭐

| | HashMap | LinkedHashMap | TreeMap | Hashtable | ConcurrentHashMap |
|---|---|---|---|---|---|
| Inside | Array of buckets + linked list / red-black tree | HashMap + doubly linked list | Red-black tree | Array + linked list | Array of bins + CAS + lock per bin |
| Order | None | Insertion (or access) order | **Sorted** by key | None | None |
| get/put | O(1) average | O(1) | **O(log n)** | O(1) | O(1) |
| null key | ✅ one | ✅ one | ❌ (NPE with natural order) | ❌ | ❌ |
| null values | ✅ | ✅ | ✅ | ❌ | ❌ |
| Thread-safe | ❌ | ❌ | ❌ | ✅ (whole-table lock) | ✅ (fine-grained) |
| Key needs | `hashCode` + `equals` | same | `Comparable` or `Comparator` | same | same |
| Iterator | Fail-fast | Fail-fast | Fail-fast | Fail-fast (Enumeration isn't) | **Weakly consistent** (no CME) |

### Set implementations compared

| | HashSet | LinkedHashSet | TreeSet | EnumSet |
|---|---|---|---|---|
| Order | None | Insertion | Sorted | Enum declaration order |
| add/contains | O(1) | O(1) | O(log n) | O(1), bit vector |
| null | ✅ one | ✅ one | ❌ | ❌ |
| Duplicate check | `hashCode` + `equals` | same | **`compareTo` / `compare`** | ordinal |

---

## 4. HashMap in 60 Seconds

(Full version: [hashmap-deep-dive.md](hashmap-deep-dive.md))

1. `put(k, v)`: compute `hash = h ^ (h >>> 16)` (spreads the high bits), then index = `hash & (n - 1)`.
2. Empty bucket → put a node there. Otherwise walk the bucket: if `equals` matches → **replace the value**; else add a node at the end.
3. A bucket with **more than 8** nodes **and** a table of **at least 64** buckets → it turns into a **red-black tree** (Java 8), so the worst case goes from O(n) to O(log n). It turns back into a list at ≤ 6 nodes.
4. Default capacity **16**, load factor **0.75**. When `size > capacity × 0.75` → **resize to 2×** and move the entries.
5. Capacity is always a **power of 2**, so `hash & (n-1)` works like a fast `%`.

**Pre-size it** when you know the count: `new HashMap<>(expected / 0.75f + 1)`, or `HashMap.newHashMap(expected)` (Java 19).

**Mutable key trap:** if you change a key's fields after `put`, its hashCode changes and `get` can't find it anymore. Use immutable keys (String, records).

---

## 5. LinkedHashMap → LRU Cache ⭐

LinkedHashMap keeps a doubly linked list through the entries.
- `new LinkedHashMap<>(16, 0.75f, false)` → **insertion order** (the default)
- `new LinkedHashMap<>(16, 0.75f, true)` → **access order** (each `get` moves the entry to the end)

```java
class LruCache<K, V> extends LinkedHashMap<K, V> {
    private final int capacity;
    LruCache(int capacity) {
        super(16, 0.75f, true);              // access order
        this.capacity = capacity;
    }
    @Override
    protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
        return size() > capacity;            // drop the least recently used entry
    }
}
```
Not thread-safe. For production caches use **Caffeine**.

---

## 6. TreeMap / TreeSet (sorted, navigable)

Red-black tree (self-balancing BST), so operations are O(log n). It doesn't use `hashCode` at all.

```java
TreeMap<Integer, String> m = new TreeMap<>(Map.of(10, "a", 20, "b", 30, "c"));
m.firstKey();          // 10
m.lastEntry();         // 30=c
m.floorKey(25);        // 20   (greatest ≤ 25)
m.ceilingKey(25);      // 30   (smallest ≥ 25)
m.lowerKey(20);        // 10   (strictly <)
m.higherKey(20);       // 30   (strictly >)
m.headMap(20);         // {10=a}         (< 20)
m.tailMap(20);         // {20=b, 30=c}   (≥ 20)
m.subMap(10, 30);      // {10=a, 20=b}
m.descendingMap();     // reverse view
m.pollFirstEntry();    // remove and return the smallest
```

**Use cases:** leaderboards, time-based lookups ("price at or before time T" → `floorEntry`), range queries, consistent hashing rings, scheduling.

**Trap:** TreeSet/TreeMap use `compareTo` to decide equality. A comparator that compares only `salary` will treat two employees with the same salary as **duplicates**, and one is dropped silently.
```java
new TreeSet<>(Comparator.comparing(Emp::salary));                        // ❌ loses equal salaries
new TreeSet<>(Comparator.comparing(Emp::salary).thenComparing(Emp::id)); // ✅ tie-breaker
```

---

## 7. ConcurrentHashMap ⭐

| | Java 7 | Java 8+ |
|---|---|---|
| Locking | 16 **Segments** (each a lock) | **CAS** for an empty bin; `synchronized` on the **first node of a bin** otherwise |
| Reads | Mostly lock-free | Lock-free (volatile reads) |
| Big buckets | List | Turns into a tree like HashMap |

- **No null keys or values.** Why? With `map.get(k) == null` you couldn't tell "missing" from "value is null", and in a concurrent map you can't check `containsKey` and `get` together atomically.
- `size()` is an **estimate** while other threads are writing (uses `CounterCell`s like `LongAdder`). Use `mappingCount()` for big maps.
- Iterators are **weakly consistent**: no `ConcurrentModificationException`; they may or may not show updates made during iteration.

**Use the atomic methods. Check-then-act is a race:**
```java
// ❌ RACE: two threads can both see null and both put
if (!map.containsKey(k)) map.put(k, 1);
map.put(k, map.get(k) + 1);

// ✅ atomic
map.putIfAbsent(k, 1);
map.merge(k, 1, Integer::sum);                          // word count / counter
map.computeIfAbsent(k, key -> new ArrayList<>()).add(v); // multimap
map.compute(k, (key, old) -> old == null ? 1 : old + 1);
```
Keep the functions in `compute*` short. They run while the bin is locked, and you must **not** change the same map inside them.

### Hashtable vs synchronizedMap vs ConcurrentHashMap
| | Hashtable | `Collections.synchronizedMap` | ConcurrentHashMap |
|---|---|---|---|
| Lock | Whole table, every method | Whole map (one mutex) | Per bin + CAS |
| Reads block? | Yes | Yes | No |
| Iteration | Must lock manually | Must `synchronized(map)` manually | Safe |
| Nulls | No | Same as the wrapped map | No |
| Use today? | No (legacy) | Rarely | ✅ Yes |

---

## 8. Special-Purpose Maps

| Map | Key idea | Use |
|---|---|---|
| `EnumMap` | Array indexed by enum ordinal | Enum keys: fastest, ordered |
| `WeakHashMap` | Keys held by **weak references**; an entry disappears once the key is unreachable | Metadata caches attached to objects |
| `IdentityHashMap` | Compares keys with **`==`** and `System.identityHashCode` | Graph copying, serialization, tracking visited objects |
| `ConcurrentSkipListMap` | Concurrent **sorted** map (skip list) | Thread-safe TreeMap (order books, time-series) |
| `Properties` | `Hashtable<Object,Object>` for String config | Legacy config files |

---

## 9. Immutable / Unmodifiable Maps & Sets

```java
Map<String,Integer> m = Map.of("a", 1, "b", 2);    // up to 10 pairs
Map.ofEntries(Map.entry("a", 1), ...);              // any number
Set<String> s = Set.of("x", "y");
Map.copyOf(other);  Set.copyOf(other);

Collections.unmodifiableMap(map);                   // a read-only VIEW: changes to `map` still show through!
```
- `Map.of` / `Set.of`: **no nulls**, **no duplicate keys** (`IllegalArgumentException`), **iteration order is random** (it can change between runs), and any change → `UnsupportedOperationException`.
- Java 21 **Sequenced collections**: `LinkedHashMap`/`LinkedHashSet`/`TreeMap` get `firstEntry()`, `lastEntry()`, `reversed()`, `putFirst()`...

---

## 10. Useful Map API (Java 8+)

```java
map.getOrDefault(k, 0);
map.putIfAbsent(k, v);
map.computeIfAbsent(k, x -> new ArrayList<>()).add(item);   // group into lists
map.computeIfPresent(k, (key, v) -> v + 1);
map.merge(word, 1, Integer::sum);                           // count
map.replaceAll((k, v) -> v * 2);
map.forEach((k, v) -> System.out.println(k + "=" + v));
map.entrySet().removeIf(e -> e.getValue() == 0);

// Iterate efficiently: entrySet, not keySet + get
for (Map.Entry<String,Integer> e : map.entrySet()) { e.getKey(); e.getValue(); }

// Sort a map by value
map.entrySet().stream()
   .sorted(Map.Entry.<String,Integer>comparingByValue().reversed())
   .limit(3)
   .forEach(System.out::println);

// Group with streams
Map<String, List<Emp>> byDept = emps.stream().collect(Collectors.groupingBy(Emp::dept));
Map<String, Long> countByDept = emps.stream().collect(Collectors.groupingBy(Emp::dept, Collectors.counting()));
Map<Long, Emp> byId = emps.stream().collect(Collectors.toMap(Emp::id, e -> e));  // ⚠ IllegalStateException on duplicate keys → add a merge function
```

---

## 11. Which One Should I Use?

```
Need key → value?
 ├─ Thread-safe?           → ConcurrentHashMap  (sorted: ConcurrentSkipListMap)
 ├─ Sorted / range query?  → TreeMap
 ├─ Keep insertion order?  → LinkedHashMap      (LRU: access-order LinkedHashMap)
 ├─ Enum keys?             → EnumMap
 └─ Default                → HashMap

Need unique items?
 ├─ Sorted?                → TreeSet
 ├─ Insertion order?       → LinkedHashSet
 ├─ Enum values?           → EnumSet
 ├─ Thread-safe?           → ConcurrentHashMap.newKeySet()
 └─ Default                → HashSet
```

---

## 12. Interview Quick Answers

- **How does HashSet stop duplicates?** It's a HashMap: `add` = `map.put(e, PRESENT)`; equal keys (hashCode + equals) replace each other.
- **HashMap vs Hashtable?** HashMap: not synchronized, allows one null key and null values, faster. Hashtable: synchronized, no nulls, legacy.
- **HashMap vs TreeMap?** O(1) and no order vs O(log n) and sorted; TreeMap uses compareTo, not hashCode.
- **Why does ConcurrentHashMap not allow null?** It can't tell "missing" from "null" when other threads write at the same time.
- **Why is the load factor 0.75?** A good balance between memory use and collisions.
- **Why treeify at 8?** With a good hash, 8 nodes in one bucket almost never happens (Poisson probability ~0.00000006), so it only kicks in for bad hashes or attacks.
- **Can a HashMap key be mutable?** Technically yes, but if its hashCode changes after insert, the entry is lost. Use immutable keys.
- **fail-fast vs fail-safe?** Fail-fast (HashMap): throws CME on a change during iteration. Fail-safe / weakly consistent (ConcurrentHashMap, CopyOnWrite*): works on a snapshot or live view with no exception.
- **How to make a thread-safe Set?** `ConcurrentHashMap.newKeySet()`, or `CopyOnWriteArraySet` for small sets that are read a lot.
- **Order of `Map.of` iteration?** Not defined and randomized per JVM run. Don't depend on it.
