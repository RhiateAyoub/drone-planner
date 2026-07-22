package com.pfa.droneplanner;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.location.Location;
import android.location.LocationManager;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.slider.Slider;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.maps.model.Polygon;
import com.google.android.gms.maps.model.PolygonOptions;
import com.google.android.gms.maps.model.Polyline;
import com.google.android.gms.maps.model.PolylineOptions;
import com.pfa.droneplanner.utils.FlightSafetyConfig;
import com.pfa.droneplanner.utils.FlightTimeEstimator;
import com.pfa.droneplanner.utils.GridMissionGenerator;
import com.pfa.droneplanner.utils.MissionSessionStore;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import dji.common.mission.waypoint.Waypoint;
import dji.sdk.sdkmanager.DJISDKManager;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.AsyncTask;
import android.os.Build;
import android.widget.Toast;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import dji.common.error.DJIError;
import dji.common.error.DJISDKError;
import dji.sdk.base.BaseComponent;
import dji.sdk.base.BaseProduct;
import dji.sdk.sdkmanager.DJISDKInitEvent;
import dji.sdk.sdkmanager.DJISDKManager;

public class MainActivity extends AppCompatActivity implements OnMapReadyCallback {

    private static final String TAG = "MainActivity";

    private static final String[] REQUIRED_PERMISSION_LIST = new String[]{
            Manifest.permission.VIBRATE,
            Manifest.permission.INTERNET,
            Manifest.permission.ACCESS_WIFI_STATE,
            Manifest.permission.WAKE_LOCK,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_NETWORK_STATE,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.CHANGE_WIFI_STATE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
            Manifest.permission.BLUETOOTH,
            Manifest.permission.BLUETOOTH_ADMIN,
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.READ_PHONE_STATE,
    };
    private final List<String> missingPermission = new ArrayList<>();
    private final AtomicBoolean isRegistrationInProgress = new AtomicBoolean(false);
    private static final int REQUEST_PERMISSION_CODE = 12345;

    private static final int REQUEST_LOCATION_PERMISSION = 101;

    private GoogleMap mMap;

    // ─── Zone (polygone dessiné à la main) ─────────────────────────────
    private final List<LatLng> drawnPolygon = new ArrayList<>();
    private final List<Marker> polygonMarkers = new ArrayList<>();
    private final List<Marker> waypointMarkers = new ArrayList<>(); // markers de la grille générée (WP 0, 1, 2...)
    private Polygon polygonOverlay;     // remplissage rouge une fois validé / fermé
    private Polyline polylineOverlay;   // trait reliant les sommets pendant le dessin
    private boolean drawingMode = false;
    private boolean zoneValidated = false;

    private List<Waypoint> generatedWaypoints = new ArrayList<>();

    // Nom de la session courante : null si jamais sauvegardée/chargée dans cette ouverture d'app.
    private String currentSessionName = null;
    // États de mission (PENDING/DONE) éventuellement chargés depuis une session existante,
    // transmis à MissionActivity pour reprendre exactement où on en était.
    private int[] loadedMissionStates = null;

    private Button btnGenerateGrid;
    private Button btnStartMission;
    private Button btnDefineZone;
    private Button btnUndoPoint;
    private Button btnResetZone;
    private Button btnValidateZone;
    private Button btnRecenterGps;
    private Button btnSaveSession;
    private Button btnLoadSession;
    private TextView tvWaypointCount;
    private TextView tvFlightTimeEstimate;
    private TextView tvModeWarning;
    private TextView tvZoneStatus;
    private TextView tvDrawingHint;
    private TextView tvSessionStatus;

    private RadioGroup radioFlightMode;
    private Slider seekAltitude;
    private Slider seekSpeed;
    private TextView tvAltitudeValue;
    private TextView tvSpeedValue;

    private FlightSafetyConfig.FlightMode currentMode = FlightSafetyConfig.FlightMode.TEST;
    private float selectedAltitudeM = FlightSafetyConfig.TEST_DEFAULT_ALTITUDE_M;
    private float selectedSpeedMs = FlightSafetyConfig.TEST_DEFAULT_SPEED_MS;

