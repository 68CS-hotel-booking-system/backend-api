package com.team.hotelbooking.payment.api.exception;

import com.team.hotelbooking.payment.domain.exception.FinanceException;
import com.team.hotelbooking.shared.web.ProblemDetailFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class FinanceExceptionHandler {

  private final ProblemDetailFactory problems;

  @ExceptionHandler(FinanceException.class)
  public ResponseEntity<ProblemDetail> handle(FinanceException exception, WebRequest request) {
    HttpStatus status =
        switch (exception.code()) {
          case INVALID_REFUND,
              VALIDATION_FAILED,
              INVALID_CONTRACT_PERIOD,
              INVALID_COMMISSION_RATE,
              INVALID_PAYMENT_AMOUNT ->
              HttpStatus.BAD_REQUEST;
          case PAYMENT_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
          case PAYMENT_QR_UNAVAILABLE, REFUND_GATEWAY_ERROR -> HttpStatus.BAD_GATEWAY;
          case REFUND_VERSION_CONFLICT,
              REFUND_REFERENCE_CONFLICT,
              INVALID_REFUND_TRANSITION,
              BOOKING_NOT_PAYABLE ->
              HttpStatus.CONFLICT;
          case CONTRACT_CODE_ALREADY_EXISTS,
              ACTIVE_CONTRACT_PERIOD_OVERLAP,
              INVALID_CONTRACT_STATUS_TRANSITION ->
              HttpStatus.CONFLICT;
          case REFUND_NOT_FOUND,
              HOTEL_NOT_FOUND,
              USER_NOT_FOUND,
              CONTRACT_NOT_FOUND,
              PAYMENT_NOT_FOUND ->
              HttpStatus.NOT_FOUND;
          case ACCESS_DENIED -> HttpStatus.FORBIDDEN;
        };

    ProblemDetail body = problems.create(status, exception.code(), exception.getMessage(), request);
    return ResponseEntity.status(status).body(body);
  }
}
