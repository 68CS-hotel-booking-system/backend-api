package com.team.hotelbooking.booking.infrastructure.integration;

import com.team.hotelbooking.booking.application.port.BookingConfirmationEmailQueue;
import com.team.hotelbooking.booking.domain.model.Booking;
import com.team.hotelbooking.shared.time.BusinessTime;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskExecutor;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class SmtpBookingConfirmationEmailQueue implements BookingConfirmationEmailQueue {
  private static final Logger log =
      LoggerFactory.getLogger(SmtpBookingConfirmationEmailQueue.class);
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
  private static final DateTimeFormatter EXPIRY =
      DateTimeFormatter.ofPattern("HH:mm 'ngày' dd/MM/yyyy").withZone(BusinessTime.ZONE);

  private final JavaMailSender mail;
  private final TaskExecutor executor;
  private final String from;

  public SmtpBookingConfirmationEmailQueue(
      JavaMailSender mail,
      @Qualifier("applicationTaskExecutor") TaskExecutor executor,
      @Value("${auth.mail-from}") String from) {
    this.mail = mail;
    this.executor = executor;
    this.from = from;
  }

  @Override
  public void enqueue(Booking booking) {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException("Booking confirmation email requires an active transaction.");
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            // shortcut: no retry or delivery guarantee, use a transactional outbox when required.
            try {
              executor.execute(() -> send(booking));
            } catch (RuntimeException exception) {
              log.warn("Booking email dispatch failed for bookingId={}", booking.id(), exception);
            }
          }
        });
  }

  private void send(Booking booking) {
    try {
      NumberFormat money = NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN"));
      String rooms =
          booking.items().stream()
              .map(item -> "- " + item.roomTypeNameSnapshot() + ": " + item.quantity() + " phòng")
              .collect(Collectors.joining("\n"));
      String body =
          """
          Xin chào %s,

          Hotel Booking đã ghi nhận đơn đặt phòng của bạn.

          Mã đơn: %s
          Trạng thái: Chờ thanh toán (PENDING_PAYMENT)
          Người đặt: %s
          Người ở: %s
          Nhận phòng dự kiến: %s lúc %s
          Trả phòng dự kiến: %s lúc %s
          Giờ nhận/trả phòng tiêu chuẩn: %s / %s
          Thời gian lưu trú: %d ngày, %d đêm
          Số khách: %d người lớn, %d trẻ em
          Phòng đã đặt:
          %s

          Tiền phòng: %s %s
          Phụ thu: %s %s
          Giảm giá: %s %s
          Tổng tiền cần thanh toán: %s %s

          Vui lòng hoàn tất thanh toán trước %s (giờ Việt Nam, UTC+7).
          Đơn chỉ được xác nhận sau khi hệ thống ghi nhận thanh toán thành công.
          Đơn chưa thanh toán sẽ hết hạn khi hết thời gian giữ phòng.

          Trân trọng,
          Đội ngũ Hotel Booking

          Đây là email tự động. Vui lòng không trả lời email này.
          """
              .formatted(
                  booking.booker().fullName(),
                  booking.bookingCode(),
                  booking.booker().fullName(),
                  booking.guest().fullName(),
                  DATE.format(booking.checkIn()),
                  TIME.format(booking.expectedCheckInTime()),
                  DATE.format(booking.checkOut()),
                  TIME.format(booking.expectedCheckOutTime()),
                  TIME.format(booking.standardCheckInTime()),
                  TIME.format(booking.standardCheckOutTime()),
                  booking.days(),
                  booking.nights(),
                  booking.adults(),
                  booking.children(),
                  rooms,
                  money.format(booking.roomSubtotalAmount()),
                  booking.currency(),
                  money.format(booking.surchargeAmount()),
                  booking.currency(),
                  money.format(booking.discountAmount()),
                  booking.currency(),
                  money.format(booking.totalAmount()),
                  booking.currency(),
                  EXPIRY.format(booking.expiresAt()));
      mail.send(
          message -> {
            MimeMessageHelper helper =
                new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
            helper.setFrom(from, "Hotel Booking");
            helper.setTo(booking.booker().email());
            helper.setSubject("[Hotel Booking] Đã nhận đơn đặt phòng " + booking.bookingCode());
            helper.setText(body);
          });
    } catch (Exception exception) {
      log.warn("Booking email delivery failed for bookingId={}", booking.id(), exception);
    }
  }
}
