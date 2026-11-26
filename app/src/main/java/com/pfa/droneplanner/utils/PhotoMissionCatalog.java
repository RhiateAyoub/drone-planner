package com.pfa.droneplanner.utils;

import android.content.Context;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import dji.sdk.media.MediaFile;

/**
 * Bibliothèque virtuelle par mission à partir des fichiers files/photo_geo/*.json.
 * Aucun fichier n'est déplacé sur la carte SD DJI.
 */
public final class PhotoMissionCatalog {

    public static final String FOLDER_ALL = "__ALL__";
    public static final String FOLDER_UNCLASSIFIED = "__UNCLASSIFIED__";

    public static final class PhotoMeta {
        public String missionId = "";
        public String photoName = "";
        public int mediaIndex = -1;
        public int localWaypointIndex = -1;
        public int globalWaypointIndex = -1;
        public double latitude = Double.NaN;
        public double longitude = Double.NaN;
        public double altitude = Double.NaN;
        public long captureTimestampMs = 0L;
        public long mediaCreatedTimestampMs = 0L;
        public String associationStatus = "";
        public String gpsSource = "";
    }

    public static final class PhotoEntry {
        public MediaFile mediaFile;
        public PhotoMeta meta;

        public String fileName() {
            if (mediaFile != null && mediaFile.getFileName() != null) {
                return mediaFile.getFileName();
            }
            if (meta != null && meta.photoName != null) {
                return meta.photoName;
            }
            return "Photo";
        }

        public int mediaIndex() {
            if (mediaFile != null) {
                try {
                    return mediaFile.getIndex();
                } catch (Exception ignored) {
                }
            }
            return meta != null ? meta.mediaIndex : -1;
        }

        public long sortTimestamp() {
            if (mediaFile != null) {
                try {
                    long value = mediaFile.getTimeCreated();
                    if (value > 0L) return value;
                } catch (Exception ignored) {
                }
            }

            if (meta != null) {
                if (meta.mediaCreatedTimestampMs > 0L) {
                    return meta.mediaCreatedTimestampMs;
                }
                return meta.captureTimestampMs;
            }

            return 0L;
        }

        public String missionId() {
            if (meta == null || isBlank(meta.missionId)) {
                return FOLDER_UNCLASSIFIED;
            }
            return meta.missionId.trim();
        }

        public boolean isAvailableOnDrone() {
            return mediaFile != null;
        }
    }

    public static final class Folder {
        public final String id;
        public final String title;
        public final List<PhotoEntry> photos;

        Folder(String id, String title, List<PhotoEntry> photos) {
            this.id = id;
            this.title = title;
            this.photos = photos;
        }

        public int count() {
            return photos == null ? 0 : photos.size();
        }

        long newestTimestamp() {
            long newest = 0L;
            if (photos != null) {
                for (PhotoEntry entry : photos) {
                    newest = Math.max(newest, entry.sortTimestamp());
                }
            }
            return newest;
        }
    }

    private PhotoMissionCatalog() {
    }

