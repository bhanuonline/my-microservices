# Core Java — Study Agenda (start to end)

Read in this order. Each step builds on the one before.
✅ = file exists. Related folders: `../collections`, `../concurrency`, `../functional`, `../generics`.

| # | Topic | File | What you should be able to answer |
|---|---|---|---|
| 1 | JVM, JRE, JDK, how code runs | [final.md](final.md) → "JVM, JRE, JDK" | What happens when `new Employee()` runs |
| 2 | Class loading, JIT | [class-loading-and-jvm-internals.md](class-loading-and-jvm-internals.md) | Parent delegation; `Class.forName` vs `loadClass`; why apps warm up |
| 3 | Memory areas + GC | [java-memory-structure.md](java-memory-structure.md) | Stack vs heap; generations; G1 vs ZGC; memory leaks; OOM types; heap dump commands |
| 4 | OOP pillars | [oops.md](oops.md) | Overloading vs overriding rules; abstract class vs interface; init order |
| 5 | SOLID, composition vs inheritance | [final.md](final.md) → "SOLID" | Why composition over inheritance |
| 6 | Keywords | [keyword.md](keyword.md) | static / final / volatile / transient / synchronized; access modifiers |
| 7 | `static` usage rules | [final.md](final.md) → "When Should We Not Use static" | When static is wrong in Spring code |
| 8 | Strings & wrappers | [strings-and-wrappers.md](strings-and-wrappers.md) + [final.md](final.md) → "String Immutable" | String pool; SB vs SBuffer; Integer cache; pass-by-value |
| 9 | Object class, equals/hashCode, cloning, sorting | [object-class-cloning-comparison.md](object-class-cloning-comparison.md) + [final.md](final.md) → equals/hashCode | Shallow vs deep copy; Comparable vs Comparator |
| 10 | Immutable classes | [final.md](final.md) → "Immutable Classes" | How to build one; why final fields |
| 11 | Exceptions | [exceptions.md](exceptions.md) | Checked vs unchecked; finally traps; try-with-resources; best practices |
| 12 | Nested classes, enums, records, sealed, Java 8→21 | [nested-classes-enums-records.md](nested-classes-enums-records.md) | Records vs Lombok; enum singleton; virtual threads |
| 13 | Generics (PECS) | [final.md](final.md) → "Inheritance, Constructors & Generics" | `? extends` vs `? super` |
| 14 | Java Memory Model, locks, atomics | [final.md](final.md) → "Java Memory Model" | happens-before; ReentrantLock; CountDownLatch |
| 15 | Singleton (thread-safe) | [final.md](final.md) → "Singleton" | DCL + volatile; Bill Pugh; enum; how to break it |
| 16 | Serialization | [serialization.md](serialization.md) | serialVersionUID; transient; security risks |
| 17 | Reflection & annotations | [reflection-and-annotations.md](reflection-and-annotations.md) | How Spring proxies work; retention policies; self-invocation trap |
| 18 | Final revision | [interview-rapid-fire.md](interview-rapid-fire.md) | 1–2 line answers to the most common questions |

## Next (other folders)
| Topic | File |
|---|---|
| Generics in depth (wildcards, PECS, type erasure) | [../generics/java-generics.md](../generics/java-generics.md) |
| ArrayList internals | [../collections/list-notes.md](../collections/list-notes.md) |
| LinkedList internals | [../collections/linklist.md](../collections/linklist.md) |
| All Map/Set types compared (HashMap, TreeMap, ConcurrentHashMap, LRU) | [../collections/map-and-set.md](../collections/map-and-set.md) |
| HashMap in full depth | [../collections/hashmap-deep-dive.md](../collections/hashmap-deep-dive.md) |
| Streams / lambdas | [../functional/functional-programming.md](../functional/functional-programming.md) |
| Servlets, filters, how Spring Boot registers them | [../servlet/servlet.md](../servlet/servlet.md) |
| Threads, pools, CompletableFuture, deadlock, ThreadLocal, virtual threads | [../concurrency/thread.md](../concurrency/thread.md) |
| Virtual threads in depth (carriers, pinning, when to use, Spring Boot) | [../concurrency/virtual-threads.md](../concurrency/virtual-threads.md) |
