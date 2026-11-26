package com.pfa.droneplanner;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.GridView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.pfa.droneplanner.ui.PhotoGalleryAdapter;
import com.pfa.droneplanner.utils.DronePhotoRepository;

import java.util.ArrayList;
import java.util.List;

import dji.sdk.media.MediaFile;

/**
 * Galerie légère des photos présentes sur la carte SD du drone.
 *
 * Cette Activity :
 * - ne télécharge PAS les JPEG originaux ;
 * - charge seulement les thumbnails DJI ;
 * - garde la caméra en MEDIA_DOWNLOAD pendant la consultation ;
 * - restaure le mode caméra à la fermeture.
 */
public class PhotoGalleryActivity
        extends AppCompatActivity {

    private TextView tvGalleryTitle;
    private TextView tvGalleryStatus;
    private TextView tvGalleryCount;
    private ProgressBar progressGallery;
    private GridView gridPhotos;

    private final List<MediaFile> photoFiles =
            new ArrayList<>();

    private PhotoGalleryAdapter adapter;

    private boolean thumbnailsFinished = false;

    @Override
    protected void onCreate(
            Bundle savedInstanceState
    ) {

        super.onCreate(
                savedInstanceState
        );

        setContentView(
                R.layout.activity_photo_gallery
        );

        bindViews();
        configureUi();
        loadDronePhotos();
    }

    private void bindViews() {

        tvGalleryTitle =
                findViewById(
                        R.id.tv_gallery_title
                );

        tvGalleryStatus =
                findViewById(
                        R.id.tv_gallery_status
                );

        tvGalleryCount =
                findViewById(
                        R.id.tv_gallery_count
                );

        progressGallery =
                findViewById(
                        R.id.progress_gallery
                );

        gridPhotos =
                findViewById(
                        R.id.grid_photos
                );

        View btnBack =
                findViewById(
                        R.id.btn_gallery_back
                );

        if (btnBack != null) {

            btnBack.setOnClickListener(
                    v -> finish()
            );
        }
    }

    private void configureUi() {

        adapter =
                new PhotoGalleryAdapter(
                        this,
                        photoFiles
                );

        gridPhotos.setAdapter(
                adapter
        );

        gridPhotos.setOnItemClickListener(
                (parent, view, position, id) ->
                        onPhotoClicked(position)
        );

        tvGalleryTitle.setText(
                "Photos du drone"
        );

        tvGalleryCount.setText(
                "0 photo"
        );

        showLoading(
                "Connexion à la caméra..."
        );
    }

    private void loadDronePhotos() {

        DronePhotoRepository.openGallerySession(
                new DronePhotoRepository.Callback() {

                    @Override
                    public void onSuccess(
                            List<MediaFile> files
                    ) {

                        runOnUiThread(
                                () -> handleMediaList(
                                        files
                                )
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

                                    showError(
                                            message
                                    );
                                }
                        );
                    }
                }
        );
    }

    private void handleMediaList(
            List<MediaFile> files
    ) {

        if (!canUpdateUi()) {
            return;
        }

        photoFiles.clear();
        thumbnailsFinished = false;

        if (files != null) {

            for (MediaFile file : files) {

                if (DronePhotoRepository
                        .isDisplayablePhoto(
                                file
                        )) {

                    photoFiles.add(
                            file
                    );
                }
            }
        }

        adapter.notifyDataSetChanged();

        final int total =
                photoFiles.size();

        tvGalleryCount.setText(
                total == 1
                        ? "1 photo"
                        : total + " photos"
        );

        if (total == 0) {

            progressGallery.setVisibility(
                    View.GONE
            );

            tvGalleryStatus.setVisibility(
                    View.VISIBLE
            );

            tvGalleryStatus.setText(
                    "Aucune image JPEG/TIFF trouvée sur la carte SD."
            );

            gridPhotos.setVisibility(
                    View.GONE
            );

            return;
        }

        gridPhotos.setVisibility(
                View.VISIBLE
        );

        progressGallery.setVisibility(
                View.VISIBLE
        );

        tvGalleryStatus.setVisibility(
                View.VISIBLE
        );

        tvGalleryStatus.setText(
                "Chargement des miniatures : 0 / "
                        + total
        );

        DronePhotoRepository
                .fetchThumbnailsSequentially(
                        photoFiles,
                        new DronePhotoRepository
                                .ThumbnailBatchCallback() {

                            @Override
                            public void onProgress(
                                    int completed,
                                    int totalCount,
                                    MediaFile file,
                                    boolean success,
                                    String errorMessage
                            ) {

                                runOnUiThread(
                                        () -> {

                                            if (!canUpdateUi()) {
                                                return;
                                            }

                                            adapter
                                                    .notifyDataSetChanged();

                                            tvGalleryStatus.setText(
                                                    "Chargement des miniatures : "
                                                            + completed
                                                            + " / "
                                                            + totalCount
                                            );
                                        }
                                );
                            }

                            @Override
                            public void onFinished(
                                    int totalCount,
                                    int failed
                            ) {

                                runOnUiThread(
                                        () -> {

                                            if (!canUpdateUi()) {
                                                return;
                                            }

                                            thumbnailsFinished = true;

                                            progressGallery
                                                    .setVisibility(
                                                            View.GONE
                                                    );

                                            adapter
                                                    .notifyDataSetChanged();

                                            if (failed <= 0) {

                                                tvGalleryStatus
                                                        .setText(
                                                                "Miniatures chargées — touchez une photo pour l'ouvrir."
                                                        );

                                            } else {

                                                tvGalleryStatus
                                                        .setText(
                                                                "Miniatures chargées : "
                                                                        + (totalCount - failed)
                                                                        + " / "
                                                                        + totalCount
                                                                        + " — "
                                                                        + failed
                                                                        + " échec(s) — touchez une photo disponible."
                                                        );
                                            }
                                        }
                                );
                            }
                        }
                );
    }

    private void onPhotoClicked(
            int position
    ) {

        if (!canUpdateUi()) {
            return;
        }

        if (!thumbnailsFinished) {

            Toast.makeText(
                    this,
                    "Attendez la fin du chargement des miniatures.",
                    Toast.LENGTH_SHORT
            ).show();

            return;
        }

        if (position < 0
                || position >= photoFiles.size()) {
            return;
        }

        MediaFile file = photoFiles.get(position);

        if (file == null) {
            return;
        }

        DronePhotoRepository.selectPreviewFile(file);

        Intent intent =
                new Intent(
                        this,
                        PhotoPreviewActivity.class
                );

        intent.putExtra(
                "photo_name",
                file.getFileName()
        );

        startActivity(intent);
    }

    private void showLoading(
            String message
    ) {

        if (!canUpdateUi()) {
            return;
        }

        progressGallery.setVisibility(
                View.VISIBLE
        );

        tvGalleryStatus.setVisibility(
                View.VISIBLE
        );

        tvGalleryStatus.setText(
                message
        );

        gridPhotos.setVisibility(
                View.GONE
        );
    }

    private void showError(
            String message
    ) {

        progressGallery.setVisibility(
                View.GONE
        );

        gridPhotos.setVisibility(
                View.GONE
        );

        tvGalleryStatus.setVisibility(
                View.VISIBLE
        );

        String safeMessage =
                message == null
                        || message.trim().isEmpty()
                        ? "Impossible de lire les photos du drone."
                        : message;

        tvGalleryStatus.setText(
                safeMessage
        );
    }

    private boolean canUpdateUi() {

        return !isFinishing()
                && !isDestroyed();
    }

    @Override
    protected void onDestroy() {

        DronePhotoRepository.releaseThumbnails(
                photoFiles
        );

        DronePhotoRepository
                .closeGallerySession(
                        null
                );

        super.onDestroy();
    }
}
