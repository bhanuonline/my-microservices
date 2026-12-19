# Java Memory Structure (JVM Runtime Layout) & Garbage Collection

When your Java application starts, the JVM asks the operating system for memory.
It splits that memory into areas. Each area has one job.

```
+------------------------------- JVM process --------------------------------+
|                                                                            |
|  SHARED by all threads                 PER THREAD (one for each thread)    |
|  +------------------------------+      +-----------------------------+     |
|  | HEAP (objects, arrays)       |      | Java Stack (frames)         |     |
|  |  +-----------------------+   |      | PC Register                 |     |
|  |  | Young Gen             |   |      | Native Method Stack         |     |
|  |  |  Eden | S0 | S1       |   |      +-----------------------------+     |
|  |  +-----------------------+   |                                          |
|  |  | Old (Tenured) Gen     |   |      OUTSIDE HEAP                        |
|  |  +-----------------------+   |      +-----------------------------+     |
|  +------------------------------+      | Metaspace (class metadata)  |     |
|                                        | Code Cache (JIT code)       |     |
|                                        | Direct / native memory      |     |
|                                        +-----------------------------+     |
+----------------------------------------------------------------------------+
```

---

## 1. Heap Memory: where objects live

- **Stores:** all objects and arrays (`new ...`). Since Java 7 the **String pool** is also in the heap.
- **Shared** by all threads, so data here needs thread-safety.
- **Managed by:** the Garbage Collector (GC).
- **Size flags:**
  ```
  -Xms512m    # initial heap size
  -Xmx1024m   # max heap size
  -Xmn256m    # young generation size
  ```
- **Error when full:** `java.lang.OutOfMemoryError: Java heap space`

### Generations (why split the heap?)

Most objects die young (request objects, DTOs, temp strings). So the JVM keeps new objects in a small area
that it can clean quickly and often.

| Area | What lives there | Cleaned by |
|---|---|---|
| **Eden** | Brand new objects | Minor GC (fast, frequent) |
| **Survivor S0 / S1** | Objects that survived 1+ minor GC. They move between S0 and S1, and their "age" goes up each time | Minor GC |
| **Old / Tenured** | Objects that survived many GCs (age > threshold, default up to 15) or very large objects | Major / Full GC (slower) |

**Object life:** `new` → Eden → (survives) → S0 ↔ S1 → (old enough) → Old Gen → (no longer reachable) → collected.

---

## 2. Stack: one per thread

- Each thread has its own stack. Each **method call** pushes a **stack frame**. When the method returns, the frame is popped.
- A frame holds: **local variables**, **method parameters**, **object references** (the reference, not the object), the operand stack, and the return address.
- No GC needed. Memory is freed automatically when the method returns.
- **Thread-safe by nature**, because no other thread can see your stack.
- Size flag: `-Xss1m`
- **Error:** `StackOverflowError`, usually from infinite or very deep recursion.

```java
void process() {
    int count = 10;                 // primitive value -> stack
    Employee e = new Employee();    // 'e' (reference) -> stack, Employee object -> heap
}
```

```
Stack (frame of process)          Heap
-------------------------         -------------------
count = 10
e  ----------------------------->  Employee object
```

---

## 3. Metaspace: class metadata (Java 8+)

- Stores **class structure**: class names, method code (bytecode), field info, the runtime constant pool, and static variable definitions.
  Static *objects* themselves are in the heap; the class info about them is in Metaspace.
- Replaced **PermGen** in Java 8. Metaspace uses **native memory**, so by default it grows as needed.
- Flags: `-XX:MetaspaceSize=128m -XX:MaxMetaspaceSize=256m`
- **Error:** `OutOfMemoryError: Metaspace`. Common causes: too many dynamically generated classes (proxies, CGLIB) or classloader leaks on app server redeploys.

**Why was PermGen removed?** It had a fixed size, so you often got `OutOfMemoryError: PermGen space`. Metaspace grows with native memory and is easier to tune.

---

## 4. PC Register & Native Method Stack

- **PC (Program Counter) Register:** one per thread. Holds the address of the bytecode instruction that is running now.
- **Native Method Stack:** used when Java calls native (C/C++) code through JNI.

---

## 5. Code Cache

- Stores **machine code made by the JIT compiler** for "hot" methods (methods that run often).
- If it fills up, the JIT stops compiling and the app slows down. Flag: `-XX:ReservedCodeCacheSize`.

---

## 6. How Is Memory Managed in Java? (Garbage Collection)

> **Short answer:** Java manages memory automatically. Objects are created on the heap with `new`.
> The Garbage Collector finds objects that are no longer **reachable** from any GC root and frees their memory.
> We never call `free()`, but we can still leak memory by holding references we don't need.

### How does GC decide what is garbage? Reachability

GC starts from **GC roots** and marks everything it can reach. Anything not marked is garbage.

GC roots include:
- Local variables and parameters in active stack frames
- Static fields of loaded classes
- Active threads
- JNI references

So **circular references are NOT a problem** in Java. If A → B → A but nothing from a root points to A or B, both are collected.

### Basic GC steps

1. **Mark**: walk from the roots and mark live objects.
2. **Sweep**: free the memory of unmarked objects.
3. **Compact** (optional): move live objects together to avoid fragmentation.