    public static List<Folder> build(Context context, List<MediaFile> dronePhotos) {
        List<PhotoMeta> metas = scanPhotoGeo(context);

        Map<String, PhotoMeta> byComposite = new HashMap<>();
        Map<String, PhotoMeta> byName = new HashMap<>();

        for (PhotoMeta meta : metas) {
            if (meta == null || isBlank(meta.photoName)) continue;

            String normalizedName = normalize(meta.photoName);

            if (meta.mediaIndex >= 0) {
                byComposite.put(normalizedName + "#" + meta.mediaIndex, meta);
            }

            PhotoMeta current = byName.get(normalizedName);
            if (current == null || isMoreInformative(meta, current)) {
                byName.put(normalizedName, meta);
            }
        }

        List<PhotoEntry> allEntries = new ArrayList<>();
        Map<String, PhotoEntry> consumedMetadata = new HashMap<>();

        if (dronePhotos != null) {
            for (MediaFile mediaFile : dronePhotos) {
                if (mediaFile == null) continue;

                String fileName = mediaFile.getFileName() == null ? "" : mediaFile.getFileName();
                int mediaIndex = -1;
                try {
                    mediaIndex = mediaFile.getIndex();
                } catch (Exception ignored) {
                }

                String normalizedName = normalize(fileName);
                PhotoMeta meta = byComposite.get(normalizedName + "#" + mediaIndex);
                if (meta == null) meta = byName.get(normalizedName);

                PhotoEntry entry = new PhotoEntry();
                entry.mediaFile = mediaFile;
                entry.meta = meta;
                allEntries.add(entry);

                if (meta != null) {
                    consumedMetadata.put(metadataKey(meta), entry);
                }
            }
        }

        /*
         * Conserve aussi l'historique local : si le drone est déconnecté,
         * les missions et noms de photos restent visibles.
         */
        for (PhotoMeta meta : metas) {
            if (meta == null || isBlank(meta.photoName)) continue;

            String key = metadataKey(meta);
            if (!consumedMetadata.containsKey(key)) {
                PhotoEntry localOnly = new PhotoEntry();
                localOnly.meta = meta;
                allEntries.add(localOnly);
                consumedMetadata.put(key, localOnly);
            }
        }

        sortEntries(allEntries);

        Map<String, List<PhotoEntry>> perMission = new LinkedHashMap<>();
        List<PhotoEntry> unclassified = new ArrayList<>();

        for (PhotoEntry entry : allEntries) {
            String missionId = entry.missionId();
            if (FOLDER_UNCLASSIFIED.equals(missionId)) {
                unclassified.add(entry);
            } else {
                List<PhotoEntry> list = perMission.get(missionId);
                if (list == null) {
                    list = new ArrayList<>();
                    perMission.put(missionId, list);
                }
                list.add(entry);
            }
        }

        List<Folder> missionFolders = new ArrayList<>();
        for (Map.Entry<String, List<PhotoEntry>> item : perMission.entrySet()) {
            sortEntries(item.getValue());
            missionFolders.add(new Folder(
                    item.getKey(),
                    "Mission • " + item.getKey(),
                    item.getValue()
            ));
        }

        Collections.sort(missionFolders, new Comparator<Folder>() {
            @Override
            public int compare(Folder a, Folder b) {
                return Long.compare(b.newestTimestamp(), a.newestTimestamp());
            }
        });

        List<Folder> result = new ArrayList<>();
        result.add(new Folder(FOLDER_ALL, "Toutes les photos", allEntries));
        result.addAll(missionFolders);

        if (!unclassified.isEmpty()) {
            sortEntries(unclassified);
            result.add(new Folder(
                    FOLDER_UNCLASSIFIED,
                    "Non classées",
                    unclassified
            ));
        }

        return result;
    }

    private static List<PhotoMeta> scanPhotoGeo(Context context) {
        List<PhotoMeta> result = new ArrayList<>();
        if (context == null) return result;

        File root = new File(context.getFilesDir(), "photo_geo");
        if (!root.exists() || !root.isDirectory()) return result;

        List<File> jsonFiles = new ArrayList<>();
        collectJsonFiles(root, jsonFiles);

        for (File file : jsonFiles) {
            try {
                String json = readUtf8(file);
                collectMetadata(JsonParser.parseString(json), result);
            } catch (Exception ignored) {
                // Un fichier corrompu ne doit pas bloquer toute la galerie.
            }
        }

        return deduplicateMetadata(result);
    }

    private static List<PhotoMeta> deduplicateMetadata(List<PhotoMeta> source) {
        Map<String, PhotoMeta> best = new LinkedHashMap<>();

        for (PhotoMeta meta : source) {
            if (meta == null || isBlank(meta.photoName)) continue;
            String key = metadataKey(meta);
            PhotoMeta current = best.get(key);
            if (current == null || isMoreInformative(meta, current)) {
                best.put(key, meta);
            }
        }

        return new ArrayList<>(best.values());
    }

    private static void collectJsonFiles(File dir, List<File> output) {
        File[] children = dir.listFiles();
        if (children == null) return;

        for (File child : children) {
            if (child.isDirectory()) {
                collectJsonFiles(child, output);
            } else if (child.getName().toLowerCase(Locale.ROOT).endsWith(".json")) {
                output.add(child);
            }
        }
    }

    private static void collectMetadata(JsonElement element, List<PhotoMeta> output) {
        if (element == null || element.isJsonNull()) return;

        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (JsonElement child : array) collectMetadata(child, output);
            return;
        }

        if (!element.isJsonObject()) return;

        JsonObject object = element.getAsJsonObject();
        String photoName = firstString(object,
                "photoName", "photo_name", "fileName", "filename");

