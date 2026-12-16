package com.hardik.payments.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hardik.payments.domain.AccountType;
import com.hardik.payments.domain.OwnerType;
import com.hardik.payments.domain.PaymentStatus;
import com.hardik.payments.infrastructure.psp.AuthorizationResult;
import com.hardik.payments.infrastructure.psp.PaymentProvider;
import com.hardik.payments.infrastructure.psp.WebhookSignatureVerifier;
import com.hardik.payments.repository.AccountBalanceRepository;
import com.hardik.payments.repository.OutboxRepository;
import com.hardik.payments.repository.PaymentRepository;
import com.hardik.payments.repository.WebhookEventRepository;
import com.hardik.payments.support.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/** Async capture: a PENDING authorization is settled (or failed) by a signed, idempotent webhook. */
@Import(WebhookCaptureIT.PendingPspConfig.class)
class WebhookCaptureIT extends AbstractIntegrationTest {

  @Autowired PaymentService payments;
  @Autowired WebhookService webhooks;
  @Autowired AccountService accounts;
  @Autowired AccountBalanceRepository balances;
  @Autowired PaymentRepository paymentRepo;
  @Autowired OutboxRepository outbox;
  @Autowired WebhookEventRepository webhookEvents;
  @Autowired WebhookSignatureVerifier verifier;
  @Autowired ObjectMapper json;

  /** A PSP that always answers "authorized, capture will be confirmed later". */
  @TestConfiguration
  static class PendingPspConfig {
    @Bean
    @Primary
    PaymentProvider pendingPsp() {
      return payment -> AuthorizationResult.pending("psp_" + UUID.randomUUID());
    }
  }

  @Test
  void capturedWebhookSettlesAnAuthorizedPayment() throws Exception {
    Ctx ctx = authorizedPayment(30);
    assertThat(paymentRepo.findById(ctx.paymentId()).orElseThrow().getStatus())
        .isEqualTo(PaymentStatus.AUTHORIZED);
    assertThat(balanceOf(ctx.payee())).isZero();

    deliver(UUID.randomUUID().toString(), ctx.reference(), PspWebhookTypes.PAYMENT_CAPTURED);

    assertThat(paymentRepo.findById(ctx.paymentId()).orElseThrow().getStatus())
        .isEqualTo(PaymentStatus.SUCCEEDED);
    assertThat(balanceOf(ctx.payee())).isEqualTo(30);
    assertThat(
            outbox.findAll().stream()
                .anyMatch(
                    e ->
                        e.getAggregateId().equals(ctx.paymentId())
                            && e.getEventType().equals(PaymentEventTypes.SUCCEEDED)))
        .isTrue();
  }

  @Test
  void failedWebhookReversesAnAuthorizedPaymentAndRefundsThePayer() throws Exception {
    Ctx ctx = authorizedPayment(40);

    deliver(UUID.randomUUID().toString(), ctx.reference(), PspWebhookTypes.PAYMENT_FAILED);

    assertThat(paymentRepo.findById(ctx.paymentId()).orElseThrow().getStatus())
        .isEqualTo(PaymentStatus.FAILED);
    assertThat(balanceOf(ctx.payer())).isEqualTo(100);
  }

  @Test
  void aDuplicateWebhookCapturesOnlyOnce() throws Exception {
    Ctx ctx = authorizedPayment(30);
    String eventId = "evt-" + UUID.randomUUID();

    deliver(eventId, ctx.reference(), PspWebhookTypes.PAYMENT_CAPTURED);
    deliver(eventId, ctx.reference(), PspWebhookTypes.PAYMENT_CAPTURED); // redelivery

    assertThat(paymentRepo.findById(ctx.paymentId()).orElseThrow().getStatus())
        .isEqualTo(PaymentStatus.SUCCEEDED);
    assertThat(balanceOf(ctx.payee())).isEqualTo(30); // credited once, not 60
    assertThat(webhookEvents.existsById(eventId)).isTrue();
  }

  @Test
  void aWebhookForAnUnknownPaymentIsAcknowledgedAndReplayIsANoOp() throws Exception {
    String eventId = "evt-" + UUID.randomUUID();

    deliver(eventId, "psp_does_not_exist", PspWebhookTypes.PAYMENT_CAPTURED);
    deliver(eventId, "psp_does_not_exist", PspWebhookTypes.PAYMENT_CAPTURED);

    assertThat(webhookEvents.existsById(eventId)).isTrue();
  }

  @Test
  void aCaptureForAnAlreadySettledPaymentChangesNothing() throws Exception {
    Ctx ctx = authorizedPayment(30);
    deliver("evt-" + UUID.randomUUID(), ctx.reference(), PspWebhookTypes.PAYMENT_CAPTURED);

    // A different event id for the same payment: the state guard must stop a second settle.
    deliver("evt-" + UUID.randomUUID(), ctx.reference(), PspWebhookTypes.PAYMENT_CAPTURED);

    assertThat(balanceOf(ctx.payee())).isEqualTo(30);
  }

  @Test
  void aSignedButUnparseableBodyIsRejectedAsInvalidPayload() {
    String garbage = "this is not json";

    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> webhooks.handle(garbage, verifier.sign(garbage)))
        .isInstanceOf(InvalidWebhookPayloadException.class);
  }

  // --- helpers -------------------------------------------------------------------------------

  private record Ctx(UUID paymentId, UUID payer, UUID payee, String reference) {}

  private Ctx authorizedPayment(long amount) {
    UUID payer =
        accounts
            .createAccount(
                OwnerType.USER, "payer-" + UUID.randomUUID(), AccountType.USER_WALLET, "INR")
            .getId();
    UUID payee =
        accounts
            .createAccount(
                OwnerType.MERCHANT,
                "payee-" + UUID.randomUUID(),
                AccountType.MERCHANT_PAYABLE,
                "INR")
            .getId();
    fund(payer, 100);
    UUID paymentId =
        payments
            .create(
                UUID.randomUUID().toString(),
                new CreatePaymentRequest("m1", payer, payee, amount, "INR"))
            .response()
            .id();
    String reference = paymentRepo.findById(paymentId).orElseThrow().getPspReference();
    return new Ctx(paymentId, payer, payee, reference);
  }

  private void deliver(String eventId, String reference, String type) throws Exception {
    String body = json.writeValueAsString(new PspWebhookEvent(eventId, reference, type));
    webhooks.handle(body, verifier.sign(body));
  }

  private void fund(UUID accountId, long amount) {
    var balance = balances.findById(accountId).orElseThrow();
    balance.setBalance(amount);
    balances.saveAndFlush(balance);
  }

  private long balanceOf(UUID accountId) {
    return balances.findById(accountId).orElseThrow().getBalance();
  }
}
