package edu.colorado.cires.argonaut.messaging.core.databind;

import edu.colorado.cires.argonaut.messaging.core.databind.ArgoFileTypeDetails.DataMode;
import edu.colorado.cires.argonaut.messaging.core.databind.ArgoFileTypeDetails.Direction;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public enum ArgoFileType {
  PROFILE_CORE,
  PROFILE_BIOCHEMICAL,
  SYNTHETIC_PROFILE_SINGLE_CYCLE,
  SYNTHETIC_PROFILE_MULTI_CYCLE,
  MERGED_PROFILE_SINGLE_CYCLE,
  TRAJECTORY,
  BIO_TRAJECTORY,
  METADATA,
  TECHNICAL_DATA,
  AUXILIARY_METADATA,
  AUXILIARY_TECHNICAL_DATA,
  AUXILIARY_PROFILE_CORE,
  AUXILIARY_PROFILE_BIOCHEMICAL,
  AUXILIARY_TRAJECTORY,
  PROFILE_MULTI_CYCLE,
  REMOVAL_TXT,
  LATEST_PROFILE_MERGE;

  private static final Pattern LATEST_PROFILE_MERGE_REGEX = Pattern.compile("([RD])([0-9]{8})_prof_([0-9])\\.nc");
  private static final Pattern REMOVAL_TXT_REGEX = Pattern.compile("([a-z]+)_removal\\.txt");
  private static final Pattern PROFILE_MULTI_CYCLE_REGEX = Pattern.compile("([0-9]+)_prof\\.nc");
  private static final Pattern PROFILE_CORE_REGEX = Pattern.compile("([RD])([0-9]+)_([0-9]+)(D?)\\.nc");
  private static final Pattern PROFILE_BIOCHEMICAL_REGEX = Pattern.compile("B([RD])([0-9]+)_([0-9]+)(D?)\\.nc");
  private static final Pattern MERGED_PROFILE_SINGLE_CYCLE_REGEX = Pattern.compile("M([RD])([0-9]+)_([0-9]+)(D?)\\.nc");
  private static final Pattern TRAJECTORY_REGEX = Pattern.compile("([0-9]+)_([RD])traj\\.nc");
  private static final Pattern BIO_TRAJECTORY_REGEX = Pattern.compile("([0-9]+)_B([RD])traj\\.nc");
  private static final Pattern METADATA_REGEX = Pattern.compile("([0-9]+)_meta\\.nc");
  private static final Pattern TECHNICAL_DATA_REGEX = Pattern.compile("([0-9]+)_tech\\.nc");
  private static final Pattern SYNTHETIC_PROFILE_SINGLE_CYCLE_REGEX = Pattern.compile("S([RD])([0-9]+)_([0-9]+)(D?)\\.nc");
  private static final Pattern SYNTHETIC_PROFILE_MULTI_CYCLE_REGEX = Pattern.compile("([0-9]+)_Sprof\\.nc");
  private static final Pattern AUXILIARY_METADATA_REGEX = Pattern.compile("([0-9]+)_meta_aux\\..+");
  private static final Pattern AUXILIARY_TECHNICAL_DATA_REGEX = Pattern.compile("([0-9]+)_tech_aux\\..+");
  private static final Pattern AUXILIARY_PROFILE_CORE_REGEX = Pattern.compile("([RD])([0-9]+)_([0-9]+)(D?)_aux\\..+");
  private static final Pattern AUXILIARY_TRAJECTORY_REGEX = Pattern.compile("([0-9]+)_([RD])traj_aux\\..+");
  private static final Pattern AUXILIARY_PROFILE_BIOCHEMICAL_REGEX = Pattern.compile("B([RD])([0-9]+)_([0-9]+)(D?)_aux\\..+");

  public static boolean isProfile(ArgoFileType type) {
      return switch (type) {
          case PROFILE_CORE,
               PROFILE_BIOCHEMICAL,
               SYNTHETIC_PROFILE_SINGLE_CYCLE,
               MERGED_PROFILE_SINGLE_CYCLE,
               LATEST_PROFILE_MERGE -> true;
          default -> false;
      };
  }

  public static boolean isAux(ArgoFileType type) {
    return type == AUXILIARY_METADATA || type == AUXILIARY_TECHNICAL_DATA || type == AUXILIARY_PROFILE_CORE || type == AUXILIARY_TRAJECTORY || type == AUXILIARY_PROFILE_BIOCHEMICAL;
  }

  public static boolean isAuxProfile(ArgoFileType type) {
    return type == AUXILIARY_PROFILE_CORE || type == AUXILIARY_PROFILE_BIOCHEMICAL;
  }

  public static ArgoFileTypeDetails getFileNameDetailsOrThrow(String fileName) {
    return getFileNameDetails(fileName).orElseThrow(() -> new IllegalArgumentException("Unsupported file type for name: " + fileName));
  }

  public static Optional<ArgoFileTypeDetails> getFileNameDetails(String fileName) {

    Matcher matcher = PROFILE_CORE_REGEX.matcher(fileName);
    if (matcher.matches()) {
      String dir = matcher.group(4);
      if (dir == null || dir.isEmpty()) {
        dir = "A";
      }
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.PROFILE_CORE, DataMode.valueOf(matcher.group(1)), matcher.group(2), matcher.group(3),
          Direction.valueOf(dir)));
    }
    matcher = PROFILE_MULTI_CYCLE_REGEX.matcher(fileName);
    if (matcher.matches()) {
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.PROFILE_MULTI_CYCLE, null, matcher.group(1), null, null));
    }
    matcher = PROFILE_BIOCHEMICAL_REGEX.matcher(fileName);
    if (matcher.matches()) {
      String dir = matcher.group(4);
      if (dir == null || dir.isEmpty()) {
        dir = "A";
      }
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.PROFILE_BIOCHEMICAL, DataMode.valueOf(matcher.group(1)), matcher.group(2), matcher.group(3),
          Direction.valueOf(dir)));
    }
    matcher = MERGED_PROFILE_SINGLE_CYCLE_REGEX.matcher(fileName);
    if (matcher.matches()) {
      String dir = matcher.group(4);
      if (dir == null || dir.isEmpty()) {
        dir = "A";
      }
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.MERGED_PROFILE_SINGLE_CYCLE, DataMode.valueOf(matcher.group(1)), matcher.group(2), matcher.group(3),
          Direction.valueOf(dir)));
    }
    matcher = BIO_TRAJECTORY_REGEX.matcher(fileName);
    if (matcher.matches()) {
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.BIO_TRAJECTORY, DataMode.valueOf(matcher.group(2)), matcher.group(1), null, null));
    }
    matcher = TRAJECTORY_REGEX.matcher(fileName);
    if (matcher.matches()) {
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.TRAJECTORY, DataMode.valueOf(matcher.group(2)), matcher.group(1), null, null));
    }
    matcher = METADATA_REGEX.matcher(fileName);
    if (matcher.matches()) {
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.METADATA, null, matcher.group(1), null, null));
    }
    matcher = TECHNICAL_DATA_REGEX.matcher(fileName);
    if (matcher.matches()) {
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.TECHNICAL_DATA, null, matcher.group(1), null, null));
    }
    matcher = SYNTHETIC_PROFILE_SINGLE_CYCLE_REGEX.matcher(fileName);
    if (matcher.matches()) {
      String dir = matcher.group(4);
      if (dir == null || dir.isEmpty()) {
        dir = "A";
      }
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.SYNTHETIC_PROFILE_SINGLE_CYCLE, DataMode.valueOf(matcher.group(1)), matcher.group(2),
          matcher.group(3), Direction.valueOf(dir)));
    }
    matcher = SYNTHETIC_PROFILE_MULTI_CYCLE_REGEX.matcher(fileName);
    if (matcher.matches()) {
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.SYNTHETIC_PROFILE_MULTI_CYCLE, null, matcher.group(1), null, null));
    }
    matcher = REMOVAL_TXT_REGEX.matcher(fileName);
    if (matcher.matches()) {
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.REMOVAL_TXT, null, null, null, null));
    }
    matcher = LATEST_PROFILE_MERGE_REGEX.matcher(fileName);
    if (matcher.matches()) {
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.LATEST_PROFILE_MERGE, DataMode.valueOf(matcher.group(1)), null, null, null));
    }
    matcher = AUXILIARY_METADATA_REGEX.matcher(fileName);
    if (matcher.matches()) {
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.AUXILIARY_METADATA, null, matcher.group(1), null, null));
    }
    matcher = AUXILIARY_TECHNICAL_DATA_REGEX.matcher(fileName);
    if (matcher.matches()) {
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.AUXILIARY_TECHNICAL_DATA, null, matcher.group(1), null, null));
    }
    matcher = AUXILIARY_PROFILE_CORE_REGEX.matcher(fileName);
    if (matcher.matches()) {
      String dir = matcher.group(4);
      if (dir == null || dir.isEmpty()) {
        dir = "A";
      }
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.AUXILIARY_PROFILE_CORE, DataMode.valueOf(matcher.group(1)), matcher.group(2), matcher.group(3),
          Direction.valueOf(dir)));
    }
    matcher = AUXILIARY_PROFILE_BIOCHEMICAL_REGEX.matcher(fileName);
    if (matcher.matches()) {
      String dir = matcher.group(4);
      if (dir == null || dir.isEmpty()) {
        dir = "A";
      }
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.AUXILIARY_PROFILE_BIOCHEMICAL, DataMode.valueOf(matcher.group(1)), matcher.group(2), matcher.group(3),
          Direction.valueOf(dir)));
    }
    matcher = AUXILIARY_TRAJECTORY_REGEX.matcher(fileName);
    if (matcher.matches()) {
      return Optional.of(new ArgoFileTypeDetails(ArgoFileType.AUXILIARY_TRAJECTORY, DataMode.valueOf(matcher.group(2)), matcher.group(1), null, null));
    }
    return Optional.empty();
  }

  public static Optional<ArgoFileType> forFileName(String fileName) {
    return getFileNameDetails(fileName).map(ArgoFileTypeDetails::getType);
  }

  public static ArgoFileType forFileNameOrThrow(String fileName) {
    return getFileNameDetailsOrThrow(fileName).getType();
  }
}
