package com.team.hotelbooking.booking.infrastructure.config;

import com.team.hotelbooking.booking.BookingCancellationPaymentGateway;
import com.team.hotelbooking.booking.BookingCheckoutDirectory;
import com.team.hotelbooking.booking.application.port.BookingConfirmationEmailQueue;
import com.team.hotelbooking.booking.application.port.BookingHotelPort;
import com.team.hotelbooking.booking.application.port.BookingIdentityPort;
import com.team.hotelbooking.booking.application.port.BookingInventoryPort;
import com.team.hotelbooking.booking.application.port.BookingPricingPort;
import com.team.hotelbooking.booking.application.service.VoucherApplicationService;
import com.team.hotelbooking.booking.application.usecase.CancelHotelBookingUseCase;
import com.team.hotelbooking.booking.application.usecase.CreateBookingUseCase;
import com.team.hotelbooking.booking.application.usecase.GetCustomerBookingDetailUseCase;
import com.team.hotelbooking.booking.application.usecase.GetManagementBookingDetailUseCase;
import com.team.hotelbooking.booking.application.usecase.ListCustomerBookingsUseCase;
import com.team.hotelbooking.booking.application.usecase.ListManagementBookingsUseCase;
import com.team.hotelbooking.booking.application.usecase.QuoteVoucherUseCase;
import com.team.hotelbooking.booking.application.usecase.SaveVoucherUseCase;
import com.team.hotelbooking.booking.application.usecase.impl.CancelHotelBookingService;
import com.team.hotelbooking.booking.application.usecase.impl.CreateBookingService;
import com.team.hotelbooking.booking.application.usecase.impl.GetCustomerBookingDetailService;
import com.team.hotelbooking.booking.application.usecase.impl.GetManagementBookingDetailService;
import com.team.hotelbooking.booking.application.usecase.impl.ListCustomerBookingsService;
import com.team.hotelbooking.booking.application.usecase.impl.ListManagementBookingsService;
import com.team.hotelbooking.booking.application.usecase.impl.QuoteVoucherService;
import com.team.hotelbooking.booking.application.usecase.impl.SaveVoucherService;
import com.team.hotelbooking.booking.domain.repository.BookingRepository;
import com.team.hotelbooking.booking.domain.repository.VoucherRepository;
import com.team.hotelbooking.booking.infrastructure.integration.BookingCheckoutDirectoryAdapter;
import com.team.hotelbooking.shared.config.PaginationProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration
public class BookingConfig {
  @Bean
  public SaveVoucherUseCase saveVoucherUseCase(
      BookingIdentityPort accounts,
      BookingHotelPort hotels,
      VoucherRepository vouchers,
      Clock clock,
      PlatformTransactionManager transactionManager) {
    var service = new SaveVoucherService(accounts, hotels, vouchers, clock);
    var transaction = new TransactionTemplate(transactionManager);
    return command ->
        Objects.requireNonNull(transaction.execute(status -> service.execute(command)));
  }

  @Bean
  public QuoteVoucherUseCase quoteVoucherUseCase(
      BookingIdentityPort accounts,
      BookingPricingPort pricing,
      VoucherApplicationService vouchers,
      PlatformTransactionManager transactionManager) {
    var service = new QuoteVoucherService(accounts, pricing, vouchers);
    var transaction = new TransactionTemplate(transactionManager);
    transaction.setReadOnly(true);
    return (customerId, code, stay) ->
        Objects.requireNonNull(
            transaction.execute(status -> service.execute(customerId, code, stay)));
  }

  @Bean
  public CancelHotelBookingUseCase cancelHotelBookingUseCase(
      BookingRepository bookings,
      BookingInventoryPort inventory,
      BookingCancellationPaymentGateway payments,
      Clock clock,
      BookingIdentityPort accounts,
      BookingHotelPort hotels,
      PlatformTransactionManager transactionManager) {
    var service =
        new CancelHotelBookingService(bookings, inventory, payments, clock, accounts, hotels);
    var transaction = new TransactionTemplate(transactionManager);
    return command ->
        Objects.requireNonNull(transaction.execute(status -> service.execute(command)));
  }

