# Events, Listeners, Cluster-Aware Events and Cache Clearing — Deep Dive

## 1. The idea

```
 Publisher ──publishEvent(event)──▶ EventService ──▶ Listener A.onEvent(event)
 (service, facade,                                ──▶ Listener B.onEvent(event)
  interceptor, cronjob)                           ──▶ (other nodes, if cluster-aware)
```

- The **publisher** doesn't know the listeners. You can add a new reaction (an email, an ERP call, a cache clear) without touching the publisher. This is the observer pattern.
- Hybris builds this on top of Spring's `ApplicationEvent` mechanism, adding **cluster** and **transaction** support.

## 2. Core classes

| Class | Role |
|---|---|
| `EventService` (`eventService` bean) | `publishEvent(AbstractEvent)`, register/unregister listeners |
| `AbstractEvent` | Base class for all events (Serializable, so it can travel across the cluster) |
| `AbstractEventListener<T extends AbstractEvent>` | Base class for listeners; you implement `onEvent(T event)` |
| `ClusterAwareEvent` | Interface: event may go to other nodes (and is processed **async**) |
| `TransactionAwareEvent` | Interface: event is published only **after the transaction commits** |
| `PublishEventContext` | Info for `canPublish`: source/target node id and node groups |

## 3. Create a custom event (basic, local, synchronous)

**Event:**

```java
public class LoyaltyPointsAddedEvent extends AbstractEvent {

    private final String customerUid;   // keep payload small and serialisable
    private final int points;

    public LoyaltyPointsAddedEvent(String customerUid, int points) {
        this.customerUid = customerUid;
        this.points = points;
    }

    public String getCustomerUid() { return customerUid; }
    public int getPoints() { return points; }
}
```

**Listener:**

```java
public class LoyaltyPointsAddedEventListener extends AbstractEventListener<LoyaltyPointsAddedEvent> {

    private static final Logger LOG = LoggerFactory.getLogger(LoyaltyPointsAddedEventListener.class);
    private LoyaltyNotificationService loyaltyNotificationService;

    @Override
    protected void onEvent(LoyaltyPointsAddedEvent event) {
        LOG.info("Points added for {}: {}", event.getCustomerUid(), event.getPoints());
        loyaltyNotificationService.notifyCustomer(event.getCustomerUid(), event.getPoints());
    }

    public void setLoyaltyNotificationService(LoyaltyNotificationService s) {
        this.loyaltyNotificationService = s;
    }
}
```

**Spring (`mycore-spring.xml`):**

```xml
<bean id="loyaltyPointsAddedEventListener"
      class="com.my.core.event.LoyaltyPointsAddedEventListener"
      parent="abstractEventListener">
    <property name="loyaltyNotificationService" ref="loyaltyNotificationService"/>
</bean>
```

`parent="abstractEventListener"` injects `eventService`, `clusterService` and `tenantService`, and **registers the listener automatically** at startup. Without the parent, your listener is never called.

**Publish:**

```java
eventService.publishEvent(new LoyaltyPointsAddedEvent(customer.getUid(), 50));
```

## 4. Synchronous by default — understand the risk

A plain `AbstractEvent` is processed **in the publisher's thread**, before `publishEvent` returns:

- A slow listener (an email or a remote call) makes the **request slow**.
- An exception in the listener can **break the caller**.
- The listener runs **inside the caller's transaction**, so it may read uncommitted data or be rolled back with it.

Fixes:
- Make the event **cluster-aware**, which makes it async (section 6).
- Make it **transaction-aware** (section 5).
- Start a **business process** from the listener for long work. The OOTB order and email flows do this.

## 5. TransactionAwareEvent — publish after commit

```java
public class OrderExportEvent extends AbstractEvent implements TransactionAwareEvent {

    private final String orderCode;

    public OrderExportEvent(String orderCode) { this.orderCode = orderCode; }

    @Override
    public boolean publishOnCommitOnly() {
        return true;                       // hold the event until the transaction commits
    }

    @Override
    public Object getId() {
        return orderCode;                  // same id in one transaction = published once
    }
}
```

- If the transaction **rolls back**, the event is **never published**. So no email is sent for an order that was never saved.
- `getId()` de-duplicates: publishing the event 3 times in one transaction delivers it once.

