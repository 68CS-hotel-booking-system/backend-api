package com.team.hotelbooking.identity.application.usecase.impl;

import com.team.hotelbooking.identity.domain.model.User;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

final class IdentityTestFixtures {
  static final Instant NOW = Instant.parse("2026-12-06T07:30:00Z");
  static final UUID USER_ID = UUID.fromString("1d000000-0000-4000-8000-000000000001");

  private IdentityTestFixtures() {}

  static User activeUser() {
    return User.register(
            USER_ID,
            "guest@example.com",
            "old-password-hash",
            "Khách thử",
            "0912345678",
            NOW.minusSeconds(3600))
        .verifyEmail(NOW.minusSeconds(1800));
  }

  static User userWithStatus(User.Status status) {
    return userWithStatus(activeUser(), status);
  }

  static User activeUser(UUID id, Set<String> roles) {
    User user = activeUser();
    return new User(
        id,
        user.email(),
        user.passwordHash(),
        user.fullName(),
        user.phone(),
        user.status(),
        user.emailVerifiedAt(),
        roles,
        user.createdAt(),
        user.updatedAt(),
        user.authVersion(),
        user.version());
  }

  static User userWithStatus(User user, User.Status status) {
    return new User(
        user.id(),
        user.email(),
        user.passwordHash(),
        user.fullName(),
        user.phone(),
        status,
        status == User.Status.PENDING ? null : user.emailVerifiedAt(),
        user.roles(),
        user.createdAt(),
        user.updatedAt(),
        user.authVersion(),
        user.version());
  }
}
