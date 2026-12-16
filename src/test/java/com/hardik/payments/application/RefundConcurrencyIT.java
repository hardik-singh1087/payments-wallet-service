package com.hardik.payments.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.hardik.payments.domain.Account;
import com.hardik.payments.repository.RefundRepository;
import com.hardik.payments.support.AbstractIntegrationTest;
import com.hardik.payments.support.TestAccounts;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

/** Competing refunds with different keys must never refund more than the payment amount. */
@Import(TestAccounts.class)
class RefundConcurrencyIT extends AbstractIntegrationTest {

  @Autowired PaymentService payments;
  @Autowired RefundService refunds;
  @Autowired RefundRepository refundRepo;
  @Autowired TestAccounts t;

  @Test
  void tenConcurrentFullRefundsRefundExactlyOnce() throws Exception {
    Account payer = t.wallet("INR", 1_000);
    Account payee = t.wallet("INR", 0);
    UUID paymentId =
        payments
            .create(
                "k-" + UUID.randomUUID(),
                new CreatePaymentRequest("m-rc", payer.getId(), payee.getId(), 100, "INR"))
            .response()
            .id();

    int attempts = 10;
    ExecutorService pool = Executors.newFixedThreadPool(attempts);
    CountDownLatch startGate = new CountDownLatch(1);
    AtomicInteger succeeded = new AtomicInteger();
    AtomicInteger rejected = new AtomicInteger();
    AtomicInteger unexpected = new AtomicInteger();
    List<Future<?>> futures = new ArrayList<>();

    for (int i = 0; i < attempts; i++) {
      futures.add(
          pool.submit(
              () -> {
                try {
                  startGate.await();
                  refunds.refund("k-" + UUID.randomUUID(), paymentId, 100);
                  succeeded.incrementAndGet();
                } catch (RefundNotAllowedException | ObjectOptimisticLockingFailureException e) {
                  rejected.incrementAndGet();
                } catch (Exception e) {
                  unexpected.incrementAndGet();
                }
              }));
    }
    startGate.countDown();
    for (Future<?> f : futures) {
      f.get(60, TimeUnit.SECONDS);
    }
    pool.shutdown();

    assertThat(unexpected.get()).as("unexpected errors").isZero();
    assertThat(succeeded.get()).as("refunds that succeeded").isEqualTo(1);
    assertThat(rejected.get()).isEqualTo(attempts - 1);
    assertThat(refundRepo.countByPaymentId(paymentId)).isEqualTo(1);
    assertThat(t.balanceOf(payer.getId())).as("payer made whole exactly once").isEqualTo(1_000);
    assertThat(t.balanceOf(payee.getId())).isZero();
  }
}
