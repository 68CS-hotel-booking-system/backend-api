package com.team.hotelbooking.media.domain.model;

import java.time.Instant;
import java.util.UUID;

public record MediaCleanupTask(
    UUID mediaObjectId,
    String objectKey,
    Status status,
    int attemptCount,
    Instant nextAttemptAt,
    Instant reconcileUntil,
    String lastError,
    Instant createdAt,
    Instant updatedAt,
    Instant completedAt) {

  public enum Status {
    PENDING,
    COMPLETED
  }
}
