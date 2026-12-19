# CronJobs — Deep Dive

## 1. When to use a CronJob

| Need | Use |
|---|---|
| Scheduled or batch work on **many** items (index, sync, export, cleanup) | **CronJob** |
| Multi-step flow for **one** object that can wait (order, return, email) | **Business process** |
| React immediately when something happens | **Event + listener** |
| Run one piece of code once, at a time or ASAP, persisted | **Task** (`TaskService` + `TaskRunner`) |

## 2. Data model

```
Job (abstract)                         ── WHAT
 ├── ServicelayerJob  (springId = bean id of a JobPerformable)
 ├── ScriptingJob     (scriptURI = model://myScript)
 └── OOTB jobs: CatalogVersionSyncJob, ImpExImportJob, SolrIndexerJob ...

CronJob                                ── ONE CONFIGURED RUN
 ├── job, code, active
 ├── status (CronJobStatus), result (CronJobResult)
 ├── startTime, endTime
 ├── sessionUser, sessionLanguage, sessionCurrency
 ├── nodeID, nodeGroup
 ├── logToDatabase, logToFile, logLevelDatabase, logLevelFile
 ├── requestAbort, removeOnExit
 └── subtypes: your own MyCronJob (with params), SolrIndexerCronJob, SyncItemCronJob ...

Trigger                                ── WHEN
 └── cronjob, cronExpression | (relative + second/minute/hour/day...), active, activationTime

JobLog / LogFile                       ── LOGS (in DB / as media files)
```

**One Job, many CronJobs:** the same `exportOrdersJob` code can have `exportOrdersUkCronJob` and `exportOrdersDeCronJob`, each with different parameters and triggers.

## 3. Create a CronJob end to end

Example: **remove anonymous carts older than N days, per base site.**

### Step 1 — items.xml: a CronJob type with parameters

```xml
<itemtype code="CleanupOldCartsCronJob" extends="CronJob"
          autocreate="true" generate="true"
          jaloclass="com.my.core.jalo.CleanupOldCartsCronJob">
    <attributes>
        <attribute qualifier="daysOld" type="java.lang.Integer">
            <persistence type="property"/>
            <defaultvalue>Integer.valueOf(30)</defaultvalue>
        </attribute>
        <attribute qualifier="site" type="BaseSite">
            <persistence type="property"/>
        </attribute>
        <attribute qualifier="batchSize" type="java.lang.Integer">
            <persistence type="property"/>
            <defaultvalue>Integer.valueOf(500)</defaultvalue>
        </attribute>
    </attributes>
</itemtype>
```

No parameters needed? Use the plain `CronJob` type and skip this step.

### Step 2 — the JobPerformable

```java
public class CleanupOldCartsJob extends AbstractJobPerformable<CleanupOldCartsCronJobModel> {

    private static final Logger LOG = LoggerFactory.getLogger(CleanupOldCartsJob.class);

    private CartCleanupDao cartCleanupDao;

    @Override
    public PerformResult perform(CleanupOldCartsCronJobModel cronJob) {
        Date olderThan = DateUtils.addDays(new Date(), -cronJob.getDaysOld());
        int batchSize = cronJob.getBatchSize();
        int removed = 0;

        try {
            List<CartModel> batch;
            do {
                if (clearAbortRequestedIfNeeded(cronJob)) {          // user pressed Abort
                    LOG.warn("Aborted after removing {} carts", removed);
                    return new PerformResult(CronJobResult.ERROR, CronJobStatus.ABORTED);
                }
                batch = cartCleanupDao.findOldAnonymousCarts(cronJob.getSite(), olderThan, batchSize);
                modelService.removeAll(batch);
                removed += batch.size();
            } while (batch.size() == batchSize);

            LOG.info("Removed {} old carts", removed);
            return new PerformResult(CronJobResult.SUCCESS, CronJobStatus.FINISHED);

        } catch (Exception e) {
            LOG.error("Cart cleanup failed", e);
            return new PerformResult(CronJobResult.ERROR, CronJobStatus.ABORTED);
        }
    }

    @Override
    public boolean isAbortable() {
        return true;                       // shows the Abort button in Backoffice
    }

    public void setCartCleanupDao(CartCleanupDao dao) { this.cartCleanupDao = dao; }
}
```

- `AbstractJobPerformable` gives you `modelService`, `sessionService` and `flexibleSearchService`, plus `clearAbortRequestedIfNeeded`.
- The class is a **singleton**. Keep run state in local variables or on the CronJob model, never in fields.

### Step 3 — Spring

```xml
<bean id="cleanupOldCartsJob" class="com.my.core.job.CleanupOldCartsJob"
      parent="abstractJobPerformable">
    <property name="cartCleanupDao" ref="cartCleanupDao"/>
</bean>
```

