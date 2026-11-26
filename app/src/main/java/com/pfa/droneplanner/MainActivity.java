package com.pfa.droneplanner;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.database.Cursor;
import android.provider.OpenableColumns;

import com.pfa.droneplanner.utils.KmzParser;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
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
import com.google.android.gms.maps.model.Polygon;
import com.google.android.gms.maps.model.PolygonOptions;
import com.google.android.gms.maps.model.Polyline;
import com.google.android.gms.maps.model.PolylineOptions;
import com.google.android.material.slider.Slider;
import com.pfa.droneplanner.utils.FlightSafetyConfig;
import com.pfa.droneplanner.utils.FlightTimeEstimator;
import com.pfa.droneplanner.utils.GeoJsonParser;
import com.pfa.droneplanner.utils.GridMissionGenerator;
import com.pfa.droneplanner.utils.MissionSessionStore;

import org.json.JSONException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import dji.common.error.DJIError;
import dji.common.error.DJISDKError;
import dji.common.mission.waypoint.Waypoint;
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

    private GoogleMap mMap;

    // Empêche deux demandes de permissions simultanées :
    // la demande DJI historique et la demande moderne dédiée à la localisation.
    private boolean djiPermissionRequestInProgress = false;

    // ─── Zone (polygone dessiné à la main) ─────────────────────────────
    private final List<LatLng> drawnPolygon = new ArrayList<>();
    private final List<Marker> polygonMarkers = new ArrayList<>();
    private final List<Marker> waypointMarkers = new ArrayList<>(); // markers de la grille g�n�r�e (WP 0, 1, 2...)
    private Polygon polygonOverlay;     // remplissage rouge une fois valid� / ferm�
    private Polyline polylineOverlay;   // trait reliant les sommets pendant le dessin
    private boolean drawingMode = false;
    private boolean zoneValidated = false;

    private List<Waypoint> generatedWaypoints = new ArrayList<>();

    // Nom de la session courante : null si jamais sauvegard�e/charg�e dans cette ouverture d'app.
    private String currentSessionName = null;
    // �tats de mission (PENDING/DONE) �ventuellement charg�s depuis une session existante,
    // transmis � MissionActivity pour reprendre exactement o� on en �tait.
    private int[] loadedMissionStates = null;

    private Button btnGenerateGrid;
    private Button btnStartMission;
    private Button btnDefineZone;

    private Button btnImportGeoJson;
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

    // �tat de connexion DJI affich� en permanence sur la fen�tre de planification.
    private TextView tvDroneConnectionStatus;
    private TextView tvDroneConnectionDetail;

    private RadioGroup radioFlightMode;
    private Slider seekAltitude;
    private Slider seekSpeed;
    private TextView tvAltitudeValue;
    private TextView tvSpeedValue;
    private Button btnAltitudeMinus;
    private Button btnAltitudePlus;
    private Button btnSpeedMinus;
    private Button btnSpeedPlus;
    private EditText etPhotoFolderName;

    private FlightSafetyConfig.FlightMode currentMode = FlightSafetyConfig.FlightMode.TEST;
    private float selectedAltitudeM = FlightSafetyConfig.TEST_DEFAULT_ALTITUDE_M;
    private float selectedSpeedMs = FlightSafetyConfig.TEST_DEFAULT_SPEED_MS;

    // Surface max raisonnable au-del� de laquelle on avertit en mode TEST
    private static final double SQM_PER_HECTARE = 10000.0;
    private final ActivityResultLauncher<String[]> geoJsonFilePicker =
            registerForActivityResult(
                    new ActivityResultContracts.OpenDocument(),
                    uri -> {
                        if (uri != null) {
                            importZoneFromUri(uri);
                        }
                    }
            );

    private boolean waitingForLocationSettings = false;
    private boolean locationSettingsDialogVisible = false;

    private final ActivityResultLauncher<String[]> locationPermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestMultiplePermissions(),
                    result -> {

                        boolean fineGranted =
                                Boolean.TRUE.equals(
                                        result.get(Manifest.permission.ACCESS_FINE_LOCATION)
                                );

                        boolean coarseGranted =
                                Boolean.TRUE.equals(
                                        result.get(Manifest.permission.ACCESS_COARSE_LOCATION)
                                );

                        if (fineGranted || coarseGranted) {

                            // ????? ????: ???? ?????? ??????? ??????? ?????.
                            activateLocationAfterPermission();

                        } else {

                            showPersistentMessage("Autorisation de localisation refusée");
                        }
                    }
            );
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // Enregistrement SDK DJI : passe par la v�rification des permissions runtime
        // d'abord, requis par le tutoriel officiel DJI pour Android 6.0+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            checkAndRequestPermissions();
        } else {
            startSDKRegistration();
        }

        btnGenerateGrid = findViewById(R.id.btn_generate_grid);
        btnStartMission = findViewById(R.id.btn_start_mission);
        btnDefineZone = findViewById(R.id.btn_define_zone);
        btnImportGeoJson = findViewById(R.id.btn_import_geojson);
        btnUndoPoint = findViewById(R.id.btn_undo_point);
        btnResetZone = findViewById(R.id.btn_reset_zone);
        btnValidateZone = findViewById(R.id.btn_validate_zone);
        btnRecenterGps = findViewById(R.id.btn_recenter_gps);
        btnSaveSession = findViewById(R.id.btn_save_session);
        btnLoadSession = findViewById(R.id.btn_load_session);
        tvWaypointCount = findViewById(R.id.tv_waypoint_count);
        tvFlightTimeEstimate = findViewById(R.id.tv_flight_time_estimate);
        tvModeWarning = findViewById(R.id.tv_mode_warning);
        tvZoneStatus = findViewById(R.id.tv_zone_status);
        tvDrawingHint = findViewById(R.id.tv_drawing_hint);
        tvSessionStatus = findViewById(R.id.tv_session_status);
        tvDroneConnectionStatus = findViewById(R.id.tv_drone_connection_status);
        tvDroneConnectionDetail = findViewById(R.id.tv_drone_connection_detail);
        radioFlightMode = findViewById(R.id.radio_flight_mode);
        seekAltitude = findViewById(R.id.seek_altitude);
        seekSpeed = findViewById(R.id.seek_speed);
        tvAltitudeValue = findViewById(R.id.tv_altitude_value);
        tvSpeedValue = findViewById(R.id.tv_speed_value);
        btnAltitudeMinus = findViewById(R.id.btn_altitude_minus);
        btnAltitudePlus = findViewById(R.id.btn_altitude_plus);
        btnSpeedMinus = findViewById(R.id.btn_speed_minus);
        btnSpeedPlus = findViewById(R.id.btn_speed_plus);
        etPhotoFolderName = findViewById(R.id.et_photo_folder_name);

        // Affiche imm�diatement l'�tat connu du produit DJI. Si le SDK n'a pas
        // encore d�tect� le drone, l'interface reste sur � non connect� �.
        refreshDroneConnectionStatus();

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
        setupAltitudeSpeedStepButtons();
        applyModeDefaults(currentMode); // initialise les sliders sur le mode TEST par d�faut

        setupZoneDrawingControls();

        btnGenerateGrid.setOnClickListener(v -> generateGrid());
        btnStartMission.setOnClickListener(v -> confirmAndGoToMission());
        btnRecenterGps.setOnClickListener(v -> recenterOnCurrentLocation());
        btnSaveSession.setOnClickListener(v -> promptSaveSession());
        btnLoadSession.setOnClickListener(v -> promptLoadSession());
        btnImportGeoJson.setOnClickListener(v -> openGeoJsonFilePicker());
    }

    private void openGeoJsonFilePicker() {
        if (mMap == null) {
            showPersistentMessage(
                    "La carte n'est pas encore prête."
            );
            return;
        }

        /*
         * Un seul bouton pour deux formats :
         * - GeoJSON : .geojson / .json
         * - KMZ     : .kmz
         *
         * Certains gestionnaires Android retournent des MIME génériques
         * (application/zip ou application/octet-stream), donc on les accepte
         * puis on identifie réellement le format grâce au nom du fichier.
         */
        geoJsonFilePicker.launch(new String[]{
                "application/geo+json",
                "application/json",
                "text/plain",
                "application/vnd.google-earth.kmz",
                "application/zip",
                "application/octet-stream"
        });
    }
    private void importZoneFromUri(Uri uri) {
        String fileName = getFileDisplayName(uri);
        String lowerName = fileName.toLowerCase(Locale.ROOT);
        String mimeType = getContentResolver().getType(uri);

        boolean isKmz =
                lowerName.endsWith(".kmz")
                        || "application/vnd.google-earth.kmz".equalsIgnoreCase(mimeType);

        boolean isGeoJson =
                lowerName.endsWith(".geojson")
                        || lowerName.endsWith(".json")
                        || "application/geo+json".equalsIgnoreCase(mimeType)
                        || "application/json".equalsIgnoreCase(mimeType)
                        || "text/plain".equalsIgnoreCase(mimeType);

        if (isKmz) {
            importKmzFromUri(uri);
            return;
        }

        if (isGeoJson) {
            // Le pipeline GeoJSON historique est conservé.
            importGeoJsonFromUri(uri);
            return;
        }

        showImportError(
                "Format non supporté.\n\n"
                        + "Formats acceptés :\n"
                        + "• GeoJSON (.geojson / .json)\n"
                        + "• KMZ (.kmz)"
        );
    }
    private String getFileDisplayName(Uri uri) {
        String fileName = null;

        try (Cursor cursor = getContentResolver().query(
                uri,
                new String[]{OpenableColumns.DISPLAY_NAME},
                null,
                null,
                null
        )) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    fileName = cursor.getString(index);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Impossible de lire le nom du fichier sélectionné", e);
        }

        if (fileName == null || fileName.trim().isEmpty()) {
            fileName = uri.getLastPathSegment();
        }

        return fileName == null ? "" : fileName;
    }
    private void importKmzFromUri(Uri uri) {
        try (InputStream inputStream =
                     getContentResolver().openInputStream(uri)) {

            if (inputStream == null) {
                showImportError("Impossible d'ouvrir le fichier KMZ.");
                return;
            }

            List<LatLng> importedPoints =
                    KmzParser.parseKmzPolygon(inputStream);

            removeDuplicatedClosingPoint(importedPoints);

            if (importedPoints.size() < 3) {
                showImportError(
                        "Le Polygon KMZ doit contenir au moins 3 points différents."
                );
                return;
            }

            if (!drawnPolygon.isEmpty()
                    || zoneValidated
                    || !generatedWaypoints.isEmpty()) {

                confirmReplaceZone(importedPoints, "KMZ");

            } else {

                applyImportedZone(importedPoints, "KMZ");
            }

        } catch (IOException e) {
            Log.e(TAG, "Erreur import KMZ", e);
            showImportError(
                    "Impossible de lire le fichier KMZ.\n\n"
                            + safeErrorMessage(e)
            );

        } catch (SecurityException e) {
            showImportError(
                    "Android a refusé l'accès au fichier KMZ."
            );

        } catch (Exception e) {
            Log.e(TAG, "Erreur inattendue import KMZ", e);
            showImportError(
                    "Erreur pendant l'import KMZ.\n\n"
                            + safeErrorMessage(e)
            );
        }
    }
    private String readTextFile(Uri uri) throws IOException {
        StringBuilder content = new StringBuilder();

        try (InputStream inputStream =
                     getContentResolver().openInputStream(uri)) {

            if (inputStream == null) {
                throw new IOException("Impossible d'ouvrir le fichier.");
            }

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(
                            inputStream,
                            StandardCharsets.UTF_8
                    )
            )) {
                String line;

                while ((line = reader.readLine()) != null) {
                    content.append(line).append('\n');
                }
            }
        }

        return content.toString();
    }

    /**
     * Supprime le dernier point lorsqu'il répète le premier point.
     * Un Polygon GeoJSON est souvent fermé comme ceci : P1 → P2 → P3 → P4 → P1.
     * Google Maps ferme déjà automatiquement le Polygon.
     */
    private void removeDuplicatedClosingPoint(List<LatLng> points) {
        if (points == null || points.size() < 2) {
            return;
        }

        LatLng first = points.get(0);
        LatLng last = points.get(points.size() - 1);
        double epsilon = 0.0000001;

        boolean sameLatitude =
                Math.abs(first.latitude - last.latitude) < epsilon;
        boolean sameLongitude =
                Math.abs(first.longitude - last.longitude) < epsilon;

        if (sameLatitude && sameLongitude) {
            points.remove(points.size() - 1);
        }
    }

    /**
     * Lit le fichier choisi, extrait le premier Polygon compatible
     * et l'intègre dans l'application.
     */
    private void importGeoJsonFromUri(Uri uri) {
        try {
            String geoJsonText = readTextFile(uri);

            if (geoJsonText.trim().isEmpty()) {
                showImportError("Le fichier sélectionné est vide.");
                return;
            }

            List<LatLng> importedPoints =
                    GeoJsonParser.parsePolygon(geoJsonText);

            removeDuplicatedClosingPoint(importedPoints);

            if (importedPoints.size() < 3) {
                showImportError(
                        "Le Polygon GeoJSON doit contenir au moins 3 points différents."
                );
                return;
            }

            if (!drawnPolygon.isEmpty()
                    || zoneValidated
                    || !generatedWaypoints.isEmpty()) {

                confirmReplaceZone(importedPoints, "GeoJSON");

            } else {

                applyImportedZone(importedPoints, "GeoJSON");
            }

        } catch (JSONException e) {
            showImportError(
                    "Le contenu GeoJSON n'est pas valide.\n\n"
                            + safeErrorMessage(e)
            );

        } catch (IOException e) {
            showImportError(
                    "Impossible de lire le fichier GeoJSON sélectionné.\n\n"
                            + safeErrorMessage(e)
            );

        } catch (SecurityException e) {
            showImportError(
                    "Android a refusé l'accès au fichier GeoJSON."
            );

        } catch (Exception e) {
            Log.e(TAG, "Erreur import GeoJSON", e);
            showImportError(
                    "Erreur inattendue pendant l'import GeoJSON.\n\n"
                            + safeErrorMessage(e)
            );
        }
    }

    /**
     * Évite d'afficher « null » lorsque l'exception ne contient aucun message.
     */
    private String safeErrorMessage(Exception exception) {
        String message = exception.getMessage();

        if (message == null || message.trim().isEmpty()) {
            return exception.getClass().getSimpleName();
        }

        return message;
    }

    /**
     * Demande confirmation avant de remplacer une zone ou une grille existante.
     */
    private void confirmReplaceZone(
            List<LatLng> importedPoints,
            String format
    ) {
        new AlertDialog.Builder(this)
                .setTitle("Remplacer la zone actuelle ?")
                .setMessage(
                        "Une zone ou une grille existe déjà.\n\n"
                                + "L'import " + format
                                + " remplacera la zone et supprimera "
                                + "la grille actuelle non sauvegardée."
                )
                .setPositiveButton(
                        "Importer",
                        (dialog, which) ->
                                applyImportedZone(importedPoints, format)
                )
                .setNegativeButton("Annuler", null)
                .show();
    }

    /**
     * V�rifie la surface du Polygon import� avant de modifier la zone actuelle.
     */
    private void applyImportedZone(
            List<LatLng> importedPoints,
            String format
    ) {
        if (mMap == null) {
            showImportError(
                    "La carte Google Maps n'est pas encore prête."
            );
            return;
        }

        double areaHa = computePolygonAreaHectares(importedPoints);

        if (currentMode == FlightSafetyConfig.FlightMode.TEST
                && areaHa > FlightSafetyConfig.TEST_MAX_AREA_HA) {

            new AlertDialog.Builder(this)
                    .setTitle("⚠ Zone " + format + " large pour un test")
                    .setMessage(String.format(
                            Locale.FRANCE,
                            "La zone importée fait environ %.2f ha, ce qui dépasse "
                                    + "la taille recommandée pour un premier vol test (%.1f ha).\n\n"
                                    + "Vérifiez attentivement le fichier avant de continuer.",
                            areaHa,
                            FlightSafetyConfig.TEST_MAX_AREA_HA
                    ))
                    .setPositiveButton(
                            "Importer quand même",
                            (dialog, which) ->
                                    commitImportedZone(
                                            importedPoints,
                                            areaHa,
                                            format
                                    )
                    )
                    .setNegativeButton("Annuler l'import", null)
                    .show();

            return;
        }

        commitImportedZone(
                importedPoints,
                areaHa,
                format
        );
    }

    /**
     * Remplace r�ellement l'�tat courant par la zone GeoJSON valid�e.
     */
    private void commitImportedZone(
            List<LatLng> importedPoints,
            double areaHa,
            String format
    ) {
        clearZoneCompletely();

        drawnPolygon.addAll(importedPoints);
        currentSessionName = null;
        loadedMissionStates = null;

        centerMapOnImportedZone(importedPoints);
        finalizeZoneValidation(areaHa);

        tvSessionStatus.setVisibility(View.VISIBLE);
        tvSessionStatus.setText(
                "📂 Zone importée depuis un fichier " + format
        );
    }

    /**
     * Centre automatiquement Google Maps sur tous les points import�s.
     */
    private void centerMapOnImportedZone(List<LatLng> points) {
        if (mMap == null || points == null || points.isEmpty()) {
            return;
        }

        LatLngBounds.Builder boundsBuilder =
                new LatLngBounds.Builder();

        for (LatLng point : points) {
            boundsBuilder.include(point);
        }

        try {
            mMap.animateCamera(
                    CameraUpdateFactory.newLatLngBounds(
                            boundsBuilder.build(),
                            80
                    )
            );

        } catch (IllegalStateException | IllegalArgumentException e) {
            // Fallback si la carte n'a pas encore calcul� ses dimensions
            // ou si les limites sont trop petites pour newLatLngBounds().
            mMap.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(
                            points.get(0),
                            16f
                    )
            );
        }
    }

    /**
     * Affiche une erreur lisible sans fermer l'application.
     */
    private void showImportError(String message) {
        new AlertDialog.Builder(this)
                .setTitle("Import de zone impossible")
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }


    /**
     * Remplace les anciens Toasts par un message qui ne dispara�t pas
     * automatiquement. Les confirmations normales restent dans les
     * TextView permanents de l'interface ; cette m�thode sert uniquement
     * aux erreurs et avertissements importants.
     */
    private void showPersistentMessage(CharSequence message) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }

            new AlertDialog.Builder(MainActivity.this)
                    .setMessage(message)
                    .setPositiveButton("OK", null)
                    .show();
        });
    }

    /**
     * V�rifie les permissions requises par le SDK DJI, les demande si manquantes.
     */
    private void checkAndRequestPermissions() {
        missingPermission.clear();

        for (String eachPermission : REQUIRED_PERMISSION_LIST) {
            if (ContextCompat.checkSelfPermission(this, eachPermission)
                    != PackageManager.PERMISSION_GRANTED) {
                missingPermission.add(eachPermission);
            }
        }

        if (missingPermission.isEmpty()) {
            startSDKRegistration();
            return;
        }

        djiPermissionRequestInProgress = true;

        // Pas de Toast temporaire ici : la bo�te de permission Android
        // fournit d�j� le retour visuel n�cessaire.

        ActivityCompat.requestPermissions(
                this,
                missingPermission.toArray(new String[0]),
                REQUEST_PERMISSION_CODE
        );
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode != REQUEST_PERMISSION_CODE) {
            return;
        }

        djiPermissionRequestInProgress = false;

        for (int i = 0; i < grantResults.length; i++) {
            if (grantResults[i] == PackageManager.PERMISSION_GRANTED) {
                missingPermission.remove(permissions[i]);
            }
        }

        /*
         * La demande DJI contient aussi les permissions de localisation.
         * Si l'utilisateur vient de les accepter et que la carte est d�j� pr�te,
         * on active imm�diatement la couche � Ma position �.
         */
        if (hasLocationPermission() && mMap != null) {
            activateLocationAfterPermission();
        }

        if (missingPermission.isEmpty()) {
            startSDKRegistration();
        } else {
            showPersistentMessage("Certaines permissions DJI ont été refusées. "
                            + "La carte peut fonctionner, mais le SDK DJI peut rester non initialisé.");
        }
    }

    /**
     * Enregistre l'app aupr�s du SDK DJI. Prot�g� par isRegistrationInProgress
     * (AtomicBoolean) pour ne jamais enregistrer deux fois ? remplace le
     * hasSDKRegistered() d�pr�ci� en s'appuyant uniquement sur le callback
     * onRegister() pour conna�tre l'�tat r�el de l'enregistrement.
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
                                    refreshDroneConnectionStatus();
                                    // Pas de Toast temporaire : le statut DJI permanent
                                    // est mis � jour dans le panneau de connexion.
                                } else {
                                    Log.e(TAG, "Échec enregistrement : "
                                            + (djiError != null ? djiError.getDescription() : "inconnu"));
                                    runOnUiThread(() -> showPersistentMessage("Échec enregistrement SDK — vérifiez la clé et internet"));
                                    // Permet un nouvel essai si l'enregistrement échoue
                                    isRegistrationInProgress.set(false);
                                }
                            }

                            @Override
                            public void onProductDisconnect() {

                                Log.d(TAG, "Drone déconnecté");

                                updateDroneConnectionStatus(null);

                                // Pas de Toast temporaire : l'�tat permanent
                                // � Drone : non connect� � suffit.
                            }

                            @Override
                            public void onProductConnect(BaseProduct product) {

                                if (product == null) {
                                    return;
                                }

                                String modelName = String.valueOf(product.getModel());

                                Log.d(TAG, "Drone connecté : " + modelName);

                                updateDroneConnectionStatus(product);

                                // Pas de Toast temporaire : l'�tat permanent
                                // � Drone : connect� � affiche d�j� cette information.
                            }

                            @Override
                            public void onProductChanged(BaseProduct product) {
                                Log.d(TAG, "Produit changé : "
                                        + (product != null ? product.getModel() : "null"));
                                updateDroneConnectionStatus(product);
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

    // ?????????????????????????????????????????????????????????????????
    // Carte ? initialisation et centrage GPS
    // ?????????????????????????????????????????????????????????????????

    @Override
    public void onMapReady(GoogleMap googleMap) {
        mMap = googleMap;

        mMap.getUiSettings().setScrollGesturesEnabled(true);
        mMap.getUiSettings().setZoomGesturesEnabled(true);
        mMap.getUiSettings().setRotateGesturesEnabled(true);
        mMap.getUiSettings().setTiltGesturesEnabled(true);
        mMap.setOnMapClickListener(this::onMapTapped);

        if (hasLocationPermission()) {
            activateLocationAfterPermission();
        } else {
            /*
             * Si la bo�te DJI demande d�j� les permissions, on ne lance pas
             * une deuxi�me bo�te Android en m�me temps. Le callback
             * onRequestPermissionsResult() activera ensuite le GPS automatiquement.
             */
            if (!djiPermissionRequestInProgress) {
                requestLocationPermission();
            }

            // Vue par d�faut en attendant l'autorisation.
            mMap.moveCamera(
                    CameraUpdateFactory.newLatLngZoom(
                            new LatLng(31.7917, -7.0926),
                            5f
                    )
            );
        }
    }

    private boolean hasLocationPermission() {

        boolean fineGranted =
                ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED;

        boolean coarseGranted =
                ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED;

        return fineGranted || coarseGranted;
    }

    private void requestLocationPermission() {

        if (hasLocationPermission()) {

            activateLocationAfterPermission();
            return;
        }

        locationPermissionLauncher.launch(
                new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                }
        );
    }

    @SuppressLint("MissingPermission")
    private void enableMyLocationLayer() {

        if (mMap == null) {
            return;
        }

        if (!hasLocationPermission()) {
            requestLocationPermission();
            return;
        }


        mMap.setMyLocationEnabled(true);


        mMap.getUiSettings().setMyLocationButtonEnabled(true);
    }
    private boolean isLocationServiceEnabled() {

        LocationManager locationManager =
                (LocationManager) getSystemService(LOCATION_SERVICE);

        if (locationManager == null) {
            return false;
        }

        boolean gpsEnabled = false;
        boolean networkEnabled = false;

        try {
            gpsEnabled =
                    locationManager.isProviderEnabled(
                            LocationManager.GPS_PROVIDER
                    );
        } catch (Exception ignored) {
        }

        try {
            networkEnabled =
                    locationManager.isProviderEnabled(
                            LocationManager.NETWORK_PROVIDER
                    );
        } catch (Exception ignored) {
        }

        return gpsEnabled || networkEnabled;
    }
    private void showEnableLocationDialog() {
        if (locationSettingsDialogVisible || isFinishing()) {
            return;
        }

        locationSettingsDialogVisible = true;

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Activer la localisation")
                .setMessage(
                        "L’autorisation est accordée, mais la localisation du téléphone "
                                + "est désactivée. Activez-la pour afficher votre position "
                                + "et la pastille bleue sur la carte."
                )
                .setCancelable(false)
                .setPositiveButton("Activer", (d, which) -> {
                    waitingForLocationSettings = true;
                    locationSettingsDialogVisible = false;

                    try {
                        startActivity(
                                new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                        );
                    } catch (Exception e) {
                        waitingForLocationSettings = false;
                        showPersistentMessage("Impossible d’ouvrir les paramètres de localisation");
                    }
                })
                .setNegativeButton("Annuler", (d, which) -> {
                    waitingForLocationSettings = false;
                    locationSettingsDialogVisible = false;
                })
                .create();

        dialog.setOnDismissListener(d -> locationSettingsDialogVisible = false);
        dialog.show();
    }

    private void activateLocationAfterPermission() {
        if (!hasLocationPermission() || mMap == null) {
            return;
        }

        enableMyLocationLayer();

        if (!isLocationServiceEnabled()) {
            showEnableLocationDialog();
            return;
        }

        centerOnLastKnownLocation();
    }

    private void recenterOnCurrentLocation() {
        if (!hasLocationPermission()) {
            requestLocationPermission();
            return;
        }

        if (!isLocationServiceEnabled()) {
            showEnableLocationDialog();
            return;
        }

        enableMyLocationLayer();
        centerOnLastKnownLocation();
    }

    /**
     * Centre la carte sur la meilleure position connue. Si aucune position
     * n'est encore disponible, demande une position fra�che au LocationManager.
     */
    @SuppressLint("MissingPermission")
    private void centerOnLastKnownLocation() {
        if (mMap == null || !hasLocationPermission()) {
            return;
        }

        if (!isLocationServiceEnabled()) {
            showEnableLocationDialog();
            return;
        }

        try {
            LocationManager locationManager =
                    (LocationManager) getSystemService(LOCATION_SERVICE);

            if (locationManager == null) {
                showPersistentMessage("Service de localisation indisponible.");
                return;
            }

            Location bestLocation = null;

            for (String provider : locationManager.getAllProviders()) {
                try {
                    Location candidate =
                            locationManager.getLastKnownLocation(provider);

                    if (candidate == null) {
                        continue;
                    }

                    if (bestLocation == null
                            || candidate.getTime() > bestLocation.getTime()
                            || (candidate.getTime() == bestLocation.getTime()
                            && candidate.getAccuracy() < bestLocation.getAccuracy())) {
                        bestLocation = candidate;
                    }

                } catch (SecurityException | IllegalArgumentException ignored) {
                    // Un fournisseur peut ne pas �tre accessible avec une position approximative.
                }
            }

            if (bestLocation != null) {
                moveCameraToLocation(bestLocation);
                return;
            }

            requestFreshLocation(locationManager);

        } catch (Exception e) {
            Log.e(TAG, "Impossible de récupérer la position", e);

            showPersistentMessage("Impossible de récupérer la position : "
                            + (e.getMessage() != null ? e.getMessage() : "erreur inconnue"));
        }
    }

    /**
     * Demande une seule nouvelle position lorsque getLastKnownLocation() est vide.
     */
    @SuppressLint("MissingPermission")
    @SuppressWarnings("deprecation")
    private void requestFreshLocation(LocationManager locationManager) {
        String provider = null;

        boolean fineGranted =
                ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED;

        if (fineGranted
                && locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            provider = LocationManager.GPS_PROVIDER;
        } else if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
            provider = LocationManager.NETWORK_PROVIDER;
        } else if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            provider = LocationManager.GPS_PROVIDER;
        }

        if (provider == null) {
            showEnableLocationDialog();
            return;
        }

        // Pas de Toast temporaire pendant la recherche GPS.

        try {
            locationManager.requestSingleUpdate(
                    provider,
                    new LocationListener() {
                        @Override
                        public void onLocationChanged(Location location) {
                            if (location != null) {
                                moveCameraToLocation(location);
                            }
                        }

                        @Override
                        public void onProviderDisabled(String provider) {
                            showEnableLocationDialog();
                        }
                    },
                    Looper.getMainLooper()
            );

        } catch (SecurityException | IllegalArgumentException e) {
            Log.e(TAG, "Demande de position fraîche impossible", e);

            showPersistentMessage("Impossible d’obtenir une nouvelle position.");
        }
    }

    private void moveCameraToLocation(Location location) {
        if (mMap == null || location == null) {
            return;
        }

        LatLng currentPosition =
                new LatLng(
                        location.getLatitude(),
                        location.getLongitude()
                );

        mMap.animateCamera(
                CameraUpdateFactory.newLatLngZoom(
                        currentPosition,
                        17f
                )
        );
    }

    /**
     * Relit l'�tat r�el du produit DJI. Cette m�thode est utile quand on revient
     * sur l'�cran de planification apr�s avoir allum�/�teint le drone.
     */
    private void refreshDroneConnectionStatus() {
        BaseProduct product = null;

        try {
            product = DJISDKManager.getInstance().getProduct();
        } catch (Exception e) {
            Log.w(TAG, "État DJI indisponible : " + e.getMessage());
        }

        updateDroneConnectionStatus(product);
    }

    /**
     * Met � jour le bandeau persistant � Drone connect� / non connect� �.
     * Aucun contr�le de vol n'est effectu� ici : c'est uniquement de l'UI.
     */
    private void updateDroneConnectionStatus(BaseProduct product) {
        final boolean connected =
                product != null && product.isConnected();

        final String modelName;
        if (connected && product.getModel() != null) {
            modelName = String.valueOf(product.getModel())
                    .replace('_', ' ');
        } else {
            modelName = null;
        }

        runOnUiThread(() -> {
            if (tvDroneConnectionStatus == null
                    || tvDroneConnectionDetail == null) {
                return;
            }

            if (connected) {
                tvDroneConnectionStatus.setText("Drone : connecté");
                tvDroneConnectionStatus.setTextColor(
                        ContextCompat.getColor(
                                MainActivity.this,
                                R.color.color_safe
                        )
                );

                if (modelName != null && !modelName.trim().isEmpty()) {
                    tvDroneConnectionDetail.setText(
                            "Liaison DJI active · " + modelName
                    );
                } else {
                    tvDroneConnectionDetail.setText(
                            "Liaison DJI active"
                    );
                }

                tvDroneConnectionDetail.setTextColor(
                        ContextCompat.getColor(
                                MainActivity.this,
                                R.color.color_text_secondary
                        )
                );

            } else {
                tvDroneConnectionStatus.setText("Drone : non connecté");
                tvDroneConnectionStatus.setTextColor(
                        ContextCompat.getColor(
                                MainActivity.this,
                                R.color.color_danger
                        )
                );
                tvDroneConnectionDetail.setText(
                        "Allumez le drone et la télécommande DJI."
                );
                tvDroneConnectionDetail.setTextColor(
                        ContextCompat.getColor(
                                MainActivity.this,
                                R.color.color_text_secondary
                        )
                );
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();

        // Synchronise le bandeau m�me si la connexion a chang� pendant que
        // l'�cran de planification n'�tait pas au premier plan.
        refreshDroneConnectionStatus();

        if (mMap == null || !hasLocationPermission()) {
            return;
        }

        /*
         * R�active la couche apr�s un retour depuis les r�glages.
         * setMyLocationEnabled(true) est n�cessaire pour la pastille bleue.
         */
        enableMyLocationLayer();

        if (waitingForLocationSettings && isLocationServiceEnabled()) {
            waitingForLocationSettings = false;
            centerOnLastKnownLocation();
        }
    }

    // ?????????????????????????????????????????????????????????????????
    // Dessin de la zone (polygone manuel)
    // ?????????????????????????????????????????????????????????????????

    private void setupZoneDrawingControls() {
        btnDefineZone.setOnClickListener(v -> startDrawingMode());
        btnUndoPoint.setOnClickListener(v -> undoLastPoint());
        btnResetZone.setOnClickListener(v -> confirmResetZone());
        btnValidateZone.setOnClickListener(v -> validateZone());
    }

    private void startDrawingMode() {
        if (zoneValidated) {
            // On ne redessine pas par-dessus une zone d�j� valid�e sans confirmation,
            // pour �viter d'�craser par erreur une zone qu'on vient de valider.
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
            // On ferme visuellement le trac� (dernier point ? premier point) pour
            // pr�visualiser le polygone avant validation, sans encore cr�er le Polygon final.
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

        // Inconditionnel : m�me si generatedWaypoints �tait d�j� vide (d�sync improbable
        // mais possible), on s'assure qu'aucun marker de grille ne reste affich�.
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
            showPersistentMessage("Il faut au moins 3 points pour définir une zone.");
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

        // Nettoyer les markers de sommets et le trac� provisoire, remplac�s par le polygone final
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

        // Pas de Toast temporaire : updateZoneStatusLabel() affiche d�j�
        // le r�sultat de validation de mani�re permanente.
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

        // Emp�che l'import d'un fichier pendant un dessin manuel en cours.
        btnImportGeoJson.setEnabled(!drawingMode);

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

        // Conversion en m�tres relatifs (�quirectangulaire simple, ok � petite �chelle)
        List<double[]> pts = new ArrayList<>();
        for (LatLng p : poly) {
            pts.add(new double[]{p.longitude / lngPerM, p.latitude / latPerM});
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

    // ?????????????????????????????????????????????????????????????????
    // S�lection du mode de vol (TEST / PRODUCTION)
    // ?????????????????????????????????????????????????????????????????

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
            selectedSpeedMs = FlightSafetyConfig.TEST_DEFAULT_SPEED_MS;   // 0.5 m/s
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
            selectedSpeedMs = FlightSafetyConfig.PROD_DEFAULT_SPEED_MS;   // 8 m/s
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

    /**
     * �vite une IllegalArgumentException si jamais une valeur calcul�e sort des bornes du Slider.
     */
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
            public void onStartTrackingTouch(Slider slider) {
            }

            @Override
            public void onStopTrackingTouch(Slider slider) {
                FlightSafetyConfig.ValidationResult result =
                        FlightSafetyConfig.validateAltitude(selectedAltitudeM);
                if (!result.valid) {
                    showPersistentMessage(result.message);
                    selectedAltitudeM = FlightSafetyConfig.clampAltitude(selectedAltitudeM);
                    syncSeekBarsFromSelectedValues();
                } else if (result.isWarningOnly) {
                    showPersistentMessage("⚠ " + result.message);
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
            public void onStartTrackingTouch(Slider slider) {
            }

            @Override
            public void onStopTrackingTouch(Slider slider) {
                FlightSafetyConfig.ValidationResult result =
                        FlightSafetyConfig.validateSpeed(selectedSpeedMs);
                if (!result.valid) {
                    showPersistentMessage(result.message);
                    selectedSpeedMs = FlightSafetyConfig.clampSpeed(selectedSpeedMs);
                    syncSeekBarsFromSelectedValues();
                }
                invalidateGeneratedGrid();
            }
        });
    }


    /**
     * Boutons +/- : réglage précis sans devoir viser exactement une valeur sur le Slider.
     * Altitude : pas de 1 m. Vitesse : pas de 0,5 m/s.
     */
    private void setupAltitudeSpeedStepButtons() {
        btnAltitudeMinus.setOnClickListener(v -> adjustAltitude(-1f));
        btnAltitudePlus.setOnClickListener(v -> adjustAltitude(1f));
        btnSpeedMinus.setOnClickListener(v -> adjustSpeed(-0.5f));
        btnSpeedPlus.setOnClickListener(v -> adjustSpeed(0.5f));
    }

    private void adjustAltitude(float delta) {
        float next = clampToSliderRange(
                selectedAltitudeM + delta,
                seekAltitude.getValueFrom(),
                seekAltitude.getValueTo()
        );
        if (Math.abs(next - selectedAltitudeM) < 0.001f) {
            return;
        }
        selectedAltitudeM = next;
        seekAltitude.setValue(next);
        updateAltitudeLabel();
        invalidateGeneratedGrid();
    }

    private void adjustSpeed(float delta) {
        float next = clampToSliderRange(
                selectedSpeedMs + delta,
                seekSpeed.getValueFrom(),
                seekSpeed.getValueTo()
        );
        // Le Slider utilise un pas de 0,5 m/s : on verrouille la valeur au m�me pas.
        next = Math.round(next * 2f) / 2f;
        if (Math.abs(next - selectedSpeedMs) < 0.001f) {
            return;
        }
        selectedSpeedMs = next;
        seekSpeed.setValue(next);
        updateSpeedLabel();
        invalidateGeneratedGrid();
    }

    private String getPhotoFolderName() {
        if (etPhotoFolderName == null) {
            return "";
        }
        return etPhotoFolderName.getText() == null
                ? ""
                : etPhotoFolderName.getText().toString().trim();
    }

    private String sanitizePhotoFolderName(String value) {
        if (value == null) {
            return "";
        }
        String safe = value.trim()
                .replaceAll("[\\/:*?\"<>|]", "_")
                .replaceAll("\\s+", " ");
        return safe.length() > 40 ? safe.substring(0, 40).trim() : safe;
    }

    private boolean validatePhotoFolderName() {
        String name = sanitizePhotoFolderName(getPhotoFolderName());
        if (name.isEmpty()) {
            etPhotoFolderName.setError("Donnez un nom au dossier photos avant de lancer la mission.");
            etPhotoFolderName.requestFocus();
            return false;
        }
        etPhotoFolderName.setError(null);
        if (!name.equals(getPhotoFolderName())) {
            etPhotoFolderName.setText(name);
            etPhotoFolderName.setSelection(name.length());
        }
        return true;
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

    /**
     * Efface tous les markers de la grille (WP 0, 1, 2...) actuellement affichés sur la carte.
     */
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
            showPersistentMessage("Générez d'abord la grille avant de sauvegarder la session.");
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
                        showPersistentMessage("Nom de session vide, sauvegarde annulée.");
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
        session.photoFolderName = sanitizePhotoFolderName(getPhotoFolderName());
        session.expectedWaypointCount = generatedWaypoints.size();

        // Si on sauvegarde sous le m�me nom que la session d�j� charg�e, on conserve
        // l'�tat des missions d�j� accompli plut�t que de le r�initialiser � z�ro.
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
            // Pas de Toast temporaire : tvSessionStatus affiche déjà
            // la sauvegarde de manière permanente.
        } else {
            showPersistentMessage("Échec de la sauvegarde de la session.");
        }
    }

    private void promptLoadSession() {
        List<String> names = MissionSessionStore.listSessionNames(this);
        if (names.isEmpty()) {
            showPersistentMessage("Aucune session sauvegardée pour le moment.");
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
            showPersistentMessage("Impossible de charger la session « " + name + " » " +
                    "(fichier introuvable ou corrompu).");
            return;
        }
        if (session.polygon.size() < 3) {
            showPersistentMessage("Session « " + name + " » invalide : zone incomplète.");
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
        if (etPhotoFolderName != null) {
            etPhotoFolderName.setText(session.photoFolderName == null ? "" : session.photoFolderName);
        }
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

    /**
     * Régénère silencieusement la grille (sans toasts) après chargement d'une session.
     */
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
            showPersistentMessage("⚠ La grille régénérée (" + total + " WP) diffère du nombre attendu (" +
                            session.expectedWaypointCount + " WP). L'algorithme de génération a peut-être " +
                            "changé depuis la sauvegarde — vérifiez la mission avant de voler.");
        }
    }

    /**
     * Met à jour uniquement le texte d'avertissement de mode sans toucher aux valeurs altitude/vitesse.
     */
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
     * Ancien helper de prévisualisation conservé pour compatibilité.
     * Les segments obtenus sont uniquement techniques (limite DJI), jamais batterie.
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
            showPersistentMessage("Carte non prête");
            return;
        }
        if (!zoneValidated || drawnPolygon.size() < 3) {
            showPersistentMessage("Définissez et validez une zone avant de générer la grille.");
            return;
        }

        // Validation finale avant génération — défense en profondeur
        FlightSafetyConfig.ValidationResult altResult =
                FlightSafetyConfig.validateAltitude(selectedAltitudeM);
        if (!altResult.valid) {
            showPersistentMessage(altResult.message);
            return;
        }
        FlightSafetyConfig.ValidationResult speedResult =
                FlightSafetyConfig.validateSpeed(selectedSpeedMs);
        if (!speedResult.valid) {
            showPersistentMessage(speedResult.message);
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
        int technicalBlockCount = (int) Math.ceil(
                total / (double) FlightSafetyConfig.MAX_WAYPOINTS_PER_DJI_MISSION
        );

        // Le superviseur a demandé une estimation de la MISSION COMPLÈTE.
        // On ne découpe plus la mission selon la batterie. Les blocs de 99 WP
        // éventuels sont uniquement une contrainte technique DJI.
        FlightTimeEstimator.Estimate totalEstimate =
                FlightTimeEstimator.estimate(
                        generatedWaypoints,
                        selectedSpeedMs,
                        selectedAltitudeM
                );

        tvWaypointCount.setText(
                total + " waypoints générés — mission complète — "
                        + technicalBlockCount
                        + " bloc(s) technique(s) DJI si nécessaire ("
                        + FlightSafetyConfig.MAX_WAYPOINTS_PER_DJI_MISSION
                        + " WP max, aucun découpage batterie) — altitude "
                        + (int) selectedAltitudeM + "m, vitesse " + selectedSpeedMs
                        + " m/s, overlap " + (int) (overlap * 100)
                        + "%/sidelap " + (int) (sidelap * 100) + "%"
        );
        tvWaypointCount.setVisibility(View.VISIBLE);

        if (totalEstimate != null && totalEstimate.durationSeconds > 0.0) {
            String timeMsg = "⏱ Durée totale estimée : ~"
                    + totalEstimate.formatDuration()
                    + " (" + totalEstimate.formatDistance() + ")"
                    + " — batteries estimées : "
                    + totalEstimate.estimatedBatteryCount
                    + " (indicatif, changement à "
                    + FlightSafetyConfig.BATTERY_CHANGE_THRESHOLD_PERCENT
                    + "%)";

            tvFlightTimeEstimate.setTextColor(
                    Color.parseColor(
                            totalEstimate.estimatedBatteryCount > 1
                                    ? "#E65100"
                                    : "#2E7D32"
                    )
            );
            tvFlightTimeEstimate.setText(timeMsg);
            tvFlightTimeEstimate.setVisibility(View.VISIBLE);
        } else {
            tvFlightTimeEstimate.setVisibility(View.GONE);
        }

        btnStartMission.setEnabled(total > 0);
        btnStartMission.setText("Lancer mission");
        btnSaveSession.setEnabled(total > 0);
        if (total == 0) {
            showPersistentMessage("Aucun waypoint généré : la zone est peut-être trop petite " +
                    "par rapport à l'empreinte caméra à cette altitude.");
        }
        // Aucun Toast de succès après génération :
        // tvWaypointCount et tvFlightTimeEstimate restent visibles dans l'interface.
    }

    // ─────────────────────────────────────────────────────────────────
    // Confirmation avant de passer à l'écran de mission (upload/vol réel)
    // ─────────────────────────────────────────────────────────────────

    private void confirmAndGoToMission() {
        if (generatedWaypoints.isEmpty()) {
            showPersistentMessage("Générez d'abord la grille");
            return;
        }

        if (!validatePhotoFolderName()) {
            return;
        }

        int technicalBlockCount = (int) Math.ceil(
                generatedWaypoints.size()
                        / (double) FlightSafetyConfig.MAX_WAYPOINTS_PER_DJI_MISSION
        );
        String modeLabel = currentMode == FlightSafetyConfig.FlightMode.TEST
                ? "TEST (sûr)" : "PRODUCTION";
        double areaHa = computePolygonAreaHectares(drawnPolygon);

        FlightTimeEstimator.Estimate totalEstimate =
                FlightTimeEstimator.estimate(
                        generatedWaypoints,
                        selectedSpeedMs,
                        selectedAltitudeM
                );

        StringBuilder msg = new StringBuilder();
        msg.append("Mode : ").append(modeLabel).append("\n")
                .append("Zone : ").append(drawnPolygon.size()).append(" points, ~")
                .append(String.format(Locale.FRANCE, "%.2f", areaHa)).append(" ha\n")
                .append("Altitude : ").append((int) selectedAltitudeM).append(" m\n")
                .append("Vitesse : ").append(selectedSpeedMs).append(" m/s\n")
                .append("Dossier photos : ").append(sanitizePhotoFolderName(getPhotoFolderName())).append("\n")
                .append("Waypoints : ").append(generatedWaypoints.size()).append("\n")
                .append("Mission : complète, sans découpage batterie\n")
                .append("Blocs techniques DJI : ").append(technicalBlockCount)
                .append(" (99 WP max/bloc)\n");

        if (totalEstimate != null && totalEstimate.durationSeconds > 0.0) {
            msg.append("⏱ Durée totale estimée : ~")
                    .append(totalEstimate.formatDuration())
                    .append("\n")
                    .append("🔋 Batteries estimées : ")
                    .append(totalEstimate.estimatedBatteryCount)
                    .append(" (indicatif)\n")
                    .append("Seuil de changement batterie : ")
                    .append(FlightSafetyConfig.BATTERY_CHANGE_THRESHOLD_PERCENT)
                    .append("%\n");

            if (totalEstimate.estimatedBatteryCount > 1) {
                msg.append("Workflow prévu : checkpoint → RTH → remplacement batterie → nouveau pré-vol → reprise.\n");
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
        intent.putExtra("photo_folder_name", sanitizePhotoFolderName(getPhotoFolderName()));
        // On stocke les waypoints dans un singleton pour éviter la limite de taille d'Intent
        MissionDataHolder.getInstance().setWaypoints(generatedWaypoints);
        // Le polygone source aussi, pour pouvoir l'afficher en fond sur la carte de suivi
        // en temps réel du drone dans MissionActivity.
        MissionDataHolder.getInstance().setPolygon(new ArrayList<>(drawnPolygon));
        startActivity(intent);
    }
}