package com.pfa.droneplanner.utils;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dji.common.camera.SettingsDefinitions;
import dji.common.camera.SystemState;
import dji.sdk.camera.Camera;
import dji.sdk.media.MediaFile;
import dji.sdk.media.MediaManager;
import dji.sdk.products.Aircraft;
import dji.sdk.sdkmanager.DJISDKManager;

/**
 * Coordonne : waypoint attendu -> signal caméra réel -> GPS réel -> MediaFile.
 *
 * Règles de sûreté :
 * - aucune position GPS inventée ;
 * - aucun MediaFile associé uniquement parce qu'il est "le dernier" ;
 * - aucun changement de mode caméra pendant une mission ;
 * - les échecs MediaManager laissent la capture persistée pour réconciliation ultérieure.
 */
public final class PhotoGeoCoordinator {

    public interface Logger {
        void log(String message);
    }

    private static final long EXPECTED_CAPTURE_WINDOW_MS = 15_000L;
    private static final long CAMERA_CAPTURE_DEBOUNCE_MS = 1_000L;
    private static final long MAX_GPS_SAMPLE_DISTANCE_MS = 3_000L;
    private static final long MEDIA_MATCH_WINDOW_MS = 15_000L;
    private static final long AMBIGUITY_MARGIN_MS = 600L;

    private final Context appContext;
    private final FlightTelemetryMonitor telemetryMonitor;
    private final String missionId;
    private final Logger logger;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService storeExecutor = Executors.newSingleThreadExecutor();

    private final Object lock = new Object();
    private final ArrayDeque<PhotoGeoMetadata> expectedCaptures = new ArrayDeque<>();
    private final List<PhotoGeoMetadata> capturesAwaitingMedia = new ArrayList<>();
    private final Set<Integer> matchedMediaIndexes = new HashSet<>();

    private Camera boundCamera;
    private boolean captureSignalActive = false;
    private long lastPhysicalCaptureMs = 0L;
    private long captureSequence = 0L;
    private PhotoGeoMetadata lastPhysicalMetadata = null;

    private int lastExpectedGlobalWaypoint = Integer.MIN_VALUE;
    private int lastExpectedLocalWaypoint = Integer.MIN_VALUE;
    private long lastExpectedWaypointMs = 0L;

    public PhotoGeoCoordinator(
            Context context,
            FlightTelemetryMonitor telemetryMonitor,
            String missionId,
            Logger logger
    ) {
        this.appContext = context.getApplicationContext();
        this.telemetryMonitor = telemetryMonitor;
        this.missionId = sanitizeMissionId(missionId);
        this.logger = logger;
        restoreUnresolvedRecords();
    }

    public String getMissionId() {
        return missionId;
    }

    /** Attache uniquement le callback SystemState de la caméra. */
    public void attach() {
        Camera camera = getCamera();
        if (camera == null) {
            log("Géoréférencement photo : caméra DJI indisponible");
            return;
        }
        if (camera == boundCamera) {
            return;
        }
        detach();
        boundCamera = camera;
        try {
            boundCamera.setSystemStateCallback(this::handleCameraSystemState);
            log("Géoréférencement photo : suivi caméra actif");
        } catch (Exception e) {
            boundCamera = null;
            log("Géoréférencement photo : callback caméra indisponible");
        }
    }

    public void detach() {
        if (boundCamera != null) {
            try {
                boundCamera.setSystemStateCallback(null);
            } catch (Exception ignored) {
            }
        }
        boundCamera = null;
        captureSignalActive = false;
    }

    public void release() {
        detach();
        mainHandler.removeCallbacksAndMessages(null);
        storeExecutor.shutdown();
    }

