# Strings, StringBuilder, Wrapper Classes & Pass-by-Value

(String immutability and `==` vs `equals()` are in [final.md](final.md). This file covers the rest.)

---

## 1. String Pool (String Constant Pool)

```java
String a = "java";              // goes to the pool (or is reused from it)
String b = "java";              // same pooled object
String c = new String("java");  // NEW object in the heap (outside the pool)
String d = c.intern();          // returns the pooled "java"

a == b      // true  (same pooled object)
a == c      // false (different objects)
a == d      // true
a.equals(c) // true  (same content)
```

- The pool lives in the **heap** (since Java 7; before that it was in PermGen).
- **How many objects does `new String("java")` create?** Up to **2**: one pooled literal (if not already there) + one new heap object.
- Compile-time constants are joined at compile time:
  ```java
  String s1 = "ja" + "va";        // compiled as "java" → pooled → s1 == a is true
  String part = "ja";
  String s2 = part + "va";        // built at runtime → new object → s2 == a is false
  final String fp = "ja";
  String s3 = fp + "va";          // fp is a compile-time constant → s3 == a is true
  ```

---

## 2. String vs StringBuilder vs StringBuffer

| | `String` | `StringBuilder` | `StringBuffer` |
|---|---|---|---|
| Mutable? | ❌ Immutable | ✅ | ✅ |
| Thread-safe? | ✅ (because it's immutable) | ❌ | ✅ (synchronized methods) |
| Speed | Slow for many changes (new object each time) | **Fastest** | Slower (locking) |
| Since | 1.0 | 1.5 | 1.0 |
| Use | Fixed text, map keys | Building strings in a loop (most cases) | Legacy code; shared builder across threads (rare) |

```java
// BAD: creates a new String on every loop step → O(n²) copying
String s = "";
for (int i = 0; i < 10_000; i++) s += i;

// GOOD
StringBuilder sb = new StringBuilder();
for (int i = 0; i < 10_000; i++) sb.append(i);
String result = sb.toString();
```

Note: a single expression `"a" + x + "b"` is already optimized by the compiler (`invokedynamic` / `StringConcatFactory` in Java 9+). The problem is `+=` **inside loops**.

**StringBuilder capacity:** default 16 characters; it grows to `(old * 2) + 2` when full. Give a size if you know it: `new StringBuilder(1000)`.

---

## 3. Useful String Methods (Java 11+)

| Method | Note |
|---|---|
| `isBlank()` | true for `""` and whitespace only (Java 11) |
| `strip()` | Unicode-aware `trim()` (Java 11) |
| `repeat(n)` | `"ab".repeat(3)` → `"ababab"` |
| `lines()` | Stream of lines |
| `chars()` | `IntStream` of characters |
| `String.join(",", list)` | Join with a separator |
| Text blocks `""" ... """` | Multi-line strings (Java 15) |
| `formatted(...)` | `"Hi %s".formatted(name)` (Java 15) |

**Why use `char[]` for passwords instead of `String`?** A String stays in memory (maybe in the pool) until GC, and you can't wipe it.
A `char[]` can be zeroed right after use (`Arrays.fill(pwd, '\0')`). It also won't be printed by accident in logs.

**Compact Strings (Java 9):** a String stores `byte[]` + a coder flag. Latin-1 text uses 1 byte per character instead of 2, which saves heap.

---

## 4. Wrapper Classes & Autoboxing

| Primitive | Wrapper |
|---|---|
| `byte`, `short`, `int`, `long` | `Byte`, `Short`, `Integer`, `Long` |
| `float`, `double` | `Float`, `Double` |
| `char` | `Character` |
| `boolean` | `Boolean` |

**Why wrappers?** Collections and generics only work with objects (`List<Integer>`, not `List<int>`). Wrappers can also be `null` ("no value").

- **Autoboxing:** `int` → `Integer` automatically (`Integer x = 5;` → `Integer.valueOf(5)`).
- **Unboxing:** `Integer` → `int` (`int y = x;` → `x.intValue()`).

### Integer Cache trap ⭐ (very common question)

```java
Integer a = 127, b = 127;
a == b;        // true: cached (-128 to 127)

Integer c = 128, d = 128;
c == d;        // false: different objects

c.equals(d);   // true: always compare wrappers with equals()
```
`Integer.valueOf()` caches -128..127 (the upper bound can be raised with `-XX:AutoBoxCacheMax`). `Byte`, `Short`, `Long`, `Character` (0–127) and `Boolean` also cache. `Float`/`Double` don't.

### Unboxing NullPointerException trap

```java
Integer count = map.get("missing");   // null
int c = count;                        // NPE! (null.intValue())

Boolean flag = null;
if (flag) { }                         // NPE
```

### Performance trap

```java
Long sum = 0L;
for (long i = 0; i < 1_000_000; i++) sum += i;   // creates ~1M Long objects
// use primitive: long sum = 0L;
```

---

## 5. Is Java Pass-by-Value or Pass-by-Reference? ⭐

**Java is ALWAYS pass-by-value.** For objects, the *value that is copied is the reference*.

```java
void change(Person p) {
    p.name = "Ravi";          // changes the SAME object → caller sees "Ravi"
    p = new Person("Amit");   // only the LOCAL copy of the reference changes → caller doesn't see it
}

Person x = new Person("Bhanu");
change(x);
System.out.println(x.name);   // "Ravi"
```

```java
void swap(Integer a, Integer b) { Integer t = a; a = b; b = t; }  // does NOT swap the caller's variables
```

One-line answer: *"Java passes a copy of the variable. For objects that copy is the reference, so you can change the object's state, but you can't make the caller's variable point to a new object."*

---

## 6. Primitive Type Conversions (traps)

```java
int i = 10 / 4;          // 2 (integer division)
double d = 10 / 4;       // 2.0 (division happens in int first!)
double e = 10 / 4.0;     // 2.5

byte b = 10;
b = b + 1;               // compile error: b + 1 is int
b += 1;                  // OK: compound assignment casts automatically

int big = Integer.MAX_VALUE;
big + 1;                 // -2147483648 (silent overflow). Use Math.addExact() to get an exception

0.1 + 0.2 == 0.3         // false! floating-point error. Use BigDecimal for money
new BigDecimal("0.1")    // ✅ use the String constructor
new BigDecimal(0.1)      // ❌ 0.1000000000000000055511151231257827...
char c = 'A' + 1;        // 'B'
```

**Money:** always `BigDecimal` (from a String or `BigDecimal.valueOf(double)`), or `long` in paise/cents. Compare with `compareTo()`, not `equals()` (`2.0` vs `2.00` are not `equals`).

---

## 7. Interview Quick Answers

- **Why is String final?** So nobody can subclass it and break immutability (security, pool, hashCode caching).
- **Is String thread-safe?** Yes, because it's immutable.
- **`String s = null; s + "a"`?** `"nulla"`. No NPE in concatenation. But `s.length()` throws NPE.
- **`"abc".equals(s)` vs `s.equals("abc")`?** The first is null-safe (or use `Objects.equals(a, b)`).
- **Switch on String?** Yes, since Java 7 (uses `hashCode()` + `equals()`).
- **`StringBuilder.equals()`?** Not overridden. It compares references. Compare with `sb1.toString().equals(sb2.toString())` or `sb1.compareTo(sb2) == 0` (Java 11).
