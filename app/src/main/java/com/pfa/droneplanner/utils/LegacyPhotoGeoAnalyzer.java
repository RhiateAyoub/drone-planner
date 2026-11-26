package com.pfa.droneplanner.utils;

import android.content.Context;

import java.io.File;
import java.io.IOException;

/**
 * Classe une ancienne photo sans inventer de position :
 * A = GPS EXIF existant, B = historique DronePlanner fiable, C = GPS inconnu.
 */
public final class LegacyPhotoGeoAnalyzer {

    public enum Category {
        A_EXIF_GPS,
        B_DRONEPLANNER_HISTORY,
        C_GPS_UNKNOWN
    }

    public static class Result {
        public Category category = Category.C_GPS_UNKNOWN;
        public String photoName = "";
        public double latitude = Double.NaN;
        public double longitude = Double.NaN;
        public double altitude = Double.NaN;
        public long timestampMs = 0L;
        public String source = PhotoGeoMetadata.GPS_SOURCE_UNKNOWN;
        public String note = "";
    }

    private LegacyPhotoGeoAnalyzer() {
    }

    public static Result analyzeStoredLocalPhoto(
            Context context,
            String missionId,
            File file
    ) {
        PhotoGeoMetadata historical = null;
        if (context != null && file != null) {
            historical = PhotoGeoStore.findByPhotoName(
                    context.getApplicationContext(), missionId, file.getName()
            );
        }
        return analyzeLocalPhoto(file, historical);
    }

    public static Result analyzeLocalPhoto(
            File file,
            PhotoGeoMetadata historical
    ) {
        Result result = new Result();
        result.photoName = file == null ? "" : file.getName();

        if (file != null && file.isFile()) {
            try {
                PhotoExifManager.GpsMetadata exif =
                        PhotoExifManager.readGpsMetadata(file);
                if (exif.hasGps) {
                    result.category = Category.A_EXIF_GPS;
                    result.latitude = exif.latitude;
                    result.longitude = exif.longitude;
                    result.altitude = exif.altitude;
                    result.timestampMs = exif.gpsDateTimeMs == null ? 0L : exif.gpsDateTimeMs;
                    result.source = PhotoGeoMetadata.GPS_SOURCE_EXIF_EXISTING;
                    result.note = "GPS déjà présent dans EXIF";
                    return result;
                }
            } catch (IOException ignored) {
                // On continue vers l'historique DronePlanner.
            }
        }

        if (historical != null
                && historical.hasValidGps()
                && (PhotoGeoMetadata.STATUS_CONFIRMED.equals(historical.associationStatus)
                || PhotoGeoMetadata.STATUS_MEDIA_MATCHED.equals(historical.associationStatus))) {
            result.category = Category.B_DRONEPLANNER_HISTORY;
            result.latitude = historical.latitude;
            result.longitude = historical.longitude;
            result.altitude = historical.altitude;
            result.timestampMs = historical.captureTimestampMs;
            result.source = historical.gpsSource;
            result.note = "GPS reconstruit depuis une association historique fiable";
            return result;
        }

        result.category = Category.C_GPS_UNKNOWN;
        result.note = "GPS_UNKNOWN : aucune preuve suffisante";
        return result;
    }
}
