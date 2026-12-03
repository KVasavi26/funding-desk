# Funding Desk

Funding Desk manages departmental allocations, purchase requests and reviewer decisions. A React interface and Java 17 HTTP API ship as one application. SQLite stores balances, requests, audit records and command receipts.

## Run locally

With Docker Compose installed, run `docker compose up --build` from this directory and open http://localhost:8080. The first build downloads dependencies and runs the ledger tests. The named volume persists the database across restarts.

For local development with JDK 17+, Maven and Node 22, run:

```sh
(cd frontend && npm ci && npm run build)
mvn test-compile dependency:copy-dependencies
java -cp 'target/classes:target/test-classes:target/dependency/*' desk.LedgerTest
java -cp 'target/classes:target/dependency/*' desk.Main
```

On Windows replace classpath separators with semicolons. HOST, PORT, WEB_DIR and DATA_DIR override server defaults.

## Try the concurrency case

1. Create a ₹100 equipment budget. Submit two ₹70 requests as Asha.
2. Change the demo actor to Mira. Approve one request and record a reason.
3. Try approving the second request. The ledger keeps it pending and shows ₹30 available.
4. Check Audit, then restart the app and verify the balances. The automated test also submits both approvals concurrently using separate database connections.

## Design

The React client reads a consistent snapshot from GET /api/state. POST /api/commands accepts URL-encoded fields and an X-Client header. Supported actions are budget, submit, approve, reject and withdraw. Amounts are integer paise. Pending requests consume funds only upon approval. Rejections and withdrawals are terminal.

Each write acquires a SQLite write transaction, validates the request version and actor, conditionally debits the allocation, appends an audit entry and records the command token. A matching retry returns the prior entity ID. Reusing a token with different fields returns HTTP 409. Failed commands roll back together. An insufficient budget can be reviewed again later. The audit screen shows the latest 100 entries.

The demo actor is a local role simulation. Production use requires authenticated identities and organizational access controls. SQLite serializes writes, which keeps approvals consistent for a small team. The whole-workspace snapshot is suitable for a portfolio dataset.

