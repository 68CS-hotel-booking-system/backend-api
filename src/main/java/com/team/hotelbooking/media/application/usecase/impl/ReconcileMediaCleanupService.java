package com.team.hotelbooking.media.application.usecase.impl;

import com.team.hotelbooking.media.application.port.ObjectStorage;
import com.team.hotelbooking.media.domain.model.MediaCleanupTask;
import com.team.hotelbooking.media.domain.model.MediaObject;
import com.team.hotelbooking.media.domain.repository.MediaCleanupTaskRepository;
import com.team.hotelbooking.media.domain.repository.MediaRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

public final class ReconcileMediaCleanupService {

  private static final Logger log = LoggerFactory.getLogger(ReconcileMediaCleanupService.class);
  private static final int MAX_BACKOFF_MULTIPLIER = 6;

  private final MediaRepository media;
  private final MediaCleanupTaskRepository cleanupTasks;
  private final ObjectStorage storage;
  private final Clock clock;
  private final Duration retryDelay;
  private final Duration stalePendingAge;
  private final Duration adoptedGraceWindow;
  private final TransactionTemplate writeTx;
  private final TransactionTemplate readTx;

  public ReconcileMediaCleanupService(
      MediaRepository media,
      MediaCleanupTaskRepository cleanupTasks,
      ObjectStorage storage,
      Clock clock,
      Duration retryDelay,
      Duration stalePendingAge,
      Duration adoptedGraceWindow,
      PlatformTransactionManager transactionManager) {
    this.media = Objects.requireNonNull(media, "media is required.");
    this.cleanupTasks = Objects.requireNonNull(cleanupTasks, "cleanupTasks is required.");
    this.storage = Objects.requireNonNull(storage, "storage is required.");
    this.clock = Objects.requireNonNull(clock, "clock is required.");
    this.retryDelay = requirePositive(retryDelay, "retryDelay");
    this.stalePendingAge = requirePositive(stalePendingAge, "stalePendingAge");
    this.adoptedGraceWindow = requirePositive(adoptedGraceWindow, "adoptedGraceWindow");

    this.writeTx = new TransactionTemplate(transactionManager);
    this.writeTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

    this.readTx = new TransactionTemplate(transactionManager);
    this.readTx.setReadOnly(true);
    this.readTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  public int reconcileDue(int batchSize) {
    if (batchSize <= 0) {
      return 0;
    }

    Instant now = clock.instant();
    writeTx.executeWithoutResult(
        status ->
            cleanupTasks.adoptStalePendingMedia(
                now.minus(stalePendingAge), now, now, now.plus(adoptedGraceWindow), batchSize));

    List<MediaCleanupTask> dueTasks =
        Objects.requireNonNull(
            readTx.execute(status -> cleanupTasks.findDuePending(now, batchSize)));

    int reconciledCount = 0;
    for (MediaCleanupTask task : dueTasks) {
      if (reconcileOne(task)) {
        reconciledCount++;
      }
    }
    return reconciledCount;
  }

  private boolean reconcileOne(MediaCleanupTask task) {
    var currentMedia = readTx.execute(status -> media.findById(task.mediaObjectId()));
    if (currentMedia == null || currentMedia.isEmpty()) {
      Instant now = clock.instant();
      writeTx.executeWithoutResult(
          status -> cleanupTasks.markCompleted(task.mediaObjectId(), task.attemptCount(), now));
      return true;
    }

    if (currentMedia.get().status() == MediaObject.Status.READY) {
      Instant now = clock.instant();
      writeTx.executeWithoutResult(
          status -> cleanupTasks.markCompleted(task.mediaObjectId(), task.attemptCount(), now));
      return true;
    }

    int nextAttemptCount = task.attemptCount() + 1;
    try {
      // Thực hiện DELETE ngoài transaction DB để không giữ kết nối trong lúc gọi storage.
      storage.delete(task.objectKey());
    } catch (RuntimeException error) {
      Instant failedAt = clock.instant();
      int multiplier = Math.min(nextAttemptCount, MAX_BACKOFF_MULTIPLIER);
      Instant nextAttemptAt = failedAt.plus(retryDelay.multipliedBy(multiplier));
      String errorSummary = error.getClass().getSimpleName() + ": " + error.getMessage();
      log.warn(
          "Chưa thể dọn object media {} ở lần thử {}, sẽ thử lại lúc {}: {}",
          task.mediaObjectId(),
          nextAttemptCount,
          nextAttemptAt,
          errorSummary);
      writeTx.executeWithoutResult(
          status ->
              cleanupTasks.markRescheduled(
                  task.mediaObjectId(), nextAttemptCount, nextAttemptAt, failedAt, errorSummary));
      return false;
    }

    Instant afterDelete = clock.instant();
    if (afterDelete.isBefore(task.reconcileUntil())) {
      Instant candidateNext = afterDelete.plus(retryDelay);
      Instant nextAttemptAt =
          candidateNext.isAfter(task.reconcileUntil()) ? task.reconcileUntil() : candidateNext;
      writeTx.executeWithoutResult(
          status ->
              cleanupTasks.markRescheduled(
                  task.mediaObjectId(),
                  nextAttemptCount,
                  nextAttemptAt,
                  afterDelete,
                  "Awaiting final reconciliation pass after uncertain upload grace window"));
      return false;
    }

    writeTx.executeWithoutResult(
        status -> {
          var latest = media.findById(task.mediaObjectId());
          if (latest.isPresent() && latest.get().status() == MediaObject.Status.PENDING) {
            media.markDeleted(task.mediaObjectId(), afterDelete);
          }
          cleanupTasks.markCompleted(task.mediaObjectId(), nextAttemptCount, afterDelete);
        });
    return true;
  }

  private static Duration requirePositive(Duration value, String name) {
    if (value == null || value.isZero() || value.isNegative()) {
      throw new IllegalArgumentException(name + " must be positive.");
    }
    return value;
  }
}
