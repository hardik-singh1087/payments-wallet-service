package com.hardik.payments.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hardik.payments.infrastructure.psp.WebhookSignatureVerifier;
import com.hardik.payments.support.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
class PspWebhookControllerIT extends AbstractIntegrationTest {

  @Autowired MockMvc mvc;
  @Autowired WebhookSignatureVerifier verifier;

  @Test
  void validSignatureReturns200EvenForAnUnknownPayment() throws Exception {
    String body = webhookBody(UUID.randomUUID().toString(), "unknown-ref");

    mvc.perform(
            post("/v1/webhooks/psp")
                .header("X-PSP-Signature", verifier.sign(body))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isOk());
  }

  @Test
  void invalidSignatureReturns401() throws Exception {
    mvc.perform(
            post("/v1/webhooks/psp")
                .header("X-PSP-Signature", "deadbeef")
                .contentType(MediaType.APPLICATION_JSON)
                .content(webhookBody("evt-bad", "ref")))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void missingSignatureReturns401() throws Exception {
    mvc.perform(
            post("/v1/webhooks/psp")
                .contentType(MediaType.APPLICATION_JSON)
                .content(webhookBody("evt-missing", "ref")))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void aValidlySignedButMalformedBodyIs400NotAServerError() throws Exception {
    String garbage = "{ not valid json";

    mvc.perform(
            post("/v1/webhooks/psp")
                .header("X-PSP-Signature", verifier.sign(garbage))
                .contentType(MediaType.APPLICATION_JSON)
                .content(garbage))
        .andExpect(status().isBadRequest());
  }

  @Test
  void aValidlySignedBodyWithoutAnEventIdIs400() throws Exception {
    String empty = "{}";

    mvc.perform(
            post("/v1/webhooks/psp")
                .header("X-PSP-Signature", verifier.sign(empty))
                .contentType(MediaType.APPLICATION_JSON)
                .content(empty))
        .andExpect(status().isBadRequest());
  }

  private static String webhookBody(String eventId, String reference) {
    return "{\"pspEventId\":\"%s\",\"pspReference\":\"%s\",\"type\":\"payment.captured\"}"
        .formatted(eventId, reference);
  }
}
