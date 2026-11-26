package com.pfa.droneplanner.utils;

import android.content.Context;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Stockage JSON dédié aux relations Photo <-> GPS <-> waypoint.
 *
 * Séparé volontairement de MissionSessionStore pour ne pas grossir les fichiers
 * de checkpoint mission lorsque des centaines de photos sont prises.
 */
public final class PhotoGeoStore {

    private static final int SCHEMA_VERSION = 1;
    private static final String DIR_NAME = "photo_geo";
    private static final String SUFFIX = "_photos.json";

    private PhotoGeoStore() {
    }

    public static synchronized List<PhotoGeoMetadata> load(
            Context context,
            String missionId
    ) {
        List<PhotoGeoMetadata> result = new ArrayList<>();
        AtomicFile atomicFile = atomicFileFor(context, missionId);
        File base = atomicFile.getBaseFile();
        if (!base.exists()) {
            return result;
        }

        try (FileInputStream in = atomicFile.openRead()) {
            byte[] bytes = readAll(in);
            JSONObject root = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            JSONArray arr = root.optJSONArray("photos");
            if (arr == null) {
                return result;
            }
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item != null) {
                    result.add(PhotoGeoMetadata.fromJson(item));
                }
            }
        } catch (Exception ignored) {
            // Fichier absent/corrompu : ne jamais faire planter une mission.
        }
        return result;
    }

    public static synchronized boolean upsert(
            Context context,
            String missionId,
            PhotoGeoMetadata metadata
    ) {
        List<PhotoGeoMetadata> all = load(context, missionId);
        boolean replaced = false;
        for (int i = 0; i < all.size(); i++) {
            PhotoGeoMetadata existing = all.get(i);
            if (sameRecord(existing, metadata)) {
                all.set(i, metadata);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            all.add(metadata);
        }
        return saveAll(context, missionId, all);
    }

    public static synchronized boolean saveAll(
            Context context,
            String missionId,
            List<PhotoGeoMetadata> items
    ) {
        AtomicFile atomicFile = atomicFileFor(context, missionId);
        FileOutputStream out = null;
        try {
            JSONObject root = new JSONObject();
            root.put("schemaVersion", SCHEMA_VERSION);
            root.put("missionId", missionId == null ? "" : missionId);
            root.put("savedAtMillis", System.currentTimeMillis());

            JSONArray arr = new JSONArray();
            if (items != null) {
                for (PhotoGeoMetadata item : items) {
                    if (item != null) {
                        arr.put(item.toJson());
                    }
                }
            }
            root.put("photos", arr);

            out = atomicFile.startWrite();
            out.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
            out.flush();
            atomicFile.finishWrite(out);
            return true;
        } catch (IOException | JSONException e) {
            if (out != null) {
                atomicFile.failWrite(out);
            }
            return false;
        }
    }

    public static synchronized PhotoGeoMetadata findByMediaIndex(
            Context context,
            String missionId,
            int mediaIndex
    ) {
        if (mediaIndex < 0) {
            return null;
        }
        for (PhotoGeoMetadata item : load(context, missionId)) {
            if (item.mediaIndex == mediaIndex) {
                return item;
            }
        }
        return null;
    }

    public static synchronized PhotoGeoMetadata findByPhotoName(
            Context context,
            String missionId,
            String photoName
    ) {
        if (photoName == null || photoName.trim().isEmpty()) {
            return null;
        }
        for (PhotoGeoMetadata item : load(context, missionId)) {
            if (photoName.equalsIgnoreCase(item.photoName)) {
                return item;
            }
        }
        return null;
    }

    public static File fileForDebug(Context context, String missionId) {
        return atomicFileFor(context, missionId).getBaseFile();
    }

    private static boolean sameRecord(PhotoGeoMetadata a, PhotoGeoMetadata b) {
        if (a == null || b == null) {
            return false;
        }
        if (a.captureId != null && b.captureId != null
                && !a.captureId.isEmpty() && a.captureId.equals(b.captureId)) {
            return true;
        }
        return a.mediaIndex >= 0 && b.mediaIndex >= 0 && a.mediaIndex == b.mediaIndex;
    }

    private static AtomicFile atomicFileFor(Context context, String missionId) {
        File dir = new File(context.getFilesDir(), DIR_NAME);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        String safe = sanitize(missionId);
        return new AtomicFile(new File(dir, safe + SUFFIX));
    }

    private static String sanitize(String value) {
        String raw = value == null ? "mission" : value.trim();
        String cleaned = raw.replaceAll("[^a-zA-Z0-9_\\-\\u00C0-\\u017F]", "_");
        return cleaned.isEmpty() ? "mission" : cleaned;
    }

    private static byte[] readAll(FileInputStream in) throws IOException {
        byte[] buffer = new byte[4096];
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }
}
