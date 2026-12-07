package com.team.hotelbooking.hotel.domain.model;

import com.team.hotelbooking.hotel.domain.exception.HotelErrorCode;
import com.team.hotelbooking.hotel.domain.exception.HotelException;

public record CancellationPolicy(
    Type type, int freeCancellationHours, int partialRefundHours, int partialRefundPercent) {

  public static final int DEFAULT_FLEXIBLE_HOURS = 24;
  public static final int DEFAULT_MODERATE_FREE_HOURS = 168;
  public static final int DEFAULT_MODERATE_PARTIAL_HOURS = 48;
  public static final int DEFAULT_MODERATE_PARTIAL_PERCENT = 50;
  private static final int MAX_HOURS = 720;

  public enum Type {
    FLEXIBLE,
    MODERATE,
    NON_REFUNDABLE
  }

  public CancellationPolicy {
    if (type == null) {
      throw invalid("Loại chính sách hủy không được để trống.");
    }
    switch (type) {
      case FLEXIBLE -> {
        if (freeCancellationHours < 1 || freeCancellationHours > MAX_HOURS) {
          throw invalid("Số giờ hủy miễn phí cho chính sách Linh hoạt phải từ 1 đến 720 giờ.");
        }
        if (partialRefundHours != 0 || partialRefundPercent != 0) {
          throw invalid("Chính sách Linh hoạt không hỗ trợ bậc hoàn tiền một phần.");
        }
      }
      case MODERATE -> {
        if (freeCancellationHours < 2 || freeCancellationHours > MAX_HOURS) {
          throw invalid("Số giờ hủy miễn phí cho chính sách Theo bậc phải từ 2 đến 720 giờ.");
        }
        if (partialRefundHours < 1 || partialRefundHours >= freeCancellationHours) {
          throw invalid(
              "Số giờ hoàn một phần phải từ 1 giờ trở lên và nhỏ hơn số giờ hủy miễn phí.");
        }
        if (partialRefundPercent < 1 || partialRefundPercent > 99) {
          throw invalid("Phần trăm hoàn một phần phải nằm trong khoảng 1% đến 99%.");
        }
      }
      case NON_REFUNDABLE -> {
        if (freeCancellationHours != 0 || partialRefundHours != 0 || partialRefundPercent != 0) {
          throw invalid("Chính sách Không hoàn tiền không cho phép cấu hình giờ hoặc % hoàn.");
        }
      }
    }
  }

  public static CancellationPolicy defaultFlexible() {
    return new CancellationPolicy(Type.FLEXIBLE, DEFAULT_FLEXIBLE_HOURS, 0, 0);
  }

  public static CancellationPolicy of(
      Type type, Integer freeHours, Integer partialHours, Integer partialPercent) {
    if (type == null) {
      throw invalid("Loại chính sách hủy không được để trống.");
    }
    return switch (type) {
      case FLEXIBLE ->
          new CancellationPolicy(
              Type.FLEXIBLE, freeHours == null ? DEFAULT_FLEXIBLE_HOURS : freeHours, 0, 0);
      case MODERATE ->
          new CancellationPolicy(
              Type.MODERATE,
              freeHours == null ? DEFAULT_MODERATE_FREE_HOURS : freeHours,
              partialHours == null ? DEFAULT_MODERATE_PARTIAL_HOURS : partialHours,
              partialPercent == null ? DEFAULT_MODERATE_PARTIAL_PERCENT : partialPercent);
      case NON_REFUNDABLE -> {
        int resolvedFree = freeHours == null ? 0 : freeHours;
        int resolvedPartialHours = partialHours == null ? 0 : partialHours;
        int resolvedPartialPercent = partialPercent == null ? 0 : partialPercent;
        yield new CancellationPolicy(
            Type.NON_REFUNDABLE, resolvedFree, resolvedPartialHours, resolvedPartialPercent);
      }
    };
  }

  public static CancellationPolicy parse(
      String rawType, Integer freeHours, Integer partialHours, Integer partialPercent) {
    if (rawType == null || rawType.isBlank()) {
      throw invalid("Loại chính sách hủy không được để trống.");
    }
    Type parsed;
    try {
      parsed = Type.valueOf(rawType.trim().toUpperCase(java.util.Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      throw invalid("Loại chính sách hủy phải là FLEXIBLE, MODERATE hoặc NON_REFUNDABLE.");
    }
    return of(parsed, freeHours, partialHours, partialPercent);
  }

  private static HotelException invalid(String message) {
    return new HotelException(HotelErrorCode.VALIDATION_FAILED, message);
  }
}
