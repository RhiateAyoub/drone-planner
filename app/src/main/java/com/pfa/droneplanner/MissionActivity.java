package com.pfa.droneplanner;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.gms.maps.model.LatLng;
import com.pfa.droneplanner.utils.GridMissionGenerator;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

import dji.common.error.DJIError;
import dji.common.mission.waypoint.Waypoint;
import dji.common.mission.waypoint.WaypointMission;
import dji.common.mission.waypoint.WaypointMissionDownloadEvent;
import dji.common.mission.waypoint.WaypointMissionExecutionEvent;
import dji.common.mission.waypoint.WaypointMissionFinishedAction;
import dji.common.mission.waypoint.WaypointMissionFlightPathMode;
import dji.common.mission.waypoint.WaypointMissionHeadingMode;
import dji.common.mission.waypoint.WaypointMissionUploadEvent;
import dji.sdk.mission.waypoint.WaypointMissionOperator;
import dji.sdk.mission.waypoint.WaypointMissionOperatorListener;
import dji.sdk.sdkmanager.DJISDKManager;

public class MissionActivity extends AppCompatActivity {

    private TextView tvLogs;
    private TextView tvStatus;
    private ScrollView scrollView;
    private Button btnUpload;
    private Button btnStop;

    private List<Waypoint> waypoints;
    private int totalWaypoints = 0;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mission);

        tvLogs    = findViewById(R.id.tv_logs);
        tvStatus  = findViewById(R.id.tv_status);
        scrollView = findViewById(R.id.scroll_logs);
        btnUpload = findViewById(R.id.btn_upload_start);
        btnStop   = findViewById(R.id.btn_stop);

        waypoints = MissionDataHolder.getInstance().getWaypoints();
        totalWaypoints = waypoints.size();

        tvStatus.setText("Prêt — " + totalWaypoints + " waypoints chargés");
        log("Mission chargée : " + totalWaypoints + " waypoints");
        log("Altitude : 80m | Vitesse : 8 m/s | Overlap : 80% / 70%");
        log("──────────────────────────────");

        btnUpload.setOnClickListener(v -> uploadAndStart());
        btnStop.setOnClickListener(v -> stopMission());

        // Enregistrer le listener de progression
        getOperator().addListener(missionListener);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        getOperator().removeListener(missionListener);
    }

    // ─── Opérateur DJI ───────────────────────────────────────────────────────

    private WaypointMissionOperator getOperator() {
        return DJISDKManager.getInstance()
                .getMissionControl()
                .getWaypointMissionOperator();
    }

    // ─── Upload + démarrage ──────────────────────────────────────────────────

    private void uploadAndStart() {
        if (waypoints == null || waypoints.isEmpty()) {
            Toast.makeText(this, "Aucun waypoint chargé", Toast.LENGTH_SHORT).show();
            return;
        }

        btnUpload.setEnabled(false);
        log("Construction de la mission...");

        WaypointMission mission = new WaypointMission.Builder()
                .waypointList(waypoints)
                .waypointCount(waypoints.size())
                .autoFlightSpeed(8f)
                .maxFlightSpeed(12f)
                .setExitMissionOnRCSignalLostEnabled(false)
                .finishedAction(WaypointMissionFinishedAction.GO_HOME)
                .headingMode(WaypointMissionHeadingMode.AUTO)
                .flightPathMode(WaypointMissionFlightPathMode.NORMAL)
                .build();

        // Validation locale
        DJIError validationError = getOperator().loadMission(mission);
        if (validationError != null) {
            log("✗ Validation échouée : " + validationError.getDescription());
            btnUpload.setEnabled(true);
            return;
        }
        log("✓ Mission validée localement");
        tvStatus.setText("Upload en cours...");

        // Upload vers le drone / simulateur
        getOperator().uploadMission(uploadError -> {
            if (uploadError == null) {
                log("✓ Mission uploadée avec succès");
                log("Démarrage de la mission...");
                mainHandler.post(() -> tvStatus.setText("Mission uploadée — démarrage..."));

                getOperator().startMission(startError -> {
                    if (startError == null) {
                        log("✓ Mission démarrée !");
                        mainHandler.post(() -> {
                            tvStatus.setText("Mission en cours...");
                            btnStop.setEnabled(true);
                        });
                    } else {
                        log("✗ Démarrage échoué : " + startError.getDescription());
                        mainHandler.post(() -> {
                            tvStatus.setText("Erreur démarrage");
                            btnUpload.setEnabled(true);
                        });
                    }
                });
            } else {
                log("✗ Upload échoué : " + uploadError.getDescription());
                mainHandler.post(() -> {
                    tvStatus.setText("Erreur upload");
                    btnUpload.setEnabled(true);
                });
            }
        });
    }

    // ─── Arrêt mission ───────────────────────────────────────────────────────

    private void stopMission() {
        getOperator().stopMission(error -> {
            if (error == null) {
                log("⏹ Mission arrêtée manuellement");
                mainHandler.post(() -> {
                    tvStatus.setText("Mission arrêtée");
                    btnStop.setEnabled(false);
                    btnUpload.setEnabled(true);
                });
            } else {
                log("✗ Impossible d'arrêter : " + error.getDescription());
            }
        });
    }

    // ─── Listener progression mission ────────────────────────────────────────

    private final WaypointMissionOperatorListener missionListener =
            new WaypointMissionOperatorListener() {

                @Override
                public void onDownloadUpdate(WaypointMissionDownloadEvent event) {
                    // Non utilisé ici
                }

                @Override
                public void onUploadUpdate(WaypointMissionUploadEvent event) {
                    if (event.getProgress() != null) {
                        int sent = event.getProgress().uploadedWaypointIndex + 1;
                        log("Upload WP " + sent + "/" + totalWaypoints);
                    }
                }

                @Override
                public void onExecutionStart() {
                    log("▶ Exécution démarrée");
                }

                @Override
                public void onExecutionUpdate(WaypointMissionExecutionEvent event) {
                    if (event.getProgress() != null) {
                        int current = event.getProgress().targetWaypointIndex;
                        boolean isReached = event.getProgress().isWaypointReached;
                        if (isReached) {
                            log("📍 Waypoint " + current + "/" + (totalWaypoints - 1) + " atteint");
                            mainHandler.post(() ->
                                    tvStatus.setText("WP " + current + "/" + (totalWaypoints - 1)));
                        }
                    }
                }

                @Override
                public void onExecutionFinish(DJIError error) {
                    if (error == null) {
                        log("✅ Mission terminée avec succès !");
                        log(exportGeoJSON());
                    } else {
                        log("✗ Mission terminée avec erreur : " + error.getDescription());
                    }
                    mainHandler.post(() -> {
                        tvStatus.setText(error == null ? "Mission terminée ✅" : "Erreur mission");
                        btnStop.setEnabled(false);
                        btnUpload.setEnabled(true);
                    });
                }
            };

    // ─── Export GeoJSON ──────────────────────────────────────────────────────

    private String exportGeoJSON() {
        try {
            JSONArray features = new JSONArray();
            for (int i = 0; i < waypoints.size(); i++) {
                Waypoint wp = waypoints.get(i);
                JSONObject geometry = new JSONObject();
                geometry.put("type", "Point");
                JSONArray coords = new JSONArray();
                coords.put(wp.coordinate.getLongitude());
                coords.put(wp.coordinate.getLatitude());
                geometry.put("coordinates", coords);

                JSONObject properties = new JSONObject();
                properties.put("index", i);
                properties.put("altitude", wp.altitude);

                JSONObject feature = new JSONObject();
                feature.put("type", "Feature");
                feature.put("geometry", geometry);
                feature.put("properties", properties);
                features.put(feature);
            }
            JSONObject fc = new JSONObject();
            fc.put("type", "FeatureCollection");
            fc.put("features", features);
            return "── GeoJSON export ──\n" + fc.toString(2);
        } catch (JSONException e) {
            return "Erreur export GeoJSON : " + e.getMessage();
        }
    }

    // ─── Utilitaire log ──────────────────────────────────────────────────────

    private void log(String message) {
        mainHandler.post(() -> {
            tvLogs.append(message + "\n");
            scrollView.post(() -> scrollView.fullScroll(ScrollView.FOCUS_DOWN));
        });
    }
}