package com.team.hotelbooking.pricing.domain.service;

import com.team.hotelbooking.pricing.domain.exception.PricingException;
import com.team.hotelbooking.pricing.domain.model.PriceSource;
import com.team.hotelbooking.pricing.domain.model.StayQuote.NightlyPrice;
import com.team.hotelbooking.shared.time.BusinessTime;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * PR-02, dùng chung cho báo giá một khách sạn (CalculateStayQuoteService) và tra giá theo lô cho
 * tìm kiếm (ListNightlyRatesService) để hai nơi không tự tính giá khác nhau:
 *
 * <ul>
 *   <li>Giá một đêm = giá riêng trong room_rates nếu có, nếu không thì base_price của loại phòng.
 *   <li>Đêm có giá ≤ 0 là chưa có giá bán hợp lệ; loại phòng đó không bán được cho kỳ lưu trú.
 * </ul>
 */
public final class NightlyPriceResolver {

  public static final int MAX_STAY_NIGHTS = 30;

  private NightlyPriceResolver() {}

  // Giá riêng không hợp lệ không được thay bằng giá cơ bản.
  public static EffectivePrice resolveNight(long basePrice, Long customRate) {
    long amount = customRate != null ? customRate : basePrice;
    if (amount <= 0L) {
      return new EffectivePrice(null, PriceSource.NONE);
    }
    return new EffectivePrice(amount, customRate != null ? PriceSource.RATE : PriceSource.BASE);
  }

  public record EffectivePrice(Long amount, PriceSource source) {}

  public static void validateStay(LocalDate checkIn, LocalDate checkOut, LocalDate today) {
    validateStay(checkIn, checkOut, today, today);
  }

  public static void validateStay(
      LocalDate checkIn, LocalDate checkOut, LocalDate today, LocalDate earliestCheckIn) {
    if (checkIn == null || checkOut == null) {
      throw PricingException.invalidDateRange("Ngày nhận và trả phòng không được để trống.");
    }

    if (checkIn.isBefore(today)) {
      throw PricingException.invalidDateRange("Ngày nhận phòng không được ở trong quá khứ.");
    }

    if (earliestCheckIn != null && checkIn.isBefore(earliestCheckIn)) {
      throw PricingException.invalidDateRange(BusinessTime.SAME_DAY_CUTOFF_MESSAGE);
    }

    if (!checkOut.isAfter(checkIn)) {
      throw PricingException.invalidDateRange(
          "Ngày trả phòng phải sau ngày nhận phòng ít nhất 1 đêm.");
    }

    long stayNights = ChronoUnit.DAYS.between(checkIn, checkOut);
    if (stayNights > MAX_STAY_NIGHTS) {
      throw PricingException.maxStayExceeded("Thời gian lưu trú tối đa là 30 đêm.");
    }
  }

  // Dừng ở đêm đầu tiên chưa có giá hợp lệ; khi đó danh sách giá không đủ kỳ lưu trú.
  public static Resolution resolve(
      long basePrice, Map<LocalDate, Long> dailyAmounts, LocalDate checkIn, LocalDate checkOut) {
    List<NightlyPrice> nightlyPrices = new ArrayList<>();
    for (LocalDate date = checkIn; date.isBefore(checkOut); date = date.plusDays(1)) {
      EffectivePrice price = resolveNight(basePrice, dailyAmounts.get(date));
      if (price.amount() == null) {
        return new Resolution(List.copyOf(nightlyPrices), date);
      }
      nightlyPrices.add(new NightlyPrice(date, price.amount()));
    }
    return new Resolution(List.copyOf(nightlyPrices), null);
  }

  public record Resolution(List<NightlyPrice> nightlyPrices, LocalDate firstUnpricedNight) {

    public boolean sellable() {
      return firstUnpricedNight == null;
    }

    public long totalAmount() {
      return nightlyPrices.stream().mapToLong(NightlyPrice::unitPrice).sum();
    }
  }
}
