package com.pfa.droneplanner.utils;

import android.content.Context;
import android.graphics.Bitmap;

import java.io.File;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import dji.common.camera.SettingsDefinitions;
import dji.common.error.DJIError;
import dji.common.util.CommonCallbacks;
import dji.sdk.base.BaseProduct;
import dji.sdk.camera.Camera;
import dji.sdk.media.MediaFile;
import dji.sdk.media.DownloadListener;
import dji.sdk.media.MediaManager;
import dji.sdk.products.Aircraft;
import dji.sdk.sdkmanager.DJISDKManager;

/**
 * Repository DJI pour la consultation légère des photos du drone.
 *
 * ETAPE 2 :
 * - ouvre une session MEDIA_DOWNLOAD ;
 * - récupère la liste réelle de la carte SD ;
 * - garde MEDIA_DOWNLOAD actif pendant l'écran galerie ;
 * - télécharge uniquement les thumbnails (pas les originaux) ;
 * - restaure le mode caméra quand la galerie se ferme.
 */
public final class DronePhotoRepository {

    private static final Object SESSION_LOCK = new Object();

    private static Camera sessionCamera;
    private static MediaManager sessionMediaManager;
    private static SettingsDefinitions.CameraMode modeBeforeGallery;

    private static boolean gallerySessionActive = false;
    private static int sessionGeneration = 0;

    // Photo actuellement sélectionnée pour l'écran de preview.
    private static MediaFile selectedPreviewFile;

    private DronePhotoRepository() {
        // Utility class.
    }

    public interface Callback {
        void onSuccess(List<MediaFile> files);
        void onError(String message);
    }

    public interface ThumbnailBatchCallback {
        void onProgress(
                int completed,
                int total,
                MediaFile file,
                boolean success,
                String errorMessage
        );

        void onFinished(
                int total,
                int failed
        );
    }

    public interface PreviewCallback {
        void onSuccess(Bitmap preview);
        void onError(String message);
    }

    public interface OriginalDownloadCallback {

        void onStart();

        void onProgress(
                long totalBytes,
                long currentBytes
        );

        void onSuccess(
                File file
        );

        void onError(
                String message
        );
    }

    public interface CloseCallback {
        void onClosed();
    }

    /**
     * Compatibilité avec l'étape 1 : ouvre la session, récupère la liste,
     * restaure le mode caméra, puis renvoie la liste.
     */
    public static void loadSdCardMediaFiles(
            Callback callback
    ) {

        if (callback == null) {
            return;
        }

        openGallerySession(
                new Callback() {

                    @Override
                    public void onSuccess(
                            List<MediaFile> files
                    ) {

                        final List<MediaFile> safeCopy =
                                files == null
                                        ? new ArrayList<>()
                                        : new ArrayList<>(files);

                        closeGallerySession(
                                () -> callback.onSuccess(
                                        safeCopy
                                )
                        );
                    }

                    @Override
                    public void onError(
                            String message
                    ) {

                        closeGallerySession(
                                () -> callback.onError(
                                        message
                                )
                        );
                    }
                }
        );
    }

    /**
     * Ouvre la session média pour l'écran galerie.
     *
     * IMPORTANT : cette méthode laisse volontairement la caméra en
     * MEDIA_DOWNLOAD jusqu'à closeGallerySession(), car DJI exige ce mode
     * pour fetchThumbnail().
     */
    public static void openGallerySession(
            Callback callback
    ) {

        if (callback == null) {
            return;
        }

        final Camera camera =
                getConnectedCamera();

        if (camera == null) {

            callback.onError(
                    "Caméra DJI indisponible. Vérifiez que le Mavic 2 Pro est connecté."
            );

            return;
        }

        if (!camera.isMediaDownloadModeSupported()) {

            callback.onError(
                    "Le mode Media Download n'est pas disponible sur la caméra connectée."
            );

            return;
        }

        final MediaManager mediaManager =
                camera.getMediaManager();

        if (mediaManager == null) {

            callback.onError(
                    "MediaManager DJI indisponible."
            );

            return;
        }

        final MediaManager.FileListState state =
                mediaManager.getSDCardFileListState();

        if (state == MediaManager.FileListState.SYNCING
                || state == MediaManager.FileListState.DELETING) {

            callback.onError(
                    "MediaManager est occupé ("
                            + state
                            + "). Réessayez dans quelques secondes."
            );

            return;
        }

        final int generation;

        synchronized (SESSION_LOCK) {

            sessionGeneration++;
            generation = sessionGeneration;

            sessionCamera = camera;
            sessionMediaManager = mediaManager;
            modeBeforeGallery = null;
            gallerySessionActive = false;
            selectedPreviewFile = null;
        }

        camera.getMode(
                new CommonCallbacks.CompletionCallbackWith<
                        SettingsDefinitions.CameraMode
                        >() {

                    @Override
                    public void onSuccess(
                            SettingsDefinitions.CameraMode currentMode
                    ) {

                        if (!isGenerationCurrent(
                                generation
                        )) {
                            return;
                        }

                        synchronized (SESSION_LOCK) {
                            modeBeforeGallery = currentMode;
                        }

                        enterMediaDownloadMode(
                                generation,
                                camera,
                                mediaManager,
                                currentMode,
                                callback
                        );
                    }

                    @Override
                    public void onFailure(
                            DJIError error
                    ) {

                        if (!isGenerationCurrent(
                                generation
                        )) {
                            return;
                        }

                        enterMediaDownloadMode(
                                generation,
                                camera,
                                mediaManager,
                                null,
                                callback
                        );
                    }
                }
        );
    }

