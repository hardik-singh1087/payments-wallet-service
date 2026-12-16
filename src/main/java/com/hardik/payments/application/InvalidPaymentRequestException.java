package com.hardik.payments.application;

/**
 * The request is well-formed but breaks a business rule (same payer and payee, currency mismatch).
 * Maps to HTTP 422.
 */
public class InvalidPaymentRequestException extends RuntimeException {

  public InvalidPaymentRequestException(String message) {
    super(message);
  }
}
