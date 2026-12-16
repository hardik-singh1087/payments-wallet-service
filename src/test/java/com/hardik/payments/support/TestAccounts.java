package com.hardik.payments.support;

import com.hardik.payments.application.AccountService;
import com.hardik.payments.domain.Account;
import com.hardik.payments.domain.AccountType;
import com.hardik.payments.domain.OwnerType;
import com.hardik.payments.repository.AccountBalanceRepository;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;

/** Test helper: creates accounts and sets an opening balance directly (bypassing the ledger). */
@TestComponent
public class TestAccounts {

  @Autowired AccountService accounts;
  @Autowired AccountBalanceRepository balances;

  public Account wallet(String currency, long openingBalance) {
    Account account =
        accounts.createAccount(
            OwnerType.USER, "u-" + UUID.randomUUID(), AccountType.USER_WALLET, currency);
    setBalance(account.getId(), openingBalance);
    return account;
  }

  public void setBalance(UUID accountId, long amount) {
    var balance = balances.findById(accountId).orElseThrow();
    balance.setBalance(amount);
    balances.saveAndFlush(balance);
  }

  public long balanceOf(UUID accountId) {
    return balances.findById(accountId).orElseThrow().getBalance();
  }
}
