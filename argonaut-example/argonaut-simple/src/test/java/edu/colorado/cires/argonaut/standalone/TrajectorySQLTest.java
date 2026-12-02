package edu.colorado.cires.argonaut.standalone;

import edu.colorado.cires.argonaut.core.netcdf.profile.v31.ArgoProfileV31;
import edu.colorado.cires.argonaut.core.netcdf.profile.v31.ArgoProfileV31Calibration;
import edu.colorado.cires.argonaut.core.netcdf.profile.v31.ArgoProfileV31Level;
import edu.colorado.cires.argonaut.core.netcdf.profile.v31.ArgoProfileV31Reader;
import edu.colorado.cires.argonaut.metadata.jpa.entity.ArgoFloatProfileEntity;
import edu.colorado.cires.argonaut.metadata.jpa.entity.ArgoFloatTrajectoryEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.apache.camel.test.spring.junit5.CamelSpringTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.ContextConfiguration;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.*;

import static edu.colorado.cires.argonaut.core.util.NetCdfWriteUtils.REFERENCE_DATE;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

@CamelSpringTest
@ContextConfiguration({"LatestMergeTest.xml"})
@DirtiesContext(classMode = ClassMode.AFTER_EACH_TEST_METHOD)
public class TrajectorySQLTest {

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
//  @AfterEach
  public void setup() throws Exception {
    TestDataContext.clear(entityManagerFactory, auditEntityManagerFactory);
  }

  @Test
  public void test() throws Exception {


    Files.createDirectories(TestDataContext.workDir.resolve("temp"));

    List<Path> files = Arrays.asList(Paths.get("src/test/resources/dac/aoml/5903892/5903892_Dtraj.nc"),
            Paths.get("src/test/resources/dac/aoml/5903892/5903892_Rtraj.nc"));


    // copy before moving to prevent state where file is picked up halfway
    for (Path file : files) {
      Path tempFile = TestDataContext.workDir.resolve("temp").resolve(file.getFileName());
      Files.copy(file, tempFile);
      Files.move(tempFile, TestDataContext.submissionDacDir.resolve("aoml").resolve("submit").resolve(file.getFileName()));
    }

    String[] fileNameHolder = new String[1];
    await().pollInterval(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(30)).untilAsserted(() -> {

      Files.exists(TestDataContext.outputDir.resolve("dac/aoml/5903892/5903892_Dtraj.nc"));
      Files.exists(TestDataContext.outputDir.resolve("dac/aoml/5903892/5903892_Rtraj.nc"));



      try (EntityManager em = entityManagerFactory.createEntityManager()) {
        assertNotNull(em.find(ArgoFloatProfileEntity.class, "dac/aoml/5903892/5903892_Dtraj.nc"));
        assertNotNull(em.find(ArgoFloatProfileEntity.class, "dac/aoml/5903892/5903892_Rtraj.nc"));
      }
    });

  }


}
