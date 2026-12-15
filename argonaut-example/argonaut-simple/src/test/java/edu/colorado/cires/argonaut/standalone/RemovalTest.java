package edu.colorado.cires.argonaut.standalone;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.colorado.cires.argonaut.audit.jpa.entity.ArgonautAuditEntity;
import edu.colorado.cires.argonaut.metadata.jpa.entity.ArgoFloatMetadataEntity;
import edu.colorado.cires.argonaut.metadata.jpa.entity.ArgoFloatTechnicalInfoEntity;
import edu.colorado.cires.argonaut.metadata.jpa.entity.ArgoFloatTrajectoryEntity;
import edu.colorado.cires.argonaut.metadata.jpa.entity.ArgonautFileRemovedTimeEntity;
import edu.colorado.cires.argonaut.metadata.jpa.entity.ArgoFloatProfileEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import org.apache.camel.test.spring.junit5.CamelSpringTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.ContextConfiguration;
import tools.jackson.databind.json.JsonMapper;

@CamelSpringTest
@ContextConfiguration({"RemovalTest.xml"})
@DirtiesContext(classMode = ClassMode.AFTER_EACH_TEST_METHOD)
public class RemovalTest {

  static {
    System.setProperty("camel.threads.virtual.enabled", "true");
  }

  @Autowired
  @Qualifier("jsonMapper")
  private JsonMapper jsonMapper;

  @Autowired
  @Qualifier("entityManagerFactory")
  private EntityManagerFactory entityManagerFactory;

  @Autowired
  @Qualifier("auditEntityManagerFactory")
  private EntityManagerFactory auditEntityManagerFactory;

  @BeforeEach
  @AfterEach
  public void setup() throws Exception {
    TestDataContext.clear(entityManagerFactory, auditEntityManagerFactory);
  }

