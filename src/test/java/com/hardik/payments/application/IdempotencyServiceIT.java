package com.hardik.payments.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hardik.payments.domain.IdempotencyStatus;
import com.hardik.payments.support.AbstractIntegrationTest;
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
import org.springframework.dao.DataIntegrityViolationException;

class IdempotencyServiceIT extends AbstractIntegrationTest {

  @Autowired IdempotencyService idempotency;

  private final String merchant = "m-" + UUID.randomUUID();

  @Test
  void openClaimsTheKeyAsInProgress() {
    var record = idempotency.open(merchant, "key-1", "hash-a");

    assertThat(record.getId()).isNotNull();
    assertThat(record.getStatus()).isEqualTo(IdempotencyStatus.IN_PROGRESS);
    assertThat(idempotency.find(merchant, "key-1")).isPresent();
    assertThat(idempotency.find(merchant, "never-used")).isEmpty();
  }

  @Test
  void secondClaimOfTheSameKeyIsRejectedByTheUniqueConstraint() {
    idempotency.open(merchant, "key-2", "hash-a");

    assertThatThrownBy(() -> idempotency.open(merchant, "key-2", "hash-a"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void sameKeyForADifferentMerchantIsIndependent() {
    idempotency.open(merchant, "shared-key", "hash-a");

    assertThat(idempotency.open(merchant + "-other", "shared-key", "hash-a").getId()).isNotNull();
  }

  @Test
  void markCompletedStoresTheOutcome() {
    var record = idempotency.open(merchant, "key-3", "hash-a");
    UUID resourceId = UUID.randomUUID();

    idempotency.markCompleted(record.getId(), resourceId, 201);

    var stored = idempotency.find(merchant, "key-3").orElseThrow();
    assertThat(stored.getStatus()).isEqualTo(IdempotencyStatus.COMPLETED);
    assertThat(stored.getResourceId()).isEqualTo(resourceId);
    assertThat(stored.getResponseCode()).isEqualTo(201);
  }

  @Test
  void releaseLetsAGenuineRetryClaimTheKeyAgain() {
    var record = idempotency.open(merchant, "key-4", "hash-a");

    idempotency.release(record.getId());

    assertThat(idempotency.find(merchant, "key-4")).isEmpty();
    assertThat(idempotency.open(merchant, "key-4", "hash-a").getId()).isNotNull();
  }

  @Test
  void concurrentClaimsOfOneKeyHaveExactlyOneWinner() throws Exception {
    int attempts = 20;
    ExecutorService pool = Executors.newFixedThreadPool(attempts);
    CountDownLatch startGate = new CountDownLatch(1);
    AtomicInteger winners = new AtomicInteger();
    AtomicInteger losers = new AtomicInteger();
    AtomicInteger unexpected = new AtomicInteger();
    List<Future<?>> futures = new ArrayList<>();

    for (int i = 0; i < attempts; i++) {
      futures.add(
          pool.submit(
              () -> {
                try {
                  startGate.await();
                  idempotency.open(merchant, "race-key", "hash-a");
                  winners.incrementAndGet();
                } catch (DataIntegrityViolationException e) {
                  losers.incrementAndGet();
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
    assertThat(winners.get()).as("claims that won").isEqualTo(1);
    assertThat(losers.get()).as("claims rejected as duplicates").isEqualTo(attempts - 1);
  }
}
