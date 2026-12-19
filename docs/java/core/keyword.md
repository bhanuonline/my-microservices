# Java Keywords — Interview Notes

Keywords that interviewers ask about most, with "why" and traps.

---

## 1. `volatile` vs `AtomicInteger`

| Feature | `volatile` | `AtomicInteger` |
|---|---|---|
| Visibility | ✅ Every thread sees the latest value | ✅ Guarantees visibility |
| Atomicity | ❌ Not atomic for compound ops (`count++` = read + add + write) | ✅ Atomic `get`, `set`, `incrementAndGet`, `compareAndSet` |
| Use case | Status flags, simple config fields, the double-checked locking instance | Counters, accumulators, sequence numbers |
| Performance | Very light (no locks) | Slightly heavier (CAS loop, still lock-free) |
| Example in Hybris | `fromCluster`, `eventScope`: simple visibility between threads | Rarely used in events; for internal metrics/counts |

**Memory trick**
- `volatile` = "Let everyone see my latest whiteboard note." (visibility only)
- `AtomicInteger` = "If you want to update the whiteboard, take the one marker that lets only one person write at a time." (visibility + atomic update)

```java
// volatile: correct use (one writer, many readers)
private volatile boolean running = true;
public void stop() { running = false; }
public void run()  { while (running) { /* work */ } }

// volatile: WRONG use (lost updates)
private volatile int count = 0;
count++;                       // not atomic! two threads can both read 5 and write 6

// Correct
private final AtomicInteger count = new AtomicInteger();
count.incrementAndGet();
```

**What `volatile` really does:**
1. Reads and writes go to main memory, not a stale CPU cache.
2. It sets up a **happens-before** rule: everything a thread did *before* writing a volatile variable is visible to a thread that *later reads* it.
3. It stops the compiler/CPU from **reordering** instructions around it. This is why the singleton instance in double-checked locking must be `volatile`.

Under high contention, use **`LongAdder`** instead of `AtomicLong` for counters. It spreads updates across cells, so threads fight less.

---

## 2. `static`

Belongs to the **class**, not to an object. One copy is shared by all instances.

| Used on | Meaning |
|---|---|
| Variable | One shared copy (`static int count`) |
| Method | Called without an object (`Math.max`). Cannot use `this` or instance fields directly |
| Block | `static { }` runs once, when the class is loaded |
| Nested class | `static class Node` does not hold a reference to the outer object |
| Import | `import static java.lang.Math.*;` |

**Traps**
- Static methods **cannot be overridden**. They are *hidden*. The call is decided by the reference type at compile time.
- A static method can't use instance variables without an object.
- A top-level class cannot be `static`.
- Static mutable state is shared by all threads. It needs synchronization, and it makes tests harder.

See `final.md` → "When Should We Not Use `static`".

---

## 3. `final`

| Used on | Meaning |
|---|---|
| Variable | Can be assigned only **once** |
| Reference variable | The reference can't change, but the **object can still change** (`final List` can still `add`) |
| Method | Cannot be **overridden** |
| Class | Cannot be **extended** (`String`, `Integer`) |
| Parameter | Can't be reassigned inside the method |

- **Blank final:** declared without a value, and must be set in every constructor.
- **Effectively final:** never reassigned. Lambdas and anonymous classes can only capture effectively final local variables.
- `final` fields get a special guarantee in the JMM: after the constructor finishes, other threads see correct values (safe publication). This is a key part of immutable classes.

### `final` vs `finally` vs `finalize`

| | What it is |
|---|---|
| `final` | Keyword: no reassign / override / extend |
| `finally` | Block after `try` that always runs (unless `System.exit()` or the JVM crashes) |
| `finalize()` | Old `Object` method called before GC. **Deprecated**, don't use |

---

## 4. `transient`

The field is **skipped during serialization**. After deserialization it gets its default value (`null`, `0`, `false`).

```java
class User implements Serializable {
    private String name;
    private transient String password;   // not written to the stream
}
```
Use it for passwords, caches, derived fields, and non-serializable fields like `Thread` or `Connection`.
`static` fields are also not serialized, because they belong to the class.

---

## 5. `synchronized`

Allows only one thread at a time to run the block or method **for the same lock (monitor)**.

```java
public synchronized void a() { }        // lock = this
public static synchronized void b() { } // lock = MyClass.class
synchronized (lockObj) { }              // lock = lockObj
```
- Gives **mutual exclusion + visibility** (unlock happens-before the next lock).
- **Reentrant:** the same thread can enter again.
- Instance lock and class lock are **different**. A static synchronized method and an instance synchronized method can run at the same time.
- Don't lock on `String` literals or boxed `Integer`s. They are shared/cached, so unrelated code may use the same lock.

---

## 6. `this` and `super`

| `this` | `super` |
|---|---|
| Current object | Parent part of the current object |
| `this.x = x` (field vs parameter) | `super.method()` calls the parent version |
| `this(...)` calls another constructor of the same class | `super(...)` calls the parent constructor |

- `this()` / `super()` must be the **first statement** in a constructor, so you can't use both. (Java 25 relaxes this: you can run statements like validation before `super()`, as long as they don't use `this`.)
- If you don't write it, the compiler adds `super()`. If the parent has no no-arg constructor, you get a compile error.
- You can't use `this` or `super` in a static context.

---

## 7. `instanceof` (with pattern matching)

```java
// Old
if (obj instanceof String) { String s = (String) obj; ... }

// Java 16+
if (obj instanceof String s && s.length() > 3) { ... }
```
`null instanceof X` is always `false`, so you don't need a separate null check.

---

## 8. `native`, `strictfp`, `assert`, `var`, `sealed`, `record`, `yield`

| Keyword | Meaning |
|---|---|
| `native` | Method is implemented in C/C++ through JNI (`Object.hashCode()` was native) |
| `strictfp` | Strict IEEE floating point. Has no effect since Java 17 (always strict) |
| `assert` | Debug check, enabled with `-ea`. Not for production validation |
| `var` (Java 10) | Local type inference. A *reserved type name*, not a full keyword. Only for local variables |
| `sealed` / `permits` (Java 17) | Limits which classes can extend a class |
| `record` (Java 16) | Immutable data carrier class |
| `yield` (Java 14) | Returns a value from a `switch` expression block |

---

## 9. Access Modifiers

| Modifier | Same class | Same package | Subclass (other package) | Everywhere |
|---|---|---|---|---|
| `private` | ✅ | ❌ | ❌ | ❌ |
| *(default / package-private)* | ✅ | ✅ | ❌ | ❌ |
| `protected` | ✅ | ✅ | ✅ (through inheritance) | ❌ |
| `public` | ✅ | ✅ | ✅ | ✅ |

When overriding, you **can't reduce visibility** (`public` → `protected` is a compile error).

---

## 10. Rapid Fire

- **Can a constructor be `final`, `static` or `abstract`?** No.
- **Can an abstract method be `private`, `static` or `final`?** No, because it must be overridable.
- **Can `main` be overloaded?** Yes, but the JVM only calls `public static void main(String[])`.
- **Is `goto` a keyword?** Reserved but not used (same for `const`).
- **Are `true`, `false`, `null` keywords?** They are literals, but you still can't use them as names.