`parent="abstractJobPerformable"` injects the common services. After **build + update system**, the platform creates a `ServicelayerJob` with `code = springId = cleanupOldCartsJob` for every `JobPerformable` bean. You can also create it yourself in ImpEx (next step), which is clearer.

### Step 4 — ImpEx: Job, CronJob, Trigger

```
INSERT_UPDATE ServicelayerJob; code[unique=true]   ; springId
                             ; cleanupOldCartsJob  ; cleanupOldCartsJob

INSERT_UPDATE CleanupOldCartsCronJob; code[unique=true]          ; job(code)          ; site(uid) ; daysOld ; batchSize ; sessionUser(uid) ; sessionLanguage(isocode) ; sessionCurrency(isocode) ; nodeGroup
                                    ; cleanupOldCartsElectronics ; cleanupOldCartsJob ; electronics ; 30    ; 500       ; admin            ; en                       ; USD                      ; backgroundProcessing

INSERT_UPDATE Trigger; cronjob(code)[unique=true]   ; cronExpression ; active
                     ; cleanupOldCartsElectronics   ; 0 0 2 * * ?    ; true
```

Put it in `resources/mycore/import/coredata/common/cronjobs.impex` (loaded on update), or run it in the HAC.

### Step 5 — build, update, verify

`ant all` → update system (with the types and ImpEx ticked) → Backoffice → **System → Background Processes → CronJobs** → find `cleanupOldCartsElectronics` → **Run CronJob** → check the status, result and logs.

## 4. Triggers and cron expressions

The format is Quartz-style: **`sec min hour day-of-month month day-of-week [year]`**

| Expression | Meaning |
|---|---|
| `0 0 2 * * ?` | Every day at 02:00 |
| `0 0/15 * * * ?` | Every 15 minutes |
| `0 0 * * * ?` | Every hour on the hour |
| `0 30 1 ? * MON-FRI` | 01:30 on weekdays |
| `0 0 3 1 * ?` | 03:00 on the 1st of every month |
| `0 0 22 ? * SUN` | Every Sunday at 22:00 |

- `?` = no specific value; use it in **either** day-of-month **or** day-of-week.
- Instead of an expression, a Trigger can use an **interval**: `relative=true` + `minute=30` (every 30 minutes after the last run).
- A CronJob can have **several triggers** (for example 02:00 and 14:00).
- The time zone is the **server time zone** (usually UTC in CCv2). Remember the offset when the business says "2 AM".
- To pause a schedule, set `Trigger.active=false` (or `CronJob.active=false`).

## 5. Running a CronJob

| How | Detail |
|---|---|
| Trigger | Automatic, by schedule |
| Backoffice | System → Background Processes → CronJobs → **Run CronJob** (also Abort, view logs) |
| HAC Groovy | See below |
| Code | `cronJobService.performCronJob(cronJob, synchronous)` |

```groovy
// HAC → Console → Scripting (Groovy)
def cj = cronJobService.getCronJob("cleanupOldCartsElectronics")
cronJobService.performCronJob(cj, true)      // true = wait in this thread (sync), false = async
"status=${cj.status}, result=${cj.result}"
```

**Run from code with different parameters:** create a new CronJob instance (`modelService.create(CleanupOldCartsCronJobModel.class)`), set the job and parameters, save it, then call `performCronJob(cj, false)`. Set `removeOnExit=true` to delete one-off instances after they finish.

## 6. Status vs result

| `CronJobStatus` (where it is) | `CronJobResult` (how it went) |
|---|---|
| `UNKNOWN`, `RUNNING`, `RUNNINGRESTART`, `PAUSED`, `FINISHED`, `ABORTED` | `SUCCESS`, `FAILURE`, `ERROR`, `UNKNOWN` |

Common pairs to return:
- `SUCCESS` + `FINISHED`: all good.
- `FAILURE` + `FINISHED`: the job ran, but the business outcome was bad (for example, some records were rejected).
- `ERROR` + `ABORTED`: an exception or an abort.

Monitoring and alerts usually check **result != SUCCESS**.

## 7. Abort

1. Override `isAbortable()` to return `true`.
2. In loops, call `clearAbortRequestedIfNeeded(cronJob)`. It reads the `requestAbort` flag, resets it, and returns true if an abort was requested.
3. Return `ABORTED` cleanly (commit or roll back the current batch first).

Without step 2, **Abort only sets a flag. Nothing stops the job.**

```groovy
// request abort from Groovy
def cj = cronJobService.getCronJob("cleanupOldCartsElectronics")
cronJobService.requestAbortCronJob(cj)
```

## 8. Session context inside a job

