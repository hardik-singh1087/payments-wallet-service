package com.hardik.payments.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hardik.payments.domain.Account;
import com.hardik.payments.domain.AccountType;
import com.hardik.payments.domain.InsufficientFundsException;
import com.hardik.payments.domain.OwnerType;
import com.hardik.payments.domain.PaymentStatus;
import com.hardik.payments.repository.AccountBalanceRepository;
import com.hardik.payments.repository.PaymentRepository;
import com.hardik.payments.support.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class PaymentServiceIT extends AbstractIntegrationTest {

  @Autowired PaymentService payments;
  @Autowired AccountService accounts;
  @Autowired AccountBalanceRepository balances;
  @Autowired PaymentRepository paymentRepo;
  @Autowired JdbcTemplate jdbc;

  private final String merchant = "m-" + UUID.randomUUID();

  @Test
  void approvedPaymentSettlesAndMovesTheMoney() {
    Account payer = wallet("INR", 1_000);
    Account payee = wallet("INR", 0);

    PaymentResult result = payments.create(key(), request(payer, payee, 300, "INR"));

    assertThat(result.statusCode()).isEqualTo(201);
    assertThat(result.replayed()).isFalse();
    assertThat(result.response().status()).isEqualTo(PaymentStatus.SUCCEEDED);
    assertThat(balanceOf(payer)).isEqualTo(700);
    assertThat(balanceOf(payee)).isEqualTo(300);
  }

  @Test
  void insufficientFundsIsRejectedAndLeavesNothingBehind() {
    Account payer = wallet("INR", 100);
    Account payee = wallet("INR", 0);
    String key = key();

    assertThatThrownBy(() -> payments.create(key, request(payer, payee, 500, "INR")))
        .isInstanceOf(InsufficientFundsException.class);

    assertThat(balanceOf(payer)).isEqualTo(100);
    assertThat(paymentRepo.countByPayerAccount(payer.getId())).isZero();
    // The claim was released, so a genuine retry (after topping up) can proceed with the same key.
    fund(payer, 1_000);
    assertThat(payments.create(key, request(payer, payee, 500, "INR")).statusCode()).isEqualTo(201);
  }

  @Test
  void replayReturnsTheSameResponseWithoutNewSideEffects() {
    Account payer = wallet("INR", 1_000);
    Account payee = wallet("INR", 0);
    String key = key();
    CreatePaymentRequest request = request(payer, payee, 200, "INR");

    PaymentResult first = payments.create(key, request);
    PaymentResult second = payments.create(key, request);

    assertThat(second.replayed()).isTrue();
    assertThat(second.statusCode()).isEqualTo(first.statusCode());
    assertThat(second.response().id()).isEqualTo(first.response().id());
    assertThat(balanceOf(payer)).isEqualTo(800);
    assertThat(paymentRepo.countByPayerAccount(payer.getId())).isEqualTo(1);
  }

  @Test
  void reusingAKeyWithADifferentBodyIsRejected() {
    Account payer = wallet("INR", 1_000);
    Account payee = wallet("INR", 0);
    String key = key();
    payments.create(key, request(payer, payee, 200, "INR"));

    assertThatThrownBy(() -> payments.create(key, request(payer, payee, 201, "INR")))
        .isInstanceOf(IdempotencyMismatchException.class);
    assertThat(balanceOf(payer)).isEqualTo(800);
  }

  @Test
  void payingYourselfIsRejectedBeforeAnyMoneyMoves() {
    Account payer = wallet("INR", 1_000);

    assertThatThrownBy(() -> payments.create(key(), request(payer, payer, 100, "INR")))
        .isInstanceOf(InvalidPaymentRequestException.class);

    assertThat(ledgerRowsFor(payer)).isZero();
    assertThat(balanceOf(payer)).isEqualTo(1_000);
  }

  @Test
  void currencyMismatchWithTheAccountsIsRejected() {
    Account payer = wallet("INR", 1_000);
    Account payee = wallet("INR", 0);

    assertThatThrownBy(() -> payments.create(key(), request(payer, payee, 100, "USD")))
        .isInstanceOf(InvalidPaymentRequestException.class);

    Account usdPayee = wallet("USD", 0);
    assertThatThrownBy(() -> payments.create(key(), request(payer, usdPayee, 100, "INR")))
        .isInstanceOf(InvalidPaymentRequestException.class);

    assertThat(ledgerRowsFor(payer)).isZero();
  }

  @Test
  void anUnknownAccountIsReportedAsNotFound() {
    Account payee = wallet("INR", 0);
    CreatePaymentRequest request =
        new CreatePaymentRequest(merchant, UUID.randomUUID(), payee.getId(), 100, "INR");

    assertThatThrownBy(() -> payments.create(key(), request))
        .isInstanceOf(AccountNotFoundException.class);
  }

  // --- helpers -------------------------------------------------------------------------------

  private Account wallet(String currency, long openingBalance) {
    Account account =
        accounts.createAccount(
            OwnerType.USER, "u-" + UUID.randomUUID(), AccountType.USER_WALLET, currency);
    fund(account, openingBalance);
    return account;
  }

  private void fund(Account account, long amount) {
    var balance = balances.findById(account.getId()).orElseThrow();
    balance.setBalance(amount);
    balances.saveAndFlush(balance);
  }

  private long balanceOf(Account account) {
    return balances.findById(account.getId()).orElseThrow().getBalance();
  }

  private long ledgerRowsFor(Account account) {
    Long count =
        jdbc.queryForObject(
            "select count(*) from ledger_entries where account_id = ?", Long.class, account.getId());
    return count == null ? 0 : count;
  }

  private CreatePaymentRequest request(Account payer, Account payee, long amount, String currency) {
    return new CreatePaymentRequest(merchant, payer.getId(), payee.getId(), amount, currency);
  }

  private static String key() {
    return "k-" + UUID.randomUUID();
  }
}