    private static void enterMediaDownloadMode(
            int generation,
            Camera camera,
            MediaManager mediaManager,
            SettingsDefinitions.CameraMode currentMode,
            Callback callback
    ) {

        if (!isGenerationCurrent(
                generation
        )) {
            return;
        }

        if (currentMode
                == SettingsDefinitions.CameraMode.MEDIA_DOWNLOAD) {

            synchronized (SESSION_LOCK) {
                gallerySessionActive = true;
            }

            refreshSdCardList(
                    generation,
                    mediaManager,
                    callback
            );

            return;
        }

        camera.setMode(
                SettingsDefinitions.CameraMode.MEDIA_DOWNLOAD,
                new CommonCallbacks.CompletionCallback() {

                    @Override
                    public void onResult(
                            DJIError error
                    ) {

                        if (!isGenerationCurrent(
                                generation
                        )) {
                            return;
                        }

                        if (error != null) {

                            clearSessionIfCurrent(
                                    generation
                            );

                            callback.onError(
                                    "Impossible d'ouvrir le mode Media Download : "
                                            + safeErrorDescription(
                                            error
                                    )
                            );

                            return;
                        }

                        synchronized (SESSION_LOCK) {

                            if (generation
                                    != sessionGeneration) {
                                return;
                            }

                            gallerySessionActive = true;
                        }

                        refreshSdCardList(
                                generation,
                                mediaManager,
                                callback
                        );
                    }
                }
        );
    }

    private static void refreshSdCardList(
            int generation,
            MediaManager mediaManager,
            Callback callback
    ) {

        if (!isGenerationCurrent(
                generation
        )) {
            return;
        }

        mediaManager.refreshFileListOfStorageLocation(
                SettingsDefinitions.StorageLocation.SDCARD,
                new CommonCallbacks.CompletionCallback() {

                    @Override
                    public void onResult(
                            DJIError error
                    ) {

                        if (!isGenerationCurrent(
                                generation
                        )) {
                            return;
                        }

                        if (error != null) {

                            callback.onError(
                                    "Échec du rafraîchissement de la carte SD : "
                                            + safeErrorDescription(
                                            error
                                    )
                            );

                            return;
                        }

                        List<MediaFile> snapshot =
                                mediaManager
                                        .getSDCardFileListSnapshot();

                        List<MediaFile> result =
                                snapshot == null
                                        ? new ArrayList<>()
                                        : new ArrayList<>(
                                        snapshot
                                );

                        Collections.sort(
                                result,
                                new Comparator<MediaFile>() {

                                    @Override
                                    public int compare(
                                            MediaFile first,
                                            MediaFile second
                                    ) {

                                        long firstTime =
                                                first == null
                                                        ? 0L
                                                        : first
                                                        .getTimeCreated();

                                        long secondTime =
                                                second == null
                                                        ? 0L
                                                        : second
                                                        .getTimeCreated();

                                        return Long.compare(
                                                secondTime,
                                                firstTime
                                        );
                                    }
                                }
                        );

                        callback.onSuccess(
                                result
                        );
                    }
                }
        );
    }

