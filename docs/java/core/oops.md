# OOP in Java — Deep Dive + Interview Notes

OOP has 4 pillars: **Encapsulation, Inheritance, Polymorphism, Abstraction**.
Simple goal: model real things as objects, hide the messy details, and reuse code safely.

---

## 1. Encapsulation: "hide data, expose behavior"

Keep fields `private` and allow changes only through methods that **check the rules**.

```java
public class BankAccount {
    private double balance;                       // hidden

    public void withdraw(double amount) {
        if (amount <= 0 || amount > balance)      // rule is enforced in ONE place
            throw new IllegalArgumentException("Invalid amount");
        balance -= amount;
    }
    public double getBalance() { return balance; }
}
```

**Why:** nobody can set `balance = -500` directly. You can change the inside later without breaking callers.
**Trap:** getters + setters for every field is *not* real encapsulation. If anyone can `setBalance(anything)`, the rule is gone.

---

## 2. Inheritance: "is-a"

A child class reuses and extends a parent class with `extends`.

```java
class Vehicle { void start() { System.out.println("Starting"); } }
class Car extends Vehicle { void openTrunk() { } }
```

- Java supports **single inheritance for classes** (one parent), and a class can implement **many interfaces**.
- **Why no multiple class inheritance?** The **diamond problem**: if B and C both override `A.show()` and D extends both, which `show()` does D get?
- With interfaces and default methods, a diamond is possible. Java forces you to override and choose:
  ```java
  interface A { default void hi() { System.out.println("A"); } }
  interface B { default void hi() { System.out.println("B"); } }
  class C implements A, B {
      public void hi() { A.super.hi(); }   // must resolve explicitly
  }
  ```
- Constructors are **not inherited**. Private members are not *accessible* in the child (they still exist inside the object).
- Every class extends `Object` if it doesn't say otherwise.

### Types of inheritance
Single, Multilevel (A→B→C), Hierarchical (A→B, A→C). Multiple and Hybrid work only through interfaces.

---

## 3. Polymorphism: "one name, many forms"

### 3a. Compile-time (static) = **Method Overloading**
Same method name, **different parameter list** in the same class. The compiler picks the method.

```java
int add(int a, int b)          { return a + b; }
double add(double a, double b) { return a + b; }
int add(int a, int b, int c)   { return a + b + c; }
```
- Changing **only the return type** is NOT overloading (compile error).
- Overload resolution order: exact match → widening (`int`→`long`) → boxing (`int`→`Integer`) → varargs.

```java
void m(long x)    { System.out.println("long"); }
void m(Integer x) { System.out.println("Integer"); }
m(5);   // prints "long"  (widening beats boxing)
```

### 3b. Runtime (dynamic) = **Method Overriding**
The child gives its own version of a parent method. The JVM picks the method at **runtime** based on the **actual object**, not the reference type (dynamic method dispatch).

```java
class Animal { void sound() { System.out.println("..."); } }
class Dog extends Animal { @Override void sound() { System.out.println("Bark"); } }

Animal a = new Dog();   // upcasting
a.sound();              // "Bark": decided at runtime
```

### Overriding rules (very common question)

| Rule | Detail |
|---|---|
| Signature | Same name + same parameters |
| Return type | Same, or a **subtype** (covariant return) |
| Access | Same or **wider** (`protected` → `public` OK, not the other way) |
| Checked exceptions | Same, narrower, or none. **Cannot add new or broader checked** exceptions |
| `static` methods | Not overridden, they are **hidden** (chosen by reference type) |
| `private` / `final` methods | Can't be overridden |
| Fields | **Not polymorphic**. `a.name` uses the reference type |

```java
class P { String name = "P"; static void s() { System.out.println("P static"); } }
class C extends P { String name = "C"; static void s() { System.out.println("C static"); } }

P obj = new C();
System.out.println(obj.name);  // "P"        (fields: reference type)
obj.s();                       // "P static" (static: reference type, method hiding)
```

### Overloading vs Overriding

| | Overloading | Overriding |
|---|---|---|
| Where | Same class (or subclass) | Parent → child |
| Parameters | Must differ | Must be the same |
| Binding | Compile time | Runtime |
| Return type | Can differ | Same or covariant |
| `static` | Can be overloaded | Can't be overridden (hidden) |

---

## 4. Abstraction: "show WHAT, hide HOW"

The caller knows *what* a thing does, not *how*. In Java: **abstract classes** and **interfaces**.

