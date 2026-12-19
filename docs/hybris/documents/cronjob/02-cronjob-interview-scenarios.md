# CronJobs — Interview Scenarios

## 30-second answer

> "A CronJob has three parts: the Job, which is what to run (a `ServicelayerJob` whose springId points to a `JobPerformable` bean), the CronJob, which is one configured instance with parameters, status, result, session user and logs, and the Trigger, which is when it runs, usually a cron expression. I write a class extending `AbstractJobPerformable` with a `perform` method that returns a `PerformResult`, declare it as a bean with `parent="abstractJobPerformable"`, create a custom CronJob type in `items.xml` if I need parameters, and create the Job, CronJob and Trigger with ImpEx. For big data I page and batch, I make it abortable with `clearAbortRequestedIfNeeded`, and I run it on the backgroundProcessing node group."

## 2-minute project story

> "We had to export completed orders to the ERP every 15 minutes for 3 countries. I created an `OrderExportCronJob` type with parameters for the base store, batch size and a `lastExportedDate` watermark, and an `OrderExportJob` extending `AbstractJobPerformable`. It queries orders modified after the watermark in pages of 200, sends each batch, marks the orders as exported and moves the watermark forward. So if it crashes, the next run continues where it stopped. With ImpEx I created one ServicelayerJob and three CronJobs, one per store with its own parameters, each with a `0 0/15 * * * ?` trigger and `nodeGroup=backgroundProcessing`. Early on, the job returned zero orders in production. The session user was a technical user affected by a search restriction, so I switched it to a proper integration user group with read rights. Another time a run got stuck in RUNNING after a node restart, and the next triggers skipped it. I reset the status with a Groovy script and added monitoring that alerts when a job is RUNNING for more than 30 minutes or its result isn't SUCCESS."

---

## Scenario questions

**Q1. How do you create a CronJob from scratch?**
1. Optionally, a CronJob subtype in `items.xml` for parameters.
2. A class extending `AbstractJobPerformable<MyCronJobModel>` with `perform()` returning a `PerformResult`.
3. A Spring bean with `parent="abstractJobPerformable"`.
4. Build and update system.
5. ImpEx for the `ServicelayerJob` (springId), the CronJob and the Trigger.
6. Test it with "Run CronJob" in Backoffice.

**Q2. Job vs CronJob vs Trigger?**
The Job is the code to run. The CronJob is a configured instance of it (parameters, status, logs, user, node). The Trigger is the schedule. One Job can have many CronJobs, and one CronJob can have many Triggers.

**Q3. How do you pass parameters?**
Extend `CronJob` in `items.xml` with attributes, set them through ImpEx or Backoffice, and read them in `perform(MyCronJobModel cronJob)`. Different CronJob instances of the same Job can have different values.

**Q4. How do you make a job abortable?**
Return `true` from `isAbortable()`, and inside loops call `clearAbortRequestedIfNeeded(cronJob)`. If it returns true, stop cleanly and return `ERROR`/`ABORTED`. Without the check, Abort only sets a flag.

**Q5. The CronJob is stuck in RUNNING and doesn't start again. Why, and what do you do?**
A node crashed or restarted mid-run, so the status was never updated. A RUNNING job is skipped by its next trigger. Confirm it's really not running (logs, thread dump), then reset the status to ABORTED in Backoffice or Groovy. Prevent it with monitoring and idempotent jobs.

**Q6. The job runs but finds no data, while the same query works in the HAC. Why?**
The job runs as its `sessionUser`, which may be blocked by search restrictions. Session catalog versions aren't set, so catalog-aware queries return nothing. Or the site, language or currency context is missing. Set them explicitly in the job.

**Q7. How do you make sure a job runs only on backend nodes?**
Set `nodeGroup=backgroundProcessing` on the CronJob, `cluster.node.groups=backgroundProcessing` on those nodes, and keep the task engine off on storefront nodes. In CCv2, use the `backgroundProcessing` aspect. Avoid `nodeID`, because it ties the job to one node.