## 6. ClusterAwareEvent — send to other nodes (and run async)

```java
public class ClearLoyaltyCacheEvent extends AbstractEvent implements ClusterAwareEvent {

    private final String reason;

    public ClearLoyaltyCacheEvent(String reason) { this.reason = reason; }

    public String getReason() { return reason; }

    @Override
    public boolean canPublish(PublishEventContext context) {
        return true;                       // every node, including the source node
    }
}
```

`canPublish` is called **once per target node**. Return `true` if that node should get the event.

| Requirement | `canPublish` body |
|---|---|
| All nodes, including self | `return true;` |
| Only other nodes | `return context.getSourceNodeId() != context.getTargetNodeId();` |
| Only the same node, but async | `return context.getSourceNodeId() == context.getTargetNodeId();` |
| Only nodes in a group | `return context.getTargetNodeGroups().contains("storefront");` |

> Older versions used `boolean publish(int sourceNodeId, int targetNodeId)`. It's deprecated in favour of `canPublish(PublishEventContext)`, but you may see it in old projects.

**What happens under the hood:**

```
publishEvent(event)
  → event is ClusterAwareEvent?
      yes → serialise → cluster broadcast (JGroups) → each node: canPublish(ctx)?
                                                   → yes: deliver to its local listeners
                                                          in an event-processing thread (ASYNC)
      no  → call local listeners right now (SYNC)
```

Because the event is **serialised**:
- Every field must be `Serializable`.
- Prefer **PKs, codes and Strings** over Models. A Model is tied to one node's session or cache, and its data may be stale when it arrives. Load the model again on the receiving node.

## 7. Cluster setup (needed for cluster-aware events)

`local.properties` on each node:

```properties
clustermode=true
cluster.id=0                                   # unique per node: 0, 1, 2 ...
cluster.maxid=4
cluster.broadcast.methods=jgroups
cluster.broadcast.method.jgroups=de.hybris.platform.cluster.jgroups.JGroupsBroadcastMethod
cluster.broadcast.method.jgroups.configuration=jgroups-tcp.xml   # or jgroups-udp.xml
cluster.broadcast.method.jgroups.channel.name=hybris-broadcast
cluster.node.groups=backoffice,integration      # optional: groups for targeting
```

- **UDP multicast** is easy on-prem but often blocked in the cloud. **TCP** (with TCPPING/JDBC_PING) works everywhere.
- In **SAP Commerce Cloud (CCv2)**, cluster communication is configured by the platform. You normally only set **aspects** and node groups in `manifest.json`.
- **HAC → Monitoring → Cluster** shows the nodes and has a **ping** test. Use it to check that broadcast works.
- With `clustermode=false` (a local single node), cluster-aware events are still delivered locally, which is fine for development.

## 8. Platform region cache — what is cleared automatically

SAP Commerce has a **region cache** in each node's memory:

| Region | Holds |
|---|---|
| `entityCacheRegion` | Item data loaded by PK |
| `queryCacheRegion` | FlexibleSearch results |
| `typesystemCacheRegion` | Type system data |
| `mediaCacheRegion` | Media-related data |

Configured with properties like `regioncache.entityregion.size`, `regioncache.querycacheregion.size`.

**Invalidation is automatic and cluster-wide.** When `modelService.save()` changes an item, the platform sends an **invalidation message** through the same cluster broadcast. Every node removes that entity and the related query results. **You don't write events for normal model changes.**

> If a node shows old data after a save on another node, suspect **broadcast problems** (cluster ping fails, wrong `cluster.id`, blocked UDP), not your code.

## 9. The problem: custom in-memory caches

Your own cache is **not** part of the region cache, so the platform doesn't know when to clear it. Examples:

```java
private final Map<String, LoyaltyRule> rulesCache = new ConcurrentHashMap<>();   // or Guava/Caffeine/Spring @Cacheable
```

```
Admin changes a LoyaltyRule in Backoffice (node 0)
  → region cache invalidated everywhere ✔
  → rulesCache on node 0, 1, 2, 3 still has OLD rules ✘
```

Solution: **a cluster-aware event that tells every node to clear its own copy.**

## 10. Hands-on: cluster-wide cache clear end to end

### Step 1 — the cache service

