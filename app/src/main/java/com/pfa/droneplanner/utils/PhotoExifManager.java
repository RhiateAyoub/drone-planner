package com.pfa.droneplanner.utils;

import android.location.Location;

import androidx.exifinterface.media.ExifInterface;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Lecture/écriture EXIF GPS sans recompression de l'image. */
public final class PhotoExifManager {

    public static class GpsMetadata {
        public boolean hasGps;
        public double latitude = Double.NaN;
        public double longitude = Double.NaN;
        public double altitude = Double.NaN;
        public String dateTimeOriginal;
        public Long gpsDateTimeMs;
    }

    public enum WriteResult {
        WRITTEN,
        GPS_ALREADY_PRESENT,
        GPS_INVALID,
        FILE_NOT_ACCESSIBLE,
        UNSUPPORTED_FILE,
        ERROR
    }

    private PhotoExifManager() {
    }

    public static boolean hasGpsMetadata(File file) {
        try {
            return readGpsMetadata(file).hasGps;
        } catch (IOException e) {
            return false;
        }
    }

    public static GpsMetadata readGpsMetadata(File file) throws IOException {
        if (file == null || !file.isFile()) {
            throw new IOException("Fichier image inaccessible");
        }

        ExifInterface exif = new ExifInterface(file);
        GpsMetadata result = new GpsMetadata();
        double[] latLong = exif.getLatLong();
        if (latLong != null && latLong.length >= 2
                && PhotoGeoMetadata.isValidCoordinate(latLong[0], latLong[1])) {
            result.hasGps = true;
            result.latitude = latLong[0];
            result.longitude = latLong[1];
            result.altitude = exif.getAltitude(Double.NaN);
        }
        result.dateTimeOriginal = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL);
        result.gpsDateTimeMs = exif.getGpsDateTime();
        return result;
    }

    /**
     * Écrit GPS uniquement si aucun GPS n'existe déjà.
     * Les autres attributs EXIF sont conservés par ExifInterface.saveAttributes().
     */
    public static WriteResult writeGpsMetadata(
            File file,
            double latitude,
            double longitude,
            double altitude,
            long captureTimestampMs
    ) {
        if (file == null || !file.isFile() || !file.canRead() || !file.canWrite()) {
            return WriteResult.FILE_NOT_ACCESSIBLE;
        }
        if (!isWritableImage(file)) {
            return WriteResult.UNSUPPORTED_FILE;
        }
        if (!PhotoGeoMetadata.isValidCoordinate(latitude, longitude)) {
            return WriteResult.GPS_INVALID;
        }

        try {
            ExifInterface exif = new ExifInterface(file);
            double[] existing = exif.getLatLong();
            if (existing != null && existing.length >= 2
                    && PhotoGeoMetadata.isValidCoordinate(existing[0], existing[1])) {
                return WriteResult.GPS_ALREADY_PRESENT;
            }

            Location location = new Location("DronePlanner");
            location.setLatitude(latitude);
            location.setLongitude(longitude);
            if (Double.isFinite(altitude)) {
                location.setAltitude(altitude);
            }
            if (captureTimestampMs > 0L) {
                location.setTime(captureTimestampMs);
            }
            exif.setGpsInfo(location);

            // DateTimeOriginal n'est ajouté que s'il était absent.
            if (captureTimestampMs > 0L
                    && exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) == null) {
                SimpleDateFormat format =
                        new SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US);
                format.setTimeZone(TimeZone.getTimeZone("UTC"));
                exif.setAttribute(
                        ExifInterface.TAG_DATETIME_ORIGINAL,
                        format.format(new Date(captureTimestampMs))
                );
                exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, "+00:00");
            }

            exif.saveAttributes();
            return WriteResult.WRITTEN;
        } catch (IOException | IllegalArgumentException e) {
            return WriteResult.ERROR;
        }
    }

    private static boolean isWritableImage(File file) {
        String name = file.getName().toLowerCase(Locale.US);
        return name.endsWith(".jpg") || name.endsWith(".jpeg")
                || name.endsWith(".png") || name.endsWith(".webp");
    }
}
