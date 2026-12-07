package com.team.hotelbooking.booking.infrastructure.persistence.repository;

import com.team.hotelbooking.booking.infrastructure.persistence.entity.BookingJpaEntity;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingJpaRepository extends JpaRepository<BookingJpaEntity, UUID> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select b from BookingJpaEntity b where b.id = :id")
  Optional<BookingJpaEntity> lockById(@Param("id") UUID id);

  Optional<BookingJpaEntity> findByIdAndCustomerId(UUID id, UUID customerId);

  Optional<BookingJpaEntity> findByCustomerIdAndIdempotencyKey(
      UUID customerId, String idempotencyKey);

  Optional<BookingJpaEntity> findByIdAndHotelId(UUID id, UUID hotelId);

  Page<BookingJpaEntity> findByCustomerId(UUID customerId, Pageable pageable);

  Page<BookingJpaEntity> findByCustomerIdAndStatus(
      UUID customerId, BookingJpaEntity.DbStatus status, Pageable pageable);

  Page<BookingJpaEntity> findByHotelId(UUID hotelId, Pageable pageable);

  Page<BookingJpaEntity> findByHotelIdAndStatus(
      UUID hotelId, BookingJpaEntity.DbStatus status, Pageable pageable);

  @org.springframework.data.jpa.repository.Query(
      """
      select b.id from BookingJpaEntity b
      where b.status = :status
        and b.expiresAt is not null
        and b.expiresAt <= :now
      order by b.expiresAt asc
      """)
  java.util.List<UUID> findExpiredBookingIdsByStatus(
      @org.springframework.data.repository.query.Param("status") BookingJpaEntity.DbStatus status,
      @org.springframework.data.repository.query.Param("now") java.time.Instant now,
      Pageable pageable);

  @org.springframework.data.jpa.repository.Modifying
  @org.springframework.data.jpa.repository.Query(
      """
      UPDATE BookingJpaEntity b
      SET b.status = :status, b.updatedAt = :updatedAt
      WHERE b.id = :bookingId
      """)
  int updateStatus(
      @org.springframework.data.repository.query.Param("bookingId") UUID bookingId,
      @org.springframework.data.repository.query.Param("status") BookingJpaEntity.DbStatus status,
      @org.springframework.data.repository.query.Param("updatedAt") java.time.Instant updatedAt);
}
