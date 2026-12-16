package com.hardik.payments.repository;

import com.hardik.payments.domain.Payment;
import com.hardik.payments.domain.PaymentStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

  long countByPayerAccount(UUID payerAccount);

  Optional<Payment> findByPspReference(String pspReference);

  List<Payment> findByStatusAndUpdatedAtBefore(PaymentStatus status, Instant cutoff);

  /** Locks the payment row so concurrent refunds of one payment take turns. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select p from Payment p where p.id = :id")
  Optional<Payment> findByIdForUpdate(@Param("id") UUID id);
}
