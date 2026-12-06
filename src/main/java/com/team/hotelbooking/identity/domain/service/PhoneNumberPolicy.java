package com.team.hotelbooking.identity.domain.service;

import com.team.hotelbooking.identity.domain.exception.IdentityException;
import java.util.List;

public final class PhoneNumberPolicy {

  private PhoneNumberPolicy() {}

  public static String normalize(String raw) {
    if (raw == null || raw.isBlank()) {
      throw IdentityException.invalid("Số điện thoại không được để trống.");
    }
    String value = raw.trim();
    if (raw.length() > 30 || !value.matches("[+0-9 ().-]+")) {
      throw IdentityException.invalid(
          "Số điện thoại chỉ được chứa chữ số, mã quốc gia và dấu phân cách thông thường.");
    }
    String phone = value.replaceAll("[ ().-]", "");
    if (phone.startsWith("00")) {
      phone = "+" + phone.substring(2);
    } else if (phone.startsWith("0")) {
      phone = "+84" + phone.substring(1);
    } else if (phone.matches("[35789][0-9]{8}")) {
      phone = "+84" + phone;
    } else if (phone.matches("84[0-9]+")) {
      phone = "+" + phone;
    }

    for (String prefix : List.of("+84", "+82", "+81")) {
      if (phone.startsWith(prefix + "0")) {
        phone = prefix + phone.substring(prefix.length() + 1);
      }
    }
    if (!phone.matches("\\+[1-9][0-9]{7,14}")) {
      throw IdentityException.invalid(
          "Nhập đầy đủ số điện thoại; số nước ngoài cần có mã quốc gia, ví dụ +1.");
    }
    if (phone.startsWith("+84") && !phone.matches("\\+84(?:[35789][0-9]{8}|2[0-9]{9})")) {
      throw IdentityException.invalid(
          "Số Việt Nam cần 10 chữ số, bắt đầu bằng 03, 05, 07, 08, 09; số cố định bắt đầu bằng 02 và có 11 chữ số.");
    }
    if (phone.startsWith("+1") && !phone.matches("\\+1[2-9][0-9]{2}[2-9][0-9]{6}")) {
      throw IdentityException.invalid(
          "Số thuộc mã +1 cần 10 chữ số sau mã quốc gia và đầu số hợp lệ.");
    }
    if (phone.startsWith("+82") && !phone.matches("\\+82[1-9][0-9]{7,9}")) {
      throw IdentityException.invalid("Số Hàn Quốc cần 8–10 chữ số sau mã +82, bỏ số 0 đầu.");
    }
    if (phone.startsWith("+81") && !phone.matches("\\+81[1-9][0-9]{8,9}")) {
      throw IdentityException.invalid("Số Nhật Bản cần 9–10 chữ số sau mã +81, bỏ số 0 đầu.");
    }
    return phone;
  }
}
