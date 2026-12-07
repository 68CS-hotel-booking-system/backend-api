package com.team.hotelbooking.media.application.usecase.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.team.hotelbooking.media.application.command.UploadHotelImageCommand;
import com.team.hotelbooking.media.application.port.HotelImageAccess;
import com.team.hotelbooking.media.application.port.ImageInspector;
import com.team.hotelbooking.media.application.port.ObjectStorage;
import com.team.hotelbooking.media.application.port.ObjectStorageException;
import com.team.hotelbooking.media.domain.model.MediaCleanupTask;
import com.team.hotelbooking.media.domain.model.MediaObject;
import com.team.hotelbooking.media.domain.repository.MediaCleanupTaskRepository;
import com.team.hotelbooking.media.domain.repository.MediaRepository;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

@DisplayName("NFR-013: Đối soát bền vững khi upload storage lỗi/timeout hoặc PUT hoàn tất muộn")
class ImageUploadAndCleanupReconciliationTests {

  private static final UUID ACTOR_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");
  private static final UUID HOTEL_ID = UUID.fromString("20000000-0000-4000-8000-000000000002");
  private static final Instant START = Instant.parse("2026-12-06T12:00:00Z");

  @Test
  @DisplayName(
      "Upload timeout xếp hàng đối soát bền vững, dọn sạch object commit muộn rồi mới đánh dấu DELETED")
  void shouldReconcileLateCommittedObjectAfterUploadTimeout() {
    // Given
    AtomicReference<Instant> now = new AtomicReference<>(START);
    Clock clock = mutableClock(now);
    InMemoryMediaRepository mediaRepo = new InMemoryMediaRepository();
    InMemoryCleanupTaskRepository taskRepo = new InMemoryCleanupTaskRepository(mediaRepo);
    Set<String> remoteObjects = new HashSet<>();
    AtomicInteger deleteCalls = new AtomicInteger();

    ObjectStorage storage =
        new ObjectStorage() {
          @Override
          public void upload(String objectKey, byte[] content, String contentType) {
            throw new ObjectStorageException("S3 PUT timed out after 30s", new RuntimeException());
          }

          @Override
          public void delete(String objectKey) {
            deleteCalls.incrementAndGet();
            remoteObjects.remove(objectKey);
          }

          @Override
          public URI createDownloadUrl(String objectKey, Duration ttl) {
            return URI.create("https://storage.test/" + objectKey);
          }
        };

    ImageUploadService uploadService =
        new ImageUploadService(
            mediaRepo,
            taskRepo,
            org.mockito.Mockito.mock(HotelImageAccess.class),
            bytes -> new ImageInspector.ImageInfo("image/png", "png"),
            storage,
            clock,
            "nfr-bucket",
            5_242_880L,
            Duration.ofSeconds(38));

    ReconcileMediaCleanupService reconciler =
        new ReconcileMediaCleanupService(
            mediaRepo,
            taskRepo,
            storage,
            clock,
            Duration.ofSeconds(10),
            Duration.ofMinutes(2),
            Duration.ofSeconds(38),
            noopTxManager());

    // When: upload bị timeout tại t=0
    assertThatThrownBy(
            () ->
                uploadService.execute(
                    new UploadHotelImageCommand(
                        ACTOR_ID, HOTEL_ID, "late-commit.png", new byte[] {1, 2, 3})))
        .isInstanceOf(ObjectStorageException.class);

    // Then: không gọi delete đồng bộ trong luồng lỗi, metadata giữ PENDING và có task bền vững
    assertThat(deleteCalls.get()).isZero();
    assertThat(mediaRepo.all()).hasSize(1);
    MediaObject pending = mediaRepo.all().get(0);
    assertThat(pending.status()).isEqualTo(MediaObject.Status.PENDING);
    assertThat(taskRepo.tasks).containsKey(pending.id());
    assertThat(taskRepo.tasks.get(pending.id()).status())
        .isEqualTo(MediaCleanupTask.Status.PENDING);

    // Lượt quét sớm tại t=+5s: chạy DELETE nhưng chưa kết thúc grace window -> vẫn giữ PENDING
    now.set(START.plusSeconds(5));
    assertThat(reconciler.reconcileDue(10)).isZero();
    assertThat(deleteCalls.get()).isEqualTo(1);
    assertThat(mediaRepo.findById(pending.id()).orElseThrow().status())
        .isEqualTo(MediaObject.Status.PENDING);

    // Mô phỏng PUT đến muộn hoàn tất trên kho tại t=+35s (sau lần DELETE sớm!)
    remoteObjects.add(pending.objectKey());
    assertThat(remoteObjects).containsExactly(pending.objectKey());

    // Lượt đối soát chốt sau grace window tại t=+39s -> xóa object commit muộn & đánh dấu DELETED
    now.set(START.plusSeconds(39));
    assertThat(reconciler.reconcileDue(10)).isEqualTo(1);
    assertThat(remoteObjects).isEmpty();
    assertThat(mediaRepo.findById(pending.id()).orElseThrow().status())
        .isEqualTo(MediaObject.Status.DELETED);
    assertThat(taskRepo.tasks.get(pending.id()).status())
        .isEqualTo(MediaCleanupTask.Status.COMPLETED);
  }