    /**
     * À appeler lorsque DJI signale qu'un waypoint contenant START_TAKE_PHOTO est atteint.
     * Cela crée une attente, pas une confirmation de photo.
     */
    public void expectWaypointCapture(
            int localWaypointIndex,
            int globalWaypointIndex,
            double plannedLatitude,
            double plannedLongitude
    ) {
        // Reconnexion DJI possible pendant une mission : rebinde la caméra si nécessaire.
        attach();
        long now = System.currentTimeMillis();

        // Certains firmwares peuvent publier plusieurs progress events identiques.
        if (globalWaypointIndex == lastExpectedGlobalWaypoint
                && localWaypointIndex == lastExpectedLocalWaypoint
                && now - lastExpectedWaypointMs < 2_000L) {
            return;
        }
        lastExpectedGlobalWaypoint = globalWaypointIndex;
        lastExpectedLocalWaypoint = localWaypointIndex;
        lastExpectedWaypointMs = now;

        // Certains firmwares peuvent publier le signal caméra quelques instants
        // avant le progress event "waypoint reached". Dans ce cas on rattache
        // le waypoint à la capture physique récente au lieu de créer un doublon.
        PhotoGeoMetadata recentPhysical = lastPhysicalMetadata;
        if (recentPhysical != null
                && recentPhysical.localWaypointIndex < 0
                && recentPhysical.globalWaypointIndex < 0
                && recentPhysical.captureTimestampMs > 0L
                && Math.abs(now - recentPhysical.captureTimestampMs) <= 3_000L) {
            recentPhysical.localWaypointIndex = localWaypointIndex;
            recentPhysical.globalWaypointIndex = globalWaypointIndex;
            recentPhysical.plannedLatitude = plannedLatitude;
            recentPhysical.plannedLongitude = plannedLongitude;
            recentPhysical.waypointReachedTimestampMs = now;
            recentPhysical.associationNote = recentPhysical.associationNote
                    + " ; waypoint rattaché après le signal caméra";
            persist(recentPhysical);
            return;
        }

        PhotoGeoMetadata metadata = new PhotoGeoMetadata();
        metadata.missionId = missionId;
        metadata.localWaypointIndex = localWaypointIndex;
        metadata.globalWaypointIndex = globalWaypointIndex;
        metadata.plannedLatitude = plannedLatitude;
        metadata.plannedLongitude = plannedLongitude;
        metadata.waypointReachedTimestampMs = now;
        metadata.associationStatus = PhotoGeoMetadata.STATUS_CAPTURE_PENDING;
        metadata.gpsSource = PhotoGeoMetadata.GPS_SOURCE_UNKNOWN;
        metadata.associationNote = "Waypoint atteint ; attente du signal physique caméra";

        synchronized (lock) {
            pruneStaleExpectedLocked(now);
            expectedCaptures.addLast(metadata);
        }
        persist(metadata);
    }

    /** Nouvelle exécution DJI : ne garde pas d'attentes waypoint obsolètes en mémoire. */
    public void beginExecution() {
        synchronized (lock) {
            expectedCaptures.clear();
        }
        lastExpectedGlobalWaypoint = Integer.MIN_VALUE;
        lastExpectedLocalWaypoint = Integer.MIN_VALUE;
        lastExpectedWaypointMs = 0L;
    }

    /** Demande une réconciliation des captures persistées avec la liste microSD. */
    public void requestMediaReconciliation(boolean finalPass) {
        if (finalPass) {
            finalizeExpectedCaptures();
        }
        refreshMediaManager(finalPass);
    }

    /**
     * À appeler par la galerie lorsqu'un original JPEG vient d'être téléchargé.
     * EXIF existant est toujours conservé. Si GPS absent, on écrit uniquement un
     * GPS DronePlanner déjà confirmé/fiable pour ce fichier.
     */
    public PhotoExifManager.WriteResult onDownloadedOriginal(java.io.File file) {
        if (file == null || !file.isFile()) {
            return PhotoExifManager.WriteResult.FILE_NOT_ACCESSIBLE;
        }

        PhotoGeoMetadata metadata =
                PhotoGeoStore.findByPhotoName(appContext, missionId, file.getName());

        try {
            PhotoExifManager.GpsMetadata exif = PhotoExifManager.readGpsMetadata(file);
            if (exif.hasGps) {
                if (metadata != null && !metadata.hasValidGps()) {
                    metadata.latitude = exif.latitude;
                    metadata.longitude = exif.longitude;
                    metadata.altitude = exif.altitude;
                    metadata.gpsSource = PhotoGeoMetadata.GPS_SOURCE_EXIF_EXISTING;
                    if (metadata.mediaIndex >= 0) {
                        metadata.associationStatus = PhotoGeoMetadata.STATUS_CONFIRMED;
                    }
                    metadata.associationNote = "GPS EXIF original conservé";
                    persist(metadata);
                }
                return PhotoExifManager.WriteResult.GPS_ALREADY_PRESENT;
            }
        } catch (java.io.IOException e) {
            return PhotoExifManager.WriteResult.ERROR;
        }

        if (metadata == null || !metadata.hasValidGps()) {
            return PhotoExifManager.WriteResult.GPS_INVALID;
        }

        PhotoExifManager.WriteResult result = PhotoExifManager.writeGpsMetadata(
                file,
                metadata.latitude,
                metadata.longitude,
                metadata.altitude,
                metadata.captureTimestampMs
        );

        if (result == PhotoExifManager.WriteResult.WRITTEN) {
            metadata.associationNote = metadata.associationNote
                    + " ; GPS écrit dans EXIF local";
            persist(metadata);
        }
        return result;
    }

