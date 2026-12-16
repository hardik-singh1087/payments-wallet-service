package com.hardik.payments.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hardik.payments.application.CreatePaymentRequest;
import com.hardik.payments.application.PaymentService;
import com.hardik.payments.domain.Account;
import com.hardik.payments.support.AbstractIntegrationTest;
import com.hardik.payments.support.TestAccounts;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
@Import(TestAccounts.class)
class RefundControllerIT extends AbstractIntegrationTest {

  @Autowired MockMvc mvc;
  @Autowired PaymentService payments;
  @Autowired TestAccounts t;

  @Test
  void refundReturns201WithTheRefundShape() throws Exception {
    UUID paymentId = succeededPayment(300);

    mvc.perform(refundRequest(paymentId, key(), 100))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.amount").value(100))
        .andExpect(jsonPath("$.status").value("SUCCEEDED"));
  }

  @Test
  void overRefundIs422() throws Exception {
    UUID paymentId = succeededPayment(300);

    mvc.perform(refundRequest(paymentId, key(), 301)).andExpect(status().isUnprocessableEntity());
  }

  @Test
  void unknownPaymentIs404() throws Exception {
    mvc.perform(refundRequest(UUID.randomUUID(), key(), 10)).andExpect(status().isNotFound());
  }

  @Test
  void zeroAmountAndMissingKeyAre400() throws Exception {
    UUID paymentId = succeededPayment(300);

    mvc.perform(refundRequest(paymentId, key(), 0)).andExpect(status().isBadRequest());
    mvc.perform(
            post("/v1/payments/" + paymentId + "/refunds")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":10}"))
        .andExpect(status().isBadRequest());
  }

  private UUID succeededPayment(long amount) {
    Account payer = t.wallet("INR", 1_000);
    Account payee = t.wallet("INR", 0);
    return payments
        .create(
            key(), new CreatePaymentRequest("m-rctl", payer.getId(), payee.getId(), amount, "INR"))
        .response()
        .id();
  }

  private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
      refundRequest(UUID paymentId, String key, long amount) {
    return post("/v1/payments/" + paymentId + "/refunds")
        .header("Idempotency-Key", key)
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"amount\":" + amount + "}");
  }

  private static String key() {
    return "k-" + UUID.randomUUID();
  }
}
