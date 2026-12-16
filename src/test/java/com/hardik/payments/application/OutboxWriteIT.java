package com.hardik.payments.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hardik.payments.domain.AccountType;
import com.hardik.payments.domain.InsufficientFundsException;
import com.hardik.payments.domain.OutboxEvent;
import com.hardik.payments.domain.OwnerType;
import com.hardik.payments.repository.AccountBalanceRepository;
import com.hardik.payments.repository.OutboxRepository;
import com.hardik.payments.support.AbstractIntegrationTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The outbox row is written atomically with the payment state change, or not at all. */
class OutboxWriteIT extends AbstractIntegrationTest {

  @Autowired PaymentService payments;
  @Autowired AccountService accounts;
  @Autowired AccountBalanceRepository balances;
  @Autowired OutboxRepository outbox;

  @Test
  void successfulPaymentWritesExactlyOneUnpublishedSucceededEvent() {
    UUID payer = wallet(OwnerType.USER, AccountType.USER_WALLET);
    UUID payee = wallet(OwnerType.MERCHANT, AccountType.MERCHANT_PAYABLE);
    fund(payer, 100);

    UUID paymentId =
        payments
            .create(
                UUID.randomUUID().toString(),
                new CreatePaymentRequest("m1", payer, payee, 30, "INR"))
            .response()
            .id();

    List<OutboxEvent> events = eventsFor(paymentId);
    assertThat(events).hasSize(1);
    OutboxEvent event = events.get(0);
    assertThat(event.getEventType()).isEqualTo(PaymentEventTypes.SUCCEEDED);
    assertThat(event.getPublishedAt()).isNull();
    assertThat(event.getPayload()).contains(paymentId.toString());
  }

  @Test
  void aPaymentThatRollsBackLeavesNoOutboxRow() {
    UUID payer = wallet(OwnerType.USER, AccountType.USER_WALLET);
    UUID payee = wallet(OwnerType.MERCHANT, AccountType.MERCHANT_PAYABLE);
    fund(payer, 10);
    long before = outbox.count();

    assertThatThrownBy(
            () ->
                payments.create(
                    UUID.randomUUID().toString(),
                    new CreatePaymentRequest("m1", payer, payee, 500, "INR")))
        .isInstanceOf(InsufficientFundsException.class);

    assertThat(outbox.count()).isEqualTo(before);
  }

  private List<OutboxEvent> eventsFor(UUID paymentId) {
    return outbox.findAll().stream().filter(e -> e.getAggregateId().equals(paymentId)).toList();
  }

  private UUID wallet(OwnerType owner, AccountType type) {
    return accounts.createAccount(owner, "o-" + UUID.randomUUID(), type, "INR").getId();
  }

  private void fund(UUID accountId, long amount) {
    var balance = balances.findById(accountId).orElseThrow();
    balance.setBalance(amount);
    balances.saveAndFlush(balance);
  }
}
