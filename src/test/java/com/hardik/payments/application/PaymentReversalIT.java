package com.hardik.payments.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.hardik.payments.domain.Account;
import com.hardik.payments.domain.AccountType;
import com.hardik.payments.domain.OwnerType;
import com.hardik.payments.domain.PaymentStatus;
import com.hardik.payments.infrastructure.psp.AuthorizationResult;
import com.hardik.payments.infrastructure.psp.PaymentProvider;
import com.hardik.payments.repository.AccountBalanceRepository;
import com.hardik.payments.support.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** A PSP decline must trigger the compensation: the held funds go back to the payer. */
class PaymentReversalIT extends AbstractIntegrationTest {

  @MockitoBean PaymentProvider psp;

  @Autowired PaymentService payments;
  @Autowired AccountService accounts;
  @Autowired AccountBalanceRepository balances;

  @Test
  void declinedPaymentReversesTheHoldAndMakesThePayerWhole() {
    when(psp.authorize(any())).thenReturn(AuthorizationResult.declined("card_declined"));
    Account payer = wallet(1_000);
    Account payee = wallet(0);

    PaymentResult result =
        payments.create(
            "k-" + UUID.randomUUID(),
            new CreatePaymentRequest("m-1", payer.getId(), payee.getId(), 400, "INR"));

    assertThat(result.response().status()).isEqualTo(PaymentStatus.FAILED);
    assertThat(balanceOf(payer)).isEqualTo(1_000);
    assertThat(balanceOf(payee)).isZero();
  }

  private Account wallet(long openingBalance) {
    Account account =
        accounts.createAccount(
            OwnerType.USER, "u-" + UUID.randomUUID(), AccountType.USER_WALLET, "INR");
    var balance = balances.findById(account.getId()).orElseThrow();
    balance.setBalance(openingBalance);
    balances.saveAndFlush(balance);
    return account;
  }

  private long balanceOf(Account account) {
    return balances.findById(account.getId()).orElseThrow().getBalance();
  }
}
