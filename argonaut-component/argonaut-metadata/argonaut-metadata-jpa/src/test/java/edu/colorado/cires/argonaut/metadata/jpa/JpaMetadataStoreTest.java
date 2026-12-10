package edu.colorado.cires.argonaut.metadata.jpa;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import edu.colorado.cires.argonaut.messaging.core.databind.ArgoFileType;
import edu.colorado.cires.argonaut.messaging.core.databind.ArgoOcean;
import edu.colorado.cires.argonaut.messaging.core.databind.GeoMergeInfo;
import edu.colorado.cires.argonaut.messaging.core.databind.MetadataRecord;
import edu.colorado.cires.argonaut.messaging.core.databind.MetadataRecord.Action;
import edu.colorado.cires.argonaut.messaging.core.databind.MetadataRecord.FileStatus;
import edu.colorado.cires.argonaut.messaging.core.databind.NcSubmissionMessage;
import edu.colorado.cires.argonaut.messaging.core.databind.NcSubmissionMessage.Operation;
import edu.colorado.cires.argonaut.messaging.core.databind.ProfileMode;
import edu.colorado.cires.argonaut.messaging.core.databind.ProfileOperation;
import edu.colorado.cires.argonaut.messaging.core.queue.AuditSender;
import edu.colorado.cires.argonaut.messaging.core.queue.MessageSender;
import edu.colorado.cires.argonaut.messaging.core.util.ArgonautJsonMapperFactory;
import edu.colorado.cires.argonaut.metadata.core.DefaultIndexPageRequest;
import edu.colorado.cires.argonaut.metadata.core.DefaultMetadataRecordPage;
import edu.colorado.cires.argonaut.metadata.core.DefaultRecentProfileSearch;
import edu.colorado.cires.argonaut.metadata.core.DefaultRemovedFileSearch;
import edu.colorado.cires.argonaut.metadata.core.GeoMergePage;
import edu.colorado.cires.argonaut.metadata.core.IndexPageRequest;
import edu.colorado.cires.argonaut.metadata.core.MetadataRecordPage;
import edu.colorado.cires.argonaut.metadata.core.ProfilePage;
import edu.colorado.cires.argonaut.metadata.core.RemovedFilePage;
import edu.colorado.cires.argonaut.metadata.jpa.entity.ArgoFloatProfileEntity;
import edu.colorado.cires.argonaut.metadata.jpa.entity.ArgonautProfileMergeFileEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import jakarta.persistence.Persistence;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

public class JpaMetadataStoreTest {

  private EntityManagerFactory emf;
  private JpaMetadataStore datastore;
  private AuditSender auditSender;
  private final static String fileMoveQueue = "file-move";
  private final static JsonMapper jsonMapper = ArgonautJsonMapperFactory.getJsonMapper();
  private MessageSender messageSender;

  @BeforeEach
  public void setup() throws Exception {
    Map<String, String> override = new HashMap<>();
    override.put("jakarta.persistence.jdbc.driver", "org.h2.Driver");
    override.put("jakarta.persistence.jdbc.url", "jdbc:h2:mem:index;DB_CLOSE_DELAY=-1");
    override.put("jakarta.persistence.jdbc.user", "sa");
    override.put("jakarta.persistence.jdbc.password", "");
    override.put("hibernate.hbm2ddl.auto", "update");
    override.put("hibernate.show_sql", "true");
    emf = Persistence.createEntityManagerFactory("argonaut-index", override);

    auditSender = mock(AuditSender.class);
    messageSender = mock(MessageSender.class);

    datastore = new JpaMetadataStore();
    datastore.setEntityManagerFactory(emf);
    datastore.setAuditSender(auditSender);
    datastore.setFileMoveQueue(fileMoveQueue);
    datastore.setJsonMapper(jsonMapper);
    datastore.setMessageSender(messageSender);

    datastore.init();

    try (EntityManager em = emf.createEntityManager()) {
      EntityTransaction tx = em.getTransaction();
      tx.begin();
      try {
//        em.createQuery("delete from ArgoFloatBioTrajectoryEntity").executeUpdate();
        em.createQuery("delete from ArgoFloatProfileParameterEntity ").executeUpdate();
        em.createQuery("delete from ArgonautFileRemovedTimeEntity").executeUpdate();
        em.createQuery("delete from ArgonautSyntheticMergeMetadataEntity").executeUpdate();
        em.createQuery("delete from ArgonautProfileMergeFileEntity").executeUpdate();
        em.createQuery("delete from ArgoFloatProfileEntity").executeUpdate();
        em.createQuery("delete from ArgoFloatMetadataEntity").executeUpdate();
        em.createQuery("delete from ArgoFloatCycleEntity").executeUpdate();
        em.createQuery("delete from ArgoFloatTechnicalInfoEntity").executeUpdate();
        em.createQuery("delete from ArgoFloatTrajectoryEntity ").executeUpdate();
        em.createQuery("delete from ArgoFloatEntity").executeUpdate();
        em.createQuery("delete from ArgoDacEntity").executeUpdate();
        tx.commit();
      } catch (Exception e) {
        tx.rollback();
        throw e;
      }
    }
  }

  private static List<Named<MetadataRecord>> metadataTestCases() {
    Random random = new Random();
    RandomStringUtils randomStringUtils = RandomStringUtils.insecure();

    Function<Integer, String> randomString = randomStringUtils::nextAlphanumeric;
    Supplier<Double> randomDouble = random::nextDouble;

    Supplier<MetadataRecord> createBaseRecord = () -> MetadataRecord.builder()
      .withAction(Action.UPDATE)
      .withDac(randomString.apply(10))
      .withFloatId(randomString.apply(9))
      .withInstitution(randomString.apply(2))
      .withDateUpdate(Instant.now())
      .withActionTimestamp(Instant.now())
      .build();

    Supplier<MetadataRecord> createTrajectoryRecord = () -> MetadataRecord.builder(createBaseRecord.get())
      .withFileType(ArgoFileType.TRAJECTORY)
      .withFile(randomString.apply(90) + "_Rtraj.nc")
      .withFileName(randomString.apply(15) + "_Rtraj.nc")
      .withProfilerType(randomString.apply(4))
      .withLatitudeMax(randomDouble.get())
      .withLatitudeMin(randomDouble.get())
      .withLongitudeMin(randomDouble.get())
      .withLongitudeMax(randomDouble.get())
      .build();

    Supplier<MetadataRecord> createTechnicalRecord = () -> MetadataRecord.builder(createBaseRecord.get())
      .withFileType(ArgoFileType.TECHNICAL_DATA)
      .withFile(randomString.apply(9) + "_tech.nc")
      .withFileName(randomString.apply(15) + "_tech.nc")
      .build();

    return List.of(
      Named.of("trajectory - standard", createTrajectoryRecord.get()),
      Named.of("trajectory - null 'dateUpdate'", MetadataRecord.builder(createTrajectoryRecord.get())
        .withDateUpdate(null)
        .build()),
      Named.of("technical - standard", createTechnicalRecord.get()),
      Named.of("technical - null 'dateUpdate'", MetadataRecord.builder(createTechnicalRecord.get())
          .withDateUpdate(null)
        .build())
    );
  }

  @ParameterizedTest
  @MethodSource("metadataTestCases")
  public void testCRUD(MetadataRecord input) {
    Function<String, MetadataRecord> getMetadataRecord = (file) -> datastore.findByFile(file)
      .orElseThrow(AssertionError::new);

    // should be a no-op for files which do not exist
    assertDoesNotThrow(() -> datastore.updateIndex(MetadataRecord.builder(input)
      .withAction(Action.DELETE_REMOVED_FILE)
      .build()));
    assertDoesNotThrow(() -> datastore.updateIndex(MetadataRecord.builder(input)
        .withAction(Action.REMOVE)
      .build()));

    datastore.updateIndex(input);

    MetadataRecord result = getMetadataRecord.apply(input.getFile());

    BiConsumer<MetadataRecord, MetadataRecord> assertTrajectory = (expected, actual) -> assertThat(actual)
      .usingRecursiveComparison()
      .ignoringFields("action", "actionTimestamp", "dateUpdate")
      .isEqualTo(expected);

    assertTrajectory.accept(input, result);

    MetadataRecord updated = MetadataRecord.builder(input)
      .withAction(Action.UPDATE)
      .withActionTimestamp(Instant.now())
      .build();

    datastore.updateIndex(updated);

    result = getMetadataRecord.apply(input.getFile());
    assertTrajectory.accept(updated, result);

    MetadataRecord removed = MetadataRecord.builder(updated)
      .withAction(Action.REMOVE)
      .build();

    datastore.updateIndex(removed);

    assertThrows(AssertionError.class, () -> getMetadataRecord.apply(removed.getFile()));

    Function<String, MetadataRecord> getRemovedFile = (file) -> datastore.findByFile(file, true)
      .orElseThrow(AssertionError::new);

    result = getRemovedFile.apply(removed.getFile());
    assertTrajectory.accept(removed, result);

    MetadataRecord deleted = MetadataRecord.builder(removed)
      .withAction(Action.DELETE_REMOVED_FILE)
      .build();

    datastore.updateIndex(deleted);

    result = getRemovedFile.apply(deleted.getFile());
    assertTrajectory.accept(deleted, result);
  }

  @ParameterizedTest
  @ValueSource(strings = {"TECHNICAL_DATA", "TRAJECTORY"})
  public void testGetFilePage(String fileType) {
    List<MetadataRecord> expected = metadataTestCases().stream()
      .map(Named::getPayload)
      .filter(Objects::nonNull)
      .peek(datastore::updateIndex)
      .filter(metadataRecord -> ArgoFileType.valueOf(fileType).equals(metadataRecord.getFileType()))
      .sorted(Comparator.comparing(MetadataRecord::getFile))
      .toList();

    Function<Integer, DefaultIndexPageRequest> getPageRequest = (page) -> DefaultIndexPageRequest.builder()
        .withPageNumber(page)
        .withPageSize(1)
        .build();

    Function<IndexPageRequest, MetadataRecordPage> queryFn = request -> switch (fileType) {
      case "TECHNICAL_DATA" -> datastore.getTechnicalIndexPage(request);
      case "TRAJECTORY" -> datastore.getTrajectoryIndexPage(request);
      default -> throw new IllegalArgumentException("Unsupported file type: " + fileType);
    };

    List<MetadataRecord> actual = IntStream.range(0, expected.size()).boxed()
        .map(i -> queryFn.apply(getPageRequest.apply(i + 1)))
        .map(MetadataRecordPage::getPage)
        .flatMap(List::stream)
        .toList();

    assertThat(actual)
      .usingRecursiveComparison()
      .ignoringFields("action", "actionTimestamp", "dateUpdate")
      .isEqualTo(expected);
  }

