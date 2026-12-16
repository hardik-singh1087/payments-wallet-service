# Engineering decisions

1. **Double-entry ledger over a mutable balance column.** History is append-only and auditable; imbalance is detectable. Cost: more writes per payment.
2. **Deferred constraint trigger for balance.** The database itself refuses an unbalanced transaction at COMMIT, even if application code is buggy.
3. **Pessimistic row locks in ascending account order.** Prevents overspending and deadlocks. Cost: contention on hot accounts.
4. **Idempotency via a unique constraint, not check-then-insert.** The database arbitrates races. Same key with a different body returns 422; in-flight duplicates return 409.
5. **Saga, no `@Transactional` around the PSP call.** Short transactions only; the hold is committed before calling out, and reversed on decline.
6. **Transactional outbox.** Avoids the dual-write problem. Consumers must be idempotent (at-least-once).
7. **Webhook security.** HMAC over the raw body, constant-time comparison, dedupe on event id, and only AUTHORIZED payments are acted on.
8. **State guard on settle/reverse.** Reconciliation and a late webhook can race; only PROCESSING/AUTHORIZED payments move money.
9. **Refund locking.** The payment row is locked so concurrent refunds cannot exceed the amount.
10. **Counter named `payments.processed`.** Prometheus reserves the `_created` suffix and silently renames such counters.
11. **Known limitation.** A webhook arriving before the AUTHORIZED state commits is ignored; the stale-hold expiry returns the money. Cannot occur with the synchronous mock PSP.