    private void handleCameraSystemState(SystemState state) {
        if (state == null) {
            return;
        }

        boolean shooting = false;
        boolean storing = false;
        try {
            shooting = state.isShootingSinglePhoto();
        } catch (Exception ignored) {
        }
        try {
            storing = state.isStoringPhoto();
        } catch (Exception ignored) {
        }

        boolean active = shooting || storing;
        long now = System.currentTimeMillis();

        if (active && !captureSignalActive
                && now - lastPhysicalCaptureMs >= CAMERA_CAPTURE_DEBOUNCE_MS) {
            lastPhysicalCaptureMs = now;
            handlePhysicalCapture(now);
        }
        captureSignalActive = active;
    }

    private void handlePhysicalCapture(long captureTimestampMs) {
        PhotoGeoMetadata metadata;
        synchronized (lock) {
            pruneStaleExpectedLocked(captureTimestampMs);
            metadata = expectedCaptures.pollFirst();
        }

        if (metadata == null) {
            metadata = new PhotoGeoMetadata();
            metadata.missionId = missionId;
            metadata.associationNote =
                    "Signal caméra observé sans waypoint attendu suffisamment proche";
        }

        metadata.captureTimestampMs = captureTimestampMs;
        metadata.captureSequence = ++captureSequence;

        FlightTelemetryMonitor.PositionSample sample =
                telemetryMonitor.getClosestPosition(captureTimestampMs);

        if (sample != null
                && sample.valid
                && Math.abs(sample.timestampMs - captureTimestampMs)
                <= MAX_GPS_SAMPLE_DISTANCE_MS) {
            metadata.latitude = sample.latitude;
            metadata.longitude = sample.longitude;
            metadata.altitude = sample.altitude;
            metadata.gpsSource = PhotoGeoMetadata.GPS_SOURCE_FLIGHT_CONTROLLER;
            metadata.associationStatus = PhotoGeoMetadata.STATUS_GPS_CAPTURED;
            metadata.associationNote =
                    "GPS réel FlightController associé au signal caméra";
        } else {
            metadata.gpsSource = PhotoGeoMetadata.GPS_SOURCE_UNKNOWN;
            metadata.associationStatus = PhotoGeoMetadata.STATUS_GPS_UNKNOWN;
            metadata.associationNote =
                    "Capture détectée mais aucun GPS FlightController récent et valide";
        }

        synchronized (lock) {
            capturesAwaitingMedia.add(metadata);
        }
        lastPhysicalMetadata = metadata;
        persist(metadata);

        log("Photo détectée"
                + (metadata.globalWaypointIndex >= 0
                ? " — WP global " + metadata.globalWaypointIndex : "")
                + (metadata.hasValidGps() ? " — GPS réel enregistré" : " — GPS inconnu"));

        // Le fichier peut apparaître avec retard dans MediaManager.
        mainHandler.postDelayed(() -> refreshMediaManager(false), 1_200L);
        mainHandler.postDelayed(() -> refreshMediaManager(false), 3_000L);
        mainHandler.postDelayed(() -> refreshMediaManager(false), 6_000L);
    }

    private void refreshMediaManager(boolean finalPass) {
        Camera camera = getCamera();
        if (camera == null) {
            log("MediaManager : caméra indisponible, association différée");
            return;
        }

        final MediaManager mediaManager;
        try {
            mediaManager = camera.getMediaManager();
        } catch (Exception e) {
            log("MediaManager : indisponible, association différée");
            return;
        }
        if (mediaManager == null) {
            log("MediaManager : indisponible, association différée");
            return;
        }

        try {
            mediaManager.refreshFileListOfStorageLocation(
                    SettingsDefinitions.StorageLocation.SDCARD,
                    error -> {
                        if (error != null) {
                            log("MediaManager : rafraîchissement microSD impossible — "
                                    + error.getDescription());
                            return;
                        }

                        List<MediaFile> snapshot;
                        try {
                            snapshot = mediaManager.getSDCardFileListSnapshot();
                        } catch (Exception e) {
                            snapshot = null;
                        }
                        if (snapshot == null || snapshot.isEmpty()) {
                            log("MediaManager : liste microSD vide ou indisponible");
                            return;
                        }
                        reconcile(snapshot, finalPass);
                    }
            );
        } catch (Exception e) {
            log("MediaManager : exception lors du rafraîchissement");
        }
    }

