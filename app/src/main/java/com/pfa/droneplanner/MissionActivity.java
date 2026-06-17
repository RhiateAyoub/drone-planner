package com.pfa.droneplanner;

import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.pfa.droneplanner.utils.FlightSafetyConfig;
import com.pfa.droneplanner.utils.FlightTelemetryMonitor;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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
import dji.sdk.products.Aircraft;
import dji.sdk.sdkmanager.DJISDKManager;

public class MissionActivity extends AppCompatActivity {

    private TextView tvLogs;
    private TextView tvStatus;
    private ScrollView scrollView;
    private Button btnUpload;
    private Button btnStop;
    private Button btnSimulate;
    private Button btnRth;

    // Panel télémétrie
    private TextView tvTelemAltitude, tvTelemSpeed, tvTelemBattery, tvTelemGps,
            tvTelemFlightMode, tvTelemMotors, tvTelemAlert;

    // Toutes les missions segmentées
    private List<List<Waypoint>> allMissions = new ArrayList<>();
    private int currentMissionIndex = 0;
    private int totalWaypointsAll = 0;

    private float missionAltitudeM = FlightSafetyConfig.PROD_DEFAULT_ALTITUDE_M;
    private float missionSpeedMs = FlightSafetyConfig.PROD_DEFAULT_SPEED_MS;
    private FlightSafetyConfig.FlightMode flightMode = FlightSafetyConfig.FlightMode.PRODUCTION;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private volatile boolean simulationRunning = false;
    private volatile boolean missionStoppedByUser = false;

