# kafka-lab Postman collection

| File | |
|---|---|
| `kafka-lab.postman_collection.json` | 137 requests, one folder per phase (0 = health/docs, 1–10 = phases) |
| `kafka-lab.local.postman_environment.json` | `baseUrl = http://localhost:8120` |

## Use

```bash
docker compose -f kafka-compose.yml up -d                      # from the repo root
cd services/kafka-lab && mvn spring-boot:run
```

Import both files, select **kafka-lab local**, then open a folder and run it top to bottom (Collection Runner, or one request at a time).

* Every request tests its expected status code. Some deliberately expect 4xx/5xx; the request name says so.
* Values are carried between requests as collection variables: `txRun` (6), `sagaOrderId` (7), `brokerId` (9), `oneMinuteAgo`/`oneHourAgo`. Other variables (`flow`, `listenerId`, `semanticsMode`, …) are there to try other values.
* **Folder 10 (Security)** needs the secured broker: `docker compose -f kafka-secure-compose.yml up -d`, then `mvn spring-boot:run -Dspring-boot.run.profiles=secure`. On the plain broker, its ACL calls return 409 "no authorizer configured".
* Expected wall time: a few seconds per folder; folder 2 runs benchmarks of 50,000 records each.

## Kept in sync by tests

* `PostmanCoverageTest` fails when an endpoint in `/v3/api-docs` has no request here.
* `PostmanCollectionRunTest` runs every request against the app with an embedded broker and checks each expected status.

So after adding an endpoint, add a request here (with a realistic body and expected status) and run:

```bash
mvn test -Dtest='Postman*Test'
```
