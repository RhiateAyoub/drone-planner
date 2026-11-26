package com.pfa.droneplanner.utils;

import android.content.Context;
import android.util.AtomicFile;

import com.google.android.gms.maps.model.LatLng;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Persistance d'une session DronePlanner.
 *
 * Version 3 : la progression est associée aux blocs TECHNIQUES DJI stables
 * (99 WP max) et non plus à un ancien découpage énergétique.
 *
 * Les anciens fichiers restent lisibles pour la géométrie/paramètres, mais
 * MissionActivity ne restaure pas leur progression de vol afin d'éviter de
 * faire correspondre un ancien checkpoint à de mauvaises bornes waypoint.
 */
public final class MissionSessionStore {

    private static final String SESSIONS_DIR = "sessions";
    private static final String FILE_EXTENSION = ".json";
    private static final int CURRENT_SCHEMA_VERSION = 4;

    public static final int STATE_PENDING = 0;
    public static final int STATE_DONE = 1;
    public static final int STATE_SUSPENDED = 2;

    public static final class Session {
        public int schemaVersion = CURRENT_SCHEMA_VERSION;

        public String name;
        public long savedAtMillis;
        public List<LatLng> polygon = new ArrayList<>();
        public String flightMode;
        public float altitudeM;
        public float speedMs;
        public String photoFolderName = "";
        public int expectedWaypointCount;
        public int[] missionStates = new int[0];

        // Recovery / reprise
        public boolean recoveryPending = false;
        public int interruptedMissionIndex = -1;
        public int interruptedSegmentStartGlobalIndex = -1;
        public int interruptedSegmentEndGlobalIndex = -1;
        public int lastReachedGlobalWaypointIndex = -1;
        public int resumeFromGlobalWaypointIndex = -1;
        public String interruptionReason = MissionRecoveryManager.InterruptionReason.NONE.name();
        public long interruptionTimestamp = 0L;

        public int countDone() {
            int count = 0;
            for (int state : missionStates) {
                if (state == STATE_DONE) count++;
            }
            return count;
        }

        public boolean isFullyDone() {
            return missionStates.length > 0 && countDone() == missionStates.length;
        }

        public void clearRecovery() {
            recoveryPending = false;
            interruptedMissionIndex = -1;
            interruptedSegmentStartGlobalIndex = -1;
            interruptedSegmentEndGlobalIndex = -1;
            lastReachedGlobalWaypointIndex = -1;
            resumeFromGlobalWaypointIndex = -1;
            interruptionReason = MissionRecoveryManager.InterruptionReason.NONE.name();
            interruptionTimestamp = 0L;
        }
    }

    private MissionSessionStore() {
    }

