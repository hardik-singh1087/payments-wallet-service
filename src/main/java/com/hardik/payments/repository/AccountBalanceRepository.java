package com.hardik.payments.repository;

import com.hardik.payments.domain.AccountBalance;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountBalanceRepository extends JpaRepository<AccountBalance, UUID> {

  /**
   * Pessimistic {@code SELECT ... FOR UPDATE} on a balance row. Makes concurrent transactions touching
   * the same account take turns, so a wallet cannot be oversold.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select b from AccountBalance b where b.accountId = :accountId")
  Optional<AccountBalance> findByIdForUpdate(@Param("accountId") UUID accountId);
}
