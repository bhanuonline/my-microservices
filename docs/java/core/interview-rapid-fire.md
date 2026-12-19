# Core Java — Rapid-Fire Interview Answers

Short spoken answers (1–2 lines). For details, see the file in brackets.

## JVM & Memory [java-memory-structure.md, class-loading-and-jvm-internals.md]
| Question | Answer |
|---|---|
| JDK vs JRE vs JVM? | JDK = JRE + dev tools (javac). JRE = JVM + libraries. JVM runs bytecode. |
| Is Java platform independent? | Bytecode is; the JVM is platform-specific. |
| Stack vs heap? | Stack: per thread, local variables and references, freed when the method returns. Heap: shared, objects, managed by GC. |
| How does GC find garbage? | Marks everything reachable from GC roots (stack variables, static fields, threads); the rest is freed. |
| Why generations? | Most objects die young, so cleaning the small young gen often is cheap. |
| Default GC? | G1 (Java 9+). ZGC for very low pause times. |
| PermGen vs Metaspace? | Metaspace (Java 8+) uses native memory and grows; PermGen had a fixed size. |
| Can Java leak memory? | Yes. Objects that are still reachable but unused (static maps, listeners, ThreadLocal). |
| `System.gc()`? | Only a request; the JVM may ignore it. |
| Parent delegation? | A loader asks its parent first, so core classes can't be replaced. |
| What is the JIT? | Compiles hot bytecode to native code at runtime. |

## OOP [oops.md]
| Question | Answer |
|---|---|
| 4 pillars? | Encapsulation, Inheritance, Polymorphism, Abstraction. |
| Overloading vs overriding? | Overloading: same name, different params, compile time. Overriding: same signature in child, runtime. |
| Override a static method? | No, it's hidden (chosen by reference type). |
| Override a private method? | No, it's not visible. |
| Abstract class vs interface? | Abstract class: state + constructor, single extends. Interface: contract, many implements, no instance state. |
| Why no multiple inheritance of classes? | Diamond problem. |
| Abstraction vs encapsulation? | Abstraction hides *how* (design); encapsulation protects data (private fields + methods). |
| Composition over inheritance? | Looser coupling, can swap at runtime, avoids the fragile base class problem. |
| Are fields polymorphic? | No, only instance methods. |

## Keywords [keyword.md]
| Question | Answer |
|---|---|
| `final` on a reference? | Can't point to another object, but the object can still change. |
| final / finally / finalize? | No reassign/override/extend / always-run block / deprecated GC hook. |
| `volatile`? | Visibility + no reordering, but not atomic for `++`. |
| `transient`? | Field is skipped in serialization. |
| Static vs instance synchronized? | Different locks: `Class` object vs `this`. |
| `this()` and `super()` together? | No, both must be the first statement. |

## Strings & Wrappers [strings-and-wrappers.md, final.md]
| Question | Answer |
|---|---|
| Why is String immutable? | Security, string pool, thread safety, cached hashCode. |
| `new String("a")` creates how many objects? | Up to 2 (pool literal + heap object). |
| String vs StringBuilder vs StringBuffer? | Immutable / mutable and fast / mutable and synchronized. |
| `Integer 127 == 127`? `128 == 128`? | true (cache -128..127) / false. Use `equals`. |
| Pass by value or reference? | Always by value; for objects, the reference is copied. |
| Money type? | `BigDecimal` (String constructor), compare with `compareTo`. |
| Password as char[]? | Can be wiped after use; a String stays in memory. |

## Object, equals/hashCode, Comparison [object-class-cloning-comparison.md]
| Question | Answer |
|---|---|
| equals/hashCode contract? | Equal objects must have the same hash; same hash doesn't mean equal. |
| Override only equals? | HashSet/HashMap break (duplicates, failed lookups). |
| Shallow vs deep copy? | Shallow shares inner objects; deep copies them too. |
| Comparable vs Comparator? | One natural order inside the class / many orders outside it. |
| Why are wait/notify in Object? | Any object can be a monitor (lock). |

## Exceptions [exceptions.md]
| Question | Answer |
|---|---|
| Checked vs unchecked? | Checked: compiler forces handling (IOException). Unchecked: RuntimeException, bugs. |
| Error vs Exception? | Error = JVM-level problem, don't catch. |
| Does finally always run? | Yes, except `System.exit`, a JVM crash, or a killed thread. |
| return in try and finally? | finally's return wins. Never do it. |
| try-with-resources? | Closes `AutoCloseable` automatically in reverse order; keeps suppressed exceptions. |
| Overriding and exceptions? | Can't throw new/broader checked exceptions. |
| ClassNotFoundException vs NoClassDefFoundError? | Load by name failed / class was there at compile time but is missing at runtime. |
| Custom exception: checked or unchecked? | Usually unchecked + global handler (`@RestControllerAdvice`). |

## Modern Java [nested-classes-enums-records.md]
| Question | Answer |
|---|---|
| Record? | Immutable data class; auto equals/hashCode/toString; `x()` accessors. |
| Sealed class? | Limits subclasses → exhaustive `switch`. |
| Best singleton? | Enum: safe from reflection and serialization. |
| Static nested vs inner class? | Inner holds the outer reference (leak risk); static nested doesn't. |
| Virtual threads? | Java 21 lightweight threads for blocking I/O; millions are possible. |
| Virtual threads faster? | No. Same speed per task; they raise concurrency/throughput for I/O-bound work. |
| Carrier threads? | Platform threads in a FIFO ForkJoinPool, default count = CPU cores; VTs mount/unmount on them. |
| Pinning? | VT can't unmount while blocked: `synchronized` (Java 21–23, fixed in 24), native frames. Use `ReentrantLock`. |
| Pool virtual threads? | No. One per task; limit concurrency with a `Semaphore`. See [virtual-threads.md](../concurrency/virtual-threads.md). |
| LTS versions? | 8, 11, 17, 21, 25. |

## Serialization / Reflection [serialization.md, reflection-and-annotations.md]
| Question | Answer |
|---|---|
| serialVersionUID? | Class version. A mismatch gives `InvalidClassException`. Always declare it. |
| Static fields serialized? | No. |
| Constructor called on deserialize? | No (only the first non-serializable parent's no-arg constructor). |
| Reflection used where? | Spring DI, Hibernate, Jackson, JUnit, proxies. |
| JDK proxy vs CGLIB? | Interface-based / subclass-based (can't proxy final). |
| `@Transactional` self-call? | Skips the proxy, so there's no transaction. |
| Annotation retention for Spring? | RUNTIME. |
