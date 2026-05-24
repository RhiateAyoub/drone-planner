package com.pfa.droneplanner;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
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
import com.pfa.droneplanner.utils.GeoJsonParser;
import com.pfa.droneplanner.utils.GridMissionGenerator;

import java.util.ArrayList;
import java.util.List;

import dji.common.mission.waypoint.Waypoint;

public class MainActivity extends AppCompatActivity implements OnMapReadyCallback {

    private GoogleMap mMap;
    private List<LatLng> polygon;
    private List<Waypoint> generatedWaypoints = new ArrayList<>();

    private Button btnGenerateGrid;
    private Button btnStartMission;
    private TextView tvWaypointCount;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        btnGenerateGrid  = findViewById(R.id.btn_generate_grid);
        btnStartMission  = findViewById(R.id.btn_start_mission);
        tvWaypointCount  = findViewById(R.id.tv_waypoint_count);

        btnStartMission.setEnabled(false);

        // Initialiser la carte
        SupportMapFragment mapFragment = (SupportMapFragment)
                getSupportFragmentManager().findFragmentById(R.id.map);
        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }

        // Charger le polygone Sidi Maafa
        polygon = GeoJsonParser.getSidiMaafaPolygon();

        btnGenerateGrid.setOnClickListener(v -> generateGrid());
        btnStartMission.setOnClickListener(v -> goToMissionActivity());
    }

    @Override
    public void onMapReady(GoogleMap googleMap) {
        mMap = googleMap;

        // Afficher le polygone Sidi Maafa
        PolygonOptions polygonOpts = new PolygonOptions()
                .addAll(polygon)
                .strokeColor(Color.RED)
                .strokeWidth(3f)
                .fillColor(Color.argb(50, 255, 0, 0));
        mMap.addPolygon(polygonOpts);

        // Centrer la caméra sur la zone
        LatLng center = new LatLng(34.637, -1.886);
        mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(center, 13));
    }

    private void generateGrid() {
        if (mMap == null) {
            Toast.makeText(this, "Carte non prête", Toast.LENGTH_SHORT).show();
            return;
        }

        // Effacer les marqueurs précédents et garder uniquement le polygone
        mMap.clear();
        PolygonOptions polygonOpts = new PolygonOptions()
                .addAll(polygon)
                .strokeColor(Color.RED)
                .strokeWidth(3f)
                .fillColor(Color.argb(50, 255, 0, 0));
        mMap.addPolygon(polygonOpts);

        // Générer la grille
        generatedWaypoints = GridMissionGenerator.generate(
                polygon,
                80f,   // altitude 80m
                0.80,  // overlap frontal 80%
                0.70   // sidelap latéral 70%
        );

        // Afficher les waypoints sur la carte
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

        // Mettre à jour le compteur
        int total = generatedWaypoints.size();
        tvWaypointCount.setText(total + " waypoints générés (mission 1/" +
                (int) Math.ceil(315.0 / (total * 0.315)) + " — 99 WP max/mission DJI)");
        tvWaypointCount.setVisibility(View.VISIBLE);

        btnStartMission.setEnabled(true);
        Toast.makeText(this, total + " waypoints affichés sur la carte", Toast.LENGTH_SHORT).show();
    }

    private void goToMissionActivity() {
        if (generatedWaypoints.isEmpty()) {
            Toast.makeText(this, "Générez d'abord la grille", Toast.LENGTH_SHORT).show();
            return;
        }
        // Passer les waypoints via Intent (sérialisés en GeoJSON)
        Intent intent = new Intent(this, MissionActivity.class);
        intent.putExtra("waypoint_count", generatedWaypoints.size());
        // On stocke les waypoints dans un singleton pour éviter la limite de taille d'Intent
        MissionDataHolder.getInstance().setWaypoints(generatedWaypoints);
        startActivity(intent);
    }
}