    private final FlightTelemetryMonitor telemetryMonitor = new FlightTelemetryMonitor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mission);

        tvLogs     = findViewById(R.id.tv_logs);
        tvStatus   = findViewById(R.id.tv_status);
        scrollView = findViewById(R.id.scroll_logs);
        btnUpload  = findViewById(R.id.btn_upload_start);
        btnStop    = findViewById(R.id.btn_stop);
        btnSimulate = findViewById(R.id.btn_simulate);
        btnRth     = findViewById(R.id.btn_rth);

        tvTelemAltitude   = findViewById(R.id.tv_telemetry_altitude);
        tvTelemSpeed      = findViewById(R.id.tv_telemetry_speed);
        tvTelemBattery    = findViewById(R.id.tv_telemetry_battery);
        tvTelemGps        = findViewById(R.id.tv_telemetry_gps);
        tvTelemFlightMode = findViewById(R.id.tv_telemetry_flightmode);
        tvTelemMotors     = findViewById(R.id.tv_telemetry_motors);
        tvTelemAlert      = findViewById(R.id.tv_telemetry_alert);

        // Récupérer les paramètres choisis dans MainActivity
        missionAltitudeM = getIntent().getFloatExtra("altitude_m", FlightSafetyConfig.PROD_DEFAULT_ALTITUDE_M);
        missionSpeedMs   = getIntent().getFloatExtra("speed_ms", FlightSafetyConfig.PROD_DEFAULT_SPEED_MS);
        String modeStr   = getIntent().getStringExtra("flight_mode");
        if (modeStr != null) {
            try {
                flightMode = FlightSafetyConfig.FlightMode.valueOf(modeStr);
            } catch (IllegalArgumentException ignored) {}
        }

        // Défense en profondeur : on revalide même ici, au cas où l'Intent aurait été altéré
        // ou les valeurs absentes (defaults dangereux jamais utilisés directement).
        FlightSafetyConfig.ValidationResult altCheck = FlightSafetyConfig.validateAltitude(missionAltitudeM);
        if (!altCheck.valid) {
            missionAltitudeM = FlightSafetyConfig.clampAltitude(missionAltitudeM);
        }
        FlightSafetyConfig.ValidationResult speedCheck = FlightSafetyConfig.validateSpeed(missionSpeedMs);
        if (!speedCheck.valid) {
            missionSpeedMs = FlightSafetyConfig.clampSpeed(missionSpeedMs);
        }

        // Récupérer TOUS les waypoints et segmenter en missions de 99
        List<Waypoint> allWaypoints = MissionDataHolder.getInstance().getWaypoints();
        allMissions = segmentMissions(allWaypoints, 99);
        totalWaypointsAll = allWaypoints.size();
        currentMissionIndex = 0;

        log("Zone — " + totalWaypointsAll + " waypoints totaux");
        log("Segmenté en " + allMissions.size() + " missions de 99 WP max");
        log("Mode : " + flightMode + " | Altitude : " + (int) missionAltitudeM +
                "m | Vitesse : " + missionSpeedMs + " m/s");
        if (flightMode == FlightSafetyConfig.FlightMode.TEST) {
            log("⚠ MODE TEST — vol de validation. Restez prêt à reprendre le contrôle manuel.");
        }
        log("──────────────────────────────");
        updateStatusHeader();

        btnUpload.setOnClickListener(v -> confirmBeforeUpload());
        btnStop.setOnClickListener(v -> stopMission());
        btnSimulate.setOnClickListener(v -> startMockSimulation());
        btnRth.setOnClickListener(v -> confirmAndTriggerRTH());
        btnStop.setEnabled(false);

        if (getOperator() != null) {
            getOperator().addListener(missionListener);
        }

        setupTelemetry();
    }

    @Override
    protected void onResume() {
        super.onResume();
        telemetryMonitor.attach();
        telemetryMonitor.attachBatteryCallback();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // On NE détache PAS pendant qu'une mission/simulation est en cours : on veut
        // continuer à recevoir les alertes batterie/RTH même si l'app passe en arrière-plan.
        if (!isMissionOrSimulationActive()) {
            telemetryMonitor.detach();
            telemetryMonitor.detachBatteryCallback();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (getOperator() != null) {
            getOperator().removeListener(missionListener);
        }
        telemetryMonitor.detach();
        telemetryMonitor.detachBatteryCallback();
        telemetryMonitor.removeListener(telemetryListener);
    }

    private boolean isMissionOrSimulationActive() {
        return simulationRunning || (btnStop.isEnabled());
    }

    // ─── Télémétrie temps réel ──────────────────────────────────────────────

    private final FlightTelemetryMonitor.TelemetryListener telemetryListener =
            new FlightTelemetryMonitor.TelemetryListener() {
                @Override
                public void onTelemetryUpdate(FlightTelemetryMonitor.TelemetrySnapshot snap) {
                    tvTelemAltitude.setText(String.format(Locale.FRANCE, "%.1f m", snap.altitudeM));
                    tvTelemSpeed.setText(String.format(Locale.FRANCE, "%.1f m/s", snap.horizontalSpeedMs));
                    tvTelemBattery.setText(snap.batteryPercent >= 0 ? snap.batteryPercent + " %" : "—");
                    tvTelemGps.setText(snap.gpsSatelliteCount >= 0 ? snap.gpsSatelliteCount + " sats" : "—");
                    tvTelemFlightMode.setText(snap.flightModeString);
                    tvTelemMotors.setText(snap.motorsOn ? (snap.isFlying ? "EN VOL" : "ARMÉS") : "ARRÊTÉS");

                    // Couleur batterie selon seuils
                    if (snap.batteryPercent >= 0) {
                        if (snap.batteryPercent <= FlightSafetyConfig.BATTERY_CRITICAL_PERCENT) {
                            tvTelemBattery.setTextColor(Color.parseColor("#FF5252"));
                        } else if (snap.batteryPercent <= FlightSafetyConfig.BATTERY_AUTO_RTH_PERCENT) {
                            tvTelemBattery.setTextColor(Color.parseColor("#FFC107"));
                        } else {
                            tvTelemBattery.setTextColor(Color.WHITE);
                        }
                    }

                    // Alerte GPS faible
                    if (snap.gpsSignalWeak) {
                        tvTelemAlert.setVisibility(android.view.View.VISIBLE);
                        tvTelemAlert.setText("⚠ Signal GPS faible (" + snap.gpsSatelliteCount +
                                " satellites) — précision de vol réduite");
                    } else if (snap.isGoingHome) {
                        tvTelemAlert.setVisibility(android.view.View.VISIBLE);
                        tvTelemAlert.setText("🏠 RTH en cours — le drone retourne au point de décollage");
                    } else {
                        tvTelemAlert.setVisibility(android.view.View.GONE);
                    }
                }

                @Override
                public void onAutoRTHTriggered(String reason) {
                    log("🚨 " + reason);
                    tvTelemAlert.setVisibility(android.view.View.VISIBLE);
                    tvTelemAlert.setText("🚨 " + reason);
                    Toast.makeText(MissionActivity.this, reason, Toast.LENGTH_LONG).show();
                }

                @Override
                public void onLowBatteryWarning(int percent) {
                    log("⚠ Batterie faible (" + percent + "%) — pensez à planifier un RTH bientôt");
                    Toast.makeText(MissionActivity.this,
                            "⚠ Batterie faible (" + percent + "%)", Toast.LENGTH_LONG).show();
                }
            };

    private void setupTelemetry() {
        telemetryMonitor.addListener(telemetryListener);
        telemetryMonitor.resetFailsafeFlags();
    }

    // ─── Segmentation ────────────────────────────────────────────────────────

    private List<List<Waypoint>> segmentMissions(List<Waypoint> all, int chunkSize) {
        List<List<Waypoint>> segments = new ArrayList<>();
        for (int i = 0; i < all.size(); i += chunkSize) {
            int end = Math.min(i + chunkSize, all.size());
            segments.add(new ArrayList<>(all.subList(i, end)));
        }
        if (segments.isEmpty()) {
            segments.add(new ArrayList<>()); // évite IndexOutOfBounds si liste vide
        }
        return segments;
    }

    private void updateStatusHeader() {
        if (allMissions.isEmpty() || allMissions.get(currentMissionIndex).isEmpty()) {
            tvStatus.setText("Aucun waypoint à exécuter");
            return;
        }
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

    // ─── Confirmation avant upload/démarrage (sécurité vol réel) ──────────────

    private void confirmBeforeUpload() {
        if (allMissions.isEmpty() || allMissions.get(currentMissionIndex).isEmpty()) {
            Toast.makeText(this, "Aucun waypoint à uploader", Toast.LENGTH_SHORT).show();
            return;
        }

        List<Waypoint> currentWaypoints = allMissions.get(currentMissionIndex);
        String modeLabel = flightMode == FlightSafetyConfig.FlightMode.TEST ? "TEST (sûr)" : "PRODUCTION";

        StringBuilder msg = new StringBuilder();
        msg.append("Mode : ").append(modeLabel).append("\n")
                .append("Mission ").append(currentMissionIndex + 1).append("/").append(allMissions.size()).append("\n")
                .append("Altitude : ").append((int) missionAltitudeM).append(" m\n")
                .append("Vitesse : ").append(missionSpeedMs).append(" m/s\n")
                .append("Waypoints : ").append(currentWaypoints.size()).append("\n\n")
                .append("Vérifiez que :\n")
                .append("• La zone de vol est dégagée (personnes, obstacles)\n")
                .append("• La télécommande est en main, switch prêt pour reprise manuelle\n")
                .append("• La batterie est suffisante pour l'aller-retour\n")
                .append("• Le RTH (bouton rouge) reste disponible à tout moment");

        new AlertDialog.Builder(this)
                .setTitle("⚠ Confirmation de vol")
                .setMessage(msg.toString())
                .setPositiveButton("Confirmer et décoller", (d, w) -> uploadAndStartCurrentMission())
                .setNegativeButton("Annuler", null)
                .show();
    }

    // ─── Upload + démarrage mission courante ─────────────────────────────────

    private void uploadAndStartCurrentMission() {
        if (getOperator() == null) {
            log("✗ SDK DJI non initialisé — utilisez le mode simulation");
            Toast.makeText(this, "Aucun drone connecté. Utilisez la simulation.", Toast.LENGTH_LONG).show();
            return;
        }

        List<Waypoint> currentWaypoints = allMissions.get(currentMissionIndex);
        missionStoppedByUser = false;
        telemetryMonitor.resetFailsafeFlags();
        btnUpload.setEnabled(false);
        log("▶ Mission " + (currentMissionIndex + 1) + "/" + allMissions.size() +
                " — " + currentWaypoints.size() + " waypoints");
        log("Construction...");

        // maxFlightSpeed doit toujours être >= autoFlightSpeed, sans quoi le SDK rejette la mission.
        float autoSpeed = missionSpeedMs;
        float maxSpeed = Math.max(autoSpeed, Math.min(FlightSafetyConfig.MAX_SPEED_MS, autoSpeed + 4f));

        WaypointMission mission = new WaypointMission.Builder()
                .waypointList(currentWaypoints)
                .waypointCount(currentWaypoints.size())
                .autoFlightSpeed(autoSpeed)
                .maxFlightSpeed(maxSpeed)
                // CRITIQUE sécurité : si le signal RC est perdu, on permet au SDK
                // d'appliquer son comportement de secours standard plutôt que de
                // forcer la poursuite aveugle de la mission.
                .setExitMissionOnRCSignalLostEnabled(true)
                .finishedAction(WaypointMissionFinishedAction.GO_HOME)
                .headingMode(WaypointMissionHeadingMode.AUTO)
                .flightPathMode(WaypointMissionFlightPathMode.NORMAL)
                .build();

        DJIError validationError = getOperator().loadMission(mission);
        if (validationError != null) {
            log("✗ Validation échouée : " + validationError.getDescription());
            mainHandler.post(() -> btnUpload.setEnabled(true));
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
            log(exportGeoJSON());
            mainHandler.post(() -> {
                tvStatus.setText("Zone complète ✅");
                btnUpload.setEnabled(false);
                btnStop.setEnabled(false);
            });
        }
    }

    // ─── Arrêt (hover sur place — n'est PAS un RTH) ───────────────────────────

    private void stopMission() {
        missionStoppedByUser = true;

        // Arrêt simulation
        if (simulationRunning) {
            simulationRunning = false;
            log("⏹ Simulation arrêtée manuellement");
            mainHandler.post(() -> {
                tvStatus.setText("Simulation arrêtée");
                btnStop.setEnabled(false);
                btnSimulate.setEnabled(true);
                btnUpload.setEnabled(true);
            });
            return;
        }

        // Arrêt drone réel : la mission s'arrête, le drone reste en hover sur place.
        // Ce n'est pas un retour base — l'utilisateur doit ensuite décider (RTH, manuel, etc.)
        if (getOperator() == null) return;
        getOperator().stopMission(error -> {
            if (error == null) {
                log("⏹ Mission arrêtée — le drone est en vol stationnaire (hover)");
                log("➜ Reprenez le contrôle manuel via la RC, ou utilisez le RTH si besoin");
                mainHandler.post(() -> {
                    tvStatus.setText("Arrêtée — hover");
                    btnStop.setEnabled(false);
                    btnUpload.setEnabled(true);
                });
            } else {
                log("✗ Stop échoué : " + error.getDescription());
                log("➜ Reprenez immédiatement le contrôle manuel via la télécommande");
            }
        });
    }

    // ─── RTH d'urgence — toujours disponible, séparé du Stop ──────────────────

    private void confirmAndTriggerRTH() {
        new AlertDialog.Builder(this)
                .setTitle("🏠 Retour immédiat à la base ?")
                .setMessage("Le drone va interrompre toute action en cours et rentrer " +
                        "automatiquement à la position de décollage, en montant si nécessaire " +
                        "pour éviter les obstacles.\n\n" +
                        "Utilisez ceci en cas de doute, de perte de repère visuel, ou de problème.")
                .setPositiveButton("Confirmer RTH", (d, w) -> triggerRTH())
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void triggerRTH() {
        log("🏠 RTH demandé par l'utilisateur");

        // On arrête d'abord la mission waypoint si une est en cours, pour ne pas
        // que les deux logiques (mission + RTH) se disputent le contrôle du drone.
        if (simulationRunning) {
            simulationRunning = false;
            log("⏹ Simulation interrompue pour RTH");
            mainHandler.post(() -> {
                btnStop.setEnabled(false);
                btnSimulate.setEnabled(true);
            });
        }

        WaypointMissionOperator operator = getOperator();
        if (operator != null) {
            operator.stopMission(stopError -> {
                // qu'il y ait une mission en cours ou non, on tente le RTH ensuite
                doStartGoHome();
            });
        } else {
            doStartGoHome();
        }
    }

    private void doStartGoHome() {
        try {
            Object product = DJISDKManager.getInstance().getProduct();
            if (!(product instanceof Aircraft)) {
                log("✗ RTH impossible : aucun drone connecté");
                Toast.makeText(this, "Aucun drone connecté pour le RTH", Toast.LENGTH_LONG).show();
                return;
            }
            Aircraft aircraft = (Aircraft) product;
            if (aircraft.getFlightController() == null) {
                log("✗ RTH impossible : contrôleur de vol indisponible");
                return;
            }
            aircraft.getFlightController().startGoHome(error -> {
                if (error == null) {
                    log("🏠 RTH déclenché avec succès");
                    mainHandler.post(() -> {
                        btnStop.setEnabled(false);
                        btnUpload.setEnabled(true);
                    });
                } else {
                    log("✗ RTH échoué : " + error.getDescription());
                    log("➜ Reprenez IMMÉDIATEMENT le contrôle manuel via la télécommande");
                    Toast.makeText(this, "RTH échoué — passez en manuel via la RC", Toast.LENGTH_LONG).show();
                }
            });
        } catch (Exception e) {
            log("✗ RTH impossible : " + e.getMessage());
        }
    }

    // ─── Simulation locale (sans drone) ──────────────────────────────────────

    private void startMockSimulation() {
        if (allMissions.isEmpty() || allMissions.get(0).isEmpty()) {
            Toast.makeText(this, "Aucun waypoint à simuler", Toast.LENGTH_SHORT).show();
            return;
        }
        simulationRunning = true;
        missionStoppedByUser = false;
        btnSimulate.setEnabled(false);
        btnUpload.setEnabled(false);
        btnStop.setEnabled(true); // ← activer Stop dès le début
        simulateMission(0);
    }

    private void simulateMission(int missionIndex) {
        if (!simulationRunning) return; // ← sortir si arrêté

        if (missionIndex >= allMissions.size()) {
            simulationRunning = false;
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
                if (!simulationRunning) return; // ← vérifier à chaque WP

                if (wpIndex[0] >= current.size()) {
                    log("✓ Mission " + (missionIndex + 1) + " simulée");
                    mainHandler.postDelayed(
                            () -> simulateMission(missionIndex + 1), 1000);
                    return;
                }
                Waypoint wp = current.get(wpIndex[0]);
                log("📍 WP " + wpIndex[0] + "/" + (current.size() - 1) +
                        " — " + String.format(Locale.FRANCE, "%.5f", wp.coordinate.getLatitude()) +
                        ", " + String.format(Locale.FRANCE, "%.5f", wp.coordinate.getLongitude()));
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
                    if (missionStoppedByUser) {
                        // Arrêt volontaire (Stop ou RTH) : ne pas chaîner vers la mission suivante
                        return;
                    }
                    if (error == null) {
                        log("✓ Mission " + (currentMissionIndex + 1) + " terminée");
                        goToNextMission();
                    } else {
                        log("✗ Erreur : " + error.getDescription());
                        log("➜ Vérifiez le drone. Le contrôle manuel via la RC reste disponible.");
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