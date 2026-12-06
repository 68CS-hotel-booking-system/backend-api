package com.team.hotelbooking.payment.infrastructure.config;

import com.team.hotelbooking.payment.application.port.*;
import com.team.hotelbooking.payment.application.usecase.*;
import com.team.hotelbooking.payment.application.usecase.impl.*;
import com.team.hotelbooking.payment.domain.repository.RefundRepository;
import com.team.hotelbooking.shared.config.PaginationProperties;
import java.time.Clock;
import java.util.Objects;
import org.springframework.context.annotation.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration
public class RefundConfig {
  @Bean
  RefundRegistrationPort refundRegistrationPort(RefundRepository refunds) {
    return new RefundRegistrationService(refunds);
  }

  private RefundService service(
      RefundRepository refunds,
      RefundAccessPort access,
      Clock clock,
      PaginationProperties pagination,
      VnpayGateway vnpayGateway) {
    return new RefundService(refunds, access, clock, pagination.maxSize(), vnpayGateway);
  }

  @Bean
  ListRefundsUseCase listRefundsUseCase(
      RefundRepository refunds,
      RefundAccessPort access,
      Clock clock,
      PaginationProperties pagination,
      VnpayGateway vnpayGateway,
      PlatformTransactionManager manager) {
    var service = service(refunds, access, clock, pagination, vnpayGateway);
    var tx = new TransactionTemplate(manager);
    tx.setReadOnly(true);
    return q -> Objects.requireNonNull(tx.execute(s -> service.execute(q)));
  }

  @Bean
  GetRefundUseCase getRefundUseCase(
      RefundRepository refunds,
      RefundAccessPort access,
      Clock clock,
      PaginationProperties pagination,
      VnpayGateway vnpayGateway,
      PlatformTransactionManager manager) {
    var service = service(refunds, access, clock, pagination, vnpayGateway);
    var tx = new TransactionTemplate(manager);
    tx.setReadOnly(true);
    return q -> Objects.requireNonNull(tx.execute(s -> service.execute(q)));
  }

  @Bean
  ProcessRefundUseCase processRefundUseCase(
      RefundRepository refunds,
      RefundAccessPort access,
      Clock clock,
      PaginationProperties pagination,
      VnpayGateway vnpayGateway,
      PlatformTransactionManager manager) {
    var service = service(refunds, access, clock, pagination, vnpayGateway);
    var tx = new TransactionTemplate(manager);
    return q -> Objects.requireNonNull(tx.execute(s -> service.execute(q)));
  }

  @Bean
  ProcessVnpayRefundUseCase processVnpayRefundUseCase(
      RefundRepository refunds,
      RefundAccessPort access,
      Clock clock,
      PaginationProperties pagination,
      VnpayGateway vnpayGateway,
      PlatformTransactionManager manager) {
    var service = service(refunds, access, clock, pagination, vnpayGateway);
    var readTx = new TransactionTemplate(manager);
    readTx.setReadOnly(true);
    var writeTx = new TransactionTemplate(manager);
    return q -> {
      var prep = Objects.requireNonNull(readTx.execute(s -> service.prepareVnpayRefund(q)));
      var r = prep.refund();
      var response =
          vnpayGateway.refund(
              new VnpayGateway.VnpayRefundRequest(
                  r.paymentId(),
                  r.amount(),
                  prep.partial(),
                  r.originalTransactionNo(),
                  r.originalPaidAt(),
                  q.actorId().toString(),
                  clock.instant(),
                  q.ipAddress(),
                  "Hoan tien don " + r.bookingCode()));
      if (!response.success()) {
        throw new com.team.hotelbooking.payment.domain.exception.FinanceException(
            com.team.hotelbooking.payment.domain.exception.FinanceErrorCode.REFUND_GATEWAY_ERROR,
            "VNPAY từ chối lệnh hoàn tiền (mã "
                + response.responseCode()
                + "): "
                + response.message());
      }
      return Objects.requireNonNull(
          writeTx.execute(
              s ->
                  service.completePreparedVnpayRefund(
                      q.actorId(),
                      r.id(),
                      q.expectedVersion(),
                      response.transactionNo(),
                      prep.note())));
    };
  }
}
