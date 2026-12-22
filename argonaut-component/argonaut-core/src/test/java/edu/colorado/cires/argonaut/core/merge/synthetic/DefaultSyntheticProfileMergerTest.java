package edu.colorado.cires.argonaut.core.merge.synthetic;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.colorado.cires.argonaut.core.netcdf.synthprofile.v13.ArgoSyntheticProfileV13;
import edu.colorado.cires.argonaut.core.netcdf.synthprofile.v13.ArgoSyntheticProfileV13Calibration;
import edu.colorado.cires.argonaut.core.netcdf.synthprofile.v13.ArgoSyntheticProfileV13Level;
import edu.colorado.cires.argonaut.core.netcdf.synthprofile.v13.ArgoSyntheticProfileV13Parameter;
import edu.colorado.cires.argonaut.core.netcdf.synthprofile.v13.ArgoSyntheticProfileV13Reader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import ucar.nc2.NetcdfFile;
import ucar.nc2.NetcdfFiles;
import ucar.nc2.Variable;

class DefaultSyntheticProfileMergerTest {

  @BeforeEach
  void setup() {
    FileUtils.deleteQuietly(Paths.get("target/output").toFile());
  }

  private static void assertParameterValuesEqual(ArgoSyntheticProfileV13Parameter expected, ArgoSyntheticProfileV13Parameter actual) {
    if (expected == null) {
      assertNull(actual);
      return;
    }

    assertParametersEqual(expected, actual);
    assertQcEqual(expected, actual);
    assertDPressEqual(expected, actual);
    assertAdjustedQcEqual(expected, actual);
    assertAdjustedParametersEqual(expected, actual);
    assertAdjustedErrorEqual(expected, actual);
    assertEquals(expected.getDataMode(), actual.getDataMode());
    assertEquals(expected.getQc(), actual.getQc(), "%s QC indicator does not equal expected".formatted(expected.getParameterName()));
  }

  private static void assertCalibrationsEqual(ArgoSyntheticProfileV13Calibration expected, ArgoSyntheticProfileV13Calibration actual) {
    String parameterName = expected.getParameterName();
    assertEquals(expected.getCalibrationIndex(), actual.getCalibrationIndex(), "%s calibration calibrationIndex does not equal expected value".formatted(parameterName));
    assertEquals(expected.getProfileIndex(), actual.getProfileIndex(), "%s calibration profileIndex does not equal expected value".formatted(parameterName));
    assertEquals(expected.getCoefficient(), actual.getCoefficient(), "%s calibration coefficient does not equal expected value".formatted(parameterName));
    assertEquals(expected.getDate(), actual.getDate(), "%s calibration date does not equal expected value".formatted(parameterName));
    assertEquals(expected.getEquation(), actual.getEquation(), "%s calibration equation does not equal expected value".formatted(parameterName));
    assertEquals(expected.getComment(), actual.getComment(), "%s calibration comment does not equal expected value".formatted(parameterName));
    assertEquals(parameterName, actual.getParameterName());
  }

  private record TestCase(String cProfilePath, String bProfilePath, String metaPath, String expectedPath, boolean skipCalib) {}

