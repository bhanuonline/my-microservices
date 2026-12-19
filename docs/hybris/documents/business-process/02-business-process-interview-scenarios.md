# Business Process — Interview Scenarios

## 30-second answer

> "The business process engine runs long, multi-step flows like order fulfilment and emails. A process is defined in XML with action, wait, split/join, notify and end nodes, and each action is a stateless Spring bean that returns a transition like OK or NOK. I start a process with `businessProcessService.createProcess` and `startProcess`, usually from an event listener, like `SubmitOrderEvent` for the order process. Each step is stored as a ProcessTask and run asynchronously by the task engine, so it survives restarts and can run on any cluster node. When we need an external system, like a warehouse or payment, the process waits on a `<wait>` node until someone calls `triggerEvent`. Failures go to ERROR state, temporary errors use `RetryLaterException`, and we can restart from a given step in Backoffice or HAC."

## 2-minute project story

> "In my project, after placing an order we had to send it to SAP ERP, wait for ERP confirmation, and only then send the confirmation email. I copied the OOTB `order-process.xml` into our fulfilment extension as `my-order-process` and pointed `BaseStore.submitOrderProcessCode` to it. After `takePayment` I added a `sendOrderToErp` action that calls the ERP through the Integration API, then a `<wait>` node for the event `<processCode>_ErpConfirmed`, with a 24-hour timeout that routes to a `notify` node for the support team. ERP called our OCC endpoint, which called `businessProcessService.triggerEvent` with choice OK or NOK. When ERP was down, the send action threw `RetryLaterException` with a 5-minute delay, and after 5 attempts, counted in a process parameter, it returned NOK. In production, processes once got stuck in RUNNING with no progress. The task engine was disabled on all nodes after a config change, because storefront nodes had `task.engine.loadonstartup=false` and the new background node was missing from the right `cluster.node.groups`. We fixed the config and restarted the stuck processes from the failed step through the HAC."

---

## Scenario questions

**Q1. What happens after the customer clicks Place Order?**
The checkout facade calls `commerceCheckoutService.placeOrder`, which converts the cart to an order and publishes `SubmitOrderEvent`. `SubmitOrderEventListener` reads `submitOrderProcessCode` from the base store, then creates and starts an `OrderProcess`. The task engine runs the steps in the background: check order, payment authorisation, fraud check, take payment, split into consignments (one consignment subprocess each), wait for the warehouse, and send emails. The customer sees the confirmation page right away because none of this runs in the request thread.

**Q2. Business process vs CronJob vs Workflow?**
A process handles a multi-step, event-driven flow for one object and can wait. A CronJob is a scheduled batch over many objects. A Workflow is human-driven, with Backoffice tasks assigned to users. A process can use a `<notify>`/`<wait>` for a small human step, but a real multi-person approval belongs in a workflow.

**Q3. How does a process wait for an external system?**
With a `<wait>` node on an event. The external system calls an endpoint (OCC, Integration API, or a hot folder), which calls `businessProcessService.triggerEvent(processCode + "_EventName")`, optionally with a choice. Always add a `<timeout>` so it doesn't wait forever.

**Q4. Your process is stuck. How do you debug it?**
Check its `state` in Backoffice → Business Processes. If it's `WAITING`, see which event it waits for, and trigger it or check the external system. If it's `ERROR`, read the ProcessTaskLog for the exception, fix it, and `restartProcess(process, "actionId")`. If it's `RUNNING` with a ProcessTask whose `executionDate` is in the past, the task engine isn't picking it up: check `task.engine.loadonstartup`, `cluster.node.groups` and the exclusive mode.

**Q5. The ERP is down for 10 minutes. How do you avoid failing all orders?**
Throw `RetryLaterException` with a delay from the action, so the task is rescheduled. Count attempts in a process parameter, and after N tries go to a NOK transition (notify support or end in ERROR).

