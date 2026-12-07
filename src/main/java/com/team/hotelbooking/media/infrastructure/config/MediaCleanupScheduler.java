package com.team.hotelbooking.media.infrastructure.config;

import com.team.hotelbooking.media.application.usecase.impl.ReconcileMediaCleanupService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@Profile("!test")
@ConditionalOnProperty(name = "storage.r2.enabled", havingValue = "true")
public class MediaCleanupScheduler {

  private static final int BATCH_SIZE = 50;

  private final ReconcileMediaCleanupService reconciler;
  private final boolean enabled;

  public MediaCleanupScheduler(
      ReconcileMediaCleanupService reconciler,
      @Value("${media.cleanup.enabled:true}") boolean enabled) {
    this.reconciler = reconciler;
    this.enabled = enabled;
  }

  @Scheduled(fixedDelayString = "${media.cleanup.fixed-delay-ms:5000}")
  public void reconcilePendingCleanups() {
    if (!enabled) {
      return;
    }
    reconciler.reconcileDue(BATCH_SIZE);
  }
}
