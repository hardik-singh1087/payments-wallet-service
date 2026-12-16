# Rebuild: Payments + Double-Entry Wallet Service (own repo, end to end)

Status: approved by user in chat (2026-12-15). Reference copy = this folder (friend's project); the new project is a separate repo.

## Intent / why
The user wants their own copy of a friend's payments backend, built from a new GitHub repo through to a live deployment, as a portfolio piece they understand well enough to explain in interviews. They want to be taught the tech stack and the engineering decisions, not just receive files.

## Goals
- Own GitHub repo, own package name (replacing `com.skm.payments`), own commit history, one commit per milestone.
- Same functionality as the reference: double-entry ledger, idempotent payments API, hold -> settle saga, HMAC-signed webhooks for async capture, refunds, transactional outbox with pluggable `EventPublisher` (logging sink), reconciliation job, Micrometer/Prometheus/Grafana, k6 load test.
- Same tests, including the two concurrency proofs (100 parallel debits never oversell; 50 identical idempotent requests -> exactly one payment).
- Teaching before each milestone: the concept, why this choice, alternatives (e.g. BIGINT minor units, PSP call outside DB transaction, outbox = at-least-once + idempotent consumers, SELECT FOR UPDATE with ordered locks).
- Deploy: app on Render (Docker, free), Postgres on Neon (free), with the `cloud` profile. Load-test the user's own deployment/local stack so README numbers are theirs.

## Non-goals
- Kafka and Redis (reference docs mention them; code does not use them). Follow the code.
- The friend's sibling `payments-mcp-server` service and its Render entry.
- Real PSP rails, multi-currency, sharding, UI.

## Anti-goals
- Verbatim copy-paste without understanding; leaving friend-specific names/resume notes in the new repo; claiming load-test numbers that were not measured on the user's own run.

## Constraints
- Java 21, Spring Boot 3.4.x, Gradle, PostgreSQL 16, Flyway, Docker. Tooling needed on the user's machine: Docker, git, `gh` CLI (verify first; JDK optional since builds run in Docker).
- Free-tier hosting only. Secrets via Render dashboard, never committed.

## Approaches considered
1. **Milestone-by-milestone rebuild with teaching (chosen).** Slower, but the user learns and the history reads as their own work.
2. Bulk copy of the reference, then rename and explain afterwards. Fast, but weak understanding and no meaningful history.
3. Redesign from scratch with a different stack. Contradicts "exactly the same project".

## Decisions made (by Claude, user may override)
- Follow the code, not the docs, where they disagree (no Kafka/Redis).
- Rename package and group id; remove the MCP service from `render.yaml`; rewrite README/PLAN in the user's voice.
- Order: M0 skeleton -> M1 ledger -> M2 payments + idempotency -> M3 outbox -> M4 webhooks -> M5 refunds + reconciliation -> M6 observability + load test -> deploy.

## Left to the builder
Exact new package/repo name (ask user at start), Gradle wrapper vs Docker-only builds, whether to keep the `ddl-auto: none` workaround.