```java
interface PaymentGateway { void pay(double amount); }

class RazorpayGateway implements PaymentGateway { public void pay(double a) { /* API call */ } }
class StripeGateway   implements PaymentGateway { public void pay(double a) { /* API call */ } }

// Caller depends on the abstraction only
class CheckoutService {
    private final PaymentGateway gateway;
    CheckoutService(PaymentGateway gateway) { this.gateway = gateway; }
}
```

### Abstraction vs Encapsulation (asked a lot)
- **Abstraction** = design level. *What* to show (an interface hides the implementation).
- **Encapsulation** = code level. *How* to protect data (private fields + controlled access).

---

## 5. Abstract Class vs Interface

| | Abstract class | Interface |
|---|---|---|
| Methods | Abstract + concrete | Abstract; `default` and `static` (Java 8); `private` (Java 9) |
| Fields | Any (instance state allowed) | Only `public static final` constants |
| Constructor | Yes (runs when a child is created) | No |
| Inheritance | `extends` one | `implements` many |
| Access modifiers | Any | Methods `public` by default |
| Use when | Classes are closely **related** and **share state/code** (template) | A **capability/contract** that unrelated classes can have (`Comparable`, `Runnable`) |

**Can an abstract class have a constructor?** Yes. You can't do `new` on it, but the child's `super()` calls it to set up shared fields.

**Why have abstract classes if interfaces have default methods?** Interfaces still **can't hold instance state** or have constructors. Default methods exist mainly so old interfaces can get new methods without breaking (e.g. `List.forEach`).

**Functional interface:** exactly one abstract method (`Runnable`, `Comparator`). Can be used with lambdas. `@FunctionalInterface` is optional but lets the compiler check it.

**Marker interface:** no methods (`Serializable`, `Cloneable`, `RandomAccess`). It "tags" a class. Annotations are the modern alternative.

---

## 6. Association, Aggregation, Composition

| Relation | Meaning | Lifetime | Example |
|---|---|---|---|
| Association | Uses / knows about | Independent | Teacher ↔ Student |
| Aggregation | "has-a" (weak) | Child can live alone | Department has Employees |
| Composition | "part-of" (strong) | Child dies with the parent | House has Rooms, Order has OrderLines |

### Composition over Inheritance (why?)
- Inheritance is **tight coupling**. Parent changes can break children (fragile base class).
- You can't swap a parent at runtime, but you **can** swap a composed object (Strategy pattern, DI).
- Bad example from the JDK: `Stack extends Vector` inherited methods a stack shouldn't have, like `add(index)`.
- Use inheritance only for a true, stable **is-a** relationship (Liskov holds).

---

## 7. Casting: Upcasting & Downcasting

```java
Animal a = new Dog();            // upcast: implicit, always safe
Dog d = (Dog) a;                 // downcast: explicit, checked at runtime
Cat c = (Cat) a;                 // ClassCastException at runtime!

if (a instanceof Dog dog) { dog.fetch(); }   // safe (Java 16+)
```

---

## 8. Constructor & Initialization Order

```java
class Parent {
    static { System.out.println("1. Parent static block"); }
    { System.out.println("3. Parent instance block"); }
    Parent() { System.out.println("4. Parent constructor"); }
}
class Child extends Parent {
    static { System.out.println("2. Child static block"); }
    { System.out.println("5. Child instance block"); }
    Child() { System.out.println("6. Child constructor"); }
}
new Child();
```
**Order:** static blocks (parent → child, once at class load) → parent instance blocks + constructor → child instance blocks + constructor.
A second `new Child()` prints only 3–6.

**Trap: calling an overridable method from a constructor.** The child's override runs *before* the child's fields are set, so it sees `null`/`0`.

---

## 9. Interview Quick Answers

- **Pillars of OOP?** Encapsulation, Inheritance, Polymorphism, Abstraction.
- **Is Java 100% OOP?** No. It has primitives (`int`, `char`) and static members.
- **Can we override a private method?** No. It's not visible to the child; a same-named method is a new method.
- **Can we override a static method?** No, only hide it.
- **Can we overload `main`?** Yes. **Override `main`?** No (it's static).
- **Can an interface extend a class?** No. It can extend other interfaces (more than one).
- **Can a class be both `abstract` and `final`?** No. One says "must be extended", the other "can't be extended".
- **Covariant return type?** An overriding method may return a subtype of the parent's return type.
- **What is dynamic method dispatch?** The JVM picks an overridden method at runtime from the actual object type (through the vtable).
