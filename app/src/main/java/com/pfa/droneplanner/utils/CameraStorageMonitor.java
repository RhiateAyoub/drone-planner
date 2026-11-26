package com.pfa.droneplanner.utils;

import dji.common.camera.SettingsDefinitions;
import dji.common.camera.StorageState;
import dji.common.error.DJIError;
import dji.common.util.CommonCallbacks;
import dji.sdk.camera.Camera;
import dji.sdk.products.Aircraft;
import dji.sdk.sdkmanager.DJISDKManager;

/**
 * Surveille la caméra et le stockage photo du drone.
 *
 * Objectif DronePlanner :
 * - 1 photo par waypoint ;
 * - mode photo SINGLE ;
 * - stockage sur la carte microSD ;
 * - blocage du départ si la carte SD n'est pas prête.
 */
public class CameraStorageMonitor {

    public static class CameraStorageSnapshot {

        public boolean cameraConnected = false;

        public boolean sdCardDetected = false;
        public boolean sdCardReady = false;

        public boolean sdInitializing = false;
        public boolean sdFormatting = false;
        public boolean sdFull = false;
        public boolean sdReadOnly = false;
        public boolean sdInvalidFormat = false;
        public boolean sdHasError = false;

        public int remainingSpaceMb = -1;
        public int totalSpaceMb = -1;

        public long availableCaptureCount = -1;

        public SettingsDefinitions.StorageLocation storageLocation =
                SettingsDefinitions.StorageLocation.UNKNOWN;

        public String errorMessage = null;
    }


    public interface Listener {

        void onCameraStorageUpdate(
                CameraStorageSnapshot snapshot
        );
    }


    private Listener listener;

    private CameraStorageSnapshot lastSnapshot =
            new CameraStorageSnapshot();


    public void setListener(
            Listener listener
    ) {
        this.listener = listener;
    }


    public CameraStorageSnapshot getLastSnapshot() {
        return lastSnapshot;
    }


    private Aircraft getAircraft() {

        try {

            Object product =
                    DJISDKManager
                            .getInstance()
                            .getProduct();

            if (product instanceof Aircraft) {
                return (Aircraft) product;
            }

        } catch (Exception ignored) {
        }

        return null;
    }


    private Camera getCamera() {

        Aircraft aircraft =
                getAircraft();

        if (aircraft == null) {
            return null;
        }

        try {
            return aircraft.getCamera();
        } catch (Exception ignored) {
            return null;
        }
    }


    /**
     * Commence la surveillance du stockage.
     */
    public void attach() {

        Camera camera =
                getCamera();

        if (camera == null) {

            CameraStorageSnapshot snap =
                    new CameraStorageSnapshot();

            snap.cameraConnected = false;

            snap.errorMessage =
                    "Caméra DJI indisponible.";

            publish(snap);

            return;
        }


        camera.setStorageStateCallBack(
                this::handleStorageState
        );
    }


    /**
     * Arrête le callback.
     */
    public void detach() {

        Camera camera =
                getCamera();

        if (camera != null) {

            camera.setStorageStateCallBack(
                    null
            );
        }
    }


