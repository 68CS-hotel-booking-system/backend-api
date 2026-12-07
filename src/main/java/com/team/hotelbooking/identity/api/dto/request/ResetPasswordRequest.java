package com.team.hotelbooking.identity.api.dto.request;

import com.team.hotelbooking.identity.domain.service.PasswordPolicy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResetPasswordRequest(
    @NotBlank @Size(max = 128) String token,
    @NotBlank
        @Size(
            min = PasswordPolicy.MIN_LENGTH,
            max = PasswordPolicy.MAX_LENGTH,
            message = "Mật khẩu mới phải có từ 8 đến 128 ký tự.")
        String newPassword) {

  @Override
  public String toString() {
    return "ResetPasswordRequest[token=REDACTED, newPassword=REDACTED]";
  }
}
