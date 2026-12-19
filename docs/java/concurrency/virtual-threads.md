# Virtual Threads (Java 21) — Deep Dive + Interview Notes

Prerequisites (read first if shaky): platform threads, lifecycle, `ExecutorService`, `CompletableFuture`, ThreadLocal → [thread.md](thread.md).
Spring `@Async` / `@Scheduled` on virtual threads → [../../spring/async/spring-async-scheduling.md](../../spring/async/spring-async-scheduling.md) (Q10).

> **One-line takeaway:** Virtual threads improve **concurrency** (how many tasks can wait at once), **not raw speed** (how fast one task runs).
> Use them when your threads spend most of their time **waiting** (DB, REST, messaging), not **computing**.

**History:** preview in Java 19 (JEP 425) and 20 → **final in Java 21 (JEP 444)** → synchronized pinning fixed in **Java 24 (JEP 491)**.

---

## 1. Four Words You Must Get Right First

| Term | Meaning | Example |
|---|---|---|
| **Concurrency** | Many tasks *in progress* at the same time (they may take turns) | 1,000 requests all waiting on the payment API |
| **Parallelism** | Many tasks *executing* at the same instant (needs many cores) | 8 cores crunching 8 image chunks |
| **Blocking I/O** | The calling code stops and waits for the result | `restTemplate.getForObject(...)`, JDBC `executeQuery()` |
| **Non-blocking I/O** | The call returns at once and the result arrives later via callback | WebClient + Reactor, `CompletableFuture` chains |

Virtual threads give you **massive concurrency while writing plain blocking code**. They do **not** give you more parallelism, since that's still limited by CPU cores.

---

## 2. Platform Thread vs Virtual Thread

A **platform thread** (the classic `java.lang.Thread`) is a thin wrapper over **one OS thread** for its whole life.
A **virtual thread** is a `java.lang.Thread` too, but it's managed by the **JVM**, and it borrows an OS thread only while it is actually running code.

```java
// Platform thread: 1 Java thread = 1 OS thread
Thread t = new Thread(() -> System.out.println("Processing request"));
t.start();
```

| Feature | Platform thread | Virtual thread |
|---|---|---|
| Managed / scheduled by | OS (JVM wraps it) | **JVM** (on carrier threads) |
| Backed by | 1 OS thread, for its whole life | Borrows a carrier OS thread only while running |
| Stack | Fixed OS stack reserved (~1 MB default `-Xss`) | Stored on the **heap** as growable chunks (few hundred bytes–KB) |
| Creation cost | High (system call, memory reservation) | Very low (like creating an object) |
| How many | Thousands (limited by OS / memory) | **Millions** (limited by heap) |
| Blocking on I/O | OS thread is stuck waiting | Virtual thread **unmounts**, carrier runs others |
| Context switch | OS kernel switch (expensive) | JVM switch, done in user space (cheap) |
| Pool them? | Yes, because they're expensive | **No**, create one per task |
| Daemon? | Configurable | **Always daemon** |
| Priority | Configurable | Always `NORM_PRIORITY` (setPriority is ignored) |
| Best for | CPU-intensive work | **I/O-intensive work** |
| Available since | Java 1.0 | Java 21 (standard) |

---

## 3. "Not Faster" — So Why Use Them?

This is the #1 source of confusion. **A virtual thread does not make one task finish sooner.**

### 3.1 Execution time vs waiting time

An order request in an e-commerce service:

| Operation | Time | Thread is… |
|---|---|---|
| Java processing (validation, mapping) | 10 ms | **working** (uses CPU) |
| Inventory API response | 500 ms | waiting |
| Payment API response | 500 ms | waiting |
| MySQL insert | 100 ms | waiting |
| **Total** | **1,110 ms** | **~99% waiting** |

Your code computes for 10 ms but **waits for 1,100 ms**. The question is: *what is the thread doing while it waits?*

- **Platform thread:** it sits idle and blocked, holding an OS thread + ~1 MB stack, unusable by anyone else.
- **Virtual thread:** the JVM **parks** it, unmounts it from its carrier, and the carrier runs another request.

### 3.2 The payment API still takes 1 second

| | Platform thread | Virtual thread |
|---|---|---|
| Payment API response time | 1 s | 1 s (same) |
| While waiting | OS thread occupied, doing nothing | Virtual thread suspended; **carrier free** |
| Resource usage | Higher | Lower |

