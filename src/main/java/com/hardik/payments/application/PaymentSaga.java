package com.hardik.payments.application;

import com.hardik.payments.domain.Account;
import com.hardik.payments.domain.AccountType;
import com.hardik.payments.domain.Direction;
import com.hardik.payments.domain.LedgerService;
import com.hardik.payments.domain.LedgerService.Posting;
import com.hardik.payments.domain.Payment;
import com.hardik.payments.domain.PaymentStatus;
import com.hardik.payments.domain.TransactionType;
import com.hardik.payments.repository.AccountRepository;
import com.hardik.payments.repository.PaymentRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The hold -> settle/reverse saga. Each phase is its own transaction so the PSP call sits between a
 * committed hold and the settle/reverse, never holding a DB lock across the provider call.
 */
@Service
public class PaymentSaga {

  private final PaymentRepository payments;
  private final AccountRepository accounts;
  private final LedgerService ledger;

  public PaymentSaga(
      PaymentRepository payments, AccountRepository accounts, LedgerService ledger) {
    this.payments = payments;
    this.accounts = accounts;
    this.ledger = ledger;
  }

  /** Tx1: persist the payment (PROCESSING) and move payer -> suspense. */
  @Transactional
  public Payment hold(UUID paymentId, CreatePaymentRequest request) {
    Payment payment = new Payment();
    payment.setId(paymentId);
    payment.setMerchantId(request.merchantId());
    payment.setPayerAccount(request.payerAccountId());
    payment.setPayeeAccount(request.payeeAccountId());
    payment.setAmount(request.amount());
    payment.setCurrency(request.currency());
    payment.setStatus(PaymentStatus.PROCESSING);
    payment.setCreatedAt(Instant.now());
    payment.setUpdatedAt(Instant.now());
    payments.save(payment);

    ledger.post(
        TransactionType.PAYMENT,
        paymentId,
        List.of(
            new Posting(request.payerAccountId(), Direction.DEBIT, request.amount()),
            new Posting(suspenseAccountId(), Direction.CREDIT, request.amount())));
    return payment;
  }

  /** Tx2 (approved): move suspense -> payee and mark the payment succeeded. */
  @Transactional
  public void settle(UUID paymentId, String pspReference) {
    Payment payment = payments.findById(paymentId).orElseThrow();
    ledger.post(
        TransactionType.PAYMENT,
        paymentId,
        List.of(
            new Posting(suspenseAccountId(), Direction.DEBIT, payment.getAmount()),
            new Posting(payment.getPayeeAccount(), Direction.CREDIT, payment.getAmount())));
    payment.setStatus(PaymentStatus.SUCCEEDED);
    payment.setPspReference(pspReference);
    payment.setUpdatedAt(Instant.now());
  }

  /** Tx2 (declined): return suspense -> payer and mark the payment failed. */
  @Transactional
  public void reverse(UUID paymentId) {
    Payment payment = payments.findById(paymentId).orElseThrow();
    ledger.post(
        TransactionType.REVERSAL,
        paymentId,
        List.of(
            new Posting(suspenseAccountId(), Direction.DEBIT, payment.getAmount()),
            new Posting(payment.getPayerAccount(), Direction.CREDIT, payment.getAmount())));
    payment.setStatus(PaymentStatus.FAILED);
    payment.setUpdatedAt(Instant.now());
  }

  /** PSP authorized but capture is asynchronous: mark the held payment AUTHORIZED. */
  @Transactional
  public void authorizePending(UUID paymentId, String pspReference) {
    Payment payment = payments.findById(paymentId).orElseThrow();
    payment.setStatus(PaymentStatus.AUTHORIZED);
    payment.setPspReference(pspReference);
    payment.setUpdatedAt(Instant.now());
  }

  private UUID suspenseAccountId() {
    Account suspense =
        accounts
            .findFirstByType(AccountType.PSP_SUSPENSE)
            .orElseThrow(() -> new IllegalStateException("no PSP_SUSPENSE account configured"));
    return suspense.getId();
  }
}