  @Test
  public void testValidRemoval() throws Exception {

    Files.createDirectories(TestDataContext.workDir.resolve("temp"));

    List<Path> toBeRemoved = Arrays.asList(
        Paths.get("src/test/resources/dac/coriolis/6903062/profiles/D6903062_307.nc"),
        Paths.get("src/test/resources/dac/coriolis/6901982/profiles/D6901982_296.nc"),
        Paths.get("src/test/resources/dac/aoml/7900664/profiles/D7900664_315.nc")
    );

    List<Path> submissions = new ArrayList<>(Arrays.asList(
        Paths.get("src/test/resources/dac/bodc/1901918/profiles/R1901918_022.nc"),
        Paths.get("src/test/resources/dac/coriolis/6903151/profiles/R6903151_005.nc")
    ));

    submissions.addAll(toBeRemoved);

    // copy before moving to prevent state where file is picked up halfway
    for (Path file : submissions) {
      Path tempFile = TestDataContext.workDir.resolve("temp").resolve(file.getFileName());
      Files.copy(file, tempFile);
      String dac = file.getName(4).toString();
      Files.move(tempFile, TestDataContext.submissionDacDir.resolve(dac).resolve("submit").resolve(file.getFileName()));
    }

    await().pollInterval(Duration.ofSeconds(10)).atMost(Duration.ofMinutes(4)).untilAsserted(() -> {

      submissions.stream().map(path -> path.subpath(4, 8).toString()).forEach(path -> {
        try (EntityManager em = entityManagerFactory.createEntityManager()) {
          ArgoFloatProfileEntity profile = em.find(ArgoFloatProfileEntity.class, path);
          assertNotNull(profile, "missing " + path);
          assertEquals("ACTIVE", profile.getFileStatus());
        }
      });
    });

    submissions.stream()
        .forEach(path -> {
          assertTrue(Files.exists(TestDataContext.outputDir.resolve("dac").resolve(path.subpath(4, 8))));
          assertTrue(Files.exists(TestDataContext.outputDir.resolve("etc/md5/dac").resolve(path.subpath(4, 8) + ".md5")));
        });

    List<Path> removalFiles = Arrays.asList(
        Paths.get("src/test/resources/aoml_removal.txt"),
        Paths.get("src/test/resources/coriolis_removal.txt")
    );
    // copy before moving to prevent state where file is picked up halfway
    for (Path file : removalFiles) {
      Path tempFile = TestDataContext.workDir.resolve("temp").resolve(file.getFileName());
      Files.copy(file, tempFile);
      String dac = file.getFileName().toString().split("_")[0];
      Files.move(tempFile, TestDataContext.submissionDacDir.resolve(dac).resolve("submit").resolve(file.getFileName()));
    }

    await().pollInterval(Duration.ofSeconds(10)).atMost(Duration.ofMinutes(4)).untilAsserted(() -> {

      submissions.stream().map(path -> path.subpath(4, 8).toString()).forEach(path -> {
        try (EntityManager em = entityManagerFactory.createEntityManager()) {
          ArgoFloatProfileEntity profile = em.find(ArgoFloatProfileEntity.class, path);
          assertNotNull(profile, "missing " + path);
          boolean removed = toBeRemoved.stream().map(p -> p.subpath(4, 8).toString()).collect(Collectors.toSet()).contains(path);
          assertEquals(removed ? "REMOVED" : "ACTIVE", profile.getFileStatus());
        }
      });
    });

    submissions
        .forEach(path -> {
          boolean removed = toBeRemoved.contains(path);
          String dac = path.getName(4).toString();
          assertEquals(!removed, Files.exists(TestDataContext.outputDir.resolve("dac").resolve(path.subpath(4, 8))));
          assertEquals(removed, Files.exists(TestDataContext.outputDir.resolve("etc").resolve("removed").resolve(dac).resolve(path.getFileName())));
          assertEquals(removed, Files.exists(TestDataContext.outputDir.resolve("etc").resolve("removed").resolve(dac).resolve(path.getFileName() + ".md5")));
        });

    assertFalse(Files.exists(TestDataContext.submissionDir.resolve("dac/aoml/processed/2026-02-20T01:02:03Z/reject/aoml_removal.txt")));
    assertTrue(Files.exists(TestDataContext.submissionDir.resolve("dac/aoml/processed/2026-02-20T01:02:03Z/aoml_removal.txt")));

    // artificially set delete time further in the past to trigger removal
    try (EntityManager em = entityManagerFactory.createEntityManager()) {
      EntityTransaction tx = em.getTransaction();
      tx.begin();
      try {
        List<ArgonautFileRemovedTimeEntity> entities = em.createQuery("select f from ArgonautFileRemovedTimeEntity f", ArgonautFileRemovedTimeEntity.class).getResultList();
        for (ArgonautFileRemovedTimeEntity fileRemovedTimeEntity : entities) {
          fileRemovedTimeEntity.setRemovedTime(Instant.now().minus(100, ChronoUnit.DAYS).atZone(ZoneId.of("UTC")));
        }
        tx.commit();
      } catch (Exception e) {
        tx.rollback();
        throw e;
      }
    }


    await().pollInterval(Duration.ofSeconds(10)).atMost(Duration.ofMinutes(1)).untilAsserted(() -> {
      submissions
          .forEach(path -> {
            boolean removed = toBeRemoved.contains(path);
            String dac = path.getName(4).toString();
            assertEquals(!removed, Files.exists(TestDataContext.outputDir.resolve("dac").resolve(path.subpath(4, 8))));
            assertFalse(Files.exists(TestDataContext.outputDir.resolve("etc").resolve("removed").resolve(dac).resolve(path.getFileName())));
            assertFalse(Files.exists(TestDataContext.outputDir.resolve("etc").resolve("removed").resolve(dac).resolve(path.getFileName() + ".md5")));
          });
    });

  }