    private void reconcile(List<MediaFile> snapshot, boolean finalPass) {
        List<PhotoGeoMetadata> pending;
        synchronized (lock) {
            pending = new ArrayList<>(capturesAwaitingMedia);
        }
        pending.removeIf(item -> item.captureTimestampMs <= 0L
                || PhotoGeoMetadata.STATUS_CONFIRMED.equals(item.associationStatus));
        pending.sort(Comparator
                .comparingLong((PhotoGeoMetadata m) -> m.captureTimestampMs)
                .thenComparingLong(m -> m.captureSequence));

        if (pending.isEmpty()) {
            return;
        }

        List<MediaCandidate> candidates = new ArrayList<>();
        for (MediaFile mediaFile : snapshot) {
            if (mediaFile == null) {
                continue;
            }
            try {
                if (mediaFile.getMediaType() != MediaFile.MediaType.JPEG) {
                    continue;
                }
                int index = mediaFile.getIndex();
                synchronized (lock) {
                    if (matchedMediaIndexes.contains(index)) {
                        continue;
                    }
                }
                long createdMs = normalizeMediaTime(mediaFile.getTimeCreated());
                if (createdMs <= 0L) {
                    continue; // pas d'association sur "dernier fichier" sans temps fiable
                }
                candidates.add(new MediaCandidate(mediaFile, createdMs));
            } catch (Exception ignored) {
            }
        }

        candidates.sort(Comparator
                .comparingLong((MediaCandidate c) -> c.createdMs)
                .thenComparingInt(c -> c.file.getIndex()));

        Set<Integer> usedThisPass = new HashSet<>();
        for (PhotoGeoMetadata capture : pending) {
            MediaCandidate best = null;
            long bestDiff = Long.MAX_VALUE;
            long secondDiff = Long.MAX_VALUE;

            for (MediaCandidate candidate : candidates) {
                int index;
                try {
                    index = candidate.file.getIndex();
                } catch (Exception e) {
                    continue;
                }
                if (usedThisPass.contains(index)) {
                    continue;
                }
                long diff = Math.abs(candidate.createdMs - capture.captureTimestampMs);
                if (diff > MEDIA_MATCH_WINDOW_MS) {
                    continue;
                }
                if (diff < bestDiff) {
                    secondDiff = bestDiff;
                    bestDiff = diff;
                    best = candidate;
                } else if (diff < secondDiff) {
                    secondDiff = diff;
                }
            }

            if (best == null) {
                if (finalPass) {
                    capture.associationStatus = PhotoGeoMetadata.STATUS_UNMATCHED;
                    capture.associationNote =
                            "Aucun JPEG MediaManager dans la fenêtre temporelle";
                    persist(capture);
                }
                continue;
            }

            // Deux fichiers presque équivalents temporellement : ne pas inventer.
            if (secondDiff != Long.MAX_VALUE
                    && Math.abs(secondDiff - bestDiff) <= AMBIGUITY_MARGIN_MS) {
                if (finalPass) {
                    capture.associationStatus = PhotoGeoMetadata.STATUS_UNMATCHED;
                    capture.associationNote =
                            "Association MediaFile ambiguë : plusieurs candidats proches";
                    persist(capture);
                }
                continue;
            }

            MediaFile file = best.file;
            int index = file.getIndex();
            capture.mediaIndex = index;
            capture.mediaCreatedTimestampMs = best.createdMs;
            capture.photoName = safeFileName(file);
            capture.associationStatus = capture.hasValidGps()
                    ? PhotoGeoMetadata.STATUS_CONFIRMED
                    : PhotoGeoMetadata.STATUS_GPS_UNKNOWN;
            capture.associationNote = capture.hasValidGps()
                    ? "MediaFile associé par temps + index + ordre ; GPS FlightController valide"
                    : "MediaFile identifié mais GPS réel indisponible";

            usedThisPass.add(index);
            synchronized (lock) {
                matchedMediaIndexes.add(index);
            }
            persist(capture);

            log("Photo associée : " + capture.photoName
                    + " ↔ WP " + capture.globalWaypointIndex
                    + (capture.hasValidGps() ? " ↔ GPS confirmé" : " ↔ GPS_UNKNOWN"));
        }

        synchronized (lock) {
            capturesAwaitingMedia.removeIf(item ->
                    PhotoGeoMetadata.STATUS_CONFIRMED.equals(item.associationStatus)
                            || PhotoGeoMetadata.STATUS_UNMATCHED.equals(item.associationStatus)
                            || (item.mediaIndex >= 0
                            && PhotoGeoMetadata.STATUS_GPS_UNKNOWN.equals(item.associationStatus)));
        }
    }

