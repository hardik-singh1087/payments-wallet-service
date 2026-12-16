package com.hardik.payments.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hardik.payments.application.AccountService;
import com.hardik.payments.domain.LedgerService.Posting;
import com.hardik.payments.repository.AccountBalanceRepository;
import com.hardik.payments.support.AbstractIntegrationTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class LedgerServiceIT extends AbstractIntegrationTest {

  @Autowired LedgerService ledger;
  @Autowired AccountService accounts;
  @Autowired AccountBalanceRepository balances;

  @Test
  void transferMovesBalances() {
    var payer = newWallet();
    var payee = newWallet();
    fund(payer.getId(), 100);

    ledger.post(
        TransactionType.PAYMENT,
        UUID.randomUUID(),
        List.of(
            new Posting(payer.getId(), Direction.DEBIT, 30),
            new Posting(payee.getId(), Direction.CREDIT, 30)));

    assertThat(balanceOf(payer.getId())).isEqualTo(70);
    assertThat(balanceOf(payee.getId())).isEqualTo(30);
  }

  @Test
  void insufficientFundsRollsBackEverything() {
    var payer = newWallet();
    var sink = newWallet();
    fund(payer.getId(), 10);

    assertThatThrownBy(
            () ->
                ledger.post(
                    TransactionType.PAYMENT,
                    UUID.randomUUID(),
                    List.of(
                        new Posting(payer.getId(), Direction.DEBIT, 20),
                        new Posting(sink.getId(), Direction.CREDIT, 20))))
        .isInstanceOf(InsufficientFundsException.class);

    assertThat(balanceOf(payer.getId())).isEqualTo(10);
    assertThat(balanceOf(sink.getId())).isEqualTo(0);
  }

  private Account newWallet() {
    return accounts.createAccount(
        OwnerType.USER, "u-" + UUID.randomUUID(), AccountType.USER_WALLET, "INR");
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