A job runs in its own session built from the CronJob fields:

- `sessionUser`: queries run as this user, so **search restrictions apply**. Use `admin` (usual), or a technical user with the right rights.
- `sessionLanguage` / `sessionCurrency`: these affect localized values and prices.
- **Catalog versions** are not set automatically. FlexibleSearch on catalog-aware items may return nothing. Set them in the job:

```java
catalogVersionService.setSessionCatalogVersion("electronicsProductCatalog", "Online");
```

- Need the site context (for emails or prices)? Set it with `baseSiteService.setCurrentBaseSite(site, true)`.

## 9. Logging

| Field | Meaning |
|---|---|
| `logToDatabase` + `logLevelDatabase` | Log lines are stored as `JobLog` items and visible in Backoffice on the CronJob |
| `logToFile` + `logLevelFile` | Logs are stored as `LogFile` media, downloadable from Backoffice |
| `filesCount` / `filesDaysOld` / `logsCount` / `logsDaysOld` | How many old logs to keep |

- A normal SLF4J `LOG.info` in the job goes to the console/Kibana **and** to the CronJob log (when enabled), because the job's logger is attached during the run.
- Turn on DB logs only at `WARN`/`ERROR` level for frequent jobs. Logs at `INFO` every 5 minutes fill the DB quickly.
- OOTB cleanup jobs (`cleanupCronJobsPerformable`, the log-file cleanup and the **data retention framework**) remove old logs, old CronJob instances and old processes. Schedule them.

## 10. Cluster: where does it run?