  @Bean
  public VoucherApplicationService voucherApplicationService(
      VoucherRepository vouchers, Clock clock) {
    return new VoucherApplicationService(vouchers, clock);
  }

  @Bean
  public com.team.hotelbooking.booking.application.usecase.GetOperationsReportUseCase
      getOperationsReportUseCase(
          BookingIdentityPort accounts,
          com.team.hotelbooking.booking.application.port.OperationsReportPort reports,
          PlatformTransactionManager manager) {
    var service =
        new com.team.hotelbooking.booking.application.usecase.impl.GetOperationsReportService(
            accounts, reports);
    var transaction = new TransactionTemplate(manager);
    transaction.setReadOnly(true);
    return query -> Objects.requireNonNull(transaction.execute(status -> service.execute(query)));
  }

  @Bean
  public com.team.hotelbooking.booking.application.usecase.ListHotelCustomersUseCase
      listHotelCustomersUseCase(
          BookingIdentityPort accounts,
          com.team.hotelbooking.booking.application.port.HotelCustomerPort customers,
          PaginationProperties pagination,
          PlatformTransactionManager manager) {
    var service =
        new com.team.hotelbooking.booking.application.usecase.impl.ListHotelCustomersService(
            accounts, customers, pagination.maxSize());
    var transaction = new TransactionTemplate(manager);
    transaction.setReadOnly(true);
    return query -> Objects.requireNonNull(transaction.execute(status -> service.execute(query)));
  }

  @Bean
  public com.team.hotelbooking.booking.application.usecase.CancelBookingUseCase
      cancelBookingUseCase(
          BookingRepository bookings,
          BookingIdentityPort accounts,
          BookingInventoryPort inventory,
          com.team.hotelbooking.booking.BookingCancellationPaymentPolicy payments,
          Clock clock,
          PlatformTransactionManager manager) {
    var service =
        new com.team.hotelbooking.booking.application.usecase.impl.CancelBookingService(
            bookings, accounts, inventory, payments, clock);
    var transaction = new TransactionTemplate(manager);
    return command ->
        Objects.requireNonNull(transaction.execute(status -> service.execute(command)));
  }

  @Bean
  public com.team.hotelbooking.booking.application.usecase.GetCancellationQuoteUseCase
      getCancellationQuoteUseCase(
          BookingRepository bookings,
          BookingIdentityPort accounts,
          BookingInventoryPort inventory,
          com.team.hotelbooking.booking.BookingCancellationPaymentPolicy payments,
          Clock clock,
          PlatformTransactionManager manager) {
    var service =
        new com.team.hotelbooking.booking.application.usecase.impl.CancelBookingService(
            bookings, accounts, inventory, payments, clock);
    var tx = new TransactionTemplate(manager);
    tx.setReadOnly(true);
    return query -> Objects.requireNonNull(tx.execute(s -> service.quote(query)));
  }

  @Bean
  public com.team.hotelbooking.booking.application.usecase.impl.ExpirePendingBookingsService
      expirePendingBookingsService(
          BookingRepository bookings,
          BookingInventoryPort inventory,
          com.team.hotelbooking.booking.BookingCancellationPaymentPolicy payments,
          Clock clock,
          PlatformTransactionManager manager) {
    return new com.team.hotelbooking.booking.application.usecase.impl.ExpirePendingBookingsService(
        bookings, inventory, payments, clock, manager);
  }

  private static final int MAX_BOOKING_CODE_ATTEMPTS = 5;
  private static final String BOOKING_CODE_CONSTRAINT = "uq_bookings_booking_code";

