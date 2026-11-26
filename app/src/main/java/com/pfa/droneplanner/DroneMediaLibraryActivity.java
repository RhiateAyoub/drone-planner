package com.pfa.droneplanner;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.util.LruCache;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.pfa.droneplanner.utils.DroneMediaRepository;
import com.pfa.droneplanner.utils.PhotoMissionCatalog;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import dji.sdk.media.MediaFile;

/**
 * Bibliothèque média DJI indépendante de la mission actuellement sélectionnée.
 *
 * - accès à toutes les images de la carte SD ;
 * - regroupement virtuel par missionId ;
 * - dossier "Toutes les photos" ;
 * - dossier "Non classées" ;
 * - historique local visible si le drone est déconnecté.
 */
public class DroneMediaLibraryActivity extends AppCompatActivity {

    private TextView tvStatus;
    private TextView tvBreadcrumb;
    private TextView tvEmpty;
    private ProgressBar progress;
    private Button btnRefresh;
    private Button btnFolders;
    private ListView listFolders;
    private GridView gridPhotos;

    private final DroneMediaRepository repository = new DroneMediaRepository();

    private List<PhotoMissionCatalog.Folder> folders = new ArrayList<>();
    private PhotoGridAdapter photoAdapter;
    private boolean insideFolder = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_drone_media_library);

        bindViews();
        bindActions();
        refreshLibrary();
    }

    private void bindViews() {
        tvStatus = findViewById(R.id.tv_media_library_status);
        tvBreadcrumb = findViewById(R.id.tv_media_library_breadcrumb);
        tvEmpty = findViewById(R.id.tv_media_library_empty);
        progress = findViewById(R.id.progress_media_library);
        btnRefresh = findViewById(R.id.btn_media_refresh);
        btnFolders = findViewById(R.id.btn_media_folders);
        listFolders = findViewById(R.id.list_media_folders);
        gridPhotos = findViewById(R.id.grid_media_photos);
    }

    private void bindActions() {
        btnRefresh.setOnClickListener(v -> refreshLibrary());
        btnFolders.setOnClickListener(v -> showFolders());

        listFolders.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < folders.size()) {
                showFolder(folders.get(position));
            }
        });

        gridPhotos.setOnItemClickListener((parent, view, position, id) -> {
            if (photoAdapter == null) return;
            PhotoMissionCatalog.PhotoEntry entry = photoAdapter.getItem(position);
            if (entry != null) showPreview(entry);
        });
    }

    private void refreshLibrary() {
        setLoading(true);

        tvStatus.setText(
                repository.isDroneConnected()
                        ? getString(R.string.media_status_loading_drone)
                        : getString(R.string.media_status_local_only)
        );

        repository.loadAllPhotos(new DroneMediaRepository.MediaListCallback() {
            @Override
            public void onSuccess(List<MediaFile> photos) {
                folders = PhotoMissionCatalog.build(
                        DroneMediaLibraryActivity.this,
                        photos
                );

                setLoading(false);
                tvStatus.setText(getString(
                        R.string.media_status_connected_count,
                        photos == null ? 0 : photos.size()
                ));
                showFolders();
            }

            @Override
            public void onError(String message) {
                folders = PhotoMissionCatalog.build(
                        DroneMediaLibraryActivity.this,
                        new ArrayList<>()
                );

                setLoading(false);
                tvStatus.setText(getString(
                        R.string.media_status_local_error,
                        message
                ));
                showFolders();
            }
        });
    }

    private void showFolders() {
        insideFolder = false;
        tvBreadcrumb.setText(R.string.media_library_title);
        btnFolders.setVisibility(View.GONE);
        gridPhotos.setVisibility(View.GONE);
        listFolders.setVisibility(View.VISIBLE);
        listFolders.setAdapter(new FolderAdapter(folders));

        boolean empty = folders == null
                || folders.isEmpty()
                || (folders.size() == 1 && folders.get(0).count() == 0);

        tvEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (empty) tvEmpty.setText(R.string.media_empty_library);
    }

    private void showFolder(PhotoMissionCatalog.Folder folder) {
        insideFolder = true;
        tvBreadcrumb.setText(folder.title + " • " + folder.count() + " photo(s)");
        btnFolders.setVisibility(View.VISIBLE);
        listFolders.setVisibility(View.GONE);
        gridPhotos.setVisibility(View.VISIBLE);

        photoAdapter = new PhotoGridAdapter(folder.photos);
        gridPhotos.setAdapter(photoAdapter);

        boolean empty = folder.photos == null || folder.photos.isEmpty();
        tvEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (empty) tvEmpty.setText(R.string.media_empty_folder);
    }

    private void setLoading(boolean loading) {
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        btnRefresh.setEnabled(!loading);
        btnRefresh.setAlpha(loading ? 0.55f : 1f);
    }

    private void showPreview(PhotoMissionCatalog.PhotoEntry entry) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        container.setPadding(p, p, p, p);

        ImageView image = new ImageView(this);
        image.setAdjustViewBounds(true);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImageResource(android.R.drawable.ic_menu_gallery);

        LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(280)
        );
        container.addView(image, imageParams);

        ProgressBar previewProgress = new ProgressBar(this);
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                dp(42),
                dp(42)
        );
        progressParams.gravity = Gravity.CENTER_HORIZONTAL;
        progressParams.topMargin = dp(10);
        container.addView(previewProgress, progressParams);

        TextView info = new TextView(this);
        info.setText(buildInfo(entry));
        info.setTextSize(14f);
        info.setTextColor(ContextCompat.getColor(this, R.color.color_text_primary));

        LinearLayout.LayoutParams infoParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        infoParams.topMargin = dp(14);
        container.addView(info, infoParams);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(entry.fileName())
                .setView(container)
                .setPositiveButton(R.string.media_close, null)
                .create();
        dialog.show();

        if (entry.mediaFile == null) {
            previewProgress.setVisibility(View.GONE);
            Toast.makeText(
                    this,
                    R.string.media_local_only_preview,
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }

        repository.fetchPreview(entry.mediaFile, new DroneMediaRepository.BitmapCallback() {
            @Override
            public void onSuccess(Bitmap bitmap) {
                previewProgress.setVisibility(View.GONE);
                image.setImageBitmap(bitmap);
            }

            @Override
            public void onError(String message) {
                previewProgress.setVisibility(View.GONE);
                Toast.makeText(
                        DroneMediaLibraryActivity.this,
                        getString(R.string.media_preview_error, message),
                        Toast.LENGTH_LONG
                ).show();
            }
        });
    }

    private String buildInfo(PhotoMissionCatalog.PhotoEntry entry) {
        StringBuilder b = new StringBuilder();

        b.append("Fichier : ").append(entry.fileName()).append('\n');
        b.append("Media index : ")
                .append(entry.mediaIndex() >= 0 ? entry.mediaIndex() : "—")
                .append('\n');
        b.append("Disponible sur SD : ")
                .append(entry.isAvailableOnDrone() ? "oui" : "non / historique local")
                .append('\n');

        PhotoMissionCatalog.PhotoMeta m = entry.meta;
        if (m == null) {
            b.append("\nMétadonnées DronePlanner : non classées.");
            return b.toString();
        }

        b.append("Mission : ")
                .append(m.missionId == null || m.missionId.trim().isEmpty()
                        ? "Non classée"
                        : m.missionId)
                .append('\n');

        if (!Double.isNaN(m.latitude) && !Double.isNaN(m.longitude)) {
            b.append(String.format(
                    Locale.FRANCE,
                    "GPS : %.7f, %.7f%n",
                    m.latitude,
                    m.longitude
            ));
        } else {
            b.append("GPS : —\n");
        }

        if (!Double.isNaN(m.altitude)) {
            b.append(String.format(
                    Locale.FRANCE,
                    "Altitude : %.2f m%n",
                    m.altitude
            ));
        } else {
            b.append("Altitude : —\n");
        }

        b.append("Waypoint local : ")
                .append(m.localWaypointIndex >= 0 ? m.localWaypointIndex : "—")
                .append('\n');
        b.append("Waypoint global : ")
                .append(m.globalWaypointIndex >= 0 ? m.globalWaypointIndex : "—")
                .append('\n');
        b.append("Association : ")
                .append(m.associationStatus == null || m.associationStatus.trim().isEmpty()
                        ? "—"
                        : m.associationStatus)
                .append('\n');
        b.append("Source GPS : ")
                .append(m.gpsSource == null || m.gpsSource.trim().isEmpty()
                        ? "—"
                        : m.gpsSource);

        return b.toString();
    }

    @Override
    public void onBackPressed() {
        if (insideFolder) {
            showFolders();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        repository.close();
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class FolderAdapter extends BaseAdapter {
        private final List<PhotoMissionCatalog.Folder> data;

        FolderAdapter(List<PhotoMissionCatalog.Folder> data) {
            this.data = data == null ? new ArrayList<>() : data;
        }

        @Override
        public int getCount() {
            return data.size();
        }

        @Override
        public PhotoMissionCatalog.Folder getItem(int position) {
            return data.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView;
            if (row == null) {
                row = LayoutInflater.from(DroneMediaLibraryActivity.this)
                        .inflate(R.layout.item_photo_folder, parent, false);
            }

            TextView title = row.findViewById(R.id.tv_folder_title);
            TextView count = row.findViewById(R.id.tv_folder_count);
            PhotoMissionCatalog.Folder folder = getItem(position);

            title.setText(folder.title);
            count.setText(getString(R.string.media_folder_count, folder.count()));
            return row;
        }
    }

    private final class PhotoGridAdapter extends BaseAdapter {
        private final List<PhotoMissionCatalog.PhotoEntry> data;
        private final LruCache<String, Bitmap> bitmapCache =
                new LruCache<String, Bitmap>(40) {
                    @Override
                    protected int sizeOf(String key, Bitmap value) {
                        return 1;
                    }
                };
        private final Set<String> pending = new HashSet<>();

        PhotoGridAdapter(List<PhotoMissionCatalog.PhotoEntry> data) {
            this.data = data == null ? new ArrayList<>() : data;
        }

        @Override
        public int getCount() {
            return data.size();
        }

        @Override
        public PhotoMissionCatalog.PhotoEntry getItem(int position) {
            return data.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View cell = convertView;
            if (cell == null) {
                cell = LayoutInflater.from(DroneMediaLibraryActivity.this)
                        .inflate(R.layout.item_drone_photo, parent, false);
            }

            ImageView image = cell.findViewById(R.id.img_drone_photo);
            TextView name = cell.findViewById(R.id.tv_drone_photo_name);
            TextView mission = cell.findViewById(R.id.tv_drone_photo_mission);

            PhotoMissionCatalog.PhotoEntry entry = getItem(position);
            name.setText(entry.fileName());

            String missionText = entry.meta == null
                    || entry.meta.missionId == null
                    || entry.meta.missionId.trim().isEmpty()
                    ? getString(R.string.media_unclassified)
                    : entry.meta.missionId;
            mission.setText(missionText);

            String key = entry.mediaFile == null
                    ? "local#" + entry.fileName() + "#" + entry.mediaIndex()
                    : DroneMediaRepository.stableKey(entry.mediaFile);

            image.setTag(key);
            Bitmap cached = bitmapCache.get(key);

            if (cached != null) {
                image.setImageBitmap(cached);
                return cell;
            }

            image.setImageResource(android.R.drawable.ic_menu_gallery);

            if (entry.mediaFile == null || pending.contains(key)) {
                return cell;
            }

            pending.add(key);

            repository.fetchThumbnail(entry.mediaFile, new DroneMediaRepository.BitmapCallback() {
                @Override
                public void onSuccess(Bitmap bitmap) {
                    pending.remove(key);
                    bitmapCache.put(key, bitmap);
                    Object currentTag = image.getTag();
                    if (key.equals(currentTag)) {
                        image.setImageBitmap(bitmap);
                    }
                }

                @Override
                public void onError(String message) {
                    pending.remove(key);
                }
            });

            return cell;
        }
    }
}