- In newer versions, triggers are executed through the **task engine**: a due trigger creates a task, and a node that runs the task engine picks it up.
- `CronJob.nodeGroup = backgroundProcessing` runs only on nodes with `cluster.node.groups=backgroundProcessing`.
- `CronJob.nodeID = 2` pins the job to one node (avoid this; if that node is down, the job doesn't run).
- Storefront nodes usually set `task.engine.loadonstartup=false`, so they never run jobs.
- **CCv2:** the `backgroundProcessing` aspect is the node for CronJobs and processes. Put heavy jobs there.
- **The same CronJob doesn't run twice at the same time:** if it's still `RUNNING`, the next trigger skips it. **Different CronJobs of the same Job can run in parallel**, so make sure that's safe.

## 11. Big data, transactions and memory

A job that loads 1M items at once will run out of memory. Rules:

- **Page through the data:** query with `setCount(batchSize)` and loop (as above), or use `start`/`count`, or keyset paging by PK.
- **A transaction per batch** (`perform` is **not** in a transaction by default):

```java
Transaction tx = Transaction.current();
tx.begin();
try {
    modelService.saveAll(batch);
    tx.commit();
} catch (Exception e) {
    tx.rollback();
    throw e;
}
```

- **Free memory:** after each batch, call `modelService.detachAll()` so models are not held in the session context.
- **Avoid N+1:** fetch what you need in the query, and don't call `getX()` on collections inside loops.
- **Make it restartable or idempotent:** mark processed records (a flag or last-processed PK in a CronJob attribute), so a rerun after a crash continues instead of redoing work.
- **Parallelism:** for very big jobs, split by a key (site, PK range) into several CronJobs, or use an `ExecutorService` inside the job. Each thread needs its own session/tenant activation (`Registry.setCurrentTenant`), so only do this when it's needed.

## 12. Chaining jobs

**Composite CronJob:** runs entries in order.

```
INSERT_UPDATE CompositeCronJob; code[unique=true] ; job(code)
                              ; nightlyChain      ; compositeJobPerformable

INSERT_UPDATE CompositeEntry; code[unique=true]   ; executableCronJob(code)       ; compositeCronJob(code)
                            ; step1Sync           ; electronicsSyncCronJob        ; nightlyChain
                            ; step2FullIndex      ; electronicsFullIndexCronJob   ; nightlyChain
```

Then put a single Trigger on `nightlyChain`. Sync runs first, then the full index (so the index is built on fresh Online data).

**Event-based:** listen to `AfterCronJobFinishedEvent`, check the CronJob code and result, then start the next job. This is useful for conditions such as "index only if the sync succeeded".

## 13. Scripting jobs (no deploy)

Groovy code stored in the DB:

```
INSERT_UPDATE Script; code[unique=true] ; scriptType(code) ; content
                    ; logOldOrdersScript ; GROOVY          ; "println 'orders: ' + flexibleSearchService.search('SELECT {pk} FROM {Order}').count"

INSERT_UPDATE ScriptingJob; code[unique=true]   ; scriptURI
                          ; logOldOrdersJob     ; model://logOldOrdersScript

INSERT_UPDATE CronJob; code[unique=true]      ; job(code)        ; sessionUser(uid) ; sessionLanguage(isocode)
                     ; logOldOrdersCronJob    ; logOldOrdersJob  ; admin            ; en
```

- Good for quick fixes, one-off data corrections and small reports.
- Risk: code that isn't reviewed or tested, running in production. Restrict who can edit `Script` items, and move long-term logic into real Java jobs.

## 14. OOTB jobs you should know

| Job / CronJob | What it does |
|---|---|
| `SolrIndexerCronJob` (full / update / delete) | Builds the Solr index (`full-<indexName>-cronJob`, `update-<indexName>-cronJob`) |
| `CatalogVersionSyncCronJob` / `SyncItemCronJob` | Staged → Online sync (`sync <catalog>:Staged->Online`) |
| `ImpExImportCronJob` | Runs an ImpEx import (used by Backoffice, the HAC and the hot folder) |
| `cleanupCronJobsPerformable` (cleanup CronJob) | Removes old finished CronJob instances |
| Cart removal / old cart cleanup jobs | Remove old anonymous/abandoned carts |
| Data retention (`RetentionRule` + retention job) | Deletes old processes, logs and personal data (GDPR) |
| Outbound sync jobs (Integration API) | Send changed items to external systems |
| Abandoned cart / stock notification jobs | Customer emails |

Reuse them. Most often you only need ImpEx for a new CronJob + Trigger with your own parameters.

## 15. Troubleshooting

| Problem | Cause / fix |
|---|---|
| Never runs on schedule | Trigger `active=false`; CronJob `active=false`; no node runs the task engine; `nodeGroup` doesn't match any node; wrong cron expression or time zone |
| Runs, but finds no data | `sessionUser` with restrictions; catalog version not set in the session; wrong site/language |
| Stuck in `RUNNING` | The node crashed or restarted during the run. Check that it's really not running (thread dump, logs), then set the status to `ABORTED`/`FINISHED` in Backoffice or Groovy so the trigger can start it again |
| Abort does nothing | `isAbortable()` is false, or `clearAbortRequestedIfNeeded` is not called in the loop |
| OutOfMemory | Loads everything at once; page, use batches and `detachAll` |
| Slows down the storefront | Running on storefront nodes; move it to `backgroundProcessing` |
| Runs twice | Two CronJob instances of the same Job with overlapping triggers, or both a trigger and a composite entry |
| DB growing | DB logging at INFO; no cleanup or retention scheduled |

Reset a stuck job:

```groovy
def cj = cronJobService.getCronJob("cleanupOldCartsElectronics")
cj.status = de.hybris.platform.cronjob.enums.CronJobStatus.ABORTED
cj.result = de.hybris.platform.cronjob.enums.CronJobResult.ERROR
modelService.save(cj)
```

## 16. Testing

**Unit test** (no platform):

```java
@UnitTest
@RunWith(MockitoJUnitRunner.class)
public class CleanupOldCartsJobTest {

    @InjectMocks private CleanupOldCartsJob job;
    @Mock private CartCleanupDao dao;
    @Mock private ModelService modelService;
    @Mock private CleanupOldCartsCronJobModel cronJob;

    @Test
    public void shouldRemoveCartsAndFinish() {
        when(cronJob.getDaysOld()).thenReturn(30);
        when(cronJob.getBatchSize()).thenReturn(2);
        when(dao.findOldAnonymousCarts(any(), any(), eq(2)))
                .thenReturn(List.of(mock(CartModel.class)));   // 1 < batchSize, so the loop stops

        PerformResult result = job.perform(cronJob);

        assertEquals(CronJobResult.SUCCESS, result.getResult());
        verify(modelService).removeAll(anyList());
    }
}
```

(`modelService` is a protected field in `AbstractJobPerformable`; `@InjectMocks` sets it.)

**Integration test:** extend `ServicelayerTransactionalTest`, create test carts and a CronJob, call `cronJobService.performCronJob(cj, true)`, and assert that the carts are gone and the result is `SUCCESS`.

## 17. Best practices

| Do | Don't |
|---|---|
| A custom CronJob type for parameters | Hard-code values or read them from static config |
| Abortable + check in loops | Long jobs that can't be stopped |
| Page, batch, use a transaction per batch, `detachAll` | Load everything in one query |
| Idempotent / restartable | Redo or double-process after a crash |
| Run on `backgroundProcessing` / a node group | Run heavy jobs on storefront nodes |
| Set the session user, catalog version and site explicitly | Assume the storefront session context |
| DB logs at WARN, cleanup + retention jobs | Fill the DB with INFO logs |
| Define CronJob + Trigger in ImpEx (versioned) | Create them by hand in Backoffice per environment |
| Alert on result != SUCCESS | Find failures weeks later |