  private static List<Named<TestCase>> testCases() {
    return List.of(
      Named.of("happy path", new TestCase("src/test/resources/dac/meds/4902691/profiles/R4902691_034.nc",
        "src/test/resources/dac/meds/4902691/profiles/BR4902691_034.nc",
        "src/test/resources/dac/meds/4902691/4902691_meta.nc",
        "src/test/resources/dac/meds/4902691/profiles/SR4902691_034.nc", false)),
      Named.of("extrapolate out of bounds 1", new TestCase("src/test/resources/dac/coriolis/6901486/profiles/D6901486_037.nc",
        "src/test/resources/dac/coriolis/6901486/profiles/BD6901486_037.nc",
        "src/test/resources/dac/coriolis/6901486/6901486_meta.nc",
        "src/test/resources/dac/coriolis/6901486/profiles/SD6901486_037.nc", false)),
      Named.of("extrapolate out of bounds 2", new TestCase("src/test/resources/dac/bodc/6901174/profiles/D6901174_143.nc",
        "src/test/resources/dac/bodc/6901174/profiles/BD6901174_143.nc",
        "src/test/resources/dac/bodc/6901174/6901174_meta.nc",
        "src/test/resources/dac/bodc/6901174/profiles/SD6901174_143.nc", false)),
      Named.of("error 1", new TestCase("src/test/resources/dac/jma/1902332/profiles/R1902332_196.nc",
        "src/test/resources/dac/jma/1902332/profiles/BR1902332_196.nc",
        "src/test/resources/dac/jma/1902332/1902332_meta.nc",
        "src/test/resources/dac/jma/1902332/profiles/SR1902332_196.nc", false)),
      Named.of("error 2", new TestCase("src/test/resources/dac/aoml/1902752/profiles/R1902752_009.nc",
          "src/test/resources/dac/aoml/1902752/profiles/BR1902752_009.nc",
          "src/test/resources/dac/aoml/1902752/1902752_meta.nc",
          "src/test/resources/dac/aoml/1902752/profiles/SR1902752_009.nc", false)),
      Named.of("error 3", new TestCase("src/test/resources/dac/incois/7902170/profiles/R7902170_049.nc",
          "src/test/resources/dac/incois/7902170/profiles/BR7902170_049.nc",
          "src/test/resources/dac/incois/7902170/7902170_meta.nc",
          "src/test/resources/dac/incois/7902170/profiles/SR7902170_049.nc", true)),
      Named.of("error 4", new TestCase("src/test/resources/dac/incois/4904060/profiles/R4904060_003.nc",
          "src/test/resources/dac/incois/4904060/profiles/BR4904060_003.nc",
          "src/test/resources/dac/incois/4904060/4904060_meta.nc",
          "src/test/resources/dac/incois/4904060/profiles/SR4904060_003.nc", true)),
      Named.of("BD5904767_004", new TestCase("src/test/resources/dac/aoml/5904767/profiles/D5904767_004.nc",
          "src/test/resources/dac/aoml/5904767/profiles/BD5904767_004.nc",
          "src/test/resources/dac/aoml/5904767/5904767_meta.nc",
          "src/test/resources/dac/aoml/5904767/profiles/SD5904767_004.nc", false))
    );
  }

  private static final Set<String> SKIP_CALIB = new HashSet<>(Arrays.asList(
      "SR4904060_003.nc",
      "SR7902170_049.nc"
  ));

  /*
    Leaving this unused method here for future use.  This can point to a dac directory and start performing comparisons.
   */
  private static List<Named<TestCase>> dacTestCases() throws IOException {
    Path basePath = Paths.get("src/test/resources/syndac");
    List<Named<TestCase>> result = new LinkedList<>();
    try(Stream<Path> stream = Files.list(basePath)) {
      stream.filter(path -> path.getFileName().toString().startsWith("S") && path.getFileName().toString().endsWith(".nc"))
          .forEach(sfile -> {
            String sFileName = sfile.getFileName().toString();
            String bFileName = sFileName.replaceFirst("S", "B");
            String cFileName = sFileName.replaceFirst("S", "");
            String mFileName = sFileName.substring(2, sFileName.indexOf("_")) + "_meta.nc";

            result.add(Named.of(sFileName, new TestCase(
                basePath.resolve(cFileName).toString(),
                basePath.resolve(bFileName).toString(),
                basePath.resolve(mFileName).toString(),
                basePath.resolve(sFileName).toString(),
                SKIP_CALIB.contains(sFileName)
            )));
          });
    }
    return result;
  }

