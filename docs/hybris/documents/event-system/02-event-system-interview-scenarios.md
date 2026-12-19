# Events, Cluster-Aware Events and Cache Clearing — Interview Scenarios

## 30-second answer

> "In SAP Commerce I create an event by extending `AbstractEvent` and a listener by extending `AbstractEventListener` and implementing `onEvent`. I register the listener as a Spring bean with `parent="abstractEventListener"`, which registers it with the EventService automatically. I publish with `eventService.publishEvent`. By default events are synchronous, in the same thread and transaction. If the event implements `ClusterAwareEvent`, it is serialised, broadcast over the cluster (JGroups), and processed asynchronously on every node where `canPublish` returns true. `TransactionAwareEvent` holds the event until the transaction commits. The platform region cache is invalidated across the cluster automatically on save. For our own in-memory caches, I publish a cluster-aware 'clear cache' event, and a listener on each node clears its local copy."

## 2-minute project story

> "We had promotion-like loyalty rules that were read on every add-to-cart, so we cached them in a `ConcurrentHashMap` in a service. It worked on one node, but in production with 4 storefront nodes, business users changed a rule in Backoffice and customers saw different results depending on which node served them. Only the Backoffice node had reloaded. I created a `ClearLoyaltyCacheEvent` that implements `ClusterAwareEvent` with `canPublish` returning true, so it goes to all nodes, and `TransactionAwareEvent`, so it is sent only after the change commits. A listener bean with `parent="abstractEventListener"` calls `clearLocal()` on the cache service. The event is published from a prepare and remove interceptor on the `LoyaltyRule` type, so any change from Backoffice, ImpEx or the API clears the cache everywhere. We also gave support a one-line Groovy script to publish the event manually. While testing we found that UDP multicast was blocked on the new servers, so events didn't reach other nodes. We switched JGroups to TCP and checked it with the HAC cluster ping."

---

## Scenario questions

**Q1. How do you create a custom event and listener?**
Write a class that extends `AbstractEvent` with a small, serialisable payload. Write a listener that extends `AbstractEventListener<MyEvent>` and overrides `onEvent`. Declare it as a Spring bean with `parent="abstractEventListener"`, and publish with `eventService.publishEvent(new MyEvent(...))`.

**Q2. Are Hybris events sync or async?**
Plain events are synchronous: they run in the publisher's thread and transaction. Cluster-aware events are sent through the cluster broadcast and processed asynchronously, including on the local node if `canPublish` allows it. For long work, a listener usually starts a business process.

**Q3. How do you send an event to all nodes in the cluster?**
Implement `ClusterAwareEvent` and return `true` from `canPublish(PublishEventContext)`. Every field must be serialisable. The cluster must be configured (`clustermode=true`, unique `cluster.id`, JGroups broadcast).

**Q4. How do you send it only to Backoffice or integration nodes?**
Set `cluster.node.groups` on those nodes, then in `canPublish` return `context.getTargetNodeGroups().contains("backoffice")`.

**Q5. You have a custom cache. Data changed on one node. How do all nodes clear it?**
Publish a cluster-aware (and transaction-aware) clear-cache event when the data changes, from an interceptor, a service or a job. A listener on each node clears its own local cache. Also add a manual trigger (HAC Groovy or a Backoffice action) for support.

**Q6. Do you need to clear the cache after `modelService.save()`?**
No. The platform region cache (entity and query regions) is invalidated automatically on all nodes through cluster invalidation messages. You only handle caches you built yourself.

**Q7. You clicked "Clear cache" in the HAC, but users still see old data. Why?**
The HAC clears the region cache only on the node you're connected to, and behind a load balancer the other nodes are untouched. It also doesn't clear custom caches. Use a cluster-aware event to clear all nodes.

**Q8. After a save on node A, node B shows old data. What do you check?**
Cluster communication: the HAC cluster ping, a unique `cluster.id` per node, the same JGroups channel and config, and whether UDP multicast is blocked (switch to TCP). The invalidation messages travel the same way as cluster events.

**Q9. The listener sends an email, but sometimes the order doesn't exist. Why?**
The event was published inside the transaction, and the listener ran before the commit or after a rollback. Implement `TransactionAwareEvent` with `publishOnCommitOnly() = true`.

**Q10. Why not put the OrderModel in a cluster-aware event?**
The event is serialised and sent to another node. A Model is tied to the source node's session and cache, and it is heavy and may be stale. Send the order code or PK, and load it again on the target node.

**Q11. Your listener is never called. What do you check?**
- The bean has `parent="abstractEventListener"`.
- The spring file is registered and the extension is loaded.
- The generic type matches the published event class.
- For other nodes: the event is cluster-aware, `canPublish` returns true, and the cluster broadcast works.

**Q12. How does an order confirmation email get triggered?**
After the order is placed, an `OrderPlacedEvent` is published. A site event listener (`AbstractAcceleratorSiteEventListener`) creates and starts the email business process, which generates the email from the CMS template and sends it. The listener stays fast, and the process does the slow work.

**Q13. Event vs business process vs CronJob?**
An event is a notification that something happened, handled immediately. A business process is a persisted multi-step flow that can wait. A CronJob is scheduled batch work. They are often combined: event → listener → start a process.

---

## Rapid-fire follow-ups

| Question | Short answer |
|---|---|
| Publish an event? | `eventService.publishEvent(event)` |
| Event base class? | `AbstractEvent` |
| Listener base class? | `AbstractEventListener<T>`, `onEvent(T)` |
| Register a listener? | Spring bean with `parent="abstractEventListener"` |
| Default execution? | Synchronous, same thread and transaction |
| Make it async / cross-node? | `ClusterAwareEvent` |
| Method to target nodes? | `canPublish(PublishEventContext)` (old: `publish(src, target)`) |
| Target a node group? | `ctx.getTargetNodeGroups().contains("x")` + `cluster.node.groups` |
| Publish after commit? | `TransactionAwareEvent`, `publishOnCommitOnly() = true` |
| De-duplicate in one transaction? | `TransactionAwareEvent.getId()` |
| Cluster transport? | JGroups (TCP or UDP) |
| Cluster properties? | `clustermode`, `cluster.id`, `cluster.broadcast.methods` |
| Check the cluster? | HAC → Monitoring → Cluster → ping |
| Platform cache regions? | entity, query, typesystem, media |
| Platform cache after save? | Invalidated automatically on all nodes |
| HAC clear cache scope? | Current node only |
| Custom cache on all nodes? | Cluster-aware clear event + listener on every node |
| Payload rule? | Small, serialisable: PKs or codes, not Models |
| Storefront event listener base? | `AbstractAcceleratorSiteEventListener` |
| Who starts the order process? | `SubmitOrderEventListener` |
| Long work in a listener? | Start a business process instead |
