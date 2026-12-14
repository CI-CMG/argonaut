package edu.colorado.cires.argonaut.metadata.jpa;

import edu.colorado.cires.argonaut.messaging.core.databind.ArgoFileType;
import edu.colorado.cires.argonaut.messaging.core.databind.MetadataRecord;
import edu.colorado.cires.argonaut.metadata.jpa.entity.ArgoFloatProfileEntity;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.LockModeType;
import java.time.ZoneId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class MultiFloatMerger {

  private static final Logger LOGGER = LoggerFactory.getLogger(MultiFloatMerger.class);

  private final EntityManagerFactory entityManagerFactory;
  private final int maxOptimisticLockRetries;

  MultiFloatMerger(EntityManagerFactory entityManagerFactory, int maxOptimisticLockRetries) {
    this.entityManagerFactory = entityManagerFactory;
    this.maxOptimisticLockRetries = maxOptimisticLockRetries;
  }

  void updateMultiFloatMerge(MetadataRecord record, boolean remove) {
    if (record.getFileType() == ArgoFileType.PROFILE_CORE) {
      OptimisticLockUtils.handleOptimisticLockException(maxOptimisticLockRetries, entityManagerFactory, (em) -> {
        ArgoFloatProfileEntity entity = em.find(ArgoFloatProfileEntity.class, record.getFile(), LockModeType.OPTIMISTIC);
        if (entity != null) {
          LOGGER.debug("Updating multi-float merge for {}", record.getFile());
          entity.setMultiFloatMergeTime(remove ? null : record.getActionTimestamp().atZone(ZoneId.of("UTC")));
        }
      });
    }
  }

  void updateGeoFloatMerge(MetadataRecord record, boolean remove) {
    if (record.getFileType() == ArgoFileType.PROFILE_CORE) {
      OptimisticLockUtils.handleOptimisticLockException(maxOptimisticLockRetries, entityManagerFactory, (em) -> {
        ArgoFloatProfileEntity entity = em.find(ArgoFloatProfileEntity.class, record.getFile(), LockModeType.OPTIMISTIC);
        if (entity != null) {
          LOGGER.debug("Updating geo merge for {}", record.getFile());
          entity.setGeoMergeTime(remove ? null : record.getActionTimestamp().atZone(ZoneId.of("UTC")));
        }
      });
    }
  }

  void updateLatestMerge(MetadataRecord record, boolean remove) {
    if (record.getFileType() == ArgoFileType.PROFILE_CORE) {
      OptimisticLockUtils.handleOptimisticLockException(maxOptimisticLockRetries, entityManagerFactory, (em) -> {
        ArgoFloatProfileEntity entity = em.find(ArgoFloatProfileEntity.class, record.getFile(), LockModeType.OPTIMISTIC);
        if (entity != null) {
          String fileName = record.getRelatedFiles().get(0);
          LOGGER.debug("Updating latest merge for {} - {}", record.getFile(), fileName);
          entity.setLatestMergeFileName(remove ? null : fileName);
        }
      });
    }
  }
}
