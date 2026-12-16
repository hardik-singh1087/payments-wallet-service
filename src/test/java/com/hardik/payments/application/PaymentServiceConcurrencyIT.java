package com.hardik.payments.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.hardik.payments.domain.Account;
import com.hardik.payments.domain.AccountType;
import com.hardik.payments.domain.OwnerType;
import com.hardik.payments.repository.AccountBalanceRepository;
import com.hardik.payments.repository.PaymentRepository;
import com.hardik.payments.support.AbstractIntegrationTest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The exactly-once proof: 50 concurrent requests carrying the same Idempotency-Key must produce
 * exactly ONE payment and ONE debit of the payer, however the duplicates are answered.
 */
class PaymentServiceConcurrencyIT extends AbstractIntegrationTest {

  @Autowired PaymentService payments;
  @Autowired AccountService accounts;
  @Autowired AccountBalanceRepository balances;
  @Autowired PaymentRepository paymentRepo;

  @Test
  void fiftyIdenticalConcurrentRequestsCreateExactlyOnePayment() throws Exception {
    Account payer = wallet(1_000);
    Account payee = wallet(0);
    CreatePaymentRequest request =
        new CreatePaymentRequest("m-conc", payer.getId(), payee.getId(), 100, "INR");
    String key = "k-" + UUID.randomUUID();

    int attempts = 50;
    ExecutorService pool = Executors.newFixedThreadPool(attempts);
    CountDownLatch startGate = new CountDownLatch(1);
    AtomicInteger accepted = new AtomicInteger();
    AtomicInteger conflicts = new AtomicInteger();
    AtomicInteger unexpected = new AtomicInteger();
    Set<UUID> paymentIds = ConcurrentHashMap.newKeySet();
    List<Future<?>> futures = new ArrayList<>();

    for (int i = 0; i < attempts; i++) {
      futures.add(
          pool.submit(
              () -> {
                try {
                  startGate.await();
                  PaymentResult result = payments.create(key, request);
                  paymentIds.add(result.response().id());
                  accepted.incrementAndGet();
                } catch (IdempotencyConflictException e) {
                  conflicts.incrementAndGet();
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
    assertThat(accepted.get()).as("requests answered with a payment").isGreaterThanOrEqualTo(1);
    assertThat(accepted.get() + conflicts.get()).isEqualTo(attempts);
    assertThat(new HashSet<>(paymentIds)).as("distinct payment ids returned").hasSize(1);
    assertThat(paymentRepo.countByPayerAccount(payer.getId())).as("payments created").isEqualTo(1);
    assertThat(balanceOf(payer)).as("payer debited exactly once").isEqualTo(900);
    assertThat(balanceOf(payee)).isEqualTo(100);
  }

  private Account wallet(long openingBalance) {
    Account account =
        accounts.createAccount(
            OwnerType.USER, "u-" + UUID.randomUUID(), AccountType.USER_WALLET, "INR");
    var balance = balances.findById(account.getId()).orElseThrow();
    balance.setBalance(openingBalance);
    balances.saveAndFlush(balance);
    return account;
  }

  private long balanceOf(Account account) {
    return balances.findById(account.getId()).orElseThrow().getBalance();
  }
}