  @Test
  public void testInvalidRemoval() throws Exception {

    Files.createDirectories(TestDataContext.workDir.resolve("temp"));

    List<Path> submissions = Arrays.asList(
        Paths.get("src/test/resources/dac/coriolis/6903062/profiles/D6903062_307.nc"),
        Paths.get("src/test/resources/dac/coriolis/6901982/profiles/D6901982_296.nc"),
        Paths.get("src/test/resources/dac/aoml/7900664/profiles/D7900664_315.nc"),
        Paths.get("src/test/resources/dac/bodc/1901918/profiles/R1901918_022.nc"),
        Paths.get("src/test/resources/dac/coriolis/6903151/profiles/R6903151_005.nc")
    );


    // copy before moving to prevent state where file is picked up halfway
    for (Path file : submissions) {
      Path tempFile = TestDataContext.workDir.resolve("temp").resolve(file.getFileName());
      Files.copy(file, tempFile);
      String dac = file.getName(4).toString();
      Files.move(tempFile, TestDataContext.submissionDacDir.resolve(dac).resolve("submit").resolve(file.getFileName()));
    }

    await().pollInterval(Duration.ofSeconds(10)).atMost(Duration.ofMinutes(4)).untilAsserted(() -> {

      submissions.stream().map(path -> path.subpath(4, 8).toString()).forEach(path -> {
        try (EntityManager em = entityManagerFactory.createEntityManager()) {
          ArgoFloatProfileEntity profile = em.find(ArgoFloatProfileEntity.class, path);
          assertNotNull(profile, "missing " + path);
          assertEquals("ACTIVE", profile.getFileStatus());
        }
      });
    });

    submissions.stream()
        .map(path -> TestDataContext.outputDir.resolve("dac").resolve(path.subpath(4, 8)))
        .forEach(path -> assertTrue(Files.exists(path)));



    // wrong file name
    Path removalFile = Paths.get("src/test/resources/coriolis_removal.txt");

    // copy before moving to prevent state where file is picked up halfway
    Path tempFile = TestDataContext.workDir.resolve("temp").resolve(removalFile.getFileName());
    Files.copy(removalFile, tempFile);
    Files.move(tempFile, TestDataContext.submissionDacDir.resolve("aoml").resolve("submit").resolve(removalFile.getFileName()));


    await().pollInterval(Duration.ofSeconds(10)).atMost(Duration.ofMinutes(4)).untilAsserted(() -> {

      submissions.stream().map(path -> path.subpath(4, 8).toString()).forEach(path -> {
        try (EntityManager em = entityManagerFactory.createEntityManager()) {
          ArgoFloatProfileEntity profile = em.find(ArgoFloatProfileEntity.class, path);
          assertNotNull(profile, "missing " + path);
          assertEquals("ACTIVE", profile.getFileStatus());
        }
      });
    });

    submissions
        .forEach(path -> {
          String dac = path.getName(4).toString();
          assertTrue(Files.exists(TestDataContext.outputDir.resolve("dac").resolve(path.subpath(4, 8))));
          assertFalse(Files.exists(TestDataContext.outputDir.resolve("etc").resolve("removed").resolve(dac).resolve(path.getFileName())));
        });

    try (EntityManager em = auditEntityManagerFactory.createEntityManager()) {
      List<ArgonautAuditEntity> audits = em.createQuery("select p from ArgonautAuditEntity p where p.eventType = 'ERROR' and p.fileName = 'coriolis_removal.txt' and p.dacName = 'aoml' ", ArgonautAuditEntity.class).getResultList();
      assertEquals(1, audits.size());
      assertEquals("file name does not start with DAC identifier: 'coriolis_removal.txt', aoml", audits.get(0).getStackTrace());
    }

    assertTrue(Files.exists(TestDataContext.submissionDir.resolve("dac/aoml/processed/2026-02-20T01:02:03Z/reject/coriolis_removal.txt")));
    assertFalse(Files.exists(TestDataContext.submissionDir.resolve("dac/aoml/processed/2026-02-20T01:02:03Z/coriolis_removal.txt")));


  }


