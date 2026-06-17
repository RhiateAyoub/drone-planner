package com.pfa.droneplanner;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.maps.model.PolygonOptions;
import com.pfa.droneplanner.utils.FlightSafetyConfig;
import com.pfa.droneplanner.utils.GeoJsonParser;
import com.pfa.droneplanner.utils.GridMissionGenerator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import dji.common.mission.waypoint.Waypoint;

public class MainActivity extends AppCompatActivity implements OnMapReadyCallback {

    private GoogleMap mMap;
    private List<LatLng> polygon;
    private List<Waypoint> generatedWaypoints = new ArrayList<>();

    private Button btnGenerateGrid;
    private Button btnStartMission;
    private TextView tvWaypointCount;
    private TextView tvModeWarning;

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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        btnGenerateGrid  = findViewById(R.id.btn_generate_grid);
        btnStartMission  = findViewById(R.id.btn_start_mission);
        tvWaypointCount  = findViewById(R.id.tv_waypoint_count);
        tvModeWarning    = findViewById(R.id.tv_mode_warning);
        radioFlightMode  = findViewById(R.id.radio_flight_mode);
        seekAltitude     = findViewById(R.id.seek_altitude);
        seekSpeed        = findViewById(R.id.seek_speed);
        tvAltitudeValue  = findViewById(R.id.tv_altitude_value);
        tvSpeedValue     = findViewById(R.id.tv_speed_value);

        btnStartMission.setEnabled(false);

        // Initialiser la carte
        SupportMapFragment mapFragment = (SupportMapFragment)
                getSupportFragmentManager().findFragmentById(R.id.map);
        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }

        // Charger le polygone Sidi Maafa
        polygon = GeoJsonParser.getSidiMaafaPolygon();

        setupModeSelector();
        setupAltitudeSeekBar();
        setupSpeedSeekBar();
        applyModeDefaults(currentMode); // initialise les sliders sur le mode TEST par défaut

        btnGenerateGrid.setOnClickListener(v -> generateGrid());
        btnStartMission.setOnClickListener(v -> confirmAndGoToMission());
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
                    "Idéal pour valider la mission avant un vol réel.\n" +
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
                    // Ne devrait pas arriver car la SeekBar est bornée à [20;130],
                    // mais on protège quand même.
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
            btnStartMission.setEnabled(false);
            tvWaypointCount.setText("Paramètres modifiés : régénérez la grille avant de lancer la mission.");
            tvWaypointCount.setVisibility(View.VISIBLE);
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // Carte
    // ─────────────────────────────────────────────────────────────────

    @Override
    public void onMapReady(GoogleMap googleMap) {
        mMap = googleMap;
        drawPolygon();
        LatLng center = new LatLng(34.637, -1.886);
        mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(center, 13));
    }

    private void drawPolygon() {
        PolygonOptions polygonOpts = new PolygonOptions()
                .addAll(polygon)
                .strokeColor(Color.RED)
                .strokeWidth(3f)
                .fillColor(Color.argb(50, 255, 0, 0));
        mMap.addPolygon(polygonOpts);
    }

    private void generateGrid() {
        if (mMap == null) {
            Toast.makeText(this, "Carte non prête", Toast.LENGTH_SHORT).show();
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

        mMap.clear();
        drawPolygon();

        generatedWaypoints = GridMissionGenerator.generate(
                polygon,
                selectedAltitudeM,
                0.80,  // overlap frontal 80%
                0.70   // sidelap latéral 70%
        );

        for (int i = 0; i < generatedWaypoints.size(); i++) {
            Waypoint wp = generatedWaypoints.get(i);
            LatLng pos = new LatLng(wp.coordinate.getLatitude(), wp.coordinate.getLongitude());
            mMap.addMarker(new MarkerOptions()
                    .position(pos)
                    .title("WP " + i)
                    .icon(BitmapDescriptorFactory.defaultMarker(
                            BitmapDescriptorFactory.HUE_BLUE))
                    .anchor(0.5f, 0.5f));
        }

        int total = generatedWaypoints.size();
        int nbMissions = (int) Math.ceil(total / 99.0);
        tvWaypointCount.setText(total + " waypoints générés — " + nbMissions +
                " mission(s) segmentée(s) (99 WP max/mission DJI) — altitude " +
                (int) selectedAltitudeM + "m, vitesse " + selectedSpeedMs + " m/s");
        tvWaypointCount.setVisibility(View.VISIBLE);

        btnStartMission.setEnabled(total > 0);
        if (total == 0) {
            Toast.makeText(this, "Aucun waypoint généré : vérifiez la zone.", Toast.LENGTH_LONG).show();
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

        StringBuilder msg = new StringBuilder();
        msg.append("Mode : ").append(modeLabel).append("\n")
                .append("Altitude : ").append((int) selectedAltitudeM).append(" m\n")
                .append("Vitesse : ").append(selectedSpeedMs).append(" m/s\n")
                .append("Waypoints : ").append(generatedWaypoints.size())
                .append(" (").append(nbMissions).append(" mission(s) séquentielle(s))\n\n");

        if (currentMode == FlightSafetyConfig.FlightMode.TEST) {
            msg.append("Rappel sécurité premier vol :\n")
                    .append("• Zone dégagée, petite (< 1 ha)\n")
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