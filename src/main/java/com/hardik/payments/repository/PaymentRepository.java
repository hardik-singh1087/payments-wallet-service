package com.hardik.payments.repository;

import com.hardik.payments.domain.Payment;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

  long countByPayerAccount(UUID payerAccount);

  Optional<Payment> findByPspReference(String pspReference);
}
