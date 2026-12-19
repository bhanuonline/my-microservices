# Business Process Engine in SAP Commerce (Hybris)

## Why this topic matters

Anything in Commerce that is **long-running, multi-step, and may need to wait** is built as a business process:

- **Order fulfilment:** check order → fraud check → payment → split into consignments → wait for the warehouse → complete
- **Emails:** customer registration, forgotten password, order confirmation
- **Returns, B2B order approval, quote approval, consignment processes**

Interviewers love it because it ties together items.xml, Spring, events, the task engine and clustering: *"Explain what happens after the customer clicks Place Order."*

```
 Place Order
     │ SubmitOrderEvent
     ▼
 SubmitOrderEventListener ──▶ businessProcessService.createProcess("order-process")
                                         │ startProcess()
                                         ▼
 ┌──────────────── order-process.xml (process definition) ────────────────┐
 │ checkOrder ─OK─▶ fraudCheck ─OK─▶ takePayment ─OK─▶ splitOrder         │
 │     │NOK            │FRAUD            │NOK              │              │
 │     ▼               ▼                 ▼                 ▼              │
 │   error       notify CS agent    cancelOrder     <wait> for warehouse  │
 │                                                  (triggerEvent)        │
 │                                                        ▼               │
 │                                                  sendOrderCompleted    │
 │                                                        ▼               │
 │                                                   end SUCCEEDED        │
 └────────────────────────────────────────────────────────────────────────┘
   Each step runs as a ProcessTask, picked up by the Task Engine (async, persisted, cluster-aware)
```

---

## Files in this topic

| # | File | Focus |
|---|------|-------|
| 01 | [01-business-process-deep-dive.md](01-business-process-deep-dive.md) | Architecture, process XML nodes, actions, starting and triggering, task engine, clustering, errors and retries, monitoring, custom process end to end |
| 02 | [02-business-process-interview-scenarios.md](02-business-process-interview-scenarios.md) | 30-sec answer, 2-min story, scenario Q&A, rapid-fire table |

---

## Stepwise agenda (study in this order)

| Step | Topic | Outcome |
|------|-------|---------|
| 1 | What a business process is, and when to use one (vs a CronJob or event) | Explain it in one minute |
| 2 | Extensions: `processengine`, `yacceleratorfulfilmentprocess`, `acceleratorservices` (emails) | Know where the OOTB processes live |
| 3 | Item types: `BusinessProcess`, `OrderProcess`, `ConsignmentProcess`, `StoreFrontCustomerProcess`, `ProcessTask`, `ProcessTaskLog`, `BusinessProcessParameter` | Know what is stored in the DB |
| 4 | Process definition XML: `process`, `action`, `transition`, `wait`, `notify`, `split`/`join`, `end` | Read and write `order-process.xml` |
| 5 | Registering a definition: `ProcessDefinitionResource` bean | Make the engine know your XML |
| 6 | Actions: `AbstractSimpleDecisionAction`, `AbstractProceduralAction`, `AbstractAction` | Write an action class |
| 7 | Starting a process: `BusinessProcessService.createProcess` / `startProcess`, events and listeners | Start a process from code |
| 8 | Waiting and resuming: `<wait>`, `triggerEvent`, choices, timeouts | Pause for an external system |
| 9 | Task engine: `ProcessTask`, polling, async execution | Explain why the process runs in the background |
| 10 | Cluster: node groups, `task.engine.exclusive.mode` | Run processes only on backend nodes |
| 11 | Process states, errors, `RetryLaterException`, restart | Handle failures |
| 12 | Monitoring: Backoffice, ProcessTaskLog, FlexibleSearch, HAC | Debug a stuck process |
| 13 | OOTB walkthrough: order process, consignment subprocess, email process | Tell the "Place Order" story |
| 14 | Hands-on: build a custom approval process end to end | Write it from memory |
| 15 | Versioning, customising OOTB processes, cleanup, best practices | Answer the "what can go wrong?" questions |
| 16 | Interview scenarios (doc 02) | Practice the answers out loud |