    private void handleStorageState(
            StorageState state
    ) {

        if (state == null) {
            return;
        }


        /*
         * Le callback peut aussi être déclenché pour
         * un stockage interne.
         *
         * DronePlanner ne conserve ici que l'état SDCARD.
         */
        SettingsDefinitions.StorageLocation location =
                state.getStorageLocation();

        if (location
                != SettingsDefinitions.StorageLocation.SDCARD) {

            return;
        }


        CameraStorageSnapshot snap =
                new CameraStorageSnapshot();

        snap.cameraConnected =
                getCamera() != null;

        snap.storageLocation =
                location;


        try {
            snap.sdCardDetected =
                    state.isInserted();
        } catch (Exception ignored) {
        }

        try {
            snap.sdInitializing =
                    state.isInitializing();
        } catch (Exception ignored) {
        }

        try {
            snap.sdFormatting =
                    state.isFormatting();
        } catch (Exception ignored) {
        }

        try {
            snap.sdFull =
                    state.isFull();
        } catch (Exception ignored) {
        }

        try {
            snap.sdReadOnly =
                    state.isReadOnly();
        } catch (Exception ignored) {
        }

        try {
            snap.sdInvalidFormat =
                    state.isInvalidFormat();
        } catch (Exception ignored) {
        }

        try {
            snap.sdHasError =
                    state.hasError();
        } catch (Exception ignored) {
        }

        try {
            snap.remainingSpaceMb =
                    state.getRemainingSpaceInMB();
        } catch (Exception ignored) {
        }

        try {
            snap.totalSpaceMb =
                    state.getTotalSpaceInMB();
        } catch (Exception ignored) {
        }

        try {
            snap.availableCaptureCount =
                    state.getAvailableCaptureCount();
        } catch (Exception ignored) {
        }


        snap.sdCardReady =
                snap.cameraConnected
                        && snap.sdCardDetected
                        && !snap.sdInitializing
                        && !snap.sdFormatting
                        && !snap.sdFull
                        && !snap.sdReadOnly
                        && !snap.sdInvalidFormat
                        && !snap.sdHasError
                        && snap.availableCaptureCount > 0;


        if (!snap.sdCardDetected) {

            snap.errorMessage =
                    "Carte microSD absente.";

        } else if (snap.sdInitializing) {

            snap.errorMessage =
                    "Carte microSD en initialisation.";

        } else if (snap.sdFormatting) {

            snap.errorMessage =
                    "Carte microSD en cours de formatage.";

        } else if (snap.sdFull) {

            snap.errorMessage =
                    "Carte microSD pleine.";

        } else if (snap.sdReadOnly) {

            snap.errorMessage =
                    "Carte microSD en lecture seule.";

        } else if (snap.sdInvalidFormat) {

            snap.errorMessage =
                    "Format de carte microSD invalide.";

        } else if (snap.sdHasError) {

            snap.errorMessage =
                    "Erreur détectée sur la carte microSD.";

        } else if (snap.availableCaptureCount <= 0) {

            snap.errorMessage =
                    "Aucune photo supplémentaire disponible.";

        }


        publish(snap);
    }


    private void publish(
            CameraStorageSnapshot snapshot
    ) {

        lastSnapshot =
                snapshot;

        if (listener != null) {

            listener.onCameraStorageUpdate(
                    snapshot
            );
        }
    }


    /**
     * Prépare la caméra avant Upload + Démarrer.
     *
     * Ordre :
     *
     * 1. sélectionner la carte microSD ;
     * 2. mode SHOOT_PHOTO ;
     * 3. mode SINGLE.
     */
    public void prepareCamera(
            CommonCallbacks.CompletionCallback callback
    ) {

        Camera camera =
                getCamera();

        if (camera == null) {

            if (callback != null) {
                callback.onResult(
                        DJIError.COMMON_DISCONNECTED
                );
            }

            return;
        }


        /*
         * Le Mavic 2 Pro possède également du stockage interne.
         * Nous forçons donc explicitement SDCARD.
         */
        camera.setStorageLocation(
                SettingsDefinitions.StorageLocation.SDCARD,
                storageError -> {

                    if (storageError != null) {

                        if (callback != null) {
                            callback.onResult(
                                    storageError
                            );
                        }

                        return;
                    }


                    camera.setMode(
                            SettingsDefinitions.CameraMode.SHOOT_PHOTO,
                            modeError -> {

                                if (modeError != null) {

                                    if (callback != null) {
                                        callback.onResult(
                                                modeError
                                        );
                                    }

                                    return;
                                }


                                camera.setShootPhotoMode(
                                        SettingsDefinitions.ShootPhotoMode.SINGLE,
                                        photoModeError -> {

                                            if (callback != null) {
                                                callback.onResult(
                                                        photoModeError
                                                );
                                            }
                                        }
                                );
                            }
                    );
                }
        );
    }


    /**
     * Vérifie si la SD peut contenir toutes les photos
     * nécessaires à une mission.
     */
    public boolean hasEnoughSpaceForPhotos(
            int requiredPhotos
    ) {

        CameraStorageSnapshot snap =
                lastSnapshot;

        return snap != null
                && snap.sdCardReady
                && requiredPhotos > 0
                && snap.availableCaptureCount
                >= requiredPhotos;
    }
}