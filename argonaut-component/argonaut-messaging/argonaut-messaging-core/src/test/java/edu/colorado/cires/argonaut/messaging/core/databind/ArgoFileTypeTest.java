package edu.colorado.cires.argonaut.messaging.core.databind;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

public class ArgoFileTypeTest {

  @Test
  public void testDetermineFileType() throws Exception {
    assertEquals(ArgoFileType.METADATA, ArgoFileType.forFileName("13857_meta.nc").get());
    assertEquals(ArgoFileType.TECHNICAL_DATA, ArgoFileType.forFileName("13857_tech.nc").get());
    assertEquals(ArgoFileType.PROFILE_CORE, ArgoFileType.forFileName("R4903784_048.nc").get());
    assertEquals(ArgoFileType.PROFILE_CORE, ArgoFileType.forFileName("R4903784_048D.nc").get());
    assertEquals(ArgoFileType.PROFILE_CORE, ArgoFileType.forFileName("D4903784_048.nc").get());
    assertEquals(ArgoFileType.PROFILE_CORE, ArgoFileType.forFileName("D4903784_048D.nc").get());
    assertEquals(ArgoFileType.PROFILE_BIOCHEMICAL, ArgoFileType.forFileName("BR1900045_083.nc").get());
    assertEquals(ArgoFileType.PROFILE_BIOCHEMICAL, ArgoFileType.forFileName("BR1900045_083D.nc").get());
    assertEquals(ArgoFileType.PROFILE_BIOCHEMICAL, ArgoFileType.forFileName("BD1900045_003.nc").get());
    assertEquals(ArgoFileType.PROFILE_BIOCHEMICAL, ArgoFileType.forFileName("BD1900045_003D.nc").get());
    assertEquals(ArgoFileType.MERGED_PROFILE_SINGLE_CYCLE, ArgoFileType.forFileName("MD1900045_003.nc").get());
    assertEquals(ArgoFileType.MERGED_PROFILE_SINGLE_CYCLE, ArgoFileType.forFileName("MR1900045_083D.nc").get());
    assertEquals(ArgoFileType.MERGED_PROFILE_SINGLE_CYCLE, ArgoFileType.forFileName("MD1900045_003.nc").get());
    assertEquals(ArgoFileType.MERGED_PROFILE_SINGLE_CYCLE, ArgoFileType.forFileName("MD1900045_003D.nc").get());
    assertEquals(ArgoFileType.TRAJECTORY, ArgoFileType.forFileName("1900045_Rtraj.nc").get());
    assertEquals(ArgoFileType.TRAJECTORY, ArgoFileType.forFileName("1900045_Dtraj.nc").get());
    assertEquals(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE, ArgoFileType.forFileName("SR6901439_001.nc").get());
    assertEquals(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE, ArgoFileType.forFileName("SR6901439_001D.nc").get());
    assertEquals(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE, ArgoFileType.forFileName("SD6901439_001.nc").get());
    assertEquals(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE, ArgoFileType.forFileName("SD6901439_001D.nc").get());
    assertEquals(ArgoFileType.REMOVAL_TXT, ArgoFileType.forFileName("aoml_removal.txt").get());
    assertEquals(ArgoFileType.LATEST_PROFILE_MERGE, ArgoFileType.forFileName("D20260722_prof_0.nc").get());
    assertEquals(ArgoFileType.LATEST_PROFILE_MERGE, ArgoFileType.forFileName("R20260722_prof_5.nc").get());



    assertEquals(ArgoFileType.AUXILIARY_PROFILE_CORE, ArgoFileType.forFileName("R4903784_048_aux.nc").get());
    assertEquals(ArgoFileType.AUXILIARY_PROFILE_CORE, ArgoFileType.forFileName("R4903784_048D_aux.nc").get());
    assertEquals(ArgoFileType.AUXILIARY_PROFILE_CORE, ArgoFileType.forFileName("D4903784_048_aux.nc").get());
    assertEquals(ArgoFileType.AUXILIARY_PROFILE_CORE, ArgoFileType.forFileName("D4903784_048D_aux.nc").get());
    assertEquals(ArgoFileType.AUXILIARY_METADATA, ArgoFileType.forFileName("13857_meta_aux.nc").get());
    assertEquals(ArgoFileType.AUXILIARY_TECHNICAL_DATA, ArgoFileType.forFileName("13857_tech_aux.nc").get());
    assertEquals(ArgoFileType.AUXILIARY_TRAJECTORY, ArgoFileType.forFileName("1900045_Rtraj_aux.nc").get());
    assertEquals(ArgoFileType.AUXILIARY_TRAJECTORY, ArgoFileType.forFileName("1900045_Dtraj_aux.nc").get());

    assertEquals(ArgoFileType.AUXILIARY_PROFILE_CORE, ArgoFileType.forFileName("R4903784_048_aux.html").get());
    assertEquals(ArgoFileType.AUXILIARY_PROFILE_CORE, ArgoFileType.forFileName("R4903784_048D_aux.html").get());
    assertEquals(ArgoFileType.AUXILIARY_PROFILE_CORE, ArgoFileType.forFileName("D4903784_048_aux.html").get());
    assertEquals(ArgoFileType.AUXILIARY_PROFILE_CORE, ArgoFileType.forFileName("D4903784_048D_aux.html").get());
    assertEquals(ArgoFileType.AUXILIARY_METADATA, ArgoFileType.forFileName("13857_meta_aux.html").get());
    assertEquals(ArgoFileType.AUXILIARY_TECHNICAL_DATA, ArgoFileType.forFileName("13857_tech_aux.html").get());
    assertEquals(ArgoFileType.AUXILIARY_TRAJECTORY, ArgoFileType.forFileName("1900045_Rtraj_aux.html").get());
    assertEquals(ArgoFileType.AUXILIARY_TRAJECTORY, ArgoFileType.forFileName("1900045_Dtraj_aux.html").get());

    assertEquals(ArgoFileType.AUXILIARY_PROFILE_BIOCHEMICAL, ArgoFileType.forFileName("BR4903784_048_aux.html").get());
    assertEquals(ArgoFileType.AUXILIARY_PROFILE_BIOCHEMICAL, ArgoFileType.forFileName("BR4903784_048D_aux.html").get());
    assertEquals(ArgoFileType.AUXILIARY_PROFILE_BIOCHEMICAL, ArgoFileType.forFileName("BD4903784_048_aux.html").get());
    assertEquals(ArgoFileType.AUXILIARY_PROFILE_BIOCHEMICAL, ArgoFileType.forFileName("BD4903784_048D_aux.html").get());
  }

}