    /**
     * Télécharge les miniatures une par une.
     *
     * Aucun fichier original n'est téléchargé ici.
     */
    public static void fetchThumbnailsSequentially(
            List<MediaFile> files,
            ThumbnailBatchCallback callback
    ) {

        if (callback == null) {
            return;
        }

        final List<MediaFile> safeFiles =
                files == null
                        ? new ArrayList<>()
                        : new ArrayList<>(
                        files
                );

        final int generation;

        synchronized (SESSION_LOCK) {

            if (!gallerySessionActive
                    || sessionMediaManager == null
                    || sessionCamera == null) {

                callback.onFinished(
                        safeFiles.size(),
                        safeFiles.size()
                );

                return;
            }

            generation = sessionGeneration;
        }

        fetchNextThumbnail(
                generation,
                safeFiles,
                0,
                0,
                callback
        );
    }

    private static void fetchNextThumbnail(
            int generation,
            List<MediaFile> files,
            int startIndex,
            int failedCount,
            ThumbnailBatchCallback callback
    ) {

        if (!isGenerationCurrent(
                generation
        )) {

            callback.onFinished(
                    files.size(),
                    failedCount
            );

            return;
        }

        int index = startIndex;
        int failures = failedCount;

        while (index < files.size()) {

            MediaFile cachedFile =
                    files.get(
                            index
                    );

            Bitmap thumbnail =
                    cachedFile == null
                            ? null
                            : cachedFile
                            .getThumbnail();

            if (thumbnail == null) {
                break;
            }

            callback.onProgress(
                    index + 1,
                    files.size(),
                    cachedFile,
                    true,
                    null
            );

            index++;
        }

        if (index >= files.size()) {

            callback.onFinished(
                    files.size(),
                    failures
            );

            return;
        }

        final int currentIndex = index;
        final int currentFailures = failures;

        final MediaFile file =
                files.get(
                        currentIndex
                );

        if (file == null) {

            callback.onProgress(
                    currentIndex + 1,
                    files.size(),
                    null,
                    false,
                    "MediaFile null"
            );

            fetchNextThumbnail(
                    generation,
                    files,
                    currentIndex + 1,
                    currentFailures + 1,
                    callback
            );

            return;
        }

        file.fetchThumbnail(
                new CommonCallbacks.CompletionCallback() {

                    @Override
                    public void onResult(
                            DJIError error
                    ) {

                        if (!isGenerationCurrent(
                                generation
                        )) {

                            callback.onFinished(
                                    files.size(),
                                    currentFailures
                            );

                            return;
                        }

                        final boolean success =
                                error == null
                                        && file
                                        .getThumbnail()
                                        != null;

                        final int nextFailures =
                                success
                                        ? currentFailures
                                        : currentFailures + 1;

                        callback.onProgress(
                                currentIndex + 1,
                                files.size(),
                                file,
                                success,
                                success
                                        ? null
                                        : safeErrorDescription(
                                        error
                                )
                        );

                        fetchNextThumbnail(
                                generation,
                                files,
                                currentIndex + 1,
                                nextFailures,
                                callback
                        );
                    }
                }
        );
    }

    /**
     * Sélectionne une photo déjà issue de la liste MediaManager.
     * L'objet reste valide tant que la session galerie reste ouverte.
     */
    public static void selectPreviewFile(
            MediaFile file
    ) {

        synchronized (SESSION_LOCK) {
            selectedPreviewFile = file;
        }
    }

    public static MediaFile getSelectedPreviewFile() {

        synchronized (SESSION_LOCK) {
            return selectedPreviewFile;
        }
    }

    /**
     * Télécharge uniquement la preview DJI (~960 x 540), jamais l'original.
     */
    public static void fetchPreview(
            MediaFile file,
            PreviewCallback callback
    ) {

        if (callback == null) {
            return;
        }

        if (file == null) {
            callback.onError("Photo introuvable.");
            return;
        }

        final int generation;

        synchronized (SESSION_LOCK) {

            if (!gallerySessionActive
                    || sessionCamera == null
                    || sessionMediaManager == null) {

                callback.onError(
                        "La session média DJI n'est plus active. Retournez à la galerie."
                );
                return;
            }

            generation = sessionGeneration;
        }

        Bitmap cachedPreview = file.getPreview();

        if (cachedPreview != null) {
            callback.onSuccess(cachedPreview);
            return;
        }

        file.fetchPreview(
                new CommonCallbacks.CompletionCallback() {

                    @Override
                    public void onResult(
                            DJIError error
                    ) {

                        if (!isGenerationCurrent(generation)) {
                            callback.onError("La session média DJI a été fermée.");
                            return;
                        }

                        if (error != null) {
                            callback.onError(
                                    "Échec du chargement de la preview : "
                                            + safeErrorDescription(error)
                            );
                            return;
                        }

                        Bitmap preview = file.getPreview();

                        if (preview == null) {
                            callback.onError(
                                    "DJI n'a retourné aucune preview pour cette photo."
                            );
                            return;
                        }

                        callback.onSuccess(preview);
                    }
                }
        );
    }


