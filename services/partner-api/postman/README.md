# Postman collection and curl walkthrough

Covers v1 and v2: folder **2b. Products v2** (curl section `v2`) shows the same product through both versions.

| File | What it is |
|---|---|
| `partner-api.postman_collection.json` | All 63 requests in 10 folders (auth, discovery, products, imports, orders, reports, webhooks, rate limits, errors, internal), with test scripts |
| `partner-api.local.postman_environment.json` | Local URLs and the dev credentials (secrets marked as secret) |
| `products-import.csv` | Sample file for the CSV import (one row is invalid on purpose) |
| `../curl/partner-api.sh` | The same flow as a curl script: prints every command, checks every status |

## Postman

1. **Import** both JSON files, then select the environment **partner-api (local)**.
2. Start `infra/auth-server` (:8095) and `partner-api` (:8110).
3. Send any request. The collection's pre-request script fetches an OAuth2 token (client credentials) and refreshes it before it expires. The test scripts store ids and ETags (`productId`, `productEtag`, `orderId`, …) for the next requests.
4. Or run everything: **Run collection** (Collection Runner) runs the folders in order, end to end.

* **No auth-server?** Put a token in the `accessToken` variable; it is used as is.
* **Webhooks:** set `webhookUrl` to a public https endpoint (e.g. a webhook.site URL). For a local receiver, start the API with `--partner-api.webhooks.allow-private-targets=true`.
* **Import upload:** if Postman can't find the CSV, select `postman/products-import.csv` in the request's `file` field (or set Settings → Working directory to this folder).
* **CLI:** `newman run partner-api.postman_collection.json -e partner-api.local.postman_environment.json --working-dir .`

## curl

```bash
./curl/partner-api.sh                     # every section (needs curl + jq)
./curl/partner-api.sh orders webhooks     # selected sections
TOKEN=eyJ… ./curl/partner-api.sh          # skip the auth-server
WEBHOOK_URL=https://webhook.site/<id> ./curl/partner-api.sh webhooks
```

Every printed command can be pasted into a terminal, or into Postman via **Import → Raw text**.
