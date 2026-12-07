package com.team.hotelbooking.identity.infrastructure.security;

import com.team.hotelbooking.identity.application.port.LoginAttemptThrottle;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public class SlidingWindowLoginAttemptThrottle implements LoginAttemptThrottle {

  private static final int MAX_TRACKED_BUCKETS = 10_000;

  private final Clock clock;
  private final int maxFailedAttempts;
  private final Duration window;
  private final ConcurrentHashMap<String, Deque<Instant>> failures = new ConcurrentHashMap<>();

  public SlidingWindowLoginAttemptThrottle(Clock clock, int maxFailedAttempts, Duration window) {
    if (maxFailedAttempts <= 0) {
      throw new IllegalArgumentException("maxFailedAttempts must be positive.");
    }
    if (window == null || window.isZero() || window.isNegative()) {
      throw new IllegalArgumentException("window must be positive.");
    }
    this.clock = Objects.requireNonNull(clock, "clock is required.");
    this.maxFailedAttempts = maxFailedAttempts;
    this.window = window;
  }

  @Override
  public void ensureAllowed(String clientIp, String normalizedEmail) {
    String key = bucketKey(clientIp, normalizedEmail);
    Instant cutoff = clock.instant().minus(window);
    AtomicBoolean blocked = new AtomicBoolean(false);

    failures.computeIfPresent(
        key,
        (ignored, timestamps) -> {
          pruneExpired(timestamps, cutoff);
          if (timestamps.isEmpty()) {
            return null;
          }
          if (timestamps.size() >= maxFailedAttempts) {
            blocked.set(true);
          }
          return timestamps;
        });

    if (blocked.get()) {
      throw new IdentityException(IdentityErrorCode.RATE_LIMIT_EXCEEDED);
    }
  }

  @Override
  public void recordFailure(String clientIp, String normalizedEmail) {
    Instant now = clock.instant();
    Instant cutoff = now.minus(window);
    if (failures.size() >= MAX_TRACKED_BUCKETS) {
      evictExpiredBuckets(cutoff);
    }
    String key = bucketKey(clientIp, normalizedEmail);
    failures.compute(
        key,
        (ignored, existing) -> {
          Deque<Instant> timestamps = existing == null ? new ArrayDeque<>() : existing;
          pruneExpired(timestamps, cutoff);
          timestamps.addLast(now);
          return timestamps;
        });
  }

  @Override
  public void clear(String clientIp, String normalizedEmail) {
    failures.remove(bucketKey(clientIp, normalizedEmail));
  }

  private void evictExpiredBuckets(Instant cutoff) {
    for (String key : failures.keySet()) {
      failures.computeIfPresent(
          key,
          (ignored, timestamps) -> {
            pruneExpired(timestamps, cutoff);
            return timestamps.isEmpty() ? null : timestamps;
          });
    }
  }

  private static void pruneExpired(Deque<Instant> timestamps, Instant cutoff) {
    while (!timestamps.isEmpty() && !timestamps.peekFirst().isAfter(cutoff)) {
      timestamps.removeFirst();
    }
  }

  private static String bucketKey(String clientIp, String normalizedEmail) {
    String ip =
        (clientIp == null || clientIp.isBlank())
            ? "unknown"
            : clientIp.trim().toLowerCase(Locale.ROOT);
    String email =
        (normalizedEmail == null || normalizedEmail.isBlank())
            ? ""
            : normalizedEmail.trim().toLowerCase(Locale.ROOT);
    return ip + "\u0000" + email;
  }
}
