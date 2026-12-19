# Class Loading, JIT & JVM Internals

(JVM/JRE/JDK and the step-by-step "what happens on `new Employee()`" are in [final.md](final.md). Memory areas are in [java-memory-structure.md](java-memory-structure.md).)

---

## 1. From Source to Running Code

```
Employee.java --javac--> Employee.class (bytecode) --ClassLoader--> JVM
                                                       |
                                 Linking: Verify → Prepare → Resolve
                                                       |
                                              Initialization (static)
                                                       |
                         Execution Engine: Interpreter + JIT compiler + GC
```

**Why is Java "write once, run anywhere"?** `javac` makes platform-neutral **bytecode**. Each OS has its own JVM that runs the same bytecode.
(The JVM itself is platform-specific; the bytecode is not.)

---

## 2. Class Loading Phases

| Phase | What happens |
|---|---|
| **Loading** | Find the `.class` bytes (jar, folder, network), create a `Class` object |
| **Linking: Verify** | Check the bytecode is valid and safe (no stack misuse, correct types) |
| **Linking: Prepare** | Allocate static fields and set **default values** (`0`, `null`) |
| **Linking: Resolve** | Replace symbolic references with real memory references (can be lazy) |
| **Initialization** | Run `static` blocks and static field assignments, **in source order**, once |

**When is a class initialized?** On first *active use*: `new`, a static method call, a static (non-constant) field access, `Class.forName()`, a subclass being initialized, or it is the main class.
Using `MyClass.class` or a `static final` compile-time constant does **not** trigger initialization.

---

## 3. Class Loader Types (Java 9+)

| Loader | Loads | Notes |
|---|---|---|
| **Bootstrap** | Core JDK (`java.lang`, `java.util`...) from modules | Written in native code; shows as `null` in Java |
| **Platform** (was *Extension* before Java 9) | Other JDK modules (`java.sql`...) | |
| **Application / System** | Your classpath (`-cp`, jars) | `ClassLoader.getSystemClassLoader()` |
| Custom | Whatever you want (Tomcat webapps, OSGi, Hybris extensions, hot reload) | `extends ClassLoader` |

### Parent Delegation Model ⭐

When a loader is asked for a class:
1. It first asks its **parent** (all the way up to Bootstrap).
2. Only if the parent **can't find** it does the loader try itself.

**Why?**
- **Security:** you can't replace `java.lang.String` with your own fake version. Bootstrap always wins.
- **No duplicates:** a core class is loaded once.

**Class identity = class name + class loader.** The same `.class` loaded by two loaders gives two *different* classes, so casting between them gives `ClassCastException` (a common problem on app servers).

Tomcat breaks parent-first for webapps (**child-first**) so each app can use its own library versions.

---

## 4. Execution Engine: Interpreter + JIT

- **Interpreter:** runs bytecode line by line. Starts fast, runs slow.
- **JIT (Just-In-Time) compiler:** finds **hot** methods (called many times) and compiles them to native machine code, stored in the **Code Cache**.
  - **C1** (client): fast compile, light optimizations.
  - **C2** (server): slower compile, heavy optimizations.
  - **Tiered compilation** (default): interpreter → C1 → C2 as code gets hotter.
- JIT optimizations: **method inlining**, **escape analysis** (objects that never leave a method may be placed on the stack or removed), loop unrolling, removing locks that aren't needed, dead code elimination.

This is why Java apps "warm up": they are slower in the first minutes after start.
**GraalVM native image / AOT** compiles ahead of time for fast startup (Spring Boot native, Quarkus), but gives up some peak runtime optimizations.

---

## 5. Static Initialization Order Example

```java
class A {
    static int x = 10;
    static { System.out.println("static block, x=" + x); x = 20; }
    static int y = x * 2;     // 40: runs after the block (source order)
}
```

---

## 6. Useful JVM Flags

| Flag | Purpose |
|---|---|
| `-Xms` / `-Xmx` | Initial / max heap |
| `-Xss` | Thread stack size |
| `-XX:+UseG1GC` / `-XX:+UseZGC` | Choose the GC |
| `-XX:MaxGCPauseMillis=200` | G1 pause target |
| `-XX:+HeapDumpOnOutOfMemoryError` | Dump the heap on OOM |
| `-Xlog:gc*` | GC logging |
| `-XX:MaxRAMPercentage=75` | Heap as % of the container memory (use in Docker/K8s instead of fixed `-Xmx`) |
| `-verbose:class` | Print every class as it loads |

**Containers:** Java 10+ is **container-aware** and reads cgroup memory/CPU limits. In Kubernetes, use `MaxRAMPercentage` so the heap follows the pod limit.

---

## 7. Interview Quick Answers

- **Is the JVM platform independent?** No. Bytecode is; each OS has its own JVM.
- **Can we load a class twice?** Yes, with different class loaders. They are then different classes.
- **What is bytecode?** An instruction set for the JVM's stack-based machine (see it with `javap -c`).
- **`Class.forName()` vs `ClassLoader.loadClass()`?** `forName` also **initializes** the class (runs static blocks) by default; `loadClass` only loads it. Old JDBC drivers needed `forName` so their static block would register the driver.
- **What is the JIT?** It compiles hot bytecode to native code at runtime for speed.
- **What is the Code Cache?** The memory area where JIT-compiled native code is stored.
