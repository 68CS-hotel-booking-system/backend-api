package com.team.hotelbooking.identity.application.usecase.impl;

import com.team.hotelbooking.identity.application.command.LoginCommand;
import com.team.hotelbooking.identity.application.port.LoginAttemptThrottle;
import com.team.hotelbooking.identity.application.port.PasswordHasher;
import com.team.hotelbooking.identity.application.result.LoginResult;
import com.team.hotelbooking.identity.application.usecase.LoginUseCase;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.identity.domain.model.User;
import com.team.hotelbooking.identity.domain.repository.UserRepository;
import java.util.Objects;

public class LoginService implements LoginUseCase {

  private final UserRepository users;
  private final PasswordHasher passwords;
  private final LoginSessionIssuer sessionIssuer;
  private final String dummyPasswordHash;
  private final LoginAttemptThrottle throttle;

  public LoginService(
      UserRepository users,
      PasswordHasher passwords,
      LoginSessionIssuer sessionIssuer,
      String dummyPasswordHash) {
    this(users, passwords, sessionIssuer, dummyPasswordHash, LoginAttemptThrottle.NOOP);
  }

  public LoginService(
      UserRepository users,
      PasswordHasher passwords,
      LoginSessionIssuer sessionIssuer,
      String dummyPasswordHash,
      LoginAttemptThrottle throttle) {
    this.users = users;
    this.passwords = passwords;
    this.sessionIssuer = sessionIssuer;
    this.dummyPasswordHash = dummyPasswordHash;
    this.throttle = Objects.requireNonNull(throttle, "throttle is required.");
  }

  @Override
  public LoginResult execute(LoginCommand command) {
    if (command.password() == null || command.password().isBlank()) {
      throw IdentityException.invalid("Mật khẩu không được để trống.");
    }

    String email = User.normalizeEmail(command.email());
    String clientIp = command.clientIp();

    throttle.ensureAllowed(clientIp, email);

    User found = users.findByEmail(email).orElse(null);

    String encoded = found == null ? dummyPasswordHash : found.passwordHash();

    boolean matches = passwords.matches(command.password(), encoded);

    if (found == null || !matches) {
      throttle.recordFailure(clientIp, email);
      throw new IdentityException(IdentityErrorCode.INVALID_CREDENTIALS);
    }

    User current =
        users
            .findByIdForUpdate(found.id())
            .orElseThrow(
                () -> {
                  throttle.recordFailure(clientIp, email);
                  return new IdentityException(IdentityErrorCode.INVALID_CREDENTIALS);
                });

    if (!current.passwordHash().equals(found.passwordHash())) {
      throttle.recordFailure(clientIp, email);
      throw new IdentityException(IdentityErrorCode.INVALID_CREDENTIALS);
    }

    LoginResult result = sessionIssuer.issue(current, command.rememberMe());
    throttle.clear(clientIp, email);
    return result;
  }
}
