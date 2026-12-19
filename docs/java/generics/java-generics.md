# Java Generics — Deep Dive + Interview Notes

Generics let you write **one class or method that works with many types**, with the type checked by the **compiler**.

(A short PECS/wildcard summary is also in `../core/final.md` → "Inheritance, Constructors & Generics".)

---

## 1. Why Generics? (the problem)

Before Java 5:
```java
List list = new ArrayList();          // raw type: holds Object
list.add("hello");
list.add(10);                          // compiler allows it
String s = (String) list.get(1);       // ClassCastException at RUNTIME
```

With generics:
```java
List<String> list = new ArrayList<>();
list.add("hello");
list.add(10);                          // ❌ compile error: caught early
String s = list.get(0);                // no cast needed
```

**3 benefits:**
1. **Type safety at compile time**: bugs are found while compiling, not in production.
2. **No manual casts.**
3. **Reusable code**: one `Box<T>` instead of `StringBox`, `IntegerBox`...

---

## 2. Generic Class

```java
public class Box<T> {                 // T = type parameter
    private T value;
    public void set(T value) { this.value = value; }
    public T get() { return value; }
}

Box<String> b = new Box<>();          // diamond operator <> (Java 7) infers String
b.set("Hi");
String v = b.get();
```

Multiple type parameters:
```java
public class Pair<K, V> {
    private final K key;
    private final V value;
    public Pair(K key, V value) { this.key = key; this.value = value; }
    public K getKey() { return key; }
    public V getValue() { return value; }
}
Pair<String, Integer> p = new Pair<>("age", 30);
```

### Naming convention
| Letter | Meaning |
|---|---|
| `T` | Type |
| `E` | Element (collections) |
| `K`, `V` | Key, Value |
| `N` | Number |
| `R` | Return type (`Function<T, R>`) |
| `S`, `U` | 2nd, 3rd types |

---

## 3. Generic Methods

The type parameter goes **before the return type**. It belongs to the method, not the class.

```java
public static <T> T firstOrNull(List<T> list) {
    return list.isEmpty() ? null : list.get(0);
}

String s = firstOrNull(List.of("a", "b"));        // T inferred as String
Integer i = Util.<Integer>firstOrNull(numbers);   // explicit type (rarely needed)
```

A static method **can't use the class's `T`** (the class `T` belongs to an instance). It must declare its own `<T>`.

---

## 4. Generic Interfaces

```java
public interface Repository<T, ID> {
    T findById(ID id);
    List<T> findAll();
    T save(T entity);
}

public class UserRepository implements Repository<User, Long> { ... }
```
This is exactly how Spring Data works: `interface UserRepo extends JpaRepository<User, Long>`.

---

## 5. Bounded Type Parameters (`T extends ...`)

Limit what `T` can be, so you can **call methods** of that type.

```java
public static <T extends Number> double sum(List<T> list) {
    double total = 0;
    for (T n : list) total += n.doubleValue();   // allowed: T is a Number
    return total;
}
sum(List.of(1, 2, 3));        // ✅ Integer
sum(List.of(1.5, 2.5));       // ✅ Double
sum(List.of("a"));            // ❌ compile error
```

- `extends` means "is a subtype of" for **both classes and interfaces**.
- **Multiple bounds:** `<T extends Number & Comparable<T>>`. The class must come first, then interfaces.

Classic example: find the max element.
```java
public static <T extends Comparable<? super T>> T max(List<T> list) {
    T best = list.get(0);
    for (T x : list) if (x.compareTo(best) > 0) best = x;
    return best;
}
```

---

## 6. Generics Are Invariant ⭐ (the big trap)

```java
Integer is a Number            // ✅
List<Integer> is a List<Number> // ❌ NO!

List<Integer> ints = new ArrayList<>();
List<Number> nums = ints;       // compile error
```

**Why?** If it were allowed:
```java
nums.add(3.14);                 // a Double inside a List<Integer>!
Integer x = ints.get(0);        // ClassCastException
```

Arrays **are covariant** (`Integer[]` is an `Object[]`), and that's why they can fail at runtime:
```java
Object[] arr = new Integer[2];
arr[0] = "hello";               // compiles, but throws ArrayStoreException at runtime
```
Generics chose safety: the error happens at compile time.

---

## 7. Wildcards `?`

Wildcards make generic **method parameters** flexible.

### 7a. Unbounded `<?>`: "any type, I only read it as Object"
```java
void printAll(List<?> list) {
    for (Object o : list) System.out.println(o);
}
// list.add("x");   ❌ can't add (only null), because we don't know the type
```

### 7b. Upper bounded `<? extends T>`: **read (producer)**
```java
double sum(List<? extends Number> list) {     // accepts List<Integer>, List<Double>...
    double t = 0;
    for (Number n : list) t += n.doubleValue(); // ✅ safe to READ as Number
    return t;
}
// list.add(5);   ❌ can't ADD. It might be a List<Double>!
```

### 7c. Lower bounded `<? super T>`: **write (consumer)**
```java
void addNumbers(List<? super Integer> list) {  // accepts List<Integer>, List<Number>, List<Object>
    list.add(1);                                // ✅ safe to ADD an Integer
    list.add(2);
    Object o = list.get(0);                     // reading gives only Object
}
```

### PECS: **Producer Extends, Consumer Super** ⭐

| You want to... | Use | Can read as | Can add |
|---|---|---|---|
| Only **read** from it (it produces values) | `? extends T` | `T` | ❌ (only null) |
| Only **write** into it (it consumes values) | `? super T` | `Object` | ✅ `T` |
| Both read and write | Plain `T` (no wildcard) | `T` | ✅ |

