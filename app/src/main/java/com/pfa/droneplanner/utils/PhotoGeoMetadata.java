package com.pfa.droneplanner.utils;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

/**
 * Métadonnées de géoréférencement associées à une capture photo DronePlanner.
 *
 * Cette classe ne contient aucune dépendance DJI afin de rester persistable,
 * testable et réutilisable par la galerie / carte / export.
 */
public class PhotoGeoMetadata {

    public static final String STATUS_CAPTURE_PENDING = "CAPTURE_PENDING";
    public static final String STATUS_GPS_CAPTURED = "GPS_CAPTURED";
    public static final String STATUS_MEDIA_MATCHED = "MEDIA_MATCHED";
    public static final String STATUS_CONFIRMED = "CONFIRMED";
    public static final String STATUS_UNMATCHED = "UNMATCHED";
    public static final String STATUS_GPS_UNKNOWN = "GPS_UNKNOWN";

    public static final String GPS_SOURCE_FLIGHT_CONTROLLER = "FLIGHT_CONTROLLER";
    public static final String GPS_SOURCE_EXIF_EXISTING = "EXIF_EXISTING";
    public static final String GPS_SOURCE_UNKNOWN = "UNKNOWN";

    /** Identifiant interne stable pour upsert dans PhotoGeoStore. */
    public String captureId = UUID.randomUUID().toString();

    public String missionId = "";
    public String photoName = "";
    public int mediaIndex = -1;

    public int localWaypointIndex = -1;
    public int globalWaypointIndex = -1;

    public double latitude = Double.NaN;
    public double longitude = Double.NaN;
    public double altitude = Double.NaN;

    public double plannedLatitude = Double.NaN;
    public double plannedLongitude = Double.NaN;

    /** Instant où DronePlanner a observé le waypoint atteint. */
    public long waypointReachedTimestampMs = 0L;

    /** Instant détecté via Camera SystemState. */
    public long captureTimestampMs = 0L;

    /** Instant fourni par MediaFile, normalisé en millisecondes epoch. */
    public long mediaCreatedTimestampMs = 0L;

    /** Ordre local des captures observées par DronePlanner. */
    public long captureSequence = -1L;

    public String associationStatus = STATUS_CAPTURE_PENDING;
    public String gpsSource = GPS_SOURCE_UNKNOWN;
    public String associationNote = "";

    public boolean hasValidGps() {
        return isValidCoordinate(latitude, longitude);
    }

    public static boolean isValidCoordinate(double latitude, double longitude) {
        return Double.isFinite(latitude)
                && Double.isFinite(longitude)
                && latitude >= -90.0
                && latitude <= 90.0
                && longitude >= -180.0
                && longitude <= 180.0
                && (latitude != 0.0 || longitude != 0.0);
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("captureId", safe(captureId));
        o.put("missionId", safe(missionId));
        o.put("photoName", safe(photoName));
        o.put("mediaIndex", mediaIndex);
        o.put("localWaypointIndex", localWaypointIndex);
        o.put("globalWaypointIndex", globalWaypointIndex);
        putFinite(o, "latitude", latitude);
        putFinite(o, "longitude", longitude);
        putFinite(o, "altitude", altitude);
        putFinite(o, "plannedLatitude", plannedLatitude);
        putFinite(o, "plannedLongitude", plannedLongitude);
        o.put("waypointReachedTimestampMs", waypointReachedTimestampMs);
        o.put("captureTimestampMs", captureTimestampMs);
        o.put("mediaCreatedTimestampMs", mediaCreatedTimestampMs);
        o.put("captureSequence", captureSequence);
        o.put("associationStatus", safe(associationStatus));
        o.put("gpsSource", safe(gpsSource));
        o.put("associationNote", safe(associationNote));
        return o;
    }

    public static PhotoGeoMetadata fromJson(JSONObject o) {
        PhotoGeoMetadata m = new PhotoGeoMetadata();
        m.captureId = o.optString("captureId", m.captureId);
        m.missionId = o.optString("missionId", "");
        m.photoName = o.optString("photoName", "");
        m.mediaIndex = o.optInt("mediaIndex", -1);
        m.localWaypointIndex = o.optInt("localWaypointIndex", -1);
        m.globalWaypointIndex = o.optInt("globalWaypointIndex", -1);
        m.latitude = optFinite(o, "latitude");
        m.longitude = optFinite(o, "longitude");
        m.altitude = optFinite(o, "altitude");
        m.plannedLatitude = optFinite(o, "plannedLatitude");
        m.plannedLongitude = optFinite(o, "plannedLongitude");
        m.waypointReachedTimestampMs = o.optLong("waypointReachedTimestampMs", 0L);
        m.captureTimestampMs = o.optLong("captureTimestampMs", 0L);
        m.mediaCreatedTimestampMs = o.optLong("mediaCreatedTimestampMs", 0L);
        m.captureSequence = o.optLong("captureSequence", -1L);
        m.associationStatus = o.optString("associationStatus", STATUS_CAPTURE_PENDING);
        m.gpsSource = o.optString("gpsSource", GPS_SOURCE_UNKNOWN);
        m.associationNote = o.optString("associationNote", "");
        return m;
    }

    private static void putFinite(JSONObject o, String key, double value) throws JSONException {
        if (Double.isFinite(value)) {
            o.put(key, value);
        } else {
            o.put(key, JSONObject.NULL);
        }
    }

    private static double optFinite(JSONObject o, String key) {
        if (!o.has(key) || o.isNull(key)) {
            return Double.NaN;
        }
        double value = o.optDouble(key, Double.NaN);
        return Double.isFinite(value) ? value : Double.NaN;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
