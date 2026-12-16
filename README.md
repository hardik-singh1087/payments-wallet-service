# Payments + Double-Entry Wallet Service

A payments backend built on a double-entry ledger: idempotent payment APIs, a hold-then-settle
saga, signed webhooks, refunds, a transactional outbox, reconciliation and observability.

**Stack:** Java 21 (virtual threads), Spring Boot 3.4, PostgreSQL, Flyway, Docker.

> Work in progress. Built milestone by milestone; see `docs/superpowers/plans/`.

## Run it

```bash
docker compose up --build
curl localhost:8080/actuator/health    # {"status":"UP", ...}
```

Stop with `docker compose down -v`.

## Run the tests

Needs only Docker (the build runs in a container; Testcontainers starts a throwaway Postgres):

```bash
scripts/test.sh
```
