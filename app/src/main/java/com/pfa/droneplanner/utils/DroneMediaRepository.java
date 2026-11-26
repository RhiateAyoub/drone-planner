package com.pfa.droneplanner.utils;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import dji.common.camera.SettingsDefinitions;
import dji.common.error.DJIError;
import dji.sdk.camera.Camera;
import dji.sdk.media.FetchMediaTask;
import dji.sdk.media.FetchMediaTaskContent;
import dji.sdk.media.FetchMediaTaskScheduler;
import dji.sdk.media.MediaFile;
import dji.sdk.media.MediaManager;
import dji.sdk.products.Aircraft;
import dji.sdk.sdkmanager.DJISDKManager;

/**
 * Accès lecture seule au stockage média DJI.
 *
 * DJI MSDK v4.16.2.
 */
public final class DroneMediaRepository {

    public interface MediaListCallback {
        void onSuccess(List<MediaFile> photos);
        void onError(String message);
    }

    public interface BitmapCallback {
        void onSuccess(Bitmap bitmap);
        void onError(String message);
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private Camera camera;
    private MediaManager mediaManager;
    private FetchMediaTaskScheduler scheduler;

    private boolean enteredMediaMode = false;
    private boolean enteredPlaybackMode = false;

    public boolean isDroneConnected() {
        try {
            return DJISDKManager.getInstance().getProduct() instanceof Aircraft
                    && DJISDKManager.getInstance().getProduct().isConnected();
        } catch (Exception ignored) {
            return false;
        }
    }

    public void loadAllPhotos(MediaListCallback callback) {
        Aircraft aircraft = getAircraft();
        if (aircraft == null || !aircraft.isConnected()) {
            deliverError(callback, "Drone DJI non connecté.");
            return;
        }

        camera = aircraft.getCamera();
        if (camera == null) {
            deliverError(callback, "Caméra DJI indisponible.");
            return;
        }

        mediaManager = camera.getMediaManager();
        if (mediaManager == null) {
            deliverError(callback, "MediaManager DJI indisponible sur cette caméra.");
            return;
        }

        prepareScheduler();

        try {
            if (camera.isFlatCameraModeSupported()) {
                camera.enterPlayback(error -> {
                    if (error != null) {
                        deliverError(callback,
                                "Impossible d'ouvrir le mode lecture DJI : " + safeError(error));
                        return;
                    }
                    enteredPlaybackMode = true;
                    refreshSdCard(callback);
                });
            } else {
                camera.setMode(SettingsDefinitions.CameraMode.MEDIA_DOWNLOAD, error -> {
                    if (error != null) {
                        deliverError(callback,
                                "Impossible d'activer MEDIA_DOWNLOAD : " + safeError(error));
                        return;
                    }
                    enteredMediaMode = true;
                    refreshSdCard(callback);
                });
            }
        } catch (Exception e) {
            deliverError(callback, "Erreur d'accès média DJI : " + safeMessage(e));
        }
    }

    public void refresh(MediaListCallback callback) {
        if (mediaManager == null || camera == null) {
            loadAllPhotos(callback);
            return;
        }
        refreshSdCard(callback);
    }

    private void refreshSdCard(MediaListCallback callback) {
        try {
            mediaManager.refreshFileListOfStorageLocation(
                    SettingsDefinitions.StorageLocation.SDCARD,
                    error -> {
                        if (error != null) {
                            deliverError(callback,
                                    "Actualisation SD DJI impossible : " + safeError(error));
                            return;
                        }

                        List<MediaFile> snapshot = mediaManager.getSDCardFileListSnapshot();
                        List<MediaFile> photos = filterAndSortImages(snapshot);
                        mainHandler.post(() -> callback.onSuccess(photos));
                    }
            );
        } catch (Exception e) {
            deliverError(callback,
                    "Lecture de la carte SD impossible : " + safeMessage(e));
        }
    }

    private List<MediaFile> filterAndSortImages(List<MediaFile> snapshot) {
        List<MediaFile> result = new ArrayList<>();

        if (snapshot != null) {
            for (MediaFile file : snapshot) {
                if (file != null && isImage(file)) {
                    result.add(file);
                }
            }
        }

        Collections.sort(result, new Comparator<MediaFile>() {
            @Override
            public int compare(MediaFile a, MediaFile b) {
                return Long.compare(safeCreatedTime(b), safeCreatedTime(a));
            }
        });

        return result;
    }

    private boolean isImage(MediaFile file) {
        String name = file.getFileName();
        if (name == null) return false;

        String lower = name.toLowerCase();
        return lower.endsWith(".jpg")
                || lower.endsWith(".jpeg")
                || lower.endsWith(".dng")
                || lower.endsWith(".tif")
                || lower.endsWith(".tiff");
    }

