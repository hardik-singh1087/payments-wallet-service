package com.hardik.payments.infrastructure.psp;

import com.hardik.payments.domain.Payment;

/** Abstraction over an external payment provider, so the saga is provider-agnostic. */
public interface PaymentProvider {

  AuthorizationResult authorize(Payment payment);
}
