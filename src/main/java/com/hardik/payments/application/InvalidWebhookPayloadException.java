package com.hardik.payments.application;

/** The webhook body was correctly signed but is not a usable event. Maps to HTTP 400. */
public class InvalidWebhookPayloadException extends RuntimeException {

  public InvalidWebhookPayloadException(String message) {
    super(message);
  }

  public InvalidWebhookPayloadException(String message, Throwable cause) {
    super(message, cause);
  }
}
