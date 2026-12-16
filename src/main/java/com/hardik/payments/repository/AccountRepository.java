package com.hardik.payments.repository;

import com.hardik.payments.domain.Account;
import com.hardik.payments.domain.AccountType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountRepository extends JpaRepository<Account, UUID> {

  /** Looks up a system account by its role (e.g. the single PSP_SUSPENSE account). */
  Optional<Account> findFirstByType(AccountType type);
}
