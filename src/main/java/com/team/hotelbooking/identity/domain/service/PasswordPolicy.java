package com.team.hotelbooking.identity.domain.service;

import com.team.hotelbooking.identity.domain.exception.IdentityException;

public final class PasswordPolicy {

  public static final int MIN_LENGTH = 8;
  public static final int MAX_LENGTH = 128;

  private PasswordPolicy() {}

  public static void validateNewPassword(String password) {
    if (password == null
        || password.length() < MIN_LENGTH
        || password.length() > MAX_LENGTH
        || password.isBlank()) {

      throw IdentityException.invalid(
          "Mật khẩu phải có từ 8 đến 128 ký tự và không được chỉ chứa khoảng trắng.");
    }
  }
}
