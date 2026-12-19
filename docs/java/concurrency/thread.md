# Threads & Concurrency — Deep Dive + Interview Notes

Already covered in `../core/final.md` (not repeated here, read those sections there):
**Java Memory Model / happens-before**, **CPU caches**, **ReentrantLock**, **ReentrantReadWriteLock**, **CountDownLatch & CyclicBarrier**, **CopyOnWriteArrayList**.
`volatile` vs `AtomicInteger` → `../core/keyword.md`. ConcurrentHashMap → `../collections/map-and-set.md`.

---

## 1. What Is a Thread?

A thread is the smallest unit of execution within a process. Java runs in a JVM process, and that process can have
many threads running at the same time. They **share the same heap memory**, but each has its own stack, program counter and local variables.

```
JVM Process
├── Main Thread
├── Thread-1  ──┐
├── Thread-2    ├── Share: Heap, Static fields, Open files
└── Thread-N  ──┘
Each has its own: Stack, PC Register, Local vars
```

### Process vs Thread
| | Process | Thread |
|---|---|---|
| Memory | Own address space | Shares the process heap |
| Create / switch cost | Heavy | Lighter |
| Communication | IPC (sockets, pipes) | Shared objects (needs synchronization) |
| Crash | Doesn't affect other processes | An uncaught error kills only that thread, but bad shared state can hurt the whole app |

### Concurrency vs Parallelism
- **Concurrency:** many tasks *in progress* at once (they can take turns on one core).
- **Parallelism:** many tasks *running at the same instant* on many cores.

---

## 2. Thread Lifecycle (States)

```
NEW ──start()──→ RUNNABLE ←──────────────────────────────┐
                    │                                     │
     ┌──────────────┼──────────────────┐                  │
     ▼              ▼                  ▼                  │
  BLOCKED        WAITING         TIMED_WAITING ───────────┘
 (wants a      (wait(), join(),  (sleep(ms), wait(ms),
  monitor lock)  park())          join(ms), parkNanos)
                    │
                    ▼
               TERMINATED (run() finished or threw an exception)
```

| State | Meaning |
|---|---|
| `NEW` | Thread created but `start()` not called |
| `RUNNABLE` | Ready to run **or** actually running. Java has no separate "RUNNING" state; the OS scheduler decides |
| `BLOCKED` | Waiting to get a `synchronized` lock |
| `WAITING` | Called `wait()`, `join()` with no timeout, or `LockSupport.park()` |
| `TIMED_WAITING` | Called `sleep(ms)`, `wait(ms)`, `join(ms)` |
| `TERMINATED` | `run()` completed or threw an exception |

A thread waiting on a `ReentrantLock` shows as **WAITING** (it uses `park`), not BLOCKED. You see this in thread dumps.

---

## 3. Creating Threads

```java
// 1. Extend Thread (avoid: uses up your one superclass)
class MyThread extends Thread { public void run() { System.out.println("run"); } }
new MyThread().start();

// 2. Implement Runnable (better: task separated from thread)
Runnable task = () -> System.out.println("run");
new Thread(task, "worker-1").start();

// 3. Callable + ExecutorService (returns a value / throws checked exceptions) ⭐ real code
ExecutorService pool = Executors.newFixedThreadPool(4);
Future<Integer> f = pool.submit(() -> 42);
Integer result = f.get();                  // blocks until done

// 4. Virtual thread (Java 21)
Thread.startVirtualThread(() -> callRemoteApi());
```

### Runnable vs Callable
| | `Runnable` | `Callable<V>` |
|---|---|---|
| Method | `void run()` | `V call() throws Exception` |
| Returns a value | ❌ No | ✅ Yes |
| Checked exceptions | ❌ Must handle inside | ✅ Can throw |
| Used with | `Thread`, `execute()`, `submit()` | `submit()`, `invokeAll()` |

### `start()` vs `run()` ⭐
- `start()` → creates a **new thread**, which then calls `run()`.
- Calling `run()` directly → just a normal method call on the **current** thread. No new thread.
- Calling `start()` twice → `IllegalThreadStateException`.

---

## 4. Useful Thread Methods

