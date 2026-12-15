package edu.colorado.cires.argonaut.metadata.jpa.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "argo_float_metadata", indexes = {
    @Index(name = "argo_float_metadata_file_status_idx", columnList = "file_status"),
    @Index(name = "argo_float_metadata_file_type_idx", columnList = "file_type"),
    @Index(name = "argo_float_metadata_argo_float_idx", columnList = "argo_float"),
})
public class ArgoFloatMetadataEntity {

  @Id
  @Column(name = "file_path", nullable = false, length = 100)
  private String file;

  @Version
  @Column(name = "version", nullable = false)
  private int version;

  @Column(name = "file_type", length = 50, nullable = false)
  private String fileType;

  @ManyToOne(fetch = FetchType.LAZY, cascade = {CascadeType.DETACH, CascadeType.REFRESH})
  @JoinColumn(name = "argo_float", nullable = false)
  private ArgoFloatEntity argoFloat;

  @OneToMany(mappedBy = "argoFloatMetadata", cascade = CascadeType.ALL, orphanRemoval = true)
  private List<ArgonautSyntheticMergeMetadataEntity> syntheticMerges = new ArrayList<>();

  @Column(name = "file_status", length = 50, nullable = false)
  private String fileStatus;

  @Column(name = "metadata_date")
  private ZonedDateTime metadataDate;

  @Column(name = "latitude")
  private Double latitude;

  @Column(name = "latitude_min")
  private Double latitudeMin;

  @Column(name = "latitude_max")
  private Double latitudeMax;

  @Column(name = "longitude")
  private Double longitude;

  @Column(name = "longitude_min")
  private Double longitudeMin;

  @Column(name = "longitude_max")
  private Double longitudeMax;

  @Column(name = "ocean", length = 1)
  private String ocean;

  @Column(name = "profiler_type", length = 4)
  private String profilerType;

  @Column(name = "institution", length = 2)
  private String institution;

  @Column(name = "date_update")
  private ZonedDateTime dateUpdate;

  @Column(name = "parameter_data_mode", length = 100)
  private String parameterDataMode;

  @Column(name = "last_updated_time", nullable = false)
  private ZonedDateTime lastUpdatedTime;

  @Column(name = "file_name", nullable = false, length = 30)
  private String fileName;

  @OneToMany(mappedBy = "argoFloatMetadata", cascade = CascadeType.ALL, orphanRemoval = true)
  private List<ArgonautFileRemovedTimeEntity> removedTimes = new ArrayList<>();

  public String getFile() {
    return file;
  }

  public int getVersion() {
    return version;
  }

  public void setFile(String file) {
    this.file = file;
  }

  public ArgoFloatEntity getArgoFloat() {
    return argoFloat;
  }

  public void setArgoFloat(ArgoFloatEntity floatId) {
    this.argoFloat = floatId;
  }

  public String getFileStatus() {
    return fileStatus;
  }

  public void setFileStatus(String fileStatus) {
    this.fileStatus = fileStatus;
  }

  public ZonedDateTime getMetadataDate() {
    return metadataDate;
  }

  public void setMetadataDate(ZonedDateTime date) {
    this.metadataDate = date;
  }

  public Double getLatitude() {
    return latitude;
  }

  public void setLatitude(Double latitude) {
    this.latitude = latitude;
  }

  public Double getLatitudeMin() {
    return latitudeMin;
  }

  public void setLatitudeMin(Double latitudeMin) {
    this.latitudeMin = latitudeMin;
  }

  public Double getLatitudeMax() {
    return latitudeMax;
  }

  public void setLatitudeMax(Double latitudeMax) {
    this.latitudeMax = latitudeMax;
  }

  public Double getLongitude() {
    return longitude;
  }

  public void setLongitude(Double longitude) {
    this.longitude = longitude;
  }

  public Double getLongitudeMin() {
    return longitudeMin;
  }

  public void setLongitudeMin(Double longitudeMin) {
    this.longitudeMin = longitudeMin;
  }

  public Double getLongitudeMax() {
    return longitudeMax;
  }

  public void setLongitudeMax(Double longitudeMax) {
    this.longitudeMax = longitudeMax;
  }

  public String getOcean() {
    return ocean;
  }

  public void setOcean(String ocean) {
    this.ocean = ocean;
  }

  public String getProfilerType() {
    return profilerType;
  }

  public void setProfilerType(String profilerType) {
    this.profilerType = profilerType;
  }

  public String getInstitution() {
    return institution;
  }

  public void setInstitution(String institution) {
    this.institution = institution;
  }

  public ZonedDateTime getDateUpdate() {
    return dateUpdate;
  }

  public void setDateUpdate(ZonedDateTime dateUpdate) {
    this.dateUpdate = dateUpdate;
  }

  public String getParameterDataMode() {
    return parameterDataMode;
  }

  public void setParameterDataMode(String parameterDataMode) {
    this.parameterDataMode = parameterDataMode;
  }

  public ZonedDateTime getLastUpdatedTime() {
    return lastUpdatedTime;
  }

  public void setLastUpdatedTime(ZonedDateTime lastUpdatedTime) {
    this.lastUpdatedTime = lastUpdatedTime;
  }

  public String getFileName() {
    return fileName;
  }

  public void setFileName(String fileName) {
    this.fileName = fileName;
  }

  public List<ArgonautSyntheticMergeMetadataEntity> getSyntheticMerges() {
    return syntheticMerges;
  }

  public void setSyntheticMerges(List<ArgonautSyntheticMergeMetadataEntity> syntheticMerges) {
    this.syntheticMerges = syntheticMerges;
  }

  public List<ArgonautFileRemovedTimeEntity> getRemovedTimes() {
    return removedTimes;
  }

  public void setRemovedTimes(List<ArgonautFileRemovedTimeEntity> removedTimes) {
    this.removedTimes = removedTimes;
  }

  public String getFileType() {
    return fileType;
  }

  public void setFileType(String fileType) {
    this.fileType = fileType;
  }
}