### Minor GC vs Major GC vs Full GC

| Type | Cleans | Speed |
|---|---|---|
| Minor GC | Young Gen | Fast, frequent |
| Major GC | Old Gen | Slower |
| Full GC | Whole heap (+ Metaspace) | Slowest, longest pause. Avoid in production |

**Stop-The-World (STW):** during some GC phases all application threads are paused. Modern collectors try to keep these pauses short.

### Garbage Collectors

| Collector | Flag | Best for |
|---|---|---|
| Serial | `-XX:+UseSerialGC` | Small apps, single CPU |
| Parallel (Throughput) | `-XX:+UseParallelGC` | Batch jobs where total throughput matters more than pause time |
| **G1** (default since Java 9) | `-XX:+UseG1GC` | General server apps. Splits the heap into regions and targets a pause time (`-XX:MaxGCPauseMillis=200`) |
| **ZGC** | `-XX:+UseZGC` | Very large heaps, pauses under a millisecond. Production-ready from Java 15; generational from Java 21 |
| Shenandoah | `-XX:+UseShenandoahGC` | Low pause, concurrent compaction |
| CMS | (removed in Java 14) | Old low-pause collector |

### Can we force GC?

`System.gc()` is only a **request**. The JVM may ignore it. Don't use it in production code.

### `finalize()`

Deprecated (Java 9) and marked for removal. It is slow and unpredictable. Use `try-with-resources` / `AutoCloseable`, or `java.lang.ref.Cleaner`.

---

## 7. Reference Types

| Reference | When GC collects it | Use case |
|---|---|---|
| **Strong** (`Obj o = new Obj()`) | Never, while reachable | Normal code |
| **Soft** (`SoftReference`) | Only when memory is low | Memory-sensitive caches |
| **Weak** (`WeakReference`) | At the next GC | `WeakHashMap`, canonical maps, listeners |
| **Phantom** (`PhantomReference`) | After finalization, used for cleanup tracking | `Cleaner`, native resource cleanup |

---

## 8. Memory Leaks in Java: yes, they happen

A leak happens when objects are **still reachable but no longer needed**.

Common causes:
1. **Static collections** that keep growing (`static Map cache` with no eviction).
2. **Listeners / callbacks** registered but never removed.
3. **ThreadLocal** not cleaned with `remove()` in thread pools (the thread lives forever, so the value does too).
4. **Unclosed resources**: streams, connections, ResultSets.
5. **Mutable keys in HashMap**: you change the key after `put`, so `get`/`remove` can never find it again.
6. **Inner class** holding a hidden reference to its outer object.

Fix: bounded caches (Caffeine / LRU), `try-with-resources`, `ThreadLocal.remove()` in `finally`, and weak references where it fits.

---

## 9. Common OutOfMemoryError Types

| Message | Meaning | Typical fix |
|---|---|---|
| `Java heap space` | Heap full | Find the leak (heap dump), or increase `-Xmx` |
| `GC overhead limit exceeded` | JVM spends ~98% of time in GC and frees less than 2% | Same as above |
| `Metaspace` | Too many classes | Check class loader leaks, raise `MaxMetaspaceSize` |
| `unable to create native thread` | OS thread limit reached | Use thread pools, lower `-Xss`, check `ulimit` |
| `Direct buffer memory` | NIO direct buffers full | `-XX:MaxDirectMemorySize`, release buffers |

Always run production with:
```
-XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/var/log/app/
```

---

## 10. Tools & Commands (monitoring heap)

```bash
# Show default heap size flags
java -XX:+PrintFlagsFinal -version | grep HeapSize
java -XshowSettings:properties -version | grep 'java.home'

# Find the Java process id
jps -l

# Live GC / heap stats (every 1s)
jstat -gc 30402 1000

# Heap info
jcmd 30402 GC.heap_info

# Create a heap dump file (open with Eclipse MAT / VisualVM)
jcmd 30402 GC.heap_dump /tmp/heap30402.hprof

# Thread dump (deadlocks, stuck threads)
jcmd 30402 Thread.print      # or: jstack 30402

# Object histogram: which classes use the most memory
jmap -histo:live 30402 | head -20

# GC logging (Java 9+)
java -Xlog:gc*:file=gc.log -jar app.jar

# Quick human-friendly conversion (old gen used, in MB)
jstat -gc 30402 | awk 'NR==2 {print "OldGenUsed: " $8/1024 " MB"}'
```

GUI tools: **jconsole**, **VisualVM**, **JDK Mission Control (JFR)**, **Eclipse MAT** (heap dump analysis).

---

## 11. Interview Quick Answers

- **Where is a local primitive stored?** Stack.
- **Where is an object stored?** Heap. Its reference is on the stack if it is a local variable.
- **Where are static variables stored?** The class metadata is in Metaspace; since Java 8 the static field values are stored with the `Class` object in the heap.
- **Where is the String pool?** Heap (since Java 7).
- **Stack vs Heap?** Stack: per thread, LIFO, fast, auto-freed, small. Heap: shared, GC-managed, larger.
- **StackOverflowError vs OutOfMemoryError?** SOE = stack too deep (recursion). OOM = heap, Metaspace or native memory exhausted.
- **Is Java free of memory leaks?** No. Objects that are reachable but unused are never collected.