| Method | What it does |
|---|---|
| `sleep(ms)` | Pause the current thread. **Keeps any locks it holds** |
| `join()` | Wait for another thread to finish |
| `interrupt()` | Ask a thread to stop (sets a flag; wakes it from sleep/wait with `InterruptedException`) |
| `isInterrupted()` / `Thread.interrupted()` | Check the flag / check **and clear** it |
| `yield()` | Hint to the scheduler to let others run (rarely useful) |
| `setDaemon(true)` | Background thread; the JVM exits without waiting for it (must be set before `start()`) |
| `setPriority(1..10)` | Hint only, depends on the OS. Don't rely on it |
| `currentThread()` | The thread running this code |

### `sleep()` vs `wait()` ⭐
| | `Thread.sleep()` | `Object.wait()` |
|---|---|---|
| Class | `Thread` (static) | `Object` |
| Releases the lock? | ❌ No | ✅ Yes |
| Needs `synchronized`? | No | **Yes**, or `IllegalMonitorStateException` |
| Woken by | Time passes / interrupt | `notify()` / `notifyAll()` / timeout / interrupt |
| Purpose | Pause | Wait for a **condition** set by another thread |

### Stopping a thread correctly
`Thread.stop()` is deprecated (and removed in recent JDKs): it can leave objects half-updated. Use **interruption**:

```java
Thread worker = new Thread(() -> {
    while (!Thread.currentThread().isInterrupted()) {
        try {
            doWork();
            Thread.sleep(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();   // restore the flag, then exit the loop
            break;
        }
    }
});
worker.start();
worker.interrupt();
```
**Never swallow `InterruptedException`.** Restore the flag or rethrow it.

### Daemon vs user threads
- **User thread** (default): the JVM waits for all of them before exiting.
- **Daemon thread**: background helper (the GC is one). When only daemon threads are left, the JVM exits, and their `finally` blocks may not run.

---

## 5. Race Conditions & `synchronized`

```java
class Counter {
    private int count = 0;
    public void increment() { count++; }   // ❌ read → add → write: 3 steps, threads interleave
}
```
Two threads both read 5 and both write 6: **lost update**. This is a **race condition**.
The code that touches shared data is the **critical section**.

**Fixes:**
```java
public synchronized void increment() { count++; }   // lock on 'this'
// or
private final AtomicInteger count = new AtomicInteger();
count.incrementAndGet();                            // lock-free CAS
// or, for high-contention counters
private final LongAdder adder = new LongAdder();
adder.increment();
```

`synchronized` gives **mutual exclusion + visibility**, and it is **reentrant**. Details are in `../core/keyword.md`.
Keep synchronized blocks **small**. Lock on a `private final Object lock = new Object()`, not on `this` or a String literal, so outside code can't take your lock.

### Thread safety strategies (best first)
1. **No shared state**: local variables, method parameters.
2. **Immutable objects**: records, `final` fields, `List.of`.
3. **Thread confinement**: `ThreadLocal`, one object per thread.
4. **Thread-safe classes**: `ConcurrentHashMap`, `AtomicXxx`, `BlockingQueue`.
5. **Locks**: `synchronized`, `ReentrantLock`.

---

## 6. wait / notify: Producer–Consumer ⭐

```java
class Buffer {
    private final Queue<Integer> q = new LinkedList<>();
    private final int capacity = 5;

    public synchronized void put(int v) throws InterruptedException {
        while (q.size() == capacity) wait();   // WHILE, not if (spurious wakeups)
        q.add(v);
        notifyAll();
    }
    public synchronized int take() throws InterruptedException {
        while (q.isEmpty()) wait();
        int v = q.poll();
        notifyAll();
        return v;
    }
}
```
- Always call `wait()` in a **`while` loop**: threads can wake up for no reason (*spurious wakeup*), or another thread may have taken the item first.
- Prefer `notifyAll()`. `notify()` wakes just one thread, which may be the wrong one, and the others can wait forever.

**In real code, use a `BlockingQueue`:**
```java
BlockingQueue<Order> queue = new ArrayBlockingQueue<>(100);
queue.put(order);          // blocks when full
Order o = queue.take();    // blocks when empty
```

| BlockingQueue | Note |
|---|---|
| `ArrayBlockingQueue` | Bounded, array-based, one lock |
| `LinkedBlockingQueue` | Optionally bounded (**default is unbounded!**), two locks (put/take) |
| `PriorityBlockingQueue` | Ordered by priority, unbounded |
| `DelayQueue` | An element becomes available after its delay |
| `SynchronousQueue` | No storage: each `put` waits for a `take` (used by `newCachedThreadPool`) |

---

## 7. ExecutorService & Thread Pools ⭐

**Why pools?** Creating a thread is expensive (OS thread, ~1 MB stack). A pool **reuses** a fixed number of threads, **limits** how many run, and **queues** the extra tasks.