  @ParameterizedTest
  @MethodSource("dacTestCases")
  void test(TestCase testCase) throws Exception {
    Path cProfilePath = Paths.get(testCase.cProfilePath);
    Path bProfilePath = Paths.get(testCase.bProfilePath);
    Path metaPath = Paths.get(testCase.metaPath);
    Path outputPath = Paths.get("target/output/output.nc");
    Path expectedPath = Paths.get(testCase.expectedPath);
    DefaultSyntheticProfileMerger syntheticProfileMerger = new DefaultSyntheticProfileMerger();
    syntheticProfileMerger.mergeProfiles(cProfilePath, bProfilePath, metaPath, outputPath);

    try (
        ArgoSyntheticProfileV13Reader reader = new ArgoSyntheticProfileV13Reader(outputPath);
        ArgoSyntheticProfileV13Reader expectedReader = new ArgoSyntheticProfileV13Reader(expectedPath)
    ) {


      List<ArgoSyntheticProfileV13> profiles = reader.getMultiProfile().getProfiles();
      List<ArgoSyntheticProfileV13> expectedProfiles = expectedReader.getMultiProfile().getProfiles();
      assertEquals(1, profiles.size());
      assertEquals(1, expectedProfiles.size());
      ArgoSyntheticProfileV13 profile = profiles.getFirst();
      ArgoSyntheticProfileV13 expectedProfile = expectedProfiles.getFirst();

      assertEquals(expectedProfile.getTitle(), profile.getTitle());
      assertEquals(expectedProfile.getInstitution(), profile.getInstitution());
      assertEquals(expectedProfile.getSource(), profile.getSource());
      assertTrue(profile.getHistory().contains(" creation (Argonaut "));
      assertEquals("http://www.argodatamgt.org/Documentation, https://github.com/CI-CMG/argonaut", profile.getReferences());
      assertEquals(expectedProfile.getUserManualVersion(), profile.getUserManualVersion());
      assertEquals(expectedProfile.getConventions(), profile.getConventions());
      assertEquals(expectedProfile.getFeatureType(), profile.getFeatureType());
//      assertEquals(expectedProfile.getId(), profile.getId());
      assertTrue(profile.getSoftwareVersion().contains(" (Argonaut "));

      assertEquals(expectedProfile.getConfigMissionNumber(), profile.getConfigMissionNumber());
      assertEquals(expectedProfile.getCycleNumber(), profile.getCycleNumber());
      assertEquals(expectedProfile.getDataCenter(), profile.getDataCenter());
      assertEquals(expectedProfile.getDataType(), profile.getDataType());
      assertNotNull(profile.getDateCreation());
      assertNotNull(profile.getDateUpdate());
      assertEquals(expectedProfile.getDirection(), profile.getDirection());
      assertEquals(expectedProfile.getFirmwareVersion(), profile.getFirmwareVersion());
      assertEquals(expectedProfile.getFloatSerialNumber(), profile.getFloatSerialNumber());
      assertEquals(expectedProfile.getFormatVersion(), profile.getFormatVersion());
      assertEquals(expectedProfile.getHandbookVersion(), profile.getHandbookVersion());
      assertEquals(expectedProfile.getJulianDate(), profile.getJulianDate());
      assertEquals(expectedProfile.getJulianDateOfLocation(), profile.getJulianDateOfLocation());
      assertEquals(expectedProfile.getJulianDateQc(), profile.getJulianDateQc());
      assertEquals(expectedProfile.getLatitude(), profile.getLatitude());
      assertEquals(expectedProfile.getLongitude(), profile.getLongitude());
      assertEquals(expectedProfile.getPrincipalInvestigatorName(), profile.getPrincipalInvestigatorName());
      assertEquals(expectedProfile.getPlatformNumber(), profile.getPlatformNumber());
      assertEquals(expectedProfile.getPlatformType(), profile.getPlatformType());
      assertEquals(expectedProfile.getPositionQc(), profile.getPositionQc());
      assertEquals(expectedProfile.getPositioningSystem(), profile.getPositioningSystem());
      assertEquals(expectedProfile.getProjectName(), profile.getProjectName());
      assertEquals(expectedProfile.getReferenceDateTime(), profile.getReferenceDateTime());
      assertEquals(expectedProfile.getStationParameters(), profile.getStationParameters());
      assertEquals(expectedProfile.getWmoInstrumentType(), profile.getWmoInstrumentType());


      List<ArgoSyntheticProfileV13Parameter> parameters = profile.getParameters();
      List<ArgoSyntheticProfileV13Parameter> expectedParameters = expectedProfile.getParameters();

      List<String> parameterNames = parameters.stream().map(ArgoSyntheticProfileV13Parameter::getParameterName).toList();
      List<String> expectedParameterNames = expectedParameters.stream().map(ArgoSyntheticProfileV13Parameter::getParameterName).toList();
      assertEquals(expectedParameterNames, parameterNames);
      for(String parameterName : parameterNames){
        ArgoSyntheticProfileV13Parameter param = parameters.stream().filter(p -> p.getParameterName().equals(parameterName)).findFirst().orElseThrow();
        ArgoSyntheticProfileV13Parameter expectedParam = expectedParameters.stream().filter(p -> p.getParameterName().equals(parameterName)).findFirst()
            .orElseThrow();
        assertParameterValuesEqual(expectedParam, param);

        List<ArgoSyntheticProfileV13Calibration> calibrations = param.getCalibrations();
        List<ArgoSyntheticProfileV13Calibration> expectedCalibrations = expectedParam.getCalibrations();
        assertEquals(expectedCalibrations.size(), calibrations.size(), "%s calibrations not of expected size".formatted(parameterName));
        if (!testCase.skipCalib) {
          for (int i = 0; i < expectedCalibrations.size(); i++) {
            assertCalibrationsEqual(expectedCalibrations.get(i), calibrations.get(i));
          }
        }

      }

    }


    try (
        NetcdfFile actual = NetcdfFiles.open(outputPath.toString());
        NetcdfFile expected = NetcdfFiles.open(expectedPath.toString());
    ) {
      List<Variable> expectedVariables = expected.getVariables();
      List<Variable> actualVariables = actual.getVariables();

      List<String> actualNames = actualVariables.stream().map(v -> v.getShortName()).toList();
      List<String> expectedNames = expectedVariables.stream().map(v -> v.getShortName()).toList();

      // simple test for order and size
      assertEquals(expectedNames, actualNames);

      // now assert on variable details
      for (int i = 0; i < expectedVariables.size(); i++) {
        Variable expectedVariable = expectedVariables.get(i);
        Variable actualVariable = actualVariables.get(i);

        assertEquals(expectedVariable.getShortName(), actualVariable.getShortName());
        assertEquals(expectedVariable.isScalar(), actualVariable.isScalar());
        assertEquals(expectedVariable.getDataType(), actualVariable.getDataType());
        assertEquals(expectedVariable.getParentGroup(), actualVariable.getParentGroup());
        assertEquals(expectedVariable.getParentStructure(), actualVariable.getParentStructure());
        assertEquals(expectedVariable.isVariableLength(), actualVariable.isVariableLength());
        assertEquals(expectedVariable.getDimensions().size(), actualVariable.getDimensions().size());

        if (expectedVariable.getDataType().isString()) {
          // some French GDAC files have smaller sizes than updated specs.  Assert that the ones Argonaut generates are the same size at a minimum
          assertTrue(expectedVariable.getDimension(expectedVariable.getDimensions().size() - 1 ).getLength() <= actualVariable.getDimension(expectedVariable.getDimensions().size() - 1).getLength(), "String variable dimensions are not compatible: " + expectedVariable + " " + actualVariable);
        } else {
          for (int j = 0; j < expectedVariable.getDimensions().size(); j++) {
            assertEquals(expectedVariable.getDimension(j), actualVariable.getDimension(j));
          }
        }


          // TODO why is resolution different in the synth merge?
//          assertEquals(
//              Streams.of(expectedVariable.attributes())
//                  .filter(a -> !a.getName().equals("_ChunkSizes"))
//                  .filter(a -> !a.getName().equals("resolution"))
//                  .filter(a -> !a.getName().equals("C_format"))
//                  .filter(a -> !a.getName().equals("FORTRAN_format"))
//                  .collect(Collectors.toSet()),
//
//              Streams.of(actualVariable.attributes())
//                  .filter(a -> !a.getName().equals("resolution"))
//                  .filter(a -> !a.getName().equals("C_format"))
//                  .filter(a -> !a.getName().equals("FORTRAN_format"))
//                  .collect(Collectors.toSet()),
//
//              "Attributes do not match: " + expectedVariable.getShortName());







      }


    }

  }

