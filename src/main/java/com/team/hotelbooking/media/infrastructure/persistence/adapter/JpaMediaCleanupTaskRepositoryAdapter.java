package com.team.hotelbooking.media.infrastructure.persistence.adapter;

import com.team.hotelbooking.media.domain.model.MediaCleanupTask;
import com.team.hotelbooking.media.domain.repository.MediaCleanupTaskRepository;
import com.team.hotelbooking.media.infrastructure.persistence.entity.MediaCleanupTaskJpaEntity;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JpaMediaCleanupTaskRepositoryAdapter implements MediaCleanupTaskRepository {

  private final EntityManager entityManager;

  @Override
  public void enqueue(
      UUID mediaObjectId,
      String objectKey,
      Instant now,
      Instant nextAttemptAt,
      Instant reconcileUntil,
      String lastError) {
    entityManager
        .createNativeQuery(
            """
            INSERT INTO media_cleanup_tasks (
                media_object_id,
                object_key,
                status,
                attempt_count,
                next_attempt_at,
                reconcile_until,
                last_error,
                created_at,
                updated_at,
                completed_at
            )
            VALUES (
                :mediaObjectId,
                :objectKey,
                'PENDING',
                0,
                :nextAttemptAt,
                :reconcileUntil,
                :lastError,
                :now,
                :now,
                NULL
            )
            ON CONFLICT (media_object_id) DO NOTHING
            """)
        .setParameter("mediaObjectId", mediaObjectId)
        .setParameter("objectKey", objectKey)
        .setParameter("nextAttemptAt", Timestamp.from(nextAttemptAt))
        .setParameter("reconcileUntil", Timestamp.from(reconcileUntil))
        .setParameter("lastError", truncateError(lastError))
        .setParameter("now", Timestamp.from(now))
        .executeUpdate();
  }

  @Override
  public int adoptStalePendingMedia(
      Instant createdBefore,
      Instant now,
      Instant nextAttemptAt,
      Instant reconcileUntil,
      int limit) {
    if (limit <= 0) {
      return 0;
    }
    return entityManager
        .createNativeQuery(
            """
            INSERT INTO media_cleanup_tasks (
                media_object_id,
                object_key,
                status,
                attempt_count,
                next_attempt_at,
                reconcile_until,
                last_error,
                created_at,
                updated_at,
                completed_at
            )
            SELECT
                m.id,
                m.object_key,
                'PENDING',
                0,
                :nextAttemptAt,
                :reconcileUntil,
                'Adopted stale PENDING media upload for reconciliation',
                :now,
                :now,
                NULL
            FROM media_objects m
            LEFT JOIN media_cleanup_tasks t ON t.media_object_id = m.id
            WHERE m.status = 'PENDING'
              AND m.created_at < :createdBefore
              AND t.media_object_id IS NULL
            ORDER BY m.created_at ASC
            LIMIT :limit
            ON CONFLICT (media_object_id) DO NOTHING
            """)
        .setParameter("createdBefore", Timestamp.from(createdBefore))
        .setParameter("nextAttemptAt", Timestamp.from(nextAttemptAt))
        .setParameter("reconcileUntil", Timestamp.from(reconcileUntil))
        .setParameter("now", Timestamp.from(now))
        .setParameter("limit", limit)
        .executeUpdate();
  }

  @Override
  public List<MediaCleanupTask> findDuePending(Instant now, int limit) {
    if (limit <= 0) {
      return List.of();
    }
    List<MediaCleanupTaskJpaEntity> entities =
        entityManager
            .createQuery(
                """
                select t
                from MediaCleanupTaskJpaEntity t
                where t.status = 'PENDING'
                  and t.nextAttemptAt <= :now
                order by t.nextAttemptAt asc, t.createdAt asc
                """,
                MediaCleanupTaskJpaEntity.class)
            .setParameter("now", now)
            .setMaxResults(limit)
            .getResultList();

    return entities.stream()
        .map(
            entity ->
                new MediaCleanupTask(
                    entity.getMediaObjectId(),
                    entity.getObjectKey(),
                    MediaCleanupTask.Status.valueOf(entity.getStatus()),
                    entity.getAttemptCount(),
                    entity.getNextAttemptAt(),
                    entity.getReconcileUntil(),
                    entity.getLastError(),
                    entity.getCreatedAt(),
                    entity.getUpdatedAt(),
                    entity.getCompletedAt()))
        .toList();
  }

  @Override
  public void markRescheduled(
      UUID mediaObjectId, int attemptCount, Instant nextAttemptAt, Instant now, String lastError) {
    entityManager
        .createQuery(
            """
            update MediaCleanupTaskJpaEntity t
            set t.attemptCount = :attemptCount,
                t.nextAttemptAt = :nextAttemptAt,
                t.updatedAt = :now,
                t.lastError = :lastError
            where t.mediaObjectId = :id
              and t.status = 'PENDING'
            """)
        .setParameter("attemptCount", attemptCount)
        .setParameter("nextAttemptAt", nextAttemptAt)
        .setParameter("now", now)
        .setParameter("lastError", truncateError(lastError))
        .setParameter("id", mediaObjectId)
        .executeUpdate();
  }

  @Override
  public void markCompleted(UUID mediaObjectId, int attemptCount, Instant completedAt) {
    entityManager
        .createQuery(
            """
            update MediaCleanupTaskJpaEntity t
            set t.status = 'COMPLETED',
                t.attemptCount = :attemptCount,
                t.updatedAt = :completedAt,
                t.completedAt = :completedAt,
                t.lastError = null
            where t.mediaObjectId = :id
              and t.status = 'PENDING'
            """)
        .setParameter("attemptCount", attemptCount)
        .setParameter("completedAt", completedAt)
        .setParameter("id", mediaObjectId)
        .executeUpdate();
  }

  private static String truncateError(String error) {
    if (error == null || error.isBlank()) {
      return null;
    }
    String clean = error.replaceAll("\\p{Cntrl}", " ").trim();
    return clean.length() > 500 ? clean.substring(0, 500) : clean;
  }
}