```java
ExecutorService pool = Executors.newFixedThreadPool(4);
pool.execute(() -> log());                      // fire and forget (Runnable)
Future<String> f = pool.submit(() -> fetch());  // get a result
List<Future<String>> all = pool.invokeAll(tasks);
String fastest = pool.invokeAny(tasks);         // first one to succeed

pool.shutdown();                                // stop accepting tasks; finish the queued ones
if (!pool.awaitTermination(30, TimeUnit.SECONDS)) {
    pool.shutdownNow();                         // interrupt running tasks
}
```
In Java 19+, `ExecutorService` is `AutoCloseable`: `try (var pool = Executors.newVirtualThreadPerTaskExecutor()) { ... }`.

### Factory methods (and their traps)
| Factory | Threads | Queue | Trap |
|---|---|---|---|
| `newFixedThreadPool(n)` | n | **Unbounded** `LinkedBlockingQueue` | Queue can grow until **OOM** |
| `newCachedThreadPool()` | 0 → **unlimited** | `SynchronousQueue` | Can create thousands of threads |
| `newSingleThreadExecutor()` | 1 | Unbounded | Tasks run in order; same OOM risk |
| `newScheduledThreadPool(n)` | n | Delay queue | For periodic jobs |
| `newWorkStealingPool()` | = CPU cores | Per-thread deques | A `ForkJoinPool` |
| `newVirtualThreadPerTaskExecutor()` | One virtual thread per task | — | Java 21, for blocking I/O |

**In production, create a `ThreadPoolExecutor` yourself** so everything is bounded and named:

```java
ThreadPoolExecutor pool = new ThreadPoolExecutor(
    4,                                   // corePoolSize
    8,                                   // maximumPoolSize
    60, TimeUnit.SECONDS,                // keepAlive for threads above core
    new ArrayBlockingQueue<>(500),       // BOUNDED queue
    new ThreadFactoryBuilder().setNameFormat("order-worker-%d").build(), // Guava; or a custom ThreadFactory
    new ThreadPoolExecutor.CallerRunsPolicy());   // what to do when full
```

### How ThreadPoolExecutor handles a new task ⭐ (very common question)
```
1. Running threads < core?             → start a NEW thread (even if others are idle)
2. Otherwise, is the queue not full?   → put the task in the QUEUE
3. Queue full and threads < max?       → start a NEW thread (above core)
4. Queue full and threads == max?      → REJECT (RejectedExecutionHandler)
```
**Surprise:** threads above `core` are created only when the **queue is full**. With an unbounded queue, `max` is never used.

### Rejection policies
| Policy | Behaviour |
|---|---|
| `AbortPolicy` (default) | Throws `RejectedExecutionException` |
| `CallerRunsPolicy` | The submitting thread runs the task itself → natural **back-pressure** |
| `DiscardPolicy` | Silently drops it |
| `DiscardOldestPolicy` | Drops the oldest queued task and retries |

### Pool size rule of thumb
- **CPU-bound:** `threads ≈ number of cores` (`Runtime.getRuntime().availableProcessors()`).
- **I/O-bound:** `threads ≈ cores × (1 + wait time / compute time)`, so more threads. Or just use virtual threads.

### Exceptions in pool tasks
- `execute()`: the exception kills that worker thread and goes to the `UncaughtExceptionHandler` (it gets printed).
- `submit()`: the exception is **stored in the Future** and is silent until you call `get()` → `ExecutionException`. **A common source of "lost" errors.**

---

## 8. Future vs CompletableFuture ⭐

`Future` problems: `get()` **blocks**, you can't chain steps, can't combine futures, and there is no proper error callback.

```java
CompletableFuture<User>  userF  = CompletableFuture.supplyAsync(() -> userClient.get(id), ioPool);
CompletableFuture<List<Order>> ordersF = CompletableFuture.supplyAsync(() -> orderClient.list(id), ioPool);

CompletableFuture<Dashboard> dash = userF
    .thenCombine(ordersF, Dashboard::new)               // run both in PARALLEL, then join
    .orTimeout(2, TimeUnit.SECONDS)                     // Java 9
    .exceptionally(ex -> Dashboard.empty());            // fallback

Dashboard d = dash.join();                               // like get(), but throws an unchecked exception
```

