# Async, Scheduling & Concurrency in Spring – Senior Interview Q&A

Related: [Question bank](../spring-senior-interview-questions.md) · [Transactions (Q12, Q14)](../transaction/spring-transaction.md) · [Spring proxies](../core/proxy.md) · [Spring Cloud & Resilience](../cloud/spring-cloud-resilience.md) · [Outbox pattern](../../microservices/concepts/outbox-pattern.md)

Examples come from **this project's `order-service`**:
- `config/AsyncConfig.java` – `eventExecutor` (ThreadPoolTaskExecutor 2–5 threads, queue 100) and `virtualEventExecutor`
- `event/OrderCancelledEventListener.java` – `@Async("eventExecutor") @EventListener`
- `controller/OrderController.java`, `CheckoutController.java` – parallel calls with `CompletableFuture`
- `batch/StaleOrderJobScheduler.java` – `@Scheduled(fixedDelay)` launching a Spring Batch job
- `outbox/OutboxRelay.java` – `@Scheduled(fixedDelay = 500ms)` + `SELECT … FOR UPDATE SKIP LOCKED`

---

## Q1. ⭐ How does `@Async` work internally?

```
 caller thread (http-nio-8092-exec-3)
     │ listener.onOrderCancelled(event)
     ▼
 ┌──────────── Proxy (AsyncExecutionInterceptor) ─────────────┐
 │ 1. pick executor: @Async("eventExecutor") → that bean       │
 │ 2. wrap the call in a task, submit to executor             │──► returns immediately
 │ 3. return: void → nothing / CompletableFuture → a future   │    (caller continues)
 └──────────────────────────────┬─────────────────────────────┘
                                ▼
            eventExecutor thread "event-async-1" runs the real method
```

Because it's a **proxy** (`@EnableAsync`), the same rules as `@Transactional` apply:
- ✘ self-invocation (`this.sendEmail()`) runs **synchronously** on the caller thread.
- ✘ `private` / `final` methods are not intercepted.
- ✔ return `void` or `CompletableFuture<T>` (not plain `T` – the caller would get `null`).

```java
@Async("eventExecutor")
public CompletableFuture<Invoice> generateInvoice(Long orderId) {
    return CompletableFuture.completedFuture(invoiceService.build(orderId));
}
```

---

## Q2. ⭐ Which executor does `@Async` use? What's wrong with the default?

Resolution order:
```
 @Async("eventExecutor")            → that bean
 @Async (no name)                   → AsyncConfigurer#getAsyncExecutor()
                                    → else a unique TaskExecutor bean, or a bean named "taskExecutor"
                                    → else SimpleAsyncTaskExecutor (NEW THREAD PER TASK, no limit!)
```
Spring Boot auto-configures `applicationTaskExecutor` (ThreadPoolTaskExecutor: core 8, **unbounded queue**)
— but it **backs off as soon as you define any `Executor` bean**. This project defines two
(`eventExecutor`, `virtualEventExecutor`), so an unqualified `@Async` elsewhere would not get Boot's pool
→ always name the executor.

### How `ThreadPoolTaskExecutor` actually grows (common trick question)
```
 core=2, max=5, queue=100      (this project's eventExecutor)

 tasks 1–2     → start core threads
 tasks 3–102   → QUEUED (no new threads yet!)
 tasks 103–105 → queue full → grow to max (5 threads)
 task 106      → RejectedExecutionException (default AbortPolicy)
```
So with a big queue, `maxPoolSize` is almost never reached. With an **unbounded** queue (Boot's
default), max is never used and tasks pile up in memory.

