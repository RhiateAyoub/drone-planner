package com.pfa.droneplanner.upload;

import com.pfa.droneplanner.utils.PhotoGeoLookup;

public final class PhotoUploadMetadata {

    public String missionId;
    public String photoName;

    public Integer mediaIndex;
    public Integer localWaypointIndex;
    public Integer globalWaypointIndex;

    public Double latitude;
    public Double longitude;
    public Double altitude;

    public String gpsSource;
    public String associationStatus;

    public Long captureTimestampMs;
    public Long mediaCreatedTimestampMs;

    public static PhotoUploadMetadata from(
            PhotoGeoLookup.Result result,
            String fallbackPhotoName
    ) {

        PhotoUploadMetadata metadata =
                new PhotoUploadMetadata();

        metadata.photoName =
                fallbackPhotoName;

        if (result == null) {
            return metadata;
        }

        metadata.missionId =
                result.missionId;

        if (result.photoName != null
                && !result.photoName.trim().isEmpty()) {

            metadata.photoName =
                    result.photoName;
        }

        metadata.mediaIndex =
                result.mediaIndex;

        metadata.localWaypointIndex =
                result.localWaypointIndex;

        metadata.globalWaypointIndex =
                result.globalWaypointIndex;

        metadata.latitude =
                result.latitude;

        metadata.longitude =
                result.longitude;

        metadata.altitude =
                result.altitude;

        metadata.gpsSource =
                result.gpsSource;

        metadata.associationStatus =
                result.associationStatus;

        metadata.captureTimestampMs =
                result.captureTimestampMs;

        metadata.mediaCreatedTimestampMs =
                result.mediaCreatedTimestampMs;

        return metadata;
    }
}
