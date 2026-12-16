# Payments Wallet Service

A payments and double-entry wallet service: Java 21 (virtual threads), Spring Boot 3.4, PostgreSQL, Flyway, Docker, Micrometer/Prometheus/Grafana.

## Architecture

```mermaid
flowchart LR
  Client -->|POST /v1/payments + Idempotency-Key| API[Spring Boot API]
  API --> Saga[Payment saga: hold, PSP, settle/reverse]
  Saga --> Ledger[(Postgres: double-entry ledger)]
  Saga -->|same transaction| Outbox[(Outbox table)]
  Outbox --> Relay[Outbox relay] --> Bus[Event publisher]
  PSP[PSP] -->|signed webhook| API
  Recon[Reconciliation job] --> Ledger
  API -->|/actuator/prometheus| Prom[Prometheus] --> Graf[Grafana]
```

## Run it

```bash
docker compose up --build -d      # app :8080, Postgres, Prometheus :9090, Grafana :3000
curl localhost:8080/actuator/health
```

Run the tests (needs Docker): `scripts/test.sh`

## API

| Method | Path | Notes |
|---|---|---|
| POST | `/v1/payments` | needs `Idempotency-Key`; 201 (replay returns the original) |
| GET | `/v1/payments/{id}` | |
| POST | `/v1/payments/{id}/refunds` | idempotent; full or partial; 422 if over-refund |
| POST | `/v1/webhooks/psp` | HMAC-SHA256 over the raw body in `X-PSP-Signature` |
| GET | `/v1/accounts/{id}/balance`, `/ledger` | |
| GET | `/v1/reconciliation/report` | ledger integrity summary |

Errors use RFC 7807 problem details.

## Design decisions & trade-offs

Full reasoning in [docs/DECISIONS.md](docs/DECISIONS.md). In short:

- **Double-entry ledger**: immutable postings that net to zero, enforced by a deferred database trigger and a Java check. Balances are a cache, locked in ascending id order to avoid deadlocks.
- **Money as BIGINT minor units** plus a currency code: no floating-point error.
- **Idempotency keys** with a unique `(merchant_id, idem_key)` constraint, so concurrent duplicates are race-safe.
- **Saga with the PSP call outside any DB transaction**: no locks held across a network call.
- **Transactional outbox**: events commit atomically with state changes; delivery is at-least-once.
- **Signed, deduplicated webhooks** with a state guard.
- **Reconciliation** verifies the ledger and expires stale holds.

## Observability

`payments_processed_total{outcome}`, `ledger_imbalance` (must be 0), and HTTP latency histograms (p95/p99) are scraped by Prometheus every 5s. Grafana at http://localhost:3000 ships a provisioned dashboard.

## Load testing

`load/seed.sql` creates fixtures; `load/payments.js` is a k6 script (`k6 run load/payments.js`). No throughput figures are published here yet because they have not been measured on this project's own hardware.

## Live demo

https://payments-wallet-service-p6e5.onrender.com (free tier: the first request after idle can take ~50s). Verified live: payment creation, idempotent replay, 422 on key reuse with a different body, 401 on a bad webhook signature, `ledger_imbalance` 0.

Note: `load/seed.sql` writes opening balances directly with no ledger postings, so `/v1/reconciliation/report` reports those fixture accounts as drifted. That is the integrity check working; the ledger net stays 0.

## Deploy

Render (Docker) + Neon (Postgres); see `render.yaml`. Secrets are set in the Render dashboard, never committed.