    public void fetchThumbnail(MediaFile file, BitmapCallback callback) {
        if (file == null) {
            deliverBitmapError(callback, "Photo DJI absente.");
            return;
        }

        Bitmap cached = file.getThumbnail();
        if (cached != null) {
            mainHandler.post(() -> callback.onSuccess(cached));
            return;
        }

        ensureScheduler();
        if (scheduler == null) {
            deliverBitmapError(callback, "Planificateur média DJI indisponible.");
            return;
        }

        try {
            scheduler.moveTaskToEnd(new FetchMediaTask(
                    file,
                    FetchMediaTaskContent.THUMBNAIL,
                    (mediaFile, content, error) -> {
                        if (error != null) {
                            deliverBitmapError(callback, safeError(error));
                            return;
                        }

                        Bitmap bitmap = mediaFile != null ? mediaFile.getThumbnail() : null;
                        if (bitmap == null) {
                            deliverBitmapError(callback, "Miniature non retournée par DJI.");
                        } else {
                            mainHandler.post(() -> callback.onSuccess(bitmap));
                        }
                    }
            ));
        } catch (Exception e) {
            deliverBitmapError(callback, safeMessage(e));
        }
    }

    public void fetchPreview(MediaFile file, BitmapCallback callback) {
        if (file == null) {
            deliverBitmapError(callback, "Photo DJI absente.");
            return;
        }

        Bitmap cached = file.getPreview();
        if (cached != null) {
            mainHandler.post(() -> callback.onSuccess(cached));
            return;
        }

        ensureScheduler();
        if (scheduler == null) {
            deliverBitmapError(callback, "Planificateur média DJI indisponible.");
            return;
        }

        try {
            scheduler.moveTaskToEnd(new FetchMediaTask(
                    file,
                    FetchMediaTaskContent.PREVIEW,
                    (mediaFile, content, error) -> {
                        if (error != null) {
                            deliverBitmapError(callback, safeError(error));
                            return;
                        }

                        Bitmap bitmap = mediaFile != null ? mediaFile.getPreview() : null;
                        if (bitmap == null) {
                            deliverBitmapError(callback, "Preview non retournée par DJI.");
                        } else {
                            mainHandler.post(() -> callback.onSuccess(bitmap));
                        }
                    }
            ));
        } catch (Exception e) {
            deliverBitmapError(callback, safeMessage(e));
        }
    }

    private void prepareScheduler() {
        if (mediaManager == null) return;

        try {
            scheduler = mediaManager.getScheduler();
            if (scheduler != null
                    && scheduler.getState()
                    == FetchMediaTaskScheduler.FetchMediaTaskSchedulerState.SUSPENDED) {
                scheduler.resume(error -> { });
            }
        } catch (Exception ignored) {
            scheduler = null;
        }
    }

    private void ensureScheduler() {
        if (scheduler == null) {
            prepareScheduler();
            return;
        }

        try {
            if (scheduler.getState()
                    == FetchMediaTaskScheduler.FetchMediaTaskSchedulerState.SUSPENDED) {
                scheduler.resume(null);
            }
        } catch (Exception ignored) {
        }
    }

    /** Restaure la caméra en quittant la bibliothèque. */
    public void close() {
        try {
            if (scheduler != null) scheduler.suspend(null);
        } catch (Exception ignored) {
        }

        try {
            if (camera != null) {
                if (enteredPlaybackMode) {
                    camera.exitPlayback(null);
                } else if (enteredMediaMode) {
                    camera.setMode(SettingsDefinitions.CameraMode.SHOOT_PHOTO, null);
                }
            }
        } catch (Exception ignored) {
        }

        enteredPlaybackMode = false;
        enteredMediaMode = false;
        scheduler = null;
        mediaManager = null;
        camera = null;
    }

    public static String stableKey(MediaFile file) {
        if (file == null) return "local-only";
        String name = file.getFileName() == null ? "unknown" : file.getFileName();
        return name + "#" + file.getIndex();
    }

    private Aircraft getAircraft() {
        try {
            if (DJISDKManager.getInstance().getProduct() instanceof Aircraft) {
                return (Aircraft) DJISDKManager.getInstance().getProduct();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private long safeCreatedTime(MediaFile file) {
        try {
            return file == null ? 0L : file.getTimeCreated();
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private void deliverError(MediaListCallback callback, String message) {
        if (callback == null) return;
        mainHandler.post(() -> callback.onError(message));
    }

    private void deliverBitmapError(BitmapCallback callback, String message) {
        if (callback == null) return;
        mainHandler.post(() -> callback.onError(message));
    }

    private String safeError(DJIError error) {
        if (error == null) return "Erreur DJI inconnue";
        String description = error.getDescription();
        return description == null || description.trim().isEmpty()
                ? error.toString()
                : description;
    }

    private String safeMessage(Exception e) {
        return e == null || e.getMessage() == null
                ? "Erreur inconnue"
                : e.getMessage();
    }
}
