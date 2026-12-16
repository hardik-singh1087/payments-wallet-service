package com.hardik.payments.infrastructure.psp;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class WebhookSignatureVerifierTest {

  private final WebhookSignatureVerifier verifier = new WebhookSignatureVerifier("test-secret");

  @Test
  void aSignatureProducedWithTheSameSecretIsValid() {
    String body = "{\"pspEventId\":\"e1\"}";

    assertThat(verifier.isValid(body, verifier.sign(body))).isTrue();
  }

  @Test
  void aTamperedBodyIsRejected() {
    String signature = verifier.sign("{\"amount\":100}");

    assertThat(verifier.isValid("{\"amount\":999}", signature)).isFalse();
  }

  @Test
  void aSignatureFromADifferentSecretIsRejected() {
    String body = "{\"pspEventId\":\"e1\"}";
    String forged = new WebhookSignatureVerifier("other-secret").sign(body);

    assertThat(verifier.isValid(body, forged)).isFalse();
  }

  @Test
  void missingBodyOrSignatureIsRejected() {
    assertThat(verifier.isValid(null, "abc")).isFalse();
    assertThat(verifier.isValid("{}", null)).isFalse();
  }

  @Test
  void signatureIsHexSha256Hmac() {
    // 64 hex chars = 32 bytes = HMAC-SHA256 output
    assertThat(verifier.sign("x")).matches("[0-9a-f]{64}");
  }
}