  @Test
  public void testAuxRemoval() throws Exception {

    Files.createDirectories(TestDataContext.workDir.resolve("temp"));

    List<Path> submissions = Arrays.asList(
        Paths.get("src/test/resources/aux/aoml/1901613/1901613_tech_aux.html"),
        Paths.get("src/test/resources/aux/incois/6990679/6990679_Rtraj_aux.nc"),
        Paths.get("src/test/resources/aux/meds/4902559/profiles/R4902559_001D_aux.nc"),
        Paths.get("src/test/resources/aux/meds/4902728/4902728_meta_aux.nc"),
        Paths.get("src/test/resources/aux/aoml/7902467/profiles/BR7902467_001_aux.nc")
    );

    // copy before moving to prevent state where file is picked up halfway
    for (Path file : submissions) {
      Path tempFile = TestDataContext.workDir.resolve("temp").resolve(file.getFileName());
      Files.copy(file, tempFile);
      String dac = file.getName(4).toString();
      Files.move(tempFile, TestDataContext.submissionDacDir.resolve(dac).resolve("submit").resolve(file.getFileName()));
    }

    await().pollInterval(Duration.ofSeconds(10)).atMost(Duration.ofMinutes(1)).untilAsserted(() -> {

      submissions.stream().map(path -> path.subpath(4, path.getNameCount()).toString()).forEach(path -> {
        if (path.contains("profiles")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatProfileEntity profile = em.find(ArgoFloatProfileEntity.class, path);
            assertNotNull(profile, "missing " + path);
            assertEquals("ACTIVE", profile.getFileStatus());
            if (path.contains("BR")) {
              assertEquals("AUXILIARY_PROFILE_BIOCHEMICAL", profile.getFileType());
            } else {
              assertEquals("AUXILIARY_PROFILE_CORE", profile.getFileType());
            }
          }
        } else if (path.contains("meta")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatMetadataEntity entity = em.find(ArgoFloatMetadataEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("ACTIVE", entity.getFileStatus());
            assertEquals("AUXILIARY_METADATA", entity.getFileType());
          }
        } else if (path.contains("traj")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatTrajectoryEntity entity = em.find(ArgoFloatTrajectoryEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("ACTIVE", entity.getFileStatus());
            assertEquals("AUXILIARY_TRAJECTORY", entity.getFileType());
          }
        } else if (path.contains("tech")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatTechnicalInfoEntity entity = em.find(ArgoFloatTechnicalInfoEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("ACTIVE", entity.getFileStatus());
            assertEquals("AUXILIARY_TECHNICAL_DATA", entity.getFileType());
          }
        }

      });

    });

    submissions.stream()
        .forEach(path -> {
          assertTrue(Files.exists(TestDataContext.outputDir.resolve("aux").resolve(path.subpath(4, path.getNameCount()))));
          assertTrue(Files.exists(TestDataContext.outputDir.resolve("etc/md5/aux").resolve(path.subpath(4, path.getNameCount()) + ".md5")));
        });

    List<Path> removalFiles = Arrays.asList(
        Paths.get("src/test/resources/aux_removal/aoml_removal.txt"),
        Paths.get("src/test/resources/aux_removal/incois_removal.txt"),
        Paths.get("src/test/resources/aux_removal/meds_removal.txt")
    );
    // copy before moving to prevent state where file is picked up halfway
    for (Path file : removalFiles) {
      Path tempFile = TestDataContext.workDir.resolve("temp").resolve(file.getFileName());
      Files.copy(file, tempFile);
      String dac = file.getFileName().toString().split("_")[0];
      Files.move(tempFile, TestDataContext.submissionDacDir.resolve(dac).resolve("submit").resolve(file.getFileName()));
    }