The JDK itself:
```java
// Collections.copy: read from src (producer), write to dest (consumer)
public static <T> void copy(List<? super T> dest, List<? extends T> src)
```

**Memory trick:** a `? extends` list is a **shop window** (you look and take, you can't put in).
A `? super` list is a **donation box** (you put in, but you don't know what you'll get back).

### `? extends` vs `T extends`
| `<T extends Number>` | `<? extends Number>` |
|---|---|
| Declares a **named** type you can use again (return type, other params) | Anonymous, used once for flexibility |
| On classes and methods | Only in variable/parameter types |
| `super` **not allowed** | `super` allowed |

**Why can't we write `<T super Integer>`?** A lower bound on a type parameter adds almost nothing: inside the method you could only treat `T` as `Object`. So Java allows `super` only with the wildcard `?`.

---

## 8. Type Erasure ⭐

Generics exist **only at compile time**. The compiler checks types, adds casts, then **erases** type parameters from the bytecode.

```java
// You write
List<String> list = new ArrayList<>();
String s = list.get(0);

// Bytecode is like
List list = new ArrayList();
String s = (String) list.get(0);
```

- `T` becomes `Object` (or its first bound: `<T extends Number>` → `Number`).
- **Why?** Backward compatibility with old (pre-Java 5) code and libraries.
- The compiler may create **bridge methods** to keep overriding working after erasure.

### What you CAN'T do because of erasure
```java
new T();                          // ❌ type is unknown at runtime
new T[10];                        // ❌ generic array creation
if (obj instanceof List<String>)  // ❌ (use List<?>)
static T field;                   // ❌ static can't use the class T
List<int>                         // ❌ primitives not allowed (use Integer)
class MyEx<T> extends Exception   // ❌ generic exceptions not allowed
void m(List<String> l) {}
void m(List<Integer> l) {}        // ❌ same erasure: both are m(List), so it clashes
```

**Runtime check:**
```java
new ArrayList<String>().getClass() == new ArrayList<Integer>().getClass()   // true!
```

### Workarounds
```java
// Pass the Class object ("type token") to create instances
public static <T> T create(Class<T> clazz) throws Exception {
    return clazz.getDeclaredConstructor().newInstance();
}

// Generic array
@SuppressWarnings("unchecked")
T[] arr = (T[]) new Object[10];      // what ArrayList does internally (Object[] elementData)
```

**Super type token** (Jackson / Spring), to keep the full generic type at runtime:
```java
List<User> users = mapper.readValue(json, new TypeReference<List<User>>() {});
ResponseEntity<List<User>> r = restTemplate.exchange(url, GET, null,
        new ParameterizedTypeReference<List<User>>() {});
```
It works because an **anonymous subclass** keeps its generic superclass type in the class metadata.

---

## 9. Raw Types: don't use them

```java
List raw = new ArrayList<String>();   // raw type, compiler warning
raw.add(10);                          // no check → heap pollution
```
Raw types exist only for old code. Use `List<?>` if you really mean "any type".

**Heap pollution:** a variable of a generic type points to an object of the wrong type (through raw types or unchecked casts). This leads to a `ClassCastException` later, far from the real bug.
Generic varargs can cause it too, which is why `@SafeVarargs` exists.

---

## 10. Recursive Generics (seen in real code)

```java
public abstract class Enum<E extends Enum<E>> implements Comparable<E>
public interface Comparable<T> { int compareTo(T o); }

// Fluent builder that returns the right subtype
abstract class Builder<B extends Builder<B>> {
    B name(String n) { this.name = n; return self(); }
    abstract B self();
}
```
It means "`E` must be a subtype of *this very type*", so methods can return or accept the exact subtype.

---

## 11. Real-Project Examples

```java
// Generic API response wrapper
public record ApiResponse<T>(boolean success, T data, String error) {
    public static <T> ApiResponse<T> ok(T data)      { return new ApiResponse<>(true, data, null); }
    public static <T> ApiResponse<T> fail(String e)  { return new ApiResponse<>(false, null, e); }
}
ApiResponse<OrderDto> r = ApiResponse.ok(order);

// Generic paged result
public record Page<T>(List<T> items, int page, long total) { }

// Generic mapper
public interface Mapper<E, D> { D toDto(E entity); E toEntity(D dto); }

// Generic event handler
public interface EventHandler<E extends DomainEvent> { void handle(E event); }
```

---

## 12. Interview Quick Answers

- **What are generics?** Compile-time type safety and reuse, with no casts.
- **What is type erasure?** Generic types are removed after compiling; at runtime `List<String>` is just `List`.
- **Why erasure?** Backward compatibility with pre-Java 5 code.
- **Is `List<Integer>` a subtype of `List<Number>`?** No, generics are invariant. Use `List<? extends Number>`.
- **PECS?** Producer `extends` (read), Consumer `super` (write).
- **Can I add to `List<? extends Number>`?** No (only `null`).
- **Can generics use primitives?** No. Use wrappers (`Integer`). Java's Project Valhalla aims to fix this in the future.
- **Can I create `new T()` or `new T[]`?** No. Pass a `Class<T>`, or cast an `Object[]`.
- **Overload `m(List<String>)` and `m(List<Integer>)`?** No, same erasure → compile error.
- **Difference between `List<?>` and `List<Object>`?** `List<?>` accepts *any* list but you can't add to it. `List<Object>` accepts only a `List<Object>`, but you can add anything to it.
- **What is the diamond operator?** `<>` (Java 7) lets the compiler infer type arguments on `new`.
- **What is a bridge method?** A synthetic method the compiler creates so overriding still works after erasure.