| Method | Use |
|---|---|
| `supplyAsync` / `runAsync` | Start async work (with or without a result) |
| `thenApply` | Transform the result (like `map`) |
| `thenCompose` | Chain another async call (like `flatMap`) |
| `thenCombine` | Join two independent futures |
| `thenAccept` / `thenRun` | Consume the result / run an action afterwards |
| `allOf` / `anyOf` | Wait for all / the first |
| `exceptionally` / `handle` / `whenComplete` | Error handling |
| `orTimeout` / `completeOnTimeout` | Timeouts |

**Trap:** without an executor argument, async methods use the shared **`ForkJoinPool.commonPool()`** (cores − 1 threads). Blocking I/O there starves every other user of the pool (including parallel streams). **Pass your own executor for I/O.**

---

## 9. ThreadLocal

Each thread gets its **own copy** of a variable.

```java
private static final ThreadLocal<SimpleDateFormat> FMT =
        ThreadLocal.withInitial(() -> new SimpleDateFormat("yyyy-MM-dd"));   // SimpleDateFormat isn't thread-safe

// Request context (what Spring does for security and transactions)
public final class RequestContext {
    private static final ThreadLocal<String> TENANT = new ThreadLocal<>();
    public static void set(String t) { TENANT.set(t); }
    public static String get()       { return TENANT.get(); }
    public static void clear()       { TENANT.remove(); }
}
// In a filter:
try { RequestContext.set(tenant); chain.doFilter(req, res); }
finally { RequestContext.clear(); }   // ⚠ ALWAYS remove: pool threads are reused
```

