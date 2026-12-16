package com.hardik.payments.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hardik.payments.domain.Account;
import com.hardik.payments.domain.PaymentStatus;
import com.hardik.payments.infrastructure.psp.AuthorizationResult;
import com.hardik.payments.infrastructure.psp.PaymentProvider;
import com.hardik.payments.repository.PaymentRepository;
import com.hardik.payments.support.AbstractIntegrationTest;
import com.hardik.payments.support.TestAccounts;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

/** Holds whose capture webhook never arrives are expired and the payer is made whole. */
@Import({StaleHoldExpiryIT.PendingPspConfig.class, TestAccounts.class})
class StaleHoldExpiryIT extends AbstractIntegrationTest {

  @Autowired PaymentService payments;
  @Autowired PaymentSaga saga;
  @Autowired ReconciliationService reconciliation;
  @Autowired PaymentRepository paymentRepo;
  @Autowired JdbcTemplate jdbc;
  @Autowired TestAccounts t;

  @TestConfiguration
  static class PendingPspConfig {
    @Bean
    @Primary
    PaymentProvider pendingPsp() {
      return payment -> AuthorizationResult.pending("psp_" + UUID.randomUUID());
    }
  }

  @Test
  void aStaleAuthorizedHoldIsExpiredAndThePayerIsMadeWhole() {
    Account payer = t.wallet("INR", 100);
    Account payee = t.wallet("INR", 0);
    UUID paymentId = authorizedPayment(payer, payee, 40);
    assertThat(t.balanceOf(payer.getId())).isEqualTo(60); // 40 is held
    backdate(paymentId, 120);

    ReconciliationReport report = reconciliation.reconcile();

    assertThat(report.expiredHolds()).isGreaterThanOrEqualTo(1);
    assertThat(paymentRepo.findById(paymentId).orElseThrow().getStatus())
        .isEqualTo(PaymentStatus.FAILED);
    assertThat(t.balanceOf(payer.getId())).isEqualTo(100);
    assertThat(t.balanceOf(payee.getId())).isZero();
  }

  @Test
  void aRecentAuthorizedHoldIsLeftAlone() {
    Account payer = t.wallet("INR", 100);
    Account payee = t.wallet("INR", 0);
    UUID paymentId = authorizedPayment(payer, payee, 40);

    reconciliation.reconcile();

    assertThat(paymentRepo.findById(paymentId).orElseThrow().getStatus())
        .isEqualTo(PaymentStatus.AUTHORIZED);
    assertThat(t.balanceOf(payer.getId())).isEqualTo(60);
  }

  @Test
  void aPaymentThatAlreadySettledCannotBeSettledOrReversedAgain() {
    Account payer = t.wallet("INR", 100);
    Account payee = t.wallet("INR", 0);
    UUID paymentId = authorizedPayment(payer, payee, 40);
    saga.settle(paymentId, "psp_ref"); // the webhook got there first

    assertThatThrownBy(() -> saga.reverse(paymentId)).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> saga.settle(paymentId, "psp_ref"))
        .isInstanceOf(IllegalStateException.class);

    assertThat(t.balanceOf(payee.getId())).isEqualTo(40); // paid once
    assertThat(t.balanceOf(payer.getId())).isEqualTo(60); // not refunded on top
  }

  private UUID authorizedPayment(Account payer, Account payee, long amount) {
    return payments
        .create(
            "k-" + UUID.randomUUID(),
            new CreatePaymentRequest("m-stale", payer.getId(), payee.getId(), amount, "INR"))
        .response()
        .id();
  }

  private void backdate(UUID paymentId, int minutes) {
    jdbc.update(
        "update payments set updated_at = now() - make_interval(mins => ?) where id = ?",
        minutes,
        paymentId);
  }
}