  @Test
  @DisplayName("Giữ task PENDING và retry khi storage DELETE lỗi tạm thời cho tới khi xóa được")
  void shouldKeepTaskPendingAndRetryWhenDeleteFailsTemporarily() {
    // Given
    AtomicReference<Instant> now = new AtomicReference<>(START);
    Clock clock = mutableClock(now);
    InMemoryMediaRepository mediaRepo = new InMemoryMediaRepository();
    InMemoryCleanupTaskRepository taskRepo = new InMemoryCleanupTaskRepository(mediaRepo);
    Set<String> remoteObjects = new HashSet<>();
    AtomicBoolean deleteShouldFail = new AtomicBoolean(true);

    UUID mediaId = UUID.randomUUID();
    String key = "hotels/" + HOTEL_ID + "/images/" + mediaId + ".png";
    mediaRepo.add(
        new MediaObject(
            mediaId,
            "R2",
            "nfr-bucket",
            key,
            "retry.png",
            "image/png",
            100,
            "abc",
            MediaObject.Purpose.HOTEL_IMAGE,
            HOTEL_ID,
            MediaObject.Status.PENDING,
            ACTOR_ID,
            START,
            null));
    remoteObjects.add(key);
    taskRepo.enqueue(mediaId, key, START, START, START.plusSeconds(30), "timeout");

    ObjectStorage storage =
        new ObjectStorage() {
          @Override
          public void upload(String objectKey, byte[] content, String contentType) {}

          @Override
          public void delete(String objectKey) {
            if (deleteShouldFail.get()) {
              throw new ObjectStorageException("R2 unreachable", new RuntimeException());
            }
            remoteObjects.remove(objectKey);
          }

          @Override
          public URI createDownloadUrl(String objectKey, Duration ttl) {
            return URI.create("https://storage.test/" + objectKey);
          }
        };

    ReconcileMediaCleanupService reconciler =
        new ReconcileMediaCleanupService(
            mediaRepo,
            taskRepo,
            storage,
            clock,
            Duration.ofSeconds(10),
            Duration.ofMinutes(2),
            Duration.ofSeconds(30),
            noopTxManager());

    // When: vượt grace window nhưng storage vẫn lỗi -> không được đánh dấu DELETED
    now.set(START.plusSeconds(35));
    assertThat(reconciler.reconcileDue(10)).isZero();
    assertThat(mediaRepo.findById(mediaId).orElseThrow().status())
        .isEqualTo(MediaObject.Status.PENDING);
    assertThat(taskRepo.tasks.get(mediaId).status()).isEqualTo(MediaCleanupTask.Status.PENDING);
    assertThat(taskRepo.tasks.get(mediaId).attemptCount()).isEqualTo(1);

    // When: storage phục hồi và tới hạn retry -> xóa thành công và chuyển DELETED
    deleteShouldFail.set(false);
    now.set(START.plusSeconds(50));
    assertThat(reconciler.reconcileDue(10)).isEqualTo(1);
    assertThat(remoteObjects).isEmpty();
    assertThat(mediaRepo.findById(mediaId).orElseThrow().status())
        .isEqualTo(MediaObject.Status.DELETED);
    assertThat(taskRepo.tasks.get(mediaId).status()).isEqualTo(MediaCleanupTask.Status.COMPLETED);
  }

  private static Clock mutableClock(AtomicReference<Instant> now) {
    return new Clock() {
      @Override
      public ZoneId getZone() {
        return ZoneOffset.UTC;
      }

      @Override
      public Clock withZone(ZoneId zone) {
        return this;
      }

      @Override
      public Instant instant() {
        return now.get();
      }
    };
  }

