package com.hardik.payments.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
@Import(TestAccounts.class)
class AccountControllerIT extends AbstractIntegrationTest {

  @Autowired MockMvc mvc;
  @Autowired PaymentService payments;
  @Autowired TestAccounts t;

  @Test
  void balanceReturnsTheMaterializedBalance() throws Exception {
    Account wallet = t.wallet("INR", 250);

    mvc.perform(get("/v1/accounts/" + wallet.getId() + "/balance"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.balance").value(250))
        .andExpect(jsonPath("$.currency").value("INR"));
  }

  @Test
  void ledgerListsPostingsNewestFirstAndHonoursTheLimit() throws Exception {
    Account payer = t.wallet("INR", 1_000);
    Account payee = t.wallet("INR", 0);
    for (int i = 0; i < 3; i++) {
      payments.create(
          "k-" + UUID.randomUUID(),
          new CreatePaymentRequest("m-acct", payer.getId(), payee.getId(), 10, "INR"));
    }

    mvc.perform(get("/v1/accounts/" + payer.getId() + "/ledger"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.count").value(3))
        .andExpect(jsonPath("$.entries[0].direction").value("DEBIT"));
    mvc.perform(get("/v1/accounts/" + payer.getId() + "/ledger?limit=2"))
        .andExpect(jsonPath("$.count").value(2));
  }

  @Test
  void unknownAccountIs404AndABadIdIs400() throws Exception {
    mvc.perform(get("/v1/accounts/" + UUID.randomUUID() + "/balance"))
        .andExpect(status().isNotFound());
    mvc.perform(get("/v1/accounts/" + UUID.randomUUID() + "/ledger"))
        .andExpect(status().isNotFound());
    mvc.perform(get("/v1/accounts/not-a-uuid/balance")).andExpect(status().isBadRequest());
  }

  @Test
  void reconciliationReportExposesOnlyTheIntegritySummary() throws Exception {
    mvc.perform(get("/v1/reconciliation/report"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.ledgerNet").value(0))
        .andExpect(jsonPath("$.balanced").isBoolean())
        .andExpect(jsonPath("$.driftedAccounts").isNumber());
  }
}