    await().pollInterval(Duration.ofSeconds(10)).atMost(Duration.ofMinutes(4)).untilAsserted(() -> {

      submissions.stream().map(path -> path.subpath(4, path.getNameCount()).toString()).forEach(path -> {
        if (path.contains("profiles")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatProfileEntity profile = em.find(ArgoFloatProfileEntity.class, path);
            assertNotNull(profile, "missing " + path);
            assertEquals("REMOVED", profile.getFileStatus());
            if (path.contains("BR")) {
              assertEquals("AUXILIARY_PROFILE_BIOCHEMICAL", profile.getFileType());
            } else {
              assertEquals("AUXILIARY_PROFILE_CORE", profile.getFileType());
            }
          }
        } else if (path.contains("meta")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatMetadataEntity entity = em.find(ArgoFloatMetadataEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("REMOVED", entity.getFileStatus());
            assertEquals("AUXILIARY_METADATA", entity.getFileType());
          }
        } else if (path.contains("traj")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatTrajectoryEntity entity = em.find(ArgoFloatTrajectoryEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("REMOVED", entity.getFileStatus());
            assertEquals("AUXILIARY_TRAJECTORY", entity.getFileType());
          }
        } else if (path.contains("tech")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatTechnicalInfoEntity entity = em.find(ArgoFloatTechnicalInfoEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("REMOVED", entity.getFileStatus());
            assertEquals("AUXILIARY_TECHNICAL_DATA", entity.getFileType());
          }
        }

      });
    });

    submissions.stream()
        .forEach(path -> {
          String dac = path.getName(4).toString();
          String fileName = path.getFileName().toString();
          assertFalse(Files.exists(TestDataContext.outputDir.resolve("aux").resolve(path.subpath(4, path.getNameCount()))));
          assertFalse(Files.exists(TestDataContext.outputDir.resolve("etc/md5/aux").resolve(path.subpath(4, path.getNameCount()) + ".md5")));
          assertTrue(Files.exists(TestDataContext.outputDir.resolve("etc/removed").resolve(dac).resolve(fileName)));
          assertTrue(Files.exists(TestDataContext.outputDir.resolve("etc/removed").resolve(dac).resolve(fileName + ".md5")));
        });

    // artificially set delete time further in the past to trigger removal
    try (EntityManager em = entityManagerFactory.createEntityManager()) {
      EntityTransaction tx = em.getTransaction();
      tx.begin();
      try {
        List<ArgonautFileRemovedTimeEntity> entities = em.createQuery("select f from ArgonautFileRemovedTimeEntity f",
            ArgonautFileRemovedTimeEntity.class).getResultList();
        for (ArgonautFileRemovedTimeEntity fileRemovedTimeEntity : entities) {
          fileRemovedTimeEntity.setRemovedTime(Instant.now().minus(100, ChronoUnit.DAYS).atZone(ZoneId.of("UTC")));
        }
        tx.commit();
      } catch (Exception e) {
        tx.rollback();
        throw e;
      }
    }


    await().pollInterval(Duration.ofSeconds(10)).atMost(Duration.ofMinutes(1)).untilAsserted(() -> {
      submissions.stream()
          .forEach(path -> {
            String dac = path.getName(4).toString();
            String fileName = path.getFileName().toString();
            assertFalse(Files.exists(TestDataContext.outputDir.resolve("aux").resolve(path.subpath(4, path.getNameCount()))));
            assertFalse(Files.exists(TestDataContext.outputDir.resolve("etc/md5/aux").resolve(path.subpath(4, path.getNameCount()) + ".md5")));
            assertFalse(Files.exists(TestDataContext.outputDir.resolve("etc/removed").resolve(dac).resolve(fileName)));
            assertFalse(Files.exists(TestDataContext.outputDir.resolve("etc/removed").resolve(dac).resolve(fileName + ".md5")));
          });
    });

  }


  @Test
  public void testAuxR2DReplacement() throws Exception {

    Files.createDirectories(TestDataContext.workDir.resolve("temp"));

    List<Path> submissions = Arrays.asList(
        Paths.get("src/test/resources/aux/meds/4902559/profiles/R4902559_001D_aux.nc")
    );

    // copy before moving to prevent state where file is picked up halfway
    for (Path file : submissions) {
      Path tempFile = TestDataContext.workDir.resolve("temp").resolve(file.getFileName());
      Files.copy(file, tempFile);
      String dac = file.getName(4).toString();
      Files.move(tempFile, TestDataContext.submissionDacDir.resolve(dac).resolve("submit").resolve(file.getFileName()));
    }

    await().pollInterval(Duration.ofSeconds(10)).atMost(Duration.ofMinutes(1)).untilAsserted(() -> {

      submissions.stream().map(path -> path.subpath(4, path.getNameCount()).toString()).forEach(path -> {
        if (path.contains("profiles")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatProfileEntity profile = em.find(ArgoFloatProfileEntity.class, path);
            assertNotNull(profile, "missing " + path);
            assertEquals("ACTIVE", profile.getFileStatus());
            assertEquals("AUXILIARY_PROFILE_CORE", profile.getFileType());
          }
        } else if (path.contains("meta")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatMetadataEntity entity = em.find(ArgoFloatMetadataEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("ACTIVE", entity.getFileStatus());
            assertEquals("AUXILIARY_METADATA", entity.getFileType());
          }
        } else if (path.contains("traj")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatTrajectoryEntity entity = em.find(ArgoFloatTrajectoryEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("ACTIVE", entity.getFileStatus());
            assertEquals("AUXILIARY_TRAJECTORY", entity.getFileType());
          }
        } else if (path.contains("tech")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatTechnicalInfoEntity entity = em.find(ArgoFloatTechnicalInfoEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("ACTIVE", entity.getFileStatus());
            assertEquals("AUXILIARY_TECHNICAL_DATA", entity.getFileType());
          }
        }

      });

    });

    submissions.stream()
        .forEach(path -> {
          assertTrue(Files.exists(TestDataContext.outputDir.resolve("aux").resolve(path.subpath(4, path.getNameCount()))));
          assertTrue(Files.exists(TestDataContext.outputDir.resolve("etc/md5/aux").resolve(path.subpath(4, path.getNameCount()) + ".md5")));
        });


    List<Path> replacementFiles = Arrays.asList(
        Paths.get("src/test/resources/aux/meds/4902559/profiles/D4902559_001D_aux.nc")
    );
    // copy before moving to prevent state where file is picked up halfway
    for (Path file : replacementFiles) {
      Path tempFile = TestDataContext.workDir.resolve("temp").resolve(file.getFileName());
      Files.copy(file, tempFile);
      String dac = file.getName(4).toString();
      Files.move(tempFile, TestDataContext.submissionDacDir.resolve(dac).resolve("submit").resolve(file.getFileName()));
    }

    await().pollInterval(Duration.ofSeconds(10)).atMost(Duration.ofMinutes(1)).untilAsserted(() -> {

      submissions.stream().map(path -> path.subpath(4, path.getNameCount()).toString()).forEach(path -> {
        if (path.contains("profiles")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatProfileEntity profile = em.find(ArgoFloatProfileEntity.class, path);
            assertNotNull(profile, "missing " + path);
            assertEquals("REMOVED", profile.getFileStatus());
            assertEquals("AUXILIARY_PROFILE_CORE", profile.getFileType());
          }
        } else if (path.contains("meta")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatMetadataEntity entity = em.find(ArgoFloatMetadataEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("REMOVED", entity.getFileStatus());
            assertEquals("AUXILIARY_METADATA", entity.getFileType());
          }
        } else if (path.contains("traj")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatTrajectoryEntity entity = em.find(ArgoFloatTrajectoryEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("REMOVED", entity.getFileStatus());
            assertEquals("AUXILIARY_TRAJECTORY", entity.getFileType());
          }
        } else if (path.contains("tech")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatTechnicalInfoEntity entity = em.find(ArgoFloatTechnicalInfoEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("REMOVED", entity.getFileStatus());
            assertEquals("AUXILIARY_TECHNICAL_DATA", entity.getFileType());
          }
        }

      });

      replacementFiles.stream().map(path -> path.subpath(4, path.getNameCount()).toString()).forEach(path -> {
        if (path.contains("profiles")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatProfileEntity profile = em.find(ArgoFloatProfileEntity.class, path);
            assertNotNull(profile, "missing " + path);
            assertEquals("ACTIVE", profile.getFileStatus());
            assertEquals("AUXILIARY_PROFILE_CORE", profile.getFileType());
          }
        } else if (path.contains("meta")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatMetadataEntity entity = em.find(ArgoFloatMetadataEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("ACTIVE", entity.getFileStatus());
            assertEquals("AUXILIARY_METADATA", entity.getFileType());
          }
        } else if (path.contains("traj")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatTrajectoryEntity entity = em.find(ArgoFloatTrajectoryEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("ACTIVE", entity.getFileStatus());
            assertEquals("AUXILIARY_TRAJECTORY", entity.getFileType());
          }
        } else if (path.contains("tech")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatTechnicalInfoEntity entity = em.find(ArgoFloatTechnicalInfoEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("ACTIVE", entity.getFileStatus());
            assertEquals("AUXILIARY_TECHNICAL_DATA", entity.getFileType());
          }
        }

      });
    });

    submissions.stream()
        .forEach(path -> {
          String dac = path.getName(4).toString();
          String fileName = path.getFileName().toString();
          assertFalse(Files.exists(TestDataContext.outputDir.resolve("aux").resolve(path.subpath(4, path.getNameCount()))));
          assertFalse(Files.exists(TestDataContext.outputDir.resolve("etc/md5/aux").resolve(path.subpath(4, path.getNameCount()) + ".md5")));
          assertTrue(Files.exists(TestDataContext.outputDir.resolve("etc/removed").resolve(dac).resolve(fileName)));
          assertTrue(Files.exists(TestDataContext.outputDir.resolve("etc/removed").resolve(dac).resolve(fileName + ".md5")));
        });

    replacementFiles.stream()
        .forEach(path -> {
          assertTrue(Files.exists(TestDataContext.outputDir.resolve("aux").resolve(path.subpath(4, path.getNameCount()))));
          assertTrue(Files.exists(TestDataContext.outputDir.resolve("etc/md5/aux").resolve(path.subpath(4, path.getNameCount()) + ".md5")));
        });

    // artificially set delete time further in the past to trigger removal
    try (EntityManager em = entityManagerFactory.createEntityManager()) {
      EntityTransaction tx = em.getTransaction();
      tx.begin();
      try {
        List<ArgonautFileRemovedTimeEntity> entities = em.createQuery("select f from ArgonautFileRemovedTimeEntity f", ArgonautFileRemovedTimeEntity.class).getResultList();
        for (ArgonautFileRemovedTimeEntity fileRemovedTimeEntity : entities) {
          fileRemovedTimeEntity.setRemovedTime(Instant.now().minus(100, ChronoUnit.DAYS).atZone(ZoneId.of("UTC")));
        }
        tx.commit();
      } catch (Exception e) {
        tx.rollback();
        throw e;
      }
    }


    await().pollInterval(Duration.ofSeconds(10)).atMost(Duration.ofMinutes(1)).untilAsserted(() -> {
      submissions.stream()
          .forEach(path -> {
            String dac = path.getName(4).toString();
            String fileName = path.getFileName().toString();
            assertFalse(Files.exists(TestDataContext.outputDir.resolve("aux").resolve(path.subpath(4, path.getNameCount()))));
            assertFalse(Files.exists(TestDataContext.outputDir.resolve("etc/md5/aux").resolve(path.subpath(4, path.getNameCount()) + ".md5")));
            assertFalse(Files.exists(TestDataContext.outputDir.resolve("etc/removed").resolve(dac).resolve(fileName)));
            assertFalse(Files.exists(TestDataContext.outputDir.resolve("etc/removed").resolve(dac).resolve(fileName + ".md5")));
          });
    });

  }




  @Test
  public void testDuplicateAuxTypes() throws Exception {

    Files.createDirectories(TestDataContext.workDir.resolve("temp"));

    List<Path> dataSubmissions = Arrays.asList(
        Paths.get("src/test/resources/dac/incois/6990679/6990679_Rtraj.nc"),
        Paths.get("src/test/resources/dac/aoml/7902467/profiles/BR7902467_001.nc"),
        Paths.get("src/test/resources/dac/bodc/2901954/2901954_meta.nc"),
        Paths.get("src/test/resources/dac/bodc/2901954/2901954_tech.nc")
    );

    // copy before moving to prevent state where file is picked up halfway
    for (Path file : dataSubmissions) {
      Path tempFile = TestDataContext.workDir.resolve("temp").resolve(file.getFileName());
      Files.copy(file, tempFile);
      String dac = file.getName(4).toString();
      Files.move(tempFile, TestDataContext.submissionDacDir.resolve(dac).resolve("submit").resolve(file.getFileName()));
    }

    await().pollInterval(Duration.ofSeconds(10)).atMost(Duration.ofMinutes(1)).untilAsserted(() -> {

      dataSubmissions.stream().map(path -> path.subpath(4, path.getNameCount()).toString()).forEach(path -> {
        if (path.contains("profiles")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatProfileEntity profile = em.find(ArgoFloatProfileEntity.class, path);
            assertNotNull(profile, "missing " + path);
            assertEquals("ACTIVE", profile.getFileStatus());
            assertEquals("PROFILE_BIOCHEMICAL", profile.getFileType());
          }
        } else if (path.contains("meta")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatMetadataEntity entity = em.find(ArgoFloatMetadataEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("ACTIVE", entity.getFileStatus());
            assertEquals("METADATA", entity.getFileType());
          }
        } else if (path.contains("traj")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatTrajectoryEntity entity = em.find(ArgoFloatTrajectoryEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("ACTIVE", entity.getFileStatus());
            assertEquals("TRAJECTORY", entity.getFileType());
          }
        } else if (path.contains("tech")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatTechnicalInfoEntity entity = em.find(ArgoFloatTechnicalInfoEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("ACTIVE", entity.getFileStatus());
            assertEquals("TECHNICAL_DATA", entity.getFileType());
          }
        }

      });

    });

    List<Path> auxSubmissions  = Arrays.asList(
        Paths.get("src/test/resources/aux/incois/6990679/6990679_Rtraj_aux.nc"),
        Paths.get("src/test/resources/aux/aoml/7902467/profiles/BR7902467_001_aux.nc"),
        Paths.get("src/test/resources/aux/bodc/2901954/2901954_meta_aux.nc"),
        Paths.get("src/test/resources/aux/bodc/2901954/2901954_tech_aux.nc")
    );

    // copy before moving to prevent state where file is picked up halfway
    for (Path file : auxSubmissions) {
      Path tempFile = TestDataContext.workDir.resolve("temp").resolve(file.getFileName());
      Files.copy(file, tempFile);
      String dac = file.getName(4).toString();
      Files.move(tempFile, TestDataContext.submissionDacDir.resolve(dac).resolve("submit").resolve(file.getFileName()));
    }

    await().pollInterval(Duration.ofSeconds(10)).atMost(Duration.ofMinutes(1)).untilAsserted(() -> {

      auxSubmissions.stream().map(path -> path.subpath(4, path.getNameCount()).toString()).forEach(path -> {
        if (path.contains("profiles")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatProfileEntity profile = em.find(ArgoFloatProfileEntity.class, path);
            assertNotNull(profile, "missing " + path);
            assertEquals("ACTIVE", profile.getFileStatus());
            assertEquals("AUXILIARY_PROFILE_BIOCHEMICAL", profile.getFileType());
          }
        } else if (path.contains("meta")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatMetadataEntity entity = em.find(ArgoFloatMetadataEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("ACTIVE", entity.getFileStatus());
            assertEquals("AUXILIARY_METADATA", entity.getFileType());
          }
        } else if (path.contains("traj")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatTrajectoryEntity entity = em.find(ArgoFloatTrajectoryEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("ACTIVE", entity.getFileStatus());
            assertEquals("AUXILIARY_TRAJECTORY", entity.getFileType());
          }
        } else if (path.contains("tech")) {
          try (EntityManager em = entityManagerFactory.createEntityManager()) {
            ArgoFloatTechnicalInfoEntity entity = em.find(ArgoFloatTechnicalInfoEntity.class, path);
            assertNotNull(entity, "missing " + path);
            assertEquals("ACTIVE", entity.getFileStatus());
            assertEquals("AUXILIARY_TECHNICAL_DATA", entity.getFileType());
          }
        }

      });

    });
  }



}
