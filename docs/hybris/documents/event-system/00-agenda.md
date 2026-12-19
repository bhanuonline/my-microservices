# Events, Listeners, Cluster-Aware Events and Cluster-Wide Cache Clearing (Hybris)

## Why this topic matters

The event system lets one part of Commerce say *"something happened"* without knowing who reacts. It is how the platform:

- starts the order process after Place Order (`SubmitOrderEvent`),
- sends registration and forgotten-password emails (`RegisterEvent`, `ForgottenPwdEvent`),
- tells **every node in the cluster** to do something, such as **clearing a cache**, reloading config, or refreshing a list in memory.

Interview favourites: *"How do you create a custom event?"*, *"How do you make it async?"*, *"You have 4 nodes and an in-memory cache. Data changed in Backoffice. How do all nodes clear their cache?"*

```
                         publishEvent(ClearMyCacheEvent)
   Backoffice node ───────────────────────────────────────────┐
   (node 0)                                                   │ ClusterAwareEvent
       │ local listener clears cache                          │ canPublish(ctx) = true
       ▼                                                      ▼
   ┌────────┐        cluster broadcast (JGroups TCP/UDP)    ┌────────┐  ┌────────┐  ┌────────┐
   │ node 0 │ ─────────────────────────────────────────────▶│ node 1 │  │ node 2 │  │ node 3 │
   └────────┘                                               └───┬────┘  └───┬────┘  └───┬────┘
                                                                ▼           ▼           ▼
                                                     ClearMyCacheEventListener.onEvent() → cache.clear()
```

---

## Files in this topic

| # | File | Focus |
|---|------|-------|
| 01 | [01-event-system-deep-dive.md](01-event-system-deep-dive.md) | EventService, custom event + listener, sync vs async, transaction-aware, cluster-aware events, cluster setup, platform cache vs custom cache, cluster-wide cache clear end to end, site events, debugging |
| 02 | [02-event-system-interview-scenarios.md](02-event-system-interview-scenarios.md) | 30-sec answer, 2-min story, scenario Q&A, rapid-fire table |

---

## Stepwise agenda (study in this order)

| Step | Topic | Outcome |
|------|-------|---------|
| 1 | What the event system is: publisher, event, listener, loose coupling | Explain it in one minute |
| 2 | `EventService`, `AbstractEvent`, `AbstractEventListener` | Know the 3 core classes |
| 3 | Create a custom event + listener + Spring bean (`parent="abstractEventListener"`) | Do it from memory |
| 4 | Synchronous by default: same thread, same transaction | Explain the risks of slow listeners |
| 5 | `TransactionAwareEvent`: publish only after commit | Avoid "listener reads data that isn't committed yet" |
| 6 | `ClusterAwareEvent` + `canPublish(PublishEventContext)`: async and cross-node | Send an event to all nodes or a node group |
| 7 | Cluster setup: `clustermode`, `cluster.id`, JGroups, node groups, HAC cluster page | Know how nodes talk to each other |
| 8 | Platform region cache: entity, query, type system; automatic cluster invalidation | Know what you don't need to clear yourself |
| 9 | Custom in-memory caches: why they go stale on other nodes | Explain the problem |
| 10 | **Hands-on: cluster-wide cache clear** (event + listener + trigger from Backoffice/HAC/interceptor) | Build it end to end |
| 11 | HAC "Clear cache" clears only one node; how to clear all nodes | Answer the trick question |
| 12 | OOTB events and site events (`AbstractSiteEventListener`), event → business process | Tell the Place Order / email story |
| 13 | Best practices: small serialisable payloads, PKs not models, idempotent listeners | Avoid common bugs |
| 14 | Debugging: logs, HAC cluster ping, listener not called | Fix "my listener doesn't fire" |
| 15 | Interview scenarios (doc 02) | Practice the answers out loud |