    /**
     * ETAPE 5 :
     * télécharge UNE image originale dans le cache privé de l'application.
     *
     * Le fichier est enregistré sous :
     * cacheDir/drone_upload/<nom original>
     *
     * Aucun stockage permanent n'est réalisé ici.
     */
    public static void downloadOriginalToCache(
            Context context,
            MediaFile file,
            OriginalDownloadCallback callback
    ) {

        if (callback == null) {
            return;
        }

        if (context == null) {
            callback.onError(
                    "Contexte Android indisponible."
            );
            return;
        }

        if (file == null) {
            callback.onError(
                    "Photo introuvable."
            );
            return;
        }

        final int generation;

        synchronized (SESSION_LOCK) {

            if (!gallerySessionActive
                    || sessionCamera == null
                    || sessionMediaManager == null) {

                callback.onError(
                        "La session média DJI n'est plus active. Retournez à la galerie."
                );
                return;
            }

            generation = sessionGeneration;
        }

        final File destinationDirectory =
                new File(
                        context.getCacheDir(),
                        "drone_upload"
                );

        if (!destinationDirectory.exists()
                && !destinationDirectory.mkdirs()) {

            callback.onError(
                    "Impossible de créer le dossier temporaire d'upload."
            );
            return;
        }

        String originalName =
                file.getFileName();

        String baseName =
                stripExtension(
                        originalName
                );

        if (baseName == null
                || baseName.trim().isEmpty()) {

            baseName =
                    "drone_photo_"
                            + file.getIndex();
        }

        final String expectedFileName =
                originalName;

        callback.onStart();

        file.fetchFileData(
                destinationDirectory,
                baseName,
                new DownloadListener<String>() {

                    @Override
                    public void onStart() {
                        // callback.onStart() a déjà été appelé.
                    }

                    @Override
                    public void onRateUpdate(
                            long total,
                            long current,
                            long perSize
                    ) {
                        // Le progrès utile est transmis par onProgress().
                    }

                    @Override
                    public void onRealtimeDataUpdate(
                            byte[] data,
                            long position,
                            boolean isLastPack
                    ) {
                        // fetchFileData écrit directement sur disque.
                    }

                    @Override
                    public void onProgress(
                            long total,
                            long current
                    ) {

                        if (!isGenerationCurrent(
                                generation
                        )) {
                            return;
                        }

                        callback.onProgress(
                                total,
                                current
                        );
                    }

                    @Override
                    public void onSuccess(
                            String returnedPath
                    ) {

                        if (!isGenerationCurrent(
                                generation
                        )) {

                            callback.onError(
                                    "La session média DJI a été fermée pendant le téléchargement."
                            );
                            return;
                        }

                        File downloadedFile =
                                resolveDownloadedFile(
                                        destinationDirectory,
                                        expectedFileName,
                                        returnedPath
                                );

                        if (downloadedFile == null
                                || !downloadedFile.exists()
                                || !downloadedFile.isFile()) {

                            callback.onError(
                                    "Le téléchargement DJI est terminé, mais le fichier temporaire est introuvable."
                            );
                            return;
                        }

                        callback.onSuccess(
                                downloadedFile
                        );
                    }

                    @Override
                    public void onFailure(
                            DJIError error
                    ) {

                        callback.onError(
                                "Échec du téléchargement de l'original : "
                                        + safeErrorDescription(
                                        error
                                )
                        );
                    }
                }
        );
    }

    public static boolean deleteTemporaryOriginal(
            File file
    ) {

        if (file == null
                || !file.exists()) {

            return true;
        }

        try {
            return file.delete();

        } catch (Exception ignored) {
            return false;
        }
    }

    private static File resolveDownloadedFile(
            File destinationDirectory,
            String expectedFileName,
            String returnedPath
    ) {

        if (returnedPath != null
                && !returnedPath.trim().isEmpty()) {

            File returned =
                    new File(
                            returnedPath
                    );

            if (returned.exists()
                    && returned.isFile()) {

                return returned;
            }

            File relativeReturned =
                    new File(
                            destinationDirectory,
                            returnedPath
                    );

            if (relativeReturned.exists()
                    && relativeReturned.isFile()) {

                return relativeReturned;
            }
        }

        if (expectedFileName != null
                && !expectedFileName.trim().isEmpty()) {

            File expected =
                    new File(
                            destinationDirectory,
                            expectedFileName
                    );

            if (expected.exists()
                    && expected.isFile()) {

                return expected;
            }
        }

        File[] files =
                destinationDirectory.listFiles();

        if (files == null
                || files.length == 0) {

            return null;
        }

        File newest =
                null;

        for (File candidate : files) {

            if (candidate == null
                    || !candidate.isFile()) {
                continue;
            }

            if (newest == null
                    || candidate.lastModified()
                    > newest.lastModified()) {

                newest =
                        candidate;
            }
        }

        return newest;
    }

