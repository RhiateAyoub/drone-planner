package com.pfa.droneplanner;

import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.tabs.TabLayout;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.LatLngBounds;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.maps.model.Polyline;
import com.google.android.gms.maps.model.PolylineOptions;
import com.google.android.gms.maps.model.PolygonOptions;

import com.pfa.droneplanner.utils.ExportManager;
import com.pfa.droneplanner.utils.FlightSafetyConfig;
import com.pfa.droneplanner.utils.FlightTelemetryMonitor;
import com.pfa.droneplanner.utils.FlightTimeEstimator;
import com.pfa.droneplanner.utils.MissionSessionStore;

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

public class MissionActivity extends AppCompatActivity implements OnMapReadyCallback {

    private static final int STATE_PENDING = MissionSessionStore.STATE_PENDING;
    private static final int STATE_DONE = MissionSessionStore.STATE_DONE;

    private TextView tvLogs;
    private TextView tvStatus;
    private ScrollView scrollView;
    private Button btnUpload;
    private Button btnStop;
    private Button btnSimulate;
    private Button btnRth;
    private Button btnExport;

    // Sélecteur de mission
    private Button btnMissionPrev;
    private Button btnMissionNext;
    private TextView tvMissionSelector;
    private TextView tvMissionState;
    private TextView tvGlobalProgress;

    // Panel télémétrie
    private TextView tvTelemAltitude, tvTelemSpeed, tvTelemBattery, tvTelemGps,
            tvTelemFlightMode, tvTelemMotors, tvTelemAlert;

    // Carte de suivi temps réel du drone (alternative aux logs, via toggle)
    private TabLayout tabLayout;
    private View mapContainer;
    private TextView tvMapNoPosition;
    private GoogleMap mMap;
    private boolean mapReady = false;
    private Marker droneMarker;
    private Polyline droneTrail; // trajectoire parcourue, s'allonge au fur et à mesure
    private final List<LatLng> droneTrailPoints = new ArrayList<>();
    private final List<Marker> waypointMapMarkers = new ArrayList<>(); // markers WP affichés (par mission sélectionnée)
    private boolean mapCameraCenteredOnce = false; // pour ne recentrer qu'une fois au premier fix

    // Toutes les missions segmentées
    private List<List<Waypoint>> allMissions = new ArrayList<>();
    private int[] missionStates = new int[0]; // STATE_PENDING / STATE_DONE, un par mission
    private int selectedMissionIndex = 0;
    private int totalWaypointsAll = 0;

    private float missionAltitudeM = FlightSafetyConfig.PROD_DEFAULT_ALTITUDE_M;
    private float missionSpeedMs = FlightSafetyConfig.PROD_DEFAULT_SPEED_MS;
    private FlightSafetyConfig.FlightMode flightMode = FlightSafetyConfig.FlightMode.PRODUCTION;
    private String sessionName = null; // nom de la session persistée (toujours non-null après onCreate)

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
        btnExport  = findViewById(R.id.btn_export);

        btnMissionPrev   = findViewById(R.id.btn_mission_prev);
        btnMissionNext   = findViewById(R.id.btn_mission_next);
        tvMissionSelector = findViewById(R.id.tv_mission_selector);
        tvMissionState    = findViewById(R.id.tv_mission_state);
        tvGlobalProgress  = findViewById(R.id.tv_global_progress);

        tvTelemAltitude   = findViewById(R.id.tv_telemetry_altitude);
        tvTelemSpeed      = findViewById(R.id.tv_telemetry_speed);
        tvTelemBattery    = findViewById(R.id.tv_telemetry_battery);
        tvTelemGps        = findViewById(R.id.tv_telemetry_gps);
        tvTelemFlightMode = findViewById(R.id.tv_telemetry_flightmode);
        tvTelemMotors     = findViewById(R.id.tv_telemetry_motors);
        tvTelemAlert      = findViewById(R.id.tv_telemetry_alert);

        tabLayout        = findViewById(R.id.tab_layout);
        mapContainer     = findViewById(R.id.map_container);
        tvMapNoPosition  = findViewById(R.id.tv_map_no_position);