```java
public class DefaultLoyaltyRuleCacheService implements LoyaltyRuleCacheService {

    private final Map<String, LoyaltyRuleData> cache = new ConcurrentHashMap<>();
    private LoyaltyRuleDao loyaltyRuleDao;

    @Override
    public LoyaltyRuleData getRule(String code) {
        return cache.computeIfAbsent(code, c -> convert(loyaltyRuleDao.findByCode(c)));
    }

    @Override
    public void clearLocal() {
        cache.clear();                       // clears ONLY this node
    }
}
```

### Step 2 — the event

```java
public class ClearLoyaltyCacheEvent extends AbstractEvent implements ClusterAwareEvent {

    @Override
    public boolean canPublish(PublishEventContext context) {
        return true;                         // all nodes, including the one that published
    }
}
```

### Step 3 — the listener

```java
public class ClearLoyaltyCacheEventListener extends AbstractEventListener<ClearLoyaltyCacheEvent> {

    private static final Logger LOG = LoggerFactory.getLogger(ClearLoyaltyCacheEventListener.class);
    private LoyaltyRuleCacheService loyaltyRuleCacheService;

    @Override
    protected void onEvent(ClearLoyaltyCacheEvent event) {
        loyaltyRuleCacheService.clearLocal();
        LOG.info("Loyalty rule cache cleared on this node");
    }

    public void setLoyaltyRuleCacheService(LoyaltyRuleCacheService s) { this.loyaltyRuleCacheService = s; }
}
```

```xml
<bean id="loyaltyRuleCacheService" class="com.my.core.loyalty.impl.DefaultLoyaltyRuleCacheService">
    <property name="loyaltyRuleDao" ref="loyaltyRuleDao"/>
</bean>

<bean id="clearLoyaltyCacheEventListener"
      class="com.my.core.event.ClearLoyaltyCacheEventListener"
      parent="abstractEventListener">
    <property name="loyaltyRuleCacheService" ref="loyaltyRuleCacheService"/>
</bean>
```

### Step 4 — trigger it (pick one or more)

**a) Automatically when the data changes** (best): an interceptor on `LoyaltyRule`.

```java
public class LoyaltyRuleCacheClearInterceptor implements PrepareInterceptor<LoyaltyRuleModel>, RemoveInterceptor<LoyaltyRuleModel> {

    private EventService eventService;

    @Override
    public void onPrepare(LoyaltyRuleModel model, InterceptorContext ctx) { publish(); }

    @Override
    public void onRemove(LoyaltyRuleModel model, InterceptorContext ctx) { publish(); }

    private void publish() {
        eventService.publishEvent(new ClearLoyaltyCacheEvent());
    }
}
```

```xml
<bean id="loyaltyRuleCacheClearInterceptor" class="com.my.core.interceptors.LoyaltyRuleCacheClearInterceptor">
    <property name="eventService" ref="eventService"/>
</bean>
<bean id="loyaltyRuleCacheClearInterceptorMapping"
      class="de.hybris.platform.servicelayer.interceptor.impl.InterceptorMapping">
    <property name="interceptor" ref="loyaltyRuleCacheClearInterceptor"/>
    <property name="typeCode" value="LoyaltyRule"/>
</bean>
```

> Caveat: a prepare interceptor runs **before** commit. Another node could reload the old value from the DB before the commit happens. To be safe, make the event a `TransactionAwareEvent` too (`publishOnCommitOnly() = true`), so it goes out only after the commit:

```java
public class ClearLoyaltyCacheEvent extends AbstractEvent
        implements ClusterAwareEvent, TransactionAwareEvent {
    @Override public boolean canPublish(PublishEventContext ctx) { return true; }
    @Override public boolean publishOnCommitOnly() { return true; }
    @Override public Object getId() { return "clearLoyaltyCache"; }   // once per transaction
}
```

**b) Manually from the HAC Groovy console** (support or ops):

```groovy
eventService.publishEvent(new com.my.core.event.ClearLoyaltyCacheEvent())
"Published"
```

**c) After an import:** publish at the end of a CronJob or hot folder job that bulk-loads rules.

**d) From a Backoffice action** (a button) or an admin OCC endpoint.

### Step 5 — test