  private static void assertParametersEqual(ArgoSyntheticProfileV13Parameter expectedParam, ArgoSyntheticProfileV13Parameter actualParam) {
    float[] expected = fromList(expectedParam.getLevels().stream().map(ArgoSyntheticProfileV13Level::getValue).toList(),
        Float.MAX_VALUE - 1f);
    float[] actual = fromList(actualParam.getLevels().stream().map(ArgoSyntheticProfileV13Level::getValue).toList(), Float.MAX_VALUE - 1f);
    assertArrayEquals(expected, actual, 0.0001f, "%s values not equal".formatted(expectedParam.getParameterName()));
  }

  private static void assertAdjustedParametersEqual(ArgoSyntheticProfileV13Parameter expectedParam, ArgoSyntheticProfileV13Parameter actualParam) {
    float[] expected = fromList(expectedParam.getLevels().stream().map(ArgoSyntheticProfileV13Level::getAdjustedValue).toList(),
        Float.MAX_VALUE - 1f);
    float[] actual = fromList(actualParam.getLevels().stream().map(ArgoSyntheticProfileV13Level::getAdjustedValue).toList(), Float.MAX_VALUE - 1f);
    assertArrayEquals(expected, actual, 0.001f, "%s adjusted values not equal".formatted(expectedParam.getParameterName()));
  }