**Q6. How do you add a step to the OOTB order process?**
Create your own copy of the XML with a new name, add the action node, register it with a `ProcessDefinitionResource` bean, and point `BaseStore.submitOrderProcessCode` to it. To change only an existing step's logic, override the action bean's alias instead.

**Q7. You deployed a new process XML and old orders started failing. Why?**
Running processes continue with the new definition by node id. If you removed or renamed a node that they were on or waiting at, they can't continue. Keep old node ids, add new ones, or deploy under a new process name and let old processes finish on the old one.

**Q8. Why must actions be stateless and idempotent?**
Action beans are Spring singletons used by many processes at the same time, so fields would be shared. A step can also run again after a retry, a node crash or a manual restart. It shouldn't charge the card or send the email twice. Check the status first, such as "payment already captured?".

**Q9. How do you run processes only on backend nodes?**
Set `task.engine.loadonstartup=false` on storefront nodes, or use node groups: `cluster.node.groups=backgroundProcessing` with `task.engine.exclusive.mode=true` on the background nodes, so only they execute process tasks.

**Q10. How do you pass data into a process?**
Add attributes to your process subtype in `items.xml` (best for typed, important data), or use `BusinessProcessParameter` through `createProcess(code, name, params)` / `processParameterHelper` for ad-hoc values. Never keep it in action fields.

**Q11. How is the order confirmation email sent?**
Through an email process (for example `orderConfirmationEmailProcess`) started by a listener. `GenerateEmailAction` renders the CMS email page template (Velocity) into an `EmailMessage`, `SendEmailAction` sends it through the email service, and `RemoveSentEmailAction` cleans up.

**Q12. How does the parent order process know all consignments are done?**
`splitOrder` starts one consignment process per consignment, with the order process as its parent. When each subprocess ends, it triggers an event on the parent. The parent waits, checks with `subprocessesCompleted` whether all are done, and loops back to wait if not.

---

## Rapid-fire follow-ups

| Question | Short answer |
|---|---|
| Main service? | `BusinessProcessService` |
| Create and start? | `createProcess(code, definitionName)` + `startProcess(process)` |
| Resume a waiting process? | `triggerEvent(processCode + "_Event")` |
| Event with a branch? | `BusinessProcessEvent.builder(..).withChoice("OK").build()` |
| Register the XML? | `ProcessDefinitionResource` bean with `resource` = classpath |
| Yes/no action base class? | `AbstractSimpleDecisionAction` |
| Action with many outcomes? | `AbstractAction` + `getTransitions()` |
| Action with no decision? | `AbstractProceduralAction` |
| Parent bean for actions? | `abstractAction` |
| Parallel steps? | `<split>` + `<join>` |
| Notify a user group? | `<notify>` with `<userGroup>` |
| Avoid waiting forever? | `<timeout delay="PT24H" then="..."/>` |
| What does `prependProcessCode` do? | Prefixes the event with the process code, so it's unique per instance |
| Process states? | CREATED, RUNNING, WAITING, SUCCEEDED, FAILED, ERROR |
| Who executes steps? | The task engine (`ProcessTask`), async and persisted |
| Step history? | `ProcessTaskLog` |
| Temporary error? | `RetryLaterException` + `setDelay` |
| Restart a failed process? | `restartProcess(process, "actionId")` or Backoffice |
| Choose the order process per store? | `BaseStore.submitOrderProcessCode` |
| Who starts the order process? | `SubmitOrderEventListener` on `SubmitOrderEvent` |
| Where are the OOTB processes? | `yacceleratorfulfilmentprocess` (order, consignment, return) |
| Custom process type? | `items.xml`: extend `BusinessProcess` (or `OrderProcess`) |
| Change one step's logic? | Override the action bean alias |
| Keep processes off the storefront? | `task.engine.loadonstartup=false`, or node groups + exclusive mode |
| Is XML reloaded without a restart? | No, it's loaded from Spring at startup |
| Business process vs workflow? | System-driven vs human-driven |
