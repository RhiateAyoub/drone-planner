package com.pfa.droneplanner;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.location.Location;
import android.location.LocationManager;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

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
import com.pfa.droneplanner.utils.GridMissionGenerator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import dji.common.mission.waypoint.Waypoint;

public class MainActivity extends AppCompatActivity implements OnMapReadyCallback {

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

    private Button btnGenerateGrid;
    private Button btnStartMission;
    private Button btnDefineZone;
    private Button btnUndoPoint;
    private Button btnResetZone;
    private Button btnValidateZone;
    private Button btnRecenterGps;
    private TextView tvWaypointCount;
    private TextView tvModeWarning;
    private TextView tvZoneStatus;
    private TextView tvDrawingHint;

    private RadioGroup radioFlightMode;
    private SeekBar seekAltitude;
    private SeekBar seekSpeed;
    private TextView tvAltitudeValue;
    private TextView tvSpeedValue;

    private FlightSafetyConfig.FlightMode currentMode = FlightSafetyConfig.FlightMode.TEST;
    private float selectedAltitudeM = FlightSafetyConfig.TEST_DEFAULT_ALTITUDE_M;
    private float selectedSpeedMs = FlightSafetyConfig.TEST_DEFAULT_SPEED_MS;

    // SeekBar altitude : progress [0..110] représente [20m..130m]
    private static final int ALT_SEEK_OFFSET = (int) FlightSafetyConfig.MIN_ALTITUDE_SDK_M; // 20
    // SeekBar vitesse : progress [0..29] représente [0.5..15.0] m/s par pas de 0.5
    private static final float SPEED_SEEK_STEP = 0.5f;

    // Surface max raisonnable au-delà de laquelle on avertit en mode TEST
    private static final double SQM_PER_HECTARE = 10000.0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        btnGenerateGrid  = findViewById(R.id.btn_generate_grid);
        btnStartMission  = findViewById(R.id.btn_start_mission);
        btnDefineZone    = findViewById(R.id.btn_define_zone);
        btnUndoPoint     = findViewById(R.id.btn_undo_point);
        btnResetZone     = findViewById(R.id.btn_reset_zone);
        btnValidateZone  = findViewById(R.id.btn_validate_zone);
        btnRecenterGps   = findViewById(R.id.btn_recenter_gps);
        tvWaypointCount  = findViewById(R.id.tv_waypoint_count);
        tvModeWarning    = findViewById(R.id.tv_mode_warning);
        tvZoneStatus     = findViewById(R.id.tv_zone_status);
        tvDrawingHint    = findViewById(R.id.tv_drawing_hint);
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

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_LOCATION_PERMISSION
                && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            enableMyLocationLayer();
            centerOnLastKnownLocation();
        } else {
            Toast.makeText(this,
                    "Permission de localisation refusée : centrez la carte manuellement sur la zone.",
                    Toast.LENGTH_LONG).show();
        }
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
        int altProgress = (int) (selectedAltitudeM - ALT_SEEK_OFFSET);
        seekAltitude.setProgress(Math.max(0, Math.min(seekAltitude.getMax(), altProgress)));

        int speedProgress = Math.round((selectedSpeedMs - FlightSafetyConfig.MIN_SPEED_MS) / SPEED_SEEK_STEP);
        seekSpeed.setProgress(Math.max(0, Math.min(seekSpeed.getMax(), speedProgress)));

        updateAltitudeLabel();
        updateSpeedLabel();
    }

    // ─────────────────────────────────────────────────────────────────
    // SeekBars altitude / vitesse avec garde-fous
    // ─────────────────────────────────────────────────────────────────

    private void setupAltitudeSeekBar() {
        seekAltitude.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                selectedAltitudeM = ALT_SEEK_OFFSET + progress;
                updateAltitudeLabel();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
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
        seekSpeed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                selectedSpeedMs = FlightSafetyConfig.MIN_SPEED_MS + progress * SPEED_SEEK_STEP;
                updateSpeedLabel();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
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
            tvWaypointCount.setText("Paramètres ou zone modifiés : régénérez la grille avant de lancer la mission.");
            tvWaypointCount.setVisibility(View.VISIBLE);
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
    // Génération de la grille
    // ─────────────────────────────────────────────────────────────────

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
        tvWaypointCount.setText(total + " waypoints générés — " + nbMissions +
                " mission(s) segmentée(s) (99 WP max/mission DJI) — altitude " +
                (int) selectedAltitudeM + "m, vitesse " + selectedSpeedMs + " m/s, overlap " +
                (int) (overlap * 100) + "%/sidelap " + (int) (sidelap * 100) + "%");
        tvWaypointCount.setVisibility(View.VISIBLE);

        btnStartMission.setEnabled(total > 0);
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

        StringBuilder msg = new StringBuilder();
        msg.append("Mode : ").append(modeLabel).append("\n")
                .append("Zone : ").append(drawnPolygon.size()).append(" points, ~")
                .append(String.format(Locale.FRANCE, "%.2f", areaHa)).append(" ha\n")
                .append("Altitude : ").append((int) selectedAltitudeM).append(" m\n")
                .append("Vitesse : ").append(selectedSpeedMs).append(" m/s\n")
                .append("Waypoints : ").append(generatedWaypoints.size())
                .append(" (").append(nbMissions).append(" mission(s) séquentielle(s))\n\n");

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
        Intent intent = new Intent(this, MissionActivity.class);
        intent.putExtra("waypoint_count", generatedWaypoints.size());
        intent.putExtra("flight_mode", currentMode.name());
        intent.putExtra("altitude_m", selectedAltitudeM);
        intent.putExtra("speed_ms", selectedSpeedMs);
        // On stocke les waypoints dans un singleton pour éviter la limite de taille d'Intent
        MissionDataHolder.getInstance().setWaypoints(generatedWaypoints);
        startActivity(intent);
    }
}