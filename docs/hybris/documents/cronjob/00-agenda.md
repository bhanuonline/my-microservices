# CronJobs in SAP Commerce (Hybris)

## Why this topic matters

Every project has background work that runs on a schedule or on demand:

- **Solr indexing** (full at night, update every few minutes)
- **Catalog sync** (Staged → Online)
- **Cleanup** (old carts, logs, finished processes)
- **Imports and exports** (prices, stock, orders to ERP)
- **Reports and emails** (abandoned cart reminders)

Interview questions: *"How do you create a CronJob?"*, *"How do you pass parameters?"*, *"How do you abort it?"*, *"It's stuck in RUNNING. What do you do?"*, *"How do you run it only on the backend node?"*

```
 ┌───────────────────┐   springId    ┌──────────────────────────────┐
 │ ServicelayerJob   │ ────────────▶ │ JobPerformable (Spring bean) │
 │ (WHAT to run)     │               │ perform(cronJob) → result    │
 └─────────▲─────────┘               └──────────────────────────────┘
           │ job
 ┌─────────┴─────────┐   cronjob     ┌──────────────────────────────┐
 │ CronJob           │ ◀──────────── │ Trigger                      │
 │ (one configured   │               │ (WHEN: cron "0 0 2 * * ?")   │
 │  run: params,     │               └──────────────────────────────┘
 │  status, result,  │
 │  logs, user, node)│ ◀── run manually: Backoffice / HAC Groovy / cronJobService
 └───────────────────┘
```

> **Job** = what code to run. **CronJob** = one configured instance of it (parameters, status, logs). **Trigger** = when it runs.

---

## Files in this topic

| # | File | Focus |
|---|------|-------|
| 01 | [01-cronjob-deep-dive.md](01-cronjob-deep-dive.md) | Data model, creating a CronJob end to end, parameters, triggers and cron expressions, running, abort, status/result, logging, cluster/node groups, transactions and batching, composite jobs, scripting jobs, OOTB jobs, troubleshooting, testing |
| 02 | [02-cronjob-interview-scenarios.md](02-cronjob-interview-scenarios.md) | 30-sec answer, 2-min story, scenario Q&A, rapid-fire table |

---

## Stepwise agenda (study in this order)

| Step | Topic | Outcome |
|------|-------|---------|
| 1 | When to use a CronJob (vs business process, event, task) | Pick the right tool |
| 2 | Data model: `Job` / `ServicelayerJob`, `CronJob`, `Trigger`, `JobLog`, `LogFile` | Explain the 3 core items |
| 3 | `JobPerformable` / `AbstractJobPerformable`, `PerformResult` | Write the job class |
| 4 | Spring bean `parent="abstractJobPerformable"`, and how `ServicelayerJob` is created | Wire the job |
| 5 | Custom CronJob type in `items.xml` for parameters | Pass parameters to a job |
| 6 | ImpEx: `ServicelayerJob` + `CronJob` + `Trigger` | Create and schedule from data |
| 7 | Cron expressions and interval triggers | Write `0 0/15 * * * ?` correctly |
| 8 | Running: Backoffice, HAC Groovy, `cronJobService.performCronJob` | Start a job manually and from code |
| 9 | Status vs result, abort (`isAbortable`, `clearAbortRequestedIfNeeded`) | Build an abortable job |
| 10 | Session user, language, currency, catalog versions inside a job | Avoid "no data found" bugs |
| 11 | Logging: `logToDatabase`, `logToFile`, `logLevelDatabase`, log cleanup | Read a job's logs in Backoffice |
| 12 | Cluster: `nodeID`, `nodeGroup`, task engine, CCv2 `backgroundProcessing` | Run only on backend nodes |
| 13 | Big data: paging, batching, transactions, memory, multithreading | Process 1M records safely |
| 14 | Composite CronJobs and chaining (events) | Run job B after job A |
| 15 | Scripting jobs (Groovy in the DB) | Change job logic without a deploy |
| 16 | OOTB jobs: Solr indexing, catalog sync, ImpEx import, cleanup, retention | Know what already exists |
| 17 | Troubleshooting: stuck RUNNING, not triggering, wrong node, slow | Fix production issues |
| 18 | Testing: unit + integration | Prove it works |
| 19 | Interview scenarios (doc 02) | Practice the answers out loud |