        if (!isBlank(photoName)) {
            PhotoMeta meta = new PhotoMeta();
            meta.photoName = photoName;
            meta.missionId = firstString(object, "missionId", "mission_id");
            meta.mediaIndex = firstInt(object, -1, "mediaIndex", "media_index");
            meta.localWaypointIndex = firstInt(object, -1,
                    "localWaypointIndex", "local_waypoint_index");
            meta.globalWaypointIndex = firstInt(object, -1,
                    "globalWaypointIndex", "global_waypoint_index");
            meta.latitude = firstDouble(object, Double.NaN, "latitude", "lat");
            meta.longitude = firstDouble(object, Double.NaN,
                    "longitude", "lon", "lng");
            meta.altitude = firstDouble(object, Double.NaN,
                    "altitude", "altitudeM", "altitude_m", "alt");
            meta.captureTimestampMs = firstLong(object, 0L,
                    "captureTimestampMs", "capture_timestamp_ms");
            meta.mediaCreatedTimestampMs = firstLong(object, 0L,
                    "mediaCreatedTimestampMs", "media_created_timestamp_ms",
                    "mediaCreatedTimestamp");
            meta.associationStatus = firstString(object,
                    "associationStatus", "association_status");
            meta.gpsSource = firstString(object, "gpsSource", "gps_source");
            output.add(meta);
        }

        for (Map.Entry<String, JsonElement> child : object.entrySet()) {
            JsonElement value = child.getValue();
            if (value != null && (value.isJsonObject() || value.isJsonArray())) {
                collectMetadata(value, output);
            }
        }
    }

    private static String readUtf8(File file) throws Exception {
        StringBuilder builder = new StringBuilder();

        try (FileInputStream input = new FileInputStream(file);
             InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8);
             BufferedReader buffered = new BufferedReader(reader)) {

            String line;
            while ((line = buffered.readLine()) != null) {
                builder.append(line).append('\n');
            }
        }

        return builder.toString();
    }

    private static String firstString(JsonObject object, String... keys) {
        for (String key : keys) {
            try {
                JsonElement value = object.get(key);
                if (value != null && !value.isJsonNull()) {
                    String text = value.getAsString();
                    if (!isBlank(text)) return text;
                }
            } catch (Exception ignored) {
            }
        }
        return "";
    }

    private static int firstInt(JsonObject object, int fallback, String... keys) {
        for (String key : keys) {
            try {
                JsonElement value = object.get(key);
                if (value != null && !value.isJsonNull()) return value.getAsInt();
            } catch (Exception ignored) {
            }
        }
        return fallback;
    }

    private static long firstLong(JsonObject object, long fallback, String... keys) {
        for (String key : keys) {
            try {
                JsonElement value = object.get(key);
                if (value != null && !value.isJsonNull()) return value.getAsLong();
            } catch (Exception ignored) {
            }
        }
        return fallback;
    }

    private static double firstDouble(JsonObject object, double fallback, String... keys) {
        for (String key : keys) {
            try {
                JsonElement value = object.get(key);
                if (value != null && !value.isJsonNull()) return value.getAsDouble();
            } catch (Exception ignored) {
            }
        }
        return fallback;
    }

    private static boolean isMoreInformative(PhotoMeta candidate, PhotoMeta current) {
        if (current == null) return true;
        return informationScore(candidate) > informationScore(current);
    }

    private static int informationScore(PhotoMeta meta) {
        if (meta == null) return 0;
        int score = 0;
        if (!isBlank(meta.missionId)) score += 2;
        if (meta.mediaIndex >= 0) score += 1;
        if (meta.localWaypointIndex >= 0) score += 1;
        if (meta.globalWaypointIndex >= 0) score += 1;
        if (!Double.isNaN(meta.latitude)) score += 2;
        if (!Double.isNaN(meta.longitude)) score += 2;
        if (!Double.isNaN(meta.altitude)) score += 1;
        if (meta.captureTimestampMs > 0) score += 1;
        if (!isBlank(meta.associationStatus)) score += 1;
        if (!isBlank(meta.gpsSource)) score += 1;
        return score;
    }

    private static void sortEntries(List<PhotoEntry> entries) {
        Collections.sort(entries, new Comparator<PhotoEntry>() {
            @Override
            public int compare(PhotoEntry a, PhotoEntry b) {
                return Long.compare(b.sortTimestamp(), a.sortTimestamp());
            }
        });
    }

    private static String metadataKey(PhotoMeta meta) {
        if (meta == null) return "";
        return normalize(meta.photoName) + "#" + meta.mediaIndex + "#" + normalize(meta.missionId);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