So virtual threads improve **throughput** (requests handled per second under load), not **latency** (time for one request).

### 3.3 1,000 simultaneous requests, each waiting 1 s on payment

**Scenario A: platform pool of 100**
```
1,000 requests ──► [ 100 threads: all BLOCKED waiting for payment ]
                   [ 900 requests waiting in the executor queue    ]
Batch 1 done at ~1s, batch 2 at ~2s ... batch 10 at ~10s
```
Java isn't slow here. All 100 threads are simply **occupied doing nothing**.

**Scenario B: virtual threads**
```
1,000 requests ──► 1,000 virtual threads ──► all call payment ──► all park
                   8 carrier threads stay free the whole time
All ~1,000 done in ~1s  (if payment service + connection pools can take it)
```
You didn't need 1,000 OS threads to have 1,000 requests in flight.

> ⚠️ "~1 s" assumes nothing else is a bottleneck. Real throughput is still capped by CPU, memory, the payment service's capacity, HTTP connection pools and DB pools (see §9).

### 3.4 What do "cheap to create" and "cheap to manage" mean?

**Creating** a thread means allocating what it needs to run:
- Platform: a system call to the OS, plus a reserved native stack (~1 MB) and kernel structures. This takes microseconds and lots of memory → that's why we **pool** them.
- Virtual: a small Java object on the heap, plus a continuation. This takes nanoseconds-to-microseconds and very little memory → **no need to pool**.

**Managing** a thread means running its lifecycle: scheduling, blocking, waiting, resuming, cleaning up.
- Platform: the **OS kernel** schedules it. Every block/wake is a kernel context switch.
- Virtual: the **JVM** schedules it. Block = save stack to heap, wake = put it back in the scheduler queue. No kernel involvement.

---

## 4. How Virtual Threads Work Internally ⭐

### 4.1 The three layers

```
 JVM ─ Virtual threads (millions)     VT1  VT2  VT3  VT4  VT5 ... VT1000
                                         \    |    |    /
 JVM ─ Scheduler (ForkJoinPool, FIFO)     mounts runnable VTs onto carriers
                                         /         \
 JVM ─ Carrier threads (platform)     Carrier-1 ... Carrier-8
                                         |              |
 OS  ─ OS threads                     OS thread ... OS thread
```

- **Virtual thread** = a `Thread` object + a **continuation** (the saved stack frames and where it stopped).
- **Carrier thread** = an ordinary platform thread in a dedicated `ForkJoinPool` that *runs* virtual threads.
- **Scheduler** = that ForkJoinPool, in FIFO mode. It's separate from `ForkJoinPool.commonPool()`.

Analogy: **carrier = worker, virtual thread = task card**. A worker picks up a card and works on it. When the card says "wait for courier", the worker pins it to the board and picks up another card. When the courier arrives, the card goes back in the queue, and *any* worker may pick it up.

### 4.2 Mount → park → unmount → resume (step by step)

Setup: **1 carrier, 3 virtual threads**, each calling a REST API.

```java
Thread.startVirtualThread(() -> callPaymentAPI());   // VT1, payment takes 2 s
Thread.startVirtualThread(() -> callInventoryAPI()); // VT2, inventory takes 1 s
Thread.startVirtualThread(() -> callDeliveryAPI());  // VT3
```

| Step | Carrier-1 | VT1 | VT2 | VT3 |
|---|---|---|---|---|
| 1 | runs VT1 | **mounted**, sends payment request | queued | queued |
| 2 | **free** | blocks on socket read → **parks**: stack frames copied to heap, **unmounted** | queued | queued |
| 3 | runs VT2 | waiting (state preserved) | **mounted**, calls inventory | queued |
| 4 | runs VT3 | waiting | parks, unmounted | **mounted** |
| 5 (t=1s) | … | waiting | response arrives → **unparked** → queued | done |
| 6 (t=2s) | … | response arrives → unparked → mounted again (**maybe on a different carrier**) → continues | done | |

Key points:
- The **virtual thread** is suspended, **not the carrier**. The virtual thread waits, but the carrier doesn't wait with it.
- The virtual thread is **not destroyed**. Its state is preserved and it **resumes exactly where it stopped**.
- When it resumes, it may run on **any** carrier. Don't assume carrier affinity.

### 4.3 What "preserving state" means

