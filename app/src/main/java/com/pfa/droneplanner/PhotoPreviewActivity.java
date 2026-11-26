package com.pfa.droneplanner;

import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.pfa.droneplanner.upload.PhotoUploadCoordinator;
import com.pfa.droneplanner.upload.PhotoUploadResponse;
import com.pfa.droneplanner.utils.DronePhotoRepository;
import com.pfa.droneplanner.utils.PhotoGeoLookup;

import java.io.File;
import java.util.Locale;

import dji.sdk.media.MediaFile;

/**
 * Écran de visualisation d'une photo DJI.
 *
 * Fonctions :
 * - preview légère ;
 * - métadonnées GPS / waypoint ;
 * - téléchargement temporaire de l'original ;
 * - upload de l'original vers le serveur.
 */
public class PhotoPreviewActivity
        extends AppCompatActivity {

    private TextView tvPreviewTitle;
    private TextView tvPreviewStatus;
    private TextView tvGeoMetadata;
    private TextView tvOriginalStatus;

    private ImageView imgPhotoPreview;

    private ProgressBar progressPreview;
    private ProgressBar progressOriginal;

    private Button btnDownloadOriginal;
    private Button btnUploadPhoto;

    private MediaFile selectedFile;
    private File temporaryOriginal;

    @Override
    protected void onCreate(
            Bundle savedInstanceState
    ) {

        super.onCreate(savedInstanceState);

        setContentView(
                R.layout.activity_photo_preview
        );

        bindViews();
        loadGeoMetadata();
        loadPreview();
    }

    private void bindViews() {

        tvPreviewTitle =
                findViewById(
                        R.id.tv_preview_title
                );

        tvPreviewStatus =
                findViewById(
                        R.id.tv_preview_status
                );

        tvGeoMetadata =
                findViewById(
                        R.id.tv_geo_metadata
                );

        tvOriginalStatus =
                findViewById(
                        R.id.tv_original_status
                );

        imgPhotoPreview =
                findViewById(
                        R.id.img_photo_preview
                );

        progressPreview =
                findViewById(
                        R.id.progress_preview
                );

        progressOriginal =
                findViewById(
                        R.id.progress_original
                );

        btnDownloadOriginal =
                findViewById(
                        R.id.btn_download_original
                );

        btnUploadPhoto =
                findViewById(
                        R.id.btn_upload_photo
                );

        View btnBack =
                findViewById(
                        R.id.btn_preview_back
                );

        if (btnBack != null) {

            btnBack.setOnClickListener(
                    view -> finish()
            );
        }

        if (btnDownloadOriginal != null) {

            btnDownloadOriginal.setOnClickListener(
                    view -> downloadOriginal()
            );
        }

        if (btnUploadPhoto != null) {

            btnUploadPhoto.setOnClickListener(
                    view -> uploadSelectedPhoto()
            );
        }
    }

    private String getPhotoName() {

        return getIntent()
                .getStringExtra(
                        "photo_name"
                );
    }

    private void loadGeoMetadata() {

        String photoName =
                getPhotoName();

        PhotoGeoLookup.Result metadata =
                PhotoGeoLookup.findByPhotoName(
                        this,
                        photoName
                );

        if (metadata == null) {

            tvGeoMetadata.setText(
                    "Référencement : aucune métadonnée correspondante trouvée."
            );

            return;
        }

        StringBuilder builder =
                new StringBuilder();

        builder.append(
                "Référencement"
        );

        if (metadata.globalWaypointIndex != null) {

            builder.append(
                    "\nWaypoint global : "
            ).append(
                    metadata.globalWaypointIndex
            );

        } else if (metadata.localWaypointIndex != null) {

            builder.append(
                    "\nWaypoint local : "
            ).append(
                    metadata.localWaypointIndex
            );

        } else {

            builder.append(
                    "\nWaypoint : non disponible"
            );
        }

        if (metadata.hasActualGps()) {

            builder.append(
                    String.format(
                            Locale.US,
                            "\nLatitude : %.7f"
                                    + "\nLongitude : %.7f",
                            metadata.latitude,
                            metadata.longitude
                    )
            );

            if (metadata.altitude != null) {

                builder.append(
                        String.format(
                                Locale.US,
                                "\nAltitude : %.2f m",
                                metadata.altitude
                        )
                );
            }

        } else {

            builder.append(
                    "\nGPS : position réelle indisponible"
            );
        }

        if (metadata.associationStatus != null
                && !metadata.associationStatus.trim().isEmpty()) {

            builder.append(
                    "\nAssociation : "
            ).append(
                    metadata.associationStatus
            );
        }

        if (metadata.gpsSource != null
                && !metadata.gpsSource.trim().isEmpty()) {

            builder.append(
                    "\nSource GPS : "
            ).append(
                    metadata.gpsSource
            );
        }

        tvGeoMetadata.setText(
                builder.toString()
        );
    }

    private void loadPreview() {

        String photoName =
                getPhotoName();

        tvPreviewTitle.setText(
                photoName == null
                        || photoName.trim().isEmpty()
                        ? "Photo du drone"
                        : photoName
        );

        progressPreview.setVisibility(
                View.VISIBLE
        );

        imgPhotoPreview.setVisibility(
                View.GONE
        );

        tvPreviewStatus.setVisibility(
                View.VISIBLE
        );

        tvPreviewStatus.setText(
                "Chargement de la preview..."
        );

        btnDownloadOriginal.setEnabled(
                false
        );

        btnUploadPhoto.setEnabled(
                false
        );

        selectedFile =
                DronePhotoRepository
                        .getSelectedPreviewFile();

        if (selectedFile == null) {

            showPreviewError(
                    "La photo sélectionnée n'est plus disponible. "
                            + "Retournez à la galerie et réessayez."
            );

            return;
        }

        DronePhotoRepository.fetchPreview(
                selectedFile,
                new DronePhotoRepository.PreviewCallback() {

                    @Override
                    public void onSuccess(
                            Bitmap preview
                    ) {

                        runOnUiThread(
                                () -> {

                                    if (!canUpdateUi()) {
                                        return;
                                    }

                                    progressPreview.setVisibility(
                                            View.GONE
                                    );

                                    tvPreviewStatus.setVisibility(
                                            View.GONE
                                    );

                                    if (preview != null) {

                                        imgPhotoPreview.setVisibility(
                                                View.VISIBLE
                                        );

                                        imgPhotoPreview.setImageBitmap(
                                                preview
                                        );

                                    } else {

                                        imgPhotoPreview.setVisibility(
                                                View.GONE
                                        );

                                        tvPreviewStatus.setVisibility(
                                                View.VISIBLE
                                        );

                                        tvPreviewStatus.setText(
                                                "Preview DJI indisponible."
                                        );
                                    }

                                    btnDownloadOriginal.setEnabled(
                                            true
                                    );

                                    btnUploadPhoto.setEnabled(
                                            true
                                    );
                                }
                        );
                    }

                    @Override
                    public void onError(
                            String message
                    ) {

                        runOnUiThread(
                                () -> {

                                    if (!canUpdateUi()) {
                                        return;
                                    }

                                    showPreviewError(
                                            message
                                    );

                                    btnDownloadOriginal.setEnabled(
                                            false
                                    );

                                    btnUploadPhoto.setEnabled(
                                            false
                                    );
                                }
                        );
                    }
                }
        );
    }

    private void downloadOriginal() {

        if (selectedFile == null) {

            tvOriginalStatus.setVisibility(
                    View.VISIBLE
            );

            tvOriginalStatus.setText(
                    "Photo DJI indisponible."
            );

            return;
        }

        btnDownloadOriginal.setEnabled(
                false
        );

        btnUploadPhoto.setEnabled(
                false
        );

        progressOriginal.setVisibility(
                View.VISIBLE
        );

        progressOriginal.setIndeterminate(
                true
        );

        tvOriginalStatus.setVisibility(
                View.VISIBLE
        );

        tvOriginalStatus.setText(
                "Préparation du téléchargement original..."
        );

        DronePhotoRepository.downloadOriginalToCache(
                this,
                selectedFile,
                new DronePhotoRepository.OriginalDownloadCallback() {

                    @Override
                    public void onStart() {

                        runOnUiThread(
                                () -> {

                                    if (!canUpdateUi()) {
                                        return;
                                    }

                                    tvOriginalStatus.setText(
                                            "Téléchargement de l'original..."
                                    );
                                }
                        );
                    }

                    @Override
                    public void onProgress(
                            long totalBytes,
                            long currentBytes
                    ) {

                        runOnUiThread(
                                () -> {

                                    if (!canUpdateUi()) {
                                        return;
                                    }

                                    if (totalBytes <= 0L) {
                                        return;
                                    }

                                    int percent =
                                            (int) Math.max(
                                                    0L,
                                                    Math.min(
                                                            100L,
                                                            currentBytes
                                                                    * 100L
                                                                    / totalBytes
                                                    )
                                            );

                                    progressOriginal.setIndeterminate(
                                            false
                                    );

                                    progressOriginal.setMax(
                                            100
                                    );

                                    progressOriginal.setProgress(
                                            percent
                                    );

                                    tvOriginalStatus.setText(
                                            "Téléchargement original : "
                                                    + percent
                                                    + " %"
                                    );
                                }
                        );
                    }

                    @Override
                    public void onSuccess(
                            File file
                    ) {

                        runOnUiThread(
                                () -> {

                                    if (!canUpdateUi()) {
                                        return;
                                    }

                                    progressOriginal.setVisibility(
                                            View.GONE
                                    );

                                    btnDownloadOriginal.setEnabled(
                                            true
                                    );

                                    btnUploadPhoto.setEnabled(
                                            true
                                    );

                                    if (file == null
                                            || !file.exists()) {

                                        temporaryOriginal =
                                                null;

                                        tvOriginalStatus.setText(
                                                "Le fichier original temporaire est introuvable."
                                        );

                                        return;
                                    }

                                    temporaryOriginal =
                                            file;

                                    tvOriginalStatus.setText(
                                            "Original temporaire prêt : "
                                                    + file.getName()
                                                    + "\nTaille : "
                                                    + formatBytes(
                                                    file.length()
                                            )
                                                    + "\nIl sera supprimé automatiquement "
                                                    + "en quittant cet écran."
                                    );
                                }
                        );
                    }

                    @Override
                    public void onError(
                            String message
                    ) {

                        runOnUiThread(
                                () -> {

                                    if (!canUpdateUi()) {
                                        return;
                                    }

                                    progressOriginal.setVisibility(
                                            View.GONE
                                    );

                                    btnDownloadOriginal.setEnabled(
                                            true
                                    );

                                    btnUploadPhoto.setEnabled(
                                            true
                                    );

                                    tvOriginalStatus.setText(
                                            message == null
                                                    || message.trim().isEmpty()
                                                    ? "Échec du téléchargement original."
                                                    : message
                                    );
                                }
                        );
                    }
                }
        );
    }

    private void uploadSelectedPhoto() {

        if (selectedFile == null) {

            tvOriginalStatus.setVisibility(
                    View.VISIBLE
            );

            tvOriginalStatus.setText(
                    "Photo DJI indisponible."
            );

            return;
        }

        btnUploadPhoto.setEnabled(
                false
        );

        btnDownloadOriginal.setEnabled(
                false
        );

        progressOriginal.setVisibility(
                View.VISIBLE
        );

        progressOriginal.setIndeterminate(
                true
        );

        tvOriginalStatus.setVisibility(
                View.VISIBLE
        );

        tvOriginalStatus.setText(
                "Préparation de l'upload..."
        );

        PhotoUploadCoordinator.uploadSelectedPhoto(
                this,
                selectedFile,
                new PhotoUploadCoordinator.Callback() {

                    @Override
                    public void onStageChanged(
                            PhotoUploadCoordinator.Stage stage,
                            String message
                    ) {

                        runOnUiThread(
                                () -> {

                                    if (!canUpdateUi()) {
                                        return;
                                    }

                                    if (message != null
                                            && !message.trim().isEmpty()) {

                                        tvOriginalStatus.setText(
                                                message
                                        );
                                    }
                                }
                        );
                    }

                    @Override
                    public void onProgress(
                            PhotoUploadCoordinator.Stage stage,
                            int percent
                    ) {

                        runOnUiThread(
                                () -> {

                                    if (!canUpdateUi()) {
                                        return;
                                    }

                                    int safePercent =
                                            Math.max(
                                                    0,
                                                    Math.min(
                                                            100,
                                                            percent
                                                    )
                                            );

                                    progressOriginal.setVisibility(
                                            View.VISIBLE
                                    );

                                    progressOriginal.setIndeterminate(
                                            false
                                    );

                                    progressOriginal.setMax(
                                            100
                                    );

                                    progressOriginal.setProgress(
                                            safePercent
                                    );

                                    String action;

                                    if (stage
                                            == PhotoUploadCoordinator.Stage
                                            .DOWNLOADING_FROM_DRONE) {

                                        action =
                                                "Téléchargement depuis le drone";

                                    } else if (stage
                                            == PhotoUploadCoordinator.Stage
                                            .UPLOADING_TO_SERVER) {

                                        action =
                                                "Envoi vers le serveur";

                                    } else {

                                        action =
                                                "Préparation";
                                    }

                                    tvOriginalStatus.setText(
                                            action
                                                    + " : "
                                                    + safePercent
                                                    + " %"
                                    );
                                }
                        );
                    }

                    @Override
                    public void onSuccess(
                            PhotoUploadResponse response
                    ) {

                        runOnUiThread(
                                () -> {

                                    if (!canUpdateUi()) {
                                        return;
                                    }

                                    progressOriginal.setVisibility(
                                            View.GONE
                                    );

                                    btnUploadPhoto.setEnabled(
                                            true
                                    );

                                    btnDownloadOriginal.setEnabled(
                                            true
                                    );

                                    if (temporaryOriginal != null
                                            && !temporaryOriginal.exists()) {

                                        temporaryOriginal =
                                                null;
                                    }

                                    if (response == null) {

                                        tvOriginalStatus.setText(
                                                "Photo envoyée avec succès."
                                        );

                                        return;
                                    }

                                    String uploadId =
                                            response.uploadId;

                                    if (uploadId == null
                                            || uploadId.trim().isEmpty()) {

                                        tvOriginalStatus.setText(
                                                "Photo envoyée avec succès."
                                        );

                                    } else {

                                        tvOriginalStatus.setText(
                                                "Photo envoyée avec succès."
                                                        + "\nUpload ID : "
                                                        + uploadId
                                        );
                                    }
                                }
                        );
                    }

                    @Override
                    public void onError(
                            String message
                    ) {

                        runOnUiThread(
                                () -> {

                                    if (!canUpdateUi()) {
                                        return;
                                    }

                                    progressOriginal.setVisibility(
                                            View.GONE
                                    );

                                    btnUploadPhoto.setEnabled(
                                            true
                                    );

                                    btnDownloadOriginal.setEnabled(
                                            true
                                    );

                                    tvOriginalStatus.setText(
                                            message == null
                                                    || message.trim().isEmpty()
                                                    ? "Échec de l'upload."
                                                    : message
                                    );
                                }
                        );
                    }
                }
        );
    }

    private void showPreviewError(
            String message
    ) {

        progressPreview.setVisibility(
                View.GONE
        );

        imgPhotoPreview.setVisibility(
                View.GONE
        );

        tvPreviewStatus.setVisibility(
                View.VISIBLE
        );

        tvPreviewStatus.setText(
                message == null
                        || message.trim().isEmpty()
                        ? "Impossible de charger la preview."
                        : message
        );
    }

    private String formatBytes(
            long bytes
    ) {

        if (bytes < 1024L) {

            return bytes
                    + " o";
        }

        double kb =
                bytes / 1024.0;

        if (kb < 1024.0) {

            return String.format(
                    Locale.US,
                    "%.1f Ko",
                    kb
            );
        }

        double mb =
                kb / 1024.0;

        return String.format(
                Locale.US,
                "%.2f Mo",
                mb
        );
    }

    private boolean canUpdateUi() {

        return !isFinishing()
                && !isDestroyed();
    }

    @Override
    protected void onDestroy() {

        if (temporaryOriginal != null) {

            DronePhotoRepository
                    .deleteTemporaryOriginal(
                            temporaryOriginal
                    );

            temporaryOriginal =
                    null;
        }

        if (selectedFile != null) {

            DronePhotoRepository.releasePreview(
                    selectedFile
            );

            selectedFile =
                    null;
        }

        super.onDestroy();
    }
}