package com.team.hotelbooking.identity.application.port;

public interface LoginAttemptThrottle {

  LoginAttemptThrottle NOOP =
      new LoginAttemptThrottle() {
        @Override
        public void ensureAllowed(String clientIp, String normalizedEmail) {}

        @Override
        public void recordFailure(String clientIp, String normalizedEmail) {}

        @Override
        public void clear(String clientIp, String normalizedEmail) {}
      };

  void ensureAllowed(String clientIp, String normalizedEmail);

  void recordFailure(String clientIp, String normalizedEmail);

  void clear(String clientIp, String normalizedEmail);
}