**Q8. Your job processes 2 million records and crashes with OutOfMemory. How do you fix it?**
- Page the query (fixed batch size).
- Commit a transaction per batch.
- Call `modelService.detachAll()` after each batch.
- Avoid N+1 lazy loading.
- Store a watermark or flag so it can resume.

If needed, split the work into several CronJobs by key so they run in parallel.

**Q9. Run job B only after job A succeeds?**
Use a `CompositeCronJob` with ordered `CompositeEntry`s (for example, sync then full index). Or use a listener on `AfterCronJobFinishedEvent` that checks the result and starts job B with `cronJobService.performCronJob`.

**Q10. Business wants to change a cleanup query in production without a deployment. Options?**
A `ScriptingJob` whose Groovy script is stored as a `Script` item (`model://scriptCode`) and edited through ImpEx or Backoffice. Make the change controlled and reviewed, and move it to Java later. Or make the value a CronJob parameter (days old, site) so no code change is needed at all.

**Q11. How do you run a CronJob from code or the HAC?**
`cronJobService.performCronJob(cronJobService.getCronJob("code"), synchronous)`. For a one-off run with special parameters, create a new CronJob instance with `removeOnExit=true`.

**Q12. Status vs result?**
Status is where the job is: RUNNING, FINISHED, ABORTED, PAUSED. Result is how it went: SUCCESS, FAILURE, ERROR. Alerting checks the result.

**Q13. The DB is growing quickly because of CronJobs. Why?**
A frequent job with `logToDatabase` at INFO creates `JobLog` rows each run, and one-off CronJob instances are not removed. Lower the DB log level, set `logsDaysOld`/`logsCount`, use `removeOnExit`, and schedule the cleanup and data-retention jobs.

**Q14. CronJob vs business process?**
A CronJob is scheduled batch work over many items. A business process is a persisted multi-step flow for one object that can wait for events. Example: the nightly index is a CronJob, and order fulfilment is a process.

**Q15. Can the same job run twice in parallel?**
The same CronJob instance can't: if it's RUNNING, the trigger skips it. Two different CronJobs of the same Job can run in parallel, so design for that, or use one CronJob.

---

## Rapid-fire follow-ups

| Question | Short answer |
|---|---|
| Base class? | `AbstractJobPerformable<T extends CronJobModel>` |
| Method to implement? | `PerformResult perform(T cronJob)` |
| Spring parent? | `abstractJobPerformable` |
| Job type for Spring jobs? | `ServicelayerJob` (springId = bean id) |
| Parameters? | Custom CronJob subtype in `items.xml` |
| Schedule? | `Trigger` with `cronExpression` (or a relative interval) |
| Daily at 2 AM? | `0 0 2 * * ?` |
| Every 15 min? | `0 0/15 * * * ?` |
| Cron field order? | sec min hour day-of-month month day-of-week [year] |
| Time zone? | Server time zone (usually UTC in CCv2) |
| Run manually? | Backoffice "Run CronJob" or `cronJobService.performCronJob` |
| Abort? | `isAbortable()=true` + `clearAbortRequestedIfNeeded` |
| Request abort from code? | `cronJobService.requestAbortCronJob(cj)` |
| Success return? | `new PerformResult(CronJobResult.SUCCESS, CronJobStatus.FINISHED)` |
| Run as which user? | `CronJob.sessionUser` |
| Catalog version in a job? | Set it: `catalogVersionService.setSessionCatalogVersion(...)` |
| Run on a backend node? | `nodeGroup` + `cluster.node.groups`; CCv2 `backgroundProcessing` |
| Is `perform` transactional? | No; manage a transaction per batch |
| Free memory? | `modelService.detachAll()` per batch |
| Chain jobs? | `CompositeCronJob` or an `AfterCronJobFinishedEvent` listener |
| Job without a deploy? | `ScriptingJob` + `Script` (`model://...`) |
| Logs in Backoffice? | `logToDatabase` / `logToFile` + log level |
| Clean old instances? | `removeOnExit`, cleanup CronJob, retention rules |
| Stuck RUNNING? | Reset the status to ABORTED after confirming |
| OOTB index job? | `SolrIndexerCronJob` (full / update) |
| OOTB sync job? | `CatalogVersionSyncCronJob` |
