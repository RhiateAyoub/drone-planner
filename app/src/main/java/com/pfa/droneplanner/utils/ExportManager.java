package com.pfa.droneplanner.utils;

import android.content.Context;
import android.os.Environment;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Exporte les logs de mission et les exports GeoJSON vers un dossier accessible
 * du téléphone (Android/data/<pkg>/files/DronePlanner_Export/), consultable
 * après coup via un explorateur de fichiers, sans qu'il faille copier/coller
 * manuellement depuis l'écran de logs de l'app.
 *
 * Choix volontaire : dossier spécifique à l'app via getExternalFilesDir(), pas
 * MediaStore. Ça ne demande AUCUNE permission supplémentaire (contrairement à
 * un vrai dossier "Documents" partagé, qui nécessiterait l'API MediaStore sur
 * Android 10+) et reste largement suffisant : le dossier est visible avec
 * n'importe quel explorateur de fichiers Android, ou via un câble USB/MTP
 * depuis un PC.
 */
public class ExportManager {

    private static final String EXPORT_DIR_NAME = "DronePlanner_Export";

    private ExportManager() {}

    private static File exportDir(Context context) {
        // getExternalFilesDir(null) -> .../Android/data/com.pfa.droneplanner/files/
        File base = context.getExternalFilesDir(null);
        if (base == null) {
            // Stockage externe indisponible (carte SD éjectée, etc.) : repli sur le stockage interne.
            base = context.getFilesDir();
        }
        File dir = new File(base, EXPORT_DIR_NAME);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    private static String timestamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.FRANCE).format(new Date());
    }

    /**
     * Exporte le texte des logs vers un fichier .txt horodaté.
     * @return le fichier créé, ou null en cas d'échec.
     */
    public static File exportLogs(Context context, String sessionName, String logsText) {
        return writeTextFile(context, sessionName, "logs", "txt", logsText);
    }

    /**
     * Exporte un GeoJSON déjà sérialisé en chaîne vers un fichier .geojson horodaté.
     * @return le fichier créé, ou null en cas d'échec.
     */
    public static File exportGeoJson(Context context, String sessionName, String geoJsonText) {
        return writeTextFile(context, sessionName, "waypoints", "geojson", geoJsonText);
    }

    private static File writeTextFile(Context context, String sessionName, String kind,
                                      String extension, String content) {
        try {
            String safeName = sessionName == null || sessionName.trim().isEmpty()
                    ? "session" : sessionName.trim().replaceAll("[^a-zA-Z0-9_\\-\\u00C0-\\u017F]", "_");
            String fileName = safeName + "_" + kind + "_" + timestamp() + "." + extension;
            File target = new File(exportDir(context), fileName);
            try (FileOutputStream fos = new FileOutputStream(target)) {
                fos.write(content.getBytes(StandardCharsets.UTF_8));
            }
            return target;
        } catch (IOException e) {
            return null;
        }
    }

    /** Chemin lisible du dossier d'export, à afficher à l'utilisateur après un export réussi. */
    public static String exportDirPath(Context context) {
        return exportDir(context).getAbsolutePath();
    }
}