    // Surface max raisonnable au-delà de laquelle on avertit en mode TEST
    private static final double SQM_PER_HECTARE = 10000.0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // Enregistrement SDK DJI : passe par la vérification des permissions runtime
        // d'abord, requis par le tutoriel officiel DJI pour Android 6.0+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            checkAndRequestPermissions();
        } else {
            startSDKRegistration();
        }

        btnGenerateGrid  = findViewById(R.id.btn_generate_grid);
        btnStartMission  = findViewById(R.id.btn_start_mission);
        btnDefineZone    = findViewById(R.id.btn_define_zone);
        btnUndoPoint     = findViewById(R.id.btn_undo_point);
        btnResetZone     = findViewById(R.id.btn_reset_zone);
        btnValidateZone  = findViewById(R.id.btn_validate_zone);
        btnRecenterGps   = findViewById(R.id.btn_recenter_gps);
        btnSaveSession   = findViewById(R.id.btn_save_session);
        btnLoadSession   = findViewById(R.id.btn_load_session);
        tvWaypointCount  = findViewById(R.id.tv_waypoint_count);
        tvFlightTimeEstimate = findViewById(R.id.tv_flight_time_estimate);
        tvModeWarning    = findViewById(R.id.tv_mode_warning);
        tvZoneStatus     = findViewById(R.id.tv_zone_status);
        tvDrawingHint    = findViewById(R.id.tv_drawing_hint);
        tvSessionStatus  = findViewById(R.id.tv_session_status);
        radioFlightMode  = findViewById(R.id.radio_flight_mode);
        seekAltitude     = findViewById(R.id.seek_altitude);
        seekSpeed        = findViewById(R.id.seek_speed);
        tvAltitudeValue  = findViewById(R.id.tv_altitude_value);
        tvSpeedValue     = findViewById(R.id.tv_speed_value);

        btnGenerateGrid.setEnabled(false);
        btnStartMission.setEnabled(false);

        // Initialiser la carte
        SupportMapFragment mapFragment = (SupportMapFragment)
                getSupportFragmentManager().findFragmentById(R.id.map);
        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }

        setupModeSelector();
        setupAltitudeSeekBar();
        setupSpeedSeekBar();
        applyModeDefaults(currentMode); // initialise les sliders sur le mode TEST par défaut

        setupZoneDrawingControls();

        btnGenerateGrid.setOnClickListener(v -> generateGrid());
        btnStartMission.setOnClickListener(v -> confirmAndGoToMission());
        btnRecenterGps.setOnClickListener(v -> recenterOnCurrentLocation());
        btnSaveSession.setOnClickListener(v -> promptSaveSession());
        btnLoadSession.setOnClickListener(v -> promptLoadSession());
    }

    /**
     * Vérifie les permissions requises par le SDK DJI, les demande si manquantes.
     */
    private void checkAndRequestPermissions() {
        for (String eachPermission : REQUIRED_PERMISSION_LIST) {
            if (ContextCompat.checkSelfPermission(this, eachPermission)
                    != PackageManager.PERMISSION_GRANTED) {
                missingPermission.add(eachPermission);
            }
        }
        if (missingPermission.isEmpty()) {
            startSDKRegistration();
        } else {
            Toast.makeText(this, "Permissions requises pour le SDK DJI",
                    Toast.LENGTH_SHORT).show();
            ActivityCompat.requestPermissions(this,
                    missingPermission.toArray(new String[0]),
                    REQUEST_PERMISSION_CODE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_PERMISSION_CODE) {
            for (int i = grantResults.length - 1; i >= 0; i--) {
                if (grantResults[i] == PackageManager.PERMISSION_GRANTED) {
                    missingPermission.remove(permissions[i]);
                }
            }
        }
        if (missingPermission.isEmpty()) {
            startSDKRegistration();
        } else {
            Toast.makeText(this, "Permissions manquantes — SDK DJI non initialisé",
                    Toast.LENGTH_LONG).show();
        }
    }

    /**
     * Enregistre l'app auprès du SDK DJI. Protégé par isRegistrationInProgress
     * (AtomicBoolean) pour ne jamais enregistrer deux fois — remplace le
     * hasSDKRegistered() déprécié en s'appuyant uniquement sur le callback
     * onRegister() pour connaître l'état réel de l'enregistrement.
     */
    private void startSDKRegistration() {
        if (isRegistrationInProgress.compareAndSet(false, true)) {
            AsyncTask.execute(() -> {
                Log.d(TAG, "Enregistrement SDK DJI en cours...");
                DJISDKManager.getInstance().registerApp(
                        MainActivity.this.getApplicationContext(),
                        new DJISDKManager.SDKManagerCallback() {

                            @Override
                            public void onRegister(DJIError djiError) {
                                if (djiError == DJISDKError.REGISTRATION_SUCCESS) {
                                    Log.d(TAG, "SDK enregistré avec succès");
                                    DJISDKManager.getInstance().startConnectionToProduct();
                                    runOnUiThread(() -> Toast.makeText(MainActivity.this,
                                            "SDK DJI enregistré", Toast.LENGTH_SHORT).show());
                                } else {
                                    Log.e(TAG, "Échec enregistrement : "
                                            + (djiError != null ? djiError.getDescription() : "inconnu"));
                                    runOnUiThread(() -> Toast.makeText(MainActivity.this,
                                            "Échec enregistrement SDK — vérifiez la clé et internet",
                                            Toast.LENGTH_LONG).show());
                                    // Permet un nouvel essai si l'enregistrement échoue
                                    isRegistrationInProgress.set(false);
                                }
                            }

                            @Override
                            public void onProductDisconnect() {
                                Log.d(TAG, "Drone déconnecté");
                            }

                            @Override
                            public void onProductConnect(BaseProduct product) {
                                if (product != null) {
                                    Log.d(TAG, "Drone connecté : " + product.getModel());
                                }
                            }

                            @Override
                            public void onProductChanged(BaseProduct product) {
                                Log.d(TAG, "Produit changé : "
                                        + (product != null ? product.getModel() : "null"));
                            }

                            @Override
                            public void onComponentChange(BaseProduct.ComponentKey key,
                                                          BaseComponent oldComponent,
                                                          BaseComponent newComponent) {
                                Log.d(TAG, "Composant changé : " + key.name());
                            }

                            @Override
                            public void onInitProcess(DJISDKInitEvent event, int totalProcess) {
                                Log.d(TAG, "Init SDK : " + event.getInitializationState());
                            }

                            @Override
                            public void onDatabaseDownloadProgress(long current, long total) {
                                Log.d(TAG, "DB : " + current + "/" + total);
                            }
                        });
            });
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // Carte — initialisation et centrage GPS
    // ─────────────────────────────────────────────────────────────────

    @Override
    public void onMapReady(GoogleMap googleMap) {
        mMap = googleMap;

        mMap.setOnMapClickListener(this::onMapTapped);

        if (hasLocationPermission()) {
            enableMyLocationLayer();
            centerOnLastKnownLocation();
        } else {
            requestLocationPermission();
            // Vue par défaut en attendant la permission (large, pas centrée sur un lieu précis)
            mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(31.7917, -7.0926), 5));
        }
    }

    private boolean hasLocationPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestLocationPermission() {
        ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.ACCESS_FINE_LOCATION},
                REQUEST_LOCATION_PERMISSION);
    }

    private void enableMyLocationLayer() {
        if (mMap == null || !hasLocationPermission()) return;
        try {
            mMap.setMyLocationEnabled(true);
        } catch (SecurityException ignored) {
            // Permission révoquée entre le check et l'appel — improbable mais on protège.
        }
    }

    private void recenterOnCurrentLocation() {
        if (!hasLocationPermission()) {
            requestLocationPermission();
            return;
        }
        centerOnLastKnownLocation();
    }

    /**
     * Utilise le LocationManager natif Android (pas de dépendance supplémentaire
     * type FusedLocationProvider) pour récupérer la dernière position connue et
     * centrer la carte. Suffisant pour un centrage initial sur le terrain de test.
     */
    private void centerOnLastKnownLocation() {
        if (!hasLocationPermission()) return;
        try {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            if (lm == null) return;

            Location best = null;
            for (String provider : lm.getAllProviders()) {
                try {
                    Location loc = lm.getLastKnownLocation(provider);
                    if (loc != null && (best == null || loc.getAccuracy() < best.getAccuracy())) {
                        best = loc;
                    }
                } catch (SecurityException | IllegalArgumentException ignored) {}
            }

            if (best != null && mMap != null) {
                LatLng here = new LatLng(best.getLatitude(), best.getLongitude());
                mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(here, 17));
            } else {
                Toast.makeText(this,
                        "Position GPS indisponible pour le moment (activez le GPS et réessayez).",
                        Toast.LENGTH_LONG).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Impossible de récupérer la position : " + e.getMessage(),
                    Toast.LENGTH_SHORT).show();
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // Dessin de la zone (polygone manuel)
    // ─────────────────────────────────────────────────────────────────

    private void setupZoneDrawingControls() {
        btnDefineZone.setOnClickListener(v -> startDrawingMode());
        btnUndoPoint.setOnClickListener(v -> undoLastPoint());
        btnResetZone.setOnClickListener(v -> confirmResetZone());
        btnValidateZone.setOnClickListener(v -> validateZone());
    }

    private void startDrawingMode() {
        if (zoneValidated) {
            // On ne redessine pas par-dessus une zone déjà validée sans confirmation,
            // pour éviter d'écraser par erreur une zone qu'on vient de valider.
            new AlertDialog.Builder(this)
                    .setTitle("Redéfinir la zone ?")
                    .setMessage("Une zone est déjà validée. La grille générée (si existante) sera effacée.")
                    .setPositiveButton("Continuer", (d, w) -> {
                        clearZoneCompletely();
                        enterDrawingMode();
                    })
                    .setNegativeButton("Annuler", null)
                    .show();
            return;
        }
        enterDrawingMode();
    }

    private void enterDrawingMode() {
        drawingMode = true;
        tvDrawingHint.setVisibility(View.VISIBLE);
        btnDefineZone.setEnabled(false);
        updateZoneStatusLabel();
        updateZoneButtonsState();
    }

    private void onMapTapped(LatLng latLng) {
        if (!drawingMode) return;

        drawnPolygon.add(latLng);
        int index = drawnPolygon.size();

        Marker marker = mMap.addMarker(new MarkerOptions()
                .position(latLng)
                .title("Sommet " + index)
                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN)));
        if (marker != null) {
            polygonMarkers.add(marker);
        }

        redrawDrawingOverlay();
        updateZoneStatusLabel();
        updateZoneButtonsState();
    }

    private void redrawDrawingOverlay() {
        if (polylineOverlay != null) {
            polylineOverlay.remove();
            polylineOverlay = null;
        }
        if (drawnPolygon.size() >= 2) {
            // On ferme visuellement le tracé (dernier point → premier point) pour
            // prévisualiser le polygone avant validation, sans encore créer le Polygon final.
            List<LatLng> loopPreview = new ArrayList<>(drawnPolygon);
            loopPreview.add(drawnPolygon.get(0));
            polylineOverlay = mMap.addPolyline(new PolylineOptions()
                    .addAll(loopPreview)
                    .color(Color.parseColor("#1A237E"))
                    .width(4f));
        }
    }

    private void undoLastPoint() {
        if (drawnPolygon.isEmpty()) return;
        drawnPolygon.remove(drawnPolygon.size() - 1);

        Marker lastMarker = polygonMarkers.remove(polygonMarkers.size() - 1);
        lastMarker.remove();

        redrawDrawingOverlay();
        updateZoneStatusLabel();
        updateZoneButtonsState();
    }

    private void confirmResetZone() {
        new AlertDialog.Builder(this)
                .setTitle("Recommencer le dessin de zone ?")
                .setMessage("Tous les sommets placés seront effacés.")
                .setPositiveButton("Recommencer", (d, w) -> {
                    clearZoneCompletely();
                    enterDrawingMode();
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void clearZoneCompletely() {
        for (Marker m : polygonMarkers) {
            m.remove();
        }
        polygonMarkers.clear();
        drawnPolygon.clear();

        if (polylineOverlay != null) {
            polylineOverlay.remove();
            polylineOverlay = null;
        }
        if (polygonOverlay != null) {
            polygonOverlay.remove();
            polygonOverlay = null;
        }

        // Inconditionnel : même si generatedWaypoints était déjà vide (désync improbable
        // mais possible), on s'assure qu'aucun marker de grille ne reste affiché.
        clearWaypointMarkers();

        zoneValidated = false;
        drawingMode = false;
        tvDrawingHint.setVisibility(View.GONE);

        invalidateGeneratedGrid();
        btnGenerateGrid.setEnabled(false);
        updateZoneStatusLabel();
        updateZoneButtonsState();
    }

    private void validateZone() {
        if (drawnPolygon.size() < 3) {
            Toast.makeText(this, "Il faut au moins 3 points pour définir une zone.", Toast.LENGTH_SHORT).show();
            return;
        }

        double areaHa = computePolygonAreaHectares(drawnPolygon);

        if (currentMode == FlightSafetyConfig.FlightMode.TEST
                && areaHa > FlightSafetyConfig.TEST_MAX_AREA_HA) {
            new AlertDialog.Builder(this)
                    .setTitle("⚠ Zone large pour un test")
                    .setMessage(String.format(Locale.FRANCE,
                            "La zone dessinée fait environ %.2f ha, ce qui dépasse la taille " +
                                    "recommandée pour un premier vol test (%.1f ha).\n\n" +
                                    "Pour un premier test terrain, préférez une zone petite et dégagée " +
                                    "(terrain de foot, parking).", areaHa, FlightSafetyConfig.TEST_MAX_AREA_HA))
                    .setPositiveButton("Valider quand même", (d, w) -> finalizeZoneValidation(areaHa))
                    .setNegativeButton("Revoir la zone", null)
                    .show();
            return;
        }

        finalizeZoneValidation(areaHa);
    }

    private void finalizeZoneValidation(double areaHa) {
        zoneValidated = true;
        drawingMode = false;
        tvDrawingHint.setVisibility(View.GONE);

        // Nettoyer les markers de sommets et le tracé provisoire, remplacés par le polygone final
        for (Marker m : polygonMarkers) {
            m.remove();
        }
        polygonMarkers.clear();
        if (polylineOverlay != null) {
            polylineOverlay.remove();
            polylineOverlay = null;
        }

        drawFinalPolygon();

        updateZoneStatusLabel();
        updateZoneButtonsState();
        btnGenerateGrid.setEnabled(true);

        Toast.makeText(this, String.format(Locale.FRANCE,
                        "Zone validée : %d points, ~%.2f ha", drawnPolygon.size(), areaHa),
                Toast.LENGTH_SHORT).show();
    }

    private void drawFinalPolygon() {
        if (polygonOverlay != null) {
            polygonOverlay.remove();
        }
        polygonOverlay = mMap.addPolygon(new PolygonOptions()
                .addAll(drawnPolygon)
                .strokeColor(Color.RED)
                .strokeWidth(3f)
                .fillColor(Color.argb(50, 255, 0, 0)));
    }

    private void updateZoneStatusLabel() {
        if (zoneValidated) {
            double areaHa = computePolygonAreaHectares(drawnPolygon);
            tvZoneStatus.setText(String.format(Locale.FRANCE,
                    "✓ Zone validée — %d points, ~%.2f ha", drawnPolygon.size(), areaHa));
            tvZoneStatus.setTextColor(Color.parseColor("#2E7D32"));
        } else if (drawingMode) {
            int n = drawnPolygon.size();
            tvZoneStatus.setText(n + " point(s) placé(s)" +
                    (n < 3 ? " — minimum 3 pour valider" : " — prêt à valider"));
            tvZoneStatus.setTextColor(Color.parseColor("#1A237E"));
        } else {
            tvZoneStatus.setText("Aucune zone définie — touchez « Définir zone » pour commencer");
            tvZoneStatus.setTextColor(Color.BLACK);
        }
    }

    private void updateZoneButtonsState() {
        btnDefineZone.setEnabled(!drawingMode);
        btnUndoPoint.setEnabled(drawingMode && !drawnPolygon.isEmpty());
        btnResetZone.setEnabled(drawingMode || zoneValidated);
        btnValidateZone.setEnabled(drawingMode && drawnPolygon.size() >= 3);
    }

    /**
     * Calcule la surface approximative d'un polygone en hectares, en projetant
     * localement en mètres autour de la latitude moyenne (suffisant pour de
     * petites zones de test ; pas une projection cartographique rigoureuse).
     */
    private double computePolygonAreaHectares(List<LatLng> poly) {
        if (poly.size() < 3) return 0.0;

        double midLat = 0;
        for (LatLng p : poly) midLat += p.latitude;
        midLat /= poly.size();

        double latPerM = 1.0 / 111320.0;
        double lngPerM = 1.0 / (111320.0 * Math.cos(Math.toRadians(midLat)));

        // Conversion en mètres relatifs (équirectangulaire simple, ok à petite échelle)
        List<double[]> pts = new ArrayList<>();
        for (LatLng p : poly) {
            pts.add(new double[]{ p.longitude / lngPerM, p.latitude / latPerM });
        }

        double area = 0;
        int n = pts.size();
        for (int i = 0; i < n; i++) {
            double[] a = pts.get(i);
            double[] b = pts.get((i + 1) % n);
            area += a[0] * b[1] - b[0] * a[1];
        }
        area = Math.abs(area) / 2.0;
        return area / SQM_PER_HECTARE;
    }

    // ─────────────────────────────────────────────────────────────────
    // Sélection du mode de vol (TEST / PRODUCTION)
    // ─────────────────────────────────────────────────────────────────

    private void setupModeSelector() {
        radioFlightMode.setOnCheckedChangeListener((group, checkedId) -> {
            if (checkedId == R.id.radio_mode_test) {
                currentMode = FlightSafetyConfig.FlightMode.TEST;
            } else {
                currentMode = FlightSafetyConfig.FlightMode.PRODUCTION;
            }
            applyModeDefaults(currentMode);
        });
    }

    private void applyModeDefaults(FlightSafetyConfig.FlightMode mode) {
        if (mode == FlightSafetyConfig.FlightMode.TEST) {
            selectedAltitudeM = FlightSafetyConfig.TEST_DEFAULT_ALTITUDE_M; // 20m, mini SDK
            selectedSpeedMs   = FlightSafetyConfig.TEST_DEFAULT_SPEED_MS;   // 0.5 m/s
            tvModeWarning.setText("Mode TEST : altitude " + (int) FlightSafetyConfig.MIN_ALTITUDE_SDK_M +
                    "m (minimum accepté par le SDK DJI pour une mission automatique) et vitesse " +
                    FlightSafetyConfig.TEST_DEFAULT_SPEED_MS + " m/s. " +
                    "Overlap/sidelap réduits (" + (int) (FlightSafetyConfig.TEST_OVERLAP_PCT * 100) +
                    "%/" + (int) (FlightSafetyConfig.TEST_SIDELAP_PCT * 100) + "%) : moins de waypoints, " +
                    "photos non exploitables pour cartographie — uniquement pour valider le système.\n" +
                    "⚠ Pour voler à 1-2m, pilotez en MANUEL (stick RC), aucune mission automatique " +
                    "ne peut descendre sous " + (int) FlightSafetyConfig.MIN_ALTITUDE_SDK_M + "m.");
            tvModeWarning.setTextColor(Color.parseColor("#B71C1C"));
        } else {
            selectedAltitudeM = FlightSafetyConfig.PROD_DEFAULT_ALTITUDE_M; // 80m
            selectedSpeedMs   = FlightSafetyConfig.PROD_DEFAULT_SPEED_MS;   // 8 m/s
            tvModeWarning.setText("Mode PRODUCTION : paramètres de mission réelle. " +
                    "Assurez-vous d'avoir validé un vol test au préalable.");
            tvModeWarning.setTextColor(Color.parseColor("#E65100"));
        }
        syncSeekBarsFromSelectedValues();
        // Toute génération de grille précédente n'est plus valide avec les nouveaux paramètres
        invalidateGeneratedGrid();
    }

    private void syncSeekBarsFromSelectedValues() {
        // Slider Material utilise directement des valeurs réelles (valueFrom/valueTo),
        // plus besoin de mapping progress->valeur comme avec l'ancien SeekBar.
        seekAltitude.setValue(clampToSliderRange(selectedAltitudeM,
                seekAltitude.getValueFrom(), seekAltitude.getValueTo()));
        seekSpeed.setValue(clampToSliderRange(selectedSpeedMs,
                seekSpeed.getValueFrom(), seekSpeed.getValueTo()));

        updateAltitudeLabel();
        updateSpeedLabel();
    }

    /** Évite une IllegalArgumentException si jamais une valeur calculée sort des bornes du Slider. */
    private float clampToSliderRange(float value, float from, float to) {
        return Math.max(from, Math.min(to, value));
    }

    // ─────────────────────────────────────────────────────────────────
    // Sliders altitude / vitesse avec garde-fous
    // ─────────────────────────────────────────────────────────────────

    private void setupAltitudeSeekBar() {
        // addOnChangeListener : appelé à chaque mouvement, même pendant le glissement —
        // équivalent de l'ancien onProgressChanged(). Met à jour le libellé en direct.
        seekAltitude.addOnChangeListener((slider, value, fromUser) -> {
            selectedAltitudeM = value;
            updateAltitudeLabel();
        });

        // addOnSliderTouchListener : équivalent de onStartTrackingTouch/onStopTrackingTouch
        // de l'ancien SeekBar — onStopTrackingTouch est le moment où on valide vraiment
        // la valeur (garde-fou sécurité) et où on invalide la grille déjà générée.
        seekAltitude.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(Slider slider) {}

            @Override
            public void onStopTrackingTouch(Slider slider) {
                FlightSafetyConfig.ValidationResult result =
                        FlightSafetyConfig.validateAltitude(selectedAltitudeM);
                if (!result.valid) {
                    Toast.makeText(MainActivity.this, result.message, Toast.LENGTH_LONG).show();
                    selectedAltitudeM = FlightSafetyConfig.clampAltitude(selectedAltitudeM);
                    syncSeekBarsFromSelectedValues();
                } else if (result.isWarningOnly) {
                    Toast.makeText(MainActivity.this, "⚠ " + result.message, Toast.LENGTH_LONG).show();
                }
                invalidateGeneratedGrid();
            }
        });
    }

    private void setupSpeedSeekBar() {
        seekSpeed.addOnChangeListener((slider, value, fromUser) -> {
            selectedSpeedMs = value;
            updateSpeedLabel();
        });

        seekSpeed.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(Slider slider) {}

            @Override
            public void onStopTrackingTouch(Slider slider) {
                FlightSafetyConfig.ValidationResult result =
                        FlightSafetyConfig.validateSpeed(selectedSpeedMs);
                if (!result.valid) {
                    Toast.makeText(MainActivity.this, result.message, Toast.LENGTH_LONG).show();
                    selectedSpeedMs = FlightSafetyConfig.clampSpeed(selectedSpeedMs);
                    syncSeekBarsFromSelectedValues();
                }
                invalidateGeneratedGrid();
            }
        });
    }


    private void updateAltitudeLabel() {
        tvAltitudeValue.setText(String.format(Locale.FRANCE, "%.0fm", selectedAltitudeM));
        boolean veryLow = selectedAltitudeM <= FlightSafetyConfig.MIN_ALTITUDE_SDK_M + 10f;
        tvAltitudeValue.setTextColor(veryLow ? Color.parseColor("#B71C1C") : Color.BLACK);
    }

    private void updateSpeedLabel() {
        tvSpeedValue.setText(String.format(Locale.FRANCE, "%.1f m/s", selectedSpeedMs));
    }

    private void invalidateGeneratedGrid() {
        if (!generatedWaypoints.isEmpty()) {
            generatedWaypoints = new ArrayList<>();
            clearWaypointMarkers();
            btnStartMission.setEnabled(false);
            btnSaveSession.setEnabled(false);
            tvWaypointCount.setText("Paramètres ou zone modifiés : régénérez la grille avant de lancer la mission.");
            tvWaypointCount.setVisibility(View.VISIBLE);
            tvFlightTimeEstimate.setVisibility(View.GONE);
        }
    }

    /** Efface tous les markers de la grille (WP 0, 1, 2...) actuellement affichés sur la carte. */
    private void clearWaypointMarkers() {
        for (Marker m : waypointMarkers) {
            m.remove();
        }
        waypointMarkers.clear();
    }

    // ─────────────────────────────────────────────────────────────────
    // Sessions (sauvegarde / reprise sur plusieurs jours, plusieurs vols)
    // ─────────────────────────────────────────────────────────────────

    private void promptSaveSession() {
        if (!zoneValidated || generatedWaypoints.isEmpty()) {
            Toast.makeText(this, "Générez d'abord la grille avant de sauvegarder la session.",
                    Toast.LENGTH_LONG).show();
            return;
        }

        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        if (currentSessionName != null) {
            input.setText(currentSessionName);
        } else {
            input.setHint("ex : Zone Test 1, Sidi Maafa...");
        }

        new AlertDialog.Builder(this)
                .setTitle("Nom de la session")
                .setView(input)
                .setPositiveButton("Sauvegarder", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(this, "Nom de session vide, sauvegarde annulée.",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    doSaveSession(name);
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void doSaveSession(String name) {
        boolean overwritingDifferentSession = currentSessionName != null
                && !currentSessionName.equals(name)
                && MissionSessionStore.exists(this, name);

        if (overwritingDifferentSession) {
            new AlertDialog.Builder(this)
                    .setTitle("Remplacer la session existante ?")
                    .setMessage("Une session nommée « " + name + " » existe déjà. La remplacer ?")
                    .setPositiveButton("Remplacer", (d, w) -> performSave(name))
                    .setNegativeButton("Annuler", null)
                    .show();
        } else {
            performSave(name);
        }
    }

    private void performSave(String name) {
        MissionSessionStore.Session session = new MissionSessionStore.Session();
        session.name = name;
        session.savedAtMillis = System.currentTimeMillis();
        session.polygon = new ArrayList<>(drawnPolygon);
        session.flightMode = currentMode.name();
        session.altitudeM = selectedAltitudeM;
        session.speedMs = selectedSpeedMs;
        session.expectedWaypointCount = generatedWaypoints.size();

        // Si on sauvegarde sous le même nom que la session déjà chargée, on conserve
        // l'état des missions déjà accompli plutôt que de le réinitialiser à zéro.
        if (name.equals(currentSessionName) && loadedMissionStates != null) {
            session.missionStates = loadedMissionStates;
        } else {
            int nbMissions = (int) Math.ceil(generatedWaypoints.size() / 99.0);
            session.missionStates = new int[Math.max(nbMissions, 1)];
        }

        boolean ok = MissionSessionStore.save(this, session);
        if (ok) {
            currentSessionName = name;
            loadedMissionStates = session.missionStates;
            tvSessionStatus.setText("💾 Session « " + name + " » sauvegardée");
            tvSessionStatus.setVisibility(View.VISIBLE);
            Toast.makeText(this, "Session « " + name + " » sauvegardée", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "Échec de la sauvegarde de la session.", Toast.LENGTH_LONG).show();
        }
    }

    private void promptLoadSession() {
        List<String> names = MissionSessionStore.listSessionNames(this);
        if (names.isEmpty()) {
            Toast.makeText(this, "Aucune session sauvegardée pour le moment.", Toast.LENGTH_LONG).show();
            return;
        }

        String[] items = names.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle("Charger une session")
                .setItems(items, (dialog, which) -> confirmLoadSession(items[which]))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void confirmLoadSession(String name) {
        boolean hasUnsavedWork = !drawnPolygon.isEmpty() || !generatedWaypoints.isEmpty();
        if (hasUnsavedWork) {
            new AlertDialog.Builder(this)
                    .setTitle("Charger « " + name + " » ?")
                    .setMessage("La zone et la grille actuelles (non sauvegardées) seront remplacées.")
                    .setPositiveButton("Charger", (d, w) -> doLoadSession(name))
                    .setNegativeButton("Annuler", null)
                    .show();
        } else {
            doLoadSession(name);
        }
    }

    private void doLoadSession(String name) {
        MissionSessionStore.Session session = MissionSessionStore.load(this, name);
        if (session == null) {
            Toast.makeText(this, "Impossible de charger la session « " + name + " » " +
                    "(fichier introuvable ou corrompu).", Toast.LENGTH_LONG).show();
            return;
        }
        if (session.polygon.size() < 3) {
            Toast.makeText(this, "Session « " + name + " » invalide : zone incomplète.",
                    Toast.LENGTH_LONG).show();
            return;
        }

        // Repartir d'un état propre avant de réinjecter la session chargée
        clearZoneCompletely();

        drawnPolygon.addAll(session.polygon);
        zoneValidated = true;
        drawingMode = false;
        tvDrawingHint.setVisibility(View.GONE);
        drawFinalPolygon();

        try {
            currentMode = FlightSafetyConfig.FlightMode.valueOf(session.flightMode);
        } catch (IllegalArgumentException e) {
            currentMode = FlightSafetyConfig.FlightMode.TEST;
        }
        radioFlightMode.setOnCheckedChangeListener(null); // éviter de déclencher applyModeDefaults
        radioFlightMode.check(currentMode == FlightSafetyConfig.FlightMode.TEST
                ? R.id.radio_mode_test : R.id.radio_mode_production);
        setupModeSelector(); // ré-attache le listener normal pour les changements futurs

        selectedAltitudeM = FlightSafetyConfig.clampAltitude(session.altitudeM);
        selectedSpeedMs = FlightSafetyConfig.clampSpeed(session.speedMs);
        syncSeekBarsFromSelectedValues();
        updateModeWarningTextOnly(); // sans réinitialiser les valeurs qu'on vient de charger

        currentSessionName = session.name;
        loadedMissionStates = session.missionStates;

        // Régénérer la grille déterministiquement à partir du polygone + paramètres chargés.
        regenerateGridFromLoadedSession(session);

        int done = session.countDone();
        int total = session.missionStates.length;
        tvSessionStatus.setText("📂 Session « " + session.name + " » chargée — " +
                done + "/" + total + " mission(s) déjà terminée(s)");
        tvSessionStatus.setVisibility(View.VISIBLE);
        updateZoneStatusLabel();
        updateZoneButtonsState();
    }

    /** Régénère silencieusement la grille (sans toasts) après chargement d'une session. */
    private void regenerateGridFromLoadedSession(MissionSessionStore.Session session) {
        double overlap = FlightSafetyConfig.overlapForMode(currentMode);
        double sidelap = FlightSafetyConfig.sidelapForMode(currentMode);

        generatedWaypoints = GridMissionGenerator.generate(
                drawnPolygon, selectedAltitudeM, overlap, sidelap);

        clearWaypointMarkers();
        for (int i = 0; i < generatedWaypoints.size(); i++) {
            Waypoint wp = generatedWaypoints.get(i);
            LatLng pos = new LatLng(wp.coordinate.getLatitude(), wp.coordinate.getLongitude());
            Marker marker = mMap.addMarker(new MarkerOptions()
                    .position(pos)
                    .title("WP " + i)
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_BLUE))
                    .anchor(0.5f, 0.5f));
            if (marker != null) waypointMarkers.add(marker);
        }

        int total = generatedWaypoints.size();
        int nbMissions = (int) Math.ceil(total / 99.0);
        tvWaypointCount.setText(total + " waypoints (session « " + session.name + " ») — " +
                nbMissions + " mission(s) — altitude " + (int) selectedAltitudeM +
                "m, vitesse " + selectedSpeedMs + " m/s");
        tvWaypointCount.setVisibility(View.VISIBLE);
        btnStartMission.setEnabled(total > 0);
        btnSaveSession.setEnabled(total > 0);
        // Bug corrigé : clearZoneCompletely() (appelé plus haut dans doLoadSession())
        // désactive btnGenerateGrid sans que rien ne le réactive ensuite. Sans cette
        // ligne, l'utilisateur ne peut plus régénérer la grille après avoir chargé une
        // session, même pour juste changer l'altitude/vitesse/mode sur la même zone —
        // le bouton restait grisé alors que la zone chargée est parfaitement valide.
        btnGenerateGrid.setEnabled(true);

        // Si la session reprise a déjà au moins une mission terminée, on parle de
        // "continuer" plutôt que de "lancer", pour que ce soit immédiatement clair
        // qu'on reprend un travail déjà en cours plutôt qu'on recommence de zéro.
        int alreadyDone = session.countDone();
        btnStartMission.setText(alreadyDone > 0 ? "▶ Continuer mission" : "Lancer mission");

        if (total != session.expectedWaypointCount) {
            Toast.makeText(this,
                    "⚠ La grille régénérée (" + total + " WP) diffère du nombre attendu (" +
                            session.expectedWaypointCount + " WP). L'algorithme de génération a peut-être " +
                            "changé depuis la sauvegarde — vérifiez la mission avant de voler.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Met à jour uniquement le texte d'avertissement de mode sans toucher aux valeurs altitude/vitesse. */
    private void updateModeWarningTextOnly() {
        if (currentMode == FlightSafetyConfig.FlightMode.TEST) {
            tvModeWarning.setText("Mode TEST : altitude " + (int) FlightSafetyConfig.MIN_ALTITUDE_SDK_M +
                    "m (minimum accepté par le SDK DJI pour une mission automatique). " +
                    "Overlap/sidelap réduits (" + (int) (FlightSafetyConfig.TEST_OVERLAP_PCT * 100) +
                    "%/" + (int) (FlightSafetyConfig.TEST_SIDELAP_PCT * 100) + "%).");
            tvModeWarning.setTextColor(Color.parseColor("#B71C1C"));
        } else {
            tvModeWarning.setText("Mode PRODUCTION : paramètres de mission réelle.");
            tvModeWarning.setTextColor(Color.parseColor("#E65100"));
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // Génération de la grille
    // ─────────────────────────────────────────────────────────────────

    /**
     * Segmente une liste de waypoints en sous-listes de chunkSize max, pour estimer
     * le temps de vol par mission AVANT même d'aller sur MissionActivity (qui fait sa
     * propre segmentation identique). Volontairement dupliqué ici en local plutôt que
     * d'extraire une dépendance entre les deux activités pour un calcul aussi simple.
     */
    private List<List<Waypoint>> segmentForPreview(List<Waypoint> all, int chunkSize) {
        List<List<Waypoint>> segments = new ArrayList<>();
        for (int i = 0; i < all.size(); i += chunkSize) {
            int end = Math.min(i + chunkSize, all.size());
            segments.add(all.subList(i, end));
        }
        return segments;
    }

    private void generateGrid() {
        if (mMap == null) {
            Toast.makeText(this, "Carte non prête", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!zoneValidated || drawnPolygon.size() < 3) {
            Toast.makeText(this, "Définissez et validez une zone avant de générer la grille.",
                    Toast.LENGTH_LONG).show();
            return;
        }

        // Validation finale avant génération — défense en profondeur
        FlightSafetyConfig.ValidationResult altResult =
                FlightSafetyConfig.validateAltitude(selectedAltitudeM);
        if (!altResult.valid) {
            Toast.makeText(this, altResult.message, Toast.LENGTH_LONG).show();
            return;
        }
        FlightSafetyConfig.ValidationResult speedResult =
                FlightSafetyConfig.validateSpeed(selectedSpeedMs);
        if (!speedResult.valid) {
            Toast.makeText(this, speedResult.message, Toast.LENGTH_LONG).show();
            return;
        }

        // Effacer les waypoints d'une précédente grille (sinon ils restent affichés
        // par-dessus la nouvelle zone, même après un "Recommencer" + redessin).
        clearWaypointMarkers();

        // Redessiner le polygone validé (au cas où des markers de waypoints l'aient recouvert)
        drawFinalPolygon();

        // Overlap/sidelap dépendent du mode : réduits en TEST (juste pour valider le
        // système, pas pour produire des photos exploitables), pleins en PRODUCTION
        // (pensés pour une vraie photogrammétrie).
        double overlap = FlightSafetyConfig.overlapForMode(currentMode);
        double sidelap = FlightSafetyConfig.sidelapForMode(currentMode);

        generatedWaypoints = GridMissionGenerator.generate(
                drawnPolygon,
                selectedAltitudeM,
                overlap,
                sidelap
        );

        for (int i = 0; i < generatedWaypoints.size(); i++) {
            Waypoint wp = generatedWaypoints.get(i);
            LatLng pos = new LatLng(wp.coordinate.getLatitude(), wp.coordinate.getLongitude());
            Marker marker = mMap.addMarker(new MarkerOptions()
                    .position(pos)
                    .title("WP " + i)
                    .icon(BitmapDescriptorFactory.defaultMarker(
                            BitmapDescriptorFactory.HUE_BLUE))
                    .anchor(0.5f, 0.5f));
            if (marker != null) {
                waypointMarkers.add(marker);
            }
        }

        int total = generatedWaypoints.size();
        int nbMissions = (int) Math.ceil(total / 99.0);

        // Estimation du temps de vol PAR MISSION segmentée (99 WP max chacune), puisque
        // chaque mission est volée séparément avec recharge de batterie entre chacune —
        // c'est cette durée-là qui doit être comparée à l'autonomie de la batterie, pas
        // le temps cumulé de toute la grille.
        List<List<Waypoint>> previewMissions = segmentForPreview(generatedWaypoints, 99);
        FlightTimeEstimator.Estimate worstEstimate = null;
        for (List<Waypoint> m : previewMissions) {
            FlightTimeEstimator.Estimate est = FlightTimeEstimator.estimate(m, selectedSpeedMs);
            if (worstEstimate == null || est.durationSeconds > worstEstimate.durationSeconds) {
                worstEstimate = est;
            }
        }

        tvWaypointCount.setText(total + " waypoints générés — " + nbMissions +
                " mission(s) segmentée(s) (99 WP max/mission DJI) — altitude " +
                (int) selectedAltitudeM + "m, vitesse " + selectedSpeedMs + " m/s, overlap " +
                (int) (overlap * 100) + "%/sidelap " + (int) (sidelap * 100) + "%");
        tvWaypointCount.setVisibility(View.VISIBLE);

        if (worstEstimate != null) {
            String timeMsg = "⏱ Mission la plus longue : ~" + worstEstimate.formatDuration() +
                    " de vol (" + worstEstimate.formatDistance() + ")";
            if (worstEstimate.exceedsBatteryCapacity) {
                tvFlightTimeEstimate.setTextColor(Color.parseColor("#B71C1C"));
                timeMsg += " — ⚠ DÉPASSE l'autonomie batterie (" +
                        (int) FlightSafetyConfig.BATTERY_FLIGHT_TIME_MIN + " min) !";
            } else if (worstEstimate.exceedsWarningThreshold) {
                tvFlightTimeEstimate.setTextColor(Color.parseColor("#E65100"));
                timeMsg += " — ⚠ proche de l'autonomie batterie (~" +
                        (int) FlightSafetyConfig.BATTERY_FLIGHT_TIME_MIN + " min)";
            } else {
                tvFlightTimeEstimate.setTextColor(Color.parseColor("#2E7D32"));
            }
            tvFlightTimeEstimate.setText(timeMsg);
            tvFlightTimeEstimate.setVisibility(View.VISIBLE);
        } else {
            tvFlightTimeEstimate.setVisibility(View.GONE);
        }

        btnStartMission.setEnabled(total > 0);
        btnStartMission.setText("Lancer mission");
        btnSaveSession.setEnabled(total > 0);
        if (total == 0) {
            Toast.makeText(this, "Aucun waypoint généré : la zone est peut-être trop petite " +
                    "par rapport à l'empreinte caméra à cette altitude.", Toast.LENGTH_LONG).show();
        } else if (currentMode == FlightSafetyConfig.FlightMode.TEST) {
            Toast.makeText(this, total + " waypoints — overlap réduit (mode TEST, photos non " +
                    "exploitables pour cartographie)", Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, total + " waypoints affichés sur la carte", Toast.LENGTH_SHORT).show();
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // Confirmation avant de passer à l'écran de mission (upload/vol réel)
    // ─────────────────────────────────────────────────────────────────

    private void confirmAndGoToMission() {
        if (generatedWaypoints.isEmpty()) {
            Toast.makeText(this, "Générez d'abord la grille", Toast.LENGTH_SHORT).show();
            return;
        }

        int nbMissions = (int) Math.ceil(generatedWaypoints.size() / 99.0);
        String modeLabel = currentMode == FlightSafetyConfig.FlightMode.TEST
                ? "TEST (sûr)" : "PRODUCTION";
        double areaHa = computePolygonAreaHectares(drawnPolygon);

        // Temps de vol estimé de la mission la plus longue (celle qui doit tenir sur
        // une seule charge de batterie) — la même logique que l'affichage après génération.
        List<List<Waypoint>> previewMissions = segmentForPreview(generatedWaypoints, 99);
        FlightTimeEstimator.Estimate worstEstimate = null;
        for (List<Waypoint> m : previewMissions) {
            FlightTimeEstimator.Estimate est = FlightTimeEstimator.estimate(m, selectedSpeedMs);
            if (worstEstimate == null || est.durationSeconds > worstEstimate.durationSeconds) {
                worstEstimate = est;
            }
        }

        StringBuilder msg = new StringBuilder();
        msg.append("Mode : ").append(modeLabel).append("\n")
                .append("Zone : ").append(drawnPolygon.size()).append(" points, ~")
                .append(String.format(Locale.FRANCE, "%.2f", areaHa)).append(" ha\n")
                .append("Altitude : ").append((int) selectedAltitudeM).append(" m\n")
                .append("Vitesse : ").append(selectedSpeedMs).append(" m/s\n")
                .append("Waypoints : ").append(generatedWaypoints.size())
                .append(" (").append(nbMissions).append(" mission(s) séquentielle(s))\n");

        if (worstEstimate != null) {
            msg.append("⏱ Mission la plus longue : ~").append(worstEstimate.formatDuration())
                    .append(" de vol estimé (autonomie batterie ~")
                    .append((int) FlightSafetyConfig.BATTERY_FLIGHT_TIME_MIN).append(" min)\n");
            if (worstEstimate.exceedsBatteryCapacity) {
                msg.append("🚨 ATTENTION : cette estimation DÉPASSE l'autonomie de la batterie ! ")
                        .append("Le drone risque de ne pas pouvoir terminer la mission.\n");
            } else if (worstEstimate.exceedsWarningThreshold) {
                msg.append("⚠ Proche de l'autonomie batterie — gardez une marge de sécurité.\n");
            }
        }
        msg.append("\n");

        if (currentMode == FlightSafetyConfig.FlightMode.TEST) {
            msg.append("Rappel sécurité premier vol :\n")
                    .append("• Vérifiez vous-même que la zone dessinée correspond bien au terrain dégagé\n")
                    .append("• Gardez la télécommande en main, switch prêt pour reprise manuelle\n")
                    .append("• Vérifiez REGISTRATION_SUCCESS dans les logs avant de voler\n")
                    .append("• Vous pourrez arrêter ou rentrer le drone à tout moment depuis l'écran suivant");
        } else {
            msg.append("⚠ Mode PRODUCTION : vérifiez que la zone est dégagée et que ")
                    .append("vous avez déjà validé un vol test.");
        }

        new AlertDialog.Builder(this)
                .setTitle("Vérifier avant de continuer")
                .setMessage(msg.toString())
                .setPositiveButton("Continuer", (d, w) -> goToMissionActivity())
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void goToMissionActivity() {
        // Si l'utilisateur n'a jamais explicitement nommé/sauvegardé de session,
        // on en crée une automatiquement avec un nom horodaté. Comme ça, même sans
        // geste explicite, un crash ou une fermeture de l'app pendant le vol ne fait
        // pas perdre la possibilité de reprendre la mission globale plus tard.
        if (currentSessionName == null) {
            String autoName = "Session_" +
                    new java.text.SimpleDateFormat("yyyyMMdd_HHmm", Locale.FRANCE).format(new java.util.Date());
            performSave(autoName);
        } else {
            // Une session existait déjà : vérifier qu'elle correspond toujours à la
            // grille actuelle (la zone, l'altitude ou la vitesse ont pu changer depuis
            // le dernier chargement/sauvegarde sans repasser par "Sauvegarder"). Si le
            // nombre de missions attendu ne correspond plus, on re-sauvegarde avec un
            // état remis à zéro plutôt que d'envoyer à MissionActivity un état obsolète
            // qui ne correspondrait plus à la grille réellement générée.
            int nbMissionsNow = (int) Math.ceil(generatedWaypoints.size() / 99.0);
            boolean stale = loadedMissionStates == null
                    || loadedMissionStates.length != Math.max(nbMissionsNow, 1);
            if (stale) {
                loadedMissionStates = null; // force performSave() à repartir d'un état à zéro
                performSave(currentSessionName);
            }
        }

        Intent intent = new Intent(this, MissionActivity.class);
        intent.putExtra("waypoint_count", generatedWaypoints.size());
        intent.putExtra("flight_mode", currentMode.name());
        intent.putExtra("altitude_m", selectedAltitudeM);
        intent.putExtra("speed_ms", selectedSpeedMs);
        intent.putExtra("session_name", currentSessionName);
        // On stocke les waypoints dans un singleton pour éviter la limite de taille d'Intent
        MissionDataHolder.getInstance().setWaypoints(generatedWaypoints);
        // Le polygone source aussi, pour pouvoir l'afficher en fond sur la carte de suivi
        // en temps réel du drone dans MissionActivity.
        MissionDataHolder.getInstance().setPolygon(new ArrayList<>(drawnPolygon));
        startActivity(intent);
    }
}