1. Run 2 nodes locally (two `cluster.id`s) or use a dev cluster. Check the **HAC cluster ping**.
2. Load a rule on both nodes so it's cached.
3. Change the rule in Backoffice on node 0.
4. Check the logs on both nodes for "Loyalty rule cache cleared on this node", then load the rule on node 1 and see the new value.

## 11. HAC "clear cache" — the trick question

- **HAC → Monitoring → Cache → Clear cache** clears the region cache **only on the node your browser hit**.
- Behind a load balancer, you don't control which node that is.
- It does **not** clear your custom caches either.

To clear everything on all nodes, publish your cluster-aware event. For the platform region cache, publish an event whose listener clears it. In Groovy, on one node:

```groovy
// clears the platform region cache on THIS node only
de.hybris.platform.core.Registry.getCurrentTenant().getCache().clear()
```

Put that line in a cluster-aware listener (`ClearPlatformCacheEvent`) to run it on all nodes. Normally you **shouldn't need it**, because platform invalidation is automatic (section 8). Clearing the full cache on a busy production node causes a load spike.

## 12. OOTB events and site events

| Event | Published when | Typical listener |
|---|---|---|
| `SubmitOrderEvent` | Order placed | `SubmitOrderEventListener` starts the order process |
| `OrderPlacedEvent` | Order placed (accelerator) | Order confirmation email process |
| `RegisterEvent` | Customer registers | Registration email process |
| `ForgottenPwdEvent` | Forgot password | Password reset email process |
| `OrderCancelledEvent`, `OrderCompletedEvent`, `ConsignmentProcessingEvent` | Fulfilment steps | Emails, integrations |
| `AfterInitializationEndEvent` | Initialise/update finished | Post-setup tasks |
| `AfterCronJobFinishedEvent` | CronJob finished | Chain jobs, alerts |

**Site events:** storefront events extend `AbstractCommerceUserEvent` (with site, store, customer, language, currency). Their listeners extend `AbstractAcceleratorSiteEventListener<T>` and implement:

```java
@Override protected void onSiteEvent(RegisterEvent event) { /* create StoreFrontCustomerProcess, start it */ }
@Override protected SiteChannel getSiteChannelForEvent(RegisterEvent event) { return event.getSite().getChannel(); }
// shouldHandleEvent → only B2C or B2B sites
```

This lets B2C and B2B sites react differently to the same event.

**Event → business process** is the standard pattern for long work: the listener is fast (create + start the process), and the process does the slow steps asynchronously and persistently (see `../business-process/`).

## 13. Best practices

| Do | Don't |
|---|---|
| Keep the payload small: PKs, codes, Strings | Put Models or big objects in cluster events |
| Re-load data from the DB in the listener | Trust stale data carried in the event |
| Keep listeners fast; start a business process for long work | Call slow remote systems in a sync listener |
| Use `TransactionAwareEvent` when the listener needs committed data | Send emails for data that may roll back |
| Make listeners idempotent (an event can arrive twice) | Assume exactly-once delivery |
| Use `ClusterAwareEvent` for "all nodes" work (cache clear, config reload) | Rely on HAC clear cache for one node behind an LB |
| Target node groups when only some nodes care | Broadcast heavy work to every storefront node |
| Log in the listener with the node id | Debug cluster issues blind |
| Catch and log exceptions in async listeners | Let them disappear silently |

## 14. Debugging

| Problem | Check |
|---|---|
| Listener never called | `parent="abstractEventListener"` missing; spring file not loaded; generic type `<T>` doesn't match the event class |
| Called on one node only | Event doesn't implement `ClusterAwareEvent`; `canPublish` returns false; cluster broadcast broken (HAC ping) |
| Request became slow | Sync listener doing heavy work; make it cluster-aware (async) or start a process |
| Listener sees old data | Published before commit; use `TransactionAwareEvent` |
| `NotSerializableException` | A non-serialisable field in a cluster-aware event |
| Other node shows stale data after a save | Cluster broadcast or invalidation problem: wrong `cluster.id`, UDP blocked, nodes not in the same channel |

Logging:

```properties
log4j2.logger.event.name=de.hybris.platform.servicelayer.event
log4j2.logger.event.level=DEBUG
log4j2.logger.cluster.name=de.hybris.platform.cluster
log4j2.logger.cluster.level=DEBUG
```