### Production-ready executor
```java
@Bean
ThreadPoolTaskExecutor eventExecutor(TaskDecorator contextPropagatingDecorator) {
    var ex = new ThreadPoolTaskExecutor();
    ex.setCorePoolSize(4);
    ex.setMaxPoolSize(16);
    ex.setQueueCapacity(200);                                     // bounded
    ex.setThreadNamePrefix("event-async-");
    ex.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());  // back-pressure instead of failing
    ex.setTaskDecorator(contextPropagatingDecorator);              // MDC / trace / security (Q4)
    ex.setWaitForTasksToCompleteOnShutdown(true);                  // graceful shutdown (Q11)
    ex.setAwaitTerminationSeconds(30);
    return ex;                                                     // Spring calls initialize() for beans
}
```
| Rejection policy | Behaviour |
|---|---|
| `AbortPolicy` (default) | throws `RejectedExecutionException` |
| `CallerRunsPolicy` | caller thread runs it → natural back-pressure |
| `DiscardPolicy` / `DiscardOldestPolicy` | silently drops – only for non-critical work |

Also expose pool metrics: Boot/Micrometer `executor.active`, `executor.queued`, `executor.pool.size`
(bind with `ExecutorServiceMetrics` for custom pools).

---

## Q3. How are exceptions in `@Async` methods handled?

| Return type | Where the exception goes |
|---|---|
| `void` | **lost** unless you register an `AsyncUncaughtExceptionHandler` (default only logs) |
| `CompletableFuture<T>` | stored in the future → caller must handle (`exceptionally`, `handle`, `join`) |

```java
@Configuration
@EnableAsync
class AsyncErrorConfig implements AsyncConfigurer {
    @Override
    public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
        return (ex, method, params) -> {
            log.error("Async failure in {} params={}", method.getName(), params, ex);
            meterRegistry.counter("async.failures", "method", method.getName()).increment();
        };
    }
}
```
Fire-and-forget `@Async` is **not reliable**: if the pod dies, the task is gone and nobody retries.
For anything that must happen (emails, notifications, downstream updates) use **Kafka / outbox**.

---

## Q4. ⭐ Why are MDC, trace id, SecurityContext and the transaction missing in my async thread?

All four live in **ThreadLocals** of the caller thread:
```
 http thread:  MDC{traceId=abc, correlationId=42}  SecurityContext(user=bhanu)  Tx-1(connection)
        │ @Async
        ▼
 event-async-1: MDC{}  SecurityContext(empty)  no transaction     ✘ logs lose traceId, auth fails
```

Fix with a `TaskDecorator` (copies context into the worker thread and cleans up):
```java
@Bean
TaskDecorator contextPropagatingDecorator() {
    return runnable -> {
        Map<String, String> mdc = MDC.getCopyOfContextMap();
        SecurityContext security = SecurityContextHolder.getContext();
        return () -> {
            try {
                if (mdc != null) MDC.setContextMap(mdc);
                SecurityContextHolder.setContext(security);
                runnable.run();
            } finally {
                MDC.clear();
                SecurityContextHolder.clearContext();     // pooled threads are reused!
            }
        };
    };
}
```
With Micrometer Tracing (Boot 3), prefer `new ContextPropagatingTaskDecorator()` (context-propagation
library) which carries the **observation/trace** and registered ThreadLocals for you.
Security alternative: `DelegatingSecurityContextAsyncTaskExecutor`.

