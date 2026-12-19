# Business Process Engine — Deep Dive

## 1. What it is, and when to use it

The business process engine (`processengine` extension) runs a **workflow defined in XML**. Each step is a **Spring bean (action)**. The engine stores the process and every step in the database, so the process:

- runs **asynchronously** (the customer doesn't wait for fraud check or the ERP),
- **survives restarts** (state is persisted),
- can **wait for days** for an external event (payment captured, warehouse shipped),
- runs on **any node in the cluster** (through the task engine).

| Need | Use |
|---|---|
| Multi-step flow for **one object** (order, customer, return), with branches or waiting | **Business process** |
| Batch job on **many objects** on a schedule (export, cleanup, sync) | **CronJob** |
| Fire-and-forget reaction to something that happened | **Event + listener** (often starts a process) |
| Human approval with Backoffice tasks and many actors | **Workflow** (`workflow` extension), or a process with a `<wait>` |

> Business process = **system-driven** flow. Workflow = **human-driven** flow (Backoffice inbox, actions per principal). Don't mix them up in the interview.

## 2. Extensions

| Extension | What it gives |
|---|---|
| `processengine` | Engine, `BusinessProcessService`, base item types, XML schema |
| `task` (platform) | Task engine that executes the steps |
| `yacceleratorfulfilmentprocess` (template → your `myfulfilmentprocess`) | `order-process.xml`, `consignment-process.xml`, return process, their actions |
| `acceleratorservices` / `yacceleratorcore` | Email processes: `customerRegistrationEmailProcess`, `forgottenPasswordEmailProcess`, `orderConfirmationEmailProcess`, … |
| `b2bapprovalprocess` | B2B order approval process |

## 3. Data model

```
BusinessProcess (code, processDefinitionName, state, endMessage, contextParameters, ...)
 ├── OrderProcess            (order)
 ├── ConsignmentProcess      (consignment, parentProcess)
 ├── ReturnProcess           (returnRequest)
 └── StoreFrontCustomerProcess (customer, site, store, language, currency)
       └── ForgottenPasswordProcess (token), OrderProcess for emails, ...

ProcessTask       – one row per step waiting to run (action, runnerBean, executionDate, process)
ProcessTaskLog    – history: actionId, startTime, endTime, returnCode, logMessages
BusinessProcessParameter – generic key/value attached to a process
```

`ProcessState` enum: `CREATED`, `RUNNING`, `WAITING`, `SUCCEEDED`, `FAILED`, `ERROR`.

## 4. Process definition XML

```xml
<?xml version="1.0" encoding="utf-8"?>
<process xmlns="http://www.hybris.de/xsd/processdefinition"
         name="order-process"
         start="checkOrder"
         processClass="de.hybris.platform.orderprocessing.model.OrderProcessModel">

    <action id="checkOrder" bean="checkOrderAction">
        <transition name="OK"  to="fraudCheck"/>
        <transition name="NOK" to="error"/>
    </action>

    <action id="fraudCheck" bean="fraudCheckOrderInternalAction">
        <transition name="OK"    to="takePayment"/>
        <transition name="POTENTIAL" to="notifyCsAgent"/>
        <transition name="FRAUD" to="cancelOrder"/>
    </action>

    <!-- tell a user group in Backoffice -->
    <notify id="notifyCsAgent" then="waitForCsReview">
        <userGroup name="customersupportagentgroup" message="Order needs fraud review"/>
    </notify>

    <!-- pause until someone calls triggerEvent -->
    <wait id="waitForCsReview" prependProcessCode="true">
        <case event="CSAOrderVerified">
            <choice id="OK"  then="takePayment"/>
            <choice id="NOK" then="cancelOrder"/>
        </case>
        <timeout delay="PT48H" then="cancelOrder"/>
    </wait>

    <action id="takePayment" bean="takePaymentAction">
        <transition name="OK"  to="splitOrder"/>
        <transition name="NOK" to="cancelOrder"/>
    </action>

    <!-- run two branches in parallel -->
    <split id="splitNotifications">
        <targetNode name="sendOrderPlacedEmail"/>
        <targetNode name="sendToErp"/>
    </split>
    <join id="joinNotifications" then="success"/>

    <end id="error"   state="ERROR">Order validation failed.</end>
    <end id="failed"  state="FAILED">Order cancelled.</end>
    <end id="success" state="SUCCEEDED">Order process finished.</end>
</process>
```

| Node | Purpose |
|---|---|
| `<process>` | `name` (definition id), `start` (first node), `processClass` (model type the process must be) |
| `<action>` | Runs a Spring bean; its return value picks a `<transition>` |
| `<wait>` | Pauses until an event is triggered; can have `<case>`/`<choice>` and `<timeout>` (ISO-8601 duration) |
| `<notify>` | Sends a Backoffice notification to a user group, then continues |
| `<split>` / `<join>` | Parallel branches, then wait until all finish |
| `<end>` | Finishes with `SUCCEEDED`, `FAILED` or `ERROR` and a message |

`prependProcessCode="true"` (the default) means the real event name is `<processCode>_<event>`, so every process instance waits for its **own** event.

## 5. Register the definition

```xml
<!-- myfulfilmentprocess-spring.xml -->
<bean id="myApprovalProcessDefinitionResource"
      class="de.hybris.platform.processengine.definition.ProcessDefinitionResource">
    <property name="resource" value="classpath:/myfulfilmentprocess/process/review-approval-process.xml"/>
</bean>
```

The engine finds all `ProcessDefinitionResource` beans at startup. **Process definitions are loaded from Spring, so a change needs a restart** (or, in newer versions, a dynamic process definition stored in the DB).

## 6. Actions

| Base class | Return | Use when |
|---|---|---|
| `AbstractProceduralAction<T>` | `void executeAction(T)` → always `OK` | Just do something (send to ERP, set status) |
| `AbstractSimpleDecisionAction<T>` | `Transition.OK` / `Transition.NOK` | Yes/no decision |
| `AbstractAction<T>` | `String execute(T)` + `Set<String> getTransitions()` | More than two outcomes (`OK`, `POTENTIAL`, `FRAUD`) |

```java
public class CheckReviewAction extends AbstractSimpleDecisionAction<ReviewApprovalProcessModel> {

    @Override
    public Transition executeAction(ReviewApprovalProcessModel process) throws RetryLaterException {
        CustomerReviewModel review = process.getReview();
        if (review == null || badWordService.containsBadWords(review.getComment())) {
            return Transition.NOK;
        }
        return Transition.OK;
    }
}
```

```java
public class FraudCheckAction extends AbstractAction<OrderProcessModel> {

    public enum Result { OK, POTENTIAL, FRAUD }

    @Override
    public String execute(OrderProcessModel process) {
        double score = fraudService.score(process.getOrder());
        if (score > 80) return Result.FRAUD.name();
        if (score > 40) return Result.POTENTIAL.name();
        return Result.OK.name();
    }

    @Override
    public Set<String> getTransitions() {
        return AbstractAction.createTransitions(Result.OK.name(), Result.POTENTIAL.name(), Result.FRAUD.name());
    }
}
```

```xml
<bean id="checkReviewAction" class="com.my.fulfilment.actions.CheckReviewAction"
      parent="abstractAction"/>
```

- `parent="abstractAction"` injects `modelService` and `processParameterHelper`.
- **Actions must be stateless singletons.** All state goes on the process model or process parameters.
- Return names must **match the `<transition name>`** exactly.

## 7. Starting a process

```java
ReviewApprovalProcessModel process = businessProcessService.createProcess(
        "review-approval-" + review.getPk() + "-" + System.currentTimeMillis(),  // unique code
        "review-approval-process");                                              // definition name
process.setReview(review);
modelService.save(process);
businessProcessService.startProcess(process);
```

- `createProcess(code, definitionName)` creates a model of the `processClass` from the XML.
- `code` must be **unique**. The timestamp suffix is the usual pattern.
- Extra values: `createProcess(code, name, Map<String,Object> params)` or `processParameterHelper.setProcessParameter(...)`.
- `startProcess` creates the first `ProcessTask`. Nothing runs in the caller thread.

**Usual pattern: event → listener → process.** The OOTB order process starts like this:

```
DefaultCheckoutFacade.placeOrder()
  → commerceCheckoutService.placeOrder()
    → eventService.publishEvent(new SubmitOrderEvent(order))
      → SubmitOrderEventListener
          reads baseStore.submitOrderProcessCode  (e.g. "order-process")
          createProcess(...) + startProcess(...)
```

Changing `BaseStore.submitOrderProcessCode` (ImpEx) lets each store use a different order process **without code**.

## 8. Waiting and resuming

```java
// simple event
businessProcessService.triggerEvent(process.getCode() + "_PaymentCaptured");

// event with a choice (matches <choice id="OK"/>)
businessProcessService.triggerEvent(
    BusinessProcessEvent.builder(process.getCode() + "_CSAOrderVerified")
                        .withChoice("OK")
                        .build());
```

- `triggerEvent` is usually called from an **OCC/integration endpoint**, a **hot folder**, a **Backoffice action**, or **another process** (the consignment process notifies its parent order process).
- If the event arrives **before** the process reaches the `<wait>`, it is stored and consumed when the process gets there.
- `<timeout delay="PT48H" then="cancelOrder"/>` avoids processes waiting forever.

## 9. Task engine — how steps actually run

```
startProcess / action finished
      │ creates ProcessTask (action = next node, executionDate = now or later)
      ▼
 ┌────────────── Task Engine (every node, poller thread) ──────────────┐
 │ polls DB for due tasks → locks one → runs the action bean           │
 │ in a worker thread → writes ProcessTaskLog → creates next task      │
 └─────────────────────────────────────────────────────────────────────┘
```

- Every step is a **separate transaction and task**. If a node dies, another node picks up the task.
- Steps of one process run **one after another**. Many processes run in parallel.
- Useful properties:

```properties
task.engine.loadonstartup=true          # run the task engine on this node
task.polling.interval=10                # seconds between polls
task.workers.max=10                     # worker threads
task.engine.exclusive.mode=true         # only run tasks for this node's groups
cluster.node.groups=backgroundProcessing
```

- Typical setup: storefront nodes `task.engine.loadonstartup=false`, background/backoffice nodes run the processes. This keeps fulfilment load off the storefront.

## 10. Errors, retries, restart

| Situation | What happens | What you do |
|---|---|---|
| Action throws `RetryLaterException` | Task is rescheduled (`setDelay`, `setRollBack`) | Use for temporary errors: ERP down, timeout |
| Action throws any other exception | Process goes to `ERROR`; the step is logged in ProcessTaskLog | Fix the cause, then restart |
| `<end state="FAILED">` | Business failure (payment declined) | Normal outcome, no restart needed |
| Process stuck in `WAITING` | Event never came | Trigger the event manually or add a `<timeout>` |

```java
RetryLaterException e = new RetryLaterException("ERP not reachable");
e.setDelay(5 * 60 * 1000);      // try again in 5 min
throw e;
```

To limit retries, keep a counter in a process parameter and return `NOK` after N tries.

**Restart from a given step:**

```groovy
// HAC Groovy console
def process = businessProcessService.getProcess("order-process-00001234-1734000000000")
businessProcessService.restartProcess(process, "takePayment")
```

## 11. Monitoring and debugging

- **Backoffice → System → Business Processes:** state, current action, ProcessTaskLogs, parameters. You can also restart from here.
- **FlexibleSearch:**

  ```sql
  SELECT {bp.code}, {bp.state}, {bp.processDefinitionName}
  FROM {BusinessProcess AS bp}
  WHERE {bp.state} IN ({{SELECT {pk} FROM {ProcessState} WHERE {code} IN ('ERROR','WAITING')}})
  ```

- **Which step is it on?** `SELECT {action}, {executionDate} FROM {ProcessTask} WHERE {process} = ?pk`
- **No ProcessTask and state RUNNING?** The task engine is probably off on all nodes, or node groups don't match.
- **Logs:** set `log4j2.logger.processengine.name=de.hybris.platform.processengine` to `DEBUG`.

## 12. OOTB walkthrough

### Order process (simplified `order-process.xml`)

```
checkOrder → checkAuthorizeOrderPayment → reserveAmount → checkTransactionReviewStatus
→ fraudCheck → (notify CS / wait if potential fraud)
→ takePayment → splitOrder ──▶ starts one consignment-process per consignment
→ waitForWarehouseSubprocessEnd  (wait for ${process.code}_ConsignmentSubprocessEnd)
→ isProcessCompleted (loop until all consignments are done)
→ sendOrderCompletedNotification → success
```

### Consignment subprocess

```
sendConsignmentToWarehouse → waitBeforeTransmission → waitForWarehouse (event from WMS/ERP)
→ allowShipment / pickup → sendDeliveryMessage → subprocessEnd
   (subprocessEnd triggers the parent order process event)
```

### Email process (e.g. `customerRegistrationEmailProcess`)

```
generateCustomerRegistrationEmail (GenerateEmailAction: renders the CMS email page with Velocity)
→ sendEmail (SendEmailAction)
→ removeSentEmail
→ success
```

Started from `RegisterEvent` → `RegistrationEventListener` (an `AbstractAcceleratorSiteEventListener`), which creates a `StoreFrontCustomerProcess`.

## 13. Hands-on: custom review approval process end to end

**1. items.xml** — the process type:

```xml
<itemtype code="ReviewApprovalProcess" extends="BusinessProcess"
          autocreate="true" generate="true"
          jaloclass="com.my.core.jalo.ReviewApprovalProcess">
    <attributes>
        <attribute qualifier="review" type="CustomerReview">
            <persistence type="property"/>
        </attribute>
    </attributes>
</itemtype>
```

**2. Process XML** — `resources/myfulfilmentprocess/process/review-approval-process.xml`:

```xml
<process xmlns="http://www.hybris.de/xsd/processdefinition"
         name="review-approval-process" start="checkReview"
         processClass="com.my.core.model.ReviewApprovalProcessModel">

    <action id="checkReview" bean="checkReviewAction">
        <transition name="OK"  to="waitForModerator"/>
        <transition name="NOK" to="rejectReview"/>
    </action>

    <wait id="waitForModerator" prependProcessCode="true">
        <case event="ModeratorDecision">
            <choice id="APPROVE" then="approveReview"/>
            <choice id="REJECT"  then="rejectReview"/>
        </case>
        <timeout delay="P3D" then="approveReview"/>
    </wait>

    <action id="approveReview" bean="approveReviewAction">
        <transition name="OK" to="success"/>
    </action>
    <action id="rejectReview" bean="rejectReviewAction">
        <transition name="OK" to="rejected"/>
    </action>

    <end id="success"  state="SUCCEEDED">Review approved.</end>
    <end id="rejected" state="SUCCEEDED">Review rejected.</end>
</process>
```

**3. Spring:** the `ProcessDefinitionResource` bean plus the 3 action beans (`parent="abstractAction"`).

**4. Start:** listen for a `ReviewCreatedEvent` (or use a `PrepareInterceptor`/service call), then `createProcess` + `startProcess`.

**5. Resume:** a Backoffice action or REST endpoint calls `triggerEvent(...withChoice("APPROVE"))`.

**6. Build, update system, restart. Test in HAC Groovy** by creating a process and checking ProcessTaskLog.

## 14. Customising OOTB processes

- **Change a step:** override the action bean's **alias** in your spring.xml (see `../bean-override/`).
- **Change the flow:** copy `order-process.xml` into your extension with a **new name** (`my-order-process`), register it, and point `BaseStore.submitOrderProcessCode` to it. Don't edit the template copy in place without a plan for upgrades.
- **Running processes keep their old definition.** Deploying a new XML that removes a node that live processes are waiting on breaks them. Add new nodes instead of removing old ones, or use a new process name/version and let old processes finish.

## 15. Best practices

| Do | Don't |
|---|---|
| Keep actions small, stateless, idempotent | Store state in action fields |
| Put data on the process model or parameters | Pass data through static/thread-locals |
| Use `RetryLaterException` for temporary errors | Swallow exceptions and return `OK` |
| Add a `<timeout>` to every `<wait>` | Let processes wait forever |
| Unique process codes (code + timestamp) | Reuse codes, which causes duplicate key errors |
| Run the task engine on background nodes | Run heavy fulfilment on storefront nodes |
| Start processes from events/listeners | Call a long ERP integration synchronously in `placeOrder` |
| Clean up old finished processes and logs (retention rules / cleanup job) | Let the `BusinessProcess` and `ProcessTaskLog` tables grow forever |
| Make actions idempotent (a step may run again after a restart) | Charge the card twice on retry |
