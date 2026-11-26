package com.pfa.droneplanner;

import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.content.Intent;
import android.widget.Toast;

import com.google.android.material.floatingactionbutton.FloatingActionButton;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.content.res.AppCompatResources;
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
import com.google.android.gms.maps.model.PolygonOptions;
import com.google.android.gms.maps.model.Polyline;
import com.google.android.gms.maps.model.PolylineOptions;
import com.google.android.material.tabs.TabLayout;

import com.pfa.droneplanner.utils.BatteryMissionPlanner;
import com.pfa.droneplanner.utils.CameraStorageMonitor;
import com.pfa.droneplanner.utils.DroneVideoManager;
import com.pfa.droneplanner.utils.ExportManager;
import com.pfa.droneplanner.utils.FlightSafetyConfig;
import com.pfa.droneplanner.utils.FlightTelemetryMonitor;
import com.pfa.droneplanner.utils.MissionRecoveryManager;
import com.pfa.droneplanner.utils.MissionSessionStore;
import com.pfa.droneplanner.utils.PhotoGeoCoordinator;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dji.common.error.DJIError;
import dji.common.flightcontroller.BatteryThresholdBehavior;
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

    private static final int STATE_PENDING =
            MissionSessionStore.STATE_PENDING;

    private static final int STATE_DONE =
            MissionSessionStore.STATE_DONE;

    private static final int STATE_SUSPENDED =
            MissionSessionStore.STATE_SUSPENDED;


    // ============================================================
    // FPV
    // ============================================================

    private static final String SAVED_FPV_ENABLED =
            "saved_fpv_enabled";
    private ViewGroup fpvOverlayHost;
    private FloatingActionButton btnFpvFloating;

    private float fpvTouchStartRawX;
    private float fpvTouchStartRawY;
    private float fpvTouchStartX;
    private float fpvTouchStartY;

    private boolean fpvWasDragged = false;
    private int fpvTouchSlop = 0;
    private View fpvPanel;
    private TextureView textureFpv;
    private TextView tvFpvStatus;
    private TextView tvFpvPlaceholder;

    private DroneVideoManager droneVideoManager;


    // ============================================================
    // UI
    // ============================================================

    private TextView tvLogs;
    private TextView tvStatus;
    private ScrollView scrollView;

    private Button btnUpload;
    private Button btnStop;
    private Button btnSimulate;
    private Button btnRth;
    private Button btnExport;
    private Button btnViewPhotos;

    private Button btnMissionPrev;
    private Button btnMissionNext;

    private TextView tvMissionSelector;
    private TextView tvMissionState;
    private TextView tvGlobalProgress;

    private TextView tvTelemAltitude;
    private TextView tvTelemSpeed;
    private TextView tvTelemBattery;
    private TextView tvTelemGps;
    private TextView tvTelemFlightMode;
    private TextView tvTelemMotors;
    private TextView tvTelemAlert;

    private TextView tvSafetyDrone;
    private TextView tvSafetyRc;
    private TextView tvSafetyGps;
    private TextView tvSafetyHome;
    private TextView tvSafetyBattery;

    private TextView tvDurationValue;
    private TextView tvDurationStatus;
    private TextView tvDurationAction;


    // ============================================================
    // TÉLÉMÉTRIE
    // ============================================================

    private FlightTelemetryMonitor.TelemetrySnapshot lastTelemetry =
            new FlightTelemetryMonitor.TelemetrySnapshot();

    private final FlightTelemetryMonitor telemetryMonitor =
            new FlightTelemetryMonitor();


    // ============================================================
    // ÉTAT DE MISSION
    // ============================================================

    private volatile boolean missionCommandInProgress = false;
    private volatile boolean simulationRunning = false;
    private volatile boolean missionStoppedByUser = false;
    private volatile boolean safetyReturnInProgress = false;

    private List<List<Waypoint>> allMissions =
            new ArrayList<>();

    private final List<Waypoint> rawWaypoints =
            new ArrayList<>();


    // ============================================================
    // PLAN ÉNERGÉTIQUE
    // ============================================================

    private BatteryMissionPlanner.Plan batteryPlan = null;

    private volatile boolean batteryPlanReady = false;
    private volatile boolean batteryPlanningInProgress = false;

    private int batteryPlanWindLevel = -1;
    private float batteryPlanTemperatureC = Float.NaN;
    private int batteryPlanFullChargeCapacityMah = -1;


    // ============================================================
    // BLOCS TECHNIQUES DJI
    // ============================================================

    private int[] missionStates =
            new int[0];

    private int selectedMissionIndex = 0;
    private int totalWaypointsAll = 0;


    // ============================================================
    // PARAMÈTRES DE VOL
    // ============================================================

    private float missionAltitudeM =
            FlightSafetyConfig.PROD_DEFAULT_ALTITUDE_M;

    private float missionSpeedMs =
            FlightSafetyConfig.PROD_DEFAULT_SPEED_MS;

    private FlightSafetyConfig.FlightMode flightMode =
            FlightSafetyConfig.FlightMode.PRODUCTION;

    private String sessionName = null;
    private String photoFolderName = "";


    // ============================================================
    // THREADS
    // ============================================================

    private final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    private final ExecutorService persistenceExecutor =
            Executors.newSingleThreadExecutor();


    // ============================================================
    // RECOVERY
    // ============================================================

    private volatile boolean recoveryPending = false;

    private int interruptedMissionIndex = -1;
    private int interruptedSegmentStartGlobalIndex = -1;
    private int interruptedSegmentEndGlobalIndex = -1;
    private int lastReachedGlobalWaypointIndex = -1;
    private int resumeFromGlobalWaypointIndex = -1;

    private MissionRecoveryManager.InterruptionReason interruptionReason =
            MissionRecoveryManager.InterruptionReason.NONE;

    private long interruptionTimestamp = 0L;

    private boolean batteryChangePromptShown = false;


    // ============================================================
    // PLAGE WP UPLOADÉE
    // ============================================================

    private int activeUploadGlobalStartIndex = -1;
    private int activeUploadGlobalEndIndex = -1;


    // ============================================================
    // CONNECTION WATCHDOG
    // ============================================================

    private FlightTelemetryMonitor.ConnectionHealth lastConnectionHealth =
            FlightTelemetryMonitor.ConnectionHealth.DISCONNECTED;

    private boolean connectionLossHandled = false;


    // ============================================================
    // CARTE
    // ============================================================

    private TabLayout tabLayout;
    private View mapContainer;
    private TextView tvMapNoPosition;

    private GoogleMap mMap;
    private boolean mapReady = false;

    private Marker droneMarker;
    private Polyline droneTrail;

    private final List<LatLng> droneTrailPoints =
            new ArrayList<>();

    private final List<Marker> waypointMapMarkers =
            new ArrayList<>();

    private boolean mapCameraCenteredOnce = false;


    // ============================================================
    // CAMERA / microSD
    // ============================================================

    private final CameraStorageMonitor cameraStorageMonitor =
            new CameraStorageMonitor();

    private CameraStorageMonitor.CameraStorageSnapshot lastCameraStorage =
            new CameraStorageMonitor.CameraStorageSnapshot();

    /** Coordonne waypoint -> signal caméra -> GPS réel -> MediaFile. */
    private PhotoGeoCoordinator photoGeoCoordinator;

    private final CameraStorageMonitor.Listener cameraStorageListener =
            snapshot -> mainHandler.post(() -> {

                lastCameraStorage = snapshot;

                updateMissionDurationPanel();
                updateActionAvailability();
            });


    // ============================================================
    // ON CREATE
    // ============================================================

    @Override
    protected void onCreate(Bundle savedInstanceState) {

        super.onCreate(savedInstanceState);

        setContentView(
                R.layout.activity_mission
        );


        // --------------------------------------------------------
        // Views principales
        // --------------------------------------------------------

        tvLogs =
                findViewById(R.id.tv_logs);

        tvStatus =
                findViewById(R.id.tv_status);

        scrollView =
                findViewById(R.id.scroll_logs);

        btnUpload =
                findViewById(R.id.btn_upload_start);

        btnStop =
                findViewById(R.id.btn_stop);

        btnSimulate =
                findViewById(R.id.btn_simulate);

        btnRth =
                findViewById(R.id.btn_rth);

        btnExport =
                findViewById(R.id.btn_export);

        btnViewPhotos =
                findViewById(R.id.btn_view_photos);


        // --------------------------------------------------------
        // Sélecteur de mission
        // --------------------------------------------------------

        btnMissionPrev =
                findViewById(R.id.btn_mission_prev);

        btnMissionNext =
                findViewById(R.id.btn_mission_next);

        tvMissionSelector =
                findViewById(R.id.tv_mission_selector);

        tvMissionState =
                findViewById(R.id.tv_mission_state);

        tvGlobalProgress =
                findViewById(R.id.tv_global_progress);


        // --------------------------------------------------------
        // Télémétrie
        // --------------------------------------------------------

        tvTelemAltitude =
                findViewById(R.id.tv_telemetry_altitude);

        tvTelemSpeed =
                findViewById(R.id.tv_telemetry_speed);

        tvTelemBattery =
                findViewById(R.id.tv_telemetry_battery);

        tvTelemGps =
                findViewById(R.id.tv_telemetry_gps);

        tvTelemFlightMode =
                findViewById(R.id.tv_telemetry_flightmode);

        tvTelemMotors =
                findViewById(R.id.tv_telemetry_motors);

        tvTelemAlert =
                findViewById(R.id.tv_telemetry_alert);


        // --------------------------------------------------------
        // Sécurité
        // --------------------------------------------------------

        tvSafetyDrone =
                findViewById(R.id.tv_safety_drone);

        tvSafetyRc =
                findViewById(R.id.tv_safety_rc);

        tvSafetyGps =
                findViewById(R.id.tv_safety_gps);

        tvSafetyHome =
                findViewById(R.id.tv_safety_home);

        tvSafetyBattery =
                findViewById(R.id.tv_safety_battery);

        tvDurationValue =
                findViewById(R.id.tv_duration_value);

        tvDurationStatus =
                findViewById(R.id.tv_duration_status);

        tvDurationAction =
                findViewById(R.id.tv_duration_action);


        // --------------------------------------------------------
        // Logs / carte
        // --------------------------------------------------------

        tabLayout =
                findViewById(R.id.tab_layout);

        mapContainer =
                findViewById(R.id.map_container);

        tvMapNoPosition =
                findViewById(R.id.tv_map_no_position);


        // ========================================================
        // FPV
        // ========================================================

        installFpvPanel(
                savedInstanceState
        );


        // --------------------------------------------------------
        // Icônes
        // --------------------------------------------------------

        setupMissionPageIcons();


        // --------------------------------------------------------
        // Logs
        // --------------------------------------------------------

        tvLogs.setTextColor(
                ContextCompat.getColor(
                        this,
                        R.color.dp_console_text
                )
        );

        tvLogs.setTextSize(12f);
        tvLogs.setLineSpacing(0f, 1.12f);


        // --------------------------------------------------------
        // Paramètres reçus depuis MainActivity
        // --------------------------------------------------------

        missionAltitudeM =
                getIntent().getFloatExtra(
                        "altitude_m",
                        FlightSafetyConfig.PROD_DEFAULT_ALTITUDE_M
                );

        missionSpeedMs =
                getIntent().getFloatExtra(
                        "speed_ms",
                        FlightSafetyConfig.PROD_DEFAULT_SPEED_MS
                );

        String modeStr =
                getIntent().getStringExtra(
                        "flight_mode"
                );

        if (modeStr != null) {

            try {
                flightMode =
                        FlightSafetyConfig.FlightMode.valueOf(
                                modeStr
                        );

            } catch (IllegalArgumentException ignored) {
            }
        }


        sessionName =
                getIntent().getStringExtra(
                        "session_name"
                );

        if (sessionName == null) {
            sessionName =
                    "Session_sans_nom";
        }

        photoFolderName =
                getIntent().getStringExtra(
                        "photo_folder_name"
                );

        if (photoFolderName == null) {
            photoFolderName = "";
        }

        log(
                photoFolderName.isEmpty()
                        ? "Dossier photos : non défini"
                        : "Dossier photos (classement/export) : " + photoFolderName
        );

        photoGeoCoordinator = new PhotoGeoCoordinator(
                this,
                telemetryMonitor,
                sessionName,
                this::log
        );


        // --------------------------------------------------------
        // Validation altitude / vitesse
        // --------------------------------------------------------

        FlightSafetyConfig.ValidationResult altCheck =
                FlightSafetyConfig.validateAltitude(
                        missionAltitudeM
                );

        if (!altCheck.valid) {
            missionAltitudeM =
                    FlightSafetyConfig.clampAltitude(
                            missionAltitudeM
                    );
        }


        FlightSafetyConfig.ValidationResult speedCheck =
                FlightSafetyConfig.validateSpeed(
                        missionSpeedMs
                );

        if (!speedCheck.valid) {
            missionSpeedMs =
                    FlightSafetyConfig.clampSpeed(
                            missionSpeedMs
                    );
        }


        // --------------------------------------------------------
        // Waypoints
        // --------------------------------------------------------

        List<Waypoint> loadedWaypoints =
                MissionDataHolder
                        .getInstance()
                        .getWaypoints();


        rawWaypoints.clear();

        if (loadedWaypoints != null) {
            rawWaypoints.addAll(
                    loadedWaypoints
            );
        }


        totalWaypointsAll =
                rawWaypoints.size();


        /*
         * Important :
         * division uniquement technique DJI.
         *
         * Ce découpage ne dépend jamais
         * du niveau de batterie.
         */
        allMissions =
                segmentMissions(
                        rawWaypoints,
                        FlightSafetyConfig
                                .MAX_WAYPOINTS_PER_DJI_MISSION
                );


        initMissionStatesAndSelection();


        log(
                "Zone — "
                        + totalWaypointsAll
                        + " waypoints totaux"
        );

        log(
                "Mission complète conservée. "
                        + "Estimation détaillée en attente : "
                        + "Home Point + batterie + température + vent..."
        );

        log(
                "Mode : "
                        + flightMode
                        + " | Altitude : "
                        + (int) missionAltitudeM
                        + "m | Vitesse : "
                        + missionSpeedMs
                        + " m/s"
        );


        if (flightMode
                == FlightSafetyConfig.FlightMode.TEST) {

            log(
                    "MODE TEST — vol de validation. "
                            + "Restez prêt à reprendre le contrôle manuel."
            );
        }


        log(
                "Les flèches changent uniquement de bloc technique DJI ; "
                        + "elles ne représentent pas un découpage batterie."
        );

        log(
                "──────────────────────────────"
        );


        // --------------------------------------------------------
        // Boutons
        // --------------------------------------------------------

        btnUpload.setOnClickListener(
                v -> confirmBeforeUpload()
        );

        btnStop.setOnClickListener(
                v -> stopMission()
        );

        btnSimulate.setOnClickListener(
                v -> startMockSimulation()
        );

        btnRth.setOnClickListener(
                v -> confirmAndTriggerRTH()
        );

        btnExport.setOnClickListener(
                v -> exportLogsAndGeoJsonToFiles()
        );


        if (btnViewPhotos != null) {

            btnViewPhotos.setOnClickListener(
                    v -> onViewPhotosClicked()
            );
        }


        btnMissionPrev.setOnClickListener(
                v -> selectMission(
                        selectedMissionIndex - 1
                )
        );

        btnMissionNext.setOnClickListener(
                v -> selectMission(
                        selectedMissionIndex + 1
                )
        );


        btnStop.setEnabled(false);


        // --------------------------------------------------------
        // Tabs Logs / Carte
        // --------------------------------------------------------

        final boolean splitMissionLayout =
                findViewById(R.id.mission_split_root) != null;

        if (tabLayout != null) {
            tabLayout.addOnTabSelectedListener(
                    new TabLayout.OnTabSelectedListener() {

                        @Override
                        public void onTabSelected(
                                TabLayout.Tab tab
                        ) {

                            boolean showLogs =
                                    tab.getPosition() == 0;

                            if (splitMissionLayout) {

                                /*
                                 * Tablette paysage 70/30 :
                                 * la carte occupe toujours les 70 % gauche.
                                 */
                                mapContainer.setVisibility(View.VISIBLE);
                                scrollView.setVisibility(
                                        showLogs ? View.VISIBLE : View.GONE
                                );

                            } else {

                                /*
                                 * Téléphone / tablette portrait :
                                 * les onglets conservent leur comportement classique.
                                 */
                                scrollView.setVisibility(
                                        showLogs ? View.VISIBLE : View.GONE
                                );

                                mapContainer.setVisibility(
                                        showLogs ? View.GONE : View.VISIBLE
                                );
                            }
                        }

                        @Override
                        public void onTabUnselected(
                                TabLayout.Tab tab
                        ) {
                        }

                        @Override
                        public void onTabReselected(
                                TabLayout.Tab tab
                        ) {
                        }
                    }
            );
        } else {
            // Tablette paysage : la carte est permanente à gauche et les logs
            // sont permanents dans le panneau de commandes. Aucun onglet Carte.
            if (mapContainer != null) {
                mapContainer.setVisibility(View.VISIBLE);
            }
            if (scrollView != null) {
                scrollView.setVisibility(View.VISIBLE);
            }
        }

        /* État initial cohérent avec l'onglet Logs sélectionné. */
        if (splitMissionLayout) {
            mapContainer.setVisibility(View.VISIBLE);
            scrollView.setVisibility(View.VISIBLE);
        } else {
            mapContainer.setVisibility(View.GONE);
            scrollView.setVisibility(View.VISIBLE);
        }


        // --------------------------------------------------------
        // Google Map
        // --------------------------------------------------------

        SupportMapFragment mapFragment =
                (SupportMapFragment)
                        getSupportFragmentManager()
                                .findFragmentById(
                                        R.id.map_mission
                                );


        if (mapFragment != null) {

            mapFragment.getMapAsync(
                    this
            );
        }


        // --------------------------------------------------------
        // DJI mission listener
        // --------------------------------------------------------

        if (getOperator() != null) {

            getOperator().addListener(
                    missionListener
            );
        }


        // --------------------------------------------------------
        // Camera / SD
        // --------------------------------------------------------

        cameraStorageMonitor.setListener(
                cameraStorageListener
        );


        setupTelemetry();

        updateMissionSelector();
        updateSafetyPanel(lastTelemetry);
        updateMissionDurationPanel();
        updateActionAvailability();
    }


    // ============================================================
    // FPV
    // ============================================================

    private void installFpvPanel(
            Bundle savedInstanceState
    ) {

        fpvOverlayHost =
                findViewById(
                        R.id.fpv_overlay_host
                );

        btnFpvFloating =
                findViewById(
                        R.id.btn_fpv_floating
                );


        if (fpvOverlayHost == null
                || btnFpvFloating == null) {

            log(
                    "FPV : zone flottante indisponible sur ce layout."
            );

            return;
        }


        fpvPanel =
                getLayoutInflater().inflate(
                        R.layout.view_mission_fpv,
                        fpvOverlayHost,
                        false
                );


        fpvOverlayHost.addView(
                fpvPanel
        );


        textureFpv =
                fpvPanel.findViewById(
                        R.id.texture_fpv
                );

        tvFpvStatus =
                fpvPanel.findViewById(
                        R.id.tv_fpv_status
                );

        tvFpvPlaceholder =
                fpvPanel.findViewById(
                        R.id.tv_fpv_placeholder
                );

        /*
         * Au démarrage :
         *
         * - bouton flottant visible ;
         * - cadre caméra caché.
         */
        fpvPanel.setVisibility(
                View.GONE
        );


        droneVideoManager =
                new DroneVideoManager(
                        this,
                        textureFpv,

                        (state, message) -> {

                            if (isFinishing()
                                    || isDestroyed()) {

                                return;
                            }


                            if (tvFpvStatus != null) {

                                tvFpvStatus.setText(
                                        message
                                );
                            }


                            boolean live =
                                    state
                                            == DroneVideoManager
                                            .State
                                            .LIVE;


                            if (tvFpvPlaceholder != null) {

                                tvFpvPlaceholder.setVisibility(
                                        live
                                                ? View.GONE
                                                : View.VISIBLE
                                );
                            }


                            boolean enabled =
                                    droneVideoManager != null
                                            && droneVideoManager
                                            .isUserEnabled();


                            updateFloatingFpvButtonState(
                                    enabled
                            );


                            if (tvFpvStatus != null) {

                                int colorRes;

                                if (state
                                        == DroneVideoManager.State.ERROR) {

                                    colorRes =
                                            R.color.color_danger;

                                } else if (state
                                        == DroneVideoManager.State.LIVE) {

                                    colorRes =
                                            R.color.color_mission_done;

                                } else {

                                    colorRes =
                                            R.color.color_mission_pending;
                                }


                                tvFpvStatus.setTextColor(
                                        ContextCompat.getColor(
                                                MissionActivity.this,
                                                colorRes
                                        )
                                );
                            }


                            log(
                                    "FPV : "
                                            + message
                            );
                        }
                );


        /*
         * Le bouton caméra flottant est maintenant l'unique commande FPV.
         *
         * TAP :
         *   - si le FPV est arrêté -> affiche la fenêtre + active la vidéo ;
         *   - si le FPV est actif  -> coupe la vidéo + masque la fenêtre.
         *
         * DRAG : déplace uniquement le bouton, sans changer l'état FPV.
         */
        btnFpvFloating.setOnClickListener(
                view -> toggleFpvFromFloatingButton()
        );


        setupDraggableFpvButton();


        boolean restoreEnabled =
                savedInstanceState != null
                        && savedInstanceState.getBoolean(
                        SAVED_FPV_ENABLED,
                        false
                );


        if (restoreEnabled) {

            showFpvFloatingWindow();

            droneVideoManager.setUserEnabled(
                    true
            );

            updateFloatingFpvButtonState(
                    true
            );


        } else {

            droneVideoManager.setUserEnabled(
                    false
            );

            hideFpvFloatingWindow();

            updateFloatingFpvButtonState(
                    false
            );
        }
    }
    /**
     * Active/désactive le FPV uniquement depuis le bouton caméra flottant.
     * Le bouton interne sous la vidéo a été supprimé volontairement.
     */
    private void toggleFpvFromFloatingButton() {

        if (droneVideoManager == null) {
            return;
        }


        boolean enable =
                !droneVideoManager
                        .isUserEnabled();


        if (enable) {

            /*
             * Afficher d'abord la fenêtre pour que le TextureView
             * soit prêt lorsque DroneVideoManager démarre le flux.
             */
            showFpvFloatingWindow();

            droneVideoManager.setUserEnabled(
                    true
            );

        } else {

            /*
             * Couper d'abord le flux, puis masquer la fenêtre.
             * La mission DJI, la télémétrie et la carte ne sont pas affectées.
             */
            droneVideoManager.setUserEnabled(
                    false
            );

            hideFpvFloatingWindow();
        }


        updateFloatingFpvButtonState(
                enable
        );
    }


    /**
     * Met à jour l'état accessible du bouton caméra flottant.
     * Le bouton reste toujours visible afin de pouvoir réactiver le FPV.
     */
    private void updateFloatingFpvButtonState(
            boolean enabled
    ) {

        if (btnFpvFloating == null) {
            return;
        }


        btnFpvFloating.setContentDescription(
                getString(
                        enabled
                                ? R.string.mission_fpv_disable
                                : R.string.mission_fpv_enable
                )
        );

        btnFpvFloating.setActivated(
                enabled
        );

        btnFpvFloating.setVisibility(
                View.VISIBLE
        );

        btnFpvFloating.bringToFront();
    }


    private void showFpvFloatingWindow() {

        if (fpvPanel == null) {
            return;
        }


        fpvPanel.setVisibility(
                View.VISIBLE
        );


        fpvPanel.bringToFront();


        /*
         * Le bouton flottant doit toujours rester disponible,
         * même quand le cadre FPV est ouvert.
         */
        if (btnFpvFloating != null) {

            btnFpvFloating.bringToFront();
        }
    }


    private void hideFpvFloatingWindow() {

        if (fpvPanel == null) {
            return;
        }


        fpvPanel.setVisibility(
                View.GONE
        );


        if (btnFpvFloating != null) {

            btnFpvFloating.setVisibility(
                    View.VISIBLE
            );

            btnFpvFloating.bringToFront();
        }
    }
    private void setupDraggableFpvButton() {

        if (btnFpvFloating == null) {
            return;
        }


        fpvTouchSlop =
                ViewConfiguration
                        .get(this)
                        .getScaledTouchSlop();


        btnFpvFloating.setOnTouchListener(
                (view, event) -> {

                    View parentView =
                            (View) view.getParent();


                    switch (event.getActionMasked()) {

                        case MotionEvent.ACTION_DOWN:

                            fpvTouchStartRawX =
                                    event.getRawX();

                            fpvTouchStartRawY =
                                    event.getRawY();

                            fpvTouchStartX =
                                    view.getX();

                            fpvTouchStartY =
                                    view.getY();

                            fpvWasDragged =
                                    false;

                            return true;


                        case MotionEvent.ACTION_MOVE:

                            float deltaX =
                                    event.getRawX()
                                            - fpvTouchStartRawX;

                            float deltaY =
                                    event.getRawY()
                                            - fpvTouchStartRawY;


                            if (!fpvWasDragged) {

                                double distance =
                                        Math.sqrt(
                                                deltaX * deltaX
                                                        + deltaY * deltaY
                                        );


                                if (distance
                                        > fpvTouchSlop) {

                                    fpvWasDragged =
                                            true;
                                }
                            }


                            if (fpvWasDragged) {

                                float wantedX =
                                        fpvTouchStartX
                                                + deltaX;

                                float wantedY =
                                        fpvTouchStartY
                                                + deltaY;


                                float maxX =
                                        Math.max(
                                                0f,
                                                parentView.getWidth()
                                                        - view.getWidth()
                                        );

                                float maxY =
                                        Math.max(
                                                0f,
                                                parentView.getHeight()
                                                        - view.getHeight()
                                        );


                                float finalX =
                                        Math.max(
                                                0f,
                                                Math.min(
                                                        wantedX,
                                                        maxX
                                                )
                                        );

                                float finalY =
                                        Math.max(
                                                0f,
                                                Math.min(
                                                        wantedY,
                                                        maxY
                                                )
                                        );


                                view.setX(
                                        finalX
                                );

                                view.setY(
                                        finalY
                                );
                            }


                            return true;


                        case MotionEvent.ACTION_UP:

                            if (!fpvWasDragged) {

                                view.performClick();
                            }

                            return true;


                        case MotionEvent.ACTION_CANCEL:

                            return true;


                        default:

                            return false;
                    }
                }
        );
    }

    // ============================================================
    // CARTE
    // ============================================================

    private android.graphics.Bitmap
    createDroneMarkerBitmap() {

        int sizeDp = 28;

        float density =
                getResources()
                        .getDisplayMetrics()
                        .density;

        int sizePx =
                (int) (sizeDp * density);


        android.graphics.Bitmap bitmap =
                android.graphics.Bitmap.createBitmap(
                        sizePx,
                        sizePx,
                        android.graphics.Bitmap.Config.ARGB_8888
                );


        android.graphics.Canvas canvas =
                new android.graphics.Canvas(
                        bitmap
                );


        float centerX =
                sizePx / 2f;

        float centerY =
                sizePx / 2f;

        float outerRadius =
                sizePx / 2f - 2f;

        float innerRadius =
                outerRadius * 0.7f;


        android.graphics.Paint whiteRing =
                new android.graphics.Paint();

        whiteRing.setColor(
                Color.WHITE
        );

        whiteRing.setAntiAlias(true);


        canvas.drawCircle(
                centerX,
                centerY,
                outerRadius,
                whiteRing
        );


        android.graphics.Paint redDot =
                new android.graphics.Paint();

        redDot.setColor(
                Color.parseColor(
                        "#D32F2F"
                )
        );

        redDot.setAntiAlias(true);


        canvas.drawCircle(
                centerX,
                centerY,
                innerRadius,
                redDot
        );


        return bitmap;
    }


    @Override
    public void onMapReady(
            GoogleMap googleMap
    ) {

        mMap = googleMap;
        mapReady = true;


        List<LatLng> polygon =
                MissionDataHolder
                        .getInstance()
                        .getPolygon();


        if (polygon != null
                && polygon.size() >= 3) {

            mMap.addPolygon(
                    new PolygonOptions()
                            .addAll(polygon)
                            .strokeColor(Color.RED)
                            .strokeWidth(3f)
                            .fillColor(
                                    Color.argb(
                                            40,
                                            255,
                                            0,
                                            0
                                    )
                            )
            );
        }


        drawWaypointsForSelectedMission();


        droneMarker =
                mMap.addMarker(
                        new MarkerOptions()
                                .position(
                                        new LatLng(
                                                0,
                                                0
                                        )
                                )
                                .title("Drone")
                                .icon(
                                        BitmapDescriptorFactory
                                                .fromBitmap(
                                                        createDroneMarkerBitmap()
                                                )
                                )
                                .anchor(
                                        0.5f,
                                        0.5f
                                )
                                .zIndex(10f)
                                .visible(false)
                );


        droneTrail =
                mMap.addPolyline(
                        new PolylineOptions()
                                .color(
                                        Color.parseColor(
                                                "#1565C0"
                                        )
                                )
                                .width(5f)
                );


        if (polygon != null
                && polygon.size() >= 3) {

            LatLngBounds.Builder boundsBuilder =
                    new LatLngBounds.Builder();


            for (LatLng p : polygon) {

                boundsBuilder.include(
                        p
                );
            }


            try {

                mMap.moveCamera(
                        CameraUpdateFactory
                                .newLatLngBounds(
                                        boundsBuilder.build(),
                                        60
                                )
                );

            } catch (IllegalStateException ignored) {
            }
        }
    }


    private void drawWaypointsForSelectedMission() {

        if (!mapReady
                || allMissions.isEmpty()
                || selectedMissionIndex < 0
                || selectedMissionIndex >= allMissions.size()
                || allMissions
                .get(selectedMissionIndex)
                .isEmpty()) {

            return;
        }


        clearWaypointMapMarkers();


        List<Waypoint> current =
                allMissions.get(
                        selectedMissionIndex
                );


        for (int i = 0;
             i < current.size();
             i++) {

            Waypoint wp =
                    current.get(i);


            LatLng pos =
                    new LatLng(
                            wp.coordinate.getLatitude(),
                            wp.coordinate.getLongitude()
                    );


            Marker marker =
                    mMap.addMarker(
                            new MarkerOptions()
                                    .position(pos)
                                    .title(
                                            "WP " + i
                                    )
                                    .icon(
                                            BitmapDescriptorFactory
                                                    .defaultMarker(
                                                            BitmapDescriptorFactory
                                                                    .HUE_GREEN
                                                    )
                                    )
                                    .anchor(
                                            0.5f,
                                            0.5f
                                    )
                    );


            if (marker != null) {

                waypointMapMarkers.add(
                        marker
                );
            }
        }
    }


    private void clearWaypointMapMarkers() {

        for (Marker marker
                : waypointMapMarkers) {

            marker.remove();
        }

        waypointMapMarkers.clear();
    }


    private void updateDronePositionOnMap(
            FlightTelemetryMonitor.TelemetrySnapshot snap
    ) {

        if (!mapReady) {
            return;
        }


        if (!snap.hasValidPosition) {

            tvMapNoPosition.setVisibility(
                    View.VISIBLE
            );

            return;
        }


        tvMapNoPosition.setVisibility(
                View.GONE
        );


        LatLng pos =
                new LatLng(
                        snap.latitude,
                        snap.longitude
                );


        if (droneMarker != null) {

            droneMarker.setPosition(
                    pos
            );

            droneMarker.setVisible(
                    true
            );
        }


        droneTrailPoints.add(
                pos
        );


        if (droneTrail != null) {

            droneTrail.setPoints(
                    droneTrailPoints
            );
        }


        if (!mapCameraCenteredOnce) {

            mapCameraCenteredOnce =
                    true;


            mMap.animateCamera(
                    CameraUpdateFactory
                            .newLatLngZoom(
                                    pos,
                                    17
                            )
            );
        }
    }


    private void resetDroneTrail() {

        droneTrailPoints.clear();


        if (droneTrail != null) {

            droneTrail.setPoints(
                    droneTrailPoints
            );
        }
    }


    // ============================================================
    // LIFECYCLE
    // ============================================================

    @Override
    protected void onResume() {

        super.onResume();


        telemetryMonitor.attach();

        telemetryMonitor
                .attachBatteryCallback();

        cameraStorageMonitor.attach();

        if (photoGeoCoordinator != null) {
            photoGeoCoordinator.attach();
        }


        if (droneVideoManager != null) {

            droneVideoManager.onResume();
        }
    }


    @Override
    protected void onPause() {

        super.onPause();


        /*
         * Le FPV est libéré lorsque l'écran Mission
         * n'est plus visible.
         *
         * La mission DJI n'est PAS arrêtée.
         */
        if (droneVideoManager != null) {

            droneVideoManager.onPause();
        }


        /*
         * Les protections batterie / télémétrie restent
         * actives pendant une mission réelle.
         */
        if (!isMissionOrSimulationActive()) {

            telemetryMonitor.detach();

            telemetryMonitor
                    .detachBatteryCallback();

            cameraStorageMonitor.detach();

            if (photoGeoCoordinator != null) {
                photoGeoCoordinator.detach();
            }
        }
    }


    @Override
    protected void onDestroy() {

        super.onDestroy();


        if (getOperator() != null) {

            getOperator().removeListener(
                    missionListener
            );
        }


        if (droneVideoManager != null) {

            droneVideoManager.release();

            droneVideoManager = null;
        }


        telemetryMonitor.detach();

        telemetryMonitor
                .detachBatteryCallback();

        telemetryMonitor.removeListener(
                telemetryListener
        );


        cameraStorageMonitor.detach();

        cameraStorageMonitor.setListener(
                null
        );

        if (photoGeoCoordinator != null) {
            photoGeoCoordinator.release();
            photoGeoCoordinator = null;
        }


        persistenceExecutor.shutdown();
    }


    @Override
    protected void onSaveInstanceState(
            Bundle outState
    ) {

        if (droneVideoManager != null) {

            outState.putBoolean(
                    SAVED_FPV_ENABLED,
                    droneVideoManager
                            .isUserEnabled()
            );
        }


        super.onSaveInstanceState(
                outState
        );
    }


    private boolean isMissionOrSimulationActive() {

        return missionCommandInProgress
                || simulationRunning
                || btnStop.isEnabled();
    }


    // ============================================================
    // TÉLÉMÉTRIE
    // ============================================================

    private final FlightTelemetryMonitor.TelemetryListener
            telemetryListener =
            new FlightTelemetryMonitor.TelemetryListener() {

                @Override
                public void onTelemetryUpdate(
                        FlightTelemetryMonitor.TelemetrySnapshot snap
                ) {

                    handleConnectionHealth(
                            snap
                    );


                    if (snap.connectionOnly) {

                        updateSafetyPanel(
                                snap
                        );

                        updateActionAvailability();

                        return;
                    }


                    lastTelemetry =
                            snap;


                    showBatteryChangePromptIfNeeded(
                            snap
                    );


                    maybeBuildBatteryPlan(
                            snap
                    );


                    if (snap.isGoingHome
                            && isMissionOrSimulationActive()
                            && !simulationRunning
                            && !recoveryPending) {

                        beginRecovery(
                                MissionRecoveryManager
                                        .InterruptionReason
                                        .DJI_GO_HOME,

                                "Retour Home DJI détecté pendant la mission"
                        );
                    }


                    tvTelemAltitude.setText(
                            String.format(
                                    Locale.FRANCE,
                                    "%.1f m",
                                    snap.altitudeM
                            )
                    );


                    tvTelemSpeed.setText(
                            String.format(
                                    Locale.FRANCE,
                                    "%.1f m/s",
                                    snap.horizontalSpeedMs
                            )
                    );


                    tvTelemBattery.setText(
                            snap.batteryPercent >= 0
                                    ? snap.batteryPercent
                                      + " %"
                                    : "?"
                    );


                    tvTelemGps.setText(
                            snap.gpsSatelliteCount >= 0
                                    ? snap.gpsSatelliteCount
                                      + " sats"
                                    : "?"
                    );


                    tvTelemFlightMode.setText(
                            snap.flightModeString
                    );


                    tvTelemMotors.setText(
                            snap.motorsOn
                                    ? (
                                    snap.isFlying
                                    ? "EN VOL"
                                    : "ARMÉS"
                            )
                                    : "ARRÊTÉS"
                    );


                    if (snap.batteryPercent >= 0) {

                        if (snap.batteryPercent
                                <= snap.dynamicRthTriggerPercent

                                || snap.batteryThresholdBehavior
                                == BatteryThresholdBehavior
                                .GO_HOME

                                || snap.batteryThresholdBehavior
                                == BatteryThresholdBehavior
                                .LAND_IMMEDIATELY) {


                            tvTelemBattery.setTextColor(
                                    ContextCompat.getColor(
                                            MissionActivity.this,
                                            R.color.color_danger
                                    )
                            );


                        } else if (snap.batteryPercent
                                <= FlightSafetyConfig
                                .BATTERY_LOW_WARNING_PERCENT) {


                            tvTelemBattery.setTextColor(
                                    ContextCompat.getColor(
                                            MissionActivity.this,
                                            R.color.color_warning
                                    )
                            );


                        } else {


                            tvTelemBattery.setTextColor(
                                    ContextCompat.getColor(
                                            MissionActivity.this,
                                            R.color.color_telemetry_text
                                    )
                            );
                        }
                    }


                    if (snap.batteryThresholdBehavior
                            == BatteryThresholdBehavior
                            .LAND_IMMEDIATELY) {


                        tvTelemAlert.setVisibility(
                                View.VISIBLE
                        );

                        tvTelemAlert.setText(
                                "DJI demande un atterrissage immédiat — "
                                        + "ne poursuivez pas la mission"
                        );


                    } else if (snap.isGoingHome

                            || snap.batteryThresholdBehavior
                            == BatteryThresholdBehavior.GO_HOME

                            || snap.djiAircraftShouldGoHome) {


                        tvTelemAlert.setVisibility(
                                View.VISIBLE
                        );

                        tvTelemAlert.setText(
                                "Retour Home requis / en cours"
                        );


                    } else if (snap.windWarningLevel >= 2) {


                        tvTelemAlert.setVisibility(
                                View.VISIBLE
                        );

                        tvTelemAlert.setText(
                                "Vent fort DJI niveau 2 — "
                                        + "mission automatique déconseillée"
                        );


                    } else if (snap.batteryPercent >= 0
                            && snap.batteryPercent
                            <= snap.dynamicRthTriggerPercent) {


                        tvTelemAlert.setVisibility(
                                View.VISIBLE
                        );

                        tvTelemAlert.setText(
                                "Réserve retour atteinte — batterie "
                                        + snap.batteryPercent
                                        + "% / seuil "
                                        + snap.dynamicRthTriggerPercent
                                        + "%"
                        );


                    } else if (snap.gpsSignalWeak) {


                        tvTelemAlert.setVisibility(
                                View.VISIBLE
                        );

                        tvTelemAlert.setText(
                                "Signal GPS faible ("
                                        + snap.gpsSatelliteCount
                                        + " satellites) — précision réduite"
                        );


                    } else if (snap.windWarningLevel == 1) {


                        tvTelemAlert.setVisibility(
                                View.VISIBLE
                        );

                        tvTelemAlert.setText(
                                "Avertissement vent DJI niveau 1 — "
                                        + "marge énergétique augmentée"
                        );


                    } else {

                        tvTelemAlert.setVisibility(
                                View.GONE
                        );
                    }


                    updateSafetyPanel(
                            snap
                    );

                    updateMissionDurationPanel();

                    updateActionAvailability();

                    updateDronePositionOnMap(
                            snap
                    );
                }


                @Override
                public void onSafetyReturnRequired(
                        String reason,
                        FlightTelemetryMonitor.SafetyReturnCause cause
                ) {

                    MissionRecoveryManager.InterruptionReason
                            mappedReason;


                    switch (cause) {

                        case CRITICAL_BATTERY:

                            mappedReason =
                                    MissionRecoveryManager
                                            .InterruptionReason
                                            .CRITICAL_BATTERY;

                            break;


                        case DJI_GO_HOME:

                            mappedReason =
                                    MissionRecoveryManager
                                            .InterruptionReason
                                            .DJI_GO_HOME;

                            break;


                        case DYNAMIC_RESERVE:

                        default:

                            mappedReason =
                                    MissionRecoveryManager
                                            .InterruptionReason
                                            .LOW_BATTERY;

                            break;
                    }


                    requestSafetyReturn(
                            reason,
                            mappedReason
                    );
                }


                @Override
                public void onAutoRTHTriggered(
                        String reason
                ) {

                    if (isMissionOrSimulationActive()
                            && !simulationRunning) {

                        beginRecovery(
                                MissionRecoveryManager
                                        .InterruptionReason
                                        .CRITICAL_BATTERY,

                                reason
                        );
                    }


                    missionStoppedByUser =
                            true;

                    missionCommandInProgress =
                            false;


                    log(
                            reason
                    );


                    tvTelemAlert.setVisibility(
                            View.VISIBLE
                    );

                    tvTelemAlert.setText(
                            reason
                    );


                    btnStop.setEnabled(
                            false
                    );


                    updateMissionSelector();

                    updateActionAvailability();


                    log(reason);
                }


                @Override
                public void onLowBatteryWarning(
                        int percent
                ) {

                    log(
                            "Batterie faible ("
                                    + percent
                                    + "%) — seuil de changement à "
                                    + FlightSafetyConfig
                                    .BATTERY_CHANGE_THRESHOLD_PERCENT
                                    + "%"
                    );


                    log("Batterie " + percent + "% — surveillance renforcée avant "
                            + FlightSafetyConfig.BATTERY_CHANGE_THRESHOLD_PERCENT + "%");
                }
            };


    private void setupTelemetry() {

        telemetryMonitor.addListener(
                telemetryListener
        );

        telemetryMonitor
                .resetFailsafeFlags();
    }


    // ============================================================
    // UI / SAFETY
    // ============================================================

    private int dpToPx(
            int dp
    ) {

        return Math.round(
                dp
                        * getResources()
                        .getDisplayMetrics()
                        .density
        );
    }


    /**
     * Affiche une icône de taille contrôlée à gauche d'un TextView.
     *
     * IMPORTANT :
     * - compatible PNG / WebP / VectorDrawable ;
     * - la taille du fichier source n'influence plus la taille écran ;
     * - aucune teinte automatique n'est appliquée ;
     * - les couleurs originales des nouvelles icônes sont conservées.
     */
    private void setStartIcon(
            TextView view,
            int drawableRes,
            int sizeDp
    ) {

        if (view == null) {
            return;
        }


        Drawable drawable =
                AppCompatResources.getDrawable(
                        this,
                        drawableRes
                );


        if (drawable == null) {
            return;
        }


        drawable =
                drawable.mutate();


        int sizePx =
                dpToPx(
                        sizeDp
                );


        drawable.setBounds(
                0,
                0,
                sizePx,
                sizePx
        );


        /*
         * Ne pas utiliser
         * setCompoundDrawablesRelativeWithIntrinsicBounds().
         *
         * Avec un PNG 1024x1024, cette ancienne méthode pouvait
         * agrandir énormément le TextView.
         */
        view.setCompoundDrawablesRelative(
                drawable,
                null,
                null,
                null
        );


        view.setCompoundDrawablePadding(
                dpToPx(10)
        );


        /*
         * Conserver les vraies couleurs du PNG / VectorDrawable.
         */
        view.setCompoundDrawableTintList(
                null
        );
    }


    /**
     * Centralise les dimensions d'affichage des icônes Mission.
     *
     * Aucun accès DJI.
     * Aucun état de mission modifié.
     */
    private void setupMissionPageIcons() {

        // En-tête
        setStartIcon(
                tvStatus,
                R.drawable.ic_mission_flag,
                26
        );


        // Sécurité
        setStartIcon(
                tvSafetyDrone,
                R.drawable.ic_drone_status,
                26
        );

        setStartIcon(
                tvSafetyRc,
                R.drawable.ic_remote_control,
                26
        );

        setStartIcon(
                tvSafetyGps,
                R.drawable.ic_gps_fixed_status,
                26
        );

        setStartIcon(
                tvSafetyHome,
                R.drawable.ic_home,
                26
        );

        setStartIcon(
                tvSafetyBattery,
                R.drawable.ic_battery_status,
                26
        );


        // Autonomie
        setStartIcon(
                tvDurationValue,
                R.drawable.ic_schedule_status,
                26
        );

        setStartIcon(
                tvDurationStatus,
                R.drawable.ic_shield_status,
                26
        );

        setStartIcon(
                tvDurationAction,
                R.drawable.ic_route_status,
                24
        );


        // Bloc technique DJI
        setStartIcon(
                tvMissionState,
                R.drawable.ic_mission_flag,
                24
        );

        setStartIcon(
                tvGlobalProgress,
                R.drawable.ic_progress_status,
                22
        );


        // Télémétrie
        setStartIcon(
                tvTelemAltitude,
                R.drawable.ic_altitude_status,
                22
        );

        setStartIcon(
                tvTelemSpeed,
                R.drawable.ic_speed_status,
                22
        );

        setStartIcon(
                tvTelemBattery,
                R.drawable.ic_battery_status,
                22
        );

        setStartIcon(
                tvTelemGps,
                R.drawable.ic_gps_fixed_status,
                22
        );

        setStartIcon(
                tvTelemFlightMode,
                R.drawable.ic_flight_mode_status,
                22
        );

        setStartIcon(
                tvTelemMotors,
                R.drawable.ic_motor_status,
                22
        );


        // Carte
        setStartIcon(
                tvMapNoPosition,
                R.drawable.ic_location_off_status,
                24
        );
    }


    /**
     * Met à jour uniquement le texte et sa couleur.
     *
     * L'icône conserve ses couleurs originales.
     */
    private void setSafetyItem(
            TextView view,
            String text,
            int colorRes
    ) {

        if (view == null) {
            return;
        }


        int color =
                ContextCompat.getColor(
                        this,
                        colorRes
                );


        view.setText(
                text
        );


        view.setTextColor(
                color
        );


        /*
         * IMPORTANT :
         * ne pas appliquer de ColorStateList au drawable.
         *
         * Sinon l'image personnalisée serait transformée
         * en silhouette rouge / verte / grise.
         */
    }


    private String prettyModelName(
            String rawName
    ) {

        if (rawName == null
                || rawName.trim().isEmpty()
                || "?".equals(rawName)) {

            return "?";
        }


        return rawName.replace(
                '_',
                ' '
        );
    }


    private void updateSafetyPanel(
            FlightTelemetryMonitor.TelemetrySnapshot snap
    ) {

        if (snap == null) {
            return;
        }


        if (snap.droneConnected) {

            setSafetyItem(
                    tvSafetyDrone,

                    "Drone : "
                            + prettyModelName(
                            snap.droneModelName
                    )
                            + " connecté",

                    R.color.color_mission_done
            );

        } else {

            setSafetyItem(
                    tvSafetyDrone,
                    "Drone : non connecté",
                    R.color.color_danger
            );
        }


        setSafetyItem(
                tvSafetyRc,

                snap.remoteControllerConnected
                        ? "Télécommande : connectée"
                        : "Télécommande : non connectée",

                snap.remoteControllerConnected
                        ? R.color.color_mission_done
                        : R.color.color_danger
        );


        if (snap.connectionOnly
                && snap.connectionHealth
                != FlightTelemetryMonitor
                .ConnectionHealth
                .CONNECTED) {


            String suffix =
                    snap.connectionHealth
                            == FlightTelemetryMonitor
                            .ConnectionHealth
                            .TELEMETRY_STALE

                            ? " — télémétrie interrompue"

                            : " — reconnexion DJI en cours";


            setSafetyItem(
                    tvSafetyGps,
                    "GPS : indisponible" + suffix,
                    R.color.color_telemetry_label
            );


            setSafetyItem(
                    tvSafetyHome,
                    "Home Point : indisponible" + suffix,
                    R.color.color_telemetry_label
            );


            setSafetyItem(
                    tvSafetyBattery,
                    "Batterie : en attente de données fraîches"
                            + suffix,
                    R.color.color_telemetry_label
            );


            return;
        }


        if (!snap.droneConnected) {

            setSafetyItem(
                    tvSafetyGps,
                    "GPS : indisponible — drone non connecté",
                    R.color.color_telemetry_label
            );


            setSafetyItem(
                    tvSafetyHome,
                    "Home Point : indisponible — drone non connecté",
                    R.color.color_telemetry_label
            );


            setSafetyItem(
                    tvSafetyBattery,
                    "Batterie : indisponible — drone non connecté",
                    R.color.color_telemetry_label
            );


            return;
        }


        int sats =
                snap.gpsSatelliteCount;


        if (sats < 0) {

            setSafetyItem(
                    tvSafetyGps,
                    "GPS : donnée indisponible",
                    R.color.color_telemetry_label
            );


        } else if (snap.gpsSignalWeak
                || sats
                < FlightSafetyConfig
                .MIN_GPS_SATELLITES_FOR_MISSION) {


            setSafetyItem(
                    tvSafetyGps,

                    "GPS : "
                            + sats
                            + " satellite(s) — "
                            + String.valueOf(
                            snap.gpsSignalLevel
                    )
                            + " — insuffisant",

                    R.color.color_danger
            );


        } else if (sats
                < FlightSafetyConfig
                .GPS_COMFORT_SATELLITES) {


            setSafetyItem(
                    tvSafetyGps,

                    "GPS : "
                            + sats
                            + " satellites — "
                            + String.valueOf(
                            snap.gpsSignalLevel
                    )
                            + " — acceptable",

                    R.color.color_warning
            );


        } else {


            setSafetyItem(
                    tvSafetyGps,

                    "GPS : "
                            + sats
                            + " satellites — "
                            + String.valueOf(
                            snap.gpsSignalLevel
                    )
                            + " — bon",

                    R.color.color_mission_done
            );
        }


        setSafetyItem(
                tvSafetyHome,

                snap.homePointSet
                        ? "Home Point : enregistré"
                        : "Home Point : non enregistré",

                snap.homePointSet
                        ? R.color.color_mission_done
                        : R.color.color_danger
        );


        if (snap.batteryPercent < 0) {

            setSafetyItem(
                    tvSafetyBattery,
                    "Batterie : donnée indisponible",
                    R.color.color_telemetry_label
            );

            return;
        }


        StringBuilder batteryTextBuilder =
                new StringBuilder();


        batteryTextBuilder
                .append("Batterie : ")
                .append(
                        snap.batteryPercent
                )
                .append("%")
                .append(" — seuil RTH ")
                .append(
                        snap.dynamicRthTriggerPercent
                )
                .append("%");


        if (!Float.isNaN(
                snap.batteryTemperatureC
        )) {

            batteryTextBuilder
                    .append(" — ")
                    .append(
                            String.format(
                                    Locale.FRANCE,
                                    "%.1f °C",
                                    snap.batteryTemperatureC
                            )
                    );
        }


        if (snap.batteryVoltageMv > 0) {

            batteryTextBuilder
                    .append(" — ")
                    .append(
                            String.format(
                                    Locale.FRANCE,
                                    "%.2f V",
                                    snap.batteryVoltageMv
                                            / 1000.0
                            )
                    );
        }


        if (snap.batteryCapacityHealthPercent
                >= 0) {

            batteryTextBuilder
                    .append(" — santé capacité ")
                    .append(
                            String.format(
                                    Locale.FRANCE,
                                    "%.0f%%",
                                    snap.batteryCapacityHealthPercent
                            )
                    );
        }


        if (snap.cellImbalanceMv >= 0) {

            batteryTextBuilder
                    .append(" — Δcell ")
                    .append(
                            snap.cellImbalanceMv
                    )
                    .append(" mV");
        }


        String batteryText =
                batteryTextBuilder.toString();


        if (snap.batteryPercent
                <= snap.dynamicRthTriggerPercent

                || snap.batteryThresholdBehavior
                == BatteryThresholdBehavior.GO_HOME

                || snap.batteryThresholdBehavior
                == BatteryThresholdBehavior
                .LAND_IMMEDIATELY) {


            setSafetyItem(
                    tvSafetyBattery,

                    batteryText
                            + " — retour/atterrissage prioritaire",

                    R.color.color_danger
            );


        } else if (snap.batteryPercent
                <= FlightSafetyConfig
                .BATTERY_LOW_WARNING_PERCENT) {


            setSafetyItem(
                    tvSafetyBattery,

                    batteryText
                            + " — marge réduite",

                    R.color.color_warning
            );


        } else {


            setSafetyItem(
                    tvSafetyBattery,
                    batteryText,
                    R.color.color_mission_done
            );
        }
    }


    // ============================================================
    // PANEL DURÉE / BATTERIES
    // ============================================================

    private void updateMissionDurationPanel() {

        if (!batteryPlanReady
                || batteryPlan == null) {


            if (tvDurationValue != null) {

                tvDurationValue.setText(
                        "Estimation détaillée : en attente"
                );
            }


            if (tvDurationStatus != null) {

                tvDurationStatus.setText(
                        "La mission reste complète ; "
                                + "l'estimation détaillée sera affinée "
                                + "avec les données DJI."
                );


                tvDurationStatus.setTextColor(
                        ContextCompat.getColor(
                                this,
                                R.color.color_warning
                        )
                );
            }


            if (tvDurationAction != null) {

                tvDurationAction.setVisibility(
                        View.VISIBLE
                );


                tvDurationAction.setText(
                        "Aucun découpage batterie n'est effectué. "
                                + "Avant le vol, DronePlanner attend Home Point, "
                                + "capacité batterie, température et vent."
                );


                tvDurationAction.setTextColor(
                        ContextCompat.getColor(
                                this,
                                R.color.color_telemetry_text
                        )
                );
            }


            return;
        }


        BatteryMissionPlanner.SegmentEstimate
                technicalEstimate =
                getSelectedBatteryEstimate();


        String totalDuration =
                batteryPlan.formatTotalDuration();


        int batteryCount =
                Math.max(
                        1,
                        batteryPlan.estimatedBatteryCount
                );


        tvDurationValue.setText(
                "Mission complète : ~"
                        + totalDuration
                        + " — "
                        + batteryCount
                        + " batterie(s) estimée(s)"
        );


        if (lastTelemetry.batteryPercent < 0) {


            setSafetyItem(
                    tvDurationStatus,

                    "Batterie réelle indisponible — "
                            + "départ bloqué jusqu'au pré-vol",

                    R.color.color_telemetry_text
            );


        } else if (lastTelemetry.batteryPercent
                <= FlightSafetyConfig
                .BATTERY_CHANGE_THRESHOLD_PERCENT) {


            setSafetyItem(
                    tvDurationStatus,

                    "Batterie à "
                            + lastTelemetry.batteryPercent
                            + "% — remplacement requis avant départ",

                    R.color.color_danger
            );


        } else if (lastTelemetry.batteryPercent
                <= lastTelemetry.dynamicRthTriggerPercent) {


            setSafetyItem(
                    tvDurationStatus,

                    "Batterie déjà dans la réserve de retour "
                            + "DJI/DronePlanner",

                    R.color.color_danger
            );


        } else if (lastTelemetry.windWarningLevel == 1

                || lastTelemetry.batteryPercent
                < FlightSafetyConfig
                .BATTERY_PREFERRED_START_PERCENT) {


            setSafetyItem(
                    tvDurationStatus,

                    "Départ autorisable si le reste du pré-vol est OK — "
                            + "surveillance batterie active",

                    R.color.color_warning
            );


        } else {


            setSafetyItem(
                    tvDurationStatus,

                    "Estimation disponible — "
                            + "mission non découpée selon la batterie",

                    R.color.color_mission_done
            );
        }


        StringBuilder details =
                new StringBuilder();


        details
                .append(
                        "Durée totale estimée : ~"
                )
                .append(totalDuration)

                .append(
                        "\n• Batteries estimées : "
                )
                .append(batteryCount)
                .append(" (indicatif)")

                .append(
                        "\n• Énergie totale estimée : "
                )
                .append(
                        String.format(
                                Locale.FRANCE,
                                "%.1f Wh",
                                batteryPlan
                                        .totalEstimatedEnergyWh
                        )
                )

                .append(
                        "\n• Consommation équivalente : "
                )
                .append(
                        String.format(
                                Locale.FRANCE,
                                "%.1f%%",
                                batteryPlan
                                        .totalEstimatedBatteryUsePercent
                        )
                )

                .append(
                        "\n• Seuil changement batterie : "
                )
                .append(
                        FlightSafetyConfig
                                .BATTERY_CHANGE_THRESHOLD_PERCENT
                )
                .append("%")

                .append(
                        "\n• Seuil RTH dynamique actuel : "
                )
                .append(
                        lastTelemetry
                                .dynamicRthTriggerPercent
                )
                .append("%")

                .append(
                        "\n• Besoin DJI retour actuel : "
                )
                .append(
                        lastTelemetry
                                .djiBatteryNeededToGoHomePercent
                                >= 0

                                ? lastTelemetry
                                  .djiBatteryNeededToGoHomePercent
                                  + "%"

                                : "?"
                );


        if (technicalEstimate != null) {

            details
                    .append(
                            "\n• Bloc technique DJI sélectionné : "
                    )
                    .append(
                            selectedMissionIndex + 1
                    )
                    .append("/")
                    .append(
                            allMissions.size()
                    )
                    .append(" — ")
                    .append(
                            technicalEstimate
                                    .waypointCount
                    )
                    .append(" WP — ")
                    .append(
                            technicalEstimate
                                    .formatDuration()
                    );
        }


        details
                .append(
                        "\n• Photos prévues pour l'upload actuel : "
                )
                .append(
                        getWaypointsForCurrentUpload()
                                .size()
                )

                .append(
                        "\n• microSD : "
                )
                .append(
                        lastCameraStorage != null
                                && lastCameraStorage.sdCardReady

                                ? "prête"
                                : "non prête"
                )

                .append(
                        "\n• Photos disponibles SD : "
                )
                .append(
                        lastCameraStorage != null
                                && lastCameraStorage
                                .availableCaptureCount
                                >= 0

                                ? lastCameraStorage
                                  .availableCaptureCount

                                : "?"
                );


        tvDurationAction.setVisibility(
                View.VISIBLE
        );


        tvDurationAction.setText(
                details.toString()
        );


        if (lastTelemetry.batteryPercent >= 0
                && lastTelemetry.batteryPercent
                <= FlightSafetyConfig
                .BATTERY_CHANGE_THRESHOLD_PERCENT) {


            tvDurationAction.setTextColor(
                    ContextCompat.getColor(
                            this,
                            R.color.color_danger
                    )
            );


        } else if (lastTelemetry.windWarningLevel == 1) {


            tvDurationAction.setTextColor(
                    ContextCompat.getColor(
                            this,
                            R.color.color_warning
                    )
            );


        } else {


            tvDurationAction.setTextColor(
                    ContextCompat.getColor(
                            this,
                            R.color.color_telemetry_text
                    )
            );
        }
    }


    // ============================================================
    // PREFLIGHT
    // ============================================================

    private List<String>
    buildPreflightBlockingIssues() {

        List<String> issues =
                new ArrayList<>();


        if (recoveryPending
                && lastTelemetry.isFlying) {

            issues.add(
                    "Reprise impossible tant que le drone est encore en vol"
            );
        }


        if (recoveryPending
                && lastTelemetry.isGoingHome) {

            issues.add(
                    "Reprise impossible pendant le retour Home en cours"
            );
        }


        if (allMissions.isEmpty()
                || selectedMissionIndex < 0
                || selectedMissionIndex >= allMissions.size()
                || allMissions
                .get(selectedMissionIndex)
                .isEmpty()) {


            issues.add(
                    "Aucun waypoint à exécuter"
            );

            return issues;
        }


        int requiredPhotos =
                getWaypointsForCurrentUpload()
                        .size();


        if (lastCameraStorage == null
                || !lastCameraStorage.cameraConnected) {


            issues.add(
                    "Caméra DJI non disponible"
            );


        } else if (!lastCameraStorage.sdCardDetected) {


            issues.add(
                    "Carte microSD du drone absente"
            );


        } else if (!lastCameraStorage.sdCardReady) {


            issues.add(
                    lastCameraStorage.errorMessage != null

                            ? lastCameraStorage.errorMessage

                            : "Carte microSD non prête"
            );


        } else if (lastCameraStorage
                .availableCaptureCount
                < 0) {


            issues.add(
                    "Nombre de photos disponibles sur la carte microSD inconnu"
            );


        } else if (lastCameraStorage
                .availableCaptureCount
                < requiredPhotos) {


            issues.add(
                    "Carte microSD insuffisante : "
                            + requiredPhotos
                            + " photo(s) nécessaires, "
                            + lastCameraStorage
                            .availableCaptureCount
                            + " disponible(s)"
            );
        }


        if (!lastTelemetry.droneConnected) {

            issues.add(
                    "Drone non connecté"
            );
        }


        if (!lastTelemetry.remoteControllerConnected) {

            issues.add(
                    "Télécommande non connectée"
            );
        }


        if (lastTelemetry.gpsSignalWeak

                || lastTelemetry.gpsSatelliteCount
                < FlightSafetyConfig
                .MIN_GPS_SATELLITES_FOR_MISSION) {


            issues.add(
                    "GPS DJI insuffisant : "
                            + Math.max(
                            lastTelemetry.gpsSatelliteCount,
                            0
                    )
                            + " satellite(s), niveau "
                            + String.valueOf(
                            lastTelemetry.gpsSignalLevel
                    )
            );
        }


        if (!lastTelemetry.homePointSet
                || !lastTelemetry.hasValidHomeLocation) {

            issues.add(
                    "Home Point non enregistré ou coordonnées Home indisponibles"
            );
        }


        if (!lastTelemetry.hasFreshBatteryData) {


            issues.add(
                    "Données batterie non encore rafraîchies "
                            + "après connexion/changement de batterie"
            );


        } else if (lastTelemetry.batteryPercent < 0) {


            issues.add(
                    "Batterie non disponible"
            );


        } else {


            FlightSafetyConfig.ValidationResult
                    batteryCheck =
                    FlightSafetyConfig
                            .validateBatteryStart(
                                    lastTelemetry
                                            .batteryPercent
                            );


            if (!batteryCheck.valid) {

                issues.add(
                        batteryCheck.message
                );
            }


            if (lastTelemetry.batteryPercent
                    <= lastTelemetry
                    .dynamicRthTriggerPercent) {


                issues.add(
                        "Batterie déjà dans la réserve de retour : "
                                + lastTelemetry.batteryPercent
                                + "% ; seuil actuel "
                                + lastTelemetry
                                .dynamicRthTriggerPercent
                                + "%"
                );
            }
        }


        if (Float.isNaN(
                lastTelemetry.batteryTemperatureC
        )) {


            issues.add(
                    "Température batterie indisponible"
            );


        } else {


            FlightSafetyConfig.ValidationResult
                    tempCheck =
                    FlightSafetyConfig
                            .validateBatteryTemperature(
                                    lastTelemetry
                                            .batteryTemperatureC
                            );


            if (!tempCheck.valid) {

                issues.add(
                        tempCheck.message
                );
            }
        }


        if (lastTelemetry.imuPreheating) {

            issues.add(
                    "IMU encore en préchauffage"
            );
        }


        if (flightMode
                == FlightSafetyConfig
                .FlightMode
                .PRODUCTION

                && lastTelemetry
                .windWarningLevel
                < 0) {


            issues.add(
                    "État du vent DJI indisponible"
            );
        }


        if (lastTelemetry.windWarningLevel >= 2) {

            issues.add(
                    "Avertissement vent DJI niveau 2"
            );
        }


        if (lastTelemetry.isGoingHome) {

            issues.add(
                    "Un retour au Home Point est déjà en cours"
            );
        }


        if (lastTelemetry.batteryThresholdBehavior
                == BatteryThresholdBehavior.GO_HOME) {

            issues.add(
                    "Le contrôleur DJI recommande déjà un retour Home"
            );
        }


        if (lastTelemetry.batteryThresholdBehavior
                == BatteryThresholdBehavior
                .LAND_IMMEDIATELY) {

            issues.add(
                    "Le contrôleur DJI demande un atterrissage immédiat"
            );
        }


        if (lastTelemetry.djiAircraftShouldGoHome) {

            issues.add(
                    "Smart RTH DJI actif / retour recommandé"
            );
        }


        return issues;
    }


    private String buildRecommendedActions(
            List<String> issues
    ) {

        List<String> actions =
                new ArrayList<>();


        for (String issue : issues) {

            String lower =
                    issue.toLowerCase(
                            Locale.FRANCE
                    );


            if (lower.contains(
                    "drone non connecté"
            )
                    || lower.contains(
                    "télécommande non connectée"
            )) {


                if (!actions.contains(
                        "Connectez le drone et la télécommande."
                )) {

                    actions.add(
                            "Connectez le drone et la télécommande."
                    );
                }
            }


            if (lower.contains("gps")
                    || lower.contains(
                    "home point"
            )) {


                String action =
                        "Placez le drone à l'extérieur et attendez "
                                + "l'enregistrement du Home Point.";


                if (!actions.contains(
                        action
                )) {

                    actions.add(
                            action
                    );
                }
            }


            if (lower.contains(
                    "batterie"
            )
                    || lower.contains(
                    "réserve"
            )) {


                String action =
                        "Rechargez ou remplacez la batterie par une batterie "
                                + "suffisamment chargée.";


                if (!actions.contains(
                        action
                )) {

                    actions.add(
                            action
                    );
                }
            }


            if (lower.contains(
                    "température"
            )) {


                String action =
                        "Attendez que la batterie revienne dans une plage "
                                + "de température acceptable.";


                if (!actions.contains(
                        action
                )) {

                    actions.add(
                            action
                    );
                }
            }


            if (lower.contains(
                    "imu"
            )) {


                String action =
                        "Attendez la fin du préchauffage IMU avant le décollage.";


                if (!actions.contains(
                        action
                )) {

                    actions.add(
                            action
                    );
                }
            }


            if (lower.contains(
                    "vent"
            )) {


                String action =
                        "N'effectuez pas la mission automatique tant que "
                                + "l'avertissement vent persiste.";


                if (!actions.contains(
                        action
                )) {

                    actions.add(
                            action
                    );
                }
            }


            if (lower.contains(
                    "retour home"
            )
                    || lower.contains(
                    "smart rth"
            )
                    || lower.contains(
                    "atterrissage immédiat"
            )) {


                String action =
                        "Ne démarrez pas une nouvelle mission ; "
                                + "laissez les protections DJI prioritaires.";


                if (!actions.contains(
                        action
                )) {

                    actions.add(
                            action
                    );
                }
            }


            if (lower.contains(
                    "caméra"
            )) {


                String action =
                        "Vérifiez que la caméra DJI est connectée et disponible.";


                if (!actions.contains(
                        action
                )) {

                    actions.add(
                            action
                    );
                }
            }


            if (lower.contains(
                    "microsd"
            )
                    || lower.contains(
                    "carte sd"
            )) {


                String action =
                        "Insérez une carte microSD fonctionnelle avec "
                                + "suffisamment d'espace libre.";


                if (!actions.contains(
                        action
                )) {

                    actions.add(
                            action
                    );
                }
            }
        }


        if (actions.isEmpty()) {

            actions.add(
                    "Vérifiez les états de sécurité affichés en haut de l'écran."
            );
        }


        StringBuilder result =
                new StringBuilder();


        for (String action : actions) {

            result.append("• ")
                    .append(action)
                    .append("\n");
        }


        return result
                .toString()
                .trim();
    }


    private void showPreflightBlockedDialog(
            String title,
            List<String> issues,
            String djiDescription
    ) {

        List<String> safeIssues =
                issues == null
                        ? new ArrayList<>()
                        : new ArrayList<>(
                        issues
                );


        StringBuilder msg =
                new StringBuilder();


        if (safeIssues.isEmpty()) {

            msg.append(
                    "Le SDK DJI a refusé l'opération.\n"
            );

        } else {

            for (String issue
                    : safeIssues) {

                msg.append("• ")
                        .append(issue)
                        .append("\n");
            }
        }


        msg.append(
                        "\nÉtat actuel :\n"
                )

                .append("GPS : ")
                .append(
                        Math.max(
                                lastTelemetry.gpsSatelliteCount,
                                0
                        )
                )
                .append(" satellite(s)\n")

                .append("Home Point : ")
                .append(
                        lastTelemetry.homePointSet
                                ? "enregistré"
                                : "non enregistré"
                )

                .append(
                        "\nDistance Home actuelle : "
                )
                .append(
                        lastTelemetry.distanceToHomeM >= 0
                                ? Math.round(
                                lastTelemetry.distanceToHomeM
                        )
                                  + " m"
                                : "?"
                )

                .append(
                        "\nBatterie : "
                )
                .append(
                        lastTelemetry.batteryPercent >= 0
                                ? lastTelemetry.batteryPercent
                                  + " %"
                                : "indisponible"
                )

                .append(
                        "\nSeuil changement batterie : "
                )
                .append(
                        FlightSafetyConfig
                                .BATTERY_CHANGE_THRESHOLD_PERCENT
                )
                .append(" %\n")

                .append(
                        "Température batterie : "
                )
                .append(
                        Float.isNaN(
                                lastTelemetry
                                        .batteryTemperatureC
                        )

                                ? "?"

                                : String.format(
                                Locale.FRANCE,
                                "%.1f °C",
                                lastTelemetry
                                .batteryTemperatureC
                        )
                )

                .append(
                        "\nBesoin DJI retour : "
                )
                .append(
                        lastTelemetry
                                .djiBatteryNeededToGoHomePercent
                                >= 0

                                ? lastTelemetry
                                  .djiBatteryNeededToGoHomePercent
                                  + " %"

                                : "?"
                )

                .append(
                        "\nSeuil RTH dynamique : "
                )
                .append(
                        lastTelemetry
                                .dynamicRthTriggerPercent
                )
                .append(" %");


        if (batteryPlanReady
                && batteryPlan != null) {


            msg.append(
                            "\n\nEstimation mission complète :\n"
                    )
                    .append(
                            "Durée : ~"
                    )
                    .append(
                            batteryPlan
                                    .formatTotalDuration()
                    )
                    .append(
                            "\nBatteries estimées : "
                    )
                    .append(
                            Math.max(
                                    1,
                                    batteryPlan
                                            .estimatedBatteryCount
                            )
                    )
                    .append(
                            " (indicatif)\n"
                    )
                    .append(
                            "Aucun découpage de mission selon la batterie."
                    );
        }


        msg.append(
                        "\n\nActions recommandées :\n"
                )
                .append(
                        buildRecommendedActions(
                                safeIssues
                        )
                );


        if (djiDescription != null
                && !djiDescription
                .trim()
                .isEmpty()) {


            msg.append(
                            "\n\nErreur DJI :\n"
                    )
                    .append(
                            djiDescription
                    );
        }


        new AlertDialog.Builder(
                this
        )
                .setTitle(
                        title
                )
                .setMessage(
                        msg.toString()
                )
                .setPositiveButton(
                        "Compris",
                        null
                )
                .show();
    }


    // ============================================================
    // ACTIONS DISPONIBLES
    // ============================================================

    private boolean canUseRth() {

        return lastTelemetry.droneConnected
                && lastTelemetry.homePointSet
                && lastTelemetry.isFlying;
    }


    private void updateActionAvailability() {

        if (btnUpload == null
                || btnRth == null) {

            return;
        }


        boolean active =
                isMissionOrSimulationActive();


        boolean canStart =
                !active
                        && buildPreflightBlockingIssues()
                        .isEmpty();


        btnUpload.setEnabled(
                canStart
        );


        btnUpload.setAlpha(
                canStart
                        ? 1f
                        : 0.55f
        );


        if (btnStop != null) {

            btnStop.setAlpha(
                    btnStop.isEnabled()
                            ? 1f
                            : 0.45f
            );
        }


        if (btnViewPhotos != null) {

            boolean canViewPhotos =
                    !active
                            && !recoveryPending;


            btnViewPhotos.setEnabled(
                    canViewPhotos
            );


            btnViewPhotos.setAlpha(
                    canViewPhotos
                            ? 1f
                            : 0.45f
            );
        }


        if (recoveryPending
                && !active) {

            btnUpload.setText(
                    "Continuer la mission après interruption"
            );
        }


        boolean rthAvailable =
                !simulationRunning
                        && canUseRth();


        btnRth.setEnabled(
                rthAvailable
        );


        btnRth.setAlpha(
                rthAvailable
                        ? 1f
                        : 0.55f
        );


        if (rthAvailable) {

            btnRth.setText(
                    "RTH — RETOUR IMMÉDIAT D'URGENCE"
            );


        } else if (!lastTelemetry.droneConnected) {


            btnRth.setText(
                    "RTH indisponible — drone non connecté"
            );


        } else if (!lastTelemetry.homePointSet) {


            btnRth.setText(
                    "RTH indisponible — Home Point non enregistré"
            );


        } else if (!lastTelemetry.isFlying) {


            btnRth.setText(
                    "RTH indisponible — drone au sol"
            );


        } else {


            btnRth.setText(
                    "RTH indisponible"
            );
        }
    }


    private void onViewPhotosClicked() {

    if (isMissionOrSimulationActive()) {

        Toast.makeText(
                this,
                R.string.mission_photos_disabled_during_mission,
                Toast.LENGTH_SHORT
        ).show();

        return;
    }

    Intent intent =
            new Intent(
                    this,
                    DroneMediaLibraryActivity.class
            );

    startActivity(intent);
}


    // ============================================================
    // PLANIFICATION ÉNERGÉTIQUE
    // ============================================================

    private boolean hasBatteryPlanningInputs(
            FlightTelemetryMonitor.TelemetrySnapshot snap
    ) {

        if (snap == null) {
            return false;
        }


        if (!snap.droneConnected) {
            return false;
        }


        if (!snap.homePointSet
                || !snap.hasValidHomeLocation) {

            return false;
        }


        if (snap.batteryPercent < 0) {
            return false;
        }


        if (snap.batteryFullChargeCapacityMah <= 0) {
            return false;
        }


        if (Float.isNaN(
                snap.batteryTemperatureC
        )) {

            return false;
        }


        if (flightMode
                == FlightSafetyConfig
                .FlightMode
                .PRODUCTION

                && snap.windWarningLevel < 0) {

            return false;
        }


        return rawWaypoints.size()
                >= FlightSafetyConfig
                .MIN_WAYPOINTS_PER_DJI_MISSION;
    }


    private void maybeBuildBatteryPlan(
            FlightTelemetryMonitor.TelemetrySnapshot snap
    ) {

        if (batteryPlanReady
                || batteryPlanningInProgress
                || isMissionOrSimulationActive()) {

            return;
        }


        if (!hasBatteryPlanningInputs(
                snap
        )) {

            return;
        }


        batteryPlanningInProgress =
                true;


        final double homeLat =
                snap.homeLatitude;


        final double homeLon =
                snap.homeLongitude;


        final int fullChargeCapacityMah =
                snap.batteryFullChargeCapacityMah;


        final float batteryTemperatureC =
                snap.batteryTemperatureC;


        final int windLevel =
                snap.windWarningLevel >= 0
                        ? snap.windWarningLevel
                        : 1;


        final List<Waypoint> waypointCopy =
                new ArrayList<>(
                        rawWaypoints
                );


        log(
                "──────────────────────────────"
        );

        log(
                "Calcul de l'estimation mission complète..."
        );

        log(
                "Aucun découpage batterie : les blocs éventuels sont "
                        + "uniquement la limite DJI de 99 WP."
        );


        log(
                "Home : "
                        + String.format(
                        Locale.FRANCE,
                        "%.6f, %.6f",
                        homeLat,
                        homeLon
                )
        );


        log(
                "Batterie actuelle : "
                        + snap.batteryPercent
                        + "% | capacité pleine réelle : "
                        + fullChargeCapacityMah
                        + " mAh"
        );


        log(
                "Température : "
                        + String.format(
                        Locale.FRANCE,
                        "%.1f °C",
                        batteryTemperatureC
                )
                        + " | Vent DJI : niveau "
                        + windLevel
        );


        new Thread(
                () -> {

                    BatteryMissionPlanner.Plan plan;


                    try {

                        plan =
                                BatteryMissionPlanner.plan(
                                        waypointCopy,
                                        homeLat,
                                        homeLon,
                                        missionAltitudeM,
                                        missionSpeedMs,
                                        100,
                                        fullChargeCapacityMah,
                                        batteryTemperatureC,
                                        windLevel
                                );


                    } catch (Exception e) {


                        mainHandler.post(
                                () -> {

                                    batteryPlanningInProgress =
                                            false;

                                    batteryPlanReady =
                                            false;

                                    batteryPlan =
                                            null;


                                    log(
                                            "Erreur de l'estimateur batterie : "
                                                    + e.getMessage()
                                    );


                                    updateMissionDurationPanel();

                                    updateActionAvailability();
                                }
                        );


                        return;
                    }


                    mainHandler.post(
                            () -> {

                                batteryPlanningInProgress =
                                        false;


                                if (!plan.valid
                                        || plan.missions == null
                                        || plan.missions.isEmpty()) {


                                    batteryPlan =
                                            null;

                                    batteryPlanReady =
                                            false;


                                    log(
                                            "Estimation énergétique indisponible : "
                                                    + plan.message
                                    );


                                    updateMissionDurationPanel();

                                    updateActionAvailability();

                                    return;
                                }


                                batteryPlan =
                                        plan;

                                batteryPlanReady =
                                        true;

                                batteryPlanWindLevel =
                                        windLevel;

                                batteryPlanTemperatureC =
                                        batteryTemperatureC;

                                batteryPlanFullChargeCapacityMah =
                                        fullChargeCapacityMah;


                                if (recoveryPending) {

                                    int recoveryIndex =
                                            findMissionIndexForGlobalWaypoint(
                                                    Math.max(
                                                            0,
                                                            resumeFromGlobalWaypointIndex
                                                    )
                                            );


                                    if (recoveryIndex >= 0) {

                                        selectedMissionIndex =
                                                recoveryIndex;

                                        interruptedMissionIndex =
                                                recoveryIndex;


                                        if (recoveryIndex
                                                < missionStates.length) {

                                            missionStates[
                                                    recoveryIndex
                                                    ] =
                                                    STATE_SUSPENDED;
                                        }


                                        int start =
                                                fallbackMissionStartGlobalIndex(
                                                        recoveryIndex
                                                );


                                        int end =
                                                start
                                                        + allMissions
                                                        .get(
                                                                recoveryIndex
                                                        )
                                                        .size()
                                                        - 1;


                                        interruptedSegmentStartGlobalIndex =
                                                start;

                                        interruptedSegmentEndGlobalIndex =
                                                end;


                                        resumeFromGlobalWaypointIndex =
                                                Math.max(
                                                        start,

                                                        Math.min(
                                                                end,
                                                                resumeFromGlobalWaypointIndex
                                                        )
                                                );


                                    } else {


                                        clearRecoveryState();
                                    }
                                }


                                log(
                                        "ESTIMATION MISSION PRÊTE"
                                );


                                log(
                                        "Durée totale estimée : ~"
                                                + plan.formatTotalDuration()
                                );


                                log(
                                        "Batteries estimées : "
                                                + plan.estimatedBatteryCount
                                                + " (indicatif, seuil changement "
                                                + FlightSafetyConfig
                                                .BATTERY_CHANGE_THRESHOLD_PERCENT
                                                + "%)"
                                );


                                log(
                                        "Blocs techniques DJI : "
                                                + allMissions.size()
                                );


                                log(
                                        "Réserve protégée : "
                                                + plan.protectedReservePercent
                                                + "%"
                                );


                                for (int i = 0;
                                     i < plan.estimates.size();
                                     i++) {


                                    BatteryMissionPlanner
                                            .SegmentEstimate est =
                                            plan.estimates.get(
                                                    i
                                            );


                                    log(
                                            "Bloc DJI "
                                                    + (i + 1)
                                                    + " : "
                                                    + est.waypointCount
                                                    + " WP | "
                                                    + est.formatDistance()
                                                    + " | "
                                                    + est.formatDuration()
                                    );
                                }


                                log(
                                        "──────────────────────────────"
                                );


                                updateMissionSelector();

                                drawWaypointsForSelectedMission();

                                updateMissionDurationPanel();

                                updateActionAvailability();
                            }
                    );

                },

                "battery-mission-estimator"

        ).start();
    }


    private BatteryMissionPlanner.SegmentEstimate
    getSelectedBatteryEstimate() {

        if (!batteryPlanReady
                || batteryPlan == null
                || batteryPlan.estimates == null) {

            return null;
        }


        if (selectedMissionIndex < 0
                || selectedMissionIndex
                >= batteryPlan.estimates.size()) {

            return null;
        }


        return batteryPlan.estimates.get(
                selectedMissionIndex
        );
    }


    private double getAdjustedEnergyWh(
            BatteryMissionPlanner.SegmentEstimate est
    ) {

        if (est == null) {
            return 0.0;
        }


        double plannedFactor =
                FlightSafetyConfig
                        .planningEnvironmentFactor(
                                batteryPlanTemperatureC,
                                batteryPlanWindLevel
                        );


        int currentWindLevel =
                lastTelemetry.windWarningLevel >= 0

                        ? lastTelemetry.windWarningLevel

                        : batteryPlanWindLevel;


        float currentTemperature =
                Float.isNaN(
                        lastTelemetry
                                .batteryTemperatureC
                )

                        ? batteryPlanTemperatureC

                        : lastTelemetry
                          .batteryTemperatureC;


        double currentFactor =
                FlightSafetyConfig
                        .planningEnvironmentFactor(
                                currentTemperature,
                                currentWindLevel
                        );


        double ratio =
                1.0;


        if (plannedFactor > 0.0
                && currentFactor
                > plannedFactor) {

            ratio =
                    currentFactor
                            / plannedFactor;
        }


        return est.estimatedEnergyWh
                * ratio;
    }


    private double getAdjustedBatteryUsePercent(
            BatteryMissionPlanner.SegmentEstimate est
    ) {

        if (est == null) {
            return 100.0;
        }


        int currentFullCapacity =
                lastTelemetry
                        .batteryFullChargeCapacityMah
                        > 0

                        ? lastTelemetry
                          .batteryFullChargeCapacityMah

                        : batteryPlanFullChargeCapacityMah;


        double fullEnergyWh =
                FlightSafetyConfig
                        .fullEnergyWhFromCapacity(
                                currentFullCapacity
                        );


        if (fullEnergyWh <= 0.0) {
            return 100.0;
        }


        return getAdjustedEnergyWh(
                est
        )
                * 100.0
                / fullEnergyWh;
    }


    private double getPredictedBatteryAtHomePercent(
            BatteryMissionPlanner.SegmentEstimate est
    ) {

        if (est == null
                || lastTelemetry.batteryPercent < 0) {

            return Double.NaN;
        }


        return lastTelemetry.batteryPercent
                - getAdjustedBatteryUsePercent(
                est
        );
    }


    private int getCurrentMinimumStartBatteryPercent(
            BatteryMissionPlanner.SegmentEstimate est
    ) {

        if (est == null) {
            return 100;
        }


        int value =
                (int) Math.ceil(
                        getAdjustedBatteryUsePercent(
                                est
                        )
                                + est.protectedReservePercent
                );


        return Math.max(
                0,

                Math.min(
                        100,
                        value
                )
        );
    }


    // ============================================================
    // SEGMENTATION TECHNIQUE DJI
    // ============================================================

    private List<List<Waypoint>>
    segmentMissions(
            List<Waypoint> all,
            int chunkSize
    ) {

        List<List<Waypoint>> segments =
                new ArrayList<>();


        if (all == null
                || all.isEmpty()) {

            segments.add(
                    new ArrayList<>()
            );

            return segments;
        }


        int safeChunkSize =
                Math.max(
                        FlightSafetyConfig
                                .MIN_WAYPOINTS_PER_DJI_MISSION,
                        chunkSize
                );


        for (int i = 0;
             i < all.size();
             i += safeChunkSize) {


            int end =
                    Math.min(
                            i + safeChunkSize,
                            all.size()
                    );


            segments.add(
                    new ArrayList<>(
                            all.subList(
                                    i,
                                    end
                            )
                    )
            );
        }


        if (segments.size() >= 2) {

            List<Waypoint> last =
                    segments.get(
                            segments.size() - 1
                    );


            if (last.size() == 1) {

                List<Waypoint> previous =
                        segments.get(
                                segments.size() - 2
                        );


                if (previous.size()
                        > FlightSafetyConfig
                        .MIN_WAYPOINTS_PER_DJI_MISSION) {


                    Waypoint moved =
                            previous.remove(
                                    previous.size() - 1
                            );


                    last.add(
                            0,
                            moved
                    );
                }
            }
        }


        return segments;
    }


    // ============================================================
    // SESSION / RESTAURATION
    // ============================================================

    private void initMissionStatesAndSelection() {

        missionStates =
                new int[
                        allMissions.size()
                        ];


        selectedMissionIndex =
                0;


        MissionSessionStore.Session session =
                MissionSessionStore.load(
                        this,
                        sessionName
                );


        if (session == null
                || session.expectedWaypointCount
                != totalWaypointsAll) {

            return;
        }


        if (session.schemaVersion < 3) {

            log(
                    "Ancienne session détectée : progression de vol non restaurée "
                            + "après migration vers la mission complète."
            );

            return;
        }


        if (session.missionStates != null
                && session.missionStates.length
                == missionStates.length) {


            for (int i = 0;
                 i < missionStates.length;
                 i++) {


                int state =
                        session.missionStates[
                                i
                                ];


                if (state != STATE_PENDING
                        && state != STATE_DONE
                        && state != STATE_SUSPENDED) {

                    state =
                            STATE_PENDING;
                }


                missionStates[
                        i
                        ] =
                        state;
            }


            for (int i = 0;
                 i < missionStates.length;
                 i++) {


                if (missionStates[
                        i
                        ] != STATE_DONE) {


                    selectedMissionIndex =
                            i;

                    break;
                }
            }
        }


        if (session.recoveryPending) {

            recoveryPending =
                    true;


            interruptedMissionIndex =
                    session.interruptedMissionIndex;


            interruptedSegmentStartGlobalIndex =
                    session.interruptedSegmentStartGlobalIndex;


            interruptedSegmentEndGlobalIndex =
                    session.interruptedSegmentEndGlobalIndex;


            lastReachedGlobalWaypointIndex =
                    session.lastReachedGlobalWaypointIndex;


            resumeFromGlobalWaypointIndex =
                    session.resumeFromGlobalWaypointIndex;


            interruptionReason =
                    MissionRecoveryManager.parseReason(
                            session.interruptionReason
                    );


            interruptionTimestamp =
                    session.interruptionTimestamp;


            int resolvedIndex =
                    findMissionIndexForGlobalWaypoint(
                            Math.max(
                                    0,
                                    resumeFromGlobalWaypointIndex
                            )
                    );


            if (resolvedIndex >= 0) {

                interruptedMissionIndex =
                        resolvedIndex;

                selectedMissionIndex =
                        resolvedIndex;


                if (resolvedIndex
                        < missionStates.length) {

                    missionStates[
                            resolvedIndex
                            ] =
                            STATE_SUSPENDED;
                }


                int start =
                        fallbackMissionStartGlobalIndex(
                                resolvedIndex
                        );


                int end =
                        start
                                + allMissions
                                .get(
                                        resolvedIndex
                                )
                                .size()
                                - 1;


                interruptedSegmentStartGlobalIndex =
                        start;

                interruptedSegmentEndGlobalIndex =
                        end;


                resumeFromGlobalWaypointIndex =
                        Math.max(
                                start,

                                Math.min(
                                        end,
                                        resumeFromGlobalWaypointIndex
                                )
                        );


            } else {


                clearRecoveryState();
            }
        }
    }


    private void persistMissionState() {

        final int[] statesSnapshot =
                missionStates.clone();


        final String mode =
                flightMode.name();


        final float alt =
                missionAltitudeM;


        final float speed =
                missionSpeedMs;


        final int expectedCount =
                totalWaypointsAll;


        final String name =
                sessionName;


        final boolean recoveryPendingSnapshot =
                recoveryPending;


        final int interruptedMissionSnapshot =
                interruptedMissionIndex;


        final int segmentStartSnapshot =
                interruptedSegmentStartGlobalIndex;


        final int segmentEndSnapshot =
                interruptedSegmentEndGlobalIndex;


        final int lastReachedSnapshot =
                lastReachedGlobalWaypointIndex;


        final int resumeFromSnapshot =
                resumeFromGlobalWaypointIndex;


        final String interruptionReasonSnapshot =
                interruptionReason.name();


        final long interruptionTimestampSnapshot =
                interruptionTimestamp;


        persistenceExecutor.execute(
                () -> {

                    MissionSessionStore.Session session =
                            new MissionSessionStore.Session();


                    session.name =
                            name;


                    session.savedAtMillis =
                            System.currentTimeMillis();


                    MissionSessionStore.Session existing =
                            MissionSessionStore.load(
                                    this,
                                    name
                            );


                    if (existing != null) {

                        session.polygon =
                                existing.polygon;
                    }


                    session.flightMode =
                            mode;

                    session.altitudeM =
                            alt;

                    session.speedMs =
                            speed;

                    session.expectedWaypointCount =
                            expectedCount;

                    session.missionStates =
                            statesSnapshot;


                    session.recoveryPending =
                            recoveryPendingSnapshot;


                    session.interruptedMissionIndex =
                            interruptedMissionSnapshot;


                    session.interruptedSegmentStartGlobalIndex =
                            segmentStartSnapshot;


                    session.interruptedSegmentEndGlobalIndex =
                            segmentEndSnapshot;


                    session.lastReachedGlobalWaypointIndex =
                            lastReachedSnapshot;


                    session.resumeFromGlobalWaypointIndex =
                            resumeFromSnapshot;


                    session.interruptionReason =
                            interruptionReasonSnapshot;


                    session.interruptionTimestamp =
                            interruptionTimestampSnapshot;


                    boolean ok =
                            MissionSessionStore.save(
                                    this,
                                    session
                            );


                    if (!ok) {

                        log(
                                "Échec de la sauvegarde de l'état de mission sur le disque."
                        );
                    }
                }
        );
    }


    // ============================================================
    // RECOVERY
    // ============================================================

    private void beginRecovery(
            MissionRecoveryManager.InterruptionReason reason,
            String description
    ) {

        if (simulationRunning
                || allMissions.isEmpty()) {

            return;
        }


        if (selectedMissionIndex < 0
                || selectedMissionIndex
                >= allMissions.size()) {

            return;
        }


        BatteryMissionPlanner.SegmentEstimate estimate =
                getOriginalSelectedBatteryEstimate();


        int segmentStart =
                activeUploadGlobalStartIndex;


        int segmentEnd =
                activeUploadGlobalEndIndex;


        if (estimate != null) {

            segmentStart =
                    estimate
                            .firstGlobalWaypointIndex;

            segmentEnd =
                    estimate
                            .lastGlobalWaypointIndex;
        }


        if (segmentStart < 0
                || segmentEnd < segmentStart) {


            segmentStart =
                    fallbackMissionStartGlobalIndex(
                            selectedMissionIndex
                    );


            segmentEnd =
                    segmentStart
                            + allMissions
                            .get(
                                    selectedMissionIndex
                            )
                            .size()
                            - 1;
        }


        interruptedMissionIndex =
                selectedMissionIndex;


        interruptedSegmentStartGlobalIndex =
                segmentStart;


        interruptedSegmentEndGlobalIndex =
                Math.min(
                        totalWaypointsAll - 1,
                        segmentEnd
                );


        interruptionReason =
                reason == null

                        ? MissionRecoveryManager
                          .InterruptionReason
                          .UNKNOWN

                        : reason;


        interruptionTimestamp =
                System.currentTimeMillis();


        resumeFromGlobalWaypointIndex =
                MissionRecoveryManager
                        .computeResumeGlobalWaypointIndex(
                                interruptedSegmentStartGlobalIndex,
                                interruptedSegmentEndGlobalIndex,
                                lastReachedGlobalWaypointIndex,
                                MissionRecoveryManager
                                        .DEFAULT_OVERLAP_WAYPOINTS
                        );


        recoveryPending =
                true;


        batteryChangePromptShown =
                false;


        missionStoppedByUser =
                true;


        if (selectedMissionIndex
                < missionStates.length) {


            missionStates[
                    selectedMissionIndex
                    ] =
                    STATE_SUSPENDED;
        }


        log(
                "Mission suspendue — "
                        + description
        );


        log(
                "Checkpoint : dernier WP global atteint = "
                        + lastReachedGlobalWaypointIndex
                        + ", reprise prévue à partir du WP global "
                        + resumeFromGlobalWaypointIndex
        );


        persistMissionState();

        updateMissionSelector();

        updateActionAvailability();
    }


    private void clearRecoveryState() {

        recoveryPending =
                false;

        interruptedMissionIndex =
                -1;

        interruptedSegmentStartGlobalIndex =
                -1;

        interruptedSegmentEndGlobalIndex =
                -1;

        lastReachedGlobalWaypointIndex =
                -1;

        resumeFromGlobalWaypointIndex =
                -1;

        interruptionReason =
                MissionRecoveryManager
                        .InterruptionReason
                        .NONE;

        interruptionTimestamp =
                0L;

        batteryChangePromptShown =
                false;

        safetyReturnInProgress =
                false;

        connectionLossHandled =
                false;
    }


    private boolean isBatteryRelatedRecovery() {

        return interruptionReason
                == MissionRecoveryManager
                .InterruptionReason
                .LOW_BATTERY

                || interruptionReason
                == MissionRecoveryManager
                .InterruptionReason
                .DJI_GO_HOME

                || interruptionReason
                == MissionRecoveryManager
                .InterruptionReason
                .CRITICAL_BATTERY;
    }


    private void showBatteryChangePromptIfNeeded(
            FlightTelemetryMonitor.TelemetrySnapshot snap
    ) {

        if (!recoveryPending
                || batteryChangePromptShown
                || !isBatteryRelatedRecovery()
                || snap == null
                || snap.isFlying
                || snap.isGoingHome) {

            return;
        }


        batteryChangePromptShown =
                true;


        new AlertDialog.Builder(
                this
        )
                .setTitle(
                        "Changement de batterie requis"
                )

                .setMessage(
                        "La mission est suspendue et le checkpoint a été sauvegardé.\n\n"
                                + "Remplacez la batterie selon la procédure DJI, rallumez le drone "
                                + "et attendez la reconnexion.\n\n"
                                + "DronePlanner refera ensuite le pré-vol complet "
                                + "(connexion, GPS, Home Point, batterie > "
                                + FlightSafetyConfig
                                .BATTERY_CHANGE_THRESHOLD_PERCENT
                                + "%, température, vent, caméra et microSD) "
                                + "avant d'autoriser « Continuer la mission »."
                )

                .setPositiveButton(
                        "Compris",
                        null
                )

                .show();
    }


    private BatteryMissionPlanner.SegmentEstimate
    getOriginalSelectedBatteryEstimate() {

        if (!batteryPlanReady
                || batteryPlan == null
                || batteryPlan.estimates == null) {

            return null;
        }


        if (selectedMissionIndex < 0
                || selectedMissionIndex
                >= batteryPlan.estimates.size()) {

            return null;
        }


        return batteryPlan.estimates.get(
                selectedMissionIndex
        );
    }


    private int fallbackMissionStartGlobalIndex(
            int missionIndex
    ) {

        int start =
                0;


        for (int i = 0;
             i < missionIndex
                     && i < allMissions.size();
             i++) {


            start +=
                    allMissions
                            .get(i)
                            .size();
        }


        return start;
    }


    private int findMissionIndexForGlobalWaypoint(
            int globalWaypointIndex
    ) {

        if (globalWaypointIndex < 0) {
            return -1;
        }


        int start =
                0;


        for (int i = 0;
             i < allMissions.size();
             i++) {


            int end =
                    start
                            + allMissions
                            .get(i)
                            .size()
                            - 1;


            if (globalWaypointIndex >= start
                    && globalWaypointIndex <= end) {

                return i;
            }


            start =
                    end + 1;
        }


        return -1;
    }


    private List<Waypoint>
    getWaypointsForCurrentUpload() {

        if (allMissions.isEmpty()
                || selectedMissionIndex < 0
                || selectedMissionIndex
                >= allMissions.size()) {


            return new ArrayList<>();
        }


        if (recoveryPending
                && selectedMissionIndex
                == interruptedMissionIndex) {


            List<Waypoint> resumed =
                    MissionRecoveryManager
                            .buildResumeWaypoints(
                                    rawWaypoints,
                                    interruptedSegmentStartGlobalIndex,
                                    interruptedSegmentEndGlobalIndex,
                                    resumeFromGlobalWaypointIndex
                            );


            if (!resumed.isEmpty()) {

                return resumed;
            }
        }


        return new ArrayList<>(
                allMissions.get(
                        selectedMissionIndex
                )
        );
    }


    private void prepareActiveUploadRange(
            List<Waypoint> currentWaypoints
    ) {

        if (recoveryPending
                && selectedMissionIndex
                == interruptedMissionIndex) {


            int start =
                    Math.max(
                            interruptedSegmentStartGlobalIndex,
                            resumeFromGlobalWaypointIndex
                    );


            if (currentWaypoints.size() >= 2

                    && interruptedSegmentEndGlobalIndex
                    - start
                    + 1
                    != currentWaypoints.size()) {


                start =
                        interruptedSegmentEndGlobalIndex
                                - currentWaypoints.size()
                                + 1;
            }


            activeUploadGlobalStartIndex =
                    start;


            activeUploadGlobalEndIndex =
                    interruptedSegmentEndGlobalIndex;


            return;
        }


        activeUploadGlobalStartIndex =
                fallbackMissionStartGlobalIndex(
                        selectedMissionIndex
                );


        activeUploadGlobalEndIndex =
                activeUploadGlobalStartIndex
                        + currentWaypoints.size()
                        - 1;
    }


    // ============================================================
    // RTH SAFETY
    // ============================================================

    private void requestSafetyReturn(
            String reason,
            MissionRecoveryManager.InterruptionReason interruption
    ) {

        if (safetyReturnInProgress) {
            return;
        }


        safetyReturnInProgress =
                true;


        if (isMissionOrSimulationActive()
                && !simulationRunning) {


            beginRecovery(
                    interruption,
                    reason
            );
        }


        missionStoppedByUser =
                true;


        if (lastTelemetry.isGoingHome) {

            log(
                    "RTH DJI déjà en cours — DronePlanner conserve le checkpoint."
            );


            btnStop.setEnabled(
                    false
            );


            updateMissionSelector();

            return;
        }


        WaypointMissionOperator operator =
                getOperator();


        if (operator != null
                && btnStop.isEnabled()) {


            operator.stopMission(
                    stopError ->
                            doStartGoHomeForSafety(
                                    reason
                            )
            );


        } else {


            doStartGoHomeForSafety(
                    reason
            );
        }
    }


    private void doStartGoHomeForSafety(
            String reason
    ) {

        try {

            Object product =
                    DJISDKManager
                            .getInstance()
                            .getProduct();


            if (!(product instanceof Aircraft)) {

                safetyReturnInProgress =
                        false;


                log(
                        reason
                                + " — connexion drone indisponible : "
                                + "le RTH DJI/failsafe reste prioritaire."
                );


                return;
            }


            Aircraft aircraft =
                    (Aircraft) product;


            if (!aircraft.isConnected()
                    || aircraft.getFlightController() == null) {


                safetyReturnInProgress =
                        false;


                log(
                        reason
                                + " — contrôleur de vol indisponible : "
                                + "impossible de garantir l'envoi du RTH."
                );


                return;
            }


            aircraft
                    .getFlightController()
                    .startGoHome(
                            error -> {

                                safetyReturnInProgress =
                                        false;


                                if (error == null) {


                                    log(
                                            reason
                                                    + " — RTH de sécurité déclenché."
                                    );


                                } else {


                                    log(
                                            reason
                                                    + " — échec commande RTH : "
                                                    + error.getDescription()
                                    );


                                    log(
                                            "Les protections DJI et la télécommande "
                                                    + "restent prioritaires."
                                    );
                                }


                                mainHandler.post(
                                        () -> {

                                            btnStop.setEnabled(
                                                    false
                                            );

                                            updateMissionSelector();

                                            updateActionAvailability();
                                        }
                                );
                            }
                    );


        } catch (Exception e) {


            safetyReturnInProgress =
                    false;


            log(
                    "RTH de sécurité impossible : "
                            + e.getMessage()
            );
        }
    }


    // ============================================================
    // CONNECTION HEALTH + FPV RECONNECT
    // ============================================================

    private void handleConnectionHealth(
            FlightTelemetryMonitor.TelemetrySnapshot snap
    ) {

        FlightTelemetryMonitor.ConnectionHealth current =
                snap.connectionHealth;


        if (current == null) {

            current =
                    FlightTelemetryMonitor
                            .ConnectionHealth
                            .DISCONNECTED;
        }


        boolean healthChanged =
                current
                        != lastConnectionHealth;


        if (healthChanged) {


            log(
                    "Connexion DJI : "
                            + lastConnectionHealth
                            + " -> "
                            + current
            );


            lastConnectionHealth =
                    current;


            /*
             * Nouveau :
             *
             * après déconnexion/reconnexion ou changement
             * batterie, DJI peut recréer le produit/VideoFeed.
             *
             * On redemande donc une source FPV fraîche.
             */
            if (droneVideoManager != null) {

                mainHandler.post(
                        () ->
                                droneVideoManager
                                        .refreshSource()
                );
            }
        }


        if (current
                == FlightTelemetryMonitor
                .ConnectionHealth
                .CONNECTED) {


            connectionLossHandled =
                    false;


            if (healthChanged
                    && recoveryPending
                    && !isMissionOrSimulationActive()) {


                cameraStorageMonitor.detach();

                cameraStorageMonitor.attach();
            }


            return;
        }


        if ((current
                == FlightTelemetryMonitor
                .ConnectionHealth
                .TELEMETRY_STALE

                || current
                == FlightTelemetryMonitor
                .ConnectionHealth
                .DISCONNECTED)

                && isMissionOrSimulationActive()

                && !simulationRunning

                && !connectionLossHandled) {


            connectionLossHandled =
                    true;


            tvTelemAlert.setVisibility(
                    View.VISIBLE
            );


            if (current
                    == FlightTelemetryMonitor
                    .ConnectionHealth
                    .TELEMETRY_STALE

                    && snap.droneConnected

                    && lastTelemetry.homePointSet

                    && lastTelemetry.isFlying) {


                tvTelemAlert.setText(
                        "Connexion instable — tentative de RTH "
                                + "si la liaison permet encore l'envoi."
                );


                requestSafetyReturn(
                        "Perte de télémétrie pendant la mission",

                        MissionRecoveryManager
                                .InterruptionReason
                                .CONNECTION_LOSS
                );


            } else {


                beginRecovery(
                        MissionRecoveryManager
                                .InterruptionReason
                                .CONNECTION_LOSS,

                        "Connexion avec le drone perdue"
                );


                btnStop.setEnabled(
                        false
                );


                tvTelemAlert.setText(
                        "Connexion drone perdue — impossible de garantir "
                                + "une commande depuis Android. "
                                + "Le failsafe DJI et la télécommande "
                                + "sont prioritaires."
                );
            }
        }
    }


    // ============================================================
    // SELECTEUR
    // ============================================================

    private int countDone() {

        int count =
                0;


        for (int state
                : missionStates) {


            if (state
                    == STATE_DONE) {

                count++;
            }
        }


        return count;
    }


    private void selectMission(
            int index
    ) {

        if (allMissions.isEmpty()) {
            return;
        }


        if (index < 0
                || index >= allMissions.size()) {

            return;
        }


        if (isMissionOrSimulationActive()) {


            log("Arrêtez la mission/simulation en cours avant de changer de sélection.");


            return;
        }


        if (recoveryPending) {


            log("Une mission est suspendue. Reprenez-la ou terminez sa récupération avant de changer de mission.");


            return;
        }


        selectedMissionIndex =
                index;


        log(
                "Mission "
                        + (selectedMissionIndex + 1)
                        + "/"
                        + allMissions.size()
                        + " sélectionnée"
        );


        updateMissionSelector();

        drawWaypointsForSelectedMission();

        persistMissionState();
    }


    private void updateMissionSelector() {

        if (allMissions.isEmpty()
                || selectedMissionIndex < 0
                || selectedMissionIndex >= allMissions.size()
                || allMissions
                .get(selectedMissionIndex)
                .isEmpty()) {


            tvMissionSelector.setText(
                    "Bloc DJI ? / ?"
            );


            tvMissionState.setText(
                    "Aucun waypoint à exécuter"
            );


            tvGlobalProgress.setText(
                    "Mission complète : 0/0 bloc terminé"
            );


            btnMissionPrev.setEnabled(
                    false
            );


            btnMissionNext.setEnabled(
                    false
            );


            return;
        }


        int total =
                allMissions.size();


        tvMissionSelector.setText(
                "Bloc DJI "
                        + (selectedMissionIndex + 1)
                        + " / "
                        + total
        );


        boolean isDone =
                selectedMissionIndex
                        < missionStates.length

                        && missionStates[
                        selectedMissionIndex
                        ]
                        == STATE_DONE;


        boolean isSuspended =
                selectedMissionIndex
                        < missionStates.length

                        && missionStates[
                        selectedMissionIndex
                        ]
                        == STATE_SUSPENDED;


        int wpCount =
                allMissions
                        .get(
                                selectedMissionIndex
                        )
                        .size();


        BatteryMissionPlanner.SegmentEstimate estimate =
                getSelectedBatteryEstimate();


        if (isSuspended
                && recoveryPending) {


            tvMissionState.setText(
                    "Mission suspendue — reprise au WP global "
                            + resumeFromGlobalWaypointIndex
                            + " ("
                            + interruptionReason.name()
                            + ")"
            );


            tvMissionState.setTextColor(
                    ContextCompat.getColor(
                            this,
                            R.color.color_warning
                    )
            );


        } else if (isDone) {


            tvMissionState.setText(
                    "Bloc technique terminé"
            );


            tvMissionState.setTextColor(
                    ContextCompat.getColor(
                            this,
                            R.color.color_mission_done
                    )
            );


        } else {


            String stateText =
                    "À exécuter — "
                            + wpCount
                            + " WP";


            if (estimate != null) {

                stateText +=
                        " — ~"
                                + estimate
                                .formatDuration();
            }


            stateText +=
                    " — pas de découpage batterie";


            tvMissionState.setText(
                    stateText
            );


            if (lastTelemetry.batteryPercent >= 0

                    && lastTelemetry.batteryPercent
                    <= FlightSafetyConfig
                    .BATTERY_CHANGE_THRESHOLD_PERCENT) {


                tvMissionState.setTextColor(
                        ContextCompat.getColor(
                                this,
                                R.color.color_danger
                        )
                );


            } else if (lastTelemetry.batteryPercent >= 0

                    && lastTelemetry.batteryPercent
                    <= lastTelemetry
                    .dynamicRthTriggerPercent) {


                tvMissionState.setTextColor(
                        ContextCompat.getColor(
                                this,
                                R.color.color_danger
                        )
                );


            } else if (lastTelemetry.windWarningLevel == 1

                    || (
                    lastTelemetry.batteryPercent >= 0
                            && lastTelemetry.batteryPercent
                            < FlightSafetyConfig
                            .BATTERY_PREFERRED_START_PERCENT
            )) {


                tvMissionState.setTextColor(
                        ContextCompat.getColor(
                                this,
                                R.color.color_warning
                        )
                );


            } else {


                tvMissionState.setTextColor(
                        ContextCompat.getColor(
                                this,
                                R.color.color_mission_pending
                        )
                );
            }
        }


        tvGlobalProgress.setText(
                "Mission complète : "
                        + countDone()
                        + "/"
                        + total
                        + " bloc(s) technique(s) terminé(s)"
        );


        if (!isMissionOrSimulationActive()) {


            if (recoveryPending) {


                btnUpload.setText(
                        "Continuer la mission après interruption"
                );


            } else {


                btnUpload.setText(
                        countDone() > 0

                                ? "Continuer mission (upload + démarrer)"

                                : "Upload + Démarrer"
                );
            }
        }


        boolean locked =
                isMissionOrSimulationActive()
                        || recoveryPending;


        btnMissionPrev.setEnabled(
                !locked
                        && selectedMissionIndex > 0
        );


        btnMissionNext.setEnabled(
                !locked
                        && selectedMissionIndex
                        < total - 1
        );


        updateStatusHeader();

        updateMissionDurationPanel();

        updateActionAvailability();
    }


    private void updateStatusHeader() {

        if (allMissions.isEmpty()
                || selectedMissionIndex < 0
                || selectedMissionIndex >= allMissions.size()
                || allMissions
                .get(selectedMissionIndex)
                .isEmpty()) {


            tvStatus.setText(
                    "Aucun waypoint à exécuter"
            );


            return;
        }


        String status =
                "Mission complète — bloc DJI "
                        + (selectedMissionIndex + 1)
                        + "/"
                        + allMissions.size()
                        + " — "
                        + allMissions
                        .get(
                                selectedMissionIndex
                        )
                        .size()
                        + " WP";


        tvStatus.setText(
                status
        );
    }


    // ============================================================
    // DJI OPERATOR
    // ============================================================

    private WaypointMissionOperator getOperator() {

        try {

            return DJISDKManager
                    .getInstance()
                    .getMissionControl()
                    .getWaypointMissionOperator();


        } catch (Exception e) {


            return null;
        }
    }


    // ============================================================
    // CONFIRMATION PREFLIGHT
    // ============================================================

    private void confirmBeforeUpload() {

        if (allMissions.isEmpty()
                || selectedMissionIndex < 0
                || selectedMissionIndex >= allMissions.size()
                || allMissions
                .get(selectedMissionIndex)
                .isEmpty()) {


            log("Aucun waypoint à uploader");


            return;
        }


        List<String> blockingIssues =
                buildPreflightBlockingIssues();


        if (!blockingIssues.isEmpty()) {


            showPreflightBlockedDialog(
                    "Validation de vol impossible",
                    blockingIssues,
                    null
            );


            return;
        }


        List<Waypoint> currentWaypoints =
                getWaypointsForCurrentUpload();


        String modeLabel =
                flightMode
                        == FlightSafetyConfig
                        .FlightMode
                        .TEST

                        ? "TEST"

                        : "PRODUCTION";


        StringBuilder msg =
                new StringBuilder();


        msg.append(
                        "Mode : "
                )
                .append(
                        modeLabel
                )
                .append(
                        "\nMission : complète, sans découpage batterie\n"
                )
                .append(
                        "Bloc technique DJI : "
                )
                .append(
                        selectedMissionIndex + 1
                )
                .append("/")
                .append(
                        allMissions.size()
                )
                .append("\n");


        if (recoveryPending) {


            msg.append(
                            "\nREPRISE APRÈS INTERRUPTION"
                    )
                    .append(
                            "\nMotif : "
                    )
                    .append(
                            interruptionReason.name()
                    )
                    .append(
                            "\nDernier WP global atteint : "
                    )
                    .append(
                            lastReachedGlobalWaypointIndex
                    )
                    .append(
                            "\nReprise à partir du WP global : "
                    )
                    .append(
                            resumeFromGlobalWaypointIndex
                    )
                    .append("\n");
        }


        msg.append(
                        "\nAltitude : "
                )
                .append(
                        (int) missionAltitudeM
                )
                .append(" m")

                .append(
                        "\nVitesse : "
                )
                .append(
                        missionSpeedMs
                )
                .append(" m/s")

                .append(
                        "\nWaypoints upload actuel : "
                )
                .append(
                        currentWaypoints.size()
                )

                .append(
                        "\nPhotos prévues : "
                )
                .append(
                        currentWaypoints.size()
                )

                .append(
                        "\nStockage : microSD du drone"
                )

                .append(
                        "\nPhotos encore possibles : "
                )
                .append(
                        lastCameraStorage != null
                                && lastCameraStorage
                                .availableCaptureCount
                                >= 0

                                ? lastCameraStorage
                                  .availableCaptureCount

                                : "?"
                )

                .append("\n");


        if (batteryPlanReady
                && batteryPlan != null) {


            msg.append(
                            "\nESTIMATION MISSION COMPLÈTE"
                    )

                    .append(
                            "\nDurée totale : ~"
                    )
                    .append(
                            batteryPlan
                                    .formatTotalDuration()
                    )

                    .append(
                            "\nBatteries estimées : "
                    )
                    .append(
                            Math.max(
                                    1,
                                    batteryPlan
                                            .estimatedBatteryCount
                            )
                    )
                    .append(
                            " (indicatif)"
                    )

                    .append(
                            "\nSeuil changement batterie : "
                    )
                    .append(
                            FlightSafetyConfig
                                    .BATTERY_CHANGE_THRESHOLD_PERCENT
                    )
                    .append("%")

                    .append(
                            "\nBatterie actuelle : "
                    )
                    .append(
                            lastTelemetry
                                    .batteryPercent
                    )
                    .append("%\n");
        }


        msg.append(
                        "\nPROTECTION EN VOL"
                )

                .append(
                        "\nBesoin DJI retour actuel : "
                )
                .append(
                        lastTelemetry
                                .djiBatteryNeededToGoHomePercent
                                >= 0

                                ? lastTelemetry
                                  .djiBatteryNeededToGoHomePercent
                                  + "%"

                                : "?"
                )

                .append(
                        "\nSeuil RTH dynamique : "
                )
                .append(
                        lastTelemetry
                                .dynamicRthTriggerPercent
                )
                .append("%")

                .append(
                        "\nVent DJI : "
                )
                .append(
                        lastTelemetry.windWarningLevel >= 0

                                ? "niveau "
                                  + lastTelemetry
                                    .windWarningLevel

                                : "inconnu"
                )

                .append(
                        "\nTempérature batterie : "
                )
                .append(
                        Float.isNaN(
                                lastTelemetry
                                        .batteryTemperatureC
                        )

                                ? "?"

                                : String.format(
                                Locale.FRANCE,
                                "%.1f °C",
                                lastTelemetry
                                .batteryTemperatureC
                        )
                );


        msg.append(
                        "\n\nWorkflow batterie :"
                )
                .append(
                        "\n• départ autorisé uniquement au-dessus de "
                )
                .append(
                        FlightSafetyConfig
                                .BATTERY_CHANGE_THRESHOLD_PERCENT
                )
                .append("%")

                .append(
                        "\n• si 30% ou un seuil DJI plus conservateur "
                                + "est atteint : checkpoint → RTH"
                )

                .append(
                        "\n• après atterrissage : changement batterie"
                )

                .append(
                        "\n• reconnexion + nouveau pré-vol complet"
                )

                .append(
                        "\n• reprise depuis le checkpoint sauvegardé"
                );


        msg.append(
                "\n\nVérifiez avant de confirmer :\n"
                        + "• Zone et trajectoire dégagées de personnes et d'obstacles\n"
                        + "• Altitude RTH adaptée aux obstacles réels\n"
                        + "• Télécommande en main et reprise manuelle immédiatement possible\n"
                        + "• Batterie correctement verrouillée et physiquement saine\n"
                        + "• Home Point annoncé et vérifié"
        );


        new AlertDialog.Builder(
                this
        )
                .setTitle(
                        recoveryPending

                                ? "Confirmer la reprise de mission"

                                : "Confirmation de vol"
                )

                .setMessage(
                        msg.toString()
                )

                .setPositiveButton(
                        recoveryPending

                                ? "Confirmer la reprise"

                                : "Confirmer et décoller",

                        (dialog, which) ->
                                prepareCameraAndUploadMission()
                )

                .setNegativeButton(
                        "Annuler",
                        null
                )

                .show();
    }


    // ============================================================
    // CAMERA PREP
    // ============================================================

    private void prepareCameraAndUploadMission() {

        List<String> blockingIssues =
                buildPreflightBlockingIssues();


        if (!blockingIssues.isEmpty()) {


            showPreflightBlockedDialog(
                    "Validation de vol impossible",
                    blockingIssues,
                    null
            );


            return;
        }


        missionCommandInProgress =
                true;


        updateActionAvailability();


        log(
                "Préparation caméra..."
        );


        log(
                "Stockage demandé : carte microSD"
        );


        log(
                "Mode demandé : photo SINGLE"
        );


        cameraStorageMonitor.prepareCamera(
                error ->
                        mainHandler.post(
                                () -> {

                                    if (error != null) {


                                        missionCommandInProgress =
                                                false;


                                        String description =
                                                error.getDescription();


                                        log(
                                                "Préparation caméra échouée : "
                                                        + description
                                        );


                                        showPreflightBlockedDialog(
                                                "Caméra non prête",
                                                buildPreflightBlockingIssues(),
                                                description
                                        );


                                        updateActionAvailability();


                                        return;
                                    }


                                    missionCommandInProgress =
                                            false;


                                    log(
                                            "Caméra prête"
                                    );


                                    log(
                                            "Stockage photo configuré sur la microSD"
                                    );


                                    uploadAndStartCurrentMission();
                                }
                        )
        );
    }


    // ============================================================
    // UPLOAD MISSION
    // ============================================================

    private void uploadAndStartCurrentMission() {

        List<String> blockingIssues =
                buildPreflightBlockingIssues();


        if (!blockingIssues.isEmpty()) {


            showPreflightBlockedDialog(
                    "Validation de vol impossible",
                    blockingIssues,
                    null
            );


            return;
        }


        if (getOperator() == null) {


            log(
                    "SDK DJI non initialisé — utilisez le mode simulation"
            );


            log("Aucun drone connecté. Utilisez la simulation.");


            return;
        }


        missionCommandInProgress =
                true;


        updateActionAvailability();


        List<Waypoint> currentWaypoints =
                getWaypointsForCurrentUpload();


        if (currentWaypoints.size()
                < FlightSafetyConfig
                .MIN_WAYPOINTS_PER_DJI_MISSION) {


            missionCommandInProgress =
                    false;


            showPreflightBlockedDialog(
                    "Reprise impossible",

                    java.util.Collections
                            .singletonList(
                                    "La portion restante ne contient pas assez "
                                            + "de waypoints pour construire une mission DJI sûre."
                            ),

                    null
            );


            updateActionAvailability();


            return;
        }


        if (!recoveryPending) {

            lastReachedGlobalWaypointIndex =
                    -1;
        }


        prepareActiveUploadRange(
                currentWaypoints
        );


        missionStoppedByUser =
                false;


        safetyReturnInProgress =
                false;


        telemetryMonitor
                .resetFailsafeFlags();


        telemetryMonitor
                .resetEnergyTracking();


        resetDroneTrail();


        btnUpload.setEnabled(
                false
        );


        log(
                "Mission "
                        + (selectedMissionIndex + 1)
                        + "/"
                        + allMissions.size()
                        + " — "
                        + currentWaypoints.size()
                        + " waypoints"
        );


        log(
                "Construction..."
        );


        float autoSpeed =
                missionSpeedMs;


        float maxSpeed =
                Math.max(
                        autoSpeed,

                        Math.min(
                                FlightSafetyConfig
                                        .MAX_SPEED_MS,

                                autoSpeed + 4f
                        )
                );


        WaypointMission mission =
                new WaypointMission.Builder()

                        .waypointList(
                                currentWaypoints
                        )

                        .waypointCount(
                                currentWaypoints.size()
                        )

                        .autoFlightSpeed(
                                autoSpeed
                        )

                        .maxFlightSpeed(
                                maxSpeed
                        )

                        .setExitMissionOnRCSignalLostEnabled(
                                true
                        )

                        .finishedAction(
                                WaypointMissionFinishedAction
                                        .GO_HOME
                        )

                        .headingMode(
                                WaypointMissionHeadingMode
                                        .AUTO
                        )

                        .flightPathMode(
                                WaypointMissionFlightPathMode
                                        .NORMAL
                        )

                        .setGimbalPitchRotationEnabled(
                                true
                        )

                        .build();


        DJIError validationError =
                getOperator()
                        .loadMission(
                                mission
                        );


        if (validationError != null) {


            String description =
                    validationError
                            .getDescription();


            log(
                    "Validation échouée : "
                            + description
            );


            missionCommandInProgress =
                    false;


            mainHandler.post(
                    () -> {

                        showPreflightBlockedDialog(
                                "Validation DJI échouée",
                                buildPreflightBlockingIssues(),
                                description
                        );


                        updateActionAvailability();
                    }
            );


            return;
        }


        log(
                "Mission validée"
        );


        getOperator()
                .uploadMission(
                        uploadError -> {

                            if (uploadError == null) {


                                log(
                                        "Uploadée — démarrage..."
                                );


                                getOperator()
                                        .startMission(
                                                startError -> {

                                                    if (startError == null) {


                                                        log(
                                                                "Mission démarrée !"
                                                        );


                                                        missionCommandInProgress =
                                                                false;


                                                        mainHandler.post(
                                                                () -> {

                                                                    updateStatusHeader();

                                                                    btnStop.setEnabled(
                                                                            true
                                                                    );

                                                                    updateMissionSelector();
                                                                }
                                                        );


                                                    } else {


                                                        String description =
                                                                startError
                                                                        .getDescription();


                                                        log(
                                                                "Démarrage échoué : "
                                                                        + description
                                                        );


                                                        missionCommandInProgress =
                                                                false;


                                                        mainHandler.post(
                                                                () -> {

                                                                    showPreflightBlockedDialog(
                                                                            "Démarrage DJI échoué",
                                                                            buildPreflightBlockingIssues(),
                                                                            description
                                                                    );

                                                                    updateActionAvailability();
                                                                }
                                                        );
                                                    }
                                                }
                                        );


                            } else {


                                String description =
                                        uploadError
                                                .getDescription();


                                log(
                                        "Upload échoué : "
                                                + description
                                );


                                missionCommandInProgress =
                                        false;


                                mainHandler.post(
                                        () -> {

                                            showPreflightBlockedDialog(
                                                    "Upload DJI échoué",
                                                    buildPreflightBlockingIssues(),
                                                    description
                                            );

                                            updateActionAvailability();
                                        }
                                );
                            }
                        }
                );
    }


    // ============================================================
    // FIN MISSION
    // ============================================================

    private void markCurrentMissionDoneAndStop() {

        missionCommandInProgress =
                false;


        missionStates[
                selectedMissionIndex
                ] =
                STATE_DONE;


        clearRecoveryState();


        persistMissionState();


        mainHandler.post(
                () -> {

                    btnUpload.setEnabled(
                            true
                    );

                    btnStop.setEnabled(
                            false
                    );

                    updateMissionSelector();
                }
        );


        boolean allDone =
                countDone()
                        >= allMissions.size();


        if (!allDone) {


            log(
                    "Bloc technique DJI terminé. "
                            + "Sélectionnez le bloc suivant pour poursuivre la même mission complète."
            );


            log(
                    "Aucun changement de batterie n'est imposé ici "
                            + "sauf si la sécurité batterie le demande."
            );


        } else {


            log(
                    "──────────────────────────────"
            );


            log(
                    "Mission complète terminée !"
            );


            log(
                    exportGeoJSON()
            );


            mainHandler.post(
                    () ->
                            tvStatus.setText(
                                    "Zone complète"
                            )
            );
        }
    }


    // ============================================================
    // STOP
    // ============================================================

    private void stopMission() {

        missionCommandInProgress =
                false;


        missionStoppedByUser =
                true;


        if (simulationRunning) {


            simulationRunning =
                    false;


            log(
                    "Simulation arrêtée manuellement"
            );


            mainHandler.post(
                    () -> {

                        tvStatus.setText(
                                "Simulation arrêtée"
                        );

                        btnStop.setEnabled(
                                false
                        );

                        btnSimulate.setEnabled(
                                true
                        );

                        btnUpload.setEnabled(
                                true
                        );

                        updateMissionSelector();
                    }
            );


            return;
        }


        beginRecovery(
                MissionRecoveryManager
                        .InterruptionReason
                        .USER_STOP,

                "Mission suspendue manuellement"
        );


        if (getOperator() == null) {
            return;
        }


        getOperator()
                .stopMission(
                        error -> {

                            if (error == null) {


                                log(
                                        "Mission arrêtée — drone en vol stationnaire (hover)"
                                );


                                log(
                                        "Reprenez le contrôle manuel via la RC, "
                                                + "ou utilisez le RTH si besoin."
                                );


                                log(
                                        "Mission NON marquée terminée — "
                                                + "utilisez Continuer la mission pour reprendre."
                                );


                                mainHandler.post(
                                        () -> {

                                            tvStatus.setText(
                                                    "Arrêtée — hover"
                                            );

                                            btnStop.setEnabled(
                                                    false
                                            );

                                            btnUpload.setEnabled(
                                                    true
                                            );

                                            updateMissionSelector();
                                        }
                                );


                            } else {


                                log(
                                        "Stop échoué : "
                                                + error.getDescription()
                                );


                                log(
                                        "Reprenez immédiatement le contrôle manuel "
                                                + "via la télécommande."
                                );
                            }
                        }
                );
    }


    // ============================================================
    // RTH MANUEL
    // ============================================================

    private void confirmAndTriggerRTH() {

        if (!canUseRth()) {


            List<String> issues =
                    new ArrayList<>();


            if (!lastTelemetry.droneConnected) {

                issues.add(
                        "Drone non connecté"
                );
            }


            if (!lastTelemetry.homePointSet) {

                issues.add(
                        "Home Point non enregistré"
                );
            }


            if (!lastTelemetry.isFlying) {

                issues.add(
                        "Le drone n'est pas en vol"
                );
            }


            showPreflightBlockedDialog(
                    "RTH indisponible",
                    issues,
                    null
            );


            return;
        }


        new AlertDialog.Builder(
                this
        )

                .setTitle(
                        "Retour immédiat au Home Point ?"
                )

                .setMessage(
                        "Le drone va interrompre la mission waypoint puis demander "
                                + "un retour automatique vers le Home Point selon "
                                + "la configuration RTH et les protections DJI.\n\n"
                                + "Vérifiez que l'altitude RTH configurée est suffisante "
                                + "pour les obstacles et le relief réels.\n\n"
                                + "Gardez la télécommande en main."
                )

                .setPositiveButton(
                        "Confirmer RTH",

                        (dialog, which) ->
                                triggerRTH()
                )

                .setNegativeButton(
                        "Annuler",
                        null
                )

                .show();
    }


    private void triggerRTH() {

        log(
                "RTH demandé par l'utilisateur"
        );


        if (isMissionOrSimulationActive()
                && !simulationRunning) {


            beginRecovery(
                    MissionRecoveryManager
                            .InterruptionReason
                            .MANUAL_RTH,

                    "RTH manuel demandé"
            );
        }


        missionStoppedByUser =
                true;


        if (simulationRunning) {


            simulationRunning =
                    false;


            log(
                    "Simulation interrompue pour RTH"
            );


            mainHandler.post(
                    () -> {

                        btnStop.setEnabled(
                                false
                        );

                        btnSimulate.setEnabled(
                                true
                        );

                        updateMissionSelector();
                    }
            );
        }


        WaypointMissionOperator operator =
                getOperator();


        if (operator != null) {


            operator.stopMission(
                    stopError ->
                            doStartGoHome()
            );


        } else {


            doStartGoHome();
        }
    }


    private void doStartGoHome() {

        try {

            Object product =
                    DJISDKManager
                            .getInstance()
                            .getProduct();


            if (!(product instanceof Aircraft)) {


                log(
                        "RTH impossible : aucun drone connecté"
                );


                log("Aucun drone connecté pour le RTH");


                return;
            }


            Aircraft aircraft =
                    (Aircraft) product;


            if (aircraft.getFlightController() == null) {


                log(
                        "RTH impossible : contrôleur de vol indisponible"
                );


                return;
            }


            aircraft
                    .getFlightController()
                    .startGoHome(
                            error -> {

                                if (error == null) {


                                    log(
                                            "RTH déclenché avec succès"
                                    );


                                    log(
                                            "Mission NON marquée terminée — "
                                                    + "reprise disponible après pré-vol."
                                    );


                                    mainHandler.post(
                                            () -> {

                                                btnStop.setEnabled(
                                                        false
                                                );

                                                btnUpload.setEnabled(
                                                        true
                                                );

                                                updateMissionSelector();
                                            }
                                    );


                                } else {


                                    log(
                                            "RTH échoué : "
                                                    + error.getDescription()
                                    );


                                    log(
                                            "Reprenez IMMÉDIATEMENT le contrôle manuel "
                                                    + "via la télécommande."
                                    );


                                    log("RTH échoué — passez en manuel via la RC");
                                }
                            }
                    );


        } catch (Exception e) {


            log(
                    "RTH impossible : "
                            + e.getMessage()
            );
        }
    }


    // ============================================================
    // SIMULATION
    // ============================================================

    private void startMockSimulation() {

        if (allMissions.isEmpty()
                || allMissions
                .get(selectedMissionIndex)
                .isEmpty()) {


            log("Aucun waypoint à simuler");


            return;
        }


        if (!batteryPlanReady) {


            log("Simulation technique : plan batterie réel non disponible");


            log(
                    "Simulation sans plan batterie réel : "
                            + "aucun résultat énergétique ne doit être utilisé pour un vol."
            );
        }


        simulationRunning =
                true;


        missionStoppedByUser =
                false;


        resetDroneTrail();


        btnSimulate.setEnabled(
                false
        );


        btnUpload.setEnabled(
                false
        );


        btnStop.setEnabled(
                true
        );


        updateMissionSelector();


        simulateSelectedMission();
    }


    private void simulateSelectedMission() {

        List<Waypoint> current =
                allMissions.get(
                        selectedMissionIndex
                );


        log(
                "──────────────────────────────"
        );


        log(
                "Simulation mission "
                        + (selectedMissionIndex + 1)
                        + "/"
                        + allMissions.size()
                        + " — "
                        + current.size()
                        + " WP"
        );


        mainHandler.post(
                () ->
                        tvStatus.setText(
                                "Sim "
                                        + (selectedMissionIndex + 1)
                                        + "/"
                                        + allMissions.size()
                        )
        );


        final int[] wpIndex =
                {
                        0
                };


        Runnable step =
                new Runnable() {

                    @Override
                    public void run() {


                        if (!simulationRunning) {

                            return;
                        }


                        if (wpIndex[0]
                                >= current.size()) {


                            simulationRunning =
                                    false;


                            log(
                                    "Mission "
                                            + (selectedMissionIndex + 1)
                                            + " simulée"
                            );


                            log(
                                    "La simulation ne marque PAS "
                                            + "la mission terrain comme terminée."
                            );


                            mainHandler.post(
                                    () -> {

                                        btnSimulate.setEnabled(
                                                true
                                        );

                                        btnStop.setEnabled(
                                                false
                                        );

                                        tvStatus.setText(
                                                "Simulation terminée — "
                                                        + "mission réelle NON marquée terminée"
                                        );

                                        updateMissionSelector();

                                        updateActionAvailability();
                                    }
                            );


                            return;
                        }


                        Waypoint wp =
                                current.get(
                                        wpIndex[0]
                                );


                        log(
                                "WP "
                                        + wpIndex[0]
                                        + "/"
                                        + (current.size() - 1)
                                        + " — "
                                        + String.format(
                                        Locale.FRANCE,
                                        "%.5f",
                                        wp.coordinate.getLatitude()
                                )
                                        + ", "
                                        + String.format(
                                        Locale.FRANCE,
                                        "%.5f",
                                        wp.coordinate.getLongitude()
                                )
                        );


                        mainHandler.post(
                                () ->
                                        tvStatus.setText(
                                                "M"
                                                        + (selectedMissionIndex + 1)
                                                        + " WP "
                                                        + wpIndex[0]
                                                        + "/"
                                                        + (current.size() - 1)
                                        )
                        );


                        wpIndex[0]++;


                        mainHandler.postDelayed(
                                this,
                                120
                        );
                    }
                };


        mainHandler.postDelayed(
                step,
                300
        );
    }


    // ============================================================
    // DJI MISSION LISTENER
    // ============================================================

    private final WaypointMissionOperatorListener missionListener =
            new WaypointMissionOperatorListener() {

                @Override
                public void onDownloadUpdate(
                        WaypointMissionDownloadEvent event
                ) {
                }


                @Override
                public void onUploadUpdate(
                        WaypointMissionUploadEvent event
                ) {

                    if (event.getProgress() != null) {


                        log(
                                "Upload WP "
                                        + (
                                        event
                                                .getProgress()
                                                .uploadedWaypointIndex
                                                + 1
                                )
                        );
                    }
                }


                @Override
                public void onExecutionStart() {

                    if (photoGeoCoordinator != null) {
                        photoGeoCoordinator.beginExecution();
                        photoGeoCoordinator.attach();
                    }

                    log(
                            "Exécution démarrée"
                    );
                }


                @Override
                public void onExecutionUpdate(
                        WaypointMissionExecutionEvent event
                ) {

                    if (event.getProgress() != null
                            && event.getProgress()
                            .isWaypointReached) {


                        int current =
                                event.getProgress()
                                        .targetWaypointIndex;


                        int globalIndex =
                                MissionRecoveryManager
                                        .localToGlobalWaypointIndex(
                                                activeUploadGlobalStartIndex,
                                                current
                                        );

                        if (photoGeoCoordinator != null) {
                            List<Waypoint> uploaded = getWaypointsForCurrentUpload();
                            double plannedLat = Double.NaN;
                            double plannedLon = Double.NaN;
                            if (current >= 0 && current < uploaded.size()) {
                                Waypoint reachedWaypoint = uploaded.get(current);
                                if (reachedWaypoint != null && reachedWaypoint.coordinate != null) {
                                    plannedLat = reachedWaypoint.coordinate.getLatitude();
                                    plannedLon = reachedWaypoint.coordinate.getLongitude();
                                }
                            }
                            photoGeoCoordinator.expectWaypointCapture(
                                    current,
                                    globalIndex,
                                    plannedLat,
                                    plannedLon
                            );
                        }


                        if (globalIndex >= 0) {


                            lastReachedGlobalWaypointIndex =
                                    globalIndex;


                            persistMissionState();
                        }


                        log(
                                "WP local "
                                        + current
                                        + " atteint"
                                        + (
                                        globalIndex >= 0
                                                ? " — WP global "
                                                  + globalIndex
                                                : ""
                                )
                        );


                        /*
                         * Important :
                         * ceci signifie uniquement que l'action photo
                         * était programmée dans le waypoint.
                         *
                         * Ce n'est PAS encore une confirmation physique
                         * que le fichier a été enregistré.
                         */
                        log(
                                "Action photo DJI programmée sur ce waypoint"
                        );


                        mainHandler.post(
                                () ->
                                        tvStatus.setText(
                                                "WP "
                                                        + current
                                                        + "/"
                                                        + (
                                                        getWaypointsForCurrentUpload()
                                                                .size()
                                                                - 1
                                                )
                                        )
                        );
                    }
                }


                @Override
                public void onExecutionFinish(
                        DJIError error
                ) {

                    missionCommandInProgress =
                            false;

                    if (photoGeoCoordinator != null) {
                        mainHandler.postDelayed(
                                () -> photoGeoCoordinator.requestMediaReconciliation(true),
                                2_000L
                        );
                    }


                    if (missionStoppedByUser) {

                        return;
                    }


                    if (error == null) {


                        log(
                                "Mission "
                                        + (selectedMissionIndex + 1)
                                        + " terminée"
                        );


                        markCurrentMissionDoneAndStop();


                    } else {


                        log(
                                "Erreur : "
                                        + error.getDescription()
                        );


                        log(
                                "Vérifiez le drone. "
                                        + "Le contrôle manuel via la RC reste disponible."
                        );


                        mainHandler.post(
                                () ->
                                        btnUpload.setEnabled(
                                                true
                                        )
                        );
                    }
                }
            };


    // ============================================================
    // GEOJSON
    // ============================================================

    private String buildGeoJsonString()
            throws JSONException {


        JSONArray features =
                new JSONArray();


        int globalIndex =
                0;


        for (int missionIndex = 0;
             missionIndex < allMissions.size();
             missionIndex++) {


            for (Waypoint wp
                    : allMissions.get(
                    missionIndex
            )) {


                JSONObject geometry =
                        new JSONObject();


                geometry.put(
                        "type",
                        "Point"
                );


                JSONArray coords =
                        new JSONArray();


                coords.put(
                        wp.coordinate.getLongitude()
                );


                coords.put(
                        wp.coordinate.getLatitude()
                );


                geometry.put(
                        "coordinates",
                        coords
                );


                JSONObject props =
                        new JSONObject();


                props.put(
                        "index",
                        globalIndex++
                );


                props.put(
                        "mission",
                        missionIndex + 1
                );


                props.put(
                        "altitude",
                        wp.altitude
                );


                JSONObject feature =
                        new JSONObject();


                feature.put(
                        "type",
                        "Feature"
                );


                feature.put(
                        "geometry",
                        geometry
                );


                feature.put(
                        "properties",
                        props
                );


                features.put(
                        feature
                );
            }
        }


        JSONObject fc =
                new JSONObject();


        fc.put(
                "type",
                "FeatureCollection"
        );


        fc.put(
                "features",
                features
        );


        return fc.toString(
                2
        );
    }


    private String exportGeoJSON() {

        try {

            String json =
                    buildGeoJsonString();


            int count =
                    countTotalWaypoints();


            return "GeoJSON ("
                    + count
                    + " WP)\n"
                    + json;


        } catch (JSONException e) {


            return "Erreur GeoJSON : "
                    + e.getMessage();
        }
    }


    private int countTotalWaypoints() {

        int count =
                0;


        for (List<Waypoint> mission
                : allMissions) {


            count +=
                    mission.size();
        }


        return count;
    }


    // ============================================================
    // EXPORT
    // ============================================================

    private void exportLogsAndGeoJsonToFiles() {

        final String logsText =
                tvLogs
                        .getText()
                        .toString();


        new Thread(
                () -> {

                    java.io.File logsFile =
                            ExportManager.exportLogs(
                                    this,
                                    sessionName,
                                    logsText
                            );


                    java.io.File geoJsonFile;


                    try {

                        String geoJsonText =
                                buildGeoJsonString();


                        geoJsonFile =
                                ExportManager.exportGeoJson(
                                        this,
                                        sessionName,
                                        geoJsonText
                                );


                    } catch (JSONException e) {


                        geoJsonFile =
                                null;
                    }


                    final boolean success =
                            logsFile != null
                                    && geoJsonFile != null;


                    final boolean logsOk =
                            logsFile != null;


                    final boolean geoJsonOk =
                            geoJsonFile != null;


                    mainHandler.post(
                            () -> {

                                if (success) {


                                    String dir =
                                            ExportManager
                                                    .exportDirPath(
                                                            this
                                                    );


                                    log(
                                            "Logs et GeoJSON exportés vers : "
                                                    + dir
                                    );


                                    log("Exportés dans : " + dir);


                                } else {


                                    log(
                                            "Échec de l'export (logs : "
                                                    + (
                                                    logsOk
                                                            ? "ok"
                                                            : "échec"
                                            )
                                                    + ", GeoJSON : "
                                                    + (
                                                    geoJsonOk
                                                            ? "ok"
                                                            : "échec"
                                            )
                                                    + ")"
                                    );


                                    log("Échec de l'export — voir les logs");
                                }
                            }
                    );

                },

                "export-mission-files"

        ).start();
    }


    // ============================================================
    // LOG
    // ============================================================

    private void log(
            String message
    ) {

        mainHandler.post(
                () -> {

                    if (tvLogs == null
                            || scrollView == null) {

                        return;
                    }


                    tvLogs.append(
                            message + "\n"
                    );


                    scrollView.post(
                            () ->
                                    scrollView.fullScroll(
                                            ScrollView.FOCUS_DOWN
                                    )
                    );
                }
        );
    }
}
