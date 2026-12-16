package com.hardik.payments.application;

import com.hardik.payments.domain.Account;
import com.hardik.payments.domain.IdempotencyRecord;
import com.hardik.payments.domain.IdempotencyStatus;
import com.hardik.payments.domain.Payment;
import com.hardik.payments.infrastructure.psp.AuthorizationResult;
import com.hardik.payments.infrastructure.psp.PaymentProvider;
import com.hardik.payments.repository.AccountRepository;
import com.hardik.payments.repository.PaymentRepository;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Orchestrates payment creation: validation, idempotency claim/replay, then the hold -> PSP ->
 * settle/reverse saga. Deliberately not {@code @Transactional}: it coordinates several short
 * transactions (claim, hold, settle/reverse, finalize) with the PSP call sitting between committed
 * phases.
 */
@Service
public class PaymentService {

  private static final int CREATED = 201;

  private final IdempotencyService idempotency;
  private final PaymentSaga saga;
  private final PaymentProvider psp;
  private final PaymentRepository payments;
  private final AccountRepository accounts;
  private final MeterRegistry metrics;

  public PaymentService(
      IdempotencyService idempotency,
      PaymentSaga saga,
      PaymentProvider psp,
      PaymentRepository payments,
      AccountRepository accounts,
      MeterRegistry metrics) {
    this.idempotency = idempotency;
    this.saga = saga;
    this.psp = psp;
    this.payments = payments;
    this.accounts = accounts;
    this.metrics = metrics;
  }

  public PaymentResult create(String idempotencyKey, CreatePaymentRequest request) {
    // Business-rule checks come first so a bad request never claims a key or touches money.
    validate(request);

    String requestHash = RequestHasher.sha256(canonicalize(request));

    var alreadySeen = idempotency.find(request.merchantId(), idempotencyKey);
    if (alreadySeen.isPresent()) {
      return replayOrReject(alreadySeen.get(), idempotencyKey, requestHash);
    }

    IdempotencyRecord claim;
    try {
      claim = idempotency.open(request.merchantId(), idempotencyKey, requestHash);
    } catch (DataIntegrityViolationException raced) {
      // Lost the race: another request claimed the key between our find and open.
      IdempotencyRecord winner =
          idempotency
              .find(request.merchantId(), idempotencyKey)
              .orElseThrow(
                  () -> new IllegalStateException("idempotency record vanished after conflict"));
      return replayOrReject(winner, idempotencyKey, requestHash);
    }

    UUID paymentId = UUID.randomUUID();
    boolean held = false;
    try {
      Payment payment = saga.hold(paymentId, request);
      held = true;
      AuthorizationResult authorization = psp.authorize(payment);
      switch (authorization.outcome()) {
        case CAPTURED -> saga.settle(paymentId, authorization.reference());
        case PENDING -> saga.authorizePending(paymentId, authorization.reference());
        case DECLINED -> saga.reverse(paymentId);
      }
    } catch (RuntimeException failure) {
      if (held) {
        releaseHoldQuietly(paymentId, failure);
      }
      // Release the claim so a genuine retry can re-attempt.
      idempotency.release(claim.getId());
      throw failure;
    }

    idempotency.markCompleted(claim.getId(), paymentId, CREATED);
    Payment finalState = load(paymentId);
    // Counted only for newly created payments, never for idempotent replays.
    metrics.counter("payments.processed", "outcome", finalState.getStatus().name()).increment();
    return new PaymentResult(toResponse(finalState), CREATED, false);
  }

  /**
   * The PSP call (or settle) failed after the hold committed: return the money to the payer so it
   * is not stranded in suspense. The saga's state guard makes this a no-op if the payment already
   * left PROCESSING/AUTHORIZED.
   */
  private void releaseHoldQuietly(UUID paymentId, RuntimeException cause) {
    try {
      saga.reverse(paymentId);
    } catch (RuntimeException reverseFailure) {
      cause.addSuppressed(reverseFailure);
    }
  }

  public PaymentResponse get(UUID paymentId) {
    return toResponse(load(paymentId));
  }

  private void validate(CreatePaymentRequest request) {
    Account payer =
        accounts
            .findById(request.payerAccountId())
            .orElseThrow(() -> new AccountNotFoundException(request.payerAccountId()));
    Account payee =
        accounts
            .findById(request.payeeAccountId())
            .orElseThrow(() -> new AccountNotFoundException(request.payeeAccountId()));

    if (payer.getId().equals(payee.getId())) {
      throw new InvalidPaymentRequestException("payer and payee must be different accounts");
    }
    if (!request.currency().equals(payer.getCurrency())
        || !request.currency().equals(payee.getCurrency())) {
      throw new InvalidPaymentRequestException(
          "currency %s does not match the payer (%s) and payee (%s) accounts"
              .formatted(request.currency(), payer.getCurrency(), payee.getCurrency()));
    }
  }

  private PaymentResult replayOrReject(IdempotencyRecord record, String key, String requestHash) {
    if (!record.getRequestHash().equals(requestHash)) {
      throw new IdempotencyMismatchException(key);
    }
    if (record.getStatus() == IdempotencyStatus.IN_PROGRESS) {
      throw new IdempotencyConflictException(key);
    }
    return new PaymentResult(
        toResponse(load(record.getResourceId())), record.getResponseCode(), true);
  }

  private Payment load(UUID paymentId) {
    return payments.findById(paymentId).orElseThrow(() -> new PaymentNotFoundException(paymentId));
  }

  private static String canonicalize(CreatePaymentRequest r) {
    return String.join(
        "|",
        r.merchantId(),
        String.valueOf(r.payerAccountId()),
        String.valueOf(r.payeeAccountId()),
        String.valueOf(r.amount()),
        r.currency());
  }

  private static PaymentResponse toResponse(Payment p) {
    return new PaymentResponse(
        p.getId(), p.getStatus(), p.getAmount(), p.getCurrency(), p.getCreatedAt());
  }
}