- Used by: Spring's `SecurityContextHolder`, `TransactionSynchronizationManager`, `RequestContextHolder`, SLF4J **MDC**, Hibernate sessions.
- **Leak / data-bleed risk:** in a thread pool the thread never dies. If you forget `remove()`, the **next request sees the previous user's data**, and the memory is never freed.
- **Doesn't flow to other threads:** `@Async`, `CompletableFuture` and new threads don't see it (`InheritableThreadLocal` copies only when a thread is *created*, which doesn't work well with pools).
- With virtual threads (millions of them), ThreadLocals cost a lot of memory. Java 25 adds **`ScopedValue`** as the immutable, bounded alternative.

---

## 10. Deadlock, Livelock, Starvation ⭐

### Deadlock
Two threads each hold one lock and wait for the other's lock, forever.

```java
// Thread 1                       // Thread 2
synchronized (accountA) {         synchronized (accountB) {
    synchronized (accountB) {         synchronized (accountA) {   // 💀 both stuck
```

**The 4 conditions (all needed):** mutual exclusion, hold-and-wait, no preemption, **circular wait**.

**Prevention:**
1. **Lock ordering**: always lock in the same global order (e.g. smaller account id first). This breaks the circular wait.
   ```java
   Account first  = a.id() < b.id() ? a : b;
   Account second = a.id() < b.id() ? b : a;
   synchronized (first) { synchronized (second) { transfer(); } }
   ```
2. **`tryLock(timeout)`** with `ReentrantLock`: back off and retry.
3. Keep lock scope small; **don't call outside or unknown code while holding a lock**.
4. Use higher-level tools (`ConcurrentHashMap`, queues) instead of nested locks.

**Detect:** `jstack <pid>` / `jcmd <pid> Thread.print` prints *"Found one Java-level deadlock"*. Or use `ThreadMXBean.findDeadlockedThreads()`.

### Livelock
Threads aren't blocked, but they keep reacting to each other and make no progress (like two people stepping aside in a corridor the same way again and again). Fix: add random back-off.

### Starvation
A thread never gets CPU or a lock because others always win (unfair locks, high-priority threads, long-held locks). Fix: fair locks (`new ReentrantLock(true)`), shorter critical sections.

---

## 11. Other Concurrency Utilities (quick)

| Tool | Purpose |
|---|---|
| `Semaphore(n)` | Allow at most **n** threads at once (limit DB connections or calls to a slow API) |
| `CountDownLatch` | Wait until N events happen (one-time) → see `final.md` |
| `CyclicBarrier` | N threads wait for each other, reusable → see `final.md` |
| `Phaser` | A flexible barrier with a changing number of parties |
| `Exchanger` | Two threads swap objects |
| `ReentrantLock` / `ReadWriteLock` | → see `final.md` |
| `StampedLock` | Read/write lock with **optimistic reads** (very fast reads, not reentrant) |
| `Condition` | `await`/`signal` with `ReentrantLock` (several wait-sets per lock) |
| `ForkJoinPool` | Divide-and-conquer with work stealing (used by parallel streams) |

```java
Semaphore permits = new Semaphore(10);
permits.acquire();
try { callPaymentApi(); } finally { permits.release(); }
```

---

## 12. Virtual Threads (Java 21) ⭐

> Full deep dive (internals, carriers, pinning, decision guide, 15 interview Qs) → [virtual-threads.md](virtual-threads.md)

| | Platform thread | Virtual thread |
|---|---|---|
| Backed by | 1 OS thread each | Many virtual threads share a few **carrier** OS threads |
| Cost | ~1 MB stack, slow to create | A few KB, very cheap |
| How many | Thousands | **Millions** |
| When blocked on I/O | OS thread is stuck | **Unmounts** and frees the carrier for others |
| Pool them? | Yes | **No**, create one per task |

```java
try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
    IntStream.range(0, 10_000).forEach(i -> executor.submit(() -> callRemoteApi(i)));
}
// Spring Boot 3.2+: spring.threads.virtual.enabled=true  → Tomcat & @Async use virtual threads
```

- Good for: **blocking I/O** (REST calls, JDBC, messaging). You get "thread-per-request" simplicity at reactive-like scale.
- **Not** faster for CPU-bound work.
- **Pinning:** before Java 24, blocking inside `synchronized` pinned the carrier thread (use `ReentrantLock`). Java 24 fixed this (JEP 491).
- Limit access to scarce resources with a `Semaphore`, not with pool size. A million virtual threads can still overload a DB with 50 connections.

---

## 13. Concurrency in Spring (where you see it)

- **Singleton beans are shared by all request threads** → keep them stateless (no request data in fields).
- `@Async` + `@EnableAsync`: runs on a `TaskExecutor`. **Configure a bounded `ThreadPoolTaskExecutor`.** Self-invocation skips the proxy, so `@Async` doesn't work there.
- `@Scheduled`: by default runs on a **single thread**, so one slow job delays the others (set `spring.task.scheduling.pool.size`). In a cluster every node runs the job → use **ShedLock** or similar.
- `@Transactional` and the security context are **bound to the thread**. They don't carry over to `@Async` / `CompletableFuture` threads automatically (use `DelegatingSecurityContextExecutor`, or a `TaskDecorator` to copy the MDC).

---

## 14. Interview Quick Answers

- **Process vs thread?** A process has its own memory; threads share the process heap but have their own stacks.
- **Ways to create a thread?** Extend `Thread`, implement `Runnable` / `Callable` with an executor, or a virtual thread.
- **`start()` vs `run()`?** `start()` makes a new thread; `run()` runs on the current thread.
- **`sleep()` vs `wait()`?** `sleep` keeps the lock; `wait` releases it and needs `synchronized`.
- **Why call `wait()` in a loop?** Spurious wakeups, and the condition may change before you get the lock back.
- **`notify()` vs `notifyAll()`?** One random waiter vs all of them. Prefer `notifyAll` (or `Condition`).
- **What is a race condition?** The result depends on how threads interleave on shared mutable data.
- **What is a deadlock and how do you avoid it?** Circular waiting on locks. Use a fixed lock order, `tryLock` with a timeout, and small lock scopes.
- **Why use thread pools?** Reuse threads, limit concurrency, queue work, cheaper than creating threads.
- **Why avoid `Executors.newFixedThreadPool` in production?** Its queue is unbounded, so it can cause an OOM. Use a `ThreadPoolExecutor` with a bounded queue and a rejection policy.
- **ThreadPoolExecutor order?** core threads → queue → extra threads up to max → reject.
- **`execute()` vs `submit()`?** `execute`: no result, exception goes to the handler. `submit`: returns a Future; the exception is hidden until `get()`.
- **`Future` vs `CompletableFuture`?** Blocking `get()` only vs non-blocking chaining, combining and error handling.
- **What is `ThreadLocal`, and what's its risk?** A per-thread variable. Leaks and data bleed in pools if you don't call `remove()`.
- **Daemon thread?** A background thread; the JVM doesn't wait for it to exit.
- **How do you stop a thread?** Use `interrupt()` and check the flag; never `stop()`.
- **Virtual threads: when to use them?** High-concurrency blocking I/O; not for CPU-heavy work.
- **Is `i++` atomic? Is `long`/`double` assignment atomic?** `i++` is not. Writes to a 64-bit `long`/`double` are not guaranteed atomic unless the field is `volatile` (on 64-bit JVMs they are in practice).