    private void restoreUnresolvedRecords() {
        List<PhotoGeoMetadata> stored = PhotoGeoStore.load(appContext, missionId);
        long maxSeq = 0L;
        synchronized (lock) {
            for (PhotoGeoMetadata item : stored) {
                if (item.mediaIndex >= 0) {
                    matchedMediaIndexes.add(item.mediaIndex);
                }
                maxSeq = Math.max(maxSeq, item.captureSequence);
                if (item.captureTimestampMs > 0L
                        && item.mediaIndex < 0
                        && (PhotoGeoMetadata.STATUS_GPS_CAPTURED.equals(item.associationStatus)
                        || PhotoGeoMetadata.STATUS_GPS_UNKNOWN.equals(item.associationStatus))) {
                    capturesAwaitingMedia.add(item);
                }
            }
            captureSequence = maxSeq;
        }
    }

    private void finalizeExpectedCaptures() {
        List<PhotoGeoMetadata> stale = new ArrayList<>();
        synchronized (lock) {
            while (!expectedCaptures.isEmpty()) {
                PhotoGeoMetadata item = expectedCaptures.removeFirst();
                if (item != null) {
                    stale.add(item);
                }
            }
        }
        for (PhotoGeoMetadata item : stale) {
            item.associationStatus = PhotoGeoMetadata.STATUS_UNMATCHED;
            item.associationNote =
                    "Waypoint atteint mais aucun signal caméra confirmé avant fin de mission";
            persist(item);
        }
    }

    private void pruneStaleExpectedLocked(long now) {
        while (!expectedCaptures.isEmpty()) {
            PhotoGeoMetadata first = expectedCaptures.peekFirst();
            if (first == null
                    || now - first.waypointReachedTimestampMs <= EXPECTED_CAPTURE_WINDOW_MS) {
                break;
            }
            PhotoGeoMetadata stale = expectedCaptures.removeFirst();
            stale.associationStatus = PhotoGeoMetadata.STATUS_UNMATCHED;
            stale.associationNote = "Waypoint atteint mais aucun signal caméra détecté";
            persist(stale);
        }
    }

    private void persist(PhotoGeoMetadata metadata) {
        if (metadata == null) {
            return;
        }
        storeExecutor.execute(() -> {
            boolean ok = PhotoGeoStore.upsert(appContext, missionId, metadata);
            if (!ok) {
                log("PhotoGeoStore : sauvegarde impossible pour " + metadata.captureId);
            }
        });
    }

    private Camera getCamera() {
        try {
            Object product = DJISDKManager.getInstance().getProduct();
            if (product instanceof Aircraft) {
                return ((Aircraft) product).getCamera();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static long normalizeMediaTime(long raw) {
        if (raw <= 0L) {
            return 0L;
        }
        // DJI documente historiquement getTimeCreated en secondes sur plusieurs firmwares.
        return raw < 100_000_000_000L ? raw * 1000L : raw;
    }

    private static String safeFileName(MediaFile file) {
        try {
            String name = file.getFileName();
            return name == null ? "" : name;
        } catch (Exception e) {
            return "";
        }
    }

    private void log(String message) {
        if (logger == null || message == null) {
            return;
        }
        mainHandler.post(() -> logger.log(message));
    }

    private static String sanitizeMissionId(String value) {
        if (value == null || value.trim().isEmpty()) {
            return "Session_sans_nom";
        }
        return value.trim();
    }

    private static final class MediaCandidate {
        final MediaFile file;
        final long createdMs;

        MediaCandidate(MediaFile file, long createdMs) {
            this.file = file;
            this.createdMs = createdMs;
        }
    }
}