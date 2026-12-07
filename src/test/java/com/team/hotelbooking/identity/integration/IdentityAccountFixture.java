package com.team.hotelbooking.identity.integration;

import com.team.hotelbooking.identity.application.port.PasswordHasher;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

final class IdentityAccountFixture {
  // Chụp giờ một lần để JWT hợp lệ với decoder dùng giờ hệ thống; Clock nghiệp vụ giữ nguyên mốc
  // này.
  static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);
  static final String PASSWORD = "old-password";
  private final JdbcTemplate jdbc;
  private final String passwordHash;

  IdentityAccountFixture(JdbcTemplate jdbc, PasswordHasher passwords) {
    this.jdbc = jdbc;
    passwordHash = passwords.hash(PASSWORD);
  }

  void verifiedUser(UUID id, String phone, String... roleKeys) {
    jdbc.update(
        """
        INSERT INTO users (id, email, password_hash, full_name, phone, status,
                           email_verified_at, auth_version, version)
        VALUES (?, ?, ?, 'Tài khoản kiểm thử bảo mật', ?, 'active', ?, 3, 0)
        """,
        id,
        email(id),
        passwordHash,
        phone,
        Timestamp.from(NOW.minusSeconds(3600)));
    for (String roleKey : roleKeys) {
      int assignments =
          jdbc.update(
              """
          INSERT INTO user_roles (user_id, role_id)
          SELECT ?, id FROM roles WHERE role_key = ?
          """,
              id,
              roleKey);
      if (assignments != 1) {
        throw new IllegalStateException("Thiếu vai trò fixture: " + roleKey);
      }
    }
  }

  void removeUsers(UUID... ids) {
    for (UUID id : ids) {
      jdbc.update("DELETE FROM user_status_changes WHERE user_id = ? OR actor_id = ?", id, id);
    }
    for (UUID id : ids) {
      jdbc.update("DELETE FROM email_verification_tokens WHERE user_id = ?", id);
      jdbc.update("DELETE FROM password_reset_tokens WHERE user_id = ?", id);
      jdbc.update("DELETE FROM refresh_tokens WHERE user_id = ?", id);
      jdbc.update("DELETE FROM user_roles WHERE user_id = ?", id);
      jdbc.update("DELETE FROM users WHERE id = ?", id);
    }
  }

  static String email(UUID id) {
    return id + "@identity-priority.test";
  }
}
