package edu.colorado.cires.argonaut.metadata.jpa;

import edu.colorado.cires.argonaut.messaging.core.databind.MetadataRecord;
import edu.colorado.cires.argonaut.messaging.core.databind.ProfileOperation;
import edu.colorado.cires.argonaut.messaging.core.queue.AuditSender;
import edu.colorado.cires.argonaut.messaging.core.queue.MessageSender;
import edu.colorado.cires.argonaut.metadata.core.GeoMergePage;
import edu.colorado.cires.argonaut.metadata.core.IndexPageRequest;
import edu.colorado.cires.argonaut.metadata.core.MetadataRecordPage;
import edu.colorado.cires.argonaut.metadata.core.MetadataStore;
import edu.colorado.cires.argonaut.metadata.core.ProfilePage;
import edu.colorado.cires.argonaut.metadata.core.RecentProfileSearch;
import edu.colorado.cires.argonaut.metadata.core.RemovedFilePage;
import edu.colorado.cires.argonaut.metadata.core.RemovedFileSearch;
import jakarta.persistence.EntityManagerFactory;
import java.util.Objects;
import java.util.Optional;
import tools.jackson.databind.json.JsonMapper;

public class JpaMetadataStore implements MetadataStore {

  private Updater updater;
  private Remover remover;
  private SyntheticMerger syntheticMerger;
  private MultiFloatMerger multiFloatMerger;
  private Finder finder;
  private EntityManagerFactory entityManagerFactory;

  private AuditSender auditSender;
  private String fileMoveQueue;
  private MessageSender messageSender;
  private JsonMapper jsonMapper;

  private int maxOptimisticLockRetries = 100;

  public void setMaxOptimisticLockRetries(int maxOptimisticLockRetries) {
    this.maxOptimisticLockRetries = maxOptimisticLockRetries;
  }

  public void setAuditSender(AuditSender auditSender) {
    this.auditSender = auditSender;
  }

  public void setFileMoveQueue(String fileMoveQueue) {
    this.fileMoveQueue = fileMoveQueue;
  }

  public void setMessageSender(MessageSender messageSender) {
    this.messageSender = messageSender;
  }

  public void setJsonMapper(JsonMapper jsonMapper) {
    this.jsonMapper = jsonMapper;
  }

  public void setEntityManagerFactory(EntityManagerFactory entityManagerFactory) {
    this.entityManagerFactory = entityManagerFactory;
  }

  public void init() {
    updater = new Updater(
        Objects.requireNonNull(entityManagerFactory),
        Objects.requireNonNull(auditSender),
        Objects.requireNonNull(fileMoveQueue),
        Objects.requireNonNull(messageSender),
        Objects.requireNonNull(jsonMapper),
        maxOptimisticLockRetries
    );
    remover = new Remover(entityManagerFactory, maxOptimisticLockRetries);
    syntheticMerger = new SyntheticMerger(entityManagerFactory, maxOptimisticLockRetries);
    multiFloatMerger = new MultiFloatMerger(entityManagerFactory, maxOptimisticLockRetries);
    finder = new Finder(entityManagerFactory);
  }

  @Override
  public void updateIndex(MetadataRecord record) {
    switch (record.getAction()) {
      case UPDATE:
        updater.update(record);
        break;
      case REMOVE:
        remover.remove(record);
        break;
      case DELETE_REMOVED_FILE:
        remover.delete(record);
        break;
      case SYNTHETIC_MERGE:
        syntheticMerger.updateSynthMerge(record, false);
        break;
      case SYNTHETIC_MERGE_REMOVE:
        syntheticMerger.updateSynthMerge(record, true);
        break;
      case FLOAT_MERGE:
        multiFloatMerger.updateMultiFloatMerge(record, false);
        break;
      case FLOAT_MERGE_REMOVE:
        multiFloatMerger.updateMultiFloatMerge(record, true);
        break;
      case GEO_MERGE:
        multiFloatMerger.updateGeoFloatMerge(record, false);
        break;
      case GEO_MERGE_REMOVE:
        multiFloatMerger.updateGeoFloatMerge(record, true);
        break;
      case LATEST_MERGE:
        multiFloatMerger.updateLatestMerge(record, false);
        break;
      case LATEST_MERGE_REMOVE:
        multiFloatMerger.updateLatestMerge(record, true);
        break;
      case NONE:
      default:
        break;
    }
  }

  @Override
  public Optional<MetadataRecord> findByFile(String file) {
    return finder.findByFile(file, false);
  }

  @Override
  public Optional<MetadataRecord> findByFile(String file, boolean includeRemoved) {
    return finder.findByFile(file, includeRemoved);
  }

  @Override
  public ProfilePage findUpdatedOrMissingMergeFilesPage(IndexPageRequest pageRequest) {
    return finder.findUpdatedOrMissingMergeFilesPage(pageRequest);
  }

  @Override
  public GeoMergePage findUpdatedOrMissingGeoMergeFilesPage(IndexPageRequest pageRequest) {
    return finder.findUpdatedOrMissingGeoMergeFilesPage(pageRequest);
  }

  @Override
  public ProfilePage findUpdatedOrMissingSyntheticProfilesPage(IndexPageRequest pageRequest) {
    return finder.findUpdatedOrMissingSyntheticProfilesPage(pageRequest);
  }

  @Override
  public RemovedFilePage findRemovedFilesPage(RemovedFileSearch pageRequest) {
    return finder.findRemovedFilesPage(pageRequest);
  }

  @Override
  public ProfileOperation findUpdatedOrMissingLatestMergeFiles(RecentProfileSearch pageRequest) {
    return finder.findUpdatedOrMissingLatestMergeFiles(pageRequest);
  }

  @Override
  public MetadataRecordPage getBioProfileIndexPage(IndexPageRequest pageRequest) {
    return finder.getBioProfileIndexPage(pageRequest);
  }

  @Override
  public MetadataRecordPage getBioTrajectoryIndexPage(IndexPageRequest pageRequest) {
    return finder.getBioTrajectoryIndexPage(pageRequest);
  }

  @Override
  public MetadataRecordPage getSyntheticProfileIndexPage(IndexPageRequest pageRequest) {
    return finder.getSyntheticProfileIndexPage(pageRequest);
  }

  @Override
  public MetadataRecordPage getTechnicalIndexPage(IndexPageRequest indexPageRequest) {
    return finder.getTechnicalIndexPage(indexPageRequest);
  }

  @Override
  public MetadataRecordPage getTrajectoryIndexPage(IndexPageRequest indexPageRequest) {
    return finder.getTrajectoryIndexPage(indexPageRequest);
  }

  @Override
  public MetadataRecordPage getCoreProfileIndexPage(IndexPageRequest pageRequest) {
    return finder.getCoreProfileIndexPage(pageRequest);
  }

  @Override
  public MetadataRecordPage getWeeklyProfileIndexPage(IndexPageRequest pageRequest) {
    return finder.getWeeklyProfileIndexPage(pageRequest);
  }

  @Override
  public MetadataRecordPage getGlobalMetaIndexPage(IndexPageRequest pageRequest) {
    return finder.getGlobalMetaIndexPage(pageRequest);
  }

  @Override
  public MetadataRecordPage getWeeklyMetaIndexPage(IndexPageRequest pageRequest) {
    return finder.getWeeklyMetaIndexPage(pageRequest);
  }

}