        // Récupérer les paramètres choisis dans MainActivity
        missionAltitudeM = getIntent().getFloatExtra("altitude_m", FlightSafetyConfig.PROD_DEFAULT_ALTITUDE_M);
        missionSpeedMs   = getIntent().getFloatExtra("speed_ms", FlightSafetyConfig.PROD_DEFAULT_SPEED_MS);
        String modeStr   = getIntent().getStringExtra("flight_mode");
        if (modeStr != null) {
            try {
                flightMode = FlightSafetyConfig.FlightMode.valueOf(modeStr);
            } catch (IllegalArgumentException ignored) {}
        }
        sessionName = getIntent().getStringExtra("session_name");
        if (sessionName == null) {
            // Filet de sécurité : MainActivity sauvegarde toujours une session avant de
            // lancer cette activité, mais si jamais l'Intent était incomplet, on continue
            // sans persistance plutôt que de planter (mieux vaut une mission sans reprise
            // possible qu'un crash).
            sessionName = "Session_sans_nom";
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

        initMissionStatesAndSelection();

        log("Zone — " + totalWaypointsAll + " waypoints totaux");
        log("Segmenté en " + allMissions.size() + " missions de 99 WP max");
        log("Mode : " + flightMode + " | Altitude : " + (int) missionAltitudeM +
                "m | Vitesse : " + missionSpeedMs + " m/s");
        if (flightMode == FlightSafetyConfig.FlightMode.TEST) {
            log("⚠ MODE TEST — vol de validation. Restez prêt à reprendre le contrôle manuel.");
        }
        log("Sélectionnez la mission à exécuter avec ◀ ▶, puis Upload + Démarrer.");
        log("──────────────────────────────");

        btnUpload.setOnClickListener(v -> confirmBeforeUpload());
        btnStop.setOnClickListener(v -> stopMission());
        btnSimulate.setOnClickListener(v -> startMockSimulation());
        btnRth.setOnClickListener(v -> confirmAndTriggerRTH());
        btnExport.setOnClickListener(v -> exportLogsAndGeoJsonToFiles());
        btnMissionPrev.setOnClickListener(v -> selectMission(selectedMissionIndex - 1));
        btnMissionNext.setOnClickListener(v -> selectMission(selectedMissionIndex + 1));
        btnStop.setEnabled(false);

        tabLayout.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                boolean showMap = tab.getPosition() == 1;
                mapContainer.setVisibility(showMap ? View.VISIBLE : View.GONE);
                scrollView.setVisibility(showMap ? View.GONE : View.VISIBLE);
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {}

            @Override
            public void onTabReselected(TabLayout.Tab tab) {}
        });

        SupportMapFragment mapFragment = (SupportMapFragment)
                getSupportFragmentManager().findFragmentById(R.id.map_mission);
        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }

        if (getOperator() != null) {
            getOperator().addListener(missionListener);
        }

        setupTelemetry();
        updateMissionSelector();
    }

    // ─── Carte de suivi temps réel ──────────────────────────────────────────

    /**
     * Dessine par code un petit point rouge plein avec un contour blanc, pour le
     * marker du drone — plus distinct visuellement qu'un pin standard, et ne nécessite
     * aucune ressource image à ajouter au projet.
     */
    private android.graphics.Bitmap createDroneMarkerBitmap() {
        int sizeDp = 28;
        float density = getResources().getDisplayMetrics().density;
        int sizePx = (int) (sizeDp * density);

        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(
                sizePx, sizePx, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bitmap);

        float centerX = sizePx / 2f;
        float centerY = sizePx / 2f;
        float outerRadius = sizePx / 2f - 2f; // marge pour ne pas être coupé sur les bords
        float innerRadius = outerRadius * 0.7f;

        android.graphics.Paint whiteRing = new android.graphics.Paint();
        whiteRing.setColor(android.graphics.Color.WHITE);
        whiteRing.setAntiAlias(true);
        canvas.drawCircle(centerX, centerY, outerRadius, whiteRing);

        android.graphics.Paint redDot = new android.graphics.Paint();
        redDot.setColor(android.graphics.Color.parseColor("#D32F2F"));
        redDot.setAntiAlias(true);
        canvas.drawCircle(centerX, centerY, innerRadius, redDot);

        return bitmap;
    }

    @Override
    public void onMapReady(GoogleMap googleMap) {
        mMap = googleMap;
        mapReady = true;

        // Fond de carte : polygone de la zone + waypoints de la mission sélectionnée,
        // pour avoir un repère visuel autour de la position du drone.
        List<LatLng> polygon = MissionDataHolder.getInstance().getPolygon();
        if (polygon != null && polygon.size() >= 3) {
            mMap.addPolygon(new PolygonOptions()
                    .addAll(polygon)
                    .strokeColor(Color.RED)
                    .strokeWidth(3f)
                    .fillColor(Color.argb(40, 255, 0, 0)));
        }

        drawWaypointsForSelectedMission();

        // Marker du drone, créé invisible au départ (pas de position connue encore) ;
        // ses coordonnées et sa visibilité sont gérées par onTelemetryUpdate(). Icône
        // personnalisée (point rouge plein, contour blanc) plutôt que le pin standard
        // BitmapDescriptorFactory.defaultMarker() : un pin bleu se confond visuellement
        // avec les autres markers de la carte (waypoints, sommets de zone), alors qu'un
        // point rond bien distinct se repère immédiatement au milieu des autres pins.
        droneMarker = mMap.addMarker(new MarkerOptions()
                .position(new LatLng(0, 0))
                .title("Drone")
                .icon(BitmapDescriptorFactory.fromBitmap(createDroneMarkerBitmap()))
                .anchor(0.5f, 0.5f)
                .zIndex(10f) // toujours au-dessus des markers de waypoints/sommets
                .visible(false));

        droneTrail = mMap.addPolyline(new PolylineOptions()
                .color(Color.parseColor("#1565C0"))
                .width(5f));

        // Cadrage initial sur la zone si on a un polygone, sinon vue large par défaut.
        if (polygon != null && polygon.size() >= 3) {
            LatLngBounds.Builder boundsBuilder = new LatLngBounds.Builder();
            for (LatLng p : polygon) boundsBuilder.include(p);
            try {
                mMap.moveCamera(CameraUpdateFactory.newLatLngBounds(boundsBuilder.build(), 60));
            } catch (IllegalStateException e) {
                // La carte peut ne pas avoir encore de dimensions mesurées au tout premier
                // appel ; pas grave, le centrage sur la position du drone prendra le relais.
            }
        }
    }

    /** Affiche les waypoints (petits markers verts) de la mission actuellement sélectionnée. */
    private void drawWaypointsForSelectedMission() {
        if (!mapReady || allMissions.isEmpty() || allMissions.get(selectedMissionIndex).isEmpty()) {
            return;
        }
        clearWaypointMapMarkers();
        List<Waypoint> current = allMissions.get(selectedMissionIndex);
        for (int i = 0; i < current.size(); i++) {
            Waypoint wp = current.get(i);
            LatLng pos = new LatLng(wp.coordinate.getLatitude(), wp.coordinate.getLongitude());
            Marker marker = mMap.addMarker(new MarkerOptions()
                    .position(pos)
                    .title("WP " + i)
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN))
                    .anchor(0.5f, 0.5f));
            if (marker != null) {
                waypointMapMarkers.add(marker);
            }
        }
    }

    /** Efface les markers de waypoints actuellement affichés sur la carte. */
    private void clearWaypointMapMarkers() {
        for (Marker m : waypointMapMarkers) {
            m.remove();
        }
        waypointMapMarkers.clear();
    }

    /**
     * Met à jour la position du drone sur la carte : déplace le marker, allonge la
     * trajectoire parcourue, et recentre la caméra une seule fois au premier fix GPS
     * (ensuite, l'utilisateur garde le contrôle du zoom/pan sans que la carte ne lui
     * impose un recentrage à chaque mise à jour).
     */
    private void updateDronePositionOnMap(FlightTelemetryMonitor.TelemetrySnapshot snap) {
        if (!mapReady) return;

        if (!snap.hasValidPosition) {
            tvMapNoPosition.setVisibility(View.VISIBLE);
            return;
        }
        tvMapNoPosition.setVisibility(View.GONE);

        LatLng pos = new LatLng(snap.latitude, snap.longitude);

        if (droneMarker != null) {
            droneMarker.setPosition(pos);
            droneMarker.setVisible(true);
        }

        droneTrailPoints.add(pos);
        if (droneTrail != null) {
            droneTrail.setPoints(droneTrailPoints);
        }

        if (!mapCameraCenteredOnce) {
            mapCameraCenteredOnce = true;
            mMap.animateCamera(CameraUpdateFactory.newLatLngZoom(pos, 17));
        }
    }

    /**
     * Efface la trajectoire affichée sur la carte (mais pas le marker du drone, qui
     * reste à sa dernière position connue). À appeler au démarrage de chaque nouvelle
     * mission/simulation, pour ne pas mélanger la trace d'une mission avec la suivante.
     * Ne réinitialise PAS mapCameraCenteredOnce : on ne veut pas que la caméra sursaute
     * à chaque nouvelle mission si l'utilisateur a déjà repositionné la vue lui-même.
     */
    private void resetDroneTrail() {
        droneTrailPoints.clear();
        if (droneTrail != null) {
            droneTrail.setPoints(droneTrailPoints);
        }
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

                    // Couleur batterie selon seuils (ressources colors.xml, cohérent avec le
                    // reste de la palette de l'app plutôt que des couleurs en dur dispersées).
                    // MissionActivity.this requis ici : "this" dans cette classe anonyme
                    // TelemetryListener référence l'instance du listener, pas l'Activity.
                    if (snap.batteryPercent >= 0) {
                        if (snap.batteryPercent <= FlightSafetyConfig.BATTERY_CRITICAL_PERCENT) {
                            tvTelemBattery.setTextColor(ContextCompat.getColor(MissionActivity.this, R.color.color_danger));
                        } else if (snap.batteryPercent <= FlightSafetyConfig.BATTERY_AUTO_RTH_PERCENT) {
                            tvTelemBattery.setTextColor(ContextCompat.getColor(MissionActivity.this, R.color.color_warning));
                        } else {
                            tvTelemBattery.setTextColor(ContextCompat.getColor(MissionActivity.this, R.color.color_telemetry_text));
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

                    updateDronePositionOnMap(snap);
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

    // ─── État des missions (sélection manuelle, persistance) ──────────────────

    /**
     * Initialise missionStates et selectedMissionIndex à partir de la session persistée
     * (MissionSessionStore), identifiée par sessionName transmis par MainActivity.
     * Si le nombre de missions sauvegardé ne correspond pas à la grille générée
     * actuelle (zone/grille différente depuis la dernière sauvegarde), on repart de
     * zéro plutôt que de réutiliser un état qui ne correspondrait plus à rien.
     */
    private void initMissionStatesAndSelection() {
        missionStates = new int[allMissions.size()];
        selectedMissionIndex = 0;

        MissionSessionStore.Session session = MissionSessionStore.load(this, sessionName);
        if (session != null && session.missionStates.length == allMissions.size()) {
            missionStates = session.missionStates;
            log("↻ Session « " + sessionName + " » restaurée (" + countDone() + "/" +
                    allMissions.size() + " missions déjà marquées terminées)");
        } else if (session != null) {
            log("⚠ Session « " + sessionName + " » trouvée mais incompatible avec la grille " +
                    "actuelle (nombre de missions différent) — état remis à zéro.");
        }
    }

    /**
     * Sauvegarde l'état courant des missions dans la session persistée sur le disque.
     * L'écriture fichier est lancée sur un thread séparé : cette méthode peut être
     * appelée depuis un callback du SDK DJI (thread binder), qu'il ne faut jamais
     * bloquer avec de l'I/O disque.
     */
    private void persistMissionState() {
        // On capture les valeurs nécessaires sur le thread appelant (tableaux/primitives,
        // pas de risque de modification concurrente problématique pour ces données simples)
        // avant de basculer sur un thread d'écriture.
        final int[] statesSnapshot = missionStates.clone();
        final String mode = flightMode.name();
        final float alt = missionAltitudeM;
        final float speed = missionSpeedMs;
        final int expectedCount = totalWaypointsAll;
        final String name = sessionName;

        new Thread(() -> {
            MissionSessionStore.Session session = new MissionSessionStore.Session();
            session.name = name;
            session.savedAtMillis = System.currentTimeMillis();
            // On reconstruit le polygone à partir des waypoints n'est pas possible directement
            // ici (cette activité ne connaît que les Waypoint, pas le polygone source) ; on
            // recharge donc d'abord la session existante pour conserver son polygone et ses
            // paramètres, et on ne met à jour QUE les champs liés à l'exécution des missions.
            MissionSessionStore.Session existing = MissionSessionStore.load(this, name);
            if (existing != null) {
                session.polygon = existing.polygon;
            }
            session.flightMode = mode;
            session.altitudeM = alt;
            session.speedMs = speed;
            session.expectedWaypointCount = expectedCount;
            session.missionStates = statesSnapshot;

            boolean ok = MissionSessionStore.save(this, session);
            if (!ok) {
                log("⚠ Échec de la sauvegarde de l'état de mission sur le disque " +
                        "(la reprise après fermeture de l'app pourrait ne pas fonctionner).");
            }
        }, "persist-mission-state").start();
    }

    private int countDone() {
        int count = 0;
        for (int s : missionStates) if (s == STATE_DONE) count++;
        return count;
    }

    /**
     * Sélectionne la mission à l'index donné (borné), rafraîchit l'UI et logue le changement.
     * Bloqué pendant qu'une mission réelle ou une simulation est en cours d'exécution,
     * pour ne jamais désynchroniser l'affichage de ce que le drone exécute réellement.
     */
    private void selectMission(int index) {
        if (allMissions.isEmpty()) return;
        if (index < 0 || index >= allMissions.size()) return; // bornes invalides, on ignore

        if (isMissionOrSimulationActive()) {
            Toast.makeText(this,
                    "Arrêtez la mission/simulation en cours avant de changer de sélection.",
                    Toast.LENGTH_SHORT).show();
            return;
        }

        selectedMissionIndex = index;
        log("➜ Mission " + (selectedMissionIndex + 1) + "/" + allMissions.size() + " sélectionnée");
        updateMissionSelector();
        drawWaypointsForSelectedMission();
        persistMissionState();
    }

    /** Met à jour tous les éléments UI liés au sélecteur de mission. */
    private void updateMissionSelector() {
        if (allMissions.isEmpty() || allMissions.get(selectedMissionIndex).isEmpty()) {
            tvMissionSelector.setText("Mission — / —");
            tvMissionState.setText("Aucun waypoint à exécuter");
            tvGlobalProgress.setText("0/0 missions terminées");
            btnMissionPrev.setEnabled(false);
            btnMissionNext.setEnabled(false);
            return;
        }

        int total = allMissions.size();
        tvMissionSelector.setText("Mission " + (selectedMissionIndex + 1) + " / " + total);

        boolean isDone = missionStates[selectedMissionIndex] == STATE_DONE;
        int wpCount = allMissions.get(selectedMissionIndex).size();
        FlightTimeEstimator.Estimate est = FlightTimeEstimator.estimate(
                allMissions.get(selectedMissionIndex), missionSpeedMs);
        if (isDone) {
            tvMissionState.setText("✅ Terminée");
            tvMissionState.setTextColor(ContextCompat.getColor(this, R.color.color_mission_done));
        } else {
            String stateText = "⬜ Non commencée — " + wpCount + " waypoints — ~" +
                    est.formatDuration() + " de vol estimé";
            tvMissionState.setText(stateText);
            if (est.exceedsBatteryCapacity) {
                tvMissionState.setTextColor(ContextCompat.getColor(this, R.color.color_danger));
            } else if (est.exceedsWarningThreshold) {
                tvMissionState.setTextColor(ContextCompat.getColor(this, R.color.color_warning));
            } else {
                tvMissionState.setTextColor(ContextCompat.getColor(this, R.color.color_mission_pending));
            }
        }

        tvGlobalProgress.setText(countDone() + "/" + total + " missions terminées");

        // Libellé dynamique : si on reprend une session où au moins une mission est déjà
        // terminée, on parle de "Continuer" plutôt que de "Démarrer", pour que l'utilisateur
        // comprenne immédiatement qu'il reprend un travail déjà en cours.
        if (!isMissionOrSimulationActive()) {
            btnUpload.setText(countDone() > 0
                    ? "▶ Continuer mission (upload + démarrer)"
                    : "Upload + Démarrer");
        }

        boolean locked = isMissionOrSimulationActive();
        btnMissionPrev.setEnabled(!locked && selectedMissionIndex > 0);
        btnMissionNext.setEnabled(!locked && selectedMissionIndex < total - 1);

        updateStatusHeader();
    }

    private void updateStatusHeader() {
        if (allMissions.isEmpty() || allMissions.get(selectedMissionIndex).isEmpty()) {
            tvStatus.setText("Aucun waypoint à exécuter");
            return;
        }
        String status = "Mission " + (selectedMissionIndex + 1) +
                "/" + allMissions.size() +
                " — " + allMissions.get(selectedMissionIndex).size() + " WP";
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
        if (allMissions.isEmpty() || allMissions.get(selectedMissionIndex).isEmpty()) {
            Toast.makeText(this, "Aucun waypoint à uploader", Toast.LENGTH_SHORT).show();
            return;
        }

        List<Waypoint> currentWaypoints = allMissions.get(selectedMissionIndex);
        String modeLabel = flightMode == FlightSafetyConfig.FlightMode.TEST ? "TEST (sûr)" : "PRODUCTION";
        FlightTimeEstimator.Estimate est = FlightTimeEstimator.estimate(currentWaypoints, missionSpeedMs);

        StringBuilder msg = new StringBuilder();
        msg.append("Mode : ").append(modeLabel).append("\n")
                .append("Mission ").append(selectedMissionIndex + 1).append("/").append(allMissions.size());
        if (missionStates[selectedMissionIndex] == STATE_DONE) {
            msg.append("  (déjà marquée terminée — relancer l'écrasera)");
        }
        msg.append("\n")
                .append("Altitude : ").append((int) missionAltitudeM).append(" m\n")
                .append("Vitesse : ").append(missionSpeedMs).append(" m/s\n")
                .append("Waypoints : ").append(currentWaypoints.size()).append("\n")
                .append("⏱ Temps de vol estimé : ~").append(est.formatDuration())
                .append(" (").append(est.formatDistance()).append(")\n");
        if (est.exceedsBatteryCapacity) {
            msg.append("🚨 DÉPASSE l'autonomie batterie (~")
                    .append((int) FlightSafetyConfig.BATTERY_FLIGHT_TIME_MIN)
                    .append(" min) — le drone risque de ne pas finir cette mission !\n");
        } else if (est.exceedsWarningThreshold) {
            msg.append("⚠ Proche de l'autonomie batterie — gardez une marge de sécurité.\n");
        }
        msg.append("\n")
                .append("Vérifiez que :\n")
                .append("• La zone de vol est dégagée (personnes, obstacles)\n")
                .append("• La télécommande est en main, switch prêt pour reprise manuelle\n")
                .append("• La batterie est suffisante pour cette mission\n")
                .append("• Le RTH (bouton rouge) reste disponible à tout moment");

        new AlertDialog.Builder(this)
                .setTitle("⚠ Confirmation de vol")
                .setMessage(msg.toString())
                .setPositiveButton("Confirmer et décoller", (d, w) -> uploadAndStartCurrentMission())
                .setNegativeButton("Annuler", null)
                .show();
    }

    // ─── Upload + démarrage mission sélectionnée ─────────────────────────────

    private void uploadAndStartCurrentMission() {
        if (getOperator() == null) {
            log("✗ SDK DJI non initialisé — utilisez le mode simulation");
            Toast.makeText(this, "Aucun drone connecté. Utilisez la simulation.", Toast.LENGTH_LONG).show();
            return;
        }

        List<Waypoint> currentWaypoints = allMissions.get(selectedMissionIndex);
        missionStoppedByUser = false;
        telemetryMonitor.resetFailsafeFlags();
        resetDroneTrail();
        btnUpload.setEnabled(false);
        log("▶ Mission " + (selectedMissionIndex + 1) + "/" + allMissions.size() +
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
                // Autorise le contrôle du gimbal pendant la mission. Le mécanisme qui
                // pointe réellement la caméra vers le nadir est l'action explicite
                // GIMBAL_PITCH ajoutée à chaque waypoint dans GridMissionGenerator (le
                // champ passif Waypoint.gimbalPitch n'a d'effet qu'avec le headingMode
                // TOWARD_POINT_OF_INTEREST, qu'on n'utilise pas ici) ; ce flag reste
                // activé par cohérence et pour ne pas risquer qu'un firmware le requière
                // avant d'accepter les actions gimbal.
                .setGimbalPitchRotationEnabled(true)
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
                            updateMissionSelector(); // désactive ◀▶ pendant l'exécution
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

    // ─── Marquage de fin de mission (pas d'enchaînement automatique) ──────────

    private void markCurrentMissionDoneAndStop() {
        missionStates[selectedMissionIndex] = STATE_DONE;
        persistMissionState();

        mainHandler.post(() -> {
            btnUpload.setEnabled(true);
            btnStop.setEnabled(false);
            updateMissionSelector();
        });

        boolean allDone = countDone() >= allMissions.size();
        if (!allDone) {
            log("Rechargez la batterie si besoin, puis utilisez ▶ pour passer à la mission suivante.");
        } else {
            log("──────────────────────────────");
            log("✅ Toutes les missions terminées !");
            log(exportGeoJSON());
            mainHandler.post(() -> tvStatus.setText("Zone complète ✅"));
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
                updateMissionSelector();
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
                log("➜ Mission NON marquée terminée (arrêt manuel) — relancez-la depuis Upload si besoin");
                mainHandler.post(() -> {
                    tvStatus.setText("Arrêtée — hover");
                    btnStop.setEnabled(false);
                    btnUpload.setEnabled(true);
                    updateMissionSelector();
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
        missionStoppedByUser = true;

        // On arrête d'abord la mission waypoint si une est en cours, pour ne pas
        // que les deux logiques (mission + RTH) se disputent le contrôle du drone.
        if (simulationRunning) {
            simulationRunning = false;
            log("⏹ Simulation interrompue pour RTH");
            mainHandler.post(() -> {
                btnStop.setEnabled(false);
                btnSimulate.setEnabled(true);
                updateMissionSelector();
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
                    log("➜ Mission NON marquée terminée (RTH manuel) — relancez-la depuis Upload si besoin");
                    mainHandler.post(() -> {
                        btnStop.setEnabled(false);
                        btnUpload.setEnabled(true);
                        updateMissionSelector();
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

    // ─── Simulation locale (sans drone) — uniquement la mission sélectionnée ──

    private void startMockSimulation() {
        if (allMissions.isEmpty() || allMissions.get(selectedMissionIndex).isEmpty()) {
            Toast.makeText(this, "Aucun waypoint à simuler", Toast.LENGTH_SHORT).show();
            return;
        }
        simulationRunning = true;
        missionStoppedByUser = false;
        resetDroneTrail();
        btnSimulate.setEnabled(false);
        btnUpload.setEnabled(false);
        btnStop.setEnabled(true); // ← activer Stop dès le début
        updateMissionSelector(); // désactive ◀▶ pendant l'exécution
        simulateSelectedMission();
    }

    private void simulateSelectedMission() {
        List<Waypoint> current = allMissions.get(selectedMissionIndex);
        log("──────────────────────────────");
        log("⚡ Simulation mission " + (selectedMissionIndex + 1) + "/" + allMissions.size() +
                " — " + current.size() + " WP");
        mainHandler.post(() ->
                tvStatus.setText("Sim " + (selectedMissionIndex + 1) + "/" + allMissions.size()));

        final int[] wpIndex = {0};
        Runnable step = new Runnable() {
            @Override
            public void run() {
                if (!simulationRunning) return; // ← sortir si arrêté manuellement

                if (wpIndex[0] >= current.size()) {
                    simulationRunning = false;
                    log("✓ Mission " + (selectedMissionIndex + 1) + " simulée");
                    mainHandler.post(() -> btnSimulate.setEnabled(true));
                    markCurrentMissionDoneAndStop();
                    return;
                }
                Waypoint wp = current.get(wpIndex[0]);
                log("📍 WP " + wpIndex[0] + "/" + (current.size() - 1) +
                        " — " + String.format(Locale.FRANCE, "%.5f", wp.coordinate.getLatitude()) +
                        ", " + String.format(Locale.FRANCE, "%.5f", wp.coordinate.getLongitude()));
                mainHandler.post(() ->
                        tvStatus.setText("M" + (selectedMissionIndex + 1) +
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
                                        (allMissions.get(selectedMissionIndex).size() - 1)));
                    }
                }

                @Override
                public void onExecutionFinish(DJIError error) {
                    if (missionStoppedByUser) {
                        // Arrêt volontaire (Stop ou RTH) : ne pas marquer terminée,
                        // l'utilisateur devra relancer cette mission lui-même.
                        return;
                    }
                    if (error == null) {
                        log("✓ Mission " + (selectedMissionIndex + 1) + " terminée");
                        markCurrentMissionDoneAndStop();
                    } else {
                        log("✗ Erreur : " + error.getDescription());
                        log("➜ Vérifiez le drone. Le contrôle manuel via la RC reste disponible.");
                        mainHandler.post(() -> btnUpload.setEnabled(true));
                    }
                }
            };

    // ─── Export GeoJSON ──────────────────────────────────────────────────────

    /** Construit le GeoJSON pur (FeatureCollection), réutilisable pour l'affichage log ou l'export fichier. */
    private String buildGeoJsonString() throws JSONException {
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
        return fc.toString(2);
    }

    private String exportGeoJSON() {
        try {
            String json = buildGeoJsonString();
            int count = countTotalWaypoints();
            return "── GeoJSON (" + count + " WP) ──\n" + json;
        } catch (JSONException e) {
            return "Erreur GeoJSON : " + e.getMessage();
        }
    }

    private int countTotalWaypoints() {
        int count = 0;
        for (List<Waypoint> m : allMissions) count += m.size();
        return count;
    }

    // ─── Export fichiers (logs + GeoJSON) vers le dossier accessible du téléphone ──

    private void exportLogsAndGeoJsonToFiles() {
        // Lecture du texte des logs : doit se faire sur le thread UI (TextView).
        final String logsText = tvLogs.getText().toString();

        new Thread(() -> {
            java.io.File logsFile = ExportManager.exportLogs(this, sessionName, logsText);

            String geoJsonText;
            java.io.File geoJsonFile;
            try {
                geoJsonText = buildGeoJsonString();
                geoJsonFile = ExportManager.exportGeoJson(this, sessionName, geoJsonText);
            } catch (JSONException e) {
                geoJsonFile = null;
            }

            final boolean success = logsFile != null && geoJsonFile != null;
            final boolean logsOk = logsFile != null;
            final boolean geoJsonOk = geoJsonFile != null;

            mainHandler.post(() -> {
                if (success) {
                    String dir = ExportManager.exportDirPath(this);
                    log("📤 Logs et GeoJSON exportés vers : " + dir);
                    Toast.makeText(this, "Exportés dans : " + dir, Toast.LENGTH_LONG).show();
                } else {
                    log("✗ Échec de l'export (logs : " + (logsOk ? "ok" : "échec") +
                            ", GeoJSON : " + (geoJsonOk ? "ok" : "échec") + ")");
                    Toast.makeText(this, "Échec de l'export — voir les logs", Toast.LENGTH_LONG).show();
                }
            });
        }, "export-mission-files").start();
    }

    private void log(String message) {
        mainHandler.post(() -> {
            tvLogs.append(message + "\n");
            scrollView.post(() -> scrollView.fullScroll(ScrollView.FOCUS_DOWN));
        });
    }
}