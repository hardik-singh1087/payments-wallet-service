package com.hardik.payments;

import static org.assertj.core.api.Assertions.assertThat;

import com.hardik.payments.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** Boots the full context against a real Postgres and runs the Flyway migrations. */
class PaymentsApplicationTests extends AbstractIntegrationTest {

  @Autowired private JdbcTemplate jdbc;

  @Test
  void contextLoads() {
    // Passes if the context starts and the V1 migration applies cleanly.
  }

  @Test
  void v1MigrationSeedsTheTwoSystemAccounts() {
    Integer count =
        jdbc.queryForObject("select count(*) from accounts where owner_type = 'SYSTEM'", Integer.class);
    assertThat(count).isEqualTo(2);
  }
}