  @Test
  public void testInsertUpdateFindProfileByIdAndDac() throws Exception {
    Instant date1 = Instant.now();
    Instant dateUpdate1 = date1.plusSeconds(60);
    MetadataRecord record1 = MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withCycleNumber("001")
        .withDate(date1)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(dateUpdate1)
        .withParameters(List.of("params"))
        .withAction(Action.UPDATE)
        .withActionTimestamp(Instant.now())
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build();
    datastore.updateIndex(record1);
    Instant date2 = date1.plusSeconds(1);
    Instant dateUpdate2 = dateUpdate1.plusSeconds(1);
    MetadataRecord record2 = MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withCycleNumber("002")
        .withDate(date2)
        .withLatitude(0.27)
        .withLatitudeMin(0.12)
        .withLatitudeMax(0.42)
        .withLongitude(-16.1)
        .withLongitudeMin(-17.2)
        .withLongitudeMax(-14.2)
        .withOcean(ArgoOcean.PACIFIC_OCEAN)
        .withProfilerType("846")
        .withInstitution("A1")
        .withDateUpdate(dateUpdate2)
        .withParameters(Arrays.asList("params2"))
        .withAction(Action.UPDATE)
        .withActionTimestamp(Instant.now())
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build();
    datastore.updateIndex(record2);
    Instant date3 = date1.plusSeconds(1);
    Instant dateUpdate3 = dateUpdate1.plusSeconds(1);
    MetadataRecord record3 = MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_003.nc")
        .withFileName("D13857_003.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withCycleNumber("003")
        .withDate(date3)
        .withLatitude(0.32)
        .withLatitudeMin(0d)
        .withLatitudeMax(1d)
        .withLongitude(-16d)
        .withLongitudeMin(-17d)
        .withLongitudeMax(-14d)
        .withOcean(ArgoOcean.INDIAN_OCEAN)
        .withProfilerType("847")
        .withInstitution("A2")
        .withDateUpdate(dateUpdate3)
        .withParameters(Arrays.asList("params3"))
        .withAction(Action.UPDATE)
        .withActionTimestamp(Instant.now())
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build();
    datastore.updateIndex(record3);
    datastore.updateIndex(MetadataRecord.builder()
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withFile("aoml/13857/profiles/D13857_003.nc")
        .withFileName("D13857_003.nc")
        .withAction(Action.REMOVE)
        .withActionTimestamp(Instant.now())
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("nnic/13857/profiles/D13857_003.nc")
        .withFileName("D13857_003.nc")
        .withDac("nnic")
        .withFloatId("13857")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withCycleNumber("003")
        .withDate(date3)
        .withLatitude(0.32)
        .withLatitudeMin(0d)
        .withLatitudeMax(1d)
        .withLongitude(-16d)
        .withLongitudeMin(-17d)
        .withLongitudeMax(-14d)
        .withOcean(ArgoOcean.INDIAN_OCEAN)
        .withProfilerType("847")
        .withInstitution("A2")
        .withDateUpdate(dateUpdate3)
        .withParameters(Arrays.asList("params3"))
        .withAction(Action.UPDATE)
        .withActionTimestamp(Instant.now())
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13858/profiles/D13858_003.nc")
        .withFileName("D13858_003.nc")
        .withDac("aoml")
        .withFloatId("13858")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withCycleNumber("003")
        .withDate(date3)
        .withLatitude(0.32)
        .withLatitudeMin(0d)
        .withLatitudeMax(1d)
        .withLongitude(-16d)
        .withLongitudeMin(-17d)
        .withLongitudeMax(-14d)
        .withOcean(ArgoOcean.INDIAN_OCEAN)
        .withProfilerType("847")
        .withInstitution("A2")
        .withDateUpdate(dateUpdate3)
        .withParameters(Arrays.asList("params3"))
        .withAction(Action.UPDATE)
        .withActionTimestamp(Instant.now())
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("nnic/1000/profiles/D1000_001.nc")
        .withFileName("D1000_001.nc")
        .withDac("nnic")
        .withFloatId("1000")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withCycleNumber("001")
        .withDate(date3)
        .withLatitude(0.32)
        .withLatitudeMin(0d)
        .withLatitudeMax(1d)
        .withLongitude(-16d)
        .withLongitudeMin(-17d)
        .withLongitudeMax(-14d)
        .withOcean(ArgoOcean.INDIAN_OCEAN)
        .withProfilerType("847")
        .withInstitution("A2")
        .withDateUpdate(dateUpdate3)
        .withParameters(Arrays.asList("params3"))
        .withAction(Action.UPDATE)
        .withActionTimestamp(Instant.now())
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    MetadataRecord record12 = MetadataRecord.builder(record1)
        .withInstitution("A3")
        .build();
    datastore.updateIndex(record12);

    Instant now = Instant.now();

    assertEquals(
        MetadataRecord.builder(record12).withActionTimestamp(now).withAction(null).withFileStatus(FileStatus.ACTIVE).build(),
        MetadataRecord.builder(datastore.findByFile("aoml/13857/profiles/D13857_001.nc").get()).withActionTimestamp(now).build()
    );
    assertEquals(
        MetadataRecord.builder(record2).withActionTimestamp(now).withAction(null).withFileStatus(FileStatus.ACTIVE).build(),
        MetadataRecord.builder(datastore.findByFile("aoml/13857/profiles/D13857_002.nc").get()).withActionTimestamp(now).build()
    );
    assertEquals(
        MetadataRecord.builder(record3).withActionTimestamp(now).withAction(null).withFileStatus(FileStatus.REMOVED).build(),
        MetadataRecord.builder(datastore.findByFile("aoml/13857/profiles/D13857_003.nc", true).get()).withActionTimestamp(now).build()
    );
    assertFalse(datastore.findByFile("aoml/13857/profiles/D13857_004.nc").isPresent());
  }

  @Test
  public void testFindMissingSyntheticProfilesPage() throws Exception {

    Instant date = Instant.now();

    // no synth

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/13857_meta.nc")
        .withFileName("13857_meta.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/BD13857_001.nc")
        .withFileName("BD13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    // no synth 2

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/123_meta.nc")
        .withFileName("123_meta.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/D123_001.nc")
        .withFileName("D123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/BD123_001.nc")
        .withFileName("BD123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    // synth

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/BD13857_002.nc")
        .withFileName("BD13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/13857_meta.nc")
        .withFileName("13857_meta.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("13857")
        .withAction(Action.SYNTHETIC_MERGE)
        .withFileType(ArgoFileType.METADATA)
        .withRelatedFiles(Arrays.asList(
            "aoml/13857/profiles/D13857_002.nc",
            "aoml/13857/profiles/BD13857_002.nc"
        ))
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/SD13857_002.nc")
        .withFileName("SD13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE)
        .build());

    ProfilePage page1 = datastore.findUpdatedOrMissingSyntheticProfilesPage(DefaultIndexPageRequest.builder().withPageSize(1).build());
    assertEquals(2, page1.getTotalRecords());
    assertEquals(2, page1.getTotalPages());
    assertEquals(1, page1.getPageSize());
    assertEquals(1, page1.getPageNumber());
    assertEquals(Collections.singletonList(ProfileOperation.builder()
            .withDac("aoml")
            .withFloatId("123")
            .withFiles(Arrays.asList(
                MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/123/123_meta.nc").withFileName("123_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/123/profiles/BD123_001.nc").withFileName("BD123_001.nc").withFileStatus(FileStatus.ACTIVE)
                    .build(),
                MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/123/profiles/D123_001.nc").withFileName("D123_001.nc").withFileStatus(FileStatus.ACTIVE).build()
            ))
            .build()),
        page1.getPage());

    ProfilePage page2 = datastore.findUpdatedOrMissingSyntheticProfilesPage(page1.getNextPage().get());
    assertEquals(2, page2.getTotalRecords());
    assertEquals(2, page2.getTotalPages());
    assertEquals(1, page2.getPageSize());
    assertEquals(2, page2.getPageNumber());
    assertEquals(Collections.singletonList(ProfileOperation.builder()
            .withDac("aoml")
            .withFloatId("13857")
            .withFiles(Arrays.asList(
                MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/13857/13857_meta.nc").withFileName("13857_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/13857/profiles/BD13857_001.nc").withFileName("BD13857_001.nc").withFileStatus(FileStatus.ACTIVE)
                    .build(),
                MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/13857/profiles/D13857_001.nc").withFileName("D13857_001.nc").withFileStatus(FileStatus.ACTIVE)
                    .build()
            ))
            .build()),
        page2.getPage());
  }

  @Test
  public void testFindRemovedMissingSyntheticProfilesPage() throws Exception {

    Instant date = Instant.now();

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/123_meta.nc")
        .withFileName("123_meta.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/D123_001.nc")
        .withFileName("D123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/BD123_001.nc")
        .withFileName("BD123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/999/999_meta.nc")
        .withFileName("999_meta.nc")
        .withDac("aoml")
        .withFloatId("999")
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/999/profiles/D999_001.nc")
        .withFileName("D999_001.nc")
        .withDac("aoml")
        .withFloatId("999")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/999/profiles/BD999_001.nc")
        .withFileName("BD999_001.nc")
        .withDac("aoml")
        .withFloatId("999")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/13857_meta.nc")
        .withFileName("13857_meta.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/BD13857_001.nc")
        .withFileName("BD13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/BD13857_002.nc")
        .withFileName("BD13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_003.nc")
        .withFileName("D13857_003.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("003")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/BD13857_003.nc")
        .withFileName("BD13857_003.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("003")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    ProfilePage page = datastore.findUpdatedOrMissingSyntheticProfilesPage(DefaultIndexPageRequest.builder().withPageSize(10).build());
    assertEquals(Arrays.asList(
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("123")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/123/123_meta.nc").withFileName("123_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/123/profiles/BD123_001.nc").withFileName("BD123_001.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/123/profiles/D123_001.nc").withFileName("D123_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/13857/13857_meta.nc").withFileName("13857_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/13857/profiles/BD13857_001.nc").withFileName("BD13857_001.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/13857/profiles/D13857_001.nc").withFileName("D13857_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/13857/13857_meta.nc").withFileName("13857_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/13857/profiles/BD13857_002.nc").withFileName("BD13857_002.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/13857/profiles/D13857_002.nc").withFileName("D13857_002.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/13857/13857_meta.nc").withFileName("13857_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/13857/profiles/BD13857_003.nc").withFileName("BD13857_003.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/13857/profiles/D13857_003.nc").withFileName("D13857_003.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("999")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/999/999_meta.nc").withFileName("999_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/999/profiles/BD999_001.nc").withFileName("BD999_001.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/999/profiles/D999_001.nc").withFileName("D999_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build()
        ),
        page.getPage());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/123_meta.nc")
        .withFileName("123_meta.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("123")
        .withAction(Action.SYNTHETIC_MERGE)
        .withFileType(ArgoFileType.METADATA)
        .withRelatedFiles(Arrays.asList(
            "aoml/123/profiles/BD123_001.nc",
            "aoml/123/profiles/D123_001.nc"
        ))
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/SD123_001.nc")
        .withFileName("SD123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE)
        .build());


    page = datastore.findUpdatedOrMissingSyntheticProfilesPage(DefaultIndexPageRequest.builder().withPageSize(10).build());
    assertEquals(Arrays.asList(
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/13857/13857_meta.nc").withFileName("13857_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/13857/profiles/BD13857_001.nc").withFileName("BD13857_001.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/13857/profiles/D13857_001.nc").withFileName("D13857_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/13857/13857_meta.nc").withFileName("13857_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/13857/profiles/BD13857_002.nc").withFileName("BD13857_002.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/13857/profiles/D13857_002.nc").withFileName("D13857_002.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/13857/13857_meta.nc").withFileName("13857_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/13857/profiles/BD13857_003.nc").withFileName("BD13857_003.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/13857/profiles/D13857_003.nc").withFileName("D13857_003.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("999")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/999/999_meta.nc").withFileName("999_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/999/profiles/BD999_001.nc").withFileName("BD999_001.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/999/profiles/D999_001.nc").withFileName("D999_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build()
        ),
        page.getPage());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/13857_meta.nc")
        .withFileName("13857_meta.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("13857")
        .withAction(Action.SYNTHETIC_MERGE)
        .withFileType(ArgoFileType.METADATA)
        .withRelatedFiles(Arrays.asList(
            "aoml/13857/profiles/BD13857_003.nc",
            "aoml/13857/profiles/D13857_003.nc"
        ))
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/SD13857_003.nc")
        .withFileName("SD13857_003.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("003")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE)
        .build());

    page = datastore.findUpdatedOrMissingSyntheticProfilesPage(DefaultIndexPageRequest.builder().withPageSize(10).build());
    assertEquals(Arrays.asList(
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/13857/13857_meta.nc").withFileName("13857_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/13857/profiles/BD13857_001.nc").withFileName("BD13857_001.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/13857/profiles/D13857_001.nc").withFileName("D13857_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/13857/13857_meta.nc").withFileName("13857_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/13857/profiles/BD13857_002.nc").withFileName("BD13857_002.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/13857/profiles/D13857_002.nc").withFileName("D13857_002.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("999")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/999/999_meta.nc").withFileName("999_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/999/profiles/BD999_001.nc").withFileName("BD999_001.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/999/profiles/D999_001.nc").withFileName("D999_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build()
        ),
        page.getPage());



    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/13857_meta.nc")
        .withFileName("13857_meta.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("13857")
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    page = datastore.findUpdatedOrMissingSyntheticProfilesPage(DefaultIndexPageRequest.builder().withPageSize(10).build());
    assertEquals(Arrays.asList(
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/13857/13857_meta.nc").withFileName("13857_meta.nc").withFileStatus(FileStatus.REMOVED).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/13857/profiles/BD13857_003.nc").withFileName("BD13857_003.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/13857/profiles/D13857_003.nc").withFileName("D13857_003.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("999")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/999/999_meta.nc").withFileName("999_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/999/profiles/BD999_001.nc").withFileName("BD999_001.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/999/profiles/D999_001.nc").withFileName("D999_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build()
        ),
        page.getPage());


    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/BD123_001.nc")
        .withFileName("13857_meta.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("123")
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());


    page = datastore.findUpdatedOrMissingSyntheticProfilesPage(DefaultIndexPageRequest.builder().withPageSize(10).build());
    assertEquals(Arrays.asList(
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("123")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/123/123_meta.nc").withFileName("123_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/123/profiles/BD123_001.nc").withFileName("BD123_001.nc")
                        .withFileStatus(FileStatus.REMOVED).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/123/profiles/D123_001.nc").withFileName("D123_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/13857/13857_meta.nc").withFileName("13857_meta.nc").withFileStatus(FileStatus.REMOVED).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/13857/profiles/BD13857_003.nc").withFileName("BD13857_003.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/13857/profiles/D13857_003.nc").withFileName("D13857_003.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("999")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/999/999_meta.nc").withFileName("999_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/999/profiles/BD999_001.nc").withFileName("BD999_001.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/999/profiles/D999_001.nc").withFileName("D999_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build()
        ),
        page.getPage());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/999/999_meta.nc")
        .withFileName("999_meta.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("999")
        .withAction(Action.SYNTHETIC_MERGE)
        .withFileType(ArgoFileType.METADATA)
        .withRelatedFiles(Arrays.asList(
            "aoml/999/profiles/BD999_001.nc",
            "aoml/999/profiles/D999_001.nc"
        ))
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/999/profiles/SD999_001.nc")
        .withFileName("SD999_001.nc")
        .withDac("aoml")
        .withFloatId("999")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE)
        .build());

    page = datastore.findUpdatedOrMissingSyntheticProfilesPage(DefaultIndexPageRequest.builder().withPageSize(10).build());
    assertEquals(Arrays.asList(
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("123")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/123/123_meta.nc").withFileName("123_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/123/profiles/BD123_001.nc").withFileName("BD123_001.nc")
                        .withFileStatus(FileStatus.REMOVED).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/123/profiles/D123_001.nc").withFileName("D123_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/13857/13857_meta.nc").withFileName("13857_meta.nc").withFileStatus(FileStatus.REMOVED).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/13857/profiles/BD13857_003.nc").withFileName("BD13857_003.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/13857/profiles/D13857_003.nc").withFileName("D13857_003.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build()
        ),
        page.getPage());


    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/999/999_meta.nc")
        .withFileName("999_meta.nc")
        .withDac("aoml")
        .withFloatId("999")
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    page = datastore.findUpdatedOrMissingSyntheticProfilesPage(DefaultIndexPageRequest.builder().withPageSize(10).build());
    assertEquals(Arrays.asList(
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("123")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/123/123_meta.nc").withFileName("123_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/123/profiles/BD123_001.nc").withFileName("BD123_001.nc")
                        .withFileStatus(FileStatus.REMOVED).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/123/profiles/D123_001.nc").withFileName("D123_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/13857/13857_meta.nc").withFileName("13857_meta.nc").withFileStatus(FileStatus.REMOVED).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/13857/profiles/BD13857_003.nc").withFileName("BD13857_003.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/13857/profiles/D13857_003.nc").withFileName("D13857_003.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("999")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/999/999_meta.nc").withFileName("999_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/999/profiles/BD999_001.nc").withFileName("BD999_001.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/999/profiles/D999_001.nc").withFileName("D999_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build()
        ),
        page.getPage());


    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/123_meta.nc")
        .withFileName("123_meta.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("123")
        .withAction(Action.SYNTHETIC_MERGE_REMOVE)
        .withFileType(ArgoFileType.METADATA)
        .withRelatedFiles(Arrays.asList(
            "aoml/123/profiles/BD123_001.nc",
            "aoml/123/profiles/D123_001.nc"
        ))
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/SD123_001.nc")
        .withFileName("SD123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE)
        .build());

    assertFalse(datastore.findByFile("aoml/123/profiles/SD123_001.nc").isPresent());
    assertTrue(datastore.findByFile("aoml/123/profiles/SD123_001.nc", true).isPresent());


    page = datastore.findUpdatedOrMissingSyntheticProfilesPage(DefaultIndexPageRequest.builder().withPageSize(10).build());
    assertEquals(Arrays.asList(
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/13857/13857_meta.nc").withFileName("13857_meta.nc").withFileStatus(FileStatus.REMOVED).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/13857/profiles/BD13857_003.nc").withFileName("BD13857_003.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/13857/profiles/D13857_003.nc").withFileName("D13857_003.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("999")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/999/999_meta.nc").withFileName("999_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/999/profiles/BD999_001.nc").withFileName("BD999_001.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/999/profiles/D999_001.nc").withFileName("D999_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build()
        ),
        page.getPage());
  }

  @Test
  public void testRemoveMetadata() throws Exception {

    Instant date = Instant.now();

    // no synth

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/13857_meta.nc")
        .withFileName("13857_meta.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/BD13857_001.nc")
        .withFileName("BD13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    // no synth 2

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/123_meta.nc")
        .withFileName("123_meta.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/D123_001.nc")
        .withFileName("D123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/BD123_001.nc")
        .withFileName("BD123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    // synth

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/BD13857_002.nc")
        .withFileName("BD13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/13857_meta.nc")
        .withFileName("13857_meta.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("13857")
        .withAction(Action.SYNTHETIC_MERGE)
        .withFileType(ArgoFileType.METADATA)
        .withRelatedFiles(Arrays.asList(
            "aoml/13857/profiles/D13857_002.nc",
            "aoml/13857/profiles/BD13857_002.nc"
        ))
        .build());


    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/SD13857_002.nc")
        .withFileName("SD13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13855/13855_meta.nc")
        .withFileName("13855_meta.nc")
        .withDac("aoml")
        .withFloatId("13855")
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13855/profiles/D13855_001.nc")
        .withFileName("D13855_001.nc")
        .withDac("aoml")
        .withFloatId("13855")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13855/profiles/BD13855_001.nc")
        .withFileName("BD13855_001.nc")
        .withDac("aoml")
        .withFloatId("13855")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13855/13855_meta.nc")
        .withFileName("D13855_001.nc")
        .withActionTimestamp(date)
        .withAction(Action.SYNTHETIC_MERGE)
        .withFileType(ArgoFileType.METADATA)
        .withDac("aoml")
        .withFloatId("13855")
        .withRelatedFiles(Arrays.asList(
            "aoml/13855/profiles/BD13855_001.nc",
            "aoml/13855/profiles/D13855_001.nc"
        ))
        .build());


    ProfilePage page = datastore.findUpdatedOrMissingSyntheticProfilesPage(DefaultIndexPageRequest.builder().withPageSize(100).build());
    assertEquals(Arrays.asList(ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("123")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/123/123_meta.nc").withFileName("123_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/123/profiles/BD123_001.nc").withFileName("BD123_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/123/profiles/D123_001.nc").withFileName("D123_001.nc").withFileStatus(FileStatus.ACTIVE).build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/13857/13857_meta.nc").withFileName("13857_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/13857/profiles/BD13857_001.nc").withFileName("BD13857_001.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/13857/profiles/D13857_001.nc").withFileName("D13857_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build()
        ),
        page.getPage());

    //MetadataRecord{file='aoml/13857/13857_meta.nc', date=2026-05-14T13:48:57.457848Z, latitude=0.267, latitudeMin=null, latitudeMax=null, longitude=-16.032, longitudeMin=null, longitudeMax=null, ocean=ATLANTIC_OCEAN, profilerType='845', institution='A0', dateUpdate=2026-05-14T13:48:57.457848Z, parameters='null', parameterDataMode='null', direction='null', cycleNumber='null', action=null, fileType=METADATA, fileStatus=ACTIVE, dac='aoml', floatId='13857', actionTimestamp=2026-05-14T13:48:57.723361Z, otherFields={}}

    assertEquals(MetadataRecord.builder()
        .withFile("aoml/13857/13857_meta.nc")
        .withFileName("13857_meta.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withFileType(ArgoFileType.METADATA)
        .withFileStatus(FileStatus.ACTIVE)
        .build(), datastore.findByFile("aoml/13857/13857_meta.nc").get());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/13857_meta.nc")
        .withFileName("13857_meta.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("13857")
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    page = datastore.findUpdatedOrMissingSyntheticProfilesPage(DefaultIndexPageRequest.builder().withPageSize(100).build());
    assertEquals(Arrays.asList(ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("123")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/123/123_meta.nc").withFileName("123_meta.nc").withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/123/profiles/BD123_001.nc").withFileName("BD123_001.nc").withFileStatus(FileStatus.ACTIVE)
                        .build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/123/profiles/D123_001.nc").withFileName("D123_001.nc").withFileStatus(FileStatus.ACTIVE).build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.METADATA).withFile("aoml/13857/13857_meta.nc").withFileName("13857_meta.nc").withFileStatus(FileStatus.REMOVED)
                        .build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_BIOCHEMICAL).withFile("aoml/13857/profiles/BD13857_002.nc").withFileName("BD13857_002.nc")
                        .withFileStatus(FileStatus.ACTIVE).build(),
                    MetadataRecord.builder().withDate(date).withFileType(ArgoFileType.PROFILE_CORE).withFile("aoml/13857/profiles/D13857_002.nc").withFileName("D13857_002.nc").withFileStatus(FileStatus.ACTIVE)
                        .build()
                ))
                .build()
        ),
        page.getPage());

    assertEquals(MetadataRecord.builder()
        .withFile("aoml/13857/13857_meta.nc")
        .withFileName("13857_meta.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withFileType(ArgoFileType.METADATA)
        .withFileStatus(FileStatus.REMOVED)
        .build(), datastore.findByFile("aoml/13857/13857_meta.nc", true).get());

    assertFalse(datastore.findByFile("aoml/13857/13857_meta.nc").isPresent());
  }

  @Test
  public void testFindUpdatedOrMissingMergeFilesPage() throws Exception {

    Instant date = Instant.now();

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/D123_001.nc")
        .withFileName("D123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/BD123_001.nc")
        .withFileName("BD123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    ProfilePage page1 = datastore.findUpdatedOrMissingMergeFilesPage(DefaultIndexPageRequest.builder().withPageSize(1).build());
    assertEquals(2, page1.getTotalRecords());
    assertEquals(2, page1.getTotalPages());
    assertEquals(1, page1.getPageSize());
    assertEquals(1, page1.getPageNumber());
    assertEquals(Collections.singletonList(ProfileOperation.builder()
            .withDac("aoml")
            .withFloatId("123")
            .withFiles(Arrays.asList(
                MetadataRecord.builder().withFile("aoml/123/profiles/D123_001.nc").withDate(date).withFileName("D123_001.nc").withFileStatus(FileStatus.ACTIVE).build()
            ))
            .build()),
        page1.getPage());

    ProfilePage page2 = datastore.findUpdatedOrMissingMergeFilesPage(page1.getNextPage().get());
    assertEquals(2, page2.getTotalRecords());
    assertEquals(2, page2.getTotalPages());
    assertEquals(1, page2.getPageSize());
    assertEquals(2, page2.getPageNumber());
    assertEquals(Collections.singletonList(ProfileOperation.builder()
            .withDac("aoml")
            .withFloatId("13857")
            .withFiles(Arrays.asList(
                MetadataRecord.builder().withFile("aoml/13857/profiles/D13857_001.nc").withDate(date).withFileName("D13857_001.nc").withFileStatus(FileStatus.ACTIVE)
                    .build(),
                MetadataRecord.builder().withFile("aoml/13857/profiles/D13857_002.nc").withDate(date).withFileName("D13857_002.nc").withFileStatus(FileStatus.ACTIVE)
                    .build()
            ))
            .build()),
        page2.getPage());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("13857")
        .withAction(Action.FLOAT_MERGE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("13857")
        .withAction(Action.FLOAT_MERGE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    page1 = datastore.findUpdatedOrMissingMergeFilesPage(DefaultIndexPageRequest.builder().withPageSize(1).build());
    assertEquals(2, page1.getTotalRecords());
    assertEquals(2, page1.getTotalPages());
    assertEquals(1, page1.getPageSize());
    assertEquals(1, page1.getPageNumber());
    assertEquals(Collections.singletonList(ProfileOperation.builder()
            .withDac("aoml")
            .withFloatId("123")
            .withFiles(Arrays.asList(
                MetadataRecord.builder().withFile("aoml/123/profiles/D123_001.nc").withDate(date).withFileName("D123_001.nc").withFileStatus(FileStatus.ACTIVE).build()
            ))
            .build()),
        page1.getPage());

  }

  @Test
  public void testFindRemovedMergeFilesPage() throws Exception {

    Instant date = Instant.now();

    // saved file, not merged - should be in results
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    // removed without merge timestamp should not be in results
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("13857")
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    // saved file, merged - should not be in results
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/D123_001.nc")
        .withFileName("D123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/D123_001.nc")
        .withFileName("D123_001.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("123")
        .withAction(Action.FLOAT_MERGE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    // removed file, merged - should be in results
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1111/profiles/D1111_001.nc")
        .withFileName("D1111_001.nc")
        .withDac("aoml")
        .withFloatId("1111")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1111/profiles/D1111_001.nc")
        .withFileName("D1111_001.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("1111")
        .withAction(Action.FLOAT_MERGE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1111/profiles/D1111_001.nc")
        .withFileName("D1111_001.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("1111")
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    // removed file, not merged - should not be in results

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/2222/profiles/D2222_001.nc")
        .withFileName("D2222_001.nc")
        .withDac("aoml")
        .withFloatId("2222")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(date)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/2222/profiles/D2222_001.nc")
        .withFileName("D2222_001.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("2222")
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    ProfilePage page1 = datastore.findUpdatedOrMissingMergeFilesPage(DefaultIndexPageRequest.builder().withPageSize(100).build());
    assertEquals(
        Arrays.asList(
            ProfileOperation.builder().withDac("aoml")
                .withFloatId("1111")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withFile("aoml/1111/profiles/D1111_001.nc").withDate(date).withFileName("D1111_001.nc")
                        .withFileStatus(FileStatus.REMOVED).build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Arrays.asList(
                    MetadataRecord.builder().withFile("aoml/13857/profiles/D13857_001.nc").withDate(date).withFileName("D13857_001.nc")
                        .withFileStatus(FileStatus.ACTIVE).build()
                ))
                .build()
        ),
        page1.getPage());

    // simulate callback from merge processor

    UUID traceId = UUID.randomUUID();

    datastore.updateIndex(MetadataRecord.builder()
        .withTraceId(traceId)
        .withFileName("D13857_001.nc")
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withAction(Action.FLOAT_MERGE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withActionTimestamp(Instant.now())
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withTraceId(traceId)
        .withFileName("D1111_001.nc")
        .withFile("aoml/1111/profiles/D1111_001.nc")
        .withDac("aoml")
        .withFloatId("1111")
        .withAction(Action.FLOAT_MERGE_REMOVE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withActionTimestamp(Instant.now())
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withTraceId(traceId)
        .withActionTimestamp(Instant.now())
        .withFileName("13857_prof.nc")
        .withFile("aoml/13857/13857_prof.nc")
        .withDate(Instant.now())
        .withDateUpdate(Instant.now())
        .withAction(Action.UPDATE)
        .withDac("aoml")
        .withFloatId("13857")
        .withFileType(ArgoFileType.PROFILE_MULTI_CYCLE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withTraceId(traceId)
        .withActionTimestamp(Instant.now())
        .withFileName("1111_prof.nc")
        .withFile("aoml/1111/1111_prof.nc")
        .withDate(Instant.now())
        .withDateUpdate(Instant.now())
        .withAction(Action.REMOVE)
        .withDac("aoml")
        .withFloatId("1111")
        .withFileType(ArgoFileType.PROFILE_MULTI_CYCLE)
        .build());

    page1 = datastore.findUpdatedOrMissingMergeFilesPage(DefaultIndexPageRequest.builder().withPageSize(100).build());
    assertEquals(0, page1.getTotalRecords());

    try (EntityManager em = emf.createEntityManager()) {
      EntityTransaction tx = em.getTransaction();
      tx.begin();
      try {
        assertEquals(FileStatus.REMOVED.toString(), em.find(ArgonautProfileMergeFileEntity.class, "aoml/1111/1111_prof.nc").getFileStatus());
        assertEquals(FileStatus.ACTIVE.toString(), em.find(ArgonautProfileMergeFileEntity.class, "aoml/13857/13857_prof.nc").getFileStatus());

        ArgoFloatProfileEntity d13857 = em.find(ArgoFloatProfileEntity.class, "aoml/13857/profiles/D13857_001.nc");
        assertEquals(FileStatus.ACTIVE.toString(), d13857.getFileStatus());
        assertNotNull(d13857.getMultiFloatMergeTime());

        ArgoFloatProfileEntity d1111 = em.find(ArgoFloatProfileEntity.class, "aoml/1111/profiles/D1111_001.nc");
        assertEquals(FileStatus.REMOVED.toString(), d1111.getFileStatus());
        assertNull(d1111.getMultiFloatMergeTime());

        tx.commit();
      } catch (Exception e) {
        tx.rollback();
        throw e;
      }
    }


  }

  @Test
  public void testFindUpdatedOrMissingGeoMergeFilesPage() throws Exception {

    Instant date = Instant.parse("2020-01-02T00:00:00.00Z");
    Instant now = Instant.now();

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.INDIAN_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(now)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.INDIAN_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(now)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    // removed without geo merge timestamp should not be in results
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_003.nc")
        .withFileName("D13857_003.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("003")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.INDIAN_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(now)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_003.nc")
        .withFileName("D13857_003.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("13857")
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/D123_001.nc")
        .withFileName("D123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(now)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/BD123_001.nc")
        .withFileName("BD123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(now)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    GeoMergePage page1 = datastore.findUpdatedOrMissingGeoMergeFilesPage(DefaultIndexPageRequest.builder().withPageSize(1).build());
    assertEquals(2, page1.getTotalRecords());
    assertEquals(2, page1.getTotalPages());
    assertEquals(1, page1.getPageSize());
    assertEquals(1, page1.getPageNumber());
    assertEquals(Collections.singletonList(GeoMergeInfo.builder()
            .withYear(2020)
            .withMonth(1)
            .withDay(2)
            .withOcean(ArgoOcean.ATLANTIC_OCEAN)
            .withFiles(Arrays.asList(
                MetadataRecord.builder()
                    .withFileName("D123_001.nc")
                    .withFileStatus(FileStatus.ACTIVE)
                    .withFile("aoml/123/profiles/D123_001.nc")
                    .withDac("aoml")
                    .withFloatId("123")
                    .withDate(date)
                    .build()
            ))
            .build()),
        page1.getPage());

    GeoMergePage page2 = datastore.findUpdatedOrMissingGeoMergeFilesPage(page1.getNextPage().get());
    assertEquals(2, page2.getTotalRecords());
    assertEquals(2, page2.getTotalPages());
    assertEquals(1, page2.getPageSize());
    assertEquals(2, page2.getPageNumber());
    assertEquals(Collections.singletonList(GeoMergeInfo.builder()
            .withYear(2020)
            .withMonth(1)
            .withDay(2)
            .withOcean(ArgoOcean.INDIAN_OCEAN)
            .withFiles(Arrays.asList(
                MetadataRecord.builder()
                    .withFileName("D13857_001.nc")
                    .withFileStatus(FileStatus.ACTIVE)
                    .withFile("aoml/13857/profiles/D13857_001.nc")
                    .withDac("aoml")
                    .withFloatId("13857")
                    .withDate(date)
                    .build(),
                MetadataRecord.builder()
                    .withFileName("D13857_002.nc")
                    .withFileStatus(FileStatus.ACTIVE)
                    .withFile("aoml/13857/profiles/D13857_002.nc")
                    .withDac("aoml")
                    .withFloatId("13857")
                    .withDate(date)
                    .build()
            ))
            .build()),
        page2.getPage());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("13857")
        .withAction(Action.GEO_MERGE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("13857")
        .withAction(Action.GEO_MERGE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    page1 = datastore.findUpdatedOrMissingGeoMergeFilesPage(DefaultIndexPageRequest.builder().withPageSize(1).build());
    assertEquals(2, page1.getTotalRecords());
    assertEquals(2, page1.getTotalPages());
    assertEquals(1, page1.getPageSize());
    assertEquals(1, page1.getPageNumber());
    assertEquals(Collections.singletonList(GeoMergeInfo.builder()
            .withYear(2020)
            .withMonth(1)
            .withDay(2)
            .withOcean(ArgoOcean.ATLANTIC_OCEAN)
            .withFiles(Arrays.asList(
                MetadataRecord.builder()
                    .withFileName("D123_001.nc")
                    .withFileStatus(FileStatus.ACTIVE)
                    .withFile("aoml/123/profiles/D123_001.nc")
                    .withDac("aoml")
                    .withFloatId("123")
                    .withDate(date)
                    .build()
            ))
            .build()),
        page1.getPage());

  }

  @Test
  public void testFindUpdatedOrMissingGeoMergeFilesPageMissingDate() throws Exception {

    Instant date = Instant.parse("2020-01-02T00:00:00.00Z");
    Instant now = Instant.now();

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
//        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.INDIAN_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(now)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
//        .withOcean(ArgoOcean.INDIAN_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(now)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    // removed without geo merge timestamp should not be in results
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_003.nc")
        .withFileName("D13857_003.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("003")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.INDIAN_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(now)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_003.nc")
        .withFileName("D13857_003.nc")
        .withActionTimestamp(date)
        .withDac("aoml")
        .withFloatId("13857")
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/D123_001.nc")
        .withFileName("D123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
//        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(now)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/BD123_001.nc")
        .withFileName("BD123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(now)
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    GeoMergePage page1 = datastore.findUpdatedOrMissingGeoMergeFilesPage(DefaultIndexPageRequest.builder().withPageSize(1).build());
    assertEquals(0, page1.getTotalRecords());


  }

  @Test
  public void testFindRemovedGeoMergeFilesPage() throws Exception {

    // saved file, not merged - should be in results
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(Instant.now())
        .withDate(Instant.parse("2026-05-01T00:00:00Z"))
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.now())
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    // saved file, merged - should not be in results
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/D123_001.nc")
        .withFileName("D123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(Instant.now())
        .withDate(Instant.parse("2026-05-02T00:00:00Z"))
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.now())
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/D123_001.nc")
        .withFileName("D123_001.nc")
        .withActionTimestamp(Instant.now())
        .withDac("aoml")
        .withFloatId("123")
        .withAction(Action.GEO_MERGE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    // removed file, merged - should be in results
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1111/profiles/D1111_001.nc")
        .withFileName("D1111_001.nc")
        .withDac("aoml")
        .withFloatId("1111")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(Instant.now())
        .withDate(Instant.parse("2026-05-03T00:00:00Z"))
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.INDIAN_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.now())
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1111/profiles/D1111_001.nc")
        .withFileName("D1111_001.nc")
        .withActionTimestamp(Instant.now())
        .withDac("aoml")
        .withFloatId("1111")
        .withAction(Action.GEO_MERGE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1111/profiles/D1111_001.nc")
        .withFileName("D1111_001.nc")
        .withActionTimestamp(Instant.now())
        .withDac("aoml")
        .withFloatId("1111")
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    // removed file, not merged - should not be in results

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/2222/profiles/D2222_001.nc")
        .withFileName("D2222_001.nc")
        .withDac("aoml")
        .withFloatId("2222")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(Instant.now())
        .withDate(Instant.parse("2026-05-04T00:00:00Z"))
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.now())
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/2222/profiles/D2222_001.nc")
        .withFileName("D2222_001.nc")
        .withActionTimestamp(Instant.now())
        .withDac("aoml")
        .withFloatId("2222")
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    GeoMergePage page1 = datastore.findUpdatedOrMissingGeoMergeFilesPage(DefaultIndexPageRequest.builder().withPageSize(100).build());
    assertEquals(
        Arrays.asList(
            GeoMergeInfo.builder()
                .withYear(2026)
                .withMonth(5)
                .withDay(1)
                .withOcean(ArgoOcean.ATLANTIC_OCEAN)
                .withFiles(Arrays.asList(
                    MetadataRecord.builder()
                        .withFileName("D13857_001.nc")
                        .withFileStatus(FileStatus.ACTIVE)
                        .withDac("aoml")
                        .withFloatId("13857")
                        .withFile("aoml/13857/profiles/D13857_001.nc")
                        .withDate(Instant.parse("2026-05-01T00:00:00Z"))
                        .build()
                ))
                .build(),
            GeoMergeInfo.builder()
                .withYear(2026)
                .withMonth(5)
                .withDay(3)
                .withOcean(ArgoOcean.INDIAN_OCEAN)
                .withFiles(Arrays.asList(
                    MetadataRecord.builder()
                        .withFileName("D1111_001.nc")
                        .withFileStatus(FileStatus.REMOVED)
                        .withDac("aoml")
                        .withFloatId("1111")
                        .withFile("aoml/1111/profiles/D1111_001.nc")
                        .withDate(Instant.parse("2026-05-03T00:00:00Z"))
                        .build()
                ))
                .build()
        ),
        page1.getPage());

    // simulate callback from merge processor

    UUID traceId = UUID.randomUUID();

    datastore.updateIndex(MetadataRecord.builder()
        .withTraceId(traceId)
        .withFileName("D13857_001.nc")
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withAction(Action.GEO_MERGE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withActionTimestamp(Instant.now())
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withTraceId(traceId)
        .withFileName("D1111_001.nc")
        .withFile("aoml/1111/profiles/D1111_001.nc")
        .withDac("aoml")
        .withFloatId("1111")
        .withAction(Action.GEO_MERGE_REMOVE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withActionTimestamp(Instant.now())
        .build());

    page1 = datastore.findUpdatedOrMissingGeoMergeFilesPage(DefaultIndexPageRequest.builder().withPageSize(100).build());
    assertEquals(0, page1.getTotalRecords());

    try (EntityManager em = emf.createEntityManager()) {
      EntityTransaction tx = em.getTransaction();
      tx.begin();
      try {

        ArgoFloatProfileEntity d13857 = em.find(ArgoFloatProfileEntity.class, "aoml/13857/profiles/D13857_001.nc");
        assertEquals(FileStatus.ACTIVE.toString(), d13857.getFileStatus());
        assertNotNull(d13857.getGeoMergeTime());

        ArgoFloatProfileEntity d1111 = em.find(ArgoFloatProfileEntity.class, "aoml/1111/profiles/D1111_001.nc");
        assertEquals(FileStatus.REMOVED.toString(), d1111.getFileStatus());
        assertNull(d1111.getGeoMergeTime());

        tx.commit();
      } catch (Exception e) {
        tx.rollback();
        throw e;
      }
    }


  }

  @Test
  public void testFindRemovedFilesPage() throws Exception {
    Instant date = Instant.now();

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(Instant.now())
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.now())
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(Instant.now())
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.now())
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/13857_meta.nc")
        .withFileName("13857_meta.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withActionTimestamp(Instant.now())
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.now())
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13855/13855_meta.nc")
        .withFileName("13855_meta.nc")
        .withDac("aoml")
        .withFloatId("13855")
        .withActionTimestamp(Instant.now())
        .withDate(date)
        .withLatitude(0.267)
        .withLongitude(-16.032)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.now())
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13855/profiles/BD13855_001.nc")
        .withFileName("BD13855_001.nc")
        .withDac("aoml")
        .withFloatId("13855")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(Instant.now())
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.now())
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13855/profiles/BD13855_002.nc")
        .withFileName("BD13855_002.nc")
        .withDac("aoml")
        .withFloatId("13855")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(Instant.now())
        .withDate(date)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.now())
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());


    RemovedFilePage page = datastore.findRemovedFilesPage(DefaultRemovedFileSearch.builder().withPageSize(100).build());
    assertEquals(1, page.getPageNumber());
    assertEquals(0, page.getTotalRecords());
    assertEquals(0, page.getPage().size());



    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withActionTimestamp(Instant.parse("2025-10-10T12:00:00Z"))
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/13857_meta.nc")
        .withFileName("13857_meta.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withActionTimestamp(Instant.parse("2025-10-10T13:00:00Z"))
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13855/profiles/BD13855_001.nc")
        .withFileName("BD13855_001.nc")
        .withDac("aoml")
        .withFloatId("13855")
        .withCycleNumber("001")
        .withActionTimestamp(Instant.parse("2025-10-10T14:00:00Z"))
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());


    page = datastore.findRemovedFilesPage(DefaultRemovedFileSearch.builder().withPageSize(1).withPageNumber(1).build());
    assertEquals(3, page.getTotalRecords());
    assertEquals(1, page.getPageNumber());
    assertEquals(1, page.getPageSize());


    assertEquals(Arrays.asList(ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13855")
                .withFiles(Collections.singletonList(
                    MetadataRecord.builder()
                        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
                        .withFile("aoml/13855/profiles/BD13855_001.nc")
                        .withFileName("BD13855_001.nc")
                        .withFileStatus(FileStatus.REMOVED)
                        .withActionTimestamp(Instant.parse("2025-10-10T14:00:00Z"))
                        .withDate(date)
                        .build()
                ))
                .build()
        ),
        page.getPage());


    page = datastore.findRemovedFilesPage(DefaultRemovedFileSearch.builder().withPageSize(1).withPageNumber(2).build());
    assertEquals(3, page.getTotalRecords());
    assertEquals(2, page.getPageNumber());
    assertEquals(1, page.getPageSize());


    assertEquals(Arrays.asList(
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Collections.singletonList(
                    MetadataRecord.builder()
                        .withFileType(ArgoFileType.PROFILE_CORE)
                        .withFile("aoml/13857/profiles/D13857_001.nc")
                        .withFileName("D13857_001.nc")
                        .withFileStatus(FileStatus.REMOVED)
                        .withActionTimestamp(Instant.parse("2025-10-10T12:00:00Z"))
                        .withDate(date)
                        .build()
                ))
                .build()
        ),
        page.getPage());

    page = datastore.findRemovedFilesPage(DefaultRemovedFileSearch.builder().withPageSize(1).withPageNumber(3).build());
    assertEquals(3, page.getTotalRecords());
    assertEquals(3, page.getPageNumber());
    assertEquals(1, page.getPageSize());

    assertEquals(Arrays.asList(
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Collections.singletonList(
                    MetadataRecord.builder()
                        .withFileType(ArgoFileType.METADATA)
                        .withFile("aoml/13857/13857_meta.nc")
                        .withFileName("13857_meta.nc")
                        .withFileStatus(FileStatus.REMOVED)
                        .withActionTimestamp(Instant.parse("2025-10-10T13:00:00Z"))
                        .withDate(date)
                        .build()
                ))
                .build()
        ),
        page.getPage());

    page = datastore.findRemovedFilesPage(DefaultRemovedFileSearch.builder().withForFileTypes(Collections.singletonList(ArgoFileType.METADATA)).withPageSize(100).build());

    assertEquals(Arrays.asList(
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Collections.singletonList(
                    MetadataRecord.builder()
                        .withFileType(ArgoFileType.METADATA)
                        .withFile("aoml/13857/13857_meta.nc")
                        .withFileName("13857_meta.nc")
                        .withFileStatus(FileStatus.REMOVED)
                        .withActionTimestamp(Instant.parse("2025-10-10T13:00:00Z"))
                        .withDate(date)
                        .build()
                ))
                .build()
        ),
        page.getPage());

    page = datastore.findRemovedFilesPage(DefaultRemovedFileSearch.builder().withOlderThan(Instant.parse("2025-10-10T13:00:00Z")).withPageSize(100).build());

    assertEquals(Arrays.asList(
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Collections.singletonList(
                    MetadataRecord.builder()
                        .withFileType(ArgoFileType.PROFILE_CORE)
                        .withFile("aoml/13857/profiles/D13857_001.nc")
                        .withFileName("D13857_001.nc")
                        .withFileStatus(FileStatus.REMOVED)
                        .withActionTimestamp(Instant.parse("2025-10-10T12:00:00Z"))
                        .withDate(date)
                        .build()
                ))
                .build()
        ),
        page.getPage());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13855/13855_meta.nc")
        .withFileName("13855_meta.nc")
        .withDac("aoml")
        .withFloatId("13855")
        .withActionTimestamp(Instant.parse("2025-10-10T13:00:00Z"))
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13855/profiles/BD13855_002.nc")
        .withFileName("BD13855_002.nc")
        .withDac("aoml")
        .withFloatId("13855")
        .withCycleNumber("002")
        .withActionTimestamp(Instant.parse("2025-10-10T14:00:00Z"))
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withActionTimestamp(Instant.parse("2025-10-10T14:00:00Z"))
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());


    page = datastore.findRemovedFilesPage(DefaultRemovedFileSearch.builder().withPageSize(100).build());

    assertEquals(Arrays.asList(
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13855")
                .withFiles(Collections.singletonList(
                    MetadataRecord.builder()
                        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
                        .withFile("aoml/13855/profiles/BD13855_001.nc")
                        .withFileName("BD13855_001.nc")
                        .withFileStatus(FileStatus.REMOVED)
                        .withActionTimestamp(Instant.parse("2025-10-10T14:00:00Z"))
                        .withDate(date)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13855")
                .withFiles(Collections.singletonList(
                    MetadataRecord.builder()
                        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
                        .withFile("aoml/13855/profiles/BD13855_002.nc")
                        .withFileName("BD13855_002.nc")
                        .withFileStatus(FileStatus.REMOVED)
                        .withActionTimestamp(Instant.parse("2025-10-10T14:00:00Z"))
                        .withDate(date)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Collections.singletonList(
                    MetadataRecord.builder()
                        .withFileType(ArgoFileType.PROFILE_CORE)
                        .withFile("aoml/13857/profiles/D13857_001.nc")
                        .withFileName("D13857_001.nc")
                        .withFileStatus(FileStatus.REMOVED)
                        .withActionTimestamp(Instant.parse("2025-10-10T12:00:00Z"))
                        .withDate(date)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Collections.singletonList(
                    MetadataRecord.builder()
                        .withFileType(ArgoFileType.PROFILE_CORE)
                        .withFile("aoml/13857/profiles/D13857_002.nc")
                        .withFileName("D13857_002.nc")
                        .withFileStatus(FileStatus.REMOVED)
                        .withActionTimestamp(Instant.parse("2025-10-10T14:00:00Z"))
                        .withDate(date)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13855")
                .withFiles(Collections.singletonList(
                    MetadataRecord.builder()
                        .withFileType(ArgoFileType.METADATA)
                        .withFile("aoml/13855/13855_meta.nc")
                        .withFileName("13855_meta.nc")
                        .withFileStatus(FileStatus.REMOVED)
                        .withActionTimestamp(Instant.parse("2025-10-10T13:00:00Z"))
                        .withDate(date)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Collections.singletonList(
                    MetadataRecord.builder()
                        .withFileType(ArgoFileType.METADATA)
                        .withFile("aoml/13857/13857_meta.nc")
                        .withFileName("13857_meta.nc")
                        .withFileStatus(FileStatus.REMOVED)
                        .withActionTimestamp(Instant.parse("2025-10-10T13:00:00Z"))
                        .withDate(date)
                        .build()
                ))
                .build()

        ),
        page.getPage());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13855/13855_meta.nc")
        .withFileName("13855_meta.nc")
        .withDac("aoml")
        .withFloatId("13855")
        .withActionTimestamp(Instant.parse("2025-10-10T13:00:00Z"))
        .withAction(Action.DELETE_REMOVED_FILE)
        .withFileType(ArgoFileType.METADATA)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13855/profiles/BD13855_002.nc")
        .withFileName("BD13855_002.nc")
        .withDac("aoml")
        .withFloatId("13855")
        .withCycleNumber("002")
        .withActionTimestamp(Instant.parse("2025-10-10T14:00:00Z"))
        .withAction(Action.DELETE_REMOVED_FILE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withActionTimestamp(Instant.parse("2025-10-10T14:00:00Z"))
        .withAction(Action.DELETE_REMOVED_FILE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());


    page = datastore.findRemovedFilesPage(DefaultRemovedFileSearch.builder().withPageSize(100).build());

    assertEquals(Arrays.asList(
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13855")
                .withFiles(Collections.singletonList(
                    MetadataRecord.builder()
                        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
                        .withFile("aoml/13855/profiles/BD13855_001.nc")
                        .withFileName("BD13855_001.nc")
                        .withFileStatus(FileStatus.REMOVED)
                        .withActionTimestamp(Instant.parse("2025-10-10T14:00:00Z"))
                        .withDate(date)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Collections.singletonList(
                    MetadataRecord.builder()
                        .withFileType(ArgoFileType.PROFILE_CORE)
                        .withFile("aoml/13857/profiles/D13857_001.nc")
                        .withFileName("D13857_001.nc")
                        .withFileStatus(FileStatus.REMOVED)
                        .withActionTimestamp(Instant.parse("2025-10-10T12:00:00Z"))
                        .withDate(date)
                        .build()
                ))
                .build(),
            ProfileOperation.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFiles(Collections.singletonList(
                    MetadataRecord.builder()
                        .withFileType(ArgoFileType.METADATA)
                        .withFile("aoml/13857/13857_meta.nc")
                        .withFileName("13857_meta.nc")
                        .withFileStatus(FileStatus.REMOVED)
                        .withActionTimestamp(Instant.parse("2025-10-10T13:00:00Z"))
                        .withDate(date)
                        .build()
                ))
                .build()

        ),
        page.getPage());

  }

  @Test
  public void testFindLatest() throws Exception {

    Instant now = Instant.parse("2026-09-25T01:00:00Z");

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(Instant.parse("2025-10-10T14:00:00Z"))
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.parse("2025-10-10T14:00:00Z"))
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/R13857_001.nc")
        .withFileName("R13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("R")
        .withProfileMode(ProfileMode.REAL_TIME)
        .withActionTimestamp(now)
        .withDate(Instant.parse("2025-10-10T14:00:00Z"))
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.parse("2025-10-10T14:00:00Z"))
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withProfileMode(ProfileMode.REAL_TIME)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(Instant.parse("2026-09-24T01:00:00Z"))
        .withDate(Instant.parse("2025-10-10T14:00:00Z"))
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.parse("2025-10-10T14:00:00Z"))
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/R13857_002.nc")
        .withFileName("R13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("R")
        .withProfileMode(ProfileMode.REAL_TIME)
        .withActionTimestamp(Instant.parse("2026-09-24T01:00:00Z"))
        .withDate(Instant.parse("2025-10-10T14:00:00Z"))
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.parse("2025-10-10T14:00:00Z"))
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withProfileMode(ProfileMode.REAL_TIME)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/D123_001.nc")
        .withFileName("D123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(Instant.parse("2026-09-23T01:00:00Z"))
        .withDate(Instant.parse("2025-10-10T14:00:00Z"))
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.parse("2025-10-10T14:00:00Z"))
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/123/profiles/R123_001.nc")
        .withFileName("R123_001.nc")
        .withDac("aoml")
        .withFloatId("123")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("R")
        .withProfileMode(ProfileMode.REAL_TIME)
        .withActionTimestamp(Instant.parse("2026-09-23T01:00:00Z"))
        .withDate(Instant.parse("2025-10-10T14:00:00Z"))
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.parse("2025-10-10T14:00:00Z"))
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withProfileMode(ProfileMode.REAL_TIME)
        .build());

    // not core profile, should not be in results
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1111/profiles/BD1111_001.nc")
        .withFileName("BD1111_001.nc")
        .withDac("aoml")
        .withFloatId("1111")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(Instant.parse("2025-10-10T14:00:00Z"))
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.parse("2025-10-10T14:00:00Z"))
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .build());


    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/2222/profiles/D2222_001.nc")
        .withFileName("D2222_001.nc")
        .withDac("aoml")
        .withFloatId("2222")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(Instant.parse("2026-09-24T00:00:00Z"))
        .withDate(Instant.parse("2025-10-10T14:01:00Z"))
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.parse("2025-10-10T14:00:00Z"))
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/2222/profiles/R2222_001.nc")
        .withFileName("R2222_001.nc")
        .withDac("aoml")
        .withFloatId("2222")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("R")
        .withProfileMode(ProfileMode.REAL_TIME)
        .withActionTimestamp(Instant.parse("2026-09-24T00:00:00Z"))
        .withDate(Instant.parse("2025-10-10T14:00:01Z"))
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.parse("2025-10-10T14:00:00Z"))
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withProfileMode(ProfileMode.REAL_TIME)
        .build());




    ProfileOperation results = datastore.findUpdatedOrMissingLatestMergeFiles(DefaultRecentProfileSearch.builder()
            .withLastUpdatedDateGe(Instant.parse("2026-09-24T00:00:00Z"))
            .withLastUpdatedDateLt(Instant.parse("2026-09-25T00:00:00Z"))
            .withProfileMode(ProfileMode.DELAYED_MODE)
            .withLimit(1000)
        .build());
    assertEquals(ProfileOperation.builder()
        .withFileName("D20260924")
        .withFiles(Arrays.asList(
            MetadataRecord.builder()
                .withDac("aoml")
                .withFloatId("13857")
                .withFile("aoml/13857/profiles/D13857_002.nc")
                .withFileName("D13857_002.nc")
                .withFileStatus(FileStatus.ACTIVE)
                .withCycleNumber("002")
                .withActionTimestamp(Instant.parse("2026-09-24T01:00:00Z"))
                .withDate(Instant.parse("2025-10-10T14:00:00Z"))
                .withFileType(ArgoFileType.PROFILE_CORE)
                .build(),
            MetadataRecord.builder()
                .withDac("aoml")
                .withFloatId("2222")
                .withFile("aoml/2222/profiles/D2222_001.nc")
                .withFileName("D2222_001.nc")
                .withFileStatus(FileStatus.ACTIVE)
                .withCycleNumber("001")
                .withActionTimestamp(Instant.parse("2026-09-24T00:00:00Z"))
                .withDate(Instant.parse("2025-10-10T14:01:00Z"))
                .withFileType(ArgoFileType.PROFILE_CORE)
                .build()
        ))
        .build(),
        results);

    results = datastore.findUpdatedOrMissingLatestMergeFiles(DefaultRecentProfileSearch.builder()
        .withLastUpdatedDateGe(Instant.parse("2026-09-24T00:00:00Z"))
        .withLastUpdatedDateLt(Instant.parse("2026-09-25T00:00:00Z"))
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withLimit(1)
        .build());
    assertEquals(ProfileOperation.builder()
            .withFileName("D20260924")
            .withFiles(Arrays.asList(
                MetadataRecord.builder()
                    .withDac("aoml")
                    .withFloatId("13857")
                    .withFile("aoml/13857/profiles/D13857_002.nc")
                    .withFileName("D13857_002.nc")
                    .withFileStatus(FileStatus.ACTIVE)
                    .withCycleNumber("002")
                    .withActionTimestamp(Instant.parse("2026-09-24T01:00:00Z"))
                    .withDate(Instant.parse("2025-10-10T14:00:00Z"))
                    .withFileType(ArgoFileType.PROFILE_CORE)
                    .build()
            ))
            .build(),
        results);


    results = datastore.findUpdatedOrMissingLatestMergeFiles(DefaultRecentProfileSearch.builder()
        .withLastUpdatedDateGe(Instant.parse("2026-09-24T00:00:00Z"))
        .withLastUpdatedDateLt(Instant.parse("2026-09-25T00:00:00Z"))
        .withProfileMode(ProfileMode.REAL_TIME)
        .withLimit(1000)
        .build());
    assertEquals(ProfileOperation.builder()
            .withFileName("R20260924")
            .withFiles(Arrays.asList(
                MetadataRecord.builder()
                    .withDac("aoml")
                    .withFloatId("13857")
                    .withFile("aoml/13857/profiles/R13857_002.nc")
                    .withFileName("R13857_002.nc")
                    .withFileStatus(FileStatus.ACTIVE)
                    .withCycleNumber("002")
                    .withActionTimestamp(Instant.parse("2026-09-24T01:00:00Z"))
                    .withDate(Instant.parse("2025-10-10T14:00:00Z"))
                    .withFileType(ArgoFileType.PROFILE_CORE)
                    .build(),
                MetadataRecord.builder()
                    .withDac("aoml")
                    .withFloatId("2222")
                    .withFile("aoml/2222/profiles/R2222_001.nc")
                    .withFileName("R2222_001.nc")
                    .withFileStatus(FileStatus.ACTIVE)
                    .withCycleNumber("001")
                    .withActionTimestamp(Instant.parse("2026-09-24T00:00:00Z"))
                    .withDate(Instant.parse("2025-10-10T14:00:01Z"))
                    .withFileType(ArgoFileType.PROFILE_CORE)
                    .build()
            ))
            .build(),
        results);


    results = datastore.findUpdatedOrMissingLatestMergeFiles(DefaultRecentProfileSearch.builder()
        .withLastUpdatedDateGe(Instant.parse("2026-09-25T00:00:00Z"))
        .withLastUpdatedDateLt(Instant.parse("2026-09-26T00:00:00Z"))
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withLimit(1000)
        .build());
    assertEquals(ProfileOperation.builder()
            .withFileName("D20260925")
            .withFiles(Arrays.asList(
                MetadataRecord.builder()
                    .withDac("aoml")
                    .withFloatId("13857")
                    .withFile("aoml/13857/profiles/D13857_001.nc")
                    .withFileName("D13857_001.nc")
                    .withFileStatus(FileStatus.ACTIVE)
                    .withCycleNumber("001")
                    .withActionTimestamp(now)
                    .withDate(Instant.parse("2025-10-10T14:00:00Z"))
                    .withFileType(ArgoFileType.PROFILE_CORE)
                    .build()
            ))
            .build(),
        results);


    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/R13857_002.nc")
        .withFileName("R13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withActionTimestamp(now)
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());


    results = datastore.findUpdatedOrMissingLatestMergeFiles(DefaultRecentProfileSearch.builder()
        .withLastUpdatedDateGe(Instant.parse("2026-09-24T00:00:00Z"))
        .withLastUpdatedDateLt(Instant.parse("2026-09-25T00:00:00Z"))
        .withProfileMode(ProfileMode.REAL_TIME)
        .withLimit(1000)
        .build());
    assertEquals(ProfileOperation.builder()
            .withFileName("R20260924")
            .withFiles(Arrays.asList(
                MetadataRecord.builder()
                    .withDac("aoml")
                    .withFloatId("2222")
                    .withFile("aoml/2222/profiles/R2222_001.nc")
                    .withFileName("R2222_001.nc")
                    .withFileStatus(FileStatus.ACTIVE)
                    .withCycleNumber("001")
                    .withActionTimestamp(Instant.parse("2026-09-24T00:00:00Z"))
                    .withDate(Instant.parse("2025-10-10T14:00:01Z"))
                    .withFileType(ArgoFileType.PROFILE_CORE)
                    .build()
            ))
            .build(),
        results);


    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withActionTimestamp(now)
        .withAction(Action.LATEST_MERGE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withRelatedFiles(Collections.singletonList("D20260924"))
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/2222/profiles/D2222_001.nc")
        .withFileName("D2222_001.nc")
        .withDac("aoml")
        .withFloatId("2222")
        .withActionTimestamp(now)
        .withAction(Action.LATEST_MERGE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withRelatedFiles(Collections.singletonList("D20260924"))
        .build());


    results = datastore.findUpdatedOrMissingLatestMergeFiles(DefaultRecentProfileSearch.builder()
        .withLastUpdatedDateGe(Instant.parse("2026-09-24T00:00:00Z"))
        .withLastUpdatedDateLt(Instant.parse("2026-09-25T00:00:00Z"))
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withLimit(1000)
        .build());
    assertEquals(ProfileOperation.builder()
            .withFileName("D20260924")
            .build(),
        results);


    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/2222/profiles/D2222_001.nc")
        .withFileName("D2222_001.nc")
        .withDac("aoml")
        .withFloatId("2222")
        .withActionTimestamp(now)
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());


    results = datastore.findUpdatedOrMissingLatestMergeFiles(DefaultRecentProfileSearch.builder()
        .withLastUpdatedDateGe(Instant.parse("2026-09-24T00:00:00Z"))
        .withLastUpdatedDateLt(Instant.parse("2026-09-25T00:00:00Z"))
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withLimit(1000)
        .build());
    assertEquals(ProfileOperation.builder()
            .withFileName("D20260924")
            .withFiles(Arrays.asList(
                MetadataRecord.builder()
                    .withDac("aoml")
                    .withFloatId("13857")
                    .withFile("aoml/13857/profiles/D13857_002.nc")
                    .withFileName("D13857_002.nc")
                    .withFileStatus(FileStatus.ACTIVE)
                    .withCycleNumber("002")
                    .withActionTimestamp(Instant.parse("2026-09-24T01:00:00Z"))
                    .withDate(Instant.parse("2025-10-10T14:00:00Z"))
                    .withFileType(ArgoFileType.PROFILE_CORE)
                    .build(),
                MetadataRecord.builder()
                    .withDac("aoml")
                    .withFloatId("2222")
                    .withFile("aoml/2222/profiles/D2222_001.nc")
                    .withFileName("D2222_001.nc")
                    .withFileStatus(FileStatus.REMOVED)
                    .withCycleNumber("001")
                    .withActionTimestamp(Instant.parse("2026-09-24T00:00:00Z"))
                    .withDate(Instant.parse("2025-10-10T14:01:00Z"))
                    .withFileType(ArgoFileType.PROFILE_CORE)
                    .build()
            ))
            .build(),
        results);


    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withActionTimestamp(now)
        .withAction(Action.LATEST_MERGE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withRelatedFiles(Collections.singletonList("D20260924"))
        .build());


    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/2222/profiles/D2222_001.nc")
        .withFileName("D2222_001.nc")
        .withDac("aoml")
        .withFloatId("2222")
        .withActionTimestamp(now)
        .withAction(Action.LATEST_MERGE_REMOVE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withRelatedFiles(Collections.singletonList("D20260924"))
        .build());


    results = datastore.findUpdatedOrMissingLatestMergeFiles(DefaultRecentProfileSearch.builder()
        .withLastUpdatedDateGe(Instant.parse("2026-09-24T00:00:00Z"))
        .withLastUpdatedDateLt(Instant.parse("2026-09-25T00:00:00Z"))
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withLimit(1000)
        .build());
    assertEquals(ProfileOperation.builder()
            .withFileName("D20260924")
            .build(),
        results);


    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_002.nc")
        .withFileName("D13857_002.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(Instant.parse("2026-09-24T01:00:00Z"))
        .withDate(Instant.parse("2025-10-10T14:00:00Z"))
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.parse("2025-10-10T14:00:00Z"))
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .build());


    results = datastore.findUpdatedOrMissingLatestMergeFiles(DefaultRecentProfileSearch.builder()
        .withLastUpdatedDateGe(Instant.parse("2026-09-24T00:00:00Z"))
        .withLastUpdatedDateLt(Instant.parse("2026-09-25T00:00:00Z"))
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withLimit(1000)
        .build());
    assertEquals(ProfileOperation.builder()
            .withFileName("D20260924")
            .withFiles(Arrays.asList(
                MetadataRecord.builder()
                    .withDac("aoml")
                    .withFloatId("13857")
                    .withFile("aoml/13857/profiles/D13857_002.nc")
                    .withFileName("D13857_002.nc")
                    .withFileStatus(FileStatus.ACTIVE)
                    .withCycleNumber("002")
                    .withActionTimestamp(Instant.parse("2026-09-24T01:00:00Z"))
                    .withDate(Instant.parse("2025-10-10T14:00:00Z"))
                    .withFileType(ArgoFileType.PROFILE_CORE)
                    .build()
            ))
            .build(),
        results);

  }

  @Test
  public void testFindBioProfileIndex() throws Exception {

    Instant now = Instant.parse("2026-09-25T01:00:00Z");

    // should not be in results, core profile
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(Instant.parse("2025-10-10T14:00:00Z"))
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.parse("2025-10-10T14:00:00Z"))
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build());

    // in results
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1901378/profiles/BD1901378_002.nc")
        .withFileName("BD1901378_002.nc")
        .withDac("aoml")
        .withFloatId("1901378")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("RRRDRRD")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(Instant.parse("2009-10-13T13:05:57Z"))
        .withLatitude(31.7562)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-64.2821)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("846")
        .withInstitution("AO")
        .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
        .withParameters(Arrays.asList("PRES", "TEMP_DOXY BPHASE_DOXY", "DOXY UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    // in results
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1901378/profiles/BD1901378_003.nc")
        .withFileName("BD1901378_003.nc")
        .withDac("aoml")
        .withFloatId("1901378")
        .withCycleNumber("003")
        .withDirection("A")
        .withParameterDataMode("RRRDRRD")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(Instant.parse("2009-10-14T13:36:42Z"))
        .withLatitude(31.741)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-64.323)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("846")
        .withInstitution("AO")
        .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
        .withParameters(Arrays.asList("PRES", "TEMP_DOXY BPHASE_DOXY", "DOXY UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());


    // in results
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1901378/profiles/BD1901378_001.nc")
        .withFileName("BD1901378_001.nc")
        .withDac("aoml")
        .withFloatId("1901378")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("RRRDRRD")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(Instant.parse("2009-10-12T13:39:09Z"))
        .withLatitude(31.6897)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-64.2017)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("846")
        .withInstitution("AO")
        .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
        .withParameters(Arrays.asList("PRES", "TEMP_DOXY BPHASE_DOXY", "DOXY UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());


    // not in results, removed
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1901378/profiles/BD1901378_004.nc")
        .withFileName("BD1901378_004.nc")
        .withDac("aoml")
        .withFloatId("1901378")
        .withCycleNumber("004")
        .withDirection("A")
        .withParameterDataMode("RRRDRRD")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(Instant.parse("2009-10-12T13:39:09Z"))
        .withLatitude(31.6897)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-64.2017)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("846")
        .withInstitution("AO")
        .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
        .withParameters(Arrays.asList("PRES", "TEMP_DOXY BPHASE_DOXY", "DOXY UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1901378/profiles/BD1901378_004.nc")
        .withFileName("BD1901378_004.nc")
        .withDac("aoml")
        .withFloatId("1901378")
        .withCycleNumber("004")
        .withActionTimestamp(now)
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build());

    MetadataRecordPage results = datastore.getBioProfileIndexPage(DefaultIndexPageRequest.builder().withPageSize(2).withPageNumber(1).build());

    assertEquals(DefaultMetadataRecordPage.builder()
            .withTotalRecords(3)
            .withPage(Arrays.asList(
                MetadataRecord.builder()
                    .withFile("aoml/1901378/profiles/BD1901378_001.nc")
                    .withDate(Instant.parse("2009-10-12T13:39:09Z"))
                    .withLatitude(31.6897)
                    .withLongitude(-64.2017)
                    .withOcean(ArgoOcean.ATLANTIC_OCEAN)
                    .withProfilerType("846")
                    .withInstitution("AO")
                    .withParameters(Arrays.asList("PRES", "TEMP_DOXY BPHASE_DOXY", "DOXY UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE"))
                    .withParameterDataMode("RRRDRRD")
                    .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
                    .build(),
                MetadataRecord.builder()
                    .withFile("aoml/1901378/profiles/BD1901378_002.nc")
                    .withDate(Instant.parse("2009-10-13T13:05:57Z"))
                    .withLatitude(31.7562)
                    .withLongitude(-64.2821)
                    .withOcean(ArgoOcean.ATLANTIC_OCEAN)
                    .withProfilerType("846")
                    .withInstitution("AO")
                    .withParameters(Arrays.asList("PRES", "TEMP_DOXY BPHASE_DOXY", "DOXY UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE"))
                    .withParameterDataMode("RRRDRRD")
                    .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
                    .build()
            ))
            .withIndexPageRequest(DefaultIndexPageRequest.builder().withPageNumber(1).withPageSize(2).build())
            .build(),
        results);


    results = datastore.getBioProfileIndexPage(DefaultIndexPageRequest.builder().withPageSize(2).withPageNumber(2).build());

    assertEquals(DefaultMetadataRecordPage.builder()
            .withTotalRecords(3)
            .withPage(Arrays.asList(
                MetadataRecord.builder()
                    .withFile("aoml/1901378/profiles/BD1901378_003.nc")
                    .withDate(Instant.parse("2009-10-14T13:36:42Z"))
                    .withLatitude(31.741)
                    .withLongitude(-64.323)
                    .withOcean(ArgoOcean.ATLANTIC_OCEAN)
                    .withProfilerType("846")
                    .withInstitution("AO")
                    .withParameters(Arrays.asList("PRES", "TEMP_DOXY BPHASE_DOXY", "DOXY UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE"))
                    .withParameterDataMode("RRRDRRD")
                    .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
                    .build()
            ))
            .withIndexPageRequest(DefaultIndexPageRequest.builder().withPageNumber(2).withPageSize(2).build())
            .build(),
        results);

  }

  @Test
  public void testFindBioTrajectoryIndex() throws Exception {
    // Example of both 'R' and 'D' trajectories:
    //    https://data-argo.ifremer.fr/dac/aoml/1902367/
    // Example of 'BD' trajectory (no example in the user guide):
    //    https://data-argo.ifremer.fr/dac/bodc/6904189/
    Instant now = Instant.parse("2026-09-25T11:22:33Z");

    datastore.updateIndex(MetadataRecord.builder()
            .withFile("bodc/6904189/6904189_BRtraj.nc")
            .withFileName("6904189_BRtraj.nc")
            .withDac("bodc")
            .withFloatId("6904189")
            .withCycleNumber("001")
            .withDirection("A")
            .withParameterDataMode("D")
            .withProfileMode(ProfileMode.REAL_TIME)
            .withActionTimestamp(now)
            .withDate(Instant.parse("2024-01-10T01:30:18Z")) // 20240110013018
            // Test omitting lat/lons
            .withOcean(ArgoOcean.ATLANTIC_OCEAN)
            .withProfilerType("836")
            .withInstitution("BO")
            .withFileStatus(FileStatus.ACTIVE)
            .withDateUpdate(Instant.parse("2025-10-10T14:00:11Z"))
            .withParameters(Arrays.asList("PRES", "C1PHASE_DOXY", "C2PHASE_DOXY", "TEMP_DOXY", "DOXY", "RAW_DOWNWELLING_IRRADIANCE380", "RAW_DOWNWELLING_IRRADIANCE412", "RAW_DOWNWELLING_IRRADIANCE490", "RAW_DOWNWELLING_PAR", "DOWN_IRRADIANCE380", "DOWN_IRRADIANCE412", "DOWN_IRRADIANCE490", "DOWNWELLING_PAR", "VRS_PH", "PH_IN_SITU_FREE", "PH_IN_SITU_TOTAL", "FLUORESCENCE_CHLA", "BETA_BACKSCATTERING700", "FLUORESCENCE_CDOM", "CHLA", "BBP700", "CDOM", "TEMP_NITRATE", "TEMP_SPECTROPHOTOMETER_NITRATE", "HUMIDITY_NITRATE", "UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_DARK_NITRATE_STD", "FIT_ERROR_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE", "PPOX_DOXY"))
            .withAction(Action.UPDATE)
            .withFileType(ArgoFileType.BIO_TRAJECTORY)
            .build());

    datastore.updateIndex(MetadataRecord.builder()
            .withFile("csio/2901550/2901550_BRtraj.nc")
            .withFileName("2901550_BRtraj.nc")
            .withDac("csio")
            .withFloatId("2901550")
            .withCycleNumber("002")
            .withDirection("A")
            .withParameterDataMode("RRRDRRD")
            .withProfileMode(ProfileMode.REAL_TIME)
            .withActionTimestamp(now)
            .withDate(Instant.parse("2024-11-16T06:06:44Z")) // 20241116060644
            .withLatitudeMax(36.813)
            .withLatitudeMin(27.921)
            .withLongitudeMax(155.622)
            .withLongitudeMin(134.477)
            .withProfilerType("841")
            .withInstitution("HZ")
            .withFileStatus(FileStatus.ACTIVE)
            .withDateUpdate(Instant.parse("2025-10-10T14:00:22Z"))
            .withParameters(Arrays.asList("PRES", "C1PHASE_DOXY", "C2PHASE_DOXY", "TEMP_DOXY", "DOXY", "PPOX_DOXY"))
            .withAction(Action.UPDATE)
            .withFileType(ArgoFileType.BIO_TRAJECTORY)
            .build());

    datastore.updateIndex(MetadataRecord.builder()
            .withFile("csio/2901551/2901551_BRtraj.nc")
            .withFileName("2901551_BRtraj.nc")
            .withDac("csio")
            .withFloatId("2901551")
            .withCycleNumber("003")
            .withDirection("A")
            .withParameterDataMode("D")
            .withProfileMode(ProfileMode.REAL_TIME)
            .withActionTimestamp(now)
            .withDate(Instant.parse("2024-11-16T06:06:54Z")) // 20241116060654
            .withLatitudeMax(29.891)
            .withLatitudeMin(23.523)
            .withLongitudeMax(149.631)
            .withLongitudeMin(139.986)
            .withProfilerType("841")
            .withInstitution("HZ")
            .withFileStatus(FileStatus.ACTIVE)
            .withDateUpdate(Instant.parse("2025-10-10T14:00:33Z"))
            .withParameters(Arrays.asList("PRES", "C1PHASE_DOXY", "C2PHASE_DOXY", "TEMP_DOXY", "DOXY", "PPOX_DOXY"))
            .withAction(Action.UPDATE)
            .withFileType(ArgoFileType.BIO_TRAJECTORY)
            .build());

    MetadataRecordPage results = datastore.getBioTrajectoryIndexPage(DefaultIndexPageRequest.builder().withPageSize(2).withPageNumber(1).build());

    assertEquals(DefaultMetadataRecordPage.builder()
                    .withTotalRecords(3)
                    .withPage(Arrays.asList(
                            MetadataRecord.builder()
                                  .withFile("bodc/6904189/6904189_BRtraj.nc")
                                  .withProfilerType("836")
                                  .withInstitution("BO")
                                  .withParameters(Arrays.asList("PRES", "C1PHASE_DOXY", "C2PHASE_DOXY", "TEMP_DOXY", "DOXY", "RAW_DOWNWELLING_IRRADIANCE380", "RAW_DOWNWELLING_IRRADIANCE412", "RAW_DOWNWELLING_IRRADIANCE490", "RAW_DOWNWELLING_PAR", "DOWN_IRRADIANCE380", "DOWN_IRRADIANCE412", "DOWN_IRRADIANCE490", "DOWNWELLING_PAR", "VRS_PH", "PH_IN_SITU_FREE", "PH_IN_SITU_TOTAL", "FLUORESCENCE_CHLA", "BETA_BACKSCATTERING700", "FLUORESCENCE_CDOM", "CHLA", "BBP700", "CDOM", "TEMP_NITRATE", "TEMP_SPECTROPHOTOMETER_NITRATE", "HUMIDITY_NITRATE", "UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_DARK_NITRATE_STD", "FIT_ERROR_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE", "PPOX_DOXY"))
                                  .withDateUpdate(Instant.parse("2025-10-10T14:00:11Z"))
                                  .build(),
                            MetadataRecord.builder()
                                    .withFile("csio/2901550/2901550_BRtraj.nc")
                                    .withLatitudeMax(36.813)
                                    .withLatitudeMin(27.921)
                                    .withLongitudeMax(155.622)
                                    .withLongitudeMin(134.477)
                                    .withProfilerType("841")
                                    .withInstitution("HZ")
                                    .withParameters(Arrays.asList("PRES", "C1PHASE_DOXY", "C2PHASE_DOXY", "TEMP_DOXY", "DOXY", "PPOX_DOXY"))
                                    .withDateUpdate(Instant.parse("2025-10-10T14:00:22Z"))
                                    .build()
                    ))
                    .withIndexPageRequest(DefaultIndexPageRequest.builder().withPageNumber(1).withPageSize(2).build())
                    .build(),
            results);
  }

  @Test
  public void testFindSynthIndex() throws Exception {

    Instant now = Instant.parse("2026-09-25T01:00:00Z");

    // should not be in results, core profile
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(Instant.parse("2025-10-10T14:00:00Z"))
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(Instant.parse("2025-10-10T14:00:00Z"))
        .withParameters(Arrays.asList("params"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .build());

    // in results
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1901378/profiles/SD1901378_002.nc")
        .withFileName("SD1901378_002.nc")
        .withDac("aoml")
        .withFloatId("1901378")
        .withCycleNumber("002")
        .withDirection("A")
        .withParameterDataMode("RRRDRRD")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(Instant.parse("2009-10-13T13:05:57Z"))
        .withLatitude(31.7562)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-64.2821)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("846")
        .withInstitution("AO")
        .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
        .withParameters(Arrays.asList("PRES", "TEMP_DOXY BPHASE_DOXY", "DOXY UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE)
        .build());

    // in results
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1901378/profiles/SD1901378_003.nc")
        .withFileName("SD1901378_003.nc")
        .withDac("aoml")
        .withFloatId("1901378")
        .withCycleNumber("003")
        .withDirection("A")
        .withParameterDataMode("RRRDRRD")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(Instant.parse("2009-10-14T13:36:42Z"))
        .withLatitude(31.741)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-64.323)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("846")
        .withInstitution("AO")
        .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
        .withParameters(Arrays.asList("PRES", "TEMP_DOXY BPHASE_DOXY", "DOXY UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE)
        .build());


    // in results
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1901378/profiles/SD1901378_001.nc")
        .withFileName("SD1901378_001.nc")
        .withDac("aoml")
        .withFloatId("1901378")
        .withCycleNumber("001")
        .withDirection("A")
        .withParameterDataMode("RRRDRRD")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(Instant.parse("2009-10-12T13:39:09Z"))
        .withLatitude(31.6897)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-64.2017)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("846")
        .withInstitution("AO")
        .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
        .withParameters(Arrays.asList("PRES", "TEMP_DOXY BPHASE_DOXY", "DOXY UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE)
        .build());


    // not in results, removed
    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1901378/profiles/SD1901378_004.nc")
        .withFileName("SD1901378_004.nc")
        .withDac("aoml")
        .withFloatId("1901378")
        .withCycleNumber("004")
        .withDirection("A")
        .withParameterDataMode("RRRDRRD")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withActionTimestamp(now)
        .withDate(Instant.parse("2009-10-12T13:39:09Z"))
        .withLatitude(31.6897)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-64.2017)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("846")
        .withInstitution("AO")
        .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
        .withParameters(Arrays.asList("PRES", "TEMP_DOXY BPHASE_DOXY", "DOXY UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE"))
        .withAction(Action.UPDATE)
        .withFileType(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE)
        .build());

    datastore.updateIndex(MetadataRecord.builder()
        .withFile("aoml/1901378/profiles/SD1901378_004.nc")
        .withFileName("SD1901378_004.nc")
        .withDac("aoml")
        .withFloatId("1901378")
        .withCycleNumber("004")
        .withActionTimestamp(now)
        .withAction(Action.REMOVE)
        .withFileType(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE)
        .build());




    MetadataRecordPage results = datastore.getSyntheticProfileIndexPage(DefaultIndexPageRequest.builder().withPageSize(2).withPageNumber(1).build());

    assertEquals(DefaultMetadataRecordPage.builder()
            .withTotalRecords(3)
            .withPage(Arrays.asList(
                MetadataRecord.builder()
                    .withFile("aoml/1901378/profiles/SD1901378_001.nc")
                    .withDate(Instant.parse("2009-10-12T13:39:09Z"))
                    .withLatitude(31.6897)
                    .withLongitude(-64.2017)
                    .withOcean(ArgoOcean.ATLANTIC_OCEAN)
                    .withProfilerType("846")
                    .withInstitution("AO")
                    .withParameters(Arrays.asList("PRES", "TEMP_DOXY BPHASE_DOXY", "DOXY UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE"))
                    .withParameterDataMode("RRRDRRD")
                    .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
                    .build(),
                MetadataRecord.builder()
                    .withFile("aoml/1901378/profiles/SD1901378_002.nc")
                    .withDate(Instant.parse("2009-10-13T13:05:57Z"))
                    .withLatitude(31.7562)
                    .withLongitude(-64.2821)
                    .withOcean(ArgoOcean.ATLANTIC_OCEAN)
                    .withProfilerType("846")
                    .withInstitution("AO")
                    .withParameters(Arrays.asList("PRES", "TEMP_DOXY BPHASE_DOXY", "DOXY UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE"))
                    .withParameterDataMode("RRRDRRD")
                    .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
                    .build()
            ))
            .withIndexPageRequest(DefaultIndexPageRequest.builder().withPageNumber(1).withPageSize(2).build())
            .build(),
        results);


    results = datastore.getSyntheticProfileIndexPage(DefaultIndexPageRequest.builder().withPageSize(2).withPageNumber(2).build());

    assertEquals(DefaultMetadataRecordPage.builder()
            .withTotalRecords(3)
            .withPage(Arrays.asList(
                MetadataRecord.builder()
                    .withFile("aoml/1901378/profiles/SD1901378_003.nc")
                    .withDate(Instant.parse("2009-10-14T13:36:42Z"))
                    .withLatitude(31.741)
                    .withLongitude(-64.323)
                    .withOcean(ArgoOcean.ATLANTIC_OCEAN)
                    .withProfilerType("846")
                    .withInstitution("AO")
                    .withParameters(Arrays.asList("PRES", "TEMP_DOXY BPHASE_DOXY", "DOXY UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE"))
                    .withParameterDataMode("RRRDRRD")
                    .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
                    .build()
            ))
            .withIndexPageRequest(DefaultIndexPageRequest.builder().withPageNumber(2).withPageSize(2).build())
            .build(),
        results);

  }

  @Test
  public void testFindCoreProfileIndex() throws Exception {

    Instant now = Instant.parse("2026-09-25T01:00:00Z");

    // should be in results, core profile
    datastore.updateIndex(MetadataRecord.builder()
            .withFile("aoml/13857/profiles/D13857_001.nc")
            .withFileName("D13857_001.nc")
            .withDac("aoml")
            .withFloatId("13857")
            .withCycleNumber("001")
            .withDirection("A")
            .withParameterDataMode("D")
            .withActionTimestamp(now)
            .withDate(Instant.parse("2025-10-10T14:00:00Z"))
            .withLatitude(0.267)
            .withLatitudeMin(0.1)
            .withLatitudeMax(0.4)
            .withLongitude(-16.032)
            .withLongitudeMin(-17.0)
            .withLongitudeMax(-14.0)
            .withOcean(ArgoOcean.ATLANTIC_OCEAN)
            .withProfilerType("845")
            .withInstitution("AO")
            .withDateUpdate(Instant.parse("2025-10-10T14:00:00Z"))
            .withParameters(Arrays.asList("params"))
            .withAction(Action.UPDATE)
            .withFileType(ArgoFileType.PROFILE_CORE)
            .withProfileMode(ProfileMode.DELAYED_MODE)
            .build());

    // synthetic shouldn't be in results
    datastore.updateIndex(MetadataRecord.builder()
            .withFile("aoml/1901378/profiles/SD1901378_002.nc")
            .withFileName("SD1901378_002.nc")
            .withDac("aoml")
            .withFloatId("1901378")
            .withCycleNumber("002")
            .withDirection("A")
            .withParameterDataMode("RRRDRRD")
            .withProfileMode(ProfileMode.DELAYED_MODE)
            .withActionTimestamp(now)
            .withDate(Instant.parse("2009-10-13T13:05:57Z"))
            .withLatitude(31.7562)
            .withLatitudeMin(0.1)
            .withLatitudeMax(0.4)
            .withLongitude(-64.2821)
            .withLongitudeMin(-17.0)
            .withLongitudeMax(-14.0)
            .withOcean(ArgoOcean.ATLANTIC_OCEAN)
            .withProfilerType("846")
            .withInstitution("AO")
            .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
            .withParameters(Arrays.asList("PRES", "TEMP_DOXY BPHASE_DOXY", "DOXY UV_INTENSITY_DARK_NITRATE", "UV_INTENSITY_NITRATE", "NITRATE"))
            .withAction(Action.UPDATE)
            .withFileType(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE)
            .build());

    // in results
    datastore.updateIndex(MetadataRecord.builder()
            .withFile("aoml/1901378/profiles/D1901378_003.nc")
            .withFileName("D1901378_003.nc")
            .withDac("aoml")
            .withFloatId("1901378")
            .withCycleNumber("003")
            .withDirection("A")
            .withParameterDataMode("RRRDRRD")
            .withActionTimestamp(now)
            .withDate(Instant.parse("2009-10-14T13:36:42Z"))
            .withLatitude(31.741)
            .withLatitudeMin(0.1)
            .withLatitudeMax(0.4)
            .withLongitude(-64.323)
            .withLongitudeMin(-17.0)
            .withLongitudeMax(-14.0)
            .withOcean(ArgoOcean.ATLANTIC_OCEAN)
            .withProfilerType("846")
            .withInstitution("AO")
            .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
            .withParameters(Arrays.asList("params"))
            .withAction(Action.UPDATE)
            .withFileType(ArgoFileType.PROFILE_CORE)
            .withProfileMode(ProfileMode.DELAYED_MODE)
            .build());


    // in results
    datastore.updateIndex(MetadataRecord.builder()
            .withFile("aoml/1901378/profiles/D1901378_001.nc")
            .withFileName("D1901378_001.nc")
            .withDac("aoml")
            .withFloatId("1901378")
            .withCycleNumber("001")
            .withDirection("A")
            .withParameterDataMode("RRRDRRD")
            .withActionTimestamp(now)
            .withDate(Instant.parse("2009-10-12T13:39:09Z"))
            .withLatitude(31.6897)
            .withLatitudeMin(0.1)
            .withLatitudeMax(0.4)
            .withLongitude(-64.2017)
            .withLongitudeMin(-17.0)
            .withLongitudeMax(-14.0)
            .withOcean(ArgoOcean.ATLANTIC_OCEAN)
            .withProfilerType("846")
            .withInstitution("AO")
            .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
            .withParameters(Arrays.asList("params"))
            .withAction(Action.UPDATE)
            .withFileType(ArgoFileType.PROFILE_CORE)
            .withProfileMode(ProfileMode.DELAYED_MODE)
            .build());

    MetadataRecordPage results = datastore.getCoreProfileIndexPage(DefaultIndexPageRequest.builder().withPageSize(2).withPageNumber(1).build());

    assertEquals(DefaultMetadataRecordPage.builder()
                    .withTotalRecords(3)
                    .withPage(Arrays.asList(
                            MetadataRecord.builder()
                                    .withFile("aoml/13857/profiles/D13857_001.nc")
                                    .withDate(Instant.parse("2025-10-10T14:00:00Z"))
                                    .withLatitude(0.267)
                                    .withLongitude(-16.032)
                                    .withOcean(ArgoOcean.ATLANTIC_OCEAN)
                                    .withProfilerType("845")
                                    .withInstitution("AO")
                                    .withParameters(Arrays.asList("params"))
                                    .withParameterDataMode("D")
                                    .withDateUpdate(Instant.parse("2025-10-10T14:00:00Z"))
                                    .build(),
                            MetadataRecord.builder()
                                    .withFile("aoml/1901378/profiles/D1901378_001.nc")
                                    .withDate(Instant.parse("2009-10-12T13:39:09Z"))
                                    .withLatitude(31.6897)
                                    .withLongitude(-64.2017)
                                    .withOcean(ArgoOcean.ATLANTIC_OCEAN)
                                    .withProfilerType("846")
                                    .withInstitution("AO")
                                    .withParameters(Arrays.asList("params"))
                                    .withParameterDataMode("RRRDRRD")
                                    .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
                                    .build()
                    ))
                    .withIndexPageRequest(DefaultIndexPageRequest.builder().withPageNumber(1).withPageSize(2).build())
                    .build(),
            results);

    results = datastore.getCoreProfileIndexPage(DefaultIndexPageRequest.builder().withPageSize(2).withPageNumber(2).build());

    assertEquals(DefaultMetadataRecordPage.builder()
                    .withTotalRecords(3)
                    .withPage(Arrays.asList(
                            MetadataRecord.builder()
                                    .withFile("aoml/1901378/profiles/D1901378_003.nc")
                                    .withDate(Instant.parse("2009-10-14T13:36:42Z"))
                                    .withLatitude(31.741)
                                    .withLongitude(-64.323)
                                    .withOcean(ArgoOcean.ATLANTIC_OCEAN)
                                    .withProfilerType("846")
                                    .withInstitution("AO")
                                    .withParameters(Arrays.asList("params"))
                                    .withParameterDataMode("RRRDRRD")
                                    .withDateUpdate(Instant.parse("2026-06-24T06:05:15Z"))
                                    .build()
                    ))
                    .withIndexPageRequest(DefaultIndexPageRequest.builder().withPageNumber(2).withPageSize(2).build())
                    .build(),
            results);

  }

  @Test
  public void testFindWeeklyProfileIndex() throws Exception {
    Instant now = Instant.parse("2026-09-25T01:00:22Z");

    // checking filter of files from past week
    Instant t0 = Instant.now().minus(Duration.ofDays(8));
    Instant t1 = Instant.now().minus(Duration.ofDays(5));

    // should not be in results
    datastore.updateIndex(MetadataRecord.builder()
            .withFile("aoml/13857/profiles/D13857_001.nc")
            .withFileName("D13857_001.nc")
            .withDac("aoml")
            .withFloatId("13857")
            .withCycleNumber("001")
            .withDirection("A")
            .withParameterDataMode("D")
            .withActionTimestamp(now)
            .withDate(Instant.parse("2026-10-10T14:00:00Z"))
            .withLatitude(0.267)
            .withLatitudeMin(0.1)
            .withLatitudeMax(0.4)
            .withLongitude(-16.032)
            .withLongitudeMin(-17.0)
            .withLongitudeMax(-14.0)
            .withOcean(ArgoOcean.ATLANTIC_OCEAN)
            .withProfilerType("845")
            .withInstitution("AO")
            .withDateUpdate(t0) // older than week
            .withParameters(Arrays.asList("params"))
            .withAction(Action.UPDATE)
            .withFileType(ArgoFileType.PROFILE_CORE)
            .withProfileMode(ProfileMode.DELAYED_MODE)
            .build());


    // should be in results
    datastore.updateIndex(MetadataRecord.builder()
            .withFile("aoml/1901378/profiles/D1901378_002.nc")
            .withFileName("D1901378_002.nc")
            .withDac("aoml")
            .withFloatId("1901378")
            .withCycleNumber("002")
            .withDirection("A")
            .withParameterDataMode("RRRDRRD")
            .withActionTimestamp(now)
            .withDate(Instant.parse("2026-10-11T14:00:00Z"))
            .withLatitude(31.741)
            .withLatitudeMin(0.1)
            .withLatitudeMax(0.4)
            .withLongitude(-64.323)
            .withLongitudeMin(-17.0)
            .withLongitudeMax(-14.0)
            .withOcean(ArgoOcean.ATLANTIC_OCEAN)
            .withProfilerType("846")
            .withInstitution("AO")
            .withDateUpdate(t1) // younger than week
            .withParameters(Arrays.asList("params"))
            .withAction(Action.UPDATE)
            .withFileType(ArgoFileType.PROFILE_CORE)
            .withProfileMode(ProfileMode.DELAYED_MODE)
            .build());

    MetadataRecordPage results = datastore.getWeeklyProfileIndexPage(DefaultIndexPageRequest.builder().withPageSize(2).withPageNumber(1).build());

    assertEquals(DefaultMetadataRecordPage.builder()
                    .withTotalRecords(1)
                    .withPage(Arrays.asList(
                            MetadataRecord.builder()
                                    .withFile("aoml/1901378/profiles/D1901378_002.nc")
                                    .withDate(Instant.parse("2026-10-11T14:00:00Z"))
                                    .withLatitude(31.741)
                                    .withLongitude(-64.323)
                                    .withOcean(ArgoOcean.ATLANTIC_OCEAN)
                                    .withProfilerType("846")
                                    .withInstitution("AO")
                                    .withParameters(Arrays.asList("params"))
                                    .withParameterDataMode("RRRDRRD")
                                    .withDateUpdate(t1)
                                    .build()
                    ))
                    .withIndexPageRequest(DefaultIndexPageRequest.builder().withPageNumber(1).withPageSize(2).build())
                    .build(),
            results);
  }

  @Test
  public void testFindGlobalMetaIndex() throws Exception {

    Instant now = Instant.parse("2026-09-25T01:00:00Z");

    datastore.updateIndex(MetadataRecord.builder()
            .withFile("aoml/13857/13857_meta.nc")
            .withFileName("13857_meta.nc")
            .withDac("aoml")
            .withFloatId("13857")
            .withCycleNumber("001")
            .withDirection("A")
            .withParameterDataMode("D")
            .withActionTimestamp(now)
            .withDate(Instant.parse("2025-10-10T14:00:11Z"))
            .withLatitude(0.267)
            .withLatitudeMin(0.1)
            .withLatitudeMax(0.4)
            .withLongitude(-16.032)
            .withLongitudeMin(-17.0)
            .withLongitudeMax(-14.0)
            .withOcean(ArgoOcean.ATLANTIC_OCEAN)
            .withProfilerType("845")
            .withInstitution("AO")
            .withDateUpdate(Instant.parse("2026-10-10T14:00:12Z"))
            .withParameters(Arrays.asList("params"))
            .withAction(Action.UPDATE)
            .withFileType(ArgoFileType.METADATA)
            .withProfileMode(ProfileMode.DELAYED_MODE)
            .build());

    datastore.updateIndex(MetadataRecord.builder()
            .withFile("aoml/13858/13858_meta.nc")
            .withFileName("13858_meta.nc")
            .withDac("aoml")
            .withFloatId("13858")
            .withCycleNumber("002")
            .withDirection("A")
            .withParameterDataMode("D")
            .withActionTimestamp(now)
            .withDate(Instant.parse("2025-10-10T14:00:22Z"))
            .withLatitude(0.267)
            .withLatitudeMin(0.1)
            .withLatitudeMax(0.4)
            .withLongitude(-16.032)
            .withLongitudeMin(-17.0)
            .withLongitudeMax(-14.0)
            .withOcean(ArgoOcean.ATLANTIC_OCEAN)
            .withProfilerType("846")
            .withInstitution("AO")
            .withDateUpdate(Instant.parse("2026-10-10T14:00:13Z"))
            .withParameters(Arrays.asList("params"))
            .withAction(Action.UPDATE)
            .withFileType(ArgoFileType.METADATA)
            .withProfileMode(ProfileMode.DELAYED_MODE)
            .build());

    MetadataRecordPage results = datastore.getGlobalMetaIndexPage(DefaultIndexPageRequest.builder().withPageSize(2).withPageNumber(1).build());

    assertEquals(DefaultMetadataRecordPage.builder()
                    .withTotalRecords(2)
                    .withPage(Arrays.asList(
                            MetadataRecord.builder()
                                    .withFile("aoml/13857/13857_meta.nc")
                                    .withProfilerType("845")
                                    .withInstitution("AO")
                                    .withDateUpdate(Instant.parse("2026-10-10T14:00:12Z"))
                                    .build(),
                            MetadataRecord.builder()
                                    .withFile("aoml/13858/13858_meta.nc")
                                    .withProfilerType("846")
                                    .withInstitution("AO")
                                    .withDateUpdate(Instant.parse("2026-10-10T14:00:13Z"))
                                    .build()
                    ))
                    .withIndexPageRequest(DefaultIndexPageRequest.builder().withPageNumber(1).withPageSize(2).build())
                    .build(),
            results);

  }

  @Test
  public void testFindWeeklyMetaIndex() throws Exception {
    Instant now = Instant.parse("2026-09-25T01:00:22Z");

    // checking filter of files from past week
    Instant t0 = Instant.now().minus(Duration.ofDays(8));
    Instant t1 = Instant.now().minus(Duration.ofDays(5));

    datastore.updateIndex(MetadataRecord.builder()
            .withFile("aoml/13857/13857_meta.nc")
            .withFileName("13857_meta.nc")
            .withDac("aoml")
            .withFloatId("13857")
            .withCycleNumber("001")
            .withDirection("A")
            .withParameterDataMode("D")
            .withActionTimestamp(now)
            .withDate(Instant.parse("2025-10-16T14:00:11Z"))
            .withLatitude(0.267)
            .withLatitudeMin(0.1)
            .withLatitudeMax(0.4)
            .withLongitude(-16.032)
            .withLongitudeMin(-17.0)
            .withLongitudeMax(-14.0)
            .withOcean(ArgoOcean.ATLANTIC_OCEAN)
            .withProfilerType("845")
            .withInstitution("AO")
            .withDateUpdate(t0) // 8 days ago!, so don't parse
            .withParameters(Arrays.asList("params"))
            .withAction(Action.UPDATE)
            .withFileType(ArgoFileType.METADATA)
            .withProfileMode(ProfileMode.DELAYED_MODE)
            .build());

    datastore.updateIndex(MetadataRecord.builder()
            .withFile("aoml/13858/13858_meta.nc")
            .withFileName("13858_meta.nc")
            .withDac("aoml")
            .withFloatId("13858")
            .withCycleNumber("002")
            .withDirection("A")
            .withParameterDataMode("D")
            .withActionTimestamp(now)
            .withDate(Instant.parse("2025-10-18T14:00:22Z"))
            .withLatitude(0.267)
            .withLatitudeMin(0.1)
            .withLatitudeMax(0.4)
            .withLongitude(-16.032)
            .withLongitudeMin(-17.0)
            .withLongitudeMax(-14.0)
            .withOcean(ArgoOcean.ATLANTIC_OCEAN)
            .withProfilerType("846")
            .withInstitution("AO")
            .withDateUpdate(t1) // 5 days ago!, so parse
            .withParameters(Arrays.asList("params"))
            .withAction(Action.UPDATE)
            .withFileType(ArgoFileType.METADATA)
            .withProfileMode(ProfileMode.DELAYED_MODE)
            .build());

    MetadataRecordPage results = datastore.getWeeklyMetaIndexPage(DefaultIndexPageRequest.builder().withPageSize(2).withPageNumber(1).build());

    assertEquals(DefaultMetadataRecordPage.builder()
                    .withTotalRecords(1)
                    .withPage(Arrays.asList(
                            MetadataRecord.builder()
                                    .withFile("aoml/13858/13858_meta.nc")
                                    .withProfilerType("846")
                                    .withInstitution("AO")
                                    .withDateUpdate(t1)
                                    .build()
                    ))
                    .withIndexPageRequest(DefaultIndexPageRequest.builder().withPageNumber(1).withPageSize(2).build())
                    .build(),
            results);

  }



  @Test
  public void testReplaceProfileDelayedMode() throws Exception {
    Instant date1 = Instant.now();

    MetadataRecord real = MetadataRecord.builder()
        .withFile("aoml/13857/profiles/R13857_001.nc")
        .withFileName("R13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withDirection("A")
        .withParameterDataMode("R")
        .withProfileMode(ProfileMode.REAL_TIME)
        .withCycleNumber("001")
        .withDate(date1)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date1)
        .withParameters(List.of("params"))
        .withAction(Action.UPDATE)
        .withActionTimestamp(Instant.now())
        .withFileType(ArgoFileType.PROFILE_CORE)
        .build();
    datastore.updateIndex(real);

    verifyNoInteractions(auditSender, messageSender);

    Instant dateUpdate1 = date1.plusSeconds(60);
    MetadataRecord realUpdate = MetadataRecord.builder(real)
        .withDateUpdate(dateUpdate1)
        .build();
    datastore.updateIndex(realUpdate);

    verifyNoInteractions(auditSender, messageSender);

    Instant dateUpdate2 = dateUpdate1.plusSeconds(60);
    MetadataRecord delayedUpdate = MetadataRecord.builder(realUpdate)
        .withFile("aoml/13857/profiles/D13857_001.nc")
        .withFileName("D13857_001.nc")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withDateUpdate(dateUpdate2)
        .build();

    datastore.updateIndex(delayedUpdate);

    NcSubmissionMessage expected = NcSubmissionMessage.builder()
        .withOperation(Operation.REMOVE)
        .withFileName("R13857_001.nc")
        .withFileType(ArgoFileType.PROFILE_CORE)
        .withDac("aoml")
        .withTimestamp(delayedUpdate.getActionTimestamp())
        .withTraceId(delayedUpdate.getTraceId())
        .withFloatId("13857")
        .build();

    verify(auditSender, times(1)).removalStarted(eq(expected));
    verify(messageSender, times(1)).sendJson(eq(fileMoveQueue),eq(jsonMapper.writeValueAsString(expected)));

  }


  @Test
  public void testReplaceBioProfileDelayedMode() throws Exception {
    Instant date1 = Instant.now();

    MetadataRecord real = MetadataRecord.builder()
        .withFile("aoml/13857/profiles/BR13857_001.nc")
        .withFileName("BR13857_001.nc")
        .withDac("aoml")
        .withFloatId("13857")
        .withDirection("A")
        .withParameterDataMode("R")
        .withProfileMode(ProfileMode.REAL_TIME)
        .withCycleNumber("001")
        .withDate(date1)
        .withLatitude(0.267)
        .withLatitudeMin(0.1)
        .withLatitudeMax(0.4)
        .withLongitude(-16.032)
        .withLongitudeMin(-17.0)
        .withLongitudeMax(-14.0)
        .withOcean(ArgoOcean.ATLANTIC_OCEAN)
        .withProfilerType("845")
        .withInstitution("A0")
        .withDateUpdate(date1)
        .withParameters(List.of("params"))
        .withAction(Action.UPDATE)
        .withActionTimestamp(Instant.now())
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .build();
    datastore.updateIndex(real);

    verifyNoInteractions(auditSender, messageSender);

    Instant dateUpdate1 = date1.plusSeconds(60);
    MetadataRecord realUpdate = MetadataRecord.builder(real)
        .withDateUpdate(dateUpdate1)
        .build();
    datastore.updateIndex(realUpdate);

    verifyNoInteractions(auditSender, messageSender);

    Instant dateUpdate2 = dateUpdate1.plusSeconds(60);
    MetadataRecord delayedUpdate = MetadataRecord.builder(realUpdate)
        .withFile("aoml/13857/profiles/BD13857_001.nc")
        .withFileName("BD13857_001.nc")
        .withParameterDataMode("D")
        .withProfileMode(ProfileMode.DELAYED_MODE)
        .withDateUpdate(dateUpdate2)
        .build();

    datastore.updateIndex(delayedUpdate);

    NcSubmissionMessage expected = NcSubmissionMessage.builder()
        .withOperation(Operation.REMOVE)
        .withFileName("BR13857_001.nc")
        .withFileType(ArgoFileType.PROFILE_BIOCHEMICAL)
        .withDac("aoml")
        .withTimestamp(delayedUpdate.getActionTimestamp())
        .withTraceId(delayedUpdate.getTraceId())
        .withFloatId("13857")
        .build();

    verify(auditSender, times(1)).removalStarted(eq(expected));
    verify(messageSender, times(1)).sendJson(eq(fileMoveQueue),eq(jsonMapper.writeValueAsString(expected)));

  }
}