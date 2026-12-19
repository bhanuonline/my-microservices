# Reflection & Annotations

Frameworks like Spring, Hibernate, Jackson and JUnit are built on these two features.
If you understand them, you understand how `@Autowired`, `@Entity` and `@Test` "magically" work.

---

## 1. Reflection: inspect and change classes at runtime

```java
Class<?> clazz = Class.forName("com.app.Employee");      // or Employee.class / obj.getClass()

Object emp = clazz.getDeclaredConstructor().newInstance();

Field salary = clazz.getDeclaredField("salary");
salary.setAccessible(true);                              // even a private field
salary.set(emp, 50000.0);

Method m = clazz.getMethod("getSalary");
Object value = m.invoke(emp);

for (Method method : clazz.getDeclaredMethods()) { System.out.println(method.getName()); }
```

| API | Returns |
|---|---|
| `getMethods()` | All **public** methods, including inherited ones |
| `getDeclaredMethods()` | All methods **declared in this class** (any access), no inherited ones |
| `getFields()` / `getDeclaredFields()` | Same rule for fields |

### Where it is used
- **Spring:** scans classes, creates beans, injects `@Autowired` fields, builds proxies.
- **Hibernate/JPA:** reads `@Entity`/`@Column`, sets fields from DB rows.
- **Jackson:** maps JSON ↔ objects through getters/fields.
- **JUnit:** finds `@Test` methods and calls them.
- **Dynamic proxies** (`java.lang.reflect.Proxy`): Spring AOP, `@Transactional`, Feign clients, Spring Data repositories.

### Downsides
- **Slow** compared to direct calls (getting better with MethodHandles, and the JIT caches calls).
- **Breaks encapsulation** (`setAccessible(true)` on private members).
- **No compile-time checks**: a typo in a method name becomes a runtime error.
- **Java 9+ modules** block deep reflection into JDK internals (`InaccessibleObjectException`) unless `--add-opens` is used.
- Problems with GraalVM native image (needs reflection config).

---

## 2. Dynamic Proxy (how Spring AOP works, simplified)

```java
interface OrderService { void place(String id); }

OrderService real = new OrderServiceImpl();
OrderService proxy = (OrderService) Proxy.newProxyInstance(
    OrderService.class.getClassLoader(),
    new Class<?>[]{ OrderService.class },
    (p, method, args) -> {
        System.out.println("BEGIN TX");            // like @Transactional
        Object result = method.invoke(real, args);
        System.out.println("COMMIT");
        return result;
    });

proxy.place("O1");
```

- **JDK dynamic proxy** works only with **interfaces**.
- **CGLIB / ByteBuddy** proxies **classes** by subclassing (Spring Boot's default). They can't proxy `final` classes or `final`/`private` methods.
- **Self-invocation trap:** `this.otherMethod()` inside the same bean skips the proxy, so `@Transactional` / `@Async` on `otherMethod` **won't work**.

---

## 3. Annotations

Metadata on code. They do nothing alone; a **compiler, a tool, or a framework at runtime** reads them and acts.

### Built-in
| Annotation | Purpose |
|---|---|
| `@Override` | Compiler checks that you really override |
| `@Deprecated` | Marks old API |
| `@SuppressWarnings("unchecked")` | Hides compiler warnings |
| `@FunctionalInterface` | Compiler checks there is exactly one abstract method |
| `@SafeVarargs` | Generic varargs safety |

### Meta-annotations (annotations on annotations)
| | Meaning |
|---|---|
| `@Retention` | `SOURCE` (dropped by the compiler, e.g. Lombok, `@Override`), `CLASS` (in the .class file, not at runtime, the default), **`RUNTIME`** (readable by reflection, e.g. Spring, JPA) |
| `@Target` | Where it is allowed: `TYPE`, `METHOD`, `FIELD`, `PARAMETER`... |
| `@Inherited` | Subclasses inherit the class-level annotation |
| `@Documented` | Shown in Javadoc |
| `@Repeatable` | Can be used more than once on the same element |

### Custom annotation + processor

```java
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface LogExecutionTime {
    String value() default "";
}

// Read it with reflection
for (Method m : service.getClass().getDeclaredMethods()) {
    if (m.isAnnotationPresent(LogExecutionTime.class)) {
        long start = System.nanoTime();
        m.invoke(service);
        System.out.println(m.getName() + " took " + (System.nanoTime() - start) + " ns");
    }
}
```

In Spring you would do the same with an **aspect**:
```java
@Around("@annotation(LogExecutionTime)")
public Object time(ProceedingJoinPoint pjp) throws Throwable { ... }
```

**Compile-time annotation processing** (`javax.annotation.processing`): Lombok, MapStruct, Dagger generate code during compilation, with no runtime reflection cost.

---

## 4. Interview Quick Answers

- **How does `@Autowired` work?** Spring scans for beans, then uses reflection (field, setter, or constructor) to inject dependencies, processed by `AutowiredAnnotationBeanPostProcessor`.
- **Can reflection access private fields?** Yes, with `setAccessible(true)` (modules may block it for JDK classes).
- **Can reflection break a singleton?** Yes, by calling the private constructor. Use an enum or a guard in the constructor.
- **Why must a Spring `@Transactional` method be public and called from outside the class?** Because the proxy intercepts only external calls on proxyable (non-private) methods.
- **Default annotation retention?** `CLASS`.