    private static String stripExtension(
            String fileName
    ) {

        if (fileName == null) {
            return null;
        }

        int dot =
                fileName.lastIndexOf(
                        '.'
                );

        if (dot <= 0) {
            return fileName;
        }

        return fileName.substring(
                0,
                dot
        );
    }

    public static void releasePreview(
            MediaFile file
    ) {

        if (file == null) {
            return;
        }

        try {
            file.resetPreview(null);
        } catch (Exception ignored) {
            // Libération mémoire best-effort.
        }

        synchronized (SESSION_LOCK) {
            if (selectedPreviewFile == file) {
                selectedPreviewFile = null;
            }
        }
    }

    public static void releaseThumbnails(
            List<MediaFile> files
    ) {

        if (files == null) {
            return;
        }

        for (MediaFile file : files) {

            if (file == null) {
                continue;
            }

            try {
                file.resetThumbnail(
                        null
                );

            } catch (Exception ignored) {
                // La fermeture de la galerie ne doit jamais faire planter l'app.
            }
        }
    }

    public static void closeGallerySession(
            CloseCallback callback
    ) {

        final Camera camera;
        final SettingsDefinitions.CameraMode previousMode;

        synchronized (SESSION_LOCK) {

            sessionGeneration++;

            camera = sessionCamera;
            previousMode = modeBeforeGallery;

            sessionCamera = null;
            sessionMediaManager = null;
            modeBeforeGallery = null;
            gallerySessionActive = false;
            selectedPreviewFile = null;
        }

        if (camera == null
                || !camera.isConnected()) {

            if (callback != null) {
                callback.onClosed();
            }

            return;
        }

        SettingsDefinitions.CameraMode targetMode =
                previousMode;

        if (targetMode == null
                || targetMode
                == SettingsDefinitions.CameraMode.UNKNOWN
                || targetMode
                == SettingsDefinitions.CameraMode.MEDIA_DOWNLOAD) {

            targetMode =
                    SettingsDefinitions.CameraMode.SHOOT_PHOTO;
        }

        camera.setMode(
                targetMode,
                new CommonCallbacks.CompletionCallback() {

                    @Override
                    public void onResult(
                            DJIError ignored
                    ) {

                        if (callback != null) {
                            callback.onClosed();
                        }
                    }
                }
        );
    }

    public static boolean isDisplayablePhoto(
            MediaFile file
    ) {

        if (file == null
                || file.getMediaType() == null) {

            return false;
        }

        return file.getMediaType()
                == MediaFile.MediaType.JPEG

                || file.getMediaType()
                == MediaFile.MediaType.TIFF;
    }

    private static boolean isGenerationCurrent(
            int generation
    ) {

        synchronized (SESSION_LOCK) {

            return generation
                    == sessionGeneration;
        }
    }

    private static void clearSessionIfCurrent(
            int generation
    ) {

        synchronized (SESSION_LOCK) {

            if (generation
                    != sessionGeneration) {

                return;
            }

            sessionCamera = null;
            sessionMediaManager = null;
            modeBeforeGallery = null;
            gallerySessionActive = false;
            selectedPreviewFile = null;
        }
    }

    private static Camera getConnectedCamera() {

        DJISDKManager sdkManager =
                DJISDKManager.getInstance();

        if (sdkManager == null) {
            return null;
        }

        BaseProduct product =
                sdkManager.getProduct();

        if (!(product instanceof Aircraft)) {
            return null;
        }

        if (!product.isConnected()) {
            return null;
        }

        Aircraft aircraft =
                (Aircraft) product;

        Camera camera =
                aircraft.getCamera();

        if (camera == null
                || !camera.isConnected()) {

            return null;
        }

        return camera;
    }

    private static String safeErrorDescription(
            DJIError error
    ) {

        if (error == null) {
            return "erreur inconnue";
        }

        String description =
                error.getDescription();

        if (description == null
                || description
                .trim()
                .isEmpty()) {

            return error.toString();
        }

        return description;
    }
}
