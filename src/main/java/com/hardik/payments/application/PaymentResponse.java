package com.hardik.payments.application;

import com.hardik.payments.domain.PaymentStatus;
import java.time.Instant;
import java.util.UUID;

/** Public view of a payment. */
public record PaymentResponse(
    UUID id, PaymentStatus status, long amount, String currency, Instant createdAt) {}