  private static void assertAdjustedErrorEqual(ArgoSyntheticProfileV13Parameter expectedParam, ArgoSyntheticProfileV13Parameter actualParam) {
    float[] expected = fromList(expectedParam.getLevels().stream().map(ArgoSyntheticProfileV13Level::getAdjustedErrorValue).toList(),
        Float.MAX_VALUE - 1f);
    float[] actual = fromList(actualParam.getLevels().stream().map(ArgoSyntheticProfileV13Level::getAdjustedErrorValue).toList(), Float.MAX_VALUE - 1f);
    assertArrayEquals(expected, actual, 0.0001f);
  }

  private static void assertDPressEqual(ArgoSyntheticProfileV13Parameter expectedParam, ArgoSyntheticProfileV13Parameter actualParam) {
    float[] expected = fromList(expectedParam.getLevels().stream().map(ArgoSyntheticProfileV13Level::getPressureDisplacement).toList(),
        Float.MAX_VALUE - 1f);
    float[] actual = fromList(actualParam.getLevels().stream().map(ArgoSyntheticProfileV13Level::getPressureDisplacement).toList(), Float.MAX_VALUE - 1f);
    assertArrayEquals(expected, actual, 0.0001f);
  }

  private static void assertQcEqual(ArgoSyntheticProfileV13Parameter expectedParam, ArgoSyntheticProfileV13Parameter actualParam) {
    List<String> expected = expectedParam.getLevels().stream().map(ArgoSyntheticProfileV13Level::getQc).toList();
    List<String> actual = actualParam.getLevels().stream().map(ArgoSyntheticProfileV13Level::getQc).toList();
    assertEquals(expected, actual, "%s QC values do not equal expected".formatted(expectedParam.getParameterName()));
  }

  private static void assertAdjustedQcEqual(ArgoSyntheticProfileV13Parameter expectedParam, ArgoSyntheticProfileV13Parameter actualParam) {
    List<String> expected = expectedParam.getLevels().stream().map(ArgoSyntheticProfileV13Level::getAdjustedQc).toList();
    List<String> actual = actualParam.getLevels().stream().map(ArgoSyntheticProfileV13Level::getAdjustedQc).toList();
    assertEquals(expected, actual, "%s adjusted QC values not equal".formatted(expectedParam.getParameterName()));
  }

  private static float[] fromList(List<Float> list, float fillValue) {
    float[] result = new float[list.size()];
    for (int i = 0; i < list.size(); i++) {
      Float f = list.get(i);
      if (f != null) {
        result[i] = list.get(i);
      } else {
        result[i] = fillValue;
      }
    }
    return result;
  }


}