  @Bean
  public CreateBookingUseCase createBookingUseCase(
      com.team.hotelbooking.booking.application.port.BookingVoucherPort vouchers,
      BookingRepository bookings,
      BookingIdentityPort accounts,
      BookingPricingPort pricing,
      BookingInventoryPort inventory,
      com.team.hotelbooking.booking.BookingCommissionCapture commissions,
      Clock clock,
      @Value("${booking.hold-ttl:PT15M}") String holdTtl,
      PlatformTransactionManager transactionManager,
      BookingConfirmationEmailQueue emails) {
    return createBookingUseCase(
        vouchers,
        bookings,
        accounts,
        pricing,
        inventory,
        commissions,
        clock,
        holdTtl,
        transactionManager,
        CreateBookingService::generateBookingCode,
        emails);
  }

  public CreateBookingUseCase createBookingUseCase(
      com.team.hotelbooking.booking.application.port.BookingVoucherPort vouchers,
      BookingRepository bookings,
      BookingIdentityPort accounts,
      BookingPricingPort pricing,
      BookingInventoryPort inventory,
      com.team.hotelbooking.booking.BookingCommissionCapture commissions,
      Clock clock,
      String holdTtl,
      PlatformTransactionManager transactionManager,
      Function<Instant, String> bookingCodeGenerator,
      BookingConfirmationEmailQueue emails) {
    CreateBookingService service =
        new CreateBookingService(
            bookings,
            accounts,
            pricing,
            inventory,
            clock,
            Duration.parse(holdTtl),
            commissions,
            vouchers,
            bookingCodeGenerator,
            emails);
    TransactionTemplate transaction = new TransactionTemplate(transactionManager);
    TransactionTemplate replayLookupTransaction = new TransactionTemplate(transactionManager);
    replayLookupTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    replayLookupTransaction.setReadOnly(true);

    return command -> {
      for (int attempt = 1; attempt <= MAX_BOOKING_CODE_ATTEMPTS; attempt++) {
        try {
          return Objects.requireNonNull(transaction.execute(status -> service.execute(command)));
        } catch (DataIntegrityViolationException exception) {
          if (isBookingCodeCollision(exception)) {
            if (attempt < MAX_BOOKING_CODE_ATTEMPTS) {
              continue;
            }
            throw exception;
          }
          if (command == null || command.idempotencyKey() == null) {
            throw exception;
          }
          return Objects.requireNonNull(
              replayLookupTransaction.execute(
                  status -> service.resolveIdempotentReplay(command).orElseThrow(() -> exception)));
        }
      }
      throw new IllegalStateException("Không thể cấp mã đặt phòng duy nhất sau nhiều lần thử.");
    };
  }

  private static boolean isBookingCodeCollision(Throwable error) {
    Throwable current = error;
    while (current != null) {
      if (current instanceof ConstraintViolationException constraintViolation
          && BOOKING_CODE_CONSTRAINT.equalsIgnoreCase(constraintViolation.getConstraintName())) {
        return true;
      }
      String message = current.getMessage();
      if (message != null && message.toLowerCase(Locale.ROOT).contains(BOOKING_CODE_CONSTRAINT)) {
        return true;
      }
      current = current.getCause();
    }
    return false;
  }

  @Bean
  public ListCustomerBookingsUseCase listCustomerBookingsUseCase(
      BookingRepository bookings,
      BookingIdentityPort accounts,
      PaginationProperties pagination,
      PlatformTransactionManager transactionManager) {
    ListCustomerBookingsService service =
        new ListCustomerBookingsService(bookings, accounts, pagination.maxSize());
    TransactionTemplate transaction = new TransactionTemplate(transactionManager);
    transaction.setReadOnly(true);

    return query -> Objects.requireNonNull(transaction.execute(status -> service.execute(query)));
  }

  @Bean
  public GetCustomerBookingDetailUseCase getCustomerBookingDetailUseCase(
      BookingRepository bookings,
      BookingIdentityPort accounts,
      PlatformTransactionManager transactionManager) {
    GetCustomerBookingDetailService service =
        new GetCustomerBookingDetailService(bookings, accounts);
    TransactionTemplate transaction = new TransactionTemplate(transactionManager);
    transaction.setReadOnly(true);

    return query -> Objects.requireNonNull(transaction.execute(status -> service.execute(query)));
  }

  @Bean
  public ListManagementBookingsUseCase listManagementBookingsUseCase(
      BookingRepository bookings,
      BookingIdentityPort accounts,
      BookingHotelPort hotels,
      PaginationProperties pagination,
      PlatformTransactionManager transactionManager) {
    ListManagementBookingsService service =
        new ListManagementBookingsService(bookings, accounts, hotels, pagination.maxSize());
    TransactionTemplate transaction = new TransactionTemplate(transactionManager);
    transaction.setReadOnly(true);

    return query -> Objects.requireNonNull(transaction.execute(status -> service.execute(query)));
  }

  @Bean
  public GetManagementBookingDetailUseCase getManagementBookingDetailUseCase(
      BookingRepository bookings,
      BookingIdentityPort accounts,
      BookingHotelPort hotels,
      PlatformTransactionManager transactionManager) {
    GetManagementBookingDetailService service =
        new GetManagementBookingDetailService(bookings, accounts, hotels);
    TransactionTemplate transaction = new TransactionTemplate(transactionManager);
    transaction.setReadOnly(true);

    return query -> Objects.requireNonNull(transaction.execute(status -> service.execute(query)));
  }

  @Bean
  public com.team.hotelbooking.booking.infrastructure.integration.BookingEmailNotifications
      bookingEmailNotifications(
          org.springframework.jdbc.core.simple.JdbcClient jdbc,
          org.springframework.mail.javamail.JavaMailSender mail,
          @Value("${auth.mail-from}") String from,
          Clock clock,
          PlatformTransactionManager transactionManager) {
    return new com.team.hotelbooking.booking.infrastructure.integration.BookingEmailNotifications(
        jdbc, mail, from, clock, new TransactionTemplate(transactionManager));
  }

  @Bean
  public BookingCheckoutDirectory bookingCheckoutDirectory(
      com.team.hotelbooking.booking.infrastructure.integration.BookingEmailNotifications emails,
      com.team.hotelbooking.pricing.VoucherDirectory vouchers,
      Clock clock,
      BookingRepository bookings,
      BookingInventoryPort inventory,
      PlatformTransactionManager transactionManager) {
    BookingCheckoutDirectoryAdapter adapter =
        new BookingCheckoutDirectoryAdapter(bookings, inventory, vouchers, clock, emails);
    TransactionTemplate readOnlyTx = new TransactionTemplate(transactionManager);
    readOnlyTx.setReadOnly(true);
    TransactionTemplate writeTx = new TransactionTemplate(transactionManager);

    return new BookingCheckoutDirectory() {
      @Override
      public boolean lockForStayOperation(UUID bookingId) {
        return Boolean.TRUE.equals(
            writeTx.execute(status -> adapter.lockForStayOperation(bookingId)));
      }

      @Override
      public Optional<BookingCheckoutSnapshot> lockById(UUID bookingId) {
        return Objects.requireNonNull(writeTx.execute(status -> adapter.lockById(bookingId)));
      }

      @Override
      public boolean confirmPayment(UUID bookingId, Instant now) {
        return Boolean.TRUE.equals(
            writeTx.execute(status -> adapter.confirmPayment(bookingId, now)));
      }

      @Override
      public Optional<BookingCheckoutSnapshot> findById(UUID bookingId) {
        return Objects.requireNonNull(readOnlyTx.execute(status -> adapter.findById(bookingId)));
      }

      @Override
      public boolean updateStayStatus(UUID bookingId, String status, Instant updatedAt) {
        Boolean result =
            writeTx.execute(txStatus -> adapter.updateStayStatus(bookingId, status, updatedAt));
        return Boolean.TRUE.equals(result);
      }
    };
  }
}
