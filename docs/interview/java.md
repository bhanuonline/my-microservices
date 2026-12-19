# Java Interview Notes

## Index

### [1. Collections — HashMap Internals](#section-1-collections--hashmap-internals)
- [Q1: Why does HashMap allow null, but ConcurrentHashMap doesn't?](#q1-why-does-hashmap-allow-null-but-concurrenthashmap-doesnt)
- [Q2: How HashMap Works Internally in Java? (with role of `equals()` and `hashCode()`)](#q2-how-hashmap-works-internally-in-java-with-role-of-equals-and-hashcode)
- [Q3: Why does HashMap convert a bucket from linked list to red-black tree at 8 entries? (treeification)](#q3-why-does-hashmap-convert-a-bucket-from-linked-list-to-red-black-tree-at-8-entries-treeification)
- [Q4: Why is HashMap's default capacity 16 and load factor 0.75?](#q4-why-is-hashmaps-default-capacity-16-and-load-factor-075)
- [Q5: Why does HashMap resize at `capacity * loadFactor` instead of when it's full?](#q5-why-does-hashmap-resize-at-capacity--loadfactor-instead-of-when-its-full)
- [Q6: Why does HashMap require capacity to be a power of 2?](#q6-why-does-hashmap-require-capacity-to-be-a-power-of-2)
- [Q7: Why does HashMap rehash the hashcode using `(h = key.hashCode()) ^ (h >>> 16)`?](#q7-why-does-hashmap-rehash-the-hashcode-using-h--keyhashcode--h--16)

### [2. Collections — Iterators, Contracts & Usage](#section-2-collections--iterators-contracts--usage)
- [Q8: Why is `Iterator.remove()` allowed but `Collection.remove()` during iteration is not?](#q8-why-is-iteratorremove-allowed-but-collectionremove-during-iteration-is-not)
- [Q9: Why does `equals()` require `hashCode()` to be overridden, but the compiler doesn't enforce it?](#q9-why-does-equals-require-hashcode-to-be-overridden-but-the-compiler-doesnt-enforce-it)
- [Q10: How many different ways to use HashMap, and why is it so useful in coding & data structures?](#q10-how-many-different-ways-to-use-hashmap-and-why-is-it-so-useful-in-coding--data-structures)

### [3. Core Java — String & Wrapper Classes](#section-3-core-java--string--wrapper-classes)
- [Q11: Why does `String` have to be immutable — what breaks if it isn't?](#q11-why-does-string-have-to-be-immutable--what-breaks-if-it-isnt)
- [Q12: Why is `Integer` cached from -128 to 127 but not beyond?](#q12-why-is-integer-cached-from--128-to-127-but-not-beyond)

### [4. Multithreading & Concurrency](#section-4-multithreading--concurrency)
- [Q13: Why is `volatile` not enough for `count++` but works for a flag?](#q13-why-is-volatile-not-enough-for-count-but-works-for-a-flag)
- [Q14: Why does Java 7's HashMap have an infinite-loop bug under concurrent resizing, but Java 8 doesn't?](#q14-why-does-java-7s-hashmap-have-an-infinite-loop-bug-under-concurrent-resizing-but-java-8-doesnt)
- [Q15: Why does `synchronized` need happens-before, and why isn't `volatile` sufficient for mutual exclusion?](#q15-why-does-synchronized-need-happens-before-and-why-isnt-volatile-sufficient-for-mutual-exclusion)
- [Q16: What is `CompletableFuture`, and how is it different from `Future`?](#q16-what-is-completablefuture-and-how-is-it-different-from-future)
- [Q17: `thenApply` vs `thenCompose` vs `thenCombine` (and `thenAccept` / `thenRun`)](#q17-thenapply-vs-thencompose-vs-thencombine-and-thenaccept--thenrun)
- [Q18: How do you run many tasks in parallel and wait for all (or the first) of them? (`allOf` / `anyOf`)](#q18-how-do-you-run-many-tasks-in-parallel-and-wait-for-all-or-the-first-of-them-allof--anyof)
- [Q19: How does exception handling work in `CompletableFuture`? (`exceptionally`, `handle`, `whenComplete`)](#q19-how-does-exception-handling-work-in-completablefuture-exceptionally-handle-whencomplete)
- [Q20: Which thread pool does `CompletableFuture` use, and how do you handle timeouts?](#q20-which-thread-pool-does-completablefuture-use-and-how-do-you-handle-timeouts)

### [5. Java Memory Model (JMM) & CPU-Level Concurrency](#section-5-java-memory-model-jmm--cpu-level-concurrency)
- [Q21: Explain the Java Memory Model (JMM) — what does "happens-before" actually guarantee at the CPU level?](#q21-explain-the-java-memory-model-jmm--what-does-happens-before-actually-guarantee-at-the-cpu-level)
- [Q22: Why does `final` field initialization have special JMM guarantees?](#q22-why-does-final-field-initialization-have-special-jmm-guarantees)
- [Q23: What is false sharing and how does `@Contended` fix it?](#q23-what-is-false-sharing-and-how-does-contended-fix-it)

### [6. JVM Internals — Class Loading, Memory Areas, JIT](#section-6-jvm-internals--class-loading-memory-areas-jit)
- [Q24: What happens step-by-step when JVM loads a class?](#q24-what-happens-step-by-step-when-jvm-loads-a-class)
- [Q25: Explain the difference between Heap, Stack, Metaspace, PermGen, and Code Cache](#q25-explain-the-difference-between-heap-stack-metaspace-permgen-and-code-cache)
- [Q26: Why did Java 8 replace PermGen with Metaspace?](#q26-why-did-java-8-replace-permgen-with-metaspace)
- [Q27: How does the JIT compiler decide when to compile a method?](#q27-how-does-the-jit-compiler-decide-when-to-compile-a-method)
- [Q28: What is escape analysis and how does it enable stack allocation of objects?](#q28-what-is-escape-analysis-and-how-does-it-enable-stack-allocation-of-objects)

### [7. Garbage Collection & Memory Troubleshooting](#section-7-garbage-collection--memory-troubleshooting)
- [Q29: Compare Serial, Parallel, CMS, G1, ZGC, Shenandoah — when would you choose each?](#q29-compare-serial-parallel-cms-g1-zgc-shenandoah--when-would-you-choose-each)
- [Q30: What is the generational hypothesis and why does it work?](#q30-what-is-the-generational-hypothesis-and-why-does-it-work)
- [Q31: Walk through a minor GC and a major GC step-by-step](#q31-walk-through-a-minor-gc-and-a-major-gc-step-by-step)
- [Q32: What are GC roots?](#q32-what-are-gc-roots)
- [Q33: How does G1's Remembered Set (RSet) enable region-based collection?](#q33-how-does-g1s-remembered-set-rset-enable-region-based-collection)
- [Q34: SoftReference vs WeakReference vs PhantomReference — with real use cases](#q34-softreference-vs-weakreference-vs-phantomreference--with-real-use-cases)
- [Q35: How would you diagnose a memory leak in a production JVM?](#q35-how-would-you-diagnose-a-memory-leak-in-a-production-jvm)
- [Q36: What is a "stop-the-world" pause and how do concurrent GCs minimize it?](#q36-what-is-a-stop-the-world-pause-and-how-do-concurrent-gcs-minimize-it)

### [8. Streams & Functional Programming](#section-8-streams--functional-programming)
- [Q37: What is a Stream? Intermediate vs terminal operations, and why are streams lazy?](#q37-what-is-a-stream-intermediate-vs-terminal-operations-and-why-are-streams-lazy)
- [Q38: How does a stream pipeline execute internally? (vertical vs horizontal processing)](#q38-how-does-a-stream-pipeline-execute-internally-vertical-vs-horizontal-processing)
- [Q39: What is the difference between `map` and `flatMap`?](#q39-what-is-the-difference-between-map-and-flatmap)
- [Q40: Explain the important `Collectors`: `groupingBy`, `partitioningBy`, `toMap`, `joining`](#q40-explain-the-important-collectors-groupingby-partitioningby-tomap-joining)
- [Q41: What is the difference between `stream()` and `parallelStream()`?](#q41-what-is-the-difference-between-stream-and-parallelstream)
- [Q42: How do parallel streams work internally?](#q42-how-do-parallel-streams-work-internally)
- [Q43: When should you use parallel streams, and what are the common mistakes?](#q43-when-should-you-use-parallel-streams-and-what-are-the-common-mistakes)
- [Q44: Why can't a stream be reused? How is a Stream different from a Collection?](#q44-why-cant-a-stream-be-reused-how-is-a-stream-different-from-a-collection)
- [Q45: What is `Optional`, and how should (and shouldn't) you use it?](#q45-what-is-optional-and-how-should-and-shouldnt-you-use-it)
- [Q46: What are functional interfaces, lambdas, and method references?](#q46-what-are-functional-interfaces-lambdas-and-method-references)
- [Q47: `reduce` vs `collect`, and stateless vs stateful operations](#q47-reduce-vs-collect-and-stateless-vs-stateful-operations)
- [Q48: Common stream coding questions (practice set)](#q48-common-stream-coding-questions-practice-set)

---

# Section 1: Collections — HashMap Internals

## Q1: Why does HashMap allow null, but ConcurrentHashMap doesn't?

### Short answer
`HashMap` is single-threaded by design, so `null` is unambiguous. `ConcurrentHashMap` is built for concurrent use, where `null` creates an **ambiguity that cannot be resolved safely** without locking — so Doug Lea (the author) banned it.

### The core problem: the "ambiguity"

Consider this code:
```java
V value = map.get(key);
if (value == null) {
    // What does this mean?
    // (a) The key is not in the map, OR
    // (b) The key IS in the map, but its value is null
}
```

#### In `HashMap` (single-threaded)
You can disambiguate with a follow-up call:
```java
if (map.containsKey(key)) {
    // it's case (b) — key exists, value is null
} else {
    // it's case (a) — key missing
}
```
This works because **nothing else can modify the map between the two calls**.

#### In `ConcurrentHashMap` (multi-threaded)
The same pattern is **broken**:
```java
V value = map.get(key);        // returns null
if (map.containsKey(key)) {    // another thread inserted/removed between these lines!
    ...
}
```
Between `get` and `containsKey`, another thread could `put` or `remove` the key. So you can never trust the answer. **The ambiguity is fundamentally unresolvable without external locking** — which defeats the purpose of a concurrent map.

### Why null keys are also banned
Same reasoning applies to keys. In a concurrent structure, hashing and equality checks on `null` complicate the internal CAS (compare-and-swap) operations that make `ConcurrentHashMap` lock-free. Doug Lea's rule: **no nulls, anywhere.**

### What happens if you try?
```java
ConcurrentHashMap<String, String> map = new ConcurrentHashMap<>();
map.put("key", null);   // throws NullPointerException
map.put(null, "value"); // throws NullPointerException
```

### Interview-worthy nuance
- This is a **deliberate API contract**, not a technical limitation. Doug Lea explicitly said he considers allowing null in `HashMap` a **mistake** (see his email on the concurrency-interest mailing list).
- `Hashtable` (the older synchronized map) also disallows nulls — for the same reason.
- Modern replacement pattern: use a sentinel object, or `Optional`, or just don't store nulls.

---

## Q2: How HashMap Works Internally in Java? (with role of `equals()` and `hashCode()`)

### 1. The Big Picture

`HashMap` is an **array of buckets**, where each bucket is a **linked list** (or red-black tree if it grows large). Each entry is a `Node` holding `(hash, key, value, next)`.

```
HashMap internal structure (default capacity = 16):

  index    table[]
  ─────    ──────────
   [0]  →  null
   [1]  →  Node(hash, "apple", 100) → null
   [2]  →  null
   [3]  →  Node(hash, "banana", 200) → Node(hash, "grape", 300) → null
   [4]  →  null
   [5]  →  Node(hash, "kiwi", 400) → null
   [6]  →  null
   [7]  →  null
   ...
   [15] →  null
```

- Each row of the array is called a **bucket**.
- A bucket can be empty (`null`), hold one node, or hold a chain of nodes (collision).

---

### 2. The Node Structure

```java
static class Node<K,V> {
    final int hash;      // cached hash of the key
    final K key;
    V value;
    Node<K,V> next;      // pointer to next node in the same bucket
}
```

Key insight: **the hash is cached inside the node**. This avoids recomputing `hashCode()` every time we compare during collision walks.

---

### 3. The `put(key, value)` Flow — Step by Step

Let's trace `map.put("apple", 100)`:

```
Step 1: Compute the hash
────────────────────────
  raw = "apple".hashCode()       →  93029210   (some int)
  hash = raw ^ (raw >>> 16)      →  93044951   (spreader — see Q7)

Step 2: Find the bucket index
─────────────────────────────
  index = hash & (table.length - 1)   // capacity = 16, so & 15
        = 93044951 & 15
        = 7

Step 3: Look at bucket[7]
─────────────────────────
  Case A: bucket is empty
     → create new Node, place at bucket[7]. Done.

  Case B: bucket has entries (collision!)
     → walk the linked list:
         for each existing node in the bucket:
           if (existingNode.hash == newHash
               && (existingNode.key == newKey
                   || existingNode.key.equals(newKey))) {
             // KEY ALREADY EXISTS — update value
             existingNode.value = newValue;
             return oldValue;
           }
     → if we reach the end without a match:
         append new Node to the tail. Done.

Step 4: Check size vs threshold
───────────────────────────────
  if (++size > threshold) resize();   // threshold = capacity * loadFactor
```

#### Visual: putting three keys where two collide

```
map.put("apple", 100);
  hash("apple") = 93044951  →  93044951 & 15 = 7

  table:
  [7] → ("apple", 100) → null


map.put("banana", 200);
  hash("banana") = 87921134  →  87921134 & 15 = 14

  table:
  [7]  → ("apple", 100) → null
  [14] → ("banana", 200) → null


map.put("grape", 300);
  hash("grape") = 98547207  →  98547207 & 15 = 7   ← COLLISION with "apple"

  table:
  [7]  → ("apple", 100) → ("grape", 300) → null
  [14] → ("banana", 200) → null
```

---

### 4. The `get(key)` Flow — Step by Step

Let's trace `map.get("grape")`:

```
Step 1: Compute the hash (same as put)
──────────────────────────────────────
  hash = 98547207  (with spreader applied)

Step 2: Find the bucket index
─────────────────────────────
  index = hash & 15 = 7

Step 3: Walk bucket[7]
──────────────────────
  bucket[7] → ("apple", 100) → ("grape", 300) → null

  Node 1: ("apple", 100)
    - hash matches?  Compare cached hash of "apple" vs hash of "grape"
    - Different hashes → skip. Move to next.

  Node 2: ("grape", 300)
    - hash matches? YES.
    - keys equal? "grape".equals("grape") → true
    - RETURN 300.
```

**Critical**: `get()` uses **both** `hashCode()` AND `equals()`:
- `hashCode()` finds the **right bucket**.
- `equals()` finds the **right entry within the bucket**.

---

### 5. Role of `hashCode()` — "Which bucket?"

`hashCode()` is a **fast, coarse locator**. Its ONLY job:
> Given a key, tell me which bucket it goes into.

```
hashCode()  ──►  bucket index
    │
    └── If two keys have the SAME hashCode, they go into the SAME bucket (collision).
        This is OK — HashMap handles it via linked-list chaining.

    └── If two keys have DIFFERENT hashCodes, they MIGHT still land in the same
        bucket (because `hash & (n-1)` only uses low bits). Rare with good hashing.
```

#### Why hashCode() must be fast
Every `put`, `get`, `remove`, `containsKey` calls it. If `hashCode()` is slow, `HashMap` is slow.

#### Why hashCode() must be consistent
If the hashCode changes after a key is inserted, the map **loses the entry**:

```
Bad example — mutable key:

  StringBuilder key = new StringBuilder("abc");
  map.put(key, 1);
  // key.hashCode() at insert time = X → placed in bucket[X & 15]

  key.append("d");   // key is now "abcd"
  // key.hashCode() is now Y → map.get(key) looks in bucket[Y & 15]

  map.get(key);   // returns null! Entry is in the wrong bucket now.
```

**Rule**: keys used in a HashMap should be **immutable** (or at least never mutated in ways that change their hash).

---

### 6. Role of `equals()` — "Is this the same key?"

`equals()` is a **precise identity check**. Its job:
> Given two keys already in the same bucket, tell me if they represent the same logical key.

```
Bucket[7]:
  ("apple", 100) → ("grape", 300) → null

get("grape") arrives at bucket[7]. Now what?
  → Walk the chain, comparing each node's key to "grape" via equals().
  → "apple".equals("grape") → false. Skip.
  → "grape".equals("grape") → true. Return the value.
```

#### Why equals() is needed even after hashCode() matches
Hash collisions exist. Two DIFFERENT keys can end up in the same bucket. Without `equals()`, `get()` would return the **first** node in the bucket, regardless of key.

---

### 7. The Full Picture — `put()` and `get()` Together

```
                    ┌──────────────────┐
                    │  key.hashCode()  │
                    │       + spread   │
                    └────────┬─────────┘
                             │
                             ▼
                    ┌──────────────────┐
                    │ index = hash &   │
                    │   (n - 1)        │
                    └────────┬─────────┘
                             │
                             ▼
                    ┌──────────────────┐
                    │  Access bucket   │
                    │   table[index]   │
                    └────────┬─────────┘
                             │
                    ┌────────┴────────┐
                    │                 │
              bucket empty       bucket has nodes
                    │                 │
                    ▼                 ▼
             INSERT here      Walk linked list:
                              for each node:
                                 if hash matches
                                 AND (== or equals)
                                   ─► FOUND (update or return)
                              (loop ends)
                                 ─► NOT FOUND (append for put, return null for get)
```

---

### 8. Worked Example — What Breaks If You Override `equals()` But Not `hashCode()`

```java
class Person {
    String name;
    Person(String name) { this.name = name; }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Person p)) return false;
        return name.equals(p.name);
    }
    // hashCode() NOT overridden — uses Object's default (based on memory address)
}

Map<Person, Integer> map = new HashMap<>();
Person p1 = new Person("Alice");
Person p2 = new Person("Alice");   // logically "equal" to p1

map.put(p1, 100);
map.get(p2);   // returns null!  Why?
```

#### What happens step-by-step:

```
put(p1, 100):
  p1.hashCode() = 1849904862  (memory address of p1)
  bucket index = 1849904862 & 15 = 14
  → placed in bucket[14]

  table:
  [14] → (p1, 100) → null


get(p2):
  p2.hashCode() = 2027944191  (memory address of p2 — DIFFERENT from p1!)
  bucket index = 2027944191 & 15 = 15
  → look in bucket[15]

  table:
  [15] → null       ← empty! Return null.

  We never even reach bucket[14] where p1 is stored,
  so equals() is never called. The entry is invisible.
```

#### The fix

```java
class Person {
    String name;
    Person(String name) { this.name = name; }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Person p)) return false;
        return name.equals(p.name);
    }

    @Override
    public int hashCode() {
        return name.hashCode();   // consistent with equals: same name → same hash
    }
}
```

Now `p1.hashCode() == p2.hashCode()` (both derived from "Alice"), so they land in the same bucket, `equals()` matches them, and `get(p2)` returns 100. ✓

---

### 9. The Contract — Cheat Sheet

```
   equals()  says two keys are the same
           ⇓  MUST IMPLY
    hashCode()  returns the same value

But NOT the reverse:
    hashCode()  returning the same value
           ⇏  does NOT imply
   equals()  says they're the same

(Two different keys can share a hash — that's just a collision.)
```

**Violation of this contract = silent data loss in HashMap/HashSet/HashTable.** No exception is thrown. The map just "loses" entries. This is why it's Java's #1 subtle bug source with custom key types.

---

### 10. What Happens in a Bad-Hash Scenario (All Keys Collide)

If someone defined:
```java
@Override
public int hashCode() { return 1; }   // terrible — all keys hash to 1
```

Then ALL entries pile up in bucket[1]:

```
table:
  [1] → (k1, v1) → (k2, v2) → (k3, v3) → ... → (k1000, v1000) → null

get(k500):
  → walks 500 nodes, calling equals() on each.
  → Lookup is now O(n), not O(1).
```

**Java 8 rescue**: once a bucket exceeds 8 entries (with capacity ≥ 64), it **converts to a red-black tree**, restoring O(log n). See Q3.

```
Before treeification:               After treeification:
[7] → n1 → n2 → n3 → n4 →           [7] → Tree
      n5 → n6 → n7 → n8 →                    (self-balancing
      n9 → null                              red-black tree
                                             with O(log n) ops)
```

---

### 11. Interview Summary — "What are equals and hashCode for?"

| Method | Job | When called |
|---|---|---|
| `hashCode()` | Locate the **bucket** | Every `put`, `get`, `remove`, `contains` |
| `equals()` | Match the **exact key** within a bucket | After hashCode narrows to a bucket, walk the chain and compare |

**One-liner**: `hashCode()` is the postal code (finds the right neighborhood); `equals()` is the street address (finds the exact house).

---

## Q3: Why does HashMap convert a bucket from linked list to red-black tree at 8 entries? (treeification)

### Short answer
To rescue worst-case lookup performance from **O(n)** to **O(log n)** when many keys hash to the same bucket (poor hash function or hash-collision attack).

### The mechanics
- Each bucket starts as a **singly-linked list** of `Node` entries.
- When a bucket's size reaches `TREEIFY_THRESHOLD = 8` **AND** the table size is ≥ `MIN_TREEIFY_CAPACITY = 64`, the list is converted to a **red-black tree** (`TreeNode`).
- When the bucket shrinks below `UNTREEIFY_THRESHOLD = 6`, it converts back to a list.

### Why exactly 8? (the statistical reason)
Assuming a **well-distributed hash function** (Poisson distribution), the probability of a bucket having `k` entries at load factor 0.75 is:

| k | probability            |
|---|------------------------|
| 0 | 0.60653066             |
| 1 | 0.30326533             |
| 2 | 0.07581633             |
| 3 | 0.01263606             |
| 4 | 0.00157952             |
| 5 | 0.00015795             |
| 6 | 0.00001316             |
| 7 | 0.00000094             |
| 8 | **0.00000006** (~1 in 16M) |

So under normal conditions, **a bucket almost never reaches 8**. Treeification only kicks in when the hash function is bad or under attack — exactly when you need it.

### Why the gap (8 vs 6)?
The gap between `TREEIFY_THRESHOLD` (8) and `UNTREEIFY_THRESHOLD` (6) prevents **thrashing** — bouncing between list and tree on every add/remove near the boundary.

### Why also require `capacity >= 64`?
If the table is small, the fix for a long bucket is to **resize**, not treeify. Treeification is expensive (TreeNodes take ~2x memory of Nodes), so only use it once resizing alone won't help.

---

## Q4: Why is HashMap's default capacity 16 and load factor 0.75?

### Default capacity = 16
- **Power of 2** (see Q6) — enables the fast `hash & (n-1)` bucket index calculation.
- Small enough to not waste memory on empty maps.
- Large enough to avoid immediate resize on first few `put`s.
- 16 = `2^4` — the smallest power of 2 that gives a decent starting distribution.

### Load factor = 0.75
This is a **time-vs-space tradeoff**:

| Load factor | Effect                                                     |
|-------------|------------------------------------------------------------|
| 1.0         | Best space (fewest resizes), but many collisions → slow lookup |
| 0.5         | Best speed (fewest collisions), but wastes 50% of memory   |
| **0.75**    | Sweet spot: ~87% of buckets used, low collision probability |

The 0.75 value comes from Poisson-distribution math — at 0.75, the expected collision count per bucket stays low enough that lookups remain effectively O(1), while memory usage stays reasonable.

### Interview-worthy nuance
The Javadoc explicitly states:
> "As a general rule, the default load factor (.75) offers a good tradeoff between time and space costs."

Don't tune it unless you've measured. Lowering it below 0.5 rarely helps; raising it above 0.85 hurts lookup badly.

---

## Q5: Why does HashMap resize at `capacity * loadFactor` instead of when it's full?

### Short answer
Because **hash tables degrade before they're full**. Waiting until full means every operation is already slow.

### The math
- At load factor 0.75, resize triggers at `16 * 0.75 = 12` entries in a 16-bucket table.
- If we waited until the table was "full" (16 entries in 16 buckets), the birthday-paradox math guarantees many collisions — buckets with 3-4 entries would be common.
- Resizing **early** keeps the average bucket size close to 1, preserving O(1) lookups.

### Why not resize on every insert?
Resizing is O(n) — it rehashes every entry. Doing it too often kills insert performance. The load factor is the **amortization knob**: resize infrequently, but before performance degrades.

### The tradeoff visualized
```
Insert cost:  O(1) amortized  (occasional O(n) resize spread across many inserts)
Lookup cost:  O(1) average    (kept low by resizing before collision density gets bad)
```

---

## Q6: Why does HashMap require capacity to be a power of 2?

### Short answer
To replace an **expensive modulo (`%`) operation** with a **cheap bitwise AND (`&`)** when computing the bucket index.

### The trick
Bucket index = `hash % capacity` (mathematically correct).

But if `capacity` is a power of 2, then:
```java
hash % capacity  ==  hash & (capacity - 1)
```

For `capacity = 16`:
```
capacity - 1 = 15 = 0b00001111

hash = 0b10110111
       & 0b00001111
       -----------
       = 0b00000111  →  bucket index 7
```

The `&` operation is **one CPU cycle**; `%` is often **10-40 cycles**. Over millions of `put`/`get` calls, this matters.

### What if the user passes a non-power-of-2 capacity?
`HashMap` silently rounds it up:
```java
new HashMap<>(13);  // internally becomes 16
new HashMap<>(17);  // internally becomes 32
new HashMap<>(100); // internally becomes 128
```

The rounding is done by `tableSizeFor(int cap)` — a bit-twiddling trick:
```java
static final int tableSizeFor(int cap) {
    int n = cap - 1;
    n |= n >>> 1;
    n |= n >>> 2;
    n |= n >>> 4;
    n |= n >>> 8;
    n |= n >>> 16;
    return (n < 0) ? 1 : (n >= MAXIMUM_CAPACITY) ? MAXIMUM_CAPACITY : n + 1;
}
```
This fills all lower bits with 1s, then adds 1 to get the next power of 2.

### Downside
Only the **low bits** of the hash are used for the bucket index. If two keys differ only in **high bits**, they collide. This is exactly the problem Q7 solves.

---

## Q7: Why does HashMap rehash the hashcode using `(h = key.hashCode()) ^ (h >>> 16)`?

### Short answer
Because `hash & (n-1)` only uses the **low bits** of the hash. If a `hashCode()` implementation only varies in the **high bits**, every key collides. XOR-ing high bits into low bits **spreads the variance** so all bits contribute to the bucket index.

### The problem it solves
Say `capacity = 16`, so `n - 1 = 15 = 0b0000_0000_0000_1111`. Only the **bottom 4 bits** of the hash pick the bucket.

Now imagine two keys with these hashcodes:
```
key A: 0x1234_0000  → bottom 4 bits: 0000 → bucket 0
key B: 0x5678_0000  → bottom 4 bits: 0000 → bucket 0  ← COLLISION!
```
Both keys land in bucket 0, even though their hashcodes are wildly different. A bad `hashCode()` (like Java's default `Object.hashCode()` on some JVMs, which uses memory address bits) can produce exactly this pattern.

### The fix
```java
static final int hash(Object key) {
    int h;
    return (key == null) ? 0 : (h = key.hashCode()) ^ (h >>> 16);
}
```

- `h >>> 16` shifts the top 16 bits down to the bottom 16 bits.
- XOR-ing folds the high half into the low half, so high-bit differences now affect the bucket index.

Applied to the example above:
```
key A: 0x1234_0000 XOR 0x0000_1234 = 0x1234_1234 → bottom 4 bits: 0100 → bucket 4
key B: 0x5678_0000 XOR 0x0000_5678 = 0x5678_5678 → bottom 4 bits: 1000 → bucket 8
```
Now they land in different buckets.

### Why not use a better hash (like MurmurHash)?
- **Speed**: `^` and `>>>` are 2 CPU instructions. MurmurHash is dozens.
- **"Good enough"**: For most real-world keys, high-bit-into-low-bit XOR is sufficient. Treeification (Q3) handles the pathological cases.

### Interview-worthy nuance
This is called a **hash "spreader"** or **"perturbation"** function. Java 7 used a much more elaborate one (4 shifts + 4 XORs). Java 8 simplified it after benchmarking showed the single XOR-shift was **almost as good** and much faster, especially when combined with treeification as a safety net.

---

# Section 2: Collections — Iterators, Contracts & Usage

## Q8: Why is `Iterator.remove()` allowed but `Collection.remove()` during iteration is not?

### Short answer
Because `Iterator.remove()` **knows the iterator's internal state** and updates it in sync with the removal. `Collection.remove()` doesn't — it silently invalidates the iterator, so the JDK detects this and throws `ConcurrentModificationException` (CME) to prevent silent data corruption.

### The problem: iterators cache state
Every iterator tracks:
- **Cursor position** (which element is next)
- **Expected structural state** of the underlying collection (via a counter called `modCount`)

When you call `collection.remove(x)`, the collection's `modCount` increments. But the iterator has no idea — its cursor is now pointing at the wrong index, and the next `next()` call could **skip an element** or **return a stale one**.

### Concrete example — the bug this prevents
```java
List<String> list = new ArrayList<>(List.of("a", "b", "c", "d"));
Iterator<String> it = list.iterator();
while (it.hasNext()) {
    String s = it.next();
    if (s.equals("b")) {
        list.remove(s);   // BAD — mutates list behind iterator's back
    }
}
```
Without CME detection, this would skip `"c"`:
- Iterator's cursor was at index 2 (`"c"`) after reading `"b"`.
- `list.remove("b")` shifts everything left → `"c"` is now at index 1, `"d"` at 2.
- Iterator's cursor advances to index 3 → skips `"c"`, reads `"d"`.

To catch this silent bug, `ArrayList.iterator()` checks `modCount == expectedModCount` on every `next()`/`hasNext()` and throws `ConcurrentModificationException` if they differ.

### Why `Iterator.remove()` works
```java
while (it.hasNext()) {
    String s = it.next();
    if (s.equals("b")) {
        it.remove();   // GOOD — iterator updates its own cursor + modCount
    }
}
```

Inside `Iterator.remove()`:
1. It removes the last-returned element from the collection.
2. It **increments `expectedModCount`** to match the collection's new `modCount`.
3. It **adjusts its cursor** to account for the shift.

So the iterator stays consistent with the collection. No CME, no skipped elements.

### The "fail-fast" contract
This is Java's **fail-fast** iterator behavior:
> "Detect concurrent modification quickly and loudly, rather than allowing silent, hard-to-debug corruption."

CME is **best-effort** — it's not guaranteed to fire (race conditions in multi-threaded code can miss it), but for single-threaded misuse it catches the bug immediately.

### The exceptions (fail-safe collections)
Some collections have **fail-safe** (a.k.a. **weakly consistent**) iterators that don't throw CME:
- `ConcurrentHashMap`, `ConcurrentLinkedQueue`, `CopyOnWriteArrayList`
- These iterate over a **snapshot** (or use versioning) and tolerate concurrent modification.
- Tradeoff: you might see stale data, but the iterator won't blow up.

### Interview-worthy nuance
- `Iterator.remove()` is an **optional operation** — some iterators (e.g., over unmodifiable collections) throw `UnsupportedOperationException`.
- In Java 8+, prefer `collection.removeIf(predicate)` — it handles the iterator/removal dance for you and is often faster.
- For streams: **never** modify the source collection inside a stream operation. Streams don't have `Iterator.remove()` equivalent semantics.

### The modern replacement pattern
```java
// Instead of iterator + remove:
list.removeIf(s -> s.equals("b"));

// Or with a stream (creates a new list):
List<String> filtered = list.stream()
                            .filter(s -> !s.equals("b"))
                            .toList();
```

---

## Q9: Why does `equals()` require `hashCode()` to be overridden, but the compiler doesn't enforce it?

### Short answer
Because `equals()` and `hashCode()` **must obey a contract together** — but the contract is a **runtime semantic requirement**, not a syntactic one. The compiler can only enforce syntax; it can't verify "if two objects are `equals`, they produce the same hashcode."

### The contract (from `Object` Javadoc)
1. **Consistency**: `x.equals(y)` implies `x.hashCode() == y.hashCode()`.
2. The reverse is NOT required: equal hashcodes don't imply equal objects (hash collisions are allowed).
3. If you break rule 1, `HashMap`, `HashSet`, and `HashTable` **silently corrupt** — but there's no exception, just wrong behavior.

### What goes wrong if you override only `equals()`
```java
class Point {
    int x, y;
    Point(int x, int y) { this.x = x; this.y = y; }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Point p)) return false;
        return x == p.x && y == p.y;
    }
    // hashCode() NOT overridden — inherits Object.hashCode() (based on memory address)
}
```

Now:
```java
Set<Point> set = new HashSet<>();
set.add(new Point(1, 2));
set.contains(new Point(1, 2));   // returns FALSE!
```

Why? `HashSet` first looks up the bucket by `hashCode()`. Since the two `Point` instances have different memory addresses, they hash to **different buckets**. The lookup never even reaches `equals()`. Your "equal" objects are invisible to each other in the map.

### Why can't the compiler enforce this?
The compiler can enforce **syntactic rules** — e.g., "you must implement all abstract methods." But this contract is **semantic**:
- The compiler would need to prove: "for all pairs `(x, y)` where `x.equals(y)` returns true, `x.hashCode() == y.hashCode()`."
- That's undecidable in general (halting problem territory).

The compiler could add a warning like *"you overrode `equals()` but not `hashCode()` — are you sure?"* and IDEs like IntelliJ do exactly this. But it can't be an **error** because:
- Sometimes overriding only `equals()` is intentional (e.g., an object never used as a map key).
- Sometimes both are overridden in a **superclass** and the subclass's override is safe.

### What tools DO enforce it
- **IntelliJ IDEA**: warns *"equals() and hashCode() not paired"*.
- **SpotBugs / ErrorProne / SonarQube**: flag this as a bug pattern.
- **Lombok `@EqualsAndHashCode`**: generates both together, so you can't forget one.
- **Java records** (Java 14+): automatically generate consistent `equals()`, `hashCode()`, and `toString()` — this is the modern fix.

### Records eliminate the problem
```java
record Point(int x, int y) {}
// equals() and hashCode() are generated together, always consistent.
```
This is why records are recommended for value types in modern Java.

### The subtler contract violations
Even if you override both, you can still break the contract:

**Mutation problem:**
```java
Point p = new Point(1, 2);
Set<Point> set = new HashSet<>();
set.add(p);
p.x = 999;                   // mutated after adding to set
set.contains(p);             // may return FALSE — p hashes to different bucket now
```
Fix: don't mutate objects used as map/set keys. Or make them **immutable** (Q11's whole point).

**Inheritance problem:**
```java
class ColorPoint extends Point {
    Color color;
    // if you override equals to consider color, symmetric/transitive property breaks
}
Point p = new Point(1, 2);
ColorPoint cp = new ColorPoint(1, 2, RED);
p.equals(cp);   // true (Point only checks x, y)
cp.equals(p);   // false (ColorPoint also checks color) — asymmetric!
```
This is why **Effective Java Item 10** recommends: prefer composition over inheritance for value types, or use `getClass() == other.getClass()` instead of `instanceof` in `equals()`.

### Which collections use `hashCode()` and `equals()`?
| Collection | Uses `hashCode()`? | Uses `equals()`? |
|---|---|---|
| `HashSet` | Yes | Yes |
| `HashMap` | Yes | Yes |
| `LinkedHashSet` | Yes | Yes |
| `LinkedHashMap` | Yes | Yes |
| `Hashtable` | Yes | Yes |
| `ArrayList` | No | Yes (for `contains` / `remove(Object)`) |
| `LinkedList` | No | Yes (for `contains` / `remove(Object)`) |
| `TreeSet` | No | No: uses `Comparator` / `Comparable` |
| `TreeMap` | No | No: uses `Comparator` / `Comparable` |

- **Hash-based** collections use `hashCode()` to find the bucket, then `equals()` to find the exact key inside it. Overriding only `equals()` breaks them.
- **List** collections never hash. `contains`, `indexOf` and `remove(Object)` walk the list and call `equals()` on each element, which is O(n).
- **Tree-based** collections ignore both methods. Two elements are treated as the same when `compareTo()` (or `compare()`) returns `0`. If `compareTo` is not consistent with `equals`, a `TreeSet` and a `HashSet` can disagree about duplicates. Example: `new BigDecimal("1.0")` and `new BigDecimal("1.00")` are **not** equal by `equals()`, but `compareTo()` returns `0`, so a `HashSet` keeps both and a `TreeSet` keeps one.

### Interview-worthy nuance
- The `Object.hashCode()` default returns an int derived from the object's **identity** (memory address on some JVMs, a stable per-instance value on others). This is why unrelated instances get different hashes even when logically "equal."
- `equals()` also has a contract with 5 rules: **reflexive, symmetric, transitive, consistent, non-null**. `x.equals(null)` must return `false` (not throw NPE).
- The `hashCode()` contract has 3 rules: **consistent within a run, equal-objects-equal-hashes, unequal objects should ideally differ (but not required)**.

---

## Q10: How many different ways to use HashMap, and why is it so useful in coding & data structures?

### Part A: Different Ways to Use `HashMap` (API-level)

#### 1. Basic operations
```java
Map<String, Integer> map = new HashMap<>();

map.put("apple", 100);              // insert or update
map.get("apple");                    // retrieve (returns null if absent)
map.remove("apple");                 // remove
map.containsKey("apple");            // check key existence
map.containsValue(100);              // check value existence (O(n)!)
map.size();                          // number of entries
map.isEmpty();                       // check empty
map.clear();                         // remove all
```

#### 2. Null-safe retrieval
```java
map.getOrDefault("missing", 0);      // returns 0 if key absent — no null check
```

#### 3. Conditional insert
```java
map.putIfAbsent("apple", 100);       // only inserts if key not present
```

#### 4. Compute / merge (Java 8+) — **very interview-relevant**
```java
// Increment a counter safely
map.merge("apple", 1, Integer::sum);
// If "apple" absent → put 1. If present → oldValue + 1.

// Same, via compute
map.compute("apple", (k, v) -> v == null ? 1 : v + 1);

// Only if present
map.computeIfPresent("apple", (k, v) -> v + 1);

// Only if absent — great for lazy init
map.computeIfAbsent("apple", k -> new ArrayList<>()).add(item);
```

`computeIfAbsent` is the killer method — replaces 4-5 lines of null-check boilerplate.

#### 5. Iteration patterns
```java
// Over entries (most efficient)
for (Map.Entry<String, Integer> e : map.entrySet()) {
    e.getKey(); e.getValue();
}

// Over keys only
for (String k : map.keySet()) { ... }

// Over values only
for (Integer v : map.values()) { ... }

// Java 8 forEach
map.forEach((k, v) -> System.out.println(k + "=" + v));
```

#### 6. Bulk operations
```java
map.putAll(otherMap);                          // merge another map in
Map<String, Integer> copy = new HashMap<>(map); // copy constructor
Map<String, Integer> immut = Map.of("a", 1, "b", 2);  // Java 9+ immutable
```

#### 7. Streams integration
```java
// Group a list into a map
Map<String, List<Person>> byCity = people.stream()
    .collect(Collectors.groupingBy(Person::city));

// Count occurrences
Map<String, Long> wordCounts = words.stream()
    .collect(Collectors.groupingBy(w -> w, Collectors.counting()));

// Convert list to map
Map<Integer, String> byId = users.stream()
    .collect(Collectors.toMap(User::id, User::name));
```

---

### Part B: How HashMap Solves Coding Problems

#### Pattern 1: Frequency Counting (occurrences)
**Problem**: Count how many times each element appears.

```java
int[] nums = {1, 2, 2, 3, 3, 3};
Map<Integer, Integer> freq = new HashMap<>();
for (int n : nums) freq.merge(n, 1, Integer::sum);
// {1=1, 2=2, 3=3}
```
**Interview problems**: Top-K frequent elements, first non-repeating character, anagram detection, majority element.

---

#### Pattern 2: Lookup Table / Memoization
**Problem**: Avoid recomputing expensive results.

```java
Map<Integer, Long> memo = new HashMap<>();

long fib(int n) {
    if (n < 2) return n;
    if (memo.containsKey(n)) return memo.get(n);
    long result = fib(n-1) + fib(n-2);
    memo.put(n, result);
    return result;
}
```
**Interview problems**: Dynamic programming (any DP with non-array state — string keys, tuple keys), recursive tree problems.

---

#### Pattern 3: Two-Sum Pattern (complement lookup)
**Problem**: Find pairs meeting a condition in O(n) instead of O(n²).

```java
int[] twoSum(int[] nums, int target) {
    Map<Integer, Integer> seen = new HashMap<>();
    for (int i = 0; i < nums.length; i++) {
        int need = target - nums[i];
        if (seen.containsKey(need)) return new int[]{seen.get(need), i};
        seen.put(nums[i], i);
    }
    return new int[]{};
}
```
**Interview problems**: Two Sum, 3Sum, subarray sum equals K, longest subarray with sum X.

---

#### Pattern 4: Grouping (bucket by key)
**Problem**: Group items by a computed property.

```java
// Group anagrams together
Map<String, List<String>> groups = new HashMap<>();
for (String word : words) {
    char[] c = word.toCharArray();
    Arrays.sort(c);
    String key = new String(c);
    groups.computeIfAbsent(key, k -> new ArrayList<>()).add(word);
}
```
**Interview problems**: Group anagrams, group by X property, bucket sort.

---

#### Pattern 5: Adjacency List (graph representation)
**Problem**: Represent a graph efficiently.

```java
Map<Integer, List<Integer>> graph = new HashMap<>();
graph.computeIfAbsent(1, k -> new ArrayList<>()).add(2);
graph.computeIfAbsent(1, k -> new ArrayList<>()).add(3);
// 1 → [2, 3]
```
**Interview problems**: BFS/DFS on graph, shortest path, cycle detection, topological sort. Much more space-efficient than a 2D matrix for sparse graphs.

---

#### Pattern 6: Sliding Window with State
**Problem**: Maintain state over a moving window.

```java
// Longest substring without repeating characters
int lengthOfLongestSubstring(String s) {
    Map<Character, Integer> lastSeen = new HashMap<>();
    int start = 0, max = 0;
    for (int end = 0; end < s.length(); end++) {
        char c = s.charAt(end);
        if (lastSeen.containsKey(c) && lastSeen.get(c) >= start) {
            start = lastSeen.get(c) + 1;
        }
        lastSeen.put(c, end);
        max = Math.max(max, end - start + 1);
    }
    return max;
}
```
**Interview problems**: Longest substring problems, minimum window, permutation in string.

---

#### Pattern 7: Prefix Sum + HashMap (subarray sums)
**Problem**: Find subarrays with a target sum in O(n).

```java
// Count subarrays with sum = k
int subarraySum(int[] nums, int k) {
    Map<Integer, Integer> prefixCount = new HashMap<>();
    prefixCount.put(0, 1);
    int sum = 0, count = 0;
    for (int n : nums) {
        sum += n;
        count += prefixCount.getOrDefault(sum - k, 0);
        prefixCount.merge(sum, 1, Integer::sum);
    }
    return count;
}
```
**Interview problems**: Subarray sum equals K, continuous subarray sum, contiguous array.

---

#### Pattern 8: Caching / LRU
**Problem**: Cache with fast lookup.

`LinkedHashMap` (subclass of HashMap that preserves insertion/access order) is the standard base for LRU caches:

```java
class LRUCache<K, V> extends LinkedHashMap<K, V> {
    private final int capacity;
    public LRUCache(int cap) {
        super(cap, 0.75f, true);  // access-order = true
        this.capacity = cap;
    }
    protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
        return size() > capacity;
    }
}
```

---

#### Pattern 9: De-duplication / Uniqueness Tracking
**Problem**: Track "have I seen this before?" — usually `HashSet`, which is a `HashMap` under the hood.

```java
Set<Integer> seen = new HashSet<>();  // internally: HashMap<Integer, Object>
for (int n : nums) {
    if (!seen.add(n)) return true;    // duplicate found
}
```

---

#### Pattern 10: Bidirectional Lookup
**Problem**: Look up by value OR by key.

```java
Map<String, Integer> nameToId = new HashMap<>();
Map<Integer, String> idToName = new HashMap<>();
// Keep both in sync on every put.
```
(Or use Guava's `BiMap`.)

---

### Part C: Why HashMap Is a "Superpower" Data Structure

#### 1. O(1) average lookup
- Array: O(1) if you know the index. HashMap: O(1) even with **any hashable key** (string, object, tuple).
- This is the killer feature — converts many O(n) or O(n²) problems to O(n) or O(1).

#### 2. Turns "search" into "compute"
- Instead of scanning to find something, you **precompute a mapping** and jump to the answer.
- This is the core trick in problems like Two Sum, prefix-sum subarray sum, and memoization.

#### 3. Flexible key types
- Unlike arrays (integer index only), HashMap keys can be:
  - Strings (word counts, symbol tables)
  - Custom objects (grouping, indexing)
  - Tuples via records or arrays wrapped in objects
- This flexibility makes it the go-to data structure for **domain modeling**.

#### 4. Composability
- `Map<K, List<V>>` — grouping
- `Map<K, Set<V>>` — grouping without duplicates
- `Map<K, Map<K2, V>>` — nested lookups (e.g., matrix indexed by two IDs)
- `Map<K, Integer>` — frequency
- `Map<K, Long>` — running totals

#### 5. Foundational to other data structures
Many higher-level structures are **built on top of HashMap**:
- `HashSet` → `HashMap<E, Object>` (values ignored)
- `LinkedHashMap` → HashMap + doubly-linked list (preserves order)
- `LRU cache` → `LinkedHashMap` with access-order + eviction
- Symbol tables in compilers/interpreters
- Database indexes (hash indexes)
- Object property lookups in JavaScript engines

---

### Part D: When NOT to Use HashMap

| Use case | Better choice | Why |
|---|---|---|
| Need sorted keys | `TreeMap` | HashMap has no ordering |
| Need insertion order | `LinkedHashMap` | HashMap iteration order is unpredictable |
| Concurrent access | `ConcurrentHashMap` | HashMap is not thread-safe |
| Small, fixed data | array or `Map.of()` | Overhead not worth it |
| Range queries | `TreeMap` (`subMap`, `headMap`) | HashMap can't range-scan |
| Ordered by value | Sort entries separately | HashMap indexes by key only |

---

### Part E: Interview One-Liner
> "HashMap converts search problems (O(n) scans) into lookup problems (O(1) probes) by trading memory for time. It's the single most useful data structure for interview problems because most problems reduce to 'have I seen this before?' or 'what value did I associate with this key?'"

---

# Section 3: Core Java — String & Wrapper Classes

## Q11: Why does `String` have to be immutable — what breaks if it isn't?

### Short answer
Immutability enables **security, hashcode caching, string interning, and thread safety** — all in one design choice. Making `String` mutable would break the entire Java security model and much of the standard library.

### Reason 1: Security
Consider file I/O:
```java
void openFile(String path) {
    securityManager.checkRead(path);  // validate path
    // ... TOCTOU vulnerability if String is mutable!
    fileSystem.open(path);            // could open a DIFFERENT file
}
```
If `String` were mutable, a malicious thread could change `path` between the security check and the actual file open (**Time-Of-Check to Time-Of-Use** attack). Same problem applies to class loading, reflection, URLs, SQL queries, etc.

### Reason 2: Hashcode caching
`String.hashCode()` is called constantly (every `HashMap` lookup on a String key). Since strings are immutable, the hash can be **computed once and cached**:
```java
public final class String {
    private int hash;  // cached, computed lazily

    public int hashCode() {
        int h = hash;
        if (h == 0 && value.length > 0) {
            h = ... compute ...;
            hash = h;
        }
        return h;
    }
}
```
If `String` were mutable, the cached hash would be wrong after any modification — breaking every `HashMap<String, ?>`.

### Reason 3: String pool / interning
Java maintains a **string pool** in the heap:
```java
String a = "hello";
String b = "hello";
a == b;  // true — both point to the same pooled instance
```
This saves massive memory (all string literals in your codebase are deduplicated). It only works because strings are immutable — if you could change `a`, you'd accidentally change `b` too.

### Reason 4: Thread safety (for free)
Immutable objects are **inherently thread-safe** — no synchronization needed. You can pass a `String` across threads without any locking. This is huge for a type used everywhere.

### Reason 5: `HashMap` keys stay valid
A `HashMap`'s bucket location depends on the key's hashcode. If a key were mutable and someone changed it after insertion:
```java
Map<StringBuilder, String> map = new HashMap<>();
StringBuilder key = new StringBuilder("foo");
map.put(key, "value");
key.append("bar");         // key is now "foobar"
map.get(key);              // returns null — key hashes to a different bucket now!
```
This is exactly the bug you'd hit if `String` were mutable. Immutability makes `String` a safe map key.

### Interview-worthy nuance
`String` is `final` for the same reason. If you could subclass it and override behavior, all the guarantees above collapse. This is why `String.substring()` in Java 7+ copies the char array (in Java 6 it shared the array — leading to memory leaks).

---

## Q12: Why is `Integer` cached from -128 to 127 but not beyond?

### Short answer
Because **small integers are used far more often than large ones**, and caching them saves memory and improves performance. The range -128 to 127 covers the vast majority of real-world use cases while keeping cache size bounded.

### The mechanics
```java
Integer a = 127;
Integer b = 127;
a == b;         // true — both refer to the cached instance

Integer c = 128;
Integer d = 128;
c == d;         // false — new objects, different references
```

This happens because of **autoboxing**, which calls `Integer.valueOf(int)`:
```java
public static Integer valueOf(int i) {
    if (i >= IntegerCache.low && i <= IntegerCache.high)
        return IntegerCache.cache[i + (-IntegerCache.low)];
    return new Integer(i);
}
```

The cache is a pre-populated `Integer[]` array covering -128 to 127 (256 values).

### Why -128 to 127 specifically?
- It's the **range of a signed byte** — a natural boundary in Java.
- **Loop counters, indexes, small IDs, HTTP status codes, ports below 128, boolean-like flags** — the vast majority of integer values in real code fall in this range.
- 256 pre-allocated `Integer` objects = ~4KB. Cheap.

### Why not cache more?
- **Memory cost scales linearly** — caching -32768 to 32767 would be 256KB of preloaded objects, most never used.
- **Diminishing returns** — beyond ±128, the hit rate drops off sharply.
- The upper bound is **configurable** via `-Djava.lang.Integer.IntegerCache.high=N` (rarely used, but exists for tuning).

### The classic bug this causes
```java
Integer x = 200;
Integer y = 200;
if (x == y) { ... }        // FALSE — reference comparison on non-cached Integers
if (x.equals(y)) { ... }   // TRUE — value comparison

Integer x = 100;
Integer y = 100;
if (x == y) { ... }        // TRUE — both from cache
```
**Never use `==` to compare boxed integers.** Always use `.equals()` or unbox to `int`. This is one of the most common interview gotchas.

### Interview-worthy nuance
Other wrapper types have similar caches:
- `Boolean`: `TRUE` and `FALSE` (2 cached instances)
- `Byte`: entire range (-128 to 127) cached
- `Short`, `Long`: -128 to 127 cached
- `Character`: 0 to 127 (ASCII range) cached
- `Float`, `Double`: **no cache** (floating-point equality is unreliable anyway)

---

# Section 4: Multithreading & Concurrency

## Q13: Why is `volatile` not enough for `count++` but works for a flag?

### Short answer
`volatile` guarantees **visibility** but not **atomicity**. A flag write (`flag = true`) is a single atomic operation. But `count++` is actually **three operations** (read → modify → write), and another thread can slip in between them.

### The problem: `count++` is not atomic
```java
volatile int count = 0;

// count++ compiles to:
int temp = count;   // 1. READ (load from main memory)
temp = temp + 1;    // 2. MODIFY (in register)
count = temp;       // 3. WRITE (store to main memory)
```

Two threads running `count++` concurrently:
```
Thread A: reads count = 5
Thread B: reads count = 5     ← reads BEFORE A writes back
Thread A: writes count = 6
Thread B: writes count = 6    ← lost update! should be 7
```

`volatile` doesn't help here because it only guarantees each **individual read** and **write** is visible to other threads — it does NOT guarantee the read-modify-write happens without interruption.

### Why it works for a flag
```java
volatile boolean shutdown = false;

// Thread A:
shutdown = true;      // single atomic write

// Thread B:
while (!shutdown) {   // single atomic read
    doWork();
}
```
There's no read-modify-write. Just a write on one side and a read on the other. `volatile` guarantees Thread B sees Thread A's write **immediately** (no CPU cache staleness). That's all you need.

### The fix for `count++`
Use one of:
- `AtomicInteger` — uses CAS (compare-and-swap) hardware instruction for lock-free atomicity.
- `synchronized` — mutual exclusion around the increment.
- `LongAdder` (Java 8+) — better for high contention, uses striped counters.

```java
AtomicInteger count = new AtomicInteger(0);
count.incrementAndGet();  // atomic — safe from concurrent threads
```

### Interview-worthy nuance
**Rule of thumb**: `volatile` is safe when:
- One thread writes, others read (single-writer pattern), OR
- The variable is set to a **new value that doesn't depend on the old value** (e.g., `flag = true`, `config = newConfig`).

Any operation of the form `x = f(x)` — including `++`, `--`, `+=`, `x = x * 2` — needs stronger guarantees than `volatile`.

---

## Q14: Why does Java 7's HashMap have an infinite-loop bug under concurrent resizing, but Java 8 doesn't?

### Short answer
Java 7 resized buckets using **head insertion** (reverses the list), which can create a **cycle** if two threads resize simultaneously. Java 8 switched to **tail insertion** (preserves order), which eliminates the cycle — though `HashMap` is still not thread-safe.

### The Java 7 bug
During resize, each bucket's linked list is split into two new buckets (based on the new higher bit of the hash). Java 7's `transfer()` method walked the old list and **prepended** each node to the new list:

```java
// Java 7 pseudocode
void transfer(Entry[] newTable) {
    for (Entry e : oldTable) {
        while (e != null) {
            Entry next = e.next;
            int newIndex = hash(e.key) & (newTable.length - 1);
            e.next = newTable[newIndex];   // PREPEND
            newTable[newIndex] = e;
            e = next;
        }
    }
}
```

If two threads run this at the same time on the same map, the `e.next` reassignments race. One thread can see a half-updated list where node A points to node B and node B points back to node A → **cycle**.

Later, any `get()` traversing that bucket **loops forever**, pinning a CPU core at 100%. This was a famous production bug — some companies got paged for it.

### The Java 8 fix
Java 8 rewrote resize to use **tail insertion**, preserving the original order:

```java
// Java 8 pseudocode
Node loHead = null, loTail = null;  // stays in same bucket
Node hiHead = null, hiTail = null;  // moves to bucket + oldCap
do {
    Node next = e.next;
    if ((e.hash & oldCap) == 0) {
        if (loTail == null) loHead = e;
        else loTail.next = e;
        loTail = e;
    } else {
        if (hiTail == null) hiHead = e;
        else hiTail.next = e;
        hiTail = e;
    }
} while ((e = next) != null);
```

Because nodes are always appended in the same order they appeared, no cycle can form even under concurrent resize.

### But is Java 8 HashMap thread-safe now?
**No.** You can still lose data (last-write-wins on `put`), corrupt the size counter, or get inconsistent reads. The Java 8 change only fixed the infinite loop — you still need `ConcurrentHashMap` for concurrent use.

### Interview-worthy nuance
This is a great "why is `HashMap` not thread-safe?" follow-up question. The answer isn't "it might return wrong data" (any map might under contention) — it's "in Java 7, it could burn a CPU core forever, and even in Java 8 it can corrupt internal state."

---

## Q15: Why does `synchronized` need happens-before, and why isn't `volatile` sufficient for mutual exclusion?

### Short answer
`volatile` provides **visibility** (memory ordering) but not **atomicity across multiple statements** or **mutual exclusion**. `synchronized` provides both — plus happens-before, which is the memory model contract that guarantees one thread sees another's changes.

### What `volatile` gives you
- Every read of a `volatile` variable sees the **latest write** from any thread (no CPU cache staleness).
- Reads/writes to `volatile` variables are **not reordered** by the compiler/CPU with respect to other memory operations.

That's it. It's a **memory-ordering primitive**, not a locking primitive.

### What `volatile` does NOT give you
1. **Mutual exclusion** — two threads can still be inside a "critical section" at the same time.
2. **Atomicity across multiple statements** — see Q13, `count++` example.
3. **Bundled visibility of related state** — see below.

### The critical section problem
```java
class BankAccount {
    volatile int balance;

    void withdraw(int amount) {
        if (balance >= amount) {    // Thread A: checks balance = 100, amount = 80
            balance -= amount;      // Thread B: also checks 100, also withdraws 80
        }                           // Result: balance = -60 (overdraft!)
    }
}
```
`volatile` doesn't stop Thread B from reading `balance` between Thread A's check and update. You need **exclusive access** to the critical section — that's what `synchronized` provides.

### What `synchronized` gives you (in addition to volatile-like guarantees)
1. **Mutual exclusion**: only one thread inside the block at a time.
2. **Happens-before**: everything a thread did **before releasing** a lock is visible to the next thread that **acquires** it — even for non-volatile fields.
3. **Atomic composition**: multiple reads/writes together become a single atomic operation from other threads' perspective.

### Happens-before, concretely
```java
class Counter {
    int count;      // NOT volatile
    boolean ready;  // NOT volatile

    synchronized void update() {
        count = 42;
        ready = true;
    }

    synchronized int read() {
        if (ready) return count;   // guaranteed to see 42 if ready is true
        return -1;
    }
}
```
Even though neither field is `volatile`, `synchronized` guarantees that **all writes** inside `update()` are visible to any thread that later enters `read()`. This is the **happens-before edge** established by lock release → lock acquire.

Without happens-before, Thread B might see `ready = true` but `count = 0` (uninitialized) due to CPU reordering or cache staleness.

### Why not just make everything volatile?
Because volatile only gives you happens-before **on that single variable**. To coordinate multiple fields you'd need a locking protocol anyway, and you still couldn't do compound operations atomically.

### Interview-worthy nuance
The classic **double-checked locking** bug demonstrates why `volatile` matters alongside `synchronized`:
```java
class Singleton {
    private static Singleton instance;  // BROKEN without volatile!

    public static Singleton getInstance() {
        if (instance == null) {
            synchronized (Singleton.class) {
                if (instance == null) {
                    instance = new Singleton();  // not atomic!
                }
            }
        }
        return instance;
    }
}
```
Without `volatile`, a thread outside the `synchronized` block might see a **non-null but partially-constructed** `instance`. Fix: `private static volatile Singleton instance;`

This shows the two primitives are **complementary**: `volatile` for lock-free visibility, `synchronized` for exclusion + happens-before.

---

## Q16: What is `CompletableFuture`, and how is it different from `Future`?

### Short answer
`Future` (Java 5) is a handle to a result that will be ready later, but the only way to use the result is to **block** with `get()`. `CompletableFuture` (Java 8) is a `Future` you can **chain, combine and complete yourself**: you attach callbacks ("when this finishes, do that") instead of blocking, and you can handle errors inside the pipeline.

### The problem with `Future`
```java
ExecutorService pool = Executors.newFixedThreadPool(4);
Future<User> f = pool.submit(() -> userService.load(id));

User u = f.get();   // Blocks this thread until the result is ready
// No way to say "when it's done, call orderService"
// No way to combine two Futures without blocking on both
// No way to handle errors except try/catch around get()
```

### The same thing with `CompletableFuture`
```java
CompletableFuture
    .supplyAsync(() -> userService.load(id), pool)       // runs on pool
    .thenApply(user -> orderService.ordersOf(user))      // runs when the user is ready
    .thenAccept(orders -> log.info("{} orders", orders.size()))
    .exceptionally(ex -> { log.error("failed", ex); return null; });
// The calling thread is free immediately
```

### `Future` vs `CompletableFuture`
| | `Future` | `CompletableFuture` |
|---|---|---|
| Get the result | Only `get()` (blocks) | Callbacks (`thenApply`, `thenAccept`), or `get()` / `join()` |
| Chain steps | No | `thenApply`, `thenCompose` |
| Combine several | No | `thenCombine`, `allOf`, `anyOf` |
| Error handling | `try/catch` around `get()` | `exceptionally`, `handle`, `whenComplete` |
| Complete it yourself | No | `complete(value)`, `completeExceptionally(ex)` |
| Timeouts | Only `get(timeout, unit)` | `orTimeout`, `completeOnTimeout` (Java 9+) |

### Ways to create one
```java
CompletableFuture.supplyAsync(() -> compute());          // returns a value
CompletableFuture.runAsync(() -> sendEmail());           // no value (CompletableFuture<Void>)
CompletableFuture.completedFuture(cachedValue);          // already done
CompletableFuture.failedFuture(new RuntimeException());  // already failed (Java 9+)

CompletableFuture<String> cf = new CompletableFuture<>();  // finished later by someone else
callbackApi.onResult(cf::complete);                         // turns a callback API into a future
```

### Interview-worthy nuance
- `CompletableFuture` implements both `Future` and `CompletionStage`. `CompletionStage` is the interface with all the chaining methods.
- `cancel(true)` does **not interrupt** the running task. It only marks the future as cancelled. The `mayInterruptIfRunning` flag has no effect.

---

## Q17: `thenApply` vs `thenCompose` vs `thenCombine` (and `thenAccept` / `thenRun`)

### Short answer
- `thenApply(fn)`: transform the result with a **normal function** (`T → R`). Like `Stream.map`.
- `thenCompose(fn)`: the function **itself returns a `CompletableFuture`** (`T → CF<R>`). It flattens the result so you don't get `CF<CF<R>>`. Like `Stream.flatMap`. Use it for **dependent async calls**.
- `thenCombine(other, fn)`: wait for **two independent futures** and combine their results.
- `thenAccept(consumer)`: use the result, return nothing. `thenRun(runnable)`: ignore the result, just run something after.

### Examples
```java
// thenApply: simple transformation
CompletableFuture<String> name = userFuture.thenApply(User::name);

// thenCompose: the next step is itself async and depends on the first result
CompletableFuture<List<Order>> orders = getUser(id)              // CF<User>
    .thenCompose(user -> getOrders(user.id()));                  // getOrders returns CF<List<Order>>

// With thenApply instead, you would get CF<CF<List<Order>>>  ← wrong
CompletableFuture<CompletableFuture<List<Order>>> nested = getUser(id).thenApply(u -> getOrders(u.id()));

// thenCombine: two independent calls running at the same time
CompletableFuture<Price> price = getPrice(productId);
CompletableFuture<Stock> stock = getStock(productId);
CompletableFuture<ProductView> view = price.thenCombine(stock, (p, s) -> new ProductView(p, s));

// thenAccept / thenRun
userFuture.thenAccept(u -> cache.put(u.id(), u));
userFuture.thenRun(() -> metrics.increment("user.loaded"));
```

### Quick map
| Method | Function shape | Returns | Stream equivalent |
|---|---|---|---|
| `thenApply` | `T → R` | `CF<R>` | `map` |
| `thenCompose` | `T → CF<R>` | `CF<R>` | `flatMap` |
| `thenCombine` | `(T, U) → R` | `CF<R>` | (zip two) |
| `thenAccept` | `T → void` | `CF<Void>` | `forEach` |
| `thenRun` | `() → void` | `CF<Void>` | n/a |

### `then...` vs `then...Async`: which thread runs the callback?
| Variant | Runs on |
|---|---|
| `thenApply(fn)` | The thread that **completed the previous stage**. If the future was already complete, the **thread that calls `thenApply`**. |
| `thenApplyAsync(fn)` | A thread from `ForkJoinPool.commonPool()` |
| `thenApplyAsync(fn, executor)` | A thread from **your executor** |

### Interview-worthy nuance
- The `thenApply` vs `thenCompose` question is the same idea as `map` vs `flatMap` (Q39) and `Optional.map` vs `Optional.flatMap`. Saying that shows you see the pattern.
- With non-async `then...`, a slow callback can run on and block a thread you didn't expect, for example an HTTP client's I/O thread. Use the `Async` version with your own executor for heavy callbacks.

---

## Q18: How do you run many tasks in parallel and wait for all (or the first) of them? (`allOf` / `anyOf`)

### Short answer
- `CompletableFuture.allOf(cf1, cf2, ...)` completes when **all** of them are done. It returns `CompletableFuture<Void>`, so you read each result from the original futures afterwards.
- `CompletableFuture.anyOf(cf1, cf2, ...)` completes when the **first** one finishes. It returns `CompletableFuture<Object>` (you need a cast).

### Classic example: call several services at the same time
```java
ExecutorService pool = Executors.newFixedThreadPool(10);

CompletableFuture<User>     userF    = CompletableFuture.supplyAsync(() -> userApi.get(id), pool);
CompletableFuture<Orders>   ordersF  = CompletableFuture.supplyAsync(() -> orderApi.get(id), pool);
CompletableFuture<Payments> paymentF = CompletableFuture.supplyAsync(() -> paymentApi.get(id), pool);

Dashboard d = CompletableFuture.allOf(userF, ordersF, paymentF)
    .thenApply(v -> new Dashboard(userF.join(), ordersF.join(), paymentF.join()))   // join() won't block here: all are done
    .join();
```
Total time ≈ the **slowest** call, not the sum of all three.

### A list of futures → a future of a list
```java
List<CompletableFuture<Price>> futures = productIds.stream()
    .map(pid -> CompletableFuture.supplyAsync(() -> priceApi.get(pid), pool))
    .toList();   // Collect first! This starts all tasks.

List<Price> prices = CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
    .thenApply(v -> futures.stream().map(CompletableFuture::join).toList())
    .join();
```
Important: if you write `.map(supplyAsync).map(join)` in **one** stream, each `join` waits before the next task even starts, so everything runs **one after another**. Collect the futures into a list first, then join.

### `anyOf`: take the fastest answer
```java
CompletableFuture<Object> fastest = CompletableFuture.anyOf(
    CompletableFuture.supplyAsync(() -> mirror1.fetch(), pool),
    CompletableFuture.supplyAsync(() -> mirror2.fetch(), pool));
String data = (String) fastest.join();
```

### Interview-worthy nuance
- If **any** future in `allOf` fails, the `allOf` future fails too, but only **after all of them have finished**. It does not cancel the others.
- `anyOf` completes with the first future to finish, **even if that one failed**.

---

## Q19: How does exception handling work in `CompletableFuture`? (`exceptionally`, `handle`, `whenComplete`)

### Short answer
If a stage throws, the exception **skips the following `thenApply` / `thenAccept` stages** (like a `throw` skipping code) until it reaches an error-handling stage:
- `exceptionally(ex -> fallback)`: runs **only on failure** and returns a fallback value. Like `catch`.
- `handle((result, ex) -> ...)`: runs **always**, gets either the result or the exception, and returns a new value. Like `catch` + normal path together.
- `whenComplete((result, ex) -> ...)`: runs **always**, but **cannot change** the result. Like `finally`. Good for logging and metrics.

### Example
```java
CompletableFuture.supplyAsync(() -> priceApi.get(id), pool)
    .thenApply(p -> p.withTax())                         // skipped if priceApi.get fails
    .exceptionally(ex -> Price.DEFAULT)                  // fallback value
    .thenAccept(p -> render(p));

CompletableFuture.supplyAsync(() -> priceApi.get(id), pool)
    .handle((p, ex) -> ex == null ? p : Price.DEFAULT);  // both paths in one place

CompletableFuture.supplyAsync(() -> priceApi.get(id), pool)
    .whenComplete((p, ex) -> {
        if (ex != null) log.error("price failed", ex);   // result passes through unchanged
    });
```

### Comparison
| Method | Runs when | Gets | Can change the result? | Like |
|---|---|---|---|---|
| `exceptionally` | Failure only | `Throwable` | Yes (gives a fallback) | `catch` |
| `handle` | Always | result **or** `Throwable` | Yes | `catch` + normal path |
| `whenComplete` | Always | result **and** `Throwable` | No | `finally` |
| `exceptionallyCompose` (Java 12+) | Failure only | `Throwable` | Yes, with an async fallback (returns a `CF`) | async `catch` |

### The `CompletionException` wrapper
The exception you receive is usually **wrapped in `CompletionException`**. Unwrap it to see the real cause:
```java
.exceptionally(ex -> {
    Throwable cause = (ex instanceof CompletionException) ? ex.getCause() : ex;
    if (cause instanceof TimeoutException) return Price.CACHED;
    throw new CompletionException(cause);   // re-throw if you can't handle it
});
```

### `get()` vs `join()`
| | `get()` | `join()` |
|---|---|---|
| Exceptions | **Checked**: `InterruptedException`, `ExecutionException` | **Unchecked**: `CompletionException` |
| Use in lambdas / streams | Awkward (needs try/catch) | Easy |
| Timeout version | `get(timeout, unit)` | No (use `orTimeout`) |

### Interview-worthy nuance
- If nobody handles the error and nobody calls `join()` / `get()`, the **exception is lost without any log**. Always end a fire-and-forget chain with `exceptionally` or `whenComplete` that logs it.
- `whenComplete` with an exception keeps the future **failed**. It only looks; it doesn't recover.

---

## Q20: Which thread pool does `CompletableFuture` use, and how do you handle timeouts?

### Short answer
Without an executor argument, `supplyAsync` / `runAsync` / `...Async` methods use **`ForkJoinPool.commonPool()`**. That pool is shared with parallel streams across the whole JVM and has only about **one thread per CPU core**, so it is meant for **CPU work**. For blocking I/O (HTTP, DB calls), **always pass your own executor**. For timeouts, use `orTimeout` or `completeOnTimeout` (Java 9+).

### Why the default pool is risky for I/O
```java
// Bad: 50 blocking HTTP calls on a pool with ~7 threads (8-core machine)
ids.forEach(id -> CompletableFuture.supplyAsync(() -> http.get(id)));
// → only ~7 run at a time; parallel streams elsewhere in the app also stall
```

```java
// Good: a dedicated, sized, named pool for I/O
ExecutorService ioPool = Executors.newFixedThreadPool(50);
CompletableFuture.supplyAsync(() -> http.get(id), ioPool);

// Java 21+: virtual threads, one per task, cheap to block
ExecutorService vt = Executors.newVirtualThreadPerTaskExecutor();
CompletableFuture.supplyAsync(() -> http.get(id), vt);
```

### Timeouts (Java 9+)
```java
// Fail with TimeoutException if not done in 2 seconds
priceF.orTimeout(2, TimeUnit.SECONDS)
      .exceptionally(ex -> Price.DEFAULT);

// Or complete with a default value on timeout
priceF.completeOnTimeout(Price.DEFAULT, 2, TimeUnit.SECONDS);

// Java 8 (no orTimeout): block with a timeout
Price p = priceF.get(2, TimeUnit.SECONDS);   // throws TimeoutException
```
Note: a timeout **only completes the future**. The task itself keeps running in its thread; it is not stopped.

### Interview-worthy nuance
- In Spring, the request thread and the `@Async` pool are separate. Pass a Spring-managed `Executor` (for example `ThreadPoolTaskExecutor`) so threads have names, limits and metrics.
- Thread-local data such as the MDC logging context or the Spring `SecurityContext` is **not** carried to the async thread by default. You need to copy it (for example with a `TaskDecorator`).
- Interview line: "`CompletableFuture` with the default pool is fine for CPU work. For anything that blocks, give it a dedicated executor, add a timeout, and handle exceptions at the end of the chain."

---

# Section 5: Java Memory Model (JMM) & CPU-Level Concurrency

## Q21: Explain the Java Memory Model (JMM) — what does "happens-before" actually guarantee at the CPU level?

### Short answer
The JMM defines the **rules for when one thread's writes become visible to another thread's reads**. "Happens-before" is a formal ordering: if action A happens-before action B, then A's effects are guaranteed visible to B — the JVM/CPU can't reorder them across that boundary.

### Why we need JMM
Modern CPUs and compilers **reorder memory operations** for performance:
- CPU has **store buffers**, **read caches**, and **out-of-order execution**.
- Compiler can **reorder independent statements** for better register allocation.

Without JMM rules, this innocent code would break:
```java
int a = 0;
boolean flag = false;

// Thread 1
a = 42;
flag = true;

// Thread 2
if (flag) {
    print(a);   // could print 0! CPU may reorder writes.
}
```

### The happens-before relationships (memorize these)

1. **Program order**: within a single thread, earlier statements happen-before later ones.
2. **Monitor lock**: unlock happens-before subsequent lock of the same monitor.
3. **Volatile**: write to a volatile field happens-before every subsequent read of that field.
4. **Thread start**: `Thread.start()` happens-before any action in the started thread.
5. **Thread join**: any action in a thread happens-before `join()` returns in another thread.
6. **Interruption**: `interrupt()` happens-before the interrupted thread detects it.
7. **Constructor**: `Object` constructor happens-before finalizer starts.
8. **Transitivity**: if A hb B and B hb C, then A hb C.

### The fix using volatile
```java
int a = 0;
volatile boolean flag = false;

// Thread 1
a = 42;
flag = true;      // volatile write — flushes prior writes to main memory
                  //  AND prevents reordering: `a=42` MUST happen before this

// Thread 2
if (flag) {       // volatile read — refreshes cache from main memory
                  //  AND prevents reordering: subsequent reads see fresh values
    print(a);     // guaranteed to print 42
}
```

### At the CPU level (x86 example)
Volatile writes translate to CPU instructions that emit **memory barriers**:
- **StoreStore barrier** before volatile write — flush store buffer
- **StoreLoad barrier** after volatile write — most expensive; forces subsequent reads to see the write
- **LoadLoad + LoadStore** around volatile reads

On x86, the total-store-order (TSO) model makes many barriers cheap or free. On ARM/POWER (weaker memory models), volatile is much more expensive.

### Interview-worthy nuance
- **Happens-before is a partial order** — not everything is ordered w.r.t. everything else. Unrelated actions can be reordered.
- **Data races** = two conflicting memory accesses without any happens-before edge between them. **All bets are off** — the JMM makes no guarantees. This is why race conditions produce weird "impossible" values.
- **Final fields** get **extra guarantees** (see Q22) — safe publication without synchronization.
- The most-cited JMM specification: **JSR-133**, authored by Doug Lea and others in 2004.

---

## Q22: Why does `final` field initialization have special JMM guarantees?

### Short answer
Because of a special JMM rule: **`final` fields are guaranteed to be fully initialized before any other thread can see the object reference** — provided the reference doesn't leak from the constructor. This enables **safe publication of immutable objects without any synchronization**.

### The problem `final` solves
Without special guarantees, the following ancient bug could happen:
```java
class Point {
    int x, y;
    Point(int x, int y) { this.x = x; this.y = y; }
}

static Point shared;

// Thread 1
shared = new Point(1, 2);

// Thread 2 (running concurrently)
Point p = shared;
if (p != null) {
    print(p.x);   // could print 0! Constructor writes might be reordered
                  // AFTER the reference publication.
}
```
JVM/CPU is free to publish `shared` before fully initializing the fields.

### With `final`
```java
class Point {
    final int x, y;
    Point(int x, int y) { this.x = x; this.y = y; }
}
```
Now the JMM guarantees:
- All `final` field writes in the constructor happen-before the object reference is visible to another thread.
- No thread can see a partially-constructed `Point` with `x=0` or `y=0`.
- **No synchronization needed** for safe publication.

### The "escape" caveat
The guarantee ONLY holds if `this` doesn't escape the constructor:
```java
class Point {
    final int x, y;
    Point(int x, int y) {
        registry.add(this);   // BAD: `this` escapes before constructor finishes
        this.x = x;           // other threads may see this write... or not
        this.y = y;
    }
}
```
Registering `this` inside the constructor breaks the guarantee — another thread could grab it from `registry` before `x` and `y` are set.

### How this enables immutable classes
`String`, `Integer`, `LocalDate`, records, etc. all rely on this. That's why:
```java
public static final String GREETING = "hello";
```
can be safely accessed from any thread with no `volatile` or `synchronized` — the JVM guarantees the object is fully initialized.

### At the CPU level
The JMM inserts a **StoreStore barrier** at the end of any constructor that writes to a `final` field. This ensures the final field writes are flushed before the constructor returns.

### Interview-worthy nuance
- This is why **immutability is a concurrency superpower** — safe publication is FREE for immutable objects.
- Records (Java 14+) automatically make components `final` — one of the reasons they're recommended for value types.
- The pre-JSR-133 memory model (Java 1.4 and earlier) did NOT have this guarantee. `String` immutability was actually broken on multi-core systems.

---

## Q23: What is false sharing and how does `@Contended` fix it?

### Short answer
**False sharing** happens when two threads modify different variables that happen to sit on the **same CPU cache line** — the cache-coherence protocol treats it as contention on the same data, killing performance. `@Contended` fixes it by **padding the variables** so they land on separate cache lines.

### The mechanics: cache lines
Modern CPUs load memory in fixed-size chunks called **cache lines** (typically 64 bytes). When any byte in a cache line is modified, the ENTIRE line is invalidated in other cores' caches — they must re-fetch it.

### The false-sharing scenario

```
Cache line (64 bytes):
  ┌─────────────────────────────────────────────────────────┐
  │ int counterA │ int counterB │ ...................       │
  │  (Thread 1)  │  (Thread 2)  │                            │
  └─────────────────────────────────────────────────────────┘

  Thread 1 (Core 1):  counterA++;
     ↓ invalidates cache line in Core 2

  Thread 2 (Core 2):  counterB++;   ← must re-fetch! Cache miss!
     ↓ invalidates cache line in Core 1

  Thread 1 again: counterA++;   ← must re-fetch! Cache miss!
```

Even though the two threads touch **different variables**, they thrash each other's caches. Performance can drop **10-100x** vs the "obvious" correct performance.

### Reproducing the problem
```java
class Counter {
    long a;   // Thread 1 increments
    long b;   // Thread 2 increments — likely same cache line as `a`!
}
```
Two threads running `a++` and `b++` in tight loops will be slower than expected due to cache-line ping-pong.

### The fix: `@Contended` (Java 8+)
```java
import jdk.internal.vm.annotation.Contended;

class Counter {
    @Contended long a;
    @Contended long b;
}
```

The JVM adds padding around each `@Contended` field, ensuring they land on separate cache lines:
```
  Cache line 1:  [padding][a][padding]   ← Thread 1 owns
  Cache line 2:  [padding][b][padding]   ← Thread 2 owns
```

Now the two counters can be updated concurrently with **no cache-coherence traffic** between them.

### The manual "hand-padded" alternative
Before `@Contended`, engineers manually padded:
```java
class PaddedLong {
    public long value;
    public long p1, p2, p3, p4, p5, p6, p7;  // 56 bytes of padding
    // Total: 64 bytes = 1 cache line
}
```
Ugly but effective. `@Contended` cleans this up.

### Real-world usage
Look at JDK source — `LongAdder`, `ConcurrentHashMap`'s counter cells, and `ForkJoinPool`'s task queues all use `@Contended` internally. This is why `LongAdder` scales better than `AtomicLong` under high contention: it splits the counter into per-thread cells that don't false-share.

### Interview-worthy nuance
- `@Contended` is in `jdk.internal.vm.annotation` — **NOT** in the public API. To use it in your code you need `-XX:-RestrictContended` (or `--add-exports` in modern Java). Most engineers use hand-padding or `LongAdder` instead.
- False sharing is subtle: **it doesn't cause bugs, just performance regressions** that only show up on multi-core hardware under load. Very hard to spot without profiling tools like Intel VTune or Linux `perf`.
- **Cache-friendly data layout** (structs of arrays vs arrays of structs) is a big topic in high-performance Java — see Netty, Chronicle, Aeron for examples.

---

# Section 6: JVM Internals — Class Loading, Memory Areas, JIT

## Q24: What happens step-by-step when JVM loads a class?

### Short answer
Class loading is a **3-phase, 6-step** process: **Loading → Linking (Verification → Preparation → Resolution) → Initialization**. Each phase can be lazy — the JVM only initializes a class when it's *actively used*.

### The 6 steps in detail

```
   1. LOADING
        │  Read .class bytes from source (disk, JAR, network, dynamic gen).
        │  ClassLoader delegation: bootstrap → platform → application → custom.
        │  Creates a Class<?> object in the heap; metadata goes to Metaspace.
        ▼
   2. LINKING - VERIFICATION
        │  Validate bytecode structure: valid opcodes, stack integrity,
        │  no illegal type conversions, final classes not subclassed, etc.
        │  Prevents malicious/corrupt bytecode from crashing the JVM.
        ▼
   3. LINKING - PREPARATION
        │  Allocate memory for static fields, set them to DEFAULT values.
        │  int → 0, boolean → false, Object → null.
        │  Note: static final constants get their real value only in Initialization.
        ▼
   4. LINKING - RESOLUTION
        │  Convert symbolic references (like "java/lang/String") into
        │  direct references (memory pointers). Can be lazy.
        ▼
   5. INITIALIZATION
        │  Run <clinit>() — the compiler-generated static initializer.
        │  Executes static blocks and static field assignments in source order.
        │  Triggered by: `new`, static field access, static method call,
        │  reflection, subclass init, Class.forName().
        ▼
   6. USING
        │  Class is now fully ready. Instances can be created.
        ▼
   7. UNLOADING (optional)
        │  If ClassLoader becomes unreachable, the loaded class can be GC'd.
        │  Bootstrap classes are never unloaded.
```

### Concrete example
```java
class Foo {
    static int x = 10;              // Preparation: x=0, Initialization: x=10
    static final int Y = 42;        // Compile-time constant — inlined!
    static { System.out.println("clinit runs"); }
}

// Nothing loaded yet
Class.forName("Foo");   // triggers Loading → Linking → Initialization → prints "clinit runs"
Foo.Y;                  // does NOT trigger init — Y was inlined at compile time
```

### Interview-worthy nuance
- **Class loaders are hierarchical** with **parent delegation**: child asks parent first, only loads itself if parent fails. This prevents `java.lang.String` from being replaced by a malicious classloader.
- **`static final` primitives and String literals** are **compile-time constants** — the compiler inlines them into calling classes. Accessing them does NOT trigger initialization of the declaring class.
- Two classes are **only "the same" if loaded by the same classloader**. Same `.class` file loaded by two classloaders → two different `Class` objects, `instanceof` fails between them. This is the root of many "ClassCastException: Foo cannot be cast to Foo" bugs.

---

## Q25: Explain the difference between Heap, Stack, Metaspace, PermGen, and Code Cache

### Short answer
JVM memory is split into regions with **different lifetimes and access patterns**:
- **Heap** — object instances (shared, GC-managed)
- **Stack** — method frames, locals, return addresses (per-thread, no GC)
- **Metaspace** — class metadata (native memory, since Java 8)
- **PermGen** — legacy pre-Java-8 equivalent of Metaspace (heap-based)
- **Code Cache** — JIT-compiled native code

### Visual layout

```
   ┌─────────────────────────── JVM Memory ────────────────────────────┐
   │                                                                    │
   │  ┌─────────────── HEAP ────────────────┐  (shared across threads) │
   │  │                                     │                          │
   │  │  ┌── Young Gen ──┐  ┌── Old Gen ─┐  │  ← all `new` objects    │
   │  │  │ Eden │ S0 │S1 │  │            │  │    live here             │
   │  │  └───────────────┘  └────────────┘  │                          │
   │  └─────────────────────────────────────┘                          │
   │                                                                    │
   │  ┌── Thread 1 Stack ──┐  ┌── Thread 2 Stack ──┐   (per-thread)   │
   │  │ frame: main()      │  │ frame: run()       │                  │
   │  │  - local vars      │  │  - local vars      │                  │
   │  │  - operand stack   │  │  - operand stack   │                  │
   │  │  - return address  │  │  - return address  │                  │
   │  └────────────────────┘  └────────────────────┘                  │
   │                                                                    │
   │  ┌── Metaspace ──┐    ┌── Code Cache ──┐    ┌── PC Reg ──┐        │
   │  │ Class metadata│    │  JIT-compiled  │    │ per-thread │        │
   │  │ Method info   │    │  native code   │    │ instr ptr  │        │
   │  │ String pool*  │    └────────────────┘    └────────────┘        │
   │  └───────────────┘                                                 │
   │  (*string pool moved to heap in Java 7)                            │
   └────────────────────────────────────────────────────────────────────┘
```

### Where each thing lives

| Data | Location | Lifetime |
|---|---|---|
| `new Object()` | Heap | Until GC'd |
| Local variables (primitives, references) | Stack | Method call |
| `static` fields | Metaspace (Java 8+) / Heap (references still) | Class lifetime |
| Class metadata (bytecode, method table) | Metaspace | Class lifetime |
| String literals (`"hello"`) | Heap (moved from PermGen in Java 7) | Until interned/GC'd |
| JIT-compiled native code | Code Cache | JVM lifetime (can be evicted) |
| Method call frames | Stack | Method call |
| `Thread` objects | Heap | Until GC'd |

### Key sizing flags
```bash
-Xms512m -Xmx4g              # Heap: initial 512MB, max 4GB
-Xss512k                     # Stack size per thread
-XX:MetaspaceSize=128m       # Metaspace initial trigger
-XX:MaxMetaspaceSize=512m    # Metaspace cap (default: unlimited!)
-XX:ReservedCodeCacheSize=240m  # Code cache size
```

### Interview-worthy nuance
- **`StackOverflowError`** = stack full (deep recursion). **`OutOfMemoryError: Java heap space`** = heap full.
- **`OutOfMemoryError: Metaspace`** = too many classes loaded (common in app servers hot-reloading WARs).
- **`OutOfMemoryError: unable to create new native thread`** = OS-level thread limit, NOT JVM heap.
- **Escape analysis** (see Q28) can move some objects from heap to stack.

---

## Q26: Why did Java 8 replace PermGen with Metaspace?

### Short answer
**PermGen was fixed-size and hard to tune** — you had to guess the max class-metadata size at startup, and app servers with hot-redeploys would leak classes until PermGen exploded. Metaspace uses **native memory that grows dynamically**, eliminating the guess.

### The problems with PermGen
1. **Fixed max size** (`-XX:MaxPermSize=256m`) — set too low, get `OutOfMemoryError: PermGen space`; set too high, waste heap.
2. **Shared with heap** — reduced heap available to your app.
3. **Poor GC** — classes were rarely unloaded even when their ClassLoaders were unreachable, causing "PermGen leaks" in Tomcat/JBoss hot-reload scenarios.
4. **Complex tuning** — no clear guidance on the right size.
5. **String pool lived in PermGen (pre-Java-7)** — `String.intern()` could exhaust PermGen unexpectedly.

### What Metaspace changed
- Class metadata now lives in **native memory** (outside the JVM heap).
- **No default max size** — grows as needed, bounded only by system RAM.
- **Faster class unloading** — when a ClassLoader dies, its metaspace region is freed immediately.
- Configurable ceiling via `-XX:MaxMetaspaceSize=<n>` (recommended in production to prevent runaway growth).

### Timeline of related changes
```
Java 6:   Interned strings in PermGen.
Java 7:   Interned strings moved to heap (fixes String.intern() OOM).
Java 8:   PermGen removed entirely. Metaspace introduced.
```

### Interview-worthy nuance
- **Metaspace can still OOM** in classloader-leak scenarios (frameworks like Groovy that generate lots of runtime classes). Always set `-XX:MaxMetaspaceSize` in production.
- The JVM triggers a GC when Metaspace usage exceeds `MetaspaceSize` (initial high-water mark, not a hard cap). Tune this to reduce GC frequency.
- **`OutOfMemoryError: Metaspace`** is a classic symptom of a **ClassLoader leak** — usually a `static` field in an older-loaded class holding a reference to a newly-loaded class, preventing the new ClassLoader from being GC'd.

---

## Q27: How does the JIT compiler decide when to compile a method?

### Short answer
The JVM starts by **interpreting bytecode**, tracks execution frequency via **counters**, and when a method (or loop) becomes "hot" enough, the **JIT compiles it to native code**. Modern HotSpot uses **tiered compilation** with a fast compiler (C1) and an optimizing compiler (C2).

### The tiered compilation flow

```
       ┌─────────────────┐
       │  Interpreter    │  ← always starts here (fast startup)
       │  (Tier 0)       │
       └────────┬────────┘
                │  method invocation counter or
                │  loop back-edge counter passes threshold
                ▼
       ┌─────────────────┐
       │  C1 (Tier 1-3)  │  ← quick compile, light optimization,
       │  "client"       │    starts collecting profiling data
       └────────┬────────┘
                │  method still hot + rich profile data available
                ▼
       ┌─────────────────┐
       │  C2 (Tier 4)    │  ← slow compile, aggressive optimization
       │  "server"       │    (inlining, escape analysis, loop unrolling,
       └─────────────────┘    branch prediction, vectorization)

       (If C2's assumption breaks → DEOPTIMIZATION → back to interpreter)
```

### The counters
- **Invocation counter** — increments each time the method is called.
- **Back-edge counter** — increments each time a loop iterates (catches hot loops in a cold method — enables **on-stack replacement / OSR**).
- Thresholds are set by `-XX:CompileThreshold=10000` (default varies by tier).

### C1 vs C2 tradeoffs

| Compiler | Compile speed | Native code quality | When it's used |
|---|---|---|---|
| C1 (client) | Fast | Basic optimizations | Startup & short-lived methods |
| C2 (server) | Slow | Aggressive optimizations | Long-running "hot" methods |

### Deoptimization
C2 makes **speculative optimizations** based on observed behavior:
- "This virtual method call always resolves to `SubclassA.foo()` → inline it."
- "This branch is never taken → skip it."

If reality later contradicts an assumption (e.g., a new subclass appears), the JVM **deoptimizes** — throws away the compiled code and reverts to interpretation, then eventually recompiles with updated assumptions.

### Useful flags
```bash
-XX:+PrintCompilation           # log every JIT compile
-XX:+PrintInlining              # what got inlined
-XX:-TieredCompilation          # disable C1, use only C2 (rarely needed)
-XX:CompileThreshold=10000      # invocations before compile
```

### Interview-worthy nuance
- **Warm-up matters** — a JVM benchmark's first N iterations run interpreted; only later measurements reflect JIT-compiled performance. This is why **JMH** enforces warm-up cycles.
- **OSR (On-Stack Replacement)** is why a single `while(true)` loop in `main()` still gets JIT-compiled without needing the method to return.
- The JVM stores compiled code in the **Code Cache** — if it fills up, further compilation stops (severe performance regression). Monitor with `-XX:ReservedCodeCacheSize`.

---

## Q28: What is escape analysis and how does it enable stack allocation of objects?

### Short answer
**Escape analysis** is a JIT optimization that determines whether an object's lifetime is **confined to a single method** (doesn't "escape"). If so, the JVM can **allocate it on the stack instead of the heap** — eliminating GC pressure entirely.

### The three levels of escape

```
   1. NoEscape         → object never leaves the method
                         → CAN be stack-allocated / scalar-replaced
                         → CAN eliminate synchronization

   2. ArgEscape        → object passed as arg to another method,
                         but doesn't escape that method either
                         → still eligible for optimization

   3. GlobalEscape     → object stored in a static/instance field,
                         or returned to caller
                         → MUST be heap-allocated
```

### Concrete example

```java
public int calculate(int x) {
    Point p = new Point(x, x * 2);   // does p escape?
    return p.x + p.y;                 // no — never leaves method
}
```

Escape analysis sees `p` doesn't escape. The JIT can:
1. **Stack allocation**: allocate `Point` on stack (auto-freed on return).
2. **Scalar replacement** (even better): eliminate the object entirely — treat `p.x` and `p.y` as two local `int` variables directly.

Result: **zero heap allocation, zero GC pressure**.

### When escape analysis FAILS

```java
static List<Point> globalList = new ArrayList<>();

public void bad(int x) {
    Point p = new Point(x, x * 2);
    globalList.add(p);               // p escapes to static field → GlobalEscape
}
```
`p` must live beyond the method → heap allocation required.

### Sync elimination

Escape analysis also enables **lock elimination**:
```java
public String concat(String a, String b) {
    StringBuffer sb = new StringBuffer();  // never escapes
    sb.append(a);   // append() is synchronized on `sb`
    sb.append(b);
    return sb.toString();
}
```
Since `sb` is thread-local (never escapes), the JIT **removes the synchronization entirely** — no lock overhead.

### Enabling / debugging
```bash
-XX:+DoEscapeAnalysis        # enabled by default in HotSpot
-XX:+EliminateAllocations    # enable scalar replacement
-XX:+PrintEscapeAnalysis     # debug info
```

### Interview-worthy nuance
- Escape analysis is why **short-lived objects are essentially free** in modern JVMs. The old "avoid `new`" performance advice is outdated.
- It's why **StringBuilder in local scope is as fast as manual char manipulation** — the JIT eliminates the object.
- It's why **autoboxing inside a hot loop** isn't always a disaster: if the boxed `Integer` doesn't escape, it can be scalar-replaced back to an `int`.

---

# Section 7: Garbage Collection & Memory Troubleshooting

## Q29: Compare Serial, Parallel, CMS, G1, ZGC, Shenandoah — when would you choose each?

### Short answer
Each GC picks a different point on the **throughput vs latency vs footprint** triangle. Modern default is **G1**; for sub-millisecond pauses on large heaps, use **ZGC** or **Shenandoah**.

### The comparison matrix

| GC | Pause time | Throughput | Heap size | Threads | When to use |
|---|---|---|---|---|---|
| **Serial** | High | Low | Small (<100MB) | Single | Client apps, tiny heaps, embedded |
| **Parallel** | High | **Highest** | Small-Medium | Multi | Batch jobs — throughput-only, no user waiting |
| **CMS** (deprecated) | Low | Medium | Medium (~4GB) | Multi | Web apps pre-Java-9. Removed in Java 14. |
| **G1** (default since Java 9) | Medium-Low | High | Medium-Large (4-64GB) | Multi | General purpose, mixed workloads |
| **ZGC** | **Sub-ms** | High | Very Large (up to TB) | Multi | Latency-critical (trading, real-time) |
| **Shenandoah** | **Sub-ms** | High | Very Large | Multi | Similar to ZGC, Red Hat's offering |

### Quick descriptions

**Serial GC** (`-XX:+UseSerialGC`)
- Single-threaded. Stops all app threads during GC.
- Simple, low memory overhead.
- Suitable ONLY for tiny apps.

**Parallel GC** (`-XX:+UseParallelGC`)
- Multi-threaded stop-the-world.
- Maximum throughput — but pauses can be **seconds** on large heaps.
- Default in Java 8. Great for batch/ETL jobs.

**CMS — Concurrent Mark Sweep** (`-XX:+UseConcMarkSweepGC`, **removed in Java 14**)
- Mostly concurrent with app threads — short pauses.
- Suffered from fragmentation (no compaction).
- Superseded by G1.

**G1 — Garbage First** (`-XX:+UseG1GC`, default since Java 9)
- Divides heap into ~2048 **regions** (typically 1-32 MB each).
- Collects the region with the most garbage first (hence "Garbage First").
- **Predictable pause target**: `-XX:MaxGCPauseMillis=200` (default).
- Handles multi-GB heaps well.

**ZGC** (`-XX:+UseZGC`, GA since Java 15)
- **Sub-millisecond pauses regardless of heap size** (10 GB or 10 TB).
- Uses colored pointers + load barriers for concurrent relocation.
- Slightly higher CPU overhead, but pause times are nearly constant.

**Shenandoah** (`-XX:+UseShenandoahGC`, GA in Java 15)
- Similar goals to ZGC (sub-ms pauses).
- Uses **Brooks pointers** (forwarding pointers on each object).
- Developed by Red Hat, included in OpenJDK.

### How to choose
```
   Heap < 1GB?              → Parallel or Serial
   Throughput-critical?     → Parallel
   Latency-sensitive        → G1 (default choice)
   Heap > 32GB or need
   consistent sub-10ms      → ZGC or Shenandoah
```

### Interview-worthy nuance
- **G1 is the sane default** for 99% of modern apps. Only tune away if you have measured evidence.
- **CMS was removed** in Java 14 — don't recommend it. If interviewer asks about it, mention it's deprecated.
- ZGC/Shenandoah trade a bit of throughput for **massive latency wins**. They also require **larger heaps** (headroom for concurrent collection).

---

## Q30: What is the generational hypothesis and why does it work?

### Short answer
**Most objects die young.** Empirical observation: the vast majority of objects created in a program become unreachable shortly after allocation. GCs exploit this by **splitting the heap into "young" and "old" generations** and collecting them differently — cheaply and frequently for young, expensively but rarely for old.

### The observation (in production JVMs)

```
Object lifetime distribution (typical):

  Age (bytes allocated after object)
    0 ────────────────────────────────────────────────────
        │ █████████████████████████████████ ~90% die here (young)
        │
        │ ██                                 ~8% survive to middle age
        │ █                                 ~2% survive long term (old gen)
```

- Short-lived: request-scoped objects, temp strings, iterators, boxed values.
- Long-lived: caches, config, thread-local state, connection pools.

### The heap structure

```
   Young Generation (small, collected often)
   ┌───────────────────────────────────────────────────┐
   │  Eden  │  Survivor 0  │  Survivor 1  │             │
   │ (new)  │              │              │             │
   └───────────────────────────────────────────────────┘
                                     ↓ (aged objects promoted)
   Old Generation (large, collected rarely)
   ┌───────────────────────────────────────────────────┐
   │                                                    │
   │  Long-lived objects                                │
   │                                                    │
   └───────────────────────────────────────────────────┘
```

- **Eden**: where all new objects are allocated.
- **Survivor 0/1**: two smaller spaces used to shuttle survivors during young GC.
- **Old Gen**: objects that survived enough young GCs get **promoted** here.

### Why this design is efficient

1. **Cheap young GC**: since 90% of Eden is garbage, copying the 10% survivors to Survivor space is fast. No mark step needed on the dead objects.
2. **Rare old GC**: old gen fills slowly (only promoted objects). Expensive full GC only needed occasionally.
3. **Cache-friendly allocation**: Eden is a **bump-the-pointer** arena — allocation is 2 machine instructions (increment pointer, check bounds). Faster than malloc.
4. **Better locality**: young objects live together in Eden — good for CPU cache.

### The tenuring process

```
1. Object allocated in Eden.
2. Young GC runs:
   - Live objects in Eden + Survivor0 copied to Survivor1.
   - Object's "age" counter incremented.
3. Repeat.
4. Once age exceeds -XX:MaxTenuringThreshold (default ~15),
   object is promoted to Old Gen.
```

### Interview-worthy nuance
- The generational hypothesis **fails** for some workloads: bulk-load caches, in-memory databases, huge working sets. For these, ZGC (which is generational since Java 21) or a very large young gen may work better.
- **Premature promotion** = objects promoted to old gen before they die → increases old gen GC frequency. Fix: enlarge Young Gen (`-Xmn`).
- **Card tables** track old→young pointer references so young GC doesn't need to scan the entire old gen for roots. Critical to making young GC cheap.

---

## Q31: Walk through a minor GC and a major GC step-by-step

### Short answer
- **Minor GC** (Young GC): copies live objects from Eden + one Survivor space to the other Survivor space, promotes aged objects to Old Gen. Fast, frequent.
- **Major GC** (Old GC / Full GC): reclaims Old Gen, sometimes the entire heap. Slow, rare.

### Minor GC step-by-step

```
  Initial state:
  ┌─────────── Eden ───────────┐  ┌── S0 ──┐  ┌── S1 ──┐
  │ [A] [B] [C] [D] [E] [F]     │  │ (empty)│  │ (empty)│
  └─────────────────────────────┘  └────────┘  └────────┘

  Live: A, C, E   |  Dead: B, D, F

Step 1: STW pause begins (all app threads stop).

Step 2: Roots identified (thread stacks, static refs, JNI refs, card table).

Step 3: Reachable objects from Eden + S0 traced.
        Live objects copied to S1 (with age++ counter).

  ┌─────────── Eden ───────────┐  ┌── S0 ──┐  ┌── S1 ────┐
  │ (will be cleared)           │  │(empty) │  │ [A][C][E]│
  └─────────────────────────────┘  └────────┘  └──────────┘

Step 4: Objects with age > MaxTenuringThreshold promoted to Old Gen.

Step 5: Eden and S0 marked as empty (no explicit deletion — they'll be
        overwritten by new allocations).

Step 6: S0 and S1 roles swap (S1 becomes the "from" space next time).

Step 7: STW pause ends. App threads resume.
```

**Duration**: typically 10-100 ms for a heap of a few GB with Parallel/G1.
**Frequency**: every few seconds under normal load.

### Major GC step-by-step (simplified for CMS/G1)

```
Step 1: Initial Mark (STW) — very short.
        Mark objects directly reachable from GC roots.

Step 2: Concurrent Marking — runs alongside app.
        Trace the reference graph, marking all reachable old-gen objects.

Step 3: Final Mark / Remark (STW) — short.
        Catch up on any references changed by app threads during concurrent marking.

Step 4: Concurrent Cleanup — runs alongside app.
        - CMS: sweeps (deletes) unmarked objects.
        - G1: evacuates (copies) survivors from high-garbage regions,
              then reclaims those regions.

Step 5: (For non-compacting GCs) fragmentation accumulates — may trigger a
        FULL GC compaction pause eventually.
```

### What triggers each

| GC Type | Trigger |
|---|---|
| Minor GC | Eden fills up |
| Major GC (CMS/G1) | Old Gen usage crosses threshold (`-XX:CMSInitiatingOccupancyFraction`, default ~70%) |
| Full GC | Old Gen fills before concurrent GC completes; `System.gc()` called; Metaspace fills |

### The dreaded "Full GC"

A **Full GC** stops the world and collects the entire heap (young + old + metaspace). Can pause the JVM for **seconds** on multi-GB heaps.

Common causes:
- **Promotion failure**: young GC tries to promote an object to old gen, but old gen has no space.
- **Concurrent mode failure**: CMS/G1 concurrent cycle can't finish before old gen fills.
- **Explicit `System.gc()`** (best avoided in production; use `-XX:+DisableExplicitGC`).
- **Metaspace full**.

### Interview-worthy nuance
- Modern G1 tries **very hard** to avoid Full GCs by triggering concurrent cycles early enough. If you see Full GCs in production, your heap is too small OR your concurrent GC can't keep up.
- **Stop-the-world pauses hide behind averages**. A P99 latency spike almost always correlates with GC. Monitor `-Xlog:gc*` output.

---

## Q32: What are GC roots?

### Short answer
**GC roots** are references that the GC treats as **always reachable** — the starting points for the reachability trace. An object is "alive" if and only if some GC root can reach it via a chain of references.

### The main categories of GC roots

```
   Type                          Where they live               Example
   ───────────────────────────   ──────────────────────────    ─────────────────────

   1. Thread Stack References    Local variables & args        for (int i=0; ...)
                                 in each active method frame     Person p = ...;

   2. Static Fields              Loaded classes in Metaspace   class Config {
                                                                  static Cache cache;
                                                                }

   3. JNI References             Native code holding refs      JNI global refs from
                                 via JNI global handles          C/C++ interop

   4. Synchronization Monitors   Objects currently locked      synchronized(obj) { ... }

   5. Thread Objects             Live Thread instances         new Thread(...).start()

   6. System Classes             Bootstrap classloader         String.class, etc.
                                 classes never unload

   7. JVM Internal Structures    ClassLoader references,       Never GC'd until JVM exit
                                 exception handlers, etc.
```

### How reachability works

```
      GC Roots (always alive)
    ┌───────┬────────┬─────────┐
    │Static │ Stack  │  JNI    │
    │ Field │  Var   │ handle  │
    └───┬───┴───┬────┴────┬────┘
        │       │         │
        ▼       ▼         ▼
      Obj1    Obj2      Obj3       ← reachable (marked live)
        │       │
        ▼       ▼
      Obj4    Obj5                 ← reachable (via Obj1, Obj2)

      Obj6    Obj7                 ← NOT reachable → garbage
```

The GC's mark phase does a **BFS/DFS from all GC roots**, marking every visited object as live. Unmarked objects are garbage.

### Classic memory-leak patterns from GC roots

**1. Static field caching**
```java
class Cache {
    static Map<String, HeavyObject> cache = new HashMap<>();
    // If you never remove entries, cache grows forever.
    // The static field is a GC root — nothing can be reclaimed.
}
```

**2. Long-lived thread + local reference**
```java
Thread daemon = new Thread(() -> {
    HeavyObject h = new HeavyObject();
    while (true) { doWork(); }  // h stays alive forever via thread stack
});
```

**3. Unregistered listener**
```java
button.addClickListener(new MyListener(largeContext));
// If you forget to removeListener(), largeContext leaks
// via button (which is reachable) → listener → context.
```

### Interview-worthy nuance
- `ThreadLocal` variables live on the `Thread` object, which is a GC root. In thread pools where threads are reused, **ThreadLocals that aren't cleaned up leak indefinitely** — huge cause of leaks in Tomcat/Spring apps.
- Use **Eclipse MAT's "path to GC roots"** feature to find leaks. It shows why a suspected-leaked object is still reachable.
- **Weak/Soft/Phantom references** (Q34) provide "conditional reachability" — refs that don't count as GC roots.

---

## Q33: How does G1's Remembered Set (RSet) enable region-based collection?

### Short answer
G1 divides the heap into ~2048 **regions** and wants to collect any subset of regions independently. But an object in region A might reference an object in region B. Without help, G1 would need to scan the **entire heap** to find such cross-region references. The **Remembered Set (RSet)** solves this by keeping a **per-region index of "who points to me from other regions."**

### The problem

```
Region A          Region B            Region C
┌──────────┐     ┌──────────┐        ┌──────────┐
│  Obj X   │────▶│  Obj Y   │        │  Obj Z   │
│          │     │          │        │          │
└──────────┘     └──────────┘        └──────────┘

If we want to collect Region B, we need to know:
  "Is Obj Y still reachable?"

Without scanning the entire heap, how do we know that Obj X (in Region A)
references Obj Y (in Region B)?
```

### The solution: RSet per region

Each region maintains an **RSet** — a list of card-table entries pointing into this region:

```
Region B's RSet:
  ┌────────────────────────────────┐
  │ Region A, card 12 → Obj Y      │  ← "Obj X (in region A, card 12) points here"
  │ Region D, card 3  → Obj Y      │
  │ Region E, card 7  → Obj Y2     │
  └────────────────────────────────┘
```

When collecting Region B, G1 checks Region B's RSet to find all external references pointing INTO Region B. Only those specific card regions need to be scanned — not the whole heap.

### How RSets are populated (write barriers)

Every reference assignment `objA.field = objB` triggers a **write barrier**:
```
If objA and objB are in different regions:
  Add "objA's location" to objB's region's RSet.
```

The write barrier is cheap (a few CPU instructions), but its cumulative cost is one of G1's overhead components.

### The card table

To keep RSets compact, they don't track individual objects — they track **cards** (typically 512-byte chunks). An RSet entry means "somewhere in card X of region A, there's a pointer to this region."

During collection, only cards mentioned in the RSet are scanned to find the actual pointers.

### Why this enables "Garbage First"

Because G1 can collect any subset of regions independently, it can pick the regions with the **most garbage first** — maximizing bytes reclaimed per unit of pause time. This is the origin of the name **G1 = Garbage First**.

### Interview-worthy nuance
- **RSet maintenance is expensive** — it's why G1 has slightly lower throughput than Parallel GC (which doesn't need RSets since it does full-heap collections).
- **Humongous objects** (>50% of a region) get special treatment — allocated in contiguous humongous regions, always live during young GC.
- ZGC and Shenandoah **don't use RSets** — they use load barriers and forwarding pointers for a fundamentally different approach.

---

## Q34: SoftReference vs WeakReference vs PhantomReference — with real use cases

### Short answer
Java has three "non-strong" reference types that let the GC reclaim objects at different urgency levels:
- **SoftReference**: reclaimed only when heap is low → **memory-sensitive caches**
- **WeakReference**: reclaimed at next GC cycle → **canonicalizing maps, listener registries**
- **PhantomReference**: never dereferenceable; used for **post-mortem cleanup** (replacement for `finalize()`)

### Reference strength hierarchy

```
   Strong  ────► Never collected (until unreferenced)
   Soft    ────► Collected only when JVM would OOM
   Weak    ────► Collected at next GC cycle
   Phantom ────► Already collected; you're just notified when
```

### SoftReference — memory-sensitive caching

```java
SoftReference<Image> cached = new SoftReference<>(loadImage(url));

// later...
Image img = cached.get();
if (img == null) {
    img = loadImage(url);   // GC reclaimed it under memory pressure
    cached = new SoftReference<>(img);
}
```

**Behavior**: JVM keeps SoftReferences as long as possible. Only clears them when heap is nearly full (right before throwing OOM).

**Real use**: Image caches, computed-result caches, class metadata caches. **`WeakHashMap`** is often the WRONG choice for caching — it clears aggressively; use `Caffeine` or `SoftReference`-based cache instead.

### WeakReference — canonicalizing / listener maps

```java
Map<Person, ExtraInfo> extra = new WeakHashMap<>();
extra.put(person, new ExtraInfo(...));

// If nothing else references `person`, GC will remove it from the map.
```

**Behavior**: cleared at the very next GC that finds it weakly-reachable.

**Real uses**:
- **`WeakHashMap`**: annotations, class metadata that shouldn't prevent class unloading.
- **`ThreadLocal.ThreadLocalMap`**: uses weak references to keys so unreferenced `ThreadLocal` instances can be GC'd.
- **Listener registries** where you don't want the listener registration to keep the listener alive.

### PhantomReference — cleanup after death

```java
ReferenceQueue<MyResource> queue = new ReferenceQueue<>();
PhantomReference<MyResource> ref = new PhantomReference<>(resource, queue);

// In a cleanup thread:
Reference<?> r = queue.remove();   // blocks until resource is GC'd
freeNativeMemory();                // clean up native resources
```

**Behavior**: `get()` **always returns null**. The object is already unreachable; PhantomReference is just a **notification mechanism**.

**Real uses**:
- **Modern replacement for `finalize()`** (which is deprecated in Java 9, removed in Java 18+).
- **`java.lang.ref.Cleaner`** (Java 9+) is built on PhantomReference — used by `DirectByteBuffer` to free native memory.
- Native resource cleanup (file handles, sockets, off-heap memory).

### Comparison table

| | SoftReference | WeakReference | PhantomReference |
|---|---|---|---|
| Cleared by GC | Only under memory pressure | At next GC | Object already gone at time of notify |
| `get()` returns | The object (until cleared) | The object (until cleared) | Always `null` |
| Use case | Memory-sensitive cache | Canonicalizing map, listener refs | Cleanup callbacks |
| Requires ReferenceQueue | Optional | Optional | **Required** |

### Interview-worthy nuance
- **`finalize()` is dead**. Use `Cleaner` + PhantomReference.
- **SoftReference is unpredictable** — different JVMs treat memory pressure differently. Prefer size-bounded caches (Caffeine's `maximumSize()`) over softref caches.
- **WeakHashMap has a subtle bug potential**: entries can disappear between two `get()` calls without warning. Not safe for iteration.

---

## Q35: How would you diagnose a memory leak in a production JVM?

### Short answer
1. **Detect** with monitoring (heap usage grows monotonically, Full GCs get frequent).
2. **Capture** a heap dump (`jmap -dump` or `-XX:+HeapDumpOnOutOfMemoryError`).
3. **Analyze** in Eclipse MAT: look at **dominator tree** and **"path to GC roots"** to find who's holding what.
4. **Fix** the root cause (usually a static collection, ThreadLocal, or listener not removed).

### Step-by-step diagnostic playbook

**Step 1: Confirm it's a leak (not just growth)**
```bash
jstat -gcutil <pid> 5000     # print GC stats every 5s
```
Signs of a leak:
- Old Gen usage keeps climbing after Full GCs.
- Full GC frequency increases over time.
- Eventually: `OutOfMemoryError: Java heap space`.

**Step 2: Capture a heap dump**
```bash
# On demand:
jmap -dump:live,format=b,file=heap.hprof <pid>

# Or auto-dump on OOM (SET THIS IN PRODUCTION):
-XX:+HeapDumpOnOutOfMemoryError
-XX:HeapDumpPath=/var/log/app/heap.hprof
```

**Step 3: Analyze with Eclipse MAT**

Load the `.hprof` file into **Eclipse Memory Analyzer**. Key views:

- **Dominator Tree**: shows objects sorted by "retained heap" (how much memory would be freed if this object were GC'd). The top of the list is usually the leak source.
- **Histogram**: number of instances per class. Suspicious if a class has millions of instances.
- **Path to GC Roots**: for a suspected leak, shows the chain of references keeping it alive.
- **Leak Suspects Report**: MAT's automatic analysis flags common leak patterns.

**Step 4: Common culprits**

| Symptom | Likely cause |
|---|---|
| `HashMap` / `ArrayList` with millions of entries | Unbounded cache, missing eviction |
| Threads with big local retention | ThreadLocal not cleared in pool thread |
| ClassLoader instances not GC'd | App-server hot-reload leak |
| `char[]` / `byte[]` at the top | Log accumulation, huge strings |
| `DirectByteBuffer` growing | Off-heap memory leak (Netty, NIO) |

### Live analysis tools

```bash
jcmd <pid> GC.class_histogram     # class-by-class instance counts (live)
jcmd <pid> Thread.print           # thread dump (find stuck/waiting threads)
jcmd <pid> VM.native_memory       # native memory tracking (needs -XX:NativeMemoryTracking)
jstack <pid>                      # thread dump alternative
jvisualvm / jconsole              # visual live monitoring
```

### Modern alternatives
- **JFR (Java Flight Recorder)** — records events over time with tiny overhead. `-XX:StartFlightRecording=duration=5m,filename=recording.jfr`
- **JMC (Java Mission Control)** — analyzes JFR files.
- **Async profiler** — sampling profiler for hot allocation sites.

### Interview-worthy nuance
- **Enable heap dump on OOM in production** — the dump is often your only way to diagnose an intermittent leak.
- Heap dumps can be **huge** (equal to heap size) and take **minutes** to write — pausing the JVM. Have a plan for space and time.
- **A leak in Metaspace** (not heap) usually means a **ClassLoader leak** — a static field or thread holding a reference to an older-loaded class, preventing the ClassLoader from being GC'd.

---

## Q36: What is a "stop-the-world" pause and how do concurrent GCs minimize it?

### Short answer
A **stop-the-world (STW) pause** is when the JVM halts ALL application threads to safely perform GC work. Concurrent GCs (G1, ZGC, Shenandoah) do most of their work **alongside** the app, keeping STW pauses down to milliseconds.

### Why STW exists
Some GC operations need a **consistent snapshot** of memory. If the app is mutating references while GC is scanning, the GC can miss objects (or worse, corrupt state).

Historically, ALL GC work happened in an STW pause:
- Serial GC: entire GC is STW.
- Parallel GC: entire GC is STW (just runs in parallel across threads).

### STW pauses vs pauseless illusion

```
                    Time →

Serial:      [====== STW ======] [====== STW ======]   ← long, infrequent
Parallel:    [=STW=] [=STW=] [=STW=]                    ← shorter, more frequent
G1:          [S]  [concurrent...][S]  [S] [conc.][S]    ← very short STW + concurrent phases
ZGC:         [.] [......concurrent......] [.]           ← <1ms STW even for TB heaps
```

### How concurrent GCs reduce STW

**G1's technique**:
1. **Initial Mark (STW)** — brief, marks roots.
2. **Concurrent Marking** — traces the graph WHILE the app runs.
3. **Final Mark (STW)** — brief, catches recent mutations.
4. **Cleanup / Evacuation (STW)** — copies survivors, reclaims regions.

Only steps 1, 3, 4 are STW — and each is short (<50ms typically).

**ZGC's technique** (even more aggressive):
- Uses **colored pointers**: some bits of the pointer encode GC state.
- Uses **load barriers**: every reference read checks these bits and can trigger relocation on the fly.
- Result: **object relocation happens CONCURRENTLY** — no STW for it.
- Only very short STW phases for root scanning.

### The "safepoint" problem
Even a "concurrent" GC needs some STW moments. To pause all threads safely, they must reach a **safepoint** — a known-good state where the JVM knows all thread stack contents.

Threads reach safepoints at:
- Method returns
- Loop back-edges (in some JITs)
- Native call boundaries

A thread running a tight loop without safepoints can **delay the STW pause** — this is called **time-to-safepoint (TTSP)**.

### How to minimize STW impact

```bash
# G1 tuning:
-XX:MaxGCPauseMillis=100          # target pause time (soft goal)
-XX:G1HeapRegionSize=16m          # tune region size

# ZGC:
-XX:+UseZGC                       # sub-ms pauses
-XX:+UnlockExperimentalVMOptions  # (pre-Java 15)

# Logging (KNOW YOUR PAUSES):
-Xlog:gc*:file=gc.log             # detailed GC logging
-Xlog:safepoint*                  # time-to-safepoint logging
```

### Interview-worthy nuance
- **P99 latency spikes are almost always GC pauses.** Even a "concurrent" GC has short STW phases; those show up in tail latency.
- **Sub-ms GC (ZGC/Shenandoah) doesn't mean pauseless** — it means each pause is under a millisecond. There can still be many of them.
- **Full GC is a special STW event** — it collects everything. Modern GCs try hard to avoid it; seeing Full GCs in production is a red flag.

---

# Section 8: Streams & Functional Programming

## Q37: What is a Stream? Intermediate vs terminal operations, and why are streams lazy?

### Short answer
A `Stream` is a **pipeline of operations over a sequence of elements**. It does not store data. **Intermediate** operations (`filter`, `map`, `sorted`) return a new stream and are **lazy**: they only describe the work. A **terminal** operation (`collect`, `forEach`, `count`, `findFirst`) starts the pipeline. Until a terminal operation is called, nothing runs.

### The three parts of a pipeline
```java
List<String> result = names.stream()          // 1. Source
    .filter(n -> n.length() > 3)               // 2. Intermediate (lazy)
    .map(String::toUpperCase)                  // 2. Intermediate (lazy)
    .collect(Collectors.toList());             // 3. Terminal (starts execution)
```

| Type | Returns | Examples |
|---|---|---|
| Source | `Stream<T>` | `list.stream()`, `Arrays.stream(arr)`, `Stream.of(...)`, `IntStream.range(0, n)`, `Files.lines(path)` |
| Intermediate | `Stream<R>` | `filter`, `map`, `flatMap`, `distinct`, `sorted`, `peek`, `limit`, `skip` |
| Terminal | a value or side effect | `collect`, `forEach`, `reduce`, `count`, `min`, `max`, `anyMatch`, `findFirst`, `toList()` |

### Proof that streams are lazy
```java
Stream<String> s = Stream.of("a", "b", "c")
    .filter(x -> { System.out.println("filter " + x); return true; });
// Nothing is printed yet.

s.count();   // Now "filter a", "filter b", "filter c" are printed
```

> Note: since Java 9, `count()` may skip the pipeline completely if it can compute the size directly from the source (for example, a `List` with no `filter`). Then `peek` / `map` side effects do not run. This is another reason not to rely on side effects in a stream.

### Why laziness is useful
1. **Short-circuiting**: `findFirst`, `anyMatch` and `limit` stop as soon as they have the answer. They don't process the rest.
2. **Infinite streams become possible**: `Stream.iterate(1, x -> x * 2).limit(10)` works only because of laziness.
3. **Loop fusion**: `filter` + `map` + `collect` run in **one pass** over the data, not three.

### Interview-worthy nuance
- A stream **does not change its source**. `map` creates new values; the original list stays the same.
- Intermediate operations are also split into **stateless** (`filter`, `map`) and **stateful** (`sorted`, `distinct`). See Q47.

---

## Q38: How does a stream pipeline execute internally? (vertical vs horizontal processing)

### Short answer
A stream processes elements **one at a time, vertically**: each element goes through *all* the steps before the next element starts. It does **not** run `filter` on the whole list and then `map` on the whole list. Stateful operations like `sorted` are the exception: they must see all elements before passing anything on.

### Demonstration
```java
Stream.of("one", "two", "three", "four")
    .filter(s -> { System.out.println("filter: " + s); return s.length() > 3; })
    .map(s -> { System.out.println("map:    " + s); return s.toUpperCase(); })
    .findFirst();
```
Output:
```
filter: one
filter: two
filter: three
map:    three
```
- `"four"` is **never touched**, because `findFirst` short-circuits.
- `map` runs only once, for the first element that passed the filter.

### Under the hood
- Each step in the pipeline is a `Sink`. The pipeline links them into a chain: `filterSink → mapSink → terminalSink`.
- The source `Spliterator` pushes each element into the first sink with `accept(element)`, and it travels down the chain.
- For short-circuiting operations, the terminal sink sets a "cancellation requested" flag, and the source stops pushing.
- A stateful operation like `sorted` collects all elements in a buffer, sorts them at `end()`, then pushes them downstream. This is why `sorted` **breaks** the one-at-a-time flow.

### Why order of operations matters for performance
```java
// Worse: sorts all 1M elements, then filters
list.stream().sorted().filter(x -> x > 100).collect(toList());

// Better: filter first, so fewer elements get sorted
list.stream().filter(x -> x > 100).sorted().collect(toList());
```

### Interview-worthy nuance
- Rule of thumb: **filter early, sort late, and `limit` as early as you can**.
- The JDK internal classes are `AbstractPipeline`, `ReferencePipeline`, `Sink`, and `Spliterator`. Naming them shows real depth.

---

## Q39: What is the difference between `map` and `flatMap`?

### Short answer
- `map`: **one input → one output**. `Stream<T>` → `Stream<R>`.
- `flatMap`: **one input → zero or more outputs**, then **flattens** them into a single stream. Each element is mapped to a `Stream<R>`, and all those streams are joined.

### Example
```java
List<List<Integer>> nested = List.of(List.of(1, 2), List.of(3), List.of(4, 5));

nested.stream().map(List::stream);        // Stream<Stream<Integer>>  (nested, usually not what you want)
nested.stream().flatMap(List::stream);    // Stream<Integer>: 1, 2, 3, 4, 5
```

### Common real uses
```java
// All words from all lines
List<String> words = lines.stream()
    .flatMap(line -> Arrays.stream(line.split("\\s+")))
    .toList();

// All orders of all customers
List<Order> orders = customers.stream()
    .flatMap(c -> c.getOrders().stream())
    .toList();

// Drop empty Optionals (Java 9+)
List<User> found = ids.stream()
    .map(repo::findById)          // Stream<Optional<User>>
    .flatMap(Optional::stream)    // Stream<User>, empties removed
    .toList();
```

### `mapMulti` (Java 16+)
An alternative to `flatMap` that avoids creating a small stream for every element:
```java
nested.stream()
    .<Integer>mapMulti((list, sink) -> list.forEach(sink))
    .toList();
```

### Interview-worthy nuance
- `Optional.map` vs `Optional.flatMap` follows the same idea: use `flatMap` when the function already returns an `Optional`, so you don't get `Optional<Optional<T>>`.
- `flatMap` can also **filter**: return `Stream.empty()` for elements you want to drop.

---

## Q40: Explain the important `Collectors`: `groupingBy`, `partitioningBy`, `toMap`, `joining`

### Short answer
`Collectors` are ready-made recipes for `collect()`. The ones asked most often:
- `groupingBy(classifier)` → `Map<K, List<T>>`
- `partitioningBy(predicate)` → `Map<Boolean, List<T>>` (always has both `true` and `false` keys)
- `toMap(keyFn, valueFn)` → `Map<K, V>`, but **throws on duplicate keys** unless you give a merge function
- `joining(delimiter, prefix, suffix)` → `String`

### `groupingBy` with downstream collectors
```java
// Employees by department
Map<String, List<Employee>> byDept = emps.stream()
    .collect(Collectors.groupingBy(Employee::dept));

// Count per department
Map<String, Long> countByDept = emps.stream()
    .collect(Collectors.groupingBy(Employee::dept, Collectors.counting()));

// Average salary per department
Map<String, Double> avgSal = emps.stream()
    .collect(Collectors.groupingBy(Employee::dept, Collectors.averagingDouble(Employee::salary)));

// Highest-paid employee per department
Map<String, Optional<Employee>> top = emps.stream()
    .collect(Collectors.groupingBy(Employee::dept,
             Collectors.maxBy(Comparator.comparingDouble(Employee::salary))));

// Only the names, in a sorted map (TreeMap)
Map<String, List<String>> names = emps.stream()
    .collect(Collectors.groupingBy(Employee::dept, TreeMap::new,
             Collectors.mapping(Employee::name, Collectors.toList())));
```

### `partitioningBy`
```java
Map<Boolean, List<Integer>> evenOdd = nums.stream()
    .collect(Collectors.partitioningBy(n -> n % 2 == 0));
// {false=[1, 3, 5], true=[2, 4]}
```
Use it instead of `groupingBy` when there are only two groups. Both keys are always present, even if a list is empty.

### `toMap` and the duplicate-key trap
```java
// Throws IllegalStateException: Duplicate key ... if two users have the same email
Map<String, User> byEmail = users.stream()
    .collect(Collectors.toMap(User::email, u -> u));

// Fix: give a merge function (here: keep the first one)
Map<String, User> safe = users.stream()
    .collect(Collectors.toMap(User::email, u -> u, (a, b) -> a));

// Keep insertion order
Map<String, User> ordered = users.stream()
    .collect(Collectors.toMap(User::email, u -> u, (a, b) -> a, LinkedHashMap::new));
```
- `toMap` also throws a `NullPointerException` if a **value** is `null` (it uses `HashMap.merge` internally).

### `joining`
```java
String csv = names.stream().collect(Collectors.joining(", ", "[", "]"));
// [Alice, Bob, Carol]
```

### Interview-worthy nuance
- `Stream.toList()` (Java 16+) returns an **unmodifiable** list. `Collectors.toList()` makes no guarantee about mutability (today it returns an `ArrayList`).
- `Collectors.teeing` (Java 12+) runs two collectors and combines their results, for example min and max in one pass.

---

## Q41: What is the difference between `stream()` and `parallelStream()`?

### Short answer
A normal (sequential) stream processes elements **one by one on the thread that calls it**. A parallel stream **splits the data into chunks** and processes them **at the same time on several threads**, using the shared ForkJoin common pool, then merges the partial results.

```java
list.stream()             // sequential: one thread
list.parallelStream()     // parallel: many threads
list.stream().parallel()  // same as above
```

### Side-by-side comparison
| | `stream()` | `parallelStream()` |
|---|---|---|
| Threads | 1 (the calling thread) | Several (common ForkJoinPool plus the calling thread) |
| How it works | One element at a time, start to end | Splits the data into chunks, works on them in parallel, merges results |
| Order | Always the original order | `forEach` runs in **any order**; keeping order (`forEachOrdered`, `findFirst`) costs extra |
| Overhead | None | Splitting, thread hand-off and merging |
| Small data | Faster | Usually **slower** |
| Large data or CPU-heavy work | Slower | Faster on multi-core machines |
| Shared mutable state (`list.add` inside `forEach`) | Works | **Race condition:** lost elements or exceptions |
| Blocking I/O inside | Fine | Bad: blocks the shared pool for the whole JVM |
| Result | Always predictable | The same, **only if** the operations are stateless and `reduce` uses an associative function and a true identity value |

### Example: order is not kept
```java
List.of(1, 2, 3, 4, 5).stream().forEach(System.out::print);          // 12345
List.of(1, 2, 3, 4, 5).parallelStream().forEach(System.out::print);  // e.g. 34152 (random order)
List.of(1, 2, 3, 4, 5).parallelStream().forEachOrdered(System.out::print); // 12345 (slower)
```

### When to use a parallel stream
Only when **all** of these are true:
- There is a lot of data or heavy CPU work per element (rule of thumb: **N × Q > ~10,000**).
- The source splits well: `ArrayList`, arrays, `IntStream.range`. Not `LinkedList` or `Stream.iterate`.
- The operations are stateless and have no side effects.
- You have measured that it is faster.

Otherwise, the sequential stream is the right default.

### Interview-worthy nuance
- Interview line: "A parallel stream is not 'a faster stream'. It's a trade-off: you pay for splitting and merging to gain multi-core throughput. That only pays off for large, CPU-heavy, stateless work."
- How it works inside is covered in Q42, and the common mistakes in Q43.

---

## Q42: How do parallel streams work internally?

### Short answer
`parallelStream()` (or `.parallel()`) splits the source into chunks with a **`Spliterator`**, processes the chunks at the same time on the **common `ForkJoinPool`**, and then **combines** the partial results. It is the fork/join model: split until the pieces are small, work on each piece, merge.

### The flow
```
           [1 .. 1,000,000]                     ← source Spliterator
             /          \         trySplit()
     [1..500k]          [500k..1M]
      /     \             /     \               ← split until chunks are small
  [..250k] [..500k]  [..750k]  [..1M]
     |        |         |        |              ← each chunk processed on a ForkJoin worker thread
    r1       r2        r3       r4
      \      /           \      /
       r1+r2              r3+r4                  ← combine partial results
            \            /
              final result
```

### The key pieces
| Piece | Role |
|---|---|
| `Spliterator` | Splits the source (`trySplit()`) and walks its elements. How well a source splits decides how well it parallelizes. |
| `ForkJoinPool.commonPool()` | Runs the tasks. Its parallelism is `availableProcessors() - 1`; **the calling thread also does work**. |
| Work stealing | Idle threads take tasks from the queues of busy threads, which keeps all cores busy. |
| Combiner | `reduce`'s combiner or `Collector.combiner()` merges partial results. |

### Example
```java
long count = IntStream.rangeClosed(1, 10_000_000)
    .parallel()
    .filter(n -> isPrime(n))      // CPU-heavy: parallel helps here
    .count();
```

### Changing the parallelism
```java
// JVM-wide: changes the common pool for everyone
-Djava.util.concurrent.ForkJoinPool.common.parallelism=8

// Run in your own pool (works in practice, but it relies on an implementation detail)
ForkJoinPool pool = new ForkJoinPool(4);
List<Result> r = pool.submit(() -> data.parallelStream().map(this::work).toList()).get();
```

### Interview-worthy nuance
- `.parallel()` and `.sequential()` are flags on the **whole** pipeline. The **last one called wins**. You cannot make only part of a pipeline parallel.
- Every parallel stream in the JVM shares **one common pool** by default. That pool is also used by `CompletableFuture.supplyAsync()` when you don't pass an executor.

---

## Q43: When should you use parallel streams, and what are the common mistakes?

### Short answer
Use a parallel stream only when **all** of these are true: there is a **lot of data or CPU-heavy work per element**, the source **splits well**, the operations are **stateless and have no side effects**, and you have **measured** that it is faster. Most everyday collections are too small, and a parallel stream makes them *slower* because of splitting and thread overhead.

### Rule of thumb: the N × Q model
- **N** = number of elements, **Q** = cost of work per element.
- A common rule from the JDK team (Brian Goetz): parallel starts to pay off when **N × Q > ~10,000**. For simple operations like `x + 1`, that means hundreds of thousands of elements.

### Sources that split well vs badly
| Splits well | Splits badly |
|---|---|
| `ArrayList`, arrays, `IntStream.range` | `LinkedList` (must walk the list to split) |
| `HashSet`, `HashMap` keys | `Stream.iterate`, `Stream.generate` (sequential by nature) |
| | `BufferedReader.lines()`, I/O sources |

Also prefer primitive streams (`IntStream`, `LongStream`) to avoid boxing costs.

### Mistake 1: Shared mutable state (race condition)
```java
List<Integer> out = new ArrayList<>();
nums.parallelStream().forEach(out::add);       // WRONG: ArrayList is not thread-safe
                                               // → lost elements or ArrayIndexOutOfBoundsException

List<Integer> out = nums.parallelStream().toList();   // RIGHT: let collect/toList combine safely
```

### Mistake 2: Blocking I/O in the common pool
```java
urls.parallelStream().map(this::httpGet).toList();   // Bad: blocks common-pool threads
```
The common pool has only about one thread per core. If they all wait on the network, every other parallel stream and `CompletableFuture` in the JVM waits too. For I/O, use an `ExecutorService` or virtual threads (Java 21+).

### Mistake 3: Order-dependent operations
- `findFirst()`, `limit()`, `skip()`, `forEachOrdered()` and `sorted()` must keep the order, which costs a lot in parallel.
- If order doesn't matter, use `findAny()`, or call `.unordered()` before `limit()`.
- `forEach()` in a parallel stream runs in **any order**.

### Mistake 4: A `reduce` that breaks the rules
```java
int sum = nums.parallelStream().reduce(0, (a, b) -> a - b);   // WRONG: subtraction is not associative
int bad = nums.parallelStream().reduce(5, Integer::sum);      // WRONG: 5 is not an identity, it gets added once per chunk
```
The function must be **associative**, and the starting value must be a true **identity** (0 for `+`, 1 for `*`).

### Interview-worthy nuance
- "Parallel is always faster" is the classic wrong answer. The right answer is "it depends on N × Q, the source, and the operations, so measure it with JMH".
- Inside a web server, requests already run in parallel. A parallel stream in each request mostly adds contention on the shared common pool.

---

## Q44: Why can't a stream be reused? How is a Stream different from a Collection?

### Short answer
A stream is a **one-time pipeline**, like an iterator. After a terminal operation it is **consumed**, and using it again throws `IllegalStateException: stream has already been operated upon or closed`. A collection **stores** data. A stream **describes a calculation** over data.

### Example
```java
Stream<String> s = list.stream();
s.count();
s.count();   // IllegalStateException

// Fix: create a new stream each time
Supplier<Stream<String>> supplier = list::stream;
supplier.get().count();
supplier.get().filter(...).toList();
```

### Stream vs Collection
| | Collection | Stream |
|---|---|---|
| Purpose | Stores data | Calculates over data |
| Evaluation | Eager: elements exist in memory | Lazy: elements are produced when needed |
| Size | Finite | Can be infinite |
| Can be used again | Yes | No, only once |
| Iteration | External (`for` loop, `Iterator`) | Internal (the library controls the loop, so it can run in parallel) |
| Changes the source | `add` / `remove` | Never changes its source |

### Interview-worthy nuance
- Streams based on I/O (`Files.lines()`) hold an open file and **must be closed**. Use try-with-resources:
  ```java
  try (Stream<String> lines = Files.lines(path)) { ... }
  ```
- **Internal iteration** is what makes `.parallel()` possible: the library decides how to split the loop, not your code.

---

## Q45: What is `Optional`, and how should (and shouldn't) you use it?

### Short answer
`Optional<T>` is a container that holds **one value or nothing**. It is meant as a **return type** that tells the caller "there may be no result", so they must handle the empty case instead of getting a `NullPointerException` later.

### Good uses
```java
Optional<User> user = repo.findById(id);

String name = user.map(User::name).orElse("unknown");
User u      = user.orElseThrow(() -> new NotFoundException(id));
user.ifPresent(this::sendWelcomeEmail);
user.ifPresentOrElse(this::greet, this::showSignup);   // Java 9+

// Chaining that would otherwise need nested null checks
String city = user.map(User::address)
                  .map(Address::city)
                  .orElse("N/A");
```

### Anti-patterns
| Avoid | Why | Instead |
|---|---|---|
| `opt.get()` without checking | Throws `NoSuchElementException`; no better than a null check | `orElse`, `orElseThrow`, `map` |
| `if (opt.isPresent()) { opt.get() }` | Just a null check with extra steps | `ifPresent` / `map` |
| `Optional` as a field or method parameter | Not `Serializable`, extra object, clumsy API | Use `null` inside the class; return `Optional` from getters if useful |
| `Optional<List<T>>` | Two kinds of "empty" | Return an empty list |
| `orElse(expensiveCall())` | `expensiveCall()` runs **always**, even when a value is present | `orElseGet(() -> expensiveCall())` |
| `Optional.of(maybeNull)` | Throws NPE if null | `Optional.ofNullable(maybeNull)` |

### Interview-worthy nuance
- `orElse` vs `orElseGet` is a favorite trick question: `orElse`'s argument is **always evaluated**; `orElseGet` calls the supplier **only when empty**.
- Use `OptionalInt`, `OptionalLong` and `OptionalDouble` for primitives to avoid boxing. `IntStream.max()` returns `OptionalInt`.

---

## Q46: What are functional interfaces, lambdas, and method references?

### Short answer
A **functional interface** has exactly **one abstract method** (it can also have `default` and `static` methods). A **lambda** is a short way to write an implementation of that one method. A **method reference** (`Class::method`) is an even shorter lambda that just calls an existing method.

### The core interfaces in `java.util.function`
| Interface | Method | Shape | Example use |
|---|---|---|---|
| `Predicate<T>` | `test(T)` | `T → boolean` | `filter` |
| `Function<T,R>` | `apply(T)` | `T → R` | `map` |
| `Consumer<T>` | `accept(T)` | `T → void` | `forEach` |
| `Supplier<T>` | `get()` | `() → T` | `orElseGet`, `generate` |
| `UnaryOperator<T>` | `apply(T)` | `T → T` | `replaceAll` |
| `BinaryOperator<T>` | `apply(T,T)` | `(T,T) → T` | `reduce` |
| `BiFunction<T,U,R>` | `apply(T,U)` | `(T,U) → R` | `Map.merge`, `compute` |

Primitive versions such as `IntPredicate` and `ToIntFunction` avoid boxing.

### Four kinds of method reference
```java
String::valueOf          // static method           x -> String.valueOf(x)
str::equals              // method of a given object x -> str.equals(x)
String::toUpperCase      // method of the argument   s -> s.toUpperCase()
ArrayList::new           // constructor              () -> new ArrayList<>()
```

### Lambda vs anonymous class
| | Anonymous class | Lambda |
|---|---|---|
| `this` refers to | the anonymous class object | the **enclosing** class |
| Compiled to | a separate `.class` file (`Outer$1.class`) | `invokedynamic`; the class is created at runtime by `LambdaMetafactory` |
| Can have state / several methods | Yes | No |
| Captured local variables | must be effectively final | must be effectively final |

### Why captured variables must be "effectively final"
A lambda gets a **copy** of a local variable, because the lambda may run later or on another thread, after the method's stack frame is gone. If the variable could change, the copy and the original would disagree. Java prevents that by not allowing changes.

```java
int count = 0;
list.forEach(x -> count++);   // Compile error: count must be effectively final
```

### Interview-worthy nuance
- `@FunctionalInterface` is optional. It only makes the compiler check that there is exactly one abstract method.
- `Runnable`, `Callable` and `Comparator` are functional interfaces too. `Comparator` has two abstract-looking methods, but `equals` comes from `Object`, so it doesn't count.

---

## Q47: `reduce` vs `collect`, and stateless vs stateful operations

### Short answer
- `reduce` combines elements into **one immutable value** by repeatedly applying a function (sum, max, product).
- `collect` is a **mutable reduction**: it adds elements into a **container** (`List`, `Map`, `StringBuilder`). Use it whenever the result is a collection or a string; using `reduce` for that creates a new object at every step.
- **Stateless** operations (`filter`, `map`) look at one element at a time. **Stateful** operations (`sorted`, `distinct`, `limit`, `skip`) must remember earlier elements, which costs memory and hurts parallel performance.

### `reduce` forms
```java
int sum = nums.stream().reduce(0, Integer::sum);                  // identity + accumulator
Optional<Integer> max = nums.stream().reduce(Integer::max);       // no identity → Optional
int totalLen = words.stream().reduce(0,
        (acc, w) -> acc + w.length(),    // accumulator
        Integer::sum);                   // combiner (used in parallel)
```

### Why not `reduce` into a list?
```java
// Bad: creates a new list at every step, O(n²)
List<String> all = words.stream().reduce(new ArrayList<>(),
    (list, w) -> { List<String> n = new ArrayList<>(list); n.add(w); return n; },
    (a, b) -> { List<String> n = new ArrayList<>(a); n.addAll(b); return n; });

// Good: one container per thread, merged at the end
List<String> all = words.stream().collect(Collectors.toList());

// What collect does, written out by hand:
ArrayList<String> all = words.stream().collect(
    ArrayList::new,      // supplier:    makes a new container (one per parallel chunk)
    ArrayList::add,      // accumulator: adds one element to the container
    ArrayList::addAll);  // combiner:    merges two containers
```

### Stateless vs stateful
| Stateless | Stateful |
|---|---|
| `filter`, `map`, `flatMap`, `peek` | `sorted`, `distinct`, `limit`, `skip` |
| One element at a time, no buffer | May need to **buffer the whole stream** (`sorted`) |
| Parallelizes very well | Costly in parallel (needs ordering or coordination) |

### Interview-worthy nuance
- `sum()`, `average()` and `max()` on `IntStream` are ready-made reductions, so you rarely need `reduce` for numbers.
- **Don't write your own stateful lambdas**, for example a lambda that updates an outside `Set` to remove duplicates. The result is wrong in parallel and unpredictable in sequential. Use `distinct()` or a collector.

---

## Q48: Common stream coding questions (practice set)

### Short answer
These are the stream one-liners asked most often in live-coding rounds.

```java
// 1. Frequency of each character
Map<Character, Long> freq = str.chars()
    .mapToObj(c -> (char) c)
    .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));

// 2. First non-repeated character
Optional<Character> first = str.chars().mapToObj(c -> (char) c)
    .collect(Collectors.groupingBy(Function.identity(), LinkedHashMap::new, Collectors.counting()))
    .entrySet().stream()
    .filter(e -> e.getValue() == 1)
    .map(Map.Entry::getKey)
    .findFirst();

// 3. Duplicate elements in a list
Set<Integer> seen = new HashSet<>();
Set<Integer> dups = nums.stream().filter(n -> !seen.add(n)).collect(Collectors.toSet());   // sequential only
// Without outside state (safe in parallel):
Set<Integer> dups2 = nums.stream()
    .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()))
    .entrySet().stream().filter(e -> e.getValue() > 1)
    .map(Map.Entry::getKey).collect(Collectors.toSet());

// 4. Second-highest number
Optional<Integer> second = nums.stream().distinct()
    .sorted(Comparator.reverseOrder()).skip(1).findFirst();

// 5. Highest-paid employee per department
Map<String, Optional<Employee>> topPaid = emps.stream()
    .collect(Collectors.groupingBy(Employee::dept,
             Collectors.maxBy(Comparator.comparingDouble(Employee::salary))));

// 6. Sort employees by salary descending, then by name
List<Employee> sorted = emps.stream()
    .sorted(Comparator.comparingDouble(Employee::salary).reversed()
            .thenComparing(Employee::name))
    .toList();

// 7. Join names into a comma-separated string
String names = emps.stream().map(Employee::name).collect(Collectors.joining(", "));

// 8. Sum of squares of even numbers
int sum = nums.stream().filter(n -> n % 2 == 0).mapToInt(n -> n * n).sum();

// 9. Flatten a list of lists
List<Integer> flat = nested.stream().flatMap(List::stream).toList();

// 10. Longest string
Optional<String> longest = words.stream().max(Comparator.comparingInt(String::length));
```

### Interview-worthy nuance
- Answer 3's first version uses an outside `HashSet`. That is fine in a sequential stream, but say out loud that it is **not safe in parallel**. Interviewers like hearing that.
- `str.chars()` returns an `IntStream`, so `mapToObj(c -> (char) c)` is needed to get `Character` objects.
