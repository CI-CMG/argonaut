package edu.colorado.cires.argonaut.processor.core;

import edu.colorado.cires.argonaut.file.core.FileStore;
import edu.colorado.cires.argonaut.messaging.core.databind.ArgoFileType;
import edu.colorado.cires.argonaut.messaging.core.databind.NcSubmissionMessage;

public record PathPair(String filePath, String md5Path) {

  public static PathPair resolveFilePath(NcSubmissionMessage ncSubmissionMessage, FileStore fileStore, boolean hasTimestamp) {
    return resolveFilePath(ncSubmissionMessage, fileStore, hasTimestamp, false);
  }


  public static PathPair resolveFilePath(NcSubmissionMessage ncSubmissionMessage, FileStore fileStore, boolean hasTimestamp, boolean metadataRecord) {
    ArgoFileType type = ncSubmissionMessage.getFileType();
    String dir;
    String md5Dir;
    if (metadataRecord) {
      dir = ncSubmissionMessage.getDac();
      md5Dir = ncSubmissionMessage.getDac();
    } else {
      if (ArgoFileType.isAux(type)) {
        dir = fileStore.appendToPath(fileStore.getRoot(), "aux", ncSubmissionMessage.getDac());
        md5Dir = fileStore.appendToPath(fileStore.getRoot(), "etc", "md5", "aux", ncSubmissionMessage.getDac());
      } else {
        dir = fileStore.appendToPath(fileStore.getRoot(), "dac", ncSubmissionMessage.getDac());
        md5Dir = fileStore.appendToPath(fileStore.getRoot(), "etc", "md5", "dac", ncSubmissionMessage.getDac());
      }
    }

    if (hasTimestamp) {
      dir = fileStore.appendToPath(dir, ncSubmissionMessage.getTimestamp().toString());
      md5Dir = fileStore.appendToPath(md5Dir, ncSubmissionMessage.getTimestamp().toString());
    }

    dir = fileStore.appendToPath(dir, ncSubmissionMessage.getFloatId());
    md5Dir = fileStore.appendToPath(md5Dir, ncSubmissionMessage.getFloatId());

    if (ArgoFileType.isProfile(type) || ArgoFileType.isAuxProfile(type)) {
      dir = fileStore.appendToPath(dir, "profiles");
      md5Dir = fileStore.appendToPath(md5Dir, "profiles");
    }

    return new PathPair(
        fileStore.appendToPath(dir, ncSubmissionMessage.getFileName()),
        fileStore.appendToPath(md5Dir, ncSubmissionMessage.getFileName() + ".md5")
    );
  }

}