  private static PlatformTransactionManager noopTxManager() {
    return new PlatformTransactionManager() {
      @Override
      public TransactionStatus getTransaction(TransactionDefinition definition) {
        return new SimpleTransactionStatus();
      }

      @Override
      public void commit(TransactionStatus status) {}

      @Override
      public void rollback(TransactionStatus status) {}
    };
  }

  private static final class InMemoryMediaRepository implements MediaRepository {
    private final Map<UUID, MediaObject> store = new HashMap<>();

    @Override
    public void add(MediaObject media) {
      store.put(media.id(), media);
    }

    @Override
    public Optional<MediaObject> findById(UUID mediaId) {
      return Optional.ofNullable(store.get(mediaId));
    }

    @Override
    public void markReady(UUID mediaId) {
      MediaObject current = store.get(mediaId);
      store.put(mediaId, current.ready());
    }

    @Override
    public void markDeleted(UUID mediaId, Instant deletedAt) {
      MediaObject current = store.get(mediaId);
      store.put(
          mediaId,
          new MediaObject(
              current.id(),
              current.storageProvider(),
              current.bucketName(),
              current.objectKey(),
              current.originalFilename(),
              current.contentType(),
              current.sizeBytes(),
              current.checksumSha256(),
              current.purpose(),
              current.hotelId(),
              MediaObject.Status.DELETED,
              current.createdByUserId(),
              current.createdAt(),
              deletedAt));
    }

    List<MediaObject> all() {
      return new ArrayList<>(store.values());
    }
  }

  private static final class InMemoryCleanupTaskRepository implements MediaCleanupTaskRepository {
    private final InMemoryMediaRepository mediaRepo;
    private final Map<UUID, MediaCleanupTask> tasks = new HashMap<>();

    InMemoryCleanupTaskRepository(InMemoryMediaRepository mediaRepo) {
      this.mediaRepo = mediaRepo;
    }

    @Override
    public void enqueue(
        UUID mediaObjectId,
        String objectKey,
        Instant now,
        Instant nextAttemptAt,
        Instant reconcileUntil,
        String lastError) {
      tasks.putIfAbsent(
          mediaObjectId,
          new MediaCleanupTask(
              mediaObjectId,
              objectKey,
              MediaCleanupTask.Status.PENDING,
              0,
              nextAttemptAt,
              reconcileUntil,
              lastError,
              now,
              now,
              null));
    }

    @Override
    public int adoptStalePendingMedia(
        Instant createdBefore,
        Instant now,
        Instant nextAttemptAt,
        Instant reconcileUntil,
        int limit) {
      int adopted = 0;
      for (MediaObject media : mediaRepo.all()) {
        if (adopted >= limit) {
          break;
        }
        if (media.status() == MediaObject.Status.PENDING
            && media.createdAt().isBefore(createdBefore)
            && !tasks.containsKey(media.id())) {
          enqueue(media.id(), media.objectKey(), now, nextAttemptAt, reconcileUntil, "stale");
          adopted++;
        }
      }
      return adopted;
    }

    @Override
    public List<MediaCleanupTask> findDuePending(Instant now, int limit) {
      return tasks.values().stream()
          .filter(
              t -> t.status() == MediaCleanupTask.Status.PENDING && !t.nextAttemptAt().isAfter(now))
          .sorted(Comparator.comparing(MediaCleanupTask::nextAttemptAt))
          .limit(limit)
          .toList();
    }

    @Override
    public void markRescheduled(
        UUID mediaObjectId,
        int attemptCount,
        Instant nextAttemptAt,
        Instant now,
        String lastError) {
      MediaCleanupTask current = tasks.get(mediaObjectId);
      if (current != null && current.status() == MediaCleanupTask.Status.PENDING) {
        tasks.put(
            mediaObjectId,
            new MediaCleanupTask(
                current.mediaObjectId(),
                current.objectKey(),
                MediaCleanupTask.Status.PENDING,
                attemptCount,
                nextAttemptAt,
                current.reconcileUntil(),
                lastError,
                current.createdAt(),
                now,
                null));
      }
    }

    @Override
    public void markCompleted(UUID mediaObjectId, int attemptCount, Instant completedAt) {
      MediaCleanupTask current = tasks.get(mediaObjectId);
      if (current != null && current.status() == MediaCleanupTask.Status.PENDING) {
        tasks.put(
            mediaObjectId,
            new MediaCleanupTask(
                current.mediaObjectId(),
                current.objectKey(),
                MediaCleanupTask.Status.COMPLETED,
                attemptCount,
                current.nextAttemptAt(),
                current.reconcileUntil(),
                null,
                current.createdAt(),
                completedAt,
                completedAt));
      }
    }
  }
}
