package com.hardik.payments.repository;

import com.hardik.payments.domain.Refund;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RefundRepository extends JpaRepository<Refund, UUID> {

  long countByPaymentId(UUID paymentId);
}