```java
Thread.startVirtualThread(() -> {
    String orderId = "ORD-1";              // local variable
    System.out.println("Step 1 " + orderId);
    callPaymentAPI();                      // blocks 2 s → VT parks here
    System.out.println("Step 2 " + orderId); // continues here, orderId still "ORD-1"
});
```
Output: `Step 1 ORD-1` → (2 s, carrier was busy with other VTs) → `Step 2 ORD-1`.
The thread **does not restart** from Step 1. Its stack frames (locals, return addresses) were saved to the heap and restored.

### 4.4 How does the JVM "know" it's waiting?

There's no magic detection. The **JDK's blocking APIs were rewritten** to be virtual-thread-aware.
When code running on a virtual thread calls something like `socket.read()`, `Thread.sleep()`, `BlockingQueue.take()`, `LockSupport.park()` or `ReentrantLock.lock()`, the JDK internally:
1. registers interest in the event (for sockets, with an OS poller such as epoll/kqueue),
2. calls `Continuation.yield()` → the VT unmounts,
3. when the event fires, the poller **unparks** the VT → it goes back into the scheduler queue.

So **"supported blocking operation"** = a JDK blocking call that has been made virtual-thread aware. Most are. The exceptions are in §8.

### 4.5 How many carrier threads for 1,000 tasks?

**Not 1,000.** By default, parallelism = **number of available processors**.

| Resource | Count (8-core machine) |
|---|---|
| Tasks | 1,000 |
| Virtual threads | 1,000 |
| Carrier threads (default parallelism) | **8** |
| OS threads backing carriers | 8 |

```java
System.out.println(Runtime.getRuntime().availableProcessors());          // e.g. 8
System.out.println(System.getProperty("jdk.virtualThreadScheduler.parallelism")); // null unless you set it
```

Tuning (rarely needed):

| JVM flag | Default | Meaning |
|---|---|---|
| `-Djdk.virtualThreadScheduler.parallelism=16` | `availableProcessors()` | Target number of carriers |
| `-Djdk.virtualThreadScheduler.maxPoolSize=256` | `max(parallelism, 256)` | Hard cap, including temporary compensating carriers |

