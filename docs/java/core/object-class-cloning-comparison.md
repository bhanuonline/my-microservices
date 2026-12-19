# Object Class, Cloning, Comparable vs Comparator

---

## 1. Methods of `java.lang.Object`

Every class extends `Object`, so every object has these:

| Method | Purpose | Override? |
|---|---|---|
| `equals(Object)` | Logical equality (default = `==`) | Yes, for value objects |
| `hashCode()` | Bucket number for hash collections | **Always together with `equals`** |
| `toString()` | Text form (default `ClassName@hexHash`) | Yes, for logging/debugging |
| `clone()` | Field-by-field copy (protected) | Rarely; prefer copy constructors |
| `getClass()` | Runtime class (final) | No |
| `wait()`, `notify()`, `notifyAll()` | Thread coordination on the monitor (final) | No |
| `finalize()` | Before GC (**deprecated**) | No |

**Why are `wait/notify` in `Object` and not in `Thread`?** Because **any object can be a lock (monitor)**, and the waiting is done on the lock, not on a thread. They must be called while holding that lock (inside `synchronized`), or you get `IllegalMonitorStateException`.

---

## 2. equals() & hashCode() Contract (summary)

1. If `a.equals(b)` → `a.hashCode() == b.hashCode()` **must** be true.
2. Same hashCode → objects are **not necessarily** equal (collision).
3. `equals` must be reflexive, symmetric, transitive, consistent, and `x.equals(null) == false`.

```java
@Override
public boolean equals(Object o) {
    if (this == o) return true;
    if (!(o instanceof Employee e)) return false;
    return id == e.id && Objects.equals(email, e.email);
}
@Override
public int hashCode() { return Objects.hash(id, email); }
```

**What breaks if you override only `equals`?** Two "equal" objects land in different HashMap buckets, so you get duplicates in a `HashSet` and `map.get()` returns `null`.
**Use immutable fields** in equals/hashCode. If a field changes after the object is put into a HashMap, the object is "lost" in the wrong bucket.
**Tip:** `record` generates correct `equals/hashCode/toString` for you.

More: `final.md` → equals/hashCode sections, and `../collections/hashmap-deep-dive.md`.

---

## 3. Cloning: Shallow vs Deep Copy

### Shallow copy
Copies field values. For reference fields, **only the reference is copied**, so both objects share the inner objects.

```java
class Employee implements Cloneable {
    String name;
    Address address;            // reference type

    @Override
    public Employee clone() {
        try {
            return (Employee) super.clone();   // shallow
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }
}

Employee e2 = e1.clone();
e2.address.city = "Pune";       // e1.address.city ALSO becomes "Pune"!
```

### Deep copy
Inner mutable objects are also copied.

```java
@Override
public Employee clone() {
    Employee copy = (Employee) super.clone();
    copy.address = address.clone();            // copy nested object too
    return copy;
}
```

### Why `clone()` is considered broken (Effective Java)
- `Cloneable` is a marker interface with **no `clone()` method** in it. Odd design.
- If you forget `Cloneable`, you get `CloneNotSupportedException`.
- It doesn't call constructors, and it doesn't work with `final` fields that need a new value.

**Better options:**
```java
// Copy constructor
public Employee(Employee other) {
    this.name = other.name;
    this.address = new Address(other.address);
}
// Static factory
public static Employee copyOf(Employee e) { return new Employee(e); }
```
Other options: serialization-based deep copy (slow), Jackson `convertValue`, MapStruct.
For collections: `new ArrayList<>(list)` is shallow; `List.copyOf(list)` gives an unmodifiable shallow copy.

---

## 4. Comparable vs Comparator ⭐

| | `Comparable<T>` | `Comparator<T>` |
|---|---|---|
| Package | `java.lang` | `java.util` |
| Method | `compareTo(T o)` | `compare(T a, T b)` |
| Where | **Inside** the class | **Outside** (separate class / lambda) |
| How many orders | One "natural" order | As many as you want |
| Change class? | Yes, you must edit the class | No, works on classes you can't change |
| Used by | `Collections.sort(list)`, `TreeMap`, `TreeSet` | `list.sort(cmp)`, `new TreeMap<>(cmp)` |

```java
// Comparable: natural order by id
class Employee implements Comparable<Employee> {
    int id; String name; double salary;
    public int compareTo(Employee o) { return Integer.compare(this.id, o.id); }
}

// Comparator: many orders, Java 8 style
Comparator<Employee> bySalaryDescThenName =
    Comparator.comparingDouble(Employee::getSalary).reversed()
              .thenComparing(Employee::getName);

list.sort(bySalaryDescThenName);
list.sort(Comparator.comparing(Employee::getName, Comparator.nullsLast(String::compareTo)));
```

**Return value:** negative → `a` comes first, 0 → equal, positive → `b` comes first.

**Trap:** `return this.id - o.id;` can **overflow** for big or negative numbers. Use `Integer.compare(a, b)`.

**Trap:** `compareTo` should be *consistent with equals*. `TreeSet`/`TreeMap` use `compareTo` (not `equals`) to find duplicates. If two different employees compare as 0, one is silently dropped.

---

## 5. Interview Quick Answers

- **Default `toString()` output?** `getClass().getName() + "@" + Integer.toHexString(hashCode())`.
- **Is default `hashCode()` the memory address?** Not exactly. It's an identity hash made by the JVM (often random or thread-based) and stored in the object header. Objects can move during GC, but the hash stays the same.
- **Can two unequal objects have the same hashCode?** Yes (collision).
- **Why is `clone()` protected?** So a class has to opt in by overriding it as public.
- **Shallow or deep: `ArrayList.clone()`?** Shallow. The elements are shared.
