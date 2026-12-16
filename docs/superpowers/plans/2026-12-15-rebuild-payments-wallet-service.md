# Payments + Double-Entry Wallet Service (own rebuild) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rebuild the reference payments/wallet backend in the user's own GitHub repo, milestone by milestone, teaching the stack and decisions as we go, and deploy it to Render + Neon.

**Architecture:** Spring Boot 3.4 monolith on PostgreSQL. A `LedgerService` posts balanced, immutable double-entry transactions and maintains a materialized balance under `SELECT ... FOR UPDATE`. A `PaymentSaga` (hold -> PSP call outside any DB tx -> settle/reverse) sits on top, fronted by DB-durable idempotency, an HMAC-signed webhook path, refunds, a transactional outbox drained by a scheduled relay into a pluggable `EventPublisher`, and a reconciliation job.

**Tech Stack:** Java 21 (virtual threads), Spring Boot 3.4.1, Spring Data JPA, Flyway, PostgreSQL 16, Micrometer/Prometheus, Grafana, Testcontainers, JUnit 5, k6, Docker/Compose, Render, Neon.

**Spec:** `docs/superpowers/specs/2026-12-15-rebuild-payments-wallet-service-design.md` (in this folder; copy it into the new repo's `docs/` in Task 1).

**Reference copy (read-only source of truth for behavior):** `REF=/Users/hardiksingh/Documents/Projects/payments-wallet-service-main`. Reference package is `com.skm.payments`; the new repo uses `com.hardik.payments` (Claude's default call, Task 1 confirms with the user). Test and class names below are the reference's, re-packaged.

## Global Constraints

- Java 21; Spring Boot `3.4.1`; Gradle `8.11.1` via the `gradle:8.11.1-jdk21` Docker image (no host JDK).
- Money is `BIGINT` minor units plus a `currency CHAR(3)` column. Never floats.
- Balance convention: CREDIT increases balance, DEBIT decreases; reject when `balance + delta < 0`; lock balance rows in ascending account-id order.
- The PSP call never happens inside a DB transaction. `PaymentService` is not `@Transactional`; `PaymentSaga` and `IdempotencyService` own short transactions.
- No Kafka, no Redis, no `payments-mcp-server`. Events go to a logging `EventPublisher`.
- Flyway owns the schema; `spring.jpa.hibernate.ddl-auto: none`.
- Secrets never committed; `PSP_WEBHOOK_SECRET` and DB credentials are Render/Neon env vars.
- One commit per task; commit messages in the user's voice, no friend-specific names in code, docs, or history.
- Run tests with `scripts/test.sh` (created in Task 1).

## Review Focus

Inputs the spec implies but the reference tests may not exercise (each pinned by a test in the owning task):
1. Zero or negative `amount` on `POST /v1/payments` -> 400, no ledger rows written (Task 4).
2. `payerAccountId == payeeAccountId` -> 422, no ledger rows written (Task 4).
3. Currency of request differs from payer/payee account currency -> 422 (Task 4).
4. Webhook referencing an unknown `pspReference` -> 200 and marked processed, never a 500; replay stays a no-op (Task 6).
5. Non-UUID path id or malformed JSON body -> 400 ProblemDetail, never a 500 (Task 4).

---

### Task 1: Prerequisites, repo, and skeleton (M0)

**Files (new repo `~/Documents/Projects/payments-wallet-service`):**
- Create: `build.gradle`, `settings.gradle`, `Dockerfile`, `.dockerignore`, `.gitignore`, `.editorconfig`, `docker-compose.yml` (postgres + app only), `scripts/test.sh`, `src/main/resources/application.yml`, `src/main/resources/db/migration/V1__init.sql`, `src/main/java/com/hardik/payments/PaymentsApplication.java`, `src/test/java/com/hardik/payments/support/AbstractIntegrationTest.java`, `src/test/java/com/hardik/payments/PaymentsApplicationTests.java`, `docs/` (copy spec and this plan), `README.md` (stub)

**Interfaces:**
- Produces: `AbstractIntegrationTest` (Testcontainers Postgres, `@SpringBootTest`, `@ActiveProfiles("test")`, `EXTERNAL_DB_URL` override); `scripts/test.sh [gradle args]`; schema from `V1__init.sql` (copy from REF verbatim, then teach it table by table, including the deferred net-zero constraint trigger and the two seeded system accounts).

- [ ] **Step 1: Teach the stack** — why Spring Boot, Postgres, Flyway, Docker-only builds, virtual threads, BIGINT minor units. Keep to what Task 1 touches.
- [ ] **Step 2: Verify tooling** — `docker info`, `git --version`, `gh auth status`. Expected: all succeed. If Docker is Docker Desktop, `host.docker.internal` works; if Rancher Desktop, confirm the same in the test script.
- [ ] **Step 3: Ask the user** for final repo name (default `payments-wallet-service`), Java package (default `com.hardik.payments`), and public vs private. Do not create the GitHub repo until they answer.
- [ ] **Step 4: Write the failing test** `PaymentsApplicationTests.contextLoads()` plus an assertion in `AbstractIntegrationTest`-based test that Flyway applied V1 (`select count(*) from accounts` = 2 seeded system accounts).
- [ ] **Step 5: Run it, expect FAIL** (no application class): `scripts/test.sh --tests '*PaymentsApplicationTests'`.
- [ ] **Step 6: Implement skeleton** — copy build/Docker/compose files from REF, drop the Redis dependency, Redis compose service, Redis config, and the `cloud` profile's Redis health override; drop prometheus/grafana for now (Task 8). `scripts/test.sh` wraps the reference's `docker run ... gradle:jdk21 gradle test --no-daemon` with the Docker socket mounted and `TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal`, `TESTCONTAINERS_RYUK_DISABLED=true`.
- [ ] **Step 7: Run tests, expect PASS**, then `docker compose up --build` and `curl localhost:8080/actuator/health` -> `{"status":"UP"}`.
- [ ] **Step 8: Commit, create GitHub repo** with `gh repo create <name> --<visibility> --source=. --push` after the user confirms name/visibility. Commit: `M0: skeleton, schema, health`.

### Task 2: Ledger core (M1)

**Files:**
- Create: domain `Account`, `AccountBalance` (`@Version`), `LedgerTransaction`, `LedgerEntry`, enums `AccountType`, `OwnerType`, `Direction`, `TransactionType`, `InsufficientFundsException`, `LedgerService`; repositories `AccountRepository` (`findFirstByType`), `AccountBalanceRepository` (`findByIdForUpdate`), `LedgerTransactionRepository`, `LedgerEntryRepository`; `application/AccountService`.
- Test: `domain/LedgerServiceTest`, `domain/LedgerServiceIT`, `domain/LedgerConcurrencyIT`.

**Interfaces:**
- Produces: `LedgerService.post(TransactionType type, UUID referenceId, List<Posting> postings) : UUID` (`@Transactional`); `record LedgerService.Posting(UUID accountId, Direction direction, long amount)`; `void assertBalanced(List<Posting>)` (package-private); `AccountService.createAccount(...)` creating the account plus a zero balance row.

- [ ] **Step 1: Teach** double-entry bookkeeping, immutability, materialized balance vs derived truth, pessimistic locking and lock ordering (deadlock avoidance), why `@Version` is only a secondary guard.
- [ ] **Step 2: Write failing tests** — `LedgerServiceTest`: unbalanced postings -> `IllegalStateException`; fewer than 2 postings or non-positive amount -> `IllegalArgumentException`. `LedgerServiceIT`: transfer moves funds; insufficient funds throws `InsufficientFundsException` and rolls back all postings. `LedgerConcurrencyIT`: 100 parallel 1-unit debits on a wallet funded with 50 -> exactly 50 succeed, 50 `InsufficientFundsException`, final balance 0.
- [ ] **Step 3: Run, expect FAIL.**
- [ ] **Step 4: Implement** the files above to match the signatures; `post` saves the transaction, locks balance rows in ascending `accountId`, applies signed delta, rejects negatives, then saves entries (algorithm: see REF `LedgerService.java`).
- [ ] **Step 5: Run, expect PASS**, including a manual probe: insert an unbalanced entry via SQL and confirm the deferred trigger rejects it at commit (note the result in the commit body).
- [ ] **Step 6: Commit** `M1: ledger core with non-negative balance under concurrency`.

### Task 3: Idempotency foundation

**Files:**
- Create: `domain/IdempotencyRecord`, `domain/IdempotencyStatus`, `repository/IdempotencyRepository`, `application/IdempotencyService`, `application/RequestHasher`, `IdempotencyConflictException`, `IdempotencyMismatchException`.
- Test: `application/IdempotencyServiceIT`.

**Interfaces:**
- Produces: `IdempotencyService` with a claim operation (first caller gets an IN_PROGRESS row via the `(merchant_id, idem_key)` unique constraint; concurrent duplicate -> `IdempotencyConflictException`; completed duplicate with same `request_hash` -> replay stored `response_code`/`response_body`; same key with different hash -> `IdempotencyMismatchException`), a `complete(...)` that stores the response, and a `release(...)` that deletes the claim on operation failure. Exact method names are the implementer's; Task 4 consumes them as written here.

- [ ] **Step 1: Teach** exactly-once via idempotency keys, why a unique constraint (not check-then-insert) makes it race-safe, Stripe's replay-the-first-response rule, and why claim/complete run in their own short transactions.
- [ ] **Step 2: Write failing tests** — claim then replay returns the stored response; second claim while IN_PROGRESS conflicts; different body under same key mismatches; `release` lets a retry claim again.
- [ ] **Step 3: Run, expect FAIL. Step 4: Implement. Step 5: Run, expect PASS.**
- [ ] **Step 6: Commit** `idempotency service with durable claim and replay`.

### Task 4: Payments API and saga (M2)

**Files:**
- Create: `domain/Payment`, `PaymentStatus` (CREATED, PROCESSING, AUTHORIZED, SUCCEEDED, FAILED, FUNDS_LOCKED, PARTIALLY_REFUNDED, REFUNDED), `repository/PaymentRepository`; `infrastructure/psp/PaymentProvider`, `MockPspClient`, `AuthorizationResult`, `AuthorizationOutcome` (CAPTURED, PENDING, DECLINED); `application/PaymentSaga`, `PaymentService`, `CreatePaymentRequest`, `PaymentResponse`, `PaymentResult`, `PaymentNotFoundException`; `api/PaymentController`, `api/GlobalExceptionHandler`.
- Test: `application/PaymentServiceIT`, `PaymentReversalIT`, `PaymentServiceConcurrencyIT`, `api/PaymentControllerIT`.

**Interfaces:**
- Consumes: `LedgerService.post`, `IdempotencyService` (Task 3), `AccountRepository.findFirstByType`.
- Produces: `PaymentSaga.hold(UUID paymentId, CreatePaymentRequest) : Payment`, `settle(UUID paymentId, String pspReference)`, `reverse(UUID paymentId)`, `authorizePending(UUID paymentId, String pspReference)` (all `@Transactional`; settle/reverse outbox calls are added in Task 5); `PaymentProvider.authorize(...) : AuthorizationResult`; endpoints `POST /v1/payments` (header `Idempotency-Key`, 201/409/422) and `GET /v1/payments/{id}`; `GlobalExceptionHandler` maps to RFC-7807 ProblemDetail (409, 422, 404, 400).

- [ ] **Step 1: Teach** the saga pattern, compensation, why the PSP call sits between two committed transactions, optimistic vs pessimistic locking here, RFC-7807.
- [ ] **Step 2: Write failing tests** — from REF: approved settles and credits payee; insufficient funds -> 422 and no payment succeeded; replay returns identical response; body mismatch rejected; declined -> hold reversed and payer whole; 50 concurrent identical requests -> exactly one payment, payer debited once; controller 201 shape and missing `Idempotency-Key` -> 400. **Plus Review Focus tests:** `amount <= 0` -> 400 with zero ledger rows; payer == payee -> 422; currency mismatch -> 422; non-UUID `{id}` and malformed JSON -> 400.
- [ ] **Step 3: Run, expect FAIL.**
- [ ] **Step 4: Implement** to the signatures; `MockPspClient` returns CAPTURED by default and is configurable per test to return PENDING or DECLINED; validate request fields with Bean Validation and add the payer/payee/currency checks in `PaymentService`.
- [ ] **Step 5: Run, expect PASS.**
- [ ] **Step 6: Commit** `M2: payments, idempotency, hold-settle saga`.

### Task 5: Transactional outbox and relay (M3)

**Files:**
- Create: `domain/OutboxEvent`, `repository/OutboxRepository` (`lockUnpublishedBatch` native query with `FOR UPDATE SKIP LOCKED LIMIT`), `application/OutboxWriter`, `PaymentEvent`, `PaymentEventTypes` (`payment.succeeded`, `payment.failed`, `payment.refunded`), `infrastructure/messaging/EventPublisher`, `LoggingEventPublisher`, `OutboxRelay` (`@Scheduled`, `@Transactional`), `config/SchedulingConfig` (`@Profile("!test")`).
- Modify: `PaymentSaga.settle`/`reverse` to write outbox events in the same transaction.
- Test: `application/OutboxWriteIT`, `infrastructure/messaging/OutboxRelayIT`.

**Interfaces:**
- Produces: `OutboxWriter.write(String eventType, PaymentEvent event)`; `EventPublisher.publish(OutboxEvent) : void` (throws on failure so the row stays unpublished); `record PaymentEvent(UUID eventId, UUID paymentId, String merchantId, PaymentStatus status, long amount, String currency, Instant occurredAt)`.

- [ ] **Step 1: Teach** the dual-write problem, why the outbox fixes it, at-least-once vs exactly-once, `SKIP LOCKED` for multiple relay instances, polling vs Debezium CDC.
- [ ] **Step 2: Write failing tests** — successful payment writes exactly one `payment.succeeded` row in the same transaction (and none when the saga rolls back); relay publishes unpublished rows via a recording publisher and stamps `published_at`; a publisher that throws leaves the row unpublished for retry.
- [ ] **Step 3: Run, expect FAIL. Step 4: Implement. Step 5: Run all tests, expect PASS.**
- [ ] **Step 6: Commit** `M3: transactional outbox with scheduled relay`.

### Task 6: Signed webhooks and async capture (M4)

**Files:**
- Create: `domain/WebhookEvent`, `WebhookStatus`, `repository/WebhookEventRepository`, `infrastructure/psp/WebhookSignatureVerifier` (HMAC-SHA256, constant-time compare, secret `psp.webhook.secret`), `application/WebhookService`, `PspWebhookEvent`, `PspWebhookTypes`, `InvalidSignatureException` (-> 401), `api/PspWebhookController`.
- Modify: `PaymentService` to call `authorizePending` when the PSP returns PENDING; `PaymentRepository.findByPspReference`.
- Test: `application/WebhookCaptureIT`, `api/PspWebhookControllerIT`.

**Interfaces:**
- Consumes: `PaymentSaga.settle/reverse/authorizePending`.
- Produces: `POST /v1/webhooks/psp` with header `X-PSP-Signature` (hex HMAC of the raw body) -> 200 / 401; dedupe on `webhook_events.psp_event_id`; state guard (only `AUTHORIZED` payments are acted on).

- [ ] **Step 1: Teach** webhooks, HMAC signing and why the raw body is verified, timing attacks, idempotent consumers, why two guards (event id plus state).
- [ ] **Step 2: Write failing tests** — capture -> SUCCEEDED, payee credited, outbox event; fail -> FAILED, payer refunded; duplicate event captures once; valid signature 200; bad or missing signature 401. **Review Focus:** event for an unknown `pspReference` -> 200, recorded PROCESSED, no exception; replaying it is a no-op.
- [ ] **Step 3: Run, expect FAIL. Step 4: Implement. Step 5: Run, expect PASS.**
- [ ] **Step 6: Commit** `M4: HMAC-signed webhooks and async capture`.

### Task 7: Refunds and reconciliation (M5)

**Files:**
- Create: `V2__refunds.sql` (refunds table + `payments.refunded_amount`; the reference's unused `processed_events` table is intentionally omitted), `domain/Refund`, `RefundStatus`, `repository/RefundRepository`, `application/RefundService`, `RefundRequest`, `RefundResponse`, `RefundResult`, `RefundNotAllowedException` (-> 422), `api/RefundController`, `application/LedgerIntegrityChecker`, `ReconciliationService`, `ReconciliationReport`, `api/ReconciliationController`, `api/AccountController`, `application/AccountQueryService`, `BalanceResponse`, `LedgerPageResponse`, `LedgerEntryResponse`, `IntegrityResponse`, `AccountNotFoundException`.
- Modify: `PaymentSaga` (add `refund`), `LedgerEntryRepository` (`signedNet`, `findDriftedAccounts`), `PaymentRepository` (`findByStatusAndUpdatedAtBefore`).
- Test: `application/RefundServiceIT`, `api/RefundControllerIT`, `application/ReconciliationIT`, `application/StaleHoldExpiryIT`.

**Interfaces:**
- Consumes: `PaymentSaga` (Task 4), `OutboxWriter` (Task 5).
- Produces: `PaymentSaga.refund(UUID refundId, UUID paymentId, long amount)`; `POST /v1/payments/{id}/refunds` (idempotent, 201/422); `ReconciliationService.run() : ReconciliationReport(long ledgerNet, List<UUID> driftedAccounts, int expiredHolds)`; stale `AUTHORIZED` holds older than `reconciliation.authorized-timeout` (30m) are reversed.

- [ ] **Step 1: Teach** reversal-by-new-entries (never edit history), partial refunds, why reconciliation asserts `balance == sum(postings)` and global net zero, detect vs auto-repair.
- [ ] **Step 2: Write failing tests** — full -> REFUNDED, partial -> PARTIALLY_REFUNDED, over-refund 422, same key replays; controller 201/422; `ledgerNet == 0` on a clean ledger and drift detected after tampering with a balance row; back-dated AUTHORIZED hold is expired and payer made whole. **Review Focus (adjacent):** refund on a nonexistent payment id -> 404.
- [ ] **Step 3: Run, expect FAIL. Step 4: Implement. Step 5: Run the full suite, expect PASS.**
- [ ] **Step 6: Commit** `M5: refunds and reconciliation`.

### Task 8: Observability, load test, README (M6)

**Files:**
- Modify: `PaymentService` (`payments_created_total{outcome}` counter), `ReconciliationService` (`ledger_imbalance` gauge), `application.yml` (p95/p99 histograms), `docker-compose.yml` (prometheus v2.54.1, grafana 11.2.0).
- Create: `ops/prometheus.yml`, `ops/grafana/provisioning/datasources/datasource.yml`, `load/payments.js`, `load/seed.sql`, full `README.md` (Mermaid architecture, run/API/observability/load-test/milestones, and a "Design decisions & trade-offs" section in the user's voice), `docs/DECISIONS.md` (the teaching notes from Tasks 1-7, condensed).

**Interfaces:**
- Produces: `/actuator/prometheus` exposing `payments_created_total`, `http_server_requests_seconds` histograms, and `ledger_imbalance` (must read 0).

- [ ] **Step 1: Teach** Micrometer -> Prometheus -> Grafana, why `ledger_imbalance` is the key alarm, load-testing honesty (what the numbers do and do not show).
- [ ] **Step 2: Write failing test** — after a payment and a reconciliation run, `GET /actuator/prometheus` body contains `payments_created_total{outcome="SUCCEEDED"` and `ledger_imbalance 0.0`.
- [ ] **Step 3: Run, expect FAIL. Step 4: Implement. Step 5: Run, expect PASS.**
- [ ] **Step 6: Run the stack and k6** per REF README; paste the user's own measured numbers into the README (never reuse the reference's 73.8 payments/s figures). Capture a Grafana screenshot to `docs/grafana.png`.
- [ ] **Step 7: Commit** `M6: observability, load test, docs`; push.

### Task 9: Deploy to Neon + Render

**Files:**
- Create: `application-cloud.yml` (TLS datasource URL from `DB_*` env vars, no Redis override), `render.yaml` (single web service, `runtime: docker`, `healthCheckPath: /actuator/health`, `plan: free`, env vars `SPRING_PROFILES_ACTIVE=cloud`, `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`, `PSP_WEBHOOK_SECRET` all `sync: false`).
- Modify: `README.md` (live URL, deploy steps).

- [ ] **Step 1: Teach** managed Postgres vs container Postgres, 12-factor config, free-tier cold starts, why secrets are `sync: false`.
- [ ] **Step 2: User creates accounts** — Neon project (note: this creates accounts under the user's own login; the user does it, Claude guides) and Render account connected to GitHub. Claude never receives passwords; the user pastes the five `DB_*` values and a generated `PSP_WEBHOOK_SECRET` directly into the Render dashboard.
- [ ] **Step 3: Commit and push** `application-cloud.yml` and `render.yaml`; create the Render Blueprint from the repo.
- [ ] **Step 4: Verify** `curl https://<service>.onrender.com/actuator/health` -> `{"status":"UP"}`; create two accounts and a payment against the live URL with an `Idempotency-Key`, replay it, and confirm the identical response; confirm `ledger_imbalance` is 0 via `/actuator/prometheus`.
- [ ] **Step 5: Commit** README with live URL; tag `v1.0.0`.

---

## Self-review notes
- Spec coverage: own repo (T1), same functionality (T2-T7), concurrency proofs (T2, T4), teaching (Step 1 of every task), observability and load numbers (T8), deploy (T9), non-goals respected (no Kafka/Redis/MCP).
- Calls Claude made: `com.hardik.payments` package default; drop Redis entirely; omit `processed_events` (V2 becomes refunds); no CI workflow; Docker-only builds via `scripts/test.sh`.
- Types consistent across tasks: `Posting`, `PaymentSaga` method names, `OutboxWriter.write`, `PaymentEvent` fields.
