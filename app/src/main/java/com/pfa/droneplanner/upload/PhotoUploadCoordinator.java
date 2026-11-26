package com.pfa.droneplanner.upload;

import android.content.Context;

import com.pfa.droneplanner.utils.DronePhotoRepository;
import com.pfa.droneplanner.utils.PhotoGeoLookup;

import java.io.File;

import dji.sdk.media.MediaFile;

public final class PhotoUploadCoordinator {

    private PhotoUploadCoordinator() {
    }

    public enum Stage {
        PREPARING,
        DOWNLOADING_FROM_DRONE,
        UPLOADING_TO_SERVER,
        COMPLETED
    }

    public interface Callback {

        void onStageChanged(
                Stage stage,
                String message
        );

        void onProgress(
                Stage stage,
                int percent
        );

        void onSuccess(
                PhotoUploadResponse response
        );

        void onError(
                String message
        );
    }

    public static void uploadSelectedPhoto(
            Context context,
            MediaFile mediaFile,
            Callback callback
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

        if (mediaFile == null) {

            callback.onError(
                    "Photo DJI non sélectionnée."
            );

            return;
        }

        String photoName =
                mediaFile.getFileName();

        if (photoName == null
                || photoName.trim().isEmpty()) {

            callback.onError(
                    "Nom de la photo DJI indisponible."
            );

            return;
        }

        callback.onStageChanged(
                Stage.PREPARING,
                "Lecture des métadonnées..."
        );

        PhotoGeoLookup.Result lookup =
                PhotoGeoLookup.findByPhotoName(
                        context,
                        photoName
                );

        PhotoUploadMetadata metadata =
                PhotoUploadMetadata.from(
                        lookup,
                        photoName
                );

        if (metadata == null) {

            callback.onError(
                    "Impossible de préparer les métadonnées de la photo."
            );

            return;
        }

        if (metadata.missionId == null
                || metadata.missionId.trim().isEmpty()) {

            callback.onError(
                    "Mission ID introuvable pour "
                            + photoName
                            + ". Vérifiez que cette photo a été référencée "
                            + "par DronePlanner pendant une mission."
            );

            return;
        }

        callback.onStageChanged(
                Stage.DOWNLOADING_FROM_DRONE,
                "Téléchargement temporaire de l'original..."
        );

        DronePhotoRepository.downloadOriginalToCache(
                context,
                mediaFile,
                new DronePhotoRepository.OriginalDownloadCallback() {

                    @Override
                    public void onStart() {

                        callback.onProgress(
                                Stage.DOWNLOADING_FROM_DRONE,
                                0
                        );
                    }

                    @Override
                    public void onProgress(
                            long totalBytes,
                            long currentBytes
                    ) {

                        callback.onProgress(
                                Stage.DOWNLOADING_FROM_DRONE,
                                progressPercent(
                                        totalBytes,
                                        currentBytes
                                )
                        );
                    }

                    @Override
                    public void onSuccess(
                            File file
                    ) {

                        if (file == null
                                || !file.exists()
                                || !file.isFile()) {

                            callback.onError(
                                    "Le fichier original temporaire est introuvable."
                            );

                            return;
                        }

                        if (file.length() <= 0L) {

                            DronePhotoRepository
                                    .deleteTemporaryOriginal(
                                            file
                                    );

                            callback.onError(
                                    "Le fichier original téléchargé est vide."
                            );

                            return;
                        }

                        callback.onStageChanged(
                                Stage.UPLOADING_TO_SERVER,
                                "Envoi vers le serveur..."
                        );

                        PhotoUploadClient client =
                                new PhotoUploadClient();

                        client.upload(
                                file,
                                metadata,
                                new PhotoUploadClient.Callback() {

                                    @Override
                                    public void onProgress(
                                            int percent
                                    ) {

                                        callback.onProgress(
                                                Stage.UPLOADING_TO_SERVER,
                                                percent
                                        );
                                    }

                                    @Override
                                    public void onSuccess(
                                            PhotoUploadResponse response
                                    ) {

                                        DronePhotoRepository
                                                .deleteTemporaryOriginal(
                                                        file
                                                );

                                        callback.onStageChanged(
                                                Stage.COMPLETED,
                                                "Upload terminé."
                                        );

                                        callback.onSuccess(
                                                response
                                        );
                                    }

                                    @Override
                                    public void onError(
                                            String message
                                    ) {

                                        DronePhotoRepository
                                                .deleteTemporaryOriginal(
                                                        file
                                                );

                                        callback.onError(
                                                message == null
                                                        || message.trim().isEmpty()
                                                        ? "Échec de l'upload vers le serveur."
                                                        : message
                                        );
                                    }
                                }
                        );
                    }

                    @Override
                    public void onError(
                            String message
                    ) {

                        callback.onError(
                                message == null
                                        || message.trim().isEmpty()
                                        ? "Échec du téléchargement de l'original DJI."
                                        : message
                        );
                    }
                }
        );
    }

    private static int progressPercent(
            long total,
            long current
    ) {

        if (total <= 0L) {
            return 0;
        }

        long safeCurrent =
                Math.max(
                        0L,
                        Math.min(
                                current,
                                total
                        )
                );

        return (int) Math.max(
                0L,
                Math.min(
                        100L,
                        safeCurrent * 100L / total
                )
        );
    }
}