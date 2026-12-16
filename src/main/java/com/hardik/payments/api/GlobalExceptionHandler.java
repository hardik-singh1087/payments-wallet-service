package com.hardik.payments.api;

import com.hardik.payments.application.AccountNotFoundException;
import com.hardik.payments.application.IdempotencyConflictException;
import com.hardik.payments.application.IdempotencyMismatchException;
import com.hardik.payments.application.InvalidPaymentRequestException;
import com.hardik.payments.application.InvalidSignatureException;
import com.hardik.payments.application.InvalidWebhookPayloadException;
import com.hardik.payments.application.PaymentNotFoundException;
import com.hardik.payments.application.RefundNotAllowedException;
import com.hardik.payments.domain.InsufficientFundsException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps domain/application exceptions to RFC-7807 problem responses. Malformed requests (bad JSON,
 * failed validation, non-UUID path, missing header) are already mapped to 400 by Spring MVC.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

  @ExceptionHandler(InsufficientFundsException.class)
  ProblemDetail handleInsufficientFunds(InsufficientFundsException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
  }

  @ExceptionHandler(InvalidPaymentRequestException.class)
  ProblemDetail handleInvalidPayment(InvalidPaymentRequestException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
  }

  @ExceptionHandler(IdempotencyConflictException.class)
  ProblemDetail handleConflict(IdempotencyConflictException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
  }

  @ExceptionHandler(IdempotencyMismatchException.class)
  ProblemDetail handleMismatch(IdempotencyMismatchException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
  }

  @ExceptionHandler(PaymentNotFoundException.class)
  ProblemDetail handleNotFound(PaymentNotFoundException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
  }

  @ExceptionHandler(AccountNotFoundException.class)
  ProblemDetail handleAccountNotFound(AccountNotFoundException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
  }

  @ExceptionHandler(RefundNotAllowedException.class)
  ProblemDetail handleRefundNotAllowed(RefundNotAllowedException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
  }

  /** Another request changed the same payment first; the client may safely retry. */
  @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
  ProblemDetail handleConcurrentModification(ObjectOptimisticLockingFailureException e) {
    return ProblemDetail.forStatusAndDetail(
        HttpStatus.CONFLICT, "the payment was modified concurrently; please retry");
  }

  @ExceptionHandler(InvalidSignatureException.class)
  ProblemDetail handleInvalidSignature(InvalidSignatureException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
  }

  @ExceptionHandler(InvalidWebhookPayloadException.class)
  ProblemDetail handleInvalidWebhookPayload(InvalidWebhookPayloadException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
  }
}