    private static File sessionsDir(Context context) {
        File dir = new File(context.getFilesDir(), SESSIONS_DIR);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    private static String sanitizeFileName(String name) {
        String safe = name == null ? "session" : name.trim();
        String cleaned = safe.replaceAll("[^a-zA-Z0-9_\\-\\u00C0-\\u017F ]", "_");
        return cleaned.isEmpty() ? "session" : cleaned;
    }

    private static File fileFor(Context context, String name) {
        return new File(
                sessionsDir(context),
                sanitizeFileName(name) + FILE_EXTENSION
        );
    }

    /**
     * Écriture sérialisée + atomique : évite qu'un ancien checkpoint écrase
     * un checkpoint plus récent si plusieurs sauvegardes sont demandées.
     */
    public static synchronized boolean save(Context context, Session session) {
        if (context == null || session == null || session.name == null) {
            return false;
        }

        AtomicFile atomicFile = new AtomicFile(fileFor(context, session.name));
        FileOutputStream output = null;

        try {
            JSONObject root = new JSONObject();
            root.put("schemaVersion", CURRENT_SCHEMA_VERSION);
            root.put("name", session.name);
            root.put("savedAtMillis", session.savedAtMillis);
            root.put("flightMode", session.flightMode);
            root.put("altitudeM", session.altitudeM);
            root.put("speedMs", session.speedMs);
            root.put("photoFolderName", session.photoFolderName == null ? "" : session.photoFolderName);
            root.put("expectedWaypointCount", session.expectedWaypointCount);

            JSONArray polygonArray = new JSONArray();
            for (LatLng point : session.polygon) {
                JSONObject item = new JSONObject();
                item.put("lat", point.latitude);
                item.put("lng", point.longitude);
                polygonArray.put(item);
            }
            root.put("polygon", polygonArray);

            JSONArray statesArray = new JSONArray();
            for (int state : session.missionStates) {
                statesArray.put(state);
            }
            root.put("missionStates", statesArray);

            root.put("recoveryPending", session.recoveryPending);
            root.put("interruptedMissionIndex", session.interruptedMissionIndex);
            root.put("interruptedSegmentStartGlobalIndex", session.interruptedSegmentStartGlobalIndex);
            root.put("interruptedSegmentEndGlobalIndex", session.interruptedSegmentEndGlobalIndex);
            root.put("lastReachedGlobalWaypointIndex", session.lastReachedGlobalWaypointIndex);
            root.put("resumeFromGlobalWaypointIndex", session.resumeFromGlobalWaypointIndex);
            root.put("interruptionReason", session.interruptionReason);
            root.put("interruptionTimestamp", session.interruptionTimestamp);

            byte[] bytes = root.toString(2).getBytes(StandardCharsets.UTF_8);
            output = atomicFile.startWrite();
            output.write(bytes);
            output.flush();
            atomicFile.finishWrite(output);
            return true;

        } catch (JSONException | IOException e) {
            if (output != null) {
                atomicFile.failWrite(output);
            }
            return false;
        }
    }

    /** Charge une session. Retourne null si absente ou corrompue. */
    public static Session load(Context context, String name) {
        File file = fileFor(context, name);
        if (!file.exists()) return null;

        AtomicFile atomicFile = new AtomicFile(file);

        try (FileInputStream input = atomicFile.openRead();
             InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {

            StringBuilder builder = new StringBuilder();
            char[] buffer = new char[4096];
            int read;
            while ((read = reader.read(buffer)) != -1) {
                builder.append(buffer, 0, read);
            }

            JSONObject root = new JSONObject(builder.toString());
            Session session = new Session();

            session.schemaVersion = root.optInt("schemaVersion", 1);
            session.name = root.optString("name", name);
            session.savedAtMillis = root.optLong("savedAtMillis", 0L);
            session.flightMode = root.optString("flightMode", "TEST");
            session.altitudeM = (float) root.optDouble(
                    "altitudeM",
                    FlightSafetyConfig.TEST_DEFAULT_ALTITUDE_M
            );
            session.speedMs = (float) root.optDouble(
                    "speedMs",
                    FlightSafetyConfig.TEST_DEFAULT_SPEED_MS
            );
            session.photoFolderName = root.optString("photoFolderName", "");
            session.expectedWaypointCount = root.optInt("expectedWaypointCount", 0);

            JSONArray polygonArray = root.optJSONArray("polygon");
            if (polygonArray != null) {
                for (int i = 0; i < polygonArray.length(); i++) {
                    JSONObject point = polygonArray.getJSONObject(i);
                    session.polygon.add(new LatLng(
                            point.getDouble("lat"),
                            point.getDouble("lng")
                    ));
                }
            }

            JSONArray statesArray = root.optJSONArray("missionStates");
            if (statesArray != null) {
                session.missionStates = new int[statesArray.length()];
                for (int i = 0; i < statesArray.length(); i++) {
                    int state = statesArray.optInt(i, STATE_PENDING);
                    if (state != STATE_PENDING
                            && state != STATE_DONE
                            && state != STATE_SUSPENDED) {
                        state = STATE_PENDING;
                    }
                    session.missionStates[i] = state;
                }
            }

            // Champs v2 : valeurs sûres si le fichier vient d'une ancienne version.
            session.recoveryPending = root.optBoolean("recoveryPending", false);
            session.interruptedMissionIndex = root.optInt("interruptedMissionIndex", -1);
            session.interruptedSegmentStartGlobalIndex = root.optInt(
                    "interruptedSegmentStartGlobalIndex", -1
            );
            session.interruptedSegmentEndGlobalIndex = root.optInt(
                    "interruptedSegmentEndGlobalIndex", -1
            );
            session.lastReachedGlobalWaypointIndex = root.optInt(
                    "lastReachedGlobalWaypointIndex", -1
            );
            session.resumeFromGlobalWaypointIndex = root.optInt(
                    "resumeFromGlobalWaypointIndex", -1
            );
            session.interruptionReason = root.optString(
                    "interruptionReason",
                    MissionRecoveryManager.InterruptionReason.NONE.name()
            );
            session.interruptionTimestamp = root.optLong("interruptionTimestamp", 0L);

            if (!session.recoveryPending) {
                session.interruptedMissionIndex = -1;
                session.interruptedSegmentStartGlobalIndex = -1;
                session.interruptedSegmentEndGlobalIndex = -1;
                session.resumeFromGlobalWaypointIndex = -1;
                session.interruptionReason = MissionRecoveryManager.InterruptionReason.NONE.name();
                session.interruptionTimestamp = 0L;
            }

            return session;

        } catch (JSONException | IOException e) {
            return null;
        }
    }

    /** Noms de sessions, de la plus récente à la plus ancienne. */
    public static List<String> listSessionNames(Context context) {
        File dir = sessionsDir(context);
        File[] files = dir.listFiles((d, name) -> name.endsWith(FILE_EXTENSION));
        if (files == null) return new ArrayList<>();

        Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());

        List<String> names = new ArrayList<>();
        for (File file : files) {
            String fileName = file.getName();
            names.add(fileName.substring(0, fileName.length() - FILE_EXTENSION.length()));
        }
        return names;
    }

    public static boolean delete(Context context, String name) {
        File file = fileFor(context, name);
        return !file.exists() || file.delete();
    }

    public static boolean exists(Context context, String name) {
        return fileFor(context, name).exists();
    }
}