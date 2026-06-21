package com.pfa.droneplanner.utils;

import android.content.Context;

import com.google.android.gms.maps.model.LatLng;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Persiste l'état complet d'une "session de mission" sur le disque du téléphone,
 * pour pouvoir reprendre une mission globale (groupe de missions segmentées)
 * après fermeture de l'app, crash, ou changement de batterie/jour.
 *
 * Une session contient tout ce qu'il faut pour retracer la zone et reprendre
 * exactement où on en était :
 *  - le polygone dessiné à la main (sommets LatLng)
 *  - les paramètres de vol (mode TEST/PRODUCTION, altitude, vitesse)
 *  - le nombre de waypoints attendu (vérification de cohérence au rechargement)
 *  - l'état de chaque mission segmentée (PENDING / DONE)
 *
 * Les waypoints eux-mêmes ne sont PAS sérialisés : ils sont régénérés à partir
 * du polygone + altitude + overlap/sidelap via GridMissionGenerator, qui est
 * déterministe. C'est plus robuste (indépendant de la version du SDK DJI) et
 * plus léger que de sérialiser des centaines/milliers de Waypoint individuels.
 *
 * Stockage : un fichier JSON par session, dans le dossier privé de l'app
 * (/data/data/<pkg>/files/sessions/), survit aux redémarrages et n'est pas
 * visible par les autres apps.
 */
public class MissionSessionStore {

    private static final String SESSIONS_DIR = "sessions";
    private static final String FILE_EXTENSION = ".json";

    public static final int STATE_PENDING = 0;
    public static final int STATE_DONE = 1;

    /** Représente une session de mission complète, prête à être sauvegardée ou rechargée. */
    public static class Session {
        public String name;
        public long savedAtMillis;
        public List<LatLng> polygon = new ArrayList<>();
        public String flightMode; // FlightSafetyConfig.FlightMode.name()
        public float altitudeM;
        public float speedMs;
        public int expectedWaypointCount;
        public int[] missionStates = new int[0]; // un par mission segmentée (99 WP max chacune)

        public int countDone() {
            int c = 0;
            for (int s : missionStates) if (s == STATE_DONE) c++;
            return c;
        }

        public boolean isFullyDone() {
            return missionStates.length > 0 && countDone() == missionStates.length;
        }
    }

    private MissionSessionStore() {}

    private static File sessionsDir(Context context) {
        File dir = new File(context.getFilesDir(), SESSIONS_DIR);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    /** Nettoie un nom de session pour en faire un nom de fichier valide. */
    private static String sanitizeFileName(String name) {
        String cleaned = name.trim().replaceAll("[^a-zA-Z0-9_\\-\\u00C0-\\u017F ]", "_");
        return cleaned.isEmpty() ? "session" : cleaned;
    }

    private static File fileFor(Context context, String name) {
        return new File(sessionsDir(context), sanitizeFileName(name) + FILE_EXTENSION);
    }

    // ─── Sauvegarde ──────────────────────────────────────────────────────

    /**
     * Sauvegarde (ou écrase) une session sous le nom donné.
     * @return true si la sauvegarde a réussi
     */
    public static boolean save(Context context, Session session) {
        try {
            JSONObject root = new JSONObject();
            root.put("name", session.name);
            root.put("savedAtMillis", session.savedAtMillis);
            root.put("flightMode", session.flightMode);
            root.put("altitudeM", session.altitudeM);
            root.put("speedMs", session.speedMs);
            root.put("expectedWaypointCount", session.expectedWaypointCount);

            JSONArray polyArr = new JSONArray();
            for (LatLng p : session.polygon) {
                JSONObject pt = new JSONObject();
                pt.put("lat", p.latitude);
                pt.put("lng", p.longitude);
                polyArr.put(pt);
            }
            root.put("polygon", polyArr);

            JSONArray statesArr = new JSONArray();
            for (int s : session.missionStates) {
                statesArr.put(s);
            }
            root.put("missionStates", statesArr);

            File target = fileFor(context, session.name);
            try (FileOutputStream fos = new FileOutputStream(target)) {
                fos.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            return true;
        } catch (JSONException | IOException e) {
            return false;
        }
    }

    // ─── Chargement ──────────────────────────────────────────────────────

    /** Charge une session par son nom. Retourne null si absente ou corrompue. */
    public static Session load(Context context, String name) {
        File f = fileFor(context, name);
        if (!f.exists()) return null;

        try {
            StringBuilder sb = new StringBuilder();
            try (FileReader reader = new FileReader(f)) {
                char[] buffer = new char[4096];
                int read;
                while ((read = reader.read(buffer)) != -1) {
                    sb.append(buffer, 0, read);
                }
            }
            JSONObject root = new JSONObject(sb.toString());

            Session s = new Session();
            s.name = root.optString("name", name);
            s.savedAtMillis = root.optLong("savedAtMillis", 0L);
            s.flightMode = root.optString("flightMode", "TEST");
            s.altitudeM = (float) root.optDouble("altitudeM", FlightSafetyConfig.TEST_DEFAULT_ALTITUDE_M);
            s.speedMs = (float) root.optDouble("speedMs", FlightSafetyConfig.TEST_DEFAULT_SPEED_MS);
            s.expectedWaypointCount = root.optInt("expectedWaypointCount", 0);

            JSONArray polyArr = root.optJSONArray("polygon");
            if (polyArr != null) {
                for (int i = 0; i < polyArr.length(); i++) {
                    JSONObject pt = polyArr.getJSONObject(i);
                    s.polygon.add(new LatLng(pt.getDouble("lat"), pt.getDouble("lng")));
                }
            }

            JSONArray statesArr = root.optJSONArray("missionStates");
            if (statesArr != null) {
                s.missionStates = new int[statesArr.length()];
                for (int i = 0; i < statesArr.length(); i++) {
                    s.missionStates[i] = statesArr.getInt(i);
                }
            }

            return s;
        } catch (JSONException | IOException e) {
            return null; // fichier corrompu : on traite comme absent plutôt que de planter
        }
    }

    // ─── Liste / suppression ─────────────────────────────────────────────

    /** Liste les noms de sessions sauvegardées, triées de la plus récente à la plus ancienne. */
    public static List<String> listSessionNames(Context context) {
        File dir = sessionsDir(context);
        File[] files = dir.listFiles((d, fname) -> fname.endsWith(FILE_EXTENSION));
        if (files == null) return new ArrayList<>();

        Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());

        List<String> names = new ArrayList<>();
        for (File f : files) {
            String fname = f.getName();
            names.add(fname.substring(0, fname.length() - FILE_EXTENSION.length()));
        }
        return names;
    }

    public static boolean delete(Context context, String name) {
        File f = fileFor(context, name);
        return !f.exists() || f.delete();
    }

    public static boolean exists(Context context, String name) {
        return fileFor(context, name).exists();
    }
}