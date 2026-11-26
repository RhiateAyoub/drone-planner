package com.pfa.droneplanner.utils;

import android.content.Context;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

public final class PhotoGeoLookup {

    private PhotoGeoLookup() {
    }

    public static final class Result {

        public String missionId;
        public String photoName;

        public Integer mediaIndex;
        public Integer localWaypointIndex;
        public Integer globalWaypointIndex;

        public Double latitude;
        public Double longitude;
        public Double altitude;

        public Double plannedLatitude;
        public Double plannedLongitude;

        public Long captureTimestampMs;
        public Long mediaCreatedTimestampMs;

        public String associationStatus;
        public String gpsSource;

        public String sourceFileName;

        public boolean hasActualGps() {

            return latitude != null
                    && longitude != null
                    && !latitude.isNaN()
                    && !longitude.isNaN();
        }
    }

    public static Result findByPhotoName(
            Context context,
            String photoName
    ) {

        if (context == null
                || photoName == null
                || photoName.trim().isEmpty()) {

            return null;
        }

        File directory =
                new File(
                        context.getFilesDir(),
                        "photo_geo"
                );

        if (!directory.exists()
                || !directory.isDirectory()) {

            return null;
        }

        File[] files =
                directory.listFiles();

        if (files == null
                || files.length == 0) {

            return null;
        }

        Result best =
                null;

        for (File file : files) {

            if (file == null
                    || !file.isFile()
                    || !file.getName()
                    .toLowerCase()
                    .endsWith(".json")) {

                continue;
            }

            try {

                JsonElement root =
                        JsonParser.parseReader(
                                new BufferedReader(
                                        new FileReader(
                                                file
                                        )
                                )
                        );

                Result candidate =
                        findInElement(
                                root,
                                photoName
                        );

                if (candidate != null) {

                    candidate.sourceFileName =
                            file.getName();

                    if (best == null
                            || newerThan(
                            candidate,
                            best
                    )) {

                        best =
                                candidate;
                    }
                }

            } catch (Exception ignored) {
            }
        }

        return best;
    }

    private static Result findInElement(
            JsonElement element,
            String photoName
    ) {

        if (element == null
                || element.isJsonNull()) {

            return null;
        }

        if (element.isJsonObject()) {

            JsonObject object =
                    element.getAsJsonObject();

            String candidateName =
                    getString(
                            object,
                            "photoName"
                    );

            if (candidateName != null
                    && candidateName.equalsIgnoreCase(
                    photoName
            )) {

                return fromObject(
                        object
                );
            }

            for (String key : object.keySet()) {

                Result nested =
                        findInElement(
                                object.get(
                                        key
                                ),
                                photoName
                        );

                if (nested != null) {
                    return nested;
                }
            }

            return null;
        }

        if (element.isJsonArray()) {

            JsonArray array =
                    element.getAsJsonArray();

            for (JsonElement item : array) {

                Result nested =
                        findInElement(
                                item,
                                photoName
                        );

                if (nested != null) {
                    return nested;
                }
            }
        }

        return null;
    }

    private static Result fromObject(
            JsonObject object
    ) {

        Result result =
                new Result();

        result.missionId = getString(object, "missionId");
        result.photoName = getString(object, "photoName");
        result.mediaIndex = getInteger(object, "mediaIndex");
        result.localWaypointIndex = getInteger(object, "localWaypointIndex");
        result.globalWaypointIndex = getInteger(object, "globalWaypointIndex");
        result.latitude = getDouble(object, "latitude");
        result.longitude = getDouble(object, "longitude");
        result.altitude = getDouble(object, "altitude");
        result.plannedLatitude = getDouble(object, "plannedLatitude");
        result.plannedLongitude = getDouble(object, "plannedLongitude");
        result.captureTimestampMs = getLong(object, "captureTimestampMs");
        result.mediaCreatedTimestampMs = getLong(object, "mediaCreatedTimestampMs");
        result.associationStatus = getString(object, "associationStatus");
        result.gpsSource = getString(object, "gpsSource");

        return result;
    }

    private static boolean newerThan(
            Result first,
            Result second
    ) {

        long firstTime =
                first.captureTimestampMs == null
                        ? 0L
                        : first.captureTimestampMs;

        long secondTime =
                second.captureTimestampMs == null
                        ? 0L
                        : second.captureTimestampMs;

        return firstTime > secondTime;
    }

    private static String getString(
            JsonObject object,
            String key
    ) {
        try {
            JsonElement value = object.get(key);
            if (value == null || value.isJsonNull()) {
                return null;
            }
            return value.getAsString();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Integer getInteger(
            JsonObject object,
            String key
    ) {
        try {
            JsonElement value = object.get(key);
            if (value == null || value.isJsonNull()) {
                return null;
            }
            return value.getAsInt();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Long getLong(
            JsonObject object,
            String key
    ) {
        try {
            JsonElement value = object.get(key);
            if (value == null || value.isJsonNull()) {
                return null;
            }
            return value.getAsLong();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Double getDouble(
            JsonObject object,
            String key
    ) {
        try {
            JsonElement value = object.get(key);
            if (value == null || value.isJsonNull()) {
                return null;
            }
            return value.getAsDouble();
        } catch (Exception ignored) {
            return null;
        }
    }
}
