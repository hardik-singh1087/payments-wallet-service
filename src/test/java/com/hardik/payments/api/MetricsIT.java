package com.hardik.payments.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hardik.payments.application.CreatePaymentRequest;
import com.hardik.payments.application.PaymentService;
import com.hardik.payments.application.ReconciliationService;
import com.hardik.payments.domain.Account;
import com.hardik.payments.support.AbstractIntegrationTest;
import com.hardik.payments.support.TestAccounts;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/** The numbers Prometheus scrapes: outcome counter, ledger-imbalance gauge, latency histogram. */
@AutoConfigureMockMvc
@AutoConfigureObservability
@Import(TestAccounts.class)
class MetricsIT extends AbstractIntegrationTest {

  @Autowired MockMvc mvc;
  @Autowired PaymentService payments;
  @Autowired ReconciliationService reconciliation;
  @Autowired TestAccounts t;

  @Test
  void prometheusExposesTheBusinessAndLatencyMetrics() throws Exception {
    Account payer = t.wallet("INR", 100);
    Account payee = t.wallet("INR", 0);
    payments.create(
        "k-" + UUID.randomUUID(),
        new CreatePaymentRequest("m-metrics", payer.getId(), payee.getId(), 10, "INR"));
    reconciliation.reconcile();
    // one real HTTP request so the server-latency histogram has a sample
    mvc.perform(get("/v1/reconciliation/report")).andExpect(status().isOk());

    String scrape =
        mvc.perform(get("/actuator/prometheus"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(scrape).contains("payments_processed_total{outcome=\"SUCCEEDED\"");
    assertThat(scrape).contains("ledger_imbalance 0.0");
    assertThat(scrape).contains("http_server_requests_seconds_bucket");
  }
}
