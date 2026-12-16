package com.hardik.payments.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.hardik.payments.domain.Account;
import com.hardik.payments.support.AbstractIntegrationTest;
import com.hardik.payments.support.TestAccounts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

@Import(TestAccounts.class)
class ReconciliationIT extends AbstractIntegrationTest {

  @Autowired ReconciliationService reconciliation;
  @Autowired TestAccounts t;

  @Test
  void theLedgerAlwaysNetsToZeroBecauseEveryTransactionIsBalanced() {
    ReconciliationReport report = reconciliation.reconcile();

    assertThat(report.ledgerNet()).isZero();
  }

  @Test
  void anUntouchedAccountIsNotReportedAsDrifted() {
    Account untouched = t.wallet("INR", 0);

    ReconciliationReport report = reconciliation.reconcile();

    assertThat(report.driftedAccounts()).doesNotContain(untouched.getId());
  }

  @Test
  void aBalanceThatDisagreesWithItsPostingsIsDetectedAsDrift() {
    Account tampered = t.wallet("INR", 0);
    t.setBalance(tampered.getId(), 777); // a balance with no postings behind it

    ReconciliationReport report = reconciliation.reconcile();

    assertThat(report.driftedAccounts()).contains(tampered.getId());
    assertThat(report.ledgerBalanced()).isFalse();
  }
}
