package com.hardik.payments.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hardik.payments.domain.Account;
import com.hardik.payments.domain.PaymentStatus;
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

/** If the PSP call blows up after the hold committed, the payer must get the money back. */
@Import({PspFailureIT.ThrowingPspConfig.class, TestAccounts.class})
class PspFailureIT extends AbstractIntegrationTest {

  @Autowired PaymentService payments;
  @Autowired PaymentRepository paymentRepo;
  @Autowired TestAccounts t;

  @TestConfiguration
  static class ThrowingPspConfig {
    @Bean
    @Primary
    PaymentProvider throwingPsp() {
      return payment -> {
        throw new IllegalStateException("psp timeout");
      };
    }
  }

  @Test
  void aPspCrashReleasesTheHoldAndFailsThePayment() {
    Account payer = t.wallet("INR", 100);
    Account payee = t.wallet("INR", 0);

    assertThatThrownBy(
            () ->
                payments.create(
                    "k-" + UUID.randomUUID(),
                    new CreatePaymentRequest("m-psp", payer.getId(), payee.getId(), 40, "INR")))
        .isInstanceOf(IllegalStateException.class);

    assertThat(t.balanceOf(payer.getId())).as("payer made whole").isEqualTo(100);
    assertThat(t.balanceOf(payee.getId())).isZero();
    assertThat(paymentRepo.findAll())
        .filteredOn(p -> p.getPayerAccount().equals(payer.getId()))
        .singleElement()
        .satisfies(p -> assertThat(p.getStatus()).isEqualTo(PaymentStatus.FAILED));
  }
}