The **transaction never propagates** (it's bound to the caller's connection) – see
[transactions Q14](../transaction/spring-transaction.md#q14-does-the-transaction-propagate-to-async-methods-or-new-threads).

⚠️ In this project `eventExecutor` has **no TaskDecorator**, so the `OrderCancelledEventListener` logs and
the parallel Feign calls in `OrderController` / `CheckoutController` lose the request's trace/correlation id.

---

## Q5. ⭐ `@Async` + events + transactions – what can go wrong?

```java
@Transactional
public void cancel(String orderId) {
    order.setStatus(CANCELLED);
    publisher.publishEvent(new OrderCancelledEvent(orderId, ...));
}

@Async("eventExecutor") @EventListener          // (this project's listener style)
public void onOrderCancelled(OrderCancelledEvent e) { notifyCustomer(e); }
```
```
 Tx-1 ─ set CANCELLED ─ publishEvent ─────────── commit (or ROLLBACK!)
                             │
                             └─► event-async-1: notifyCustomer() runs NOW
                                   ✘ may run before commit → reads old status
                                   ✘ runs even if Tx-1 rolls back → customer told "cancelled" wrongly
```
Fix: listen **after commit**:
```java
@Async("eventExecutor")
@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
public void onOrderCancelled(OrderCancelledEvent e) { ... }
```
(If it must survive a crash right after commit → outbox/Kafka instead of an in-memory event.)
In this project the event is published from the batch job; whether it's inside a transaction decides
which of these bugs can occur – `@TransactionalEventListener` makes it safe either way.

---

## Q6. ⭐ `CompletableFuture` for parallel calls – how and what are the traps?

This project's `CheckoutController.checkoutParallel`:
```
 Sequential: [availability 200ms] → [fraud 150ms]         = 350ms
 Parallel:   [availability 200ms]
             [fraud        150ms]                          = 200ms
```
```java
var availability = CompletableFuture.supplyAsync(() -> productService.checkAvailability(id), executor);
var fraud        = CompletableFuture.supplyAsync(() -> runFraudCheck(id), executor);
CompletableFuture.allOf(availability, fraud).join();
```

Traps (and how they apply here):

| Trap | Why | Fix |
|---|---|---|
| No executor → `ForkJoinPool.commonPool()` | shared JVM-wide, sized for CPU (#cores−1), blocking I/O starves it | always pass an executor ✔ (project does) |
| **Shared small pool on the request path** | `eventExecutor` has 2–5 threads + queue 100 and is shared with event listeners → under load, requests queue behind each other and then get `RejectedExecutionException` | dedicated, bounded, sized I/O pool per use – or **virtual threads** (`virtualEventExecutor`) |
| No timeout | `join()` waits forever if a call hangs | `orTimeout(2, SECONDS)` / `completeOnTimeout(fallback, …)` + HTTP client timeouts |
| Exceptions wrapped | `join()` throws `CompletionException`, `get()` throws `ExecutionException` → your `@ExceptionHandler(IllegalArgumentException)` (e.g. "Order not found" → 404) no longer matches → 500 | unwrap `getCause()` or add a handler for `CompletionException` |
| Lost context | MDC / trace / security not in worker threads | TaskDecorator (Q4) |
| Dependent steps aren't parallel | `OrderController.getOrderEnriched`: availability needs the order's productId → `thenApplyAsync` runs **after** the DB call, so it's sequential anyway | only parallelize independent calls; call it what it is |

```java
CompletableFuture<String> availability = CompletableFuture
    .supplyAsync(() -> productService.checkAvailability(id), ioExecutor)
    .orTimeout(2, TimeUnit.SECONDS)
    .exceptionally(ex -> "UNKNOWN");               // degrade instead of failing the whole request
```

Java 21+ alternative: **structured concurrency** (`StructuredTaskScope`, preview/evolving API) –
cancels sibling tasks when one fails and keeps parent/child relationship for observability.

---

## Q7. ⭐ `fixedRate` vs `fixedDelay` vs `cron` – and what if a run takes longer than the interval?

```
 fixedDelay = 5s   (wait 5s AFTER the previous run ends)
 |run 3s|--5s--|run 3s|--5s--|run 8s|--5s--|            never overlaps

 fixedRate = 5s    (start every 5s)
 |run 3s|..|run 3s|..|run 8s     |run|                  on a single thread: late run starts immediately
                                                        after the previous one (no overlap, but catch-up bursts)

 cron = "0 0 2 * * *"  (every day 02:00, server time zone unless zone = "Europe/…")
```

```java
@Scheduled(fixedDelayString = "${outbox.poll-interval-ms:500}")             // OutboxRelay ✔
@Scheduled(fixedDelayString = "${orderservice.batch.stale-order.fixed-delay-ms:300000}")  // StaleOrderJob ✔
@Scheduled(cron = "0 0 2 * * *", zone = "Asia/Kolkata")
@Scheduled(fixedRate = 10, timeUnit = TimeUnit.SECONDS, initialDelay = 30)
```
- By default the **same** `@Scheduled` method never overlaps itself (single scheduling thread).
- Overlap only happens if the method is also `@Async` – then every tick spawns a new run.
- Externalize intervals (property placeholders) so ops can change them; use `"-"` as cron to disable.

---

## Q8. ⭐ Why do my scheduled jobs delay each other? (scheduler pool size)

Spring Boot's `ThreadPoolTaskScheduler` has **1 thread** by default (`spring.task.scheduling.pool.size=1`).

`order-service` has two `@Scheduled` methods and no pool-size setting:
```
 scheduling-1:  [outbox drain][outbox][outbox][ StaleOrderJob – Spring Batch, runs synchronously … 40s … ][outbox]
                                                 ▲
                         outbox relay can't run while the batch job runs → events published late
```
Fix (any of):
```properties
spring.task.scheduling.pool.size=4          # Boot property
spring.threads.virtual.enabled=true         # Boot 3.2+: SimpleAsyncTaskScheduler – each run on its own virtual thread
```
or hand long jobs off to their own executor / async `JobLauncher`, so the scheduler thread only *triggers* them.

---

## Q9. ⭐ `@Scheduled` in a multi-pod deployment runs on every pod – how do you fix it?

```
 3 pods × @Scheduled(cron = "0 0 2 * * *")  →  the nightly job runs 3 times ✘
```

| Option | How | Notes |
|---|---|---|
| **Make the work itself safe for concurrency** | row locks: `SELECT … FOR UPDATE SKIP LOCKED` | ✔ `OutboxRelay` does this (`lockPendingBatch` in `common-lib`) – every pod polls, each takes different rows, scales out |
| **ShedLock** | DB/Redis lock table: only one pod gets the lock per run | simplest for "must run once" jobs |
| Leader election | Spring Integration `LockRegistryLeaderInitiator`, K8s leases | one leader runs all singleton jobs |
| **K8s CronJob** | job is a separate pod run on schedule | isolates heavy batch from serving pods; `concurrencyPolicy: Forbid` |
| Quartz (clustered, JDBC store) | DB-coordinated scheduler | misfire handling, persistent triggers, admin UI |
| Workflow engine (Temporal, …) | durable schedules + retries | complex long-running processes |

ShedLock example:
```java
@EnableSchedulerLock(defaultLockAtMostFor = "10m")
class SchedulingConfig {
    @Bean LockProvider lockProvider(DataSource ds) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(new JdbcTemplate(ds)).usingDbTime().build());
    }
}

@Scheduled(fixedDelayString = "${orderservice.batch.stale-order.fixed-delay-ms:300000}")
@SchedulerLock(name = "staleOrderCleanup", lockAtMostFor = "10m", lockAtLeastFor = "1m")
public void run() { runJob("@Scheduled"); }
```
- `lockAtMostFor` – safety net if the pod dies holding the lock (must exceed normal run time).
- `lockAtLeastFor` – prevents a second pod from re-running right after a fast run (clock skew).

⚠️ `StaleOrderJobScheduler` currently has **no lock** → with N replicas the cleanup job runs N times
(each with a unique `run.id`). Safe only if the job is idempotent and the extra load is acceptable;
otherwise add ShedLock or move it to a K8s CronJob.

---

## Q10. ⭐ Virtual threads – what changes for async and scheduling?

```
 Platform threads                         Virtual threads (Java 21+)
 1 Java thread = 1 OS thread (~1MB)       millions, cheap; JVM parks them on blocking I/O
 pool them, size carefully                don't pool – one per task (virtualEventExecutor ✔)
```
`spring.threads.virtual.enabled=true` (Boot 3.2+) switches Tomcat request handling, `@Async`
(`applicationTaskExecutor` → `SimpleAsyncTaskExecutor` on virtual threads), `@Scheduled`, and Kafka/RabbitMQ
listener containers to virtual threads.

What does **not** change:
- **Downstream limits stay** – 10,000 virtual threads still share a Hikari pool of 20 and product-service's capacity → keep bulkheads / semaphores (`SimpleAsyncTaskExecutor#setConcurrencyLimit`).
- **Pinning**: blocking inside `synchronized` (JDK 21–23) pins the carrier thread → use `ReentrantLock`; largely fixed in JDK 24 (JEP 491).
- **ThreadLocal-heavy code** – millions of threads × big ThreadLocals = memory; prefer `ScopedValue` long-term.
- CPU-bound work gains nothing – use a bounded platform pool for that.
- No `maxPoolSize` back-pressure anymore → add explicit limits.

---

## Q11. How do async tasks and scheduled jobs behave on shutdown?

```
 SIGTERM (K8s rolling deploy)
   → readiness = OUT_OF_SERVICE, stop new HTTP requests (server.shutdown=graceful)
   → stop schedulers (no new runs)
   → executors: wait for running/queued tasks? (only if configured)
   → JVM exits after spring.lifecycle.timeout-per-shutdown-phase (default 30s)
     and K8s terminationGracePeriodSeconds (default 30s) → then SIGKILL
```
```properties
server.shutdown=graceful
spring.lifecycle.timeout-per-shutdown-phase=30s
spring.task.execution.shutdown.await-termination=true
spring.task.execution.shutdown.await-termination-period=20s
spring.task.scheduling.shutdown.await-termination=true
spring.task.scheduling.shutdown.await-termination-period=20s
```
For custom `ThreadPoolTaskExecutor` beans (like `eventExecutor`) set
`setWaitForTasksToCompleteOnShutdown(true)` + `setAwaitTerminationSeconds(..)` yourself – the Boot
properties only apply to Boot's auto-configured executors. `StaleOrderJobScheduler` already shuts
its `ScheduledExecutorService` down with `awaitTermination(60s)` – but that exceeds K8s's default 30s
grace period, so the pod would be SIGKILLed first. Queued in-memory tasks are lost on a hard kill →
anything important belongs in Kafka/outbox/DB, not an executor queue.

---

## Q12. Race conditions in singleton services – examples and fixes

Every Spring bean is a singleton shared by all request/async threads.
```java
@Service
class PricingService {
    private BigDecimal lastDiscount;                     // ✘ shared mutable state
    private final Map<String, Integer> hits = new HashMap<>();   // ✘ not thread-safe
    private int counter;                                 // ✘ counter++ is read-modify-write

    BigDecimal price(Order o) { lastDiscount = discountFor(o); return o.total().subtract(lastDiscount); }
}
```
| Problem | Fix |
|---|---|
| Per-request data in fields | keep it in local variables / method params (stateless beans) |
| Shared counters / maps | `AtomicLong`, `LongAdder`, `ConcurrentHashMap` (`merge`, `computeIfAbsent`) |
| Check-then-act across pods (`if !exists → insert`) | DB unique constraint, `SELECT … FOR UPDATE`, optimistic locking – a JVM lock doesn't help with 3 pods |
| Lazy init of expensive object | construct at startup, or `ConcurrentHashMap.computeIfAbsent` |
| Non-thread-safe libs (`SimpleDateFormat`) | use `DateTimeFormatter` (immutable) |

Senior point: in microservices, the real race is usually **between pods**, so the fix lives in the
**database** (constraints, locks, versions) or in Kafka partitioning (same key → same consumer).

---

## Q13. `@Scheduled` vs Spring Batch vs Quartz vs message queue – when to use which?

| Need | Use |
|---|---|
| Small periodic task (poll, cache refresh, cleanup) | `@Scheduled` (+ ShedLock if once-per-cluster) |
| Large data processing: chunks, restart from failure, skip/retry, job history | **Spring Batch** (triggered by `@Scheduled` – like `StaleOrderJobScheduler` – or a K8s CronJob) |
| Many dynamic schedules (per-user reminders), persistent triggers, misfire policies, clustering | **Quartz** (JDBC job store) |
| "Do this later / in the background" reliably | **Kafka / queue** (or outbox) – not `@Async` |
| Delayed message ("cancel unpaid order after 30 min") | scheduled poll over a `due_at` column, delay queue, or workflow engine |

---

## Q14. ⭐ Troubleshooting tree

```
 @Async method runs synchronously
   ├─ @EnableAsync missing?
   ├─ self-invocation / private method? (Q1)
   └─ called on an object created with `new`, not the Spring bean

 RejectedExecutionException
   └─ pool + queue full (Q2) – bigger/bounded pool, CallerRunsPolicy, or separate pools per use

 Async work silently missing
   ├─ void method threw → no AsyncUncaughtExceptionHandler (Q3)
   ├─ pod restarted → in-memory queue lost (Q3, Q11)
   └─ listener ran before rollback / commit (Q5)

 Logs in async threads have no traceId / user
   └─ TaskDecorator / ContextPropagatingTaskDecorator (Q4)

 Scheduled job late / not running
   ├─ scheduler pool size 1 and another job is long (Q8)
   ├─ @EnableScheduling missing / bean conditional disabled (e.g. outbox.polling-enabled=false)
   ├─ cron in wrong time zone (Q7)
   └─ ShedLock lock still held (lockAtMostFor too long after a crash) (Q9)

 Job runs multiple times
   ├─ multiple pods (Q9)
   └─ @Async on @Scheduled → overlapping runs (Q7)

 Thread dump: all async threads WAITING on HikariPool.getConnection / socketRead
   └─ downstream bottleneck – timeouts + bulkheads (see Spring Cloud & Resilience Q8, Q9)
```
Debugging tools: `/actuator/scheduledtasks` (lists all scheduled tasks), `/actuator/threaddump`,
executor metrics in `/actuator/metrics/executor.*`, and thread name prefixes in logs.

---

## Findings in this project (summary)

| # | Where | Issue | Suggested fix |
|---|---|---|---|
| 1 | `AsyncConfig.eventExecutor` | small pool (2–5) shared by event listeners **and** request-path parallel calls; default AbortPolicy | separate I/O executor for controllers (or `virtualEventExecutor`), `CallerRunsPolicy`, metrics |
| 2 | `AsyncConfig.eventExecutor` | no `TaskDecorator` → trace/MDC lost | `ContextPropagatingTaskDecorator` |
| 3 | `AsyncConfig.eventExecutor` | no shutdown wait | `setWaitForTasksToCompleteOnShutdown(true)` |
| 4 | `OrderController`, `CheckoutController` | `join()` without timeout; `CompletionException` hides the original exception from the exception handler | `orTimeout` + unwrap cause |
| 5 | `OrderCancelledEventListener` | `@EventListener` runs even if the publishing transaction rolls back | `@TransactionalEventListener(AFTER_COMMIT)` |
| 6 | `order-service` scheduling | default scheduler pool = 1 → `StaleOrderJob` blocks `OutboxRelay` | `spring.task.scheduling.pool.size` or virtual threads |
| 7 | `StaleOrderJobScheduler` | runs on every replica | ShedLock or K8s CronJob |
| 8 | `StaleOrderJobScheduler` | `awaitTermination(60s)` > K8s grace period 30s | align with `terminationGracePeriodSeconds` |
| ✔ | `OutboxRelay` | `fixedDelay` + `FOR UPDATE SKIP LOCKED` – correct multi-pod design | – |

---

### Interview one-liner
`@Async` is a proxy that submits the method to an executor, so self-invocation doesn't work, `void`
methods lose exceptions, and ThreadLocal context (MDC, trace, security, transaction) doesn't follow
unless you add a `TaskDecorator`. I always use named, bounded executors with a rejection policy and
metrics, `@TransactionalEventListener(AFTER_COMMIT)` for async side-effects, and Kafka/outbox when
the work must not be lost. For scheduling I know the default scheduler has one thread, `fixedDelay`
avoids overlap, and in multi-pod deployments jobs need ShedLock, `SKIP LOCKED` row claiming, or a
K8s CronJob. Virtual threads remove pool sizing for I/O, but downstream limits and pinning still matter.
