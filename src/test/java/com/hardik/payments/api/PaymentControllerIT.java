package com.hardik.payments.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hardik.payments.application.AccountService;
import com.hardik.payments.domain.Account;
import com.hardik.payments.domain.AccountType;
import com.hardik.payments.domain.OwnerType;
import com.hardik.payments.repository.AccountBalanceRepository;
import com.hardik.payments.support.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
class PaymentControllerIT extends AbstractIntegrationTest {

  @Autowired MockMvc mvc;
  @Autowired AccountService accounts;
  @Autowired AccountBalanceRepository balances;
  @Autowired JdbcTemplate jdbc;

  @Test
  void createReturns201WithThePaymentShape() throws Exception {
    Account payer = wallet("INR", 1_000);
    Account payee = wallet("INR", 0);

    mvc.perform(
            post("/v1/payments")
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(payer.getId(), payee.getId(), 250, "INR")))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.status").value("SUCCEEDED"))
        .andExpect(jsonPath("$.amount").value(250))
        .andExpect(jsonPath("$.currency").value("INR"));
  }

  @Test
  void getReturnsAnExistingPaymentAnd404ForAnUnknownOne() throws Exception {
    Account payer = wallet("INR", 1_000);
    Account payee = wallet("INR", 0);
    String response =
        mvc.perform(
                post("/v1/payments")
                    .header("Idempotency-Key", key())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body(payer.getId(), payee.getId(), 10, "INR")))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String id = response.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

    mvc.perform(get("/v1/payments/" + id)).andExpect(status().isOk());
    mvc.perform(get("/v1/payments/" + UUID.randomUUID())).andExpect(status().isNotFound());
  }

  @Test
  void missingIdempotencyKeyIs400() throws Exception {
    Account payer = wallet("INR", 1_000);
    Account payee = wallet("INR", 0);

    mvc.perform(
            post("/v1/payments")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(payer.getId(), payee.getId(), 10, "INR")))
        .andExpect(status().isBadRequest());
  }

  @Test
  void zeroOrNegativeAmountIs400AndWritesNothing() throws Exception {
    Account payer = wallet("INR", 1_000);
    Account payee = wallet("INR", 0);

    for (long amount : new long[] {0, -5}) {
      mvc.perform(
              post("/v1/payments")
                  .header("Idempotency-Key", key())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(body(payer.getId(), payee.getId(), amount, "INR")))
          .andExpect(status().isBadRequest());
    }
    assertThat(ledgerRowsFor(payer)).isZero();
  }

  @Test
  void malformedJsonAndNonUuidPathAre400NotServerErrors() throws Exception {
    mvc.perform(
            post("/v1/payments")
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{ this is not json"))
        .andExpect(status().isBadRequest());

    mvc.perform(get("/v1/payments/not-a-uuid")).andExpect(status().isBadRequest());
  }

  @Test
  void insufficientFundsIs422() throws Exception {
    Account payer = wallet("INR", 10);
    Account payee = wallet("INR", 0);

    mvc.perform(
            post("/v1/payments")
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(payer.getId(), payee.getId(), 500, "INR")))
        .andExpect(status().isUnprocessableEntity());
  }

  @Test
  void payerEqualToPayeeIs422() throws Exception {
    Account payer = wallet("INR", 1_000);

    mvc.perform(
            post("/v1/payments")
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(payer.getId(), payer.getId(), 10, "INR")))
        .andExpect(status().isUnprocessableEntity());
    assertThat(ledgerRowsFor(payer)).isZero();
  }

  @Test
  void unknownAccountIs404() throws Exception {
    Account payee = wallet("INR", 0);

    mvc.perform(
            post("/v1/payments")
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(UUID.randomUUID(), payee.getId(), 10, "INR")))
        .andExpect(status().isNotFound());
  }

  // --- helpers -------------------------------------------------------------------------------

  private Account wallet(String currency, long openingBalance) {
    Account account =
        accounts.createAccount(
            OwnerType.USER, "u-" + UUID.randomUUID(), AccountType.USER_WALLET, currency);
    var balance = balances.findById(account.getId()).orElseThrow();
    balance.setBalance(openingBalance);
    balances.saveAndFlush(balance);
    return account;
  }

  private long ledgerRowsFor(Account account) {
    Long count =
        jdbc.queryForObject(
            "select count(*) from ledger_entries where account_id = ?", Long.class, account.getId());
    return count == null ? 0 : count;
  }

  private static String body(UUID payer, UUID payee, long amount, String currency) {
    return """
        {"merchantId":"m-ctrl","payerAccountId":"%s","payeeAccountId":"%s","amount":%d,"currency":"%s"}
        """
        .formatted(payer, payee, amount, currency);
  }

  private static String key() {
    return "k-" + UUID.randomUUID();
  }
}
