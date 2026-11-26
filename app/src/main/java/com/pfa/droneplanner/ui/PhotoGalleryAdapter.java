package com.pfa.droneplanner.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import com.pfa.droneplanner.R;

import java.util.List;

import dji.sdk.media.MediaFile;

/**
 * Adapter léger pour afficher :
 * - thumbnail DJI ;
 * - nom du fichier.
 *
 * Aucun original JPEG n'est téléchargé ici.
 */
public final class PhotoGalleryAdapter
        extends BaseAdapter {

    private final LayoutInflater inflater;
    private final List<MediaFile> files;

    public PhotoGalleryAdapter(
            Context context,
            List<MediaFile> files
    ) {

        this.inflater =
                LayoutInflater.from(
                        context
                );

        this.files = files;
    }

    @Override
    public int getCount() {

        return files == null
                ? 0
                : files.size();
    }

    @Override
    public MediaFile getItem(
            int position
    ) {

        if (files == null
                || position < 0
                || position >= files.size()) {

            return null;
        }

        return files.get(
                position
        );
    }

    @Override
    public long getItemId(
            int position
    ) {

        MediaFile file =
                getItem(
                        position
                );

        if (file == null) {
            return position;
        }

        return file.getIndex();
    }

    @Override
    public View getView(
            int position,
            View convertView,
            ViewGroup parent
    ) {

        final ViewHolder holder;

        if (convertView == null) {

            convertView =
                    inflater.inflate(
                            R.layout.item_drone_photo,
                            parent,
                            false
                    );

            holder =
                    new ViewHolder();

            holder.image =
                    convertView.findViewById(
                            R.id.img_drone_photo
                    );

            holder.name =
                    convertView.findViewById(
                            R.id.tv_drone_photo_name
                    );

            convertView.setTag(
                    holder
            );

        } else {

            holder =
                    (ViewHolder) convertView
                            .getTag();
        }

        MediaFile file =
                getItem(
                        position
                );

        if (file == null) {

            holder.name.setText(
                    "Photo inconnue"
            );

            holder.image.setImageResource(
                    android.R.drawable
                            .ic_menu_gallery
            );

            return convertView;
        }

        String fileName =
                file.getFileName();

        holder.name.setText(
                fileName == null
                        ? "Photo"
                        : fileName
        );

        Bitmap thumbnail =
                file.getThumbnail();

        if (thumbnail != null) {

            holder.image.setImageBitmap(
                    thumbnail
            );

        } else {

            holder.image.setImageResource(
                    android.R.drawable
                            .ic_menu_gallery
            );
        }

        return convertView;
    }

    private static final class ViewHolder {
        ImageView image;
        TextView name;
    }
}
