# Nested Classes, Enums, Records, Sealed Classes

---

## 1. Nested Classes — 4 Types

| Type | Declared | Has outer `this`? | Typical use |
|---|---|---|---|
| **Static nested** | `static class Node` inside a class | ❌ | Helpers that belong to the outer class (`Map.Entry`, Builder, `HashMap.Node`) |
| **Inner (non-static)** | `class Inner` inside a class | ✅ | Needs the outer object's state (an `Iterator` inside a collection) |
| **Local** | Inside a method | ✅ (if in an instance method) | Rare; one-off helper |
| **Anonymous** | `new Interface() { ... }` | ✅ | Old-style callbacks. Mostly replaced by lambdas |

```java
class Outer {
    private int x = 10;

    static class StaticNested { }                // new Outer.StaticNested()
    class Inner { int get() { return x; } }      // outer.new Inner()
}

Outer outer = new Outer();
Outer.Inner in = outer.new Inner();
Outer.StaticNested sn = new Outer.StaticNested();
```

**Memory leak trap:** an inner/anonymous class keeps a **hidden reference to the outer object**. If the inner object lives long (a listener, a thread task, a cache), the outer object can't be GC'd. → **Prefer `static` nested classes** unless you really need the outer instance.

**Lambda vs anonymous class**
- `this` in a lambda = the enclosing object; in an anonymous class = the anonymous object itself.
- A lambda doesn't create a new `.class` file per use (it uses `invokedynamic`) and doesn't capture the outer `this` unless it uses it.
- Both can only capture **effectively final** local variables.

---

## 2. Enums

```java
public enum OrderStatus {
    CREATED("C"), PAID("P"), SHIPPED("S"), CANCELLED("X");

    private final String code;
    OrderStatus(String code) { this.code = code; }     // constructor is always private
    public String getCode() { return code; }

    public boolean canCancel() { return this == CREATED || this == PAID; }
}
```

Key facts:
- An enum is a class that implicitly `extends java.lang.Enum`, so it **can't extend** another class, but **can implement** interfaces.
- Constants are `public static final` and created **once** when the enum class loads. This is thread-safe, so enums make good singletons.
- Compare with `==` (safe, and null-safe on the left).
- Built-in: `values()`, `valueOf("PAID")` (throws `IllegalArgumentException` if the name is wrong), `name()`, `ordinal()`.
- **Don't store `ordinal()` in a DB.** If someone reorders the constants, the data becomes wrong. Store `name()` or a code. (JPA: `@Enumerated(EnumType.STRING)`.)
- Works in `switch`.
- **`EnumMap` / `EnumSet`:** very fast, array/bit-vector based collections for enum keys.

### Constant-specific behavior (Strategy without classes)
```java
enum Operation {
    PLUS  { int apply(int a, int b) { return a + b; } },
    MINUS { int apply(int a, int b) { return a - b; } };
    abstract int apply(int a, int b);
}
```

---

## 3. Records (Java 16) ⭐

A short way to write an **immutable data carrier**.

```java
public record Money(BigDecimal amount, String currency) {
    public Money {                                     // compact constructor: validation
        Objects.requireNonNull(currency);
        if (amount.signum() < 0) throw new IllegalArgumentException("negative");
    }
    public Money add(Money o) { return new Money(amount.add(o.amount), currency); }
}
```

The compiler generates: `private final` fields, a canonical constructor, accessors **`amount()`** (not `getAmount()`), `equals()`, `hashCode()`, `toString()`.

Rules:
- Implicitly `final`; can't extend a class (it extends `java.lang.Record`); **can** implement interfaces.
- No extra instance fields (static fields are OK).
- **Shallow immutability:** `record Team(List<String> members)`: the list can still be changed. Defend with `members = List.copyOf(members);` in the compact constructor.

Good for: DTOs, API request/response objects, map keys, value objects, multiple return values.
**Not good as JPA entities** (entities need a no-arg constructor, setters, proxies).

---

## 4. Sealed Classes (Java 17)

Limits **which classes can extend or implement** a type.

```java
public sealed interface Payment permits CardPayment, UpiPayment, WalletPayment { }
public record CardPayment(String cardNo) implements Payment { }
public record UpiPayment(String vpa) implements Payment { }
public final class WalletPayment implements Payment { }
```

Each permitted subclass must be `final`, `sealed`, or `non-sealed`.

**Why?** You get a closed set of types, so the compiler can check that a `switch` covers all of them (no `default` needed):

```java
String describe(Payment p) {
    return switch (p) {                      // Java 21 pattern matching for switch
        case CardPayment c   -> "Card " + c.cardNo();
        case UpiPayment u    -> "UPI " + u.vpa();
        case WalletPayment w -> "Wallet";
    };   // if you add a new Payment type, this stops compiling → you can't forget it
}
```

---

## 5. Modern Java Features Cheat Sheet (8 → 21)

| Version | Feature |
|---|---|
| **8** (LTS) | Lambdas, Streams, `Optional`, default/static interface methods, `java.time`, `CompletableFuture`, method references |
| 9 | Modules (JPMS), `List.of()/Set.of()/Map.of()`, private interface methods, JShell |
| 10 | `var` for local variables |
| **11** (LTS) | `String.isBlank/strip/lines/repeat`, `HttpClient`, run a `.java` file directly |
| 14 | Switch expressions (`->`, `yield`), helpful NPE messages |
| 15 | Text blocks `"""` |
| 16 | **Records**, `instanceof` pattern matching, `Stream.toList()` |
| **17** (LTS) | **Sealed classes**, strong encapsulation of JDK internals |
| **21** (LTS) | **Virtual threads**, pattern matching for `switch`, record patterns, **Sequenced collections** (`getFirst()`, `getLast()`, `reversed()`) |
| 25 (LTS) | Scoped values, flexible constructor bodies (statements before `super()`), compact source files/instance main |

**Virtual threads (Java 21):** very lightweight threads managed by the JVM (not 1:1 with OS threads).
You can have millions. They fit **blocking I/O** workloads (REST calls, DB calls).
`Executors.newVirtualThreadPerTaskExecutor()`; in Spring Boot 3.2+: `spring.threads.virtual.enabled=true`.
They don't help CPU-heavy work. Avoid long `synchronized` blocks around blocking I/O (they "pin" the carrier thread; fixed in Java 24).

---

## 6. Interview Quick Answers

- **Can an enum have a constructor?** Yes, always private.
- **Can an enum extend a class?** No (it already extends `Enum`). It can implement interfaces.
- **Why is an enum singleton the best?** The JVM makes sure there is one instance, and it is safe against reflection and serialization.
- **Record vs Lombok `@Value`?** A record is a language feature (no library), with `x()` accessors, and can't extend a class. Lombok is more flexible (builders, inheritance) but is an extra dependency.
- **Static nested vs inner?** Static nested has no outer reference, so it's lighter and can't leak the outer object.
- **Can we have a static method in an inner class?** Yes, since Java 16. Before that, only static final constants.
