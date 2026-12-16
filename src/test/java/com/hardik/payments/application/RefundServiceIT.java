package com.hardik.payments.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hardik.payments.domain.Account;
import com.hardik.payments.domain.PaymentStatus;
import com.hardik.payments.repository.PaymentRepository;
import com.hardik.payments.repository.RefundRepository;
import com.hardik.payments.support.AbstractIntegrationTest;
import com.hardik.payments.support.TestAccounts;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

@Import(TestAccounts.class)
class RefundServiceIT extends AbstractIntegrationTest {

  @Autowired PaymentService payments;
  @Autowired RefundService refunds;
  @Autowired PaymentRepository paymentRepo;
  @Autowired RefundRepository refundRepo;
  @Autowired TestAccounts t;

  @Test
  void aFullRefundRestoresBothBalancesAndMarksTheRefundedStatus() {
    Account payer = t.wallet("INR", 1_000);
    Account payee = t.wallet("INR", 0);
    UUID paymentId = pay(payer, payee, 300);

    RefundResult result = refunds.refund(key(), paymentId, 300);

    assertThat(result.statusCode()).isEqualTo(201);
    assertThat(statusOf(paymentId)).isEqualTo(PaymentStatus.REFUNDED);
    assertThat(t.balanceOf(payer.getId())).isEqualTo(1_000);
    assertThat(t.balanceOf(payee.getId())).isZero();
  }

  @Test
  void partialRefundsAccumulateUntilThePaymentIsFullyRefunded() {
    Account payer = t.wallet("INR", 1_000);
    Account payee = t.wallet("INR", 0);
    UUID paymentId = pay(payer, payee, 300);

    refunds.refund(key(), paymentId, 100);
    assertThat(statusOf(paymentId)).isEqualTo(PaymentStatus.PARTIALLY_REFUNDED);
    assertThat(t.balanceOf(payee.getId())).isEqualTo(200);

    refunds.refund(key(), paymentId, 200);
    assertThat(statusOf(paymentId)).isEqualTo(PaymentStatus.REFUNDED);
    assertThat(t.balanceOf(payer.getId())).isEqualTo(1_000);
    assertThat(refundRepo.countByPaymentId(paymentId)).isEqualTo(2);
  }

  @Test
  void refundingMoreThanRemainsIsRejectedAndChangesNothing() {
    Account payer = t.wallet("INR", 1_000);
    Account payee = t.wallet("INR", 0);
    UUID paymentId = pay(payer, payee, 300);
    refunds.refund(key(), paymentId, 250);

    assertThatThrownBy(() -> refunds.refund(key(), paymentId, 51))
        .isInstanceOf(RefundNotAllowedException.class);

    assertThat(t.balanceOf(payee.getId())).isEqualTo(50); // received 300, refunded 250
    assertThat(t.balanceOf(payer.getId())).isEqualTo(950);
    assertThat(refundRepo.countByPaymentId(paymentId)).isEqualTo(1);
  }

  @Test
  void theSameKeyReplaysInsteadOfRefundingTwice() {
    Account payer = t.wallet("INR", 1_000);
    Account payee = t.wallet("INR", 0);
    UUID paymentId = pay(payer, payee, 300);
    String key = key();

    RefundResult first = refunds.refund(key, paymentId, 100);
    RefundResult second = refunds.refund(key, paymentId, 100);

    assertThat(second.replayed()).isTrue();
    assertThat(second.response().id()).isEqualTo(first.response().id());
    assertThat(t.balanceOf(payee.getId())).isEqualTo(200); // refunded once, not twice
    assertThat(refundRepo.countByPaymentId(paymentId)).isEqualTo(1);
  }

  @Test
  void reusingARefundKeyWithADifferentAmountIsRejected() {
    Account payer = t.wallet("INR", 1_000);
    Account payee = t.wallet("INR", 0);
    UUID paymentId = pay(payer, payee, 300);
    String key = key();
    refunds.refund(key, paymentId, 100);

    assertThatThrownBy(() -> refunds.refund(key, paymentId, 101))
        .isInstanceOf(IdempotencyMismatchException.class);
  }

  @Test
  void aPaymentThatNeverSucceededCannotBeRefunded() {
    Account payer = t.wallet("INR", 1_000);
    Account payee = t.wallet("INR", 0);
    UUID paymentId = pay(payer, payee, 300);
    var payment = paymentRepo.findById(paymentId).orElseThrow();
    payment.setStatus(PaymentStatus.FAILED);
    paymentRepo.saveAndFlush(payment);

    assertThatThrownBy(() -> refunds.refund(key(), paymentId, 10))
        .isInstanceOf(RefundNotAllowedException.class);
  }

  @Test
  void refundingAnUnknownPaymentIsNotFound() {
    assertThatThrownBy(() -> refunds.refund(key(), UUID.randomUUID(), 10))
        .isInstanceOf(PaymentNotFoundException.class);
  }

  private UUID pay(Account payer, Account payee, long amount) {
    return payments
        .create(key(), new CreatePaymentRequest("m-refund", payer.getId(), payee.getId(), amount, "INR"))
        .response()
        .id();
  }

  private PaymentStatus statusOf(UUID paymentId) {
    return paymentRepo.findById(paymentId).orElseThrow().getStatus();
  }

  private static String key() {
    return "k-" + UUID.randomUUID();
  }
}
