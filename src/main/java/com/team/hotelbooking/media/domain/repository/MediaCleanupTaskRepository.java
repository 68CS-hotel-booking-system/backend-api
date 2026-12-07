package com.team.hotelbooking.media.domain.repository;

import com.team.hotelbooking.media.domain.model.MediaCleanupTask;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface MediaCleanupTaskRepository {

  void enqueue(
      UUID mediaObjectId,
      String objectKey,
      Instant now,
      Instant nextAttemptAt,
      Instant reconcileUntil,
      String lastError);

  int adoptStalePendingMedia(
      Instant createdBefore, Instant now, Instant nextAttemptAt, Instant reconcileUntil, int limit);

  List<MediaCleanupTask> findDuePending(Instant now, int limit);

  void markRescheduled(
      UUID mediaObjectId, int attemptCount, Instant nextAttemptAt, Instant now, String lastError);

  void markCompleted(UUID mediaObjectId, int attemptCount, Instant completedAt);
}
