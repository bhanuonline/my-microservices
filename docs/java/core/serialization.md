# Serialization in Java — Interview Notes

**Serialization** = turn an object into a byte stream (to save to a file, send over the network, or cache).
**Deserialization** = rebuild the object from the bytes.

---

## 1. Basic Example

```java
class User implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;

    private String name;
    private transient String password;   // NOT serialized → null after reading
    private static String company;       // NOT serialized (belongs to the class)
}

// Write
try (ObjectOutputStream out = new ObjectOutputStream(new FileOutputStream("user.ser"))) {
    out.writeObject(user);
}
// Read
try (ObjectInputStream in = new ObjectInputStream(new FileInputStream("user.ser"))) {
    User u = (User) in.readObject();
}
```

- `Serializable` is a **marker interface** (no methods).
- **Every field's type** must also be serializable (or `transient`), or you get `NotSerializableException`.
- On deserialization, the **constructor of the class is NOT called**. The no-arg constructor of the **first non-serializable parent** *is* called.

---

## 2. `serialVersionUID` — why it matters ⭐

It is the **version number** of the class.
On read, the JVM compares the UID in the bytes with the UID of the current class. If they differ → `InvalidClassException`.

- If you **don't declare it**, the JVM computes one from the class structure. Adding a field, a method or even recompiling with a different compiler can change it, and then old data can't be read.
- **Always declare it explicitly.** Change it only when you make an incompatible change on purpose.

**Compatible changes** (with the same UID): adding fields (they get default values), adding methods.
**Incompatible:** changing a field type, changing the class hierarchy, making a class non-serializable.

---

## 3. Inheritance Cases

| Parent | Child | Result |
|---|---|---|
| Serializable | (auto) Serializable | Everything is serialized |
| **Not** Serializable | Serializable | Parent fields are NOT saved; the parent **must have a no-arg constructor**, which runs on read and resets the parent fields |

To stop a child of a serializable parent from being serialized: throw `NotSerializableException` in `writeObject`/`readObject`.

---

## 4. Custom Serialization

```java
@Serial
private void writeObject(ObjectOutputStream out) throws IOException {
    out.defaultWriteObject();
    out.writeObject(encrypt(password));          // save an encrypted version
}
@Serial
private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
    in.defaultReadObject();
    this.password = decrypt((String) in.readObject());
}
```

`readResolve()`: replaces the deserialized object (keeps a **singleton** a singleton).
```java
@Serial
private Object readResolve() { return INSTANCE; }
```

---

## 5. Serializable vs Externalizable

| | `Serializable` | `Externalizable` |
|---|---|---|
| Control | JVM does it (you can customize) | **You** write `writeExternal` / `readExternal` |
| Constructor | Not called on read | **Public no-arg constructor required** (it is called) |
| `transient` | Respected | Doesn't matter (you choose what to write) |
| Performance | Slower (reflection, metadata) | Can be faster and smaller |

---

## 6. Security Warning ⚠️

Java native deserialization of **untrusted data** is a well-known security hole (deserialization gadget-chain attacks → remote code execution).
- Never deserialize bytes from users or the network with `ObjectInputStream` unless you trust the source.
- If you must, use **`ObjectInputFilter`** (Java 9+) to allow-list classes.
- Modern apps use **JSON (Jackson), Protobuf, Avro** instead. That's what REST APIs and Kafka use.

---

## 7. Where It Shows Up in Real Projects

- **HTTP session replication** (session attributes must be `Serializable`). Hybris cluster sessions are an example.
- **Distributed caches** (Redis with JDK serializer, Hazelcast, Ehcache disk).
- **RMI** (legacy).
- Spring Boot + Redis: prefer `GenericJackson2JsonRedisSerializer` over the JDK serializer.

---

## 8. Interview Quick Answers

- **Are static fields serialized?** No.
- **Transient + final field?** Not serialized. After read it has the default value (final can't be set again without reflection).
- **Can we serialize a class with a non-serializable field?** Only if the field is `transient` (or you handle it in custom `writeObject`).
- **Is the constructor called on deserialization?** No for the serializable class; yes for the first non-serializable parent.
- **How do you stop serialization of a class?** Don't implement `Serializable`; or, if the parent does, throw `NotSerializableException` in `writeObject`.
- **Records & serialization?** Records serialize through their **canonical constructor**, which is safer because validation runs.