Why carriers = cores? Carriers only ever do **CPU work** (waiting VTs aren't on a carrier), so more carriers than cores would just add context switching.
The scheduler **may temporarily add carriers** (up to `maxPoolSize`) to compensate when a VT blocks a carrier it can't release (some file I/O, `Object.wait()` in Java 21–23, see §8).

> In containers, `availableProcessors()` honors CPU limits. A pod with `cpu: 2` gets **2 carriers**.

---

## 5. Creating Virtual Threads

```java
// 1. Fire and forget
Thread vt = Thread.startVirtualThread(() -> System.out.println("Running: " + Thread.currentThread()));
// prints: Running: VirtualThread[#21]/runnable@ForkJoinPool-1-worker-1   ← VT id + its current carrier

// 2. Builder, with a name
Thread t = Thread.ofVirtual().name("order-vt").start(() -> process());

// 3. Builder, unstarted + numbered names: order-0, order-1, ...
Thread.Builder builder = Thread.ofVirtual().name("order-", 0);
Thread t2 = builder.unstarted(() -> process());
t2.start();

// 4. ThreadFactory: plug into frameworks that accept a factory
ThreadFactory factory = Thread.ofVirtual().name("worker-", 0).factory();

// 5. ⭐ Recommended: one virtual thread per task
try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
    for (int i = 0; i < 1_000; i++) {
        executor.submit(() -> {
            Thread.sleep(1_000);     // simulate DB/API call → VT parks, carrier is free
            return "Completed";
        });
    }
} // close() waits for all tasks to finish (ExecutorService is AutoCloseable since Java 19)

// Check
Thread.currentThread().isVirtual();
```

Notes:
- `newVirtualThreadPerTaskExecutor()` has **no pool and no queue**. Each `submit()` creates a fresh VT.
- `new Thread(...)` and `Executors.newFixedThreadPool(...)` still give **platform** threads. Nothing changes until you opt in.
- `Thread.ofPlatform()` is the matching builder for platform threads.

### 10,000 sleepers: the classic demo

```java
long start = System.currentTimeMillis();
try (var ex = Executors.newVirtualThreadPerTaskExecutor()) {
    IntStream.range(0, 10_000).forEach(i -> ex.submit(() -> { Thread.sleep(1_000); return i; }));
}
System.out.println(System.currentTimeMillis() - start); // ≈ 1,0xx ms
// Same with newFixedThreadPool(100) → ≈ 100 s (10,000 / 100 batches × 1 s)
// Same with 10,000 platform threads → works, but ~10 GB of reserved stack / may hit OS limits
```

---

## 6. Platform Pool vs Virtual Threads (side by side)

```java
public String processPayment() {
    // blocking REST call to the payment gateway (~1 s)
    return "Payment successful";
}

// Platform: max 100 in flight, 900 queued
ExecutorService pool = Executors.newFixedThreadPool(100);
for (int i = 0; i < 1_000; i++) pool.submit(this::processPayment);

// Virtual: all 1,000 in flight, carriers free while they wait
try (ExecutorService vexec = Executors.newVirtualThreadPerTaskExecutor()) {
    for (int i = 0; i < 1_000; i++) vexec.submit(this::processPayment);
}
```

| | Fixed pool (100) | Virtual per task |
|---|---|---|
| Max requests in flight | 100 | 1,000 |
| Queued | 900 | 0 |
| OS threads | 100 | ~cores |
| Wall time (payment = 1 s, no other limit) | ~10 s | ~1 s |

---

## 7. Real-World Microservices Example

Order placement calls inventory → payment → delivery, then saves to MySQL.

```java
@RestController
class OrderController {
    @PostMapping("/orders")
    OrderResponse place(@RequestBody OrderRequest req) {
        // Plain, readable, blocking code. With spring.threads.virtual.enabled=true
        // each request runs on its own virtual thread.
        inventoryClient.reserve(req.items());      // VT parks ~200 ms
        PaymentResult p = paymentClient.charge(req); // VT parks ~500 ms
        deliveryClient.schedule(req.address());    // VT parks ~150 ms
        return OrderResponse.from(orderRepository.save(Order.from(req, p))); // parks on JDBC
    }
}
```

**Fan-out in parallel** (independent calls) with plain blocking code:

```java
try (var ex = Executors.newVirtualThreadPerTaskExecutor()) {
    Future<Product>  product = ex.submit(() -> productClient.get(id));
    Future<Price>    price   = ex.submit(() -> pricingClient.get(id));
    Future<Reviews>  reviews = ex.submit(() -> reviewClient.get(id));
    return new ProductPage(product.get(), price.get(), reviews.get()); // total ≈ slowest call
}
```

Calling `future.get()` **blocks**, which is fine and cheap on a virtual thread. This is the "write it like synchronous code" benefit.

**In this repo:** `services/order-service/.../config/AsyncConfig.java` defines `virtualEventExecutor` → `Executors.newVirtualThreadPerTaskExecutor()`. Switch `@Async("eventExecutor")` → `@Async("virtualEventExecutor")` to use it.

---

## 8. Pinning & Other Gotchas ⭐

**Pinning** = the virtual thread **cannot unmount** while blocked, so it **holds its carrier**.
With only ~8 carriers, a few pinned VTs can stall the whole application.

| Cause | Java 21–23 | Java 24+ |
|---|---|---|
| Blocking inside `synchronized` block/method | **Pins** | ✅ Fixed (JEP 491). Unmounts normally |
| `Object.wait()` inside `synchronized` | Pins (scheduler adds a compensating carrier) | ✅ Fixed |
| Native method / JNI / foreign function on the stack | Pins | Still pins |
| Class initialization (`<clinit>`) blocking | Pins | Still pins |
| Some file-system I/O | Doesn't unmount; the scheduler **compensates** with an extra carrier | Same |

**Fix for Java 21–23:** replace `synchronized` around blocking code with `ReentrantLock`:

```java
// ❌ pins on Java 21: socket I/O inside synchronized
synchronized (this) { return httpClient.send(req, ofString()); }

// ✅ ReentrantLock is VT-aware: the VT parks and the carrier is released
private final ReentrantLock lock = new ReentrantLock();
lock.lock();
try { return httpClient.send(req, ofString()); } finally { lock.unlock(); }
```

`synchronized` that only guards **short in-memory work** (no I/O) is fine. Pinning only hurts when you **block** while pinned.

**Detecting pinning**
- JFR event **`jdk.VirtualThreadPinned`** (enabled by default, threshold 20 ms): `jcmd <pid> JFR.start` and inspect in JMC.
- `-Djdk.tracePinnedThreads=full|short` prints a stack trace when a pinned thread blocks (**Java 21–23 only**, removed in 24).

### Other gotchas

| Gotcha | Why | Do this |
|---|---|---|
| **Pooling virtual threads** | Pools exist to reuse *expensive* threads. VTs are cheap, so pooling adds nothing and can wrongly limit concurrency | One VT per task. Limit concurrency with a `Semaphore` |
| **ThreadLocal caches** | 1 million VTs = 1 million copies (e.g. a cached `SimpleDateFormat` / big buffer per thread) | Avoid caching expensive objects in ThreadLocal. Use **`ScopedValue`** (final in Java 25) for passing context |
| **CPU-bound work** | Cores are the limit. Long CPU loops also hog a carrier (no time-slicing preemption) | Keep a bounded platform pool / `ForkJoinPool` sized to cores |
| **Thread dumps** | `jstack`-style dumps can't sensibly list a million threads | `jcmd <pid> Thread.dump_to_file -format=json out.json` |
| **Daemon only** | A JVM with only VTs alive exits | Spring Boot: `spring.main.keep-alive=true` for apps that only run schedulers/listeners |
| **Old libraries** | Older JDBC drivers / clients use `synchronized` around I/O (pinning on 21–23) | Upgrade drivers, or run on Java 24+ |

---

## 9. Virtual Threads Don't Remove Downstream Bottlenecks ⭐

1,000 VTs, HikariCP pool = 20:

```
1,000 virtual threads ──► HikariCP (max 20 connections) ──► MySQL
                           20 run queries, 980 park waiting for a connection (cheap, but they still wait)
```

That's fine, and the pool is protecting the DB. But note:
- Never treat VTs as a replacement for a **connection pool**. Keep the pool sized to what the **DB** can handle, not to the thread count.
- If `connectionTimeout` (default 30 s) is short and the queue is long, you'll get `SQLTransientConnectionException` instead of queuing.
- The same applies to **HTTP client connection pools**, **rate limits** of external APIs, **Kafka** producers, and memory.

Limit concurrency explicitly with a **`Semaphore`**, not with a thread-pool size:

```java
private final Semaphore paymentPermits = new Semaphore(50); // payment-service allows 50 concurrent calls

PaymentResult charge(Order o) throws InterruptedException {
    paymentPermits.acquire();                 // VT parks cheaply if 50 already in flight
    try { return paymentClient.charge(o); }
    finally { paymentPermits.release(); }
}
```

Spring's `SimpleAsyncTaskExecutor#setConcurrencyLimit(n)` does the same for `@Async`. Resilience4j **Bulkhead** (semaphore type) also works well.

---

## 10. When to Use, How to Decide

**The one question:** *Is my thread mostly **waiting** or mostly **processing**?*
- Mostly waiting → virtual threads help.
- Mostly processing → little or no benefit.

| Workload | Use VT? | Why |
|---|---|---|
| REST calls to other services | ✅ Yes | Waiting on network |
| JDBC / JPA queries | ✅ Yes | Waiting on DB (pool still limits) |
| Payment gateway / 3rd-party APIs | ✅ Yes | Waiting on network |
| Kafka / RabbitMQ consumers doing blocking calls | ✅ Yes | Waiting |
| File reading/writing | ⚠️ OK | Works, but file I/O may not unmount (compensated) |
| Image/video processing, encryption, big math, JSON of huge payloads | ❌ No gain | CPU is the bottleneck |
| Already fully reactive (WebFlux end-to-end) | ❌ Not needed | No blocking threads to free |

### Decision steps for a real project

1. **Find the bottleneck.** Profile: are request threads mostly in `WAITING`/`BLOCKED` on sockets or the DB? If yes, VTs are a candidate. Is CPU at 100%? Then VTs won't help.
2. **Check the Java version.** On 21–23, audit `synchronized` + I/O (your code + drivers). On 24+, most pinning is gone.
3. **Check libraries.** JDBC driver, HTTP client, and caches should be recent and VT-friendly.
4. **Check downstream limits.** Can the DB pool, other services and rate limits handle *more* concurrent calls? Add semaphores/bulkheads.
5. **Benchmark.** Compare throughput, p99 latency, memory and CPU before and after under realistic load (Gatling/JMeter). Watch JFR for `VirtualThreadPinned`.

**Quiz:** 5,000 requests, each calls a REST API that takes 2 s. Virtual threads, platform threads only, or more CPU cores?
→ **Virtual threads.** The time is spent waiting, so VTs park and free carriers. More cores don't help with waiting.

---

## 11. Virtual Threads vs CompletableFuture vs Reactive

| | Virtual threads | CompletableFuture | Reactive (WebFlux/Reactor) |
|---|---|---|---|
| Style | **Sequential, blocking** code | Async callback chaining | Declarative async pipelines |
| Readability | Plain Java, normal try/catch | `thenCompose`/`exceptionally` chains get complex | Steep learning curve |
| Stack traces / debugging | Normal, meaningful | Fragmented across threads | Hard |
| Blocking calls | ✅ Cheap | Should avoid blocking inside stages | ❌ Must never block |
| Thread management | JVM | Your executor (default `commonPool`) | Event loop (few threads) |
| Backpressure | Manual (semaphore) | None | ✅ Built-in |
| Best for | Blocking I/O at scale, thread-per-request | Composing async results | Streaming, backpressure, fully non-blocking stacks |

- VTs **don't replace** `CompletableFuture`. CF is about **composing** async results. You can even run CF stages on a VT executor: `supplyAsync(task, vtExecutor)`.
- VTs make reactive **optional** for the "I just need lots of concurrent blocking calls" use case. Reactive still wins for streaming and backpressure.

---

## 12. Structured Concurrency & Scoped Values (the companions)

**Structured concurrency** (`StructuredTaskScope`, **preview** since Java 21; API reworked in Java 25): treats subtasks forked from one task as a unit. If one fails, the others get cancelled, and none outlive the scope.

```java
// Java 25 preview API (--enable-preview)
try (var scope = StructuredTaskScope.open()) {      // default: fail if any subtask fails
    Subtask<User>  user  = scope.fork(() -> userClient.get(id));
    Subtask<Order> order = scope.fork(() -> orderClient.latest(id));
    scope.join();                                    // waits; if one fails, the other is cancelled
    return new Dashboard(user.get(), order.get());
}
// Java 21–24 preview: new StructuredTaskScope.ShutdownOnFailure() + join().throwIfFailed()
```

Compared with an `ExecutorService` fan-out: there are **no leaked threads** if one call fails, cancellation is automatic, and thread dumps show the parent/child tree.

**Scoped values** (`ScopedValue`, **final in Java 25**) are an immutable, bounded alternative to ThreadLocal. They're cheap to inherit into child VTs.

```java
static final ScopedValue<String> TENANT = ScopedValue.newInstance();
ScopedValue.where(TENANT, "acme").run(() -> service.handle()); // TENANT.get() == "acme" inside, unset after
```

---

## 13. Spring Boot

```properties
spring.threads.virtual.enabled=true   # Spring Boot 3.2+ on Java 21+
spring.main.keep-alive=true           # optional: keep JVM alive when only VT-based schedulers run
```

What switches to virtual threads:

| Component | Effect |
|---|---|
| Embedded Tomcat / Jetty | Each HTTP request is handled on a VT |
| `@Async` (`applicationTaskExecutor`) | `SimpleAsyncTaskExecutor` with VTs (no pool) |
| `@Scheduled` | `SimpleAsyncTaskScheduler`, each run on its own VT |
| Kafka / RabbitMQ listener containers | Listener threads are VTs |
| `RestClient` / `RestTemplate` / JDBC | Not "switched", but they're blocking calls → they park cheaply on the VT |

It does **not** make every library VT-friendly, raise your Hikari pool, or remove the need for bulkheads. More in [spring-async-scheduling.md Q10](../../spring/async/spring-async-scheduling.md).

---

## 14. Interview Questions

**Q1. Are virtual threads faster than platform threads?**
No. A single task runs at the same speed, and a 1 s API call still takes 1 s. They're cheaper to **create** (heap object vs OS thread + 1 MB stack) and to **manage** (JVM parks/unparks vs kernel context switches). So you can have far more tasks **waiting at once**, which raises **throughput** for I/O-bound apps.

**Q2. Then why use them?**
Most backend time is spent waiting on DB/network. With platform threads, every waiting request holds an OS thread, so the pool size caps concurrency. VTs release the carrier while waiting, so concurrency is capped by downstream capacity instead of thread count, and you keep simple blocking code.

**Q3. What is a carrier thread? How many are there?**
A platform thread in a dedicated FIFO `ForkJoinPool` that executes VTs. By default count = `availableProcessors()` (tunable via `jdk.virtualThreadScheduler.parallelism`). The scheduler may add temporary extras (up to `maxPoolSize`, default 256) to compensate for blocking it can't unmount.

**Q4. What happens when a virtual thread blocks on I/O?**
The JDK's VT-aware blocking code registers with the poller and yields the continuation. The VT's stack frames are saved to the heap, it unmounts, and the carrier picks the next runnable VT. When I/O completes, the VT is unparked, re-queued, mounted on any free carrier, and continues from the exact line it stopped at.

**Q5. Can we create one million virtual threads?**
Yes. Each is a small heap object, so it's limited by heap size, not OS limits. Doing the same with platform threads would need around 1 TB of reserved stack, or would hit OS thread limits.

**Q6. Should we use virtual threads for CPU-intensive tasks?**
No benefit. CPU work is limited by cores. Use a bounded platform pool sized to the cores (or `ForkJoinPool` / parallel streams). Long CPU loops on VTs also hog carriers, because there's no time-slice preemption.

**Q7. Should you pool virtual threads?**
No. Pooling exists to amortize expensive creation, which VTs don't have. To limit concurrency, use a `Semaphore` or bulkhead.

**Q8. What is pinning? How do you fix it?**
A VT that can't unmount while blocked, so it holds its carrier. In Java 21–23 the cause is blocking inside `synchronized` (fix: use `ReentrantLock`, or upgrade to Java 24+ where JEP 491 fixed it). Native/JNI frames still pin. Detect it with the JFR `jdk.VirtualThreadPinned` event (or `-Djdk.tracePinnedThreads` on 21–23).

**Q9. Do virtual threads replace CompletableFuture / reactive?**
No. VTs make *blocking* code scale. CF is for *composing* async results. Reactive adds backpressure and streaming. For a typical thread-per-request REST + JDBC service, VTs give reactive-like scalability with much simpler code.

**Q10. Virtual threads + ThreadLocal?**
They work, but each VT has its own copy, so with a million VTs, per-thread caches use a lot of memory. Use `ScopedValue` for context and don't cache heavy objects per thread.

**Q11. 1,000 VTs and a DB pool of 20. What happens?**
20 run queries, and 980 park while waiting for a connection. That's cheap, but they still wait (and may time out). VTs don't add DB capacity. Size the pool to the DB, and use semaphores/bulkheads for downstream limits.

**Q12. If they're so lightweight, why not use them everywhere?**
"Virtual threads improve scalability for I/O-heavy work by letting many blocked tasks share a few OS threads. They don't speed up CPU-bound work, which is still limited by cores. Downstream systems (DB pools, external APIs) still set the real limit. Pinning and ThreadLocal-heavy libraries need checking. So I enable them for I/O-bound services, keep bulkheads, and benchmark."

**Q13. Can a virtual thread resume on a different carrier?**
Yes. After unparking it goes to the shared queue, and any free carrier may mount it. Code must not depend on carrier identity (e.g., don't rely on a native thread-local).

**Q14. How do you enable them in Spring Boot?**
Use `spring.threads.virtual.enabled=true` (Boot 3.2+, Java 21+). Tomcat/Jetty requests, `@Async`, `@Scheduled` and the Kafka/Rabbit listeners then run on VTs.

**Q15. Are virtual threads daemon threads?**
Always. `setDaemon(false)` throws. Their priority is fixed at `NORM_PRIORITY`.

---

## 15. Rapid-Fire

- Final in → **Java 21 (JEP 444)**; preview in 19/20.
- Virtual thread = `Thread` + **continuation**, scheduled by the **JVM** onto **carrier** platform threads.
- Carriers = `availableProcessors()` by default, in a FIFO **ForkJoinPool**.
- Blocking I/O → VT **parks/unmounts**. The carrier is free. It resumes on **any** carrier, from the same line.
- **Concurrency, not speed.** Throughput ↑, single-request latency unchanged.
- Create: `Thread.startVirtualThread`, `Thread.ofVirtual()`, `Executors.newVirtualThreadPerTaskExecutor()`.
- **Don't pool** them. Limit with `Semaphore`.
- **Pinning**: `synchronized` + blocking (21–23, fixed in 24), native frames. Detect with JFR `jdk.VirtualThreadPinned`.
- Not for CPU-bound work. Not a DB-pool replacement.
- ThreadLocal works but is costly at scale → `ScopedValue`.
- Spring Boot 3.2+: `spring.threads.virtual.enabled=true`.
- Mental model: **the virtual thread waits; the carrier doesn't wait with it.**
