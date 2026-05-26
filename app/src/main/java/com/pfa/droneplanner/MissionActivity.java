package com.pfa.droneplanner;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.pfa.droneplanner.utils.GeoJsonParser;
import com.pfa.droneplanner.utils.GridMissionGenerator;

import com.google.android.gms.maps.model.LatLng;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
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
    private Button btnSimulate;

    // Toutes les missions segmentées
    private List<List<Waypoint>> allMissions = new ArrayList<>();
    private int currentMissionIndex = 0;
    private int totalWaypointsAll = 0;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private volatile boolean simulationStopped = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mission);

        tvLogs    = findViewById(R.id.tv_logs);
        tvStatus  = findViewById(R.id.tv_status);
        scrollView = findViewById(R.id.scroll_logs);
        btnUpload  = findViewById(R.id.btn_upload_start);
        btnStop    = findViewById(R.id.btn_stop);
        btnSimulate = findViewById(R.id.btn_simulate);

        // Récupérer TOUS les waypoints et segmenter en missions de 99
        List<Waypoint> allWaypoints = MissionDataHolder.getInstance().getWaypoints();
        allMissions = segmentMissions(allWaypoints, 99);
        totalWaypointsAll = allWaypoints.size();
        currentMissionIndex = 0;

        log("Zone Sidi Maafa — " + totalWaypointsAll + " waypoints totaux");
        log("Segmenté en " + allMissions.size() + " missions de 99 WP max");
        log("Altitude : 80m | Vitesse : 8 m/s | Overlap : 80% / 70%");
        log("──────────────────────────────");
        updateStatusHeader();

        btnUpload.setOnClickListener(v -> uploadAndStartCurrentMission());
        btnStop.setOnClickListener(v -> stopMission());
        btnSimulate.setOnClickListener(v -> startMockSimulation());
        btnStop.setEnabled(false);

        if (getOperator() != null) {
            getOperator().addListener(missionListener);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (getOperator() != null) {
            getOperator().removeListener(missionListener);
        }
    }

    // ─── Segmentation ────────────────────────────────────────────────────────

    private List<List<Waypoint>> segmentMissions(List<Waypoint> all, int chunkSize) {
        List<List<Waypoint>> segments = new ArrayList<>();
        for (int i = 0; i < all.size(); i += chunkSize) {
            int end = Math.min(i + chunkSize, all.size());
            segments.add(new ArrayList<>(all.subList(i, end)));
        }
        return segments;
    }

    private void updateStatusHeader() {
        String status = "Mission " + (currentMissionIndex + 1) +
                "/" + allMissions.size() +
                " — " + allMissions.get(currentMissionIndex).size() + " WP";
        tvStatus.setText(status);
    }

    // ─── Opérateur DJI ───────────────────────────────────────────────────────

    private WaypointMissionOperator getOperator() {
        try {
            return DJISDKManager.getInstance()
                    .getMissionControl()
                    .getWaypointMissionOperator();
        } catch (Exception e) {
            return null;
        }
    }

    // ─── Upload + démarrage mission courante ─────────────────────────────────

    private void uploadAndStartCurrentMission() {
        if (getOperator() == null) {
            log("✗ SDK DJI non initialisé — utilisez le mode simulation");
            return;
        }

        List<Waypoint> currentWaypoints = allMissions.get(currentMissionIndex);
        btnUpload.setEnabled(false);
        log("▶ Mission " + (currentMissionIndex + 1) + "/" + allMissions.size() +
                " — " + currentWaypoints.size() + " waypoints");
        log("Construction...");

        WaypointMission mission = new WaypointMission.Builder()
                .waypointList(currentWaypoints)
                .waypointCount(currentWaypoints.size())
                .autoFlightSpeed(8f)
                .maxFlightSpeed(12f)
                .setExitMissionOnRCSignalLostEnabled(false)
                .finishedAction(WaypointMissionFinishedAction.GO_HOME)
                .headingMode(WaypointMissionHeadingMode.AUTO)
                .flightPathMode(WaypointMissionFlightPathMode.NORMAL)
                .build();

        DJIError validationError = getOperator().loadMission(mission);
        if (validationError != null) {
            log("✗ Validation échouée : " + validationError.getDescription());
            btnUpload.setEnabled(true);
            return;
        }
        log("✓ Mission validée");

        getOperator().uploadMission(uploadError -> {
            if (uploadError == null) {
                log("✓ Uploadée — démarrage...");
                getOperator().startMission(startError -> {
                    if (startError == null) {
                        log("✓ Mission démarrée !");
                        mainHandler.post(() -> {
                            updateStatusHeader();
                            btnStop.setEnabled(true);
                        });
                    } else {
                        log("✗ Démarrage échoué : " + startError.getDescription());
                        mainHandler.post(() -> btnUpload.setEnabled(true));
                    }
                });
            } else {
                log("✗ Upload échoué : " + uploadError.getDescription());
                mainHandler.post(() -> btnUpload.setEnabled(true));
            }
        });
    }

    // ─── Passage à la mission suivante ───────────────────────────────────────

    private void goToNextMission() {
        currentMissionIndex++;
        if (currentMissionIndex < allMissions.size()) {
            log("──────────────────────────────");
            log("Prêt pour mission " + (currentMissionIndex + 1) +
                    "/" + allMissions.size());
            log("Ramenez le drone, rechargez si besoin, puis appuyez sur Upload.");
            mainHandler.post(() -> {
                updateStatusHeader();
                btnUpload.setEnabled(true);
                btnStop.setEnabled(false);
            });
        } else {
            log("──────────────────────────────");
            log("✅ Toutes les missions terminées !");
            log("Zone Sidi Maafa couverte intégralement.");
            log(exportGeoJSON());
            mainHandler.post(() -> {
                tvStatus.setText("Zone complète ✅");
                btnUpload.setEnabled(false);
                btnStop.setEnabled(false);
            });
        }
    }

    // ─── Arrêt ───────────────────────────────────────────────────────────────

    private void stopMission() {
        // Arrêt simulation
        if (!simulationStopped) {
            simulationStopped = true;
            log("⏹ Simulation arrêtée manuellement");
            mainHandler.post(() -> {
                tvStatus.setText("Simulation arrêtée");
                btnStop.setEnabled(false);
                btnSimulate.setEnabled(true);
                btnUpload.setEnabled(true);
            });
            return;
        }

        // Arrêt drone réel
        if (getOperator() == null) return;
        getOperator().stopMission(error -> {
            if (error == null) {
                log("⏹ Mission arrêtée");
                mainHandler.post(() -> {
                    tvStatus.setText("Arrêtée");
                    btnStop.setEnabled(false);
                    btnUpload.setEnabled(true);
                });
            } else {
                log("✗ Stop échoué : " + error.getDescription());
            }
        });
    }

    // ─── Simulation locale (sans drone) ──────────────────────────────────────

    private void startMockSimulation() {
        simulationStopped = false;
        btnSimulate.setEnabled(false);
        btnUpload.setEnabled(false);
        btnStop.setEnabled(true); // ← activer Stop dès le début
        simulateMission(0);
    }

    private void simulateMission(int missionIndex) {
        if (simulationStopped) return; // ← sortir si arrêté

        if (missionIndex >= allMissions.size()) {
            log("✅ Simulation complète — toutes les missions terminées !");
            log(exportGeoJSON());
            mainHandler.post(() -> {
                tvStatus.setText("Simulation complète ✅");
                btnSimulate.setEnabled(true);
                btnStop.setEnabled(false);
            });
            return;
        }

        List<Waypoint> current = allMissions.get(missionIndex);
        log("──────────────────────────────");
        log("⚡ Simulation mission " + (missionIndex + 1) + "/" + allMissions.size() +
                " — " + current.size() + " WP");
        mainHandler.post(() ->
                tvStatus.setText("Sim " + (missionIndex + 1) + "/" + allMissions.size()));

        final int[] wpIndex = {0};
        Runnable step = new Runnable() {
            @Override
            public void run() {
                if (simulationStopped) return; // ← vérifier à chaque WP

                if (wpIndex[0] >= current.size()) {
                    log("✓ Mission " + (missionIndex + 1) + " simulée");
                    mainHandler.postDelayed(
                            () -> simulateMission(missionIndex + 1), 1000);
                    return;
                }
                Waypoint wp = current.get(wpIndex[0]);
                log("📍 WP " + wpIndex[0] + "/" + (current.size() - 1) +
                        " — " + String.format("%.5f", wp.coordinate.getLatitude()) +
                        ", " + String.format("%.5f", wp.coordinate.getLongitude()));
                mainHandler.post(() ->
                        tvStatus.setText("M" + (missionIndex + 1) +
                                " WP " + wpIndex[0] + "/" + (current.size() - 1)));
                wpIndex[0]++;
                mainHandler.postDelayed(this, 120);
            }
        };
        mainHandler.postDelayed(step, 300);
    }

    // ─── Listener DJI ────────────────────────────────────────────────────────

    private final WaypointMissionOperatorListener missionListener =
            new WaypointMissionOperatorListener() {
                @Override
                public void onDownloadUpdate(WaypointMissionDownloadEvent event) {}

                @Override
                public void onUploadUpdate(WaypointMissionUploadEvent event) {
                    if (event.getProgress() != null) {
                        log("Upload WP " + (event.getProgress().uploadedWaypointIndex + 1));
                    }
                }

                @Override
                public void onExecutionStart() {
                    log("▶ Exécution démarrée");
                }

                @Override
                public void onExecutionUpdate(WaypointMissionExecutionEvent event) {
                    if (event.getProgress() != null && event.getProgress().isWaypointReached) {
                        int current = event.getProgress().targetWaypointIndex;
                        log("📍 WP " + current + " atteint");
                        mainHandler.post(() ->
                                tvStatus.setText("WP " + current + "/" +
                                        (allMissions.get(currentMissionIndex).size() - 1)));
                    }
                }

                @Override
                public void onExecutionFinish(DJIError error) {
                    if (error == null) {
                        log("✓ Mission " + (currentMissionIndex + 1) + " terminée");
                        goToNextMission();
                    } else {
                        log("✗ Erreur : " + error.getDescription());
                        mainHandler.post(() -> btnUpload.setEnabled(true));
                    }
                }
            };

    // ─── Export GeoJSON ──────────────────────────────────────────────────────

    private String exportGeoJSON() {
        try {
            JSONArray features = new JSONArray();
            int globalIndex = 0;
            for (int m = 0; m < allMissions.size(); m++) {
                for (Waypoint wp : allMissions.get(m)) {
                    JSONObject geometry = new JSONObject();
                    geometry.put("type", "Point");
                    JSONArray coords = new JSONArray();
                    coords.put(wp.coordinate.getLongitude());
                    coords.put(wp.coordinate.getLatitude());
                    geometry.put("coordinates", coords);

                    JSONObject props = new JSONObject();
                    props.put("index", globalIndex++);
                    props.put("mission", m + 1);
                    props.put("altitude", wp.altitude);

                    JSONObject feature = new JSONObject();
                    feature.put("type", "Feature");
                    feature.put("geometry", geometry);
                    feature.put("properties", props);
                    features.put(feature);
                }
            }
            JSONObject fc = new JSONObject();
            fc.put("type", "FeatureCollection");
            fc.put("features", features);
            return "── GeoJSON (" + globalIndex + " WP) ──\n" + fc.toString(2);
        } catch (JSONException e) {
            return "Erreur GeoJSON : " + e.getMessage();
        }
    }

    private void log(String message) {
        mainHandler.post(() -> {
            tvLogs.append(message + "\n");
            scrollView.post(() -> scrollView.fullScroll(ScrollView.FOCUS_DOWN));
        });
    }
}