# Exception Handling in Java — Deep Dive + Interview Notes

An **exception** is an event that breaks the normal flow of a program.
Java makes you think about failures: some at compile time (checked), some at runtime (unchecked).

---

## 1. Hierarchy

```
                    Throwable
                   /         \
              Error           Exception
   (JVM problems, don't catch)   /            \
   OutOfMemoryError     IOException      RuntimeException  (UNCHECKED)
   StackOverflowError   SQLException       NullPointerException
   NoClassDefFoundError InterruptedException  IllegalArgumentException
                        (CHECKED)          IllegalStateException
                                           ArithmeticException
                                           ArrayIndexOutOfBoundsException
                                           ClassCastException
                                           NumberFormatException
                                           ConcurrentModificationException
```

| | Checked | Unchecked |
|---|---|---|
| Classes | `Exception` and subclasses, **except** `RuntimeException` | `RuntimeException`, `Error` and subclasses |
| Compiler | Forces you to `catch` or declare `throws` | Not forced |
| Meaning | Expected, recoverable problems from outside (file missing, network) | Programming bugs (null, bad index) or bad input |
| Example | `IOException`, `SQLException` | `NullPointerException`, `IllegalArgumentException` |

**Error vs Exception:** `Error` = serious JVM-level problem the app usually can't fix (OOM, StackOverflow). Don't catch it.

---

## 2. try / catch / finally

```java
try {
    riskyWork();
} catch (FileNotFoundException e) {      // more specific FIRST
    log.warn("File missing", e);
} catch (IOException | SQLException e) { // multi-catch (Java 7); e is effectively final
    log.error("IO/DB failed", e);
} finally {
    cleanup();                           // always runs
}
```

- A more specific catch must come **before** a more general one, or it won't compile (unreachable code).
- `finally` runs whether there was an exception or not, and **even after `return`**.
- `finally` does **NOT** run if: `System.exit()` is called, the JVM crashes, or the thread is killed.

### Tricky `finally` questions

```java
int test() {
    try { return 1; }
    finally { return 2; }        // returns 2! finally's return overrides (and swallows exceptions). Never do this.
}

int test2() {
    int x = 1;
    try { return x; }            // value 1 is saved for return
    finally { x = 5; }           // changing x doesn't change the returned value
}                                // returns 1
```

---

## 3. try-with-resources (Java 7)

Any `AutoCloseable` is closed automatically, in **reverse order** of opening.

```java
try (Connection con = ds.getConnection();
     PreparedStatement ps = con.prepareStatement(sql)) {
    ps.executeUpdate();
}   // ps.close() then con.close(), even if an exception happens
```

**Suppressed exceptions:** if the body throws and `close()` *also* throws, the body's exception is the main one and the
close exception is attached as suppressed (`e.getSuppressed()`). With old-style finally, the close exception would **hide** the real one.

Java 9: you can use an effectively final variable that already exists: `try (con) { ... }`.

---

## 4. `throw` vs `throws`

| `throw` | `throws` |
|---|---|
| Actually throws one exception object | Declares that a method *may* throw |
| Inside a method body | In the method signature |
| `throw new IllegalArgumentException("age < 0");` | `void read() throws IOException` |

---

## 5. Custom Exceptions

```java
public class OrderNotFoundException extends RuntimeException {
    private final String orderId;
    public OrderNotFoundException(String orderId) {
        super("Order not found: " + orderId);
        this.orderId = orderId;
    }
    public OrderNotFoundException(String msg, Throwable cause) { super(msg, cause); } // keep the cause!
    public String getOrderId() { return orderId; }
}
```

**Checked or unchecked for custom exceptions?** Today most teams (and Spring) prefer **unchecked**:
- Checked exceptions spread `throws` through every layer and don't work well with lambdas/streams.
- Use checked only when the caller **can really recover** and you want to force them to handle it.

In Spring Boot, handle them in one place with `@RestControllerAdvice` + `@ExceptionHandler` → clean error JSON.

---

## 6. Exception Chaining (wrapping)

```java
try {
    repo.save(order);
} catch (SQLException e) {
    throw new OrderSaveException("Could not save order " + id, e);   // pass the cause
}
```
Always pass the **cause**, or you lose the original stack trace.

---

## 7. Exceptions and Overriding

- An overriding method can throw **the same, narrower, or no** checked exceptions.
- It **cannot** throw new or broader checked exceptions.
- It can throw any unchecked exception.

Reason: code that uses the parent type only expects the parent's exceptions (Liskov).

---

## 8. Best Practices

1. **Catch specific exceptions**, not `Exception` / `Throwable`.
2. **Never swallow:** `catch (Exception e) {}` hides bugs. At least log it.
3. **Log OR rethrow, not both.** Otherwise the same error is logged many times.
4. **Throw early, catch late:** validate inputs at the start; handle at a layer that can actually do something (controller advice).
5. **Don't use exceptions for normal flow control.** Building a stack trace is expensive.
6. Use **try-with-resources** for anything closeable.
7. Prefer standard exceptions: `IllegalArgumentException`, `IllegalStateException`, `UnsupportedOperationException`.
8. Don't `return` from `finally`.
9. When catching `InterruptedException`, restore the flag: `Thread.currentThread().interrupt();`
10. Add context to messages (ids, values), but **never secrets** (passwords, tokens).

---

## 9. ClassNotFoundException vs NoClassDefFoundError

| | `ClassNotFoundException` | `NoClassDefFoundError` |
|---|---|---|
| Type | Checked exception | Error |
| When | Loading a class **by name** at runtime: `Class.forName("...")`, `loadClass` | The class was there at **compile time** but is missing at runtime, or its static init failed earlier |
| Typical cause | Missing JDBC driver jar | Jar missing from the runtime classpath; `ExceptionInInitializerError` happened before |

---

## 10. Interview Quick Answers

- **Can we have `try` without `catch`?** Yes, `try-finally` or try-with-resources.
- **Can we catch an `Error`?** Technically yes; you almost never should.
- **What happens if an exception is not caught?** It travels up the call stack. If nothing catches it, the thread dies and the stack trace is printed (or goes to an `UncaughtExceptionHandler`).
- **Exception in a static block?** `ExceptionInInitializerError`; later uses of that class give `NoClassDefFoundError`.
- **Is `NullPointerException` checked?** No, it's a `RuntimeException`. Java 14+ has *helpful NPE messages* that tell you which variable was null.
- **Exception in a thread pool task?** `execute()`: goes to the uncaught handler. `submit()`: kept in the `Future`; you see it only when you call `get()` (`ExecutionException`).
- **Exceptions in streams/lambdas?** Lambdas can't throw checked exceptions unless the functional interface declares them. Wrap them in an unchecked exception.
