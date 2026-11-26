package com.pfa.droneplanner.upload;

import com.google.gson.Gson;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class PhotoUploadClient {

    private static final String CRLF = "\r\n";

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private final Gson gson =
            new Gson();

    public interface Callback {

        void onProgress(int percent);

        void onSuccess(
                PhotoUploadResponse response
        );

        void onError(
                String message
        );
    }

    public void upload(
            File file,
            PhotoUploadMetadata metadata,
            Callback callback
    ) {

        if (callback == null) {
            return;
        }

        if (file == null
                || !file.exists()
                || !file.isFile()) {

            callback.onError(
                    "Fichier temporaire introuvable."
            );

            return;
        }

        if (metadata == null) {

            callback.onError(
                    "Métadonnées photo indisponibles."
            );

            return;
        }

        if (metadata.missionId == null
                || metadata.missionId.trim().isEmpty()) {

            callback.onError(
                    "missionId absent. Upload bloqué pour éviter une photo non rattachée à une mission."
            );

            return;
        }

        executor.execute(
                () -> uploadBlocking(
                        file,
                        metadata,
                        callback
                )
        );
    }

    private void uploadBlocking(
            File file,
            PhotoUploadMetadata metadata,
            Callback callback
    ) {

        HttpURLConnection connection =
                null;

        try {

            String missionIdEncoded =
                    URLEncoder.encode(
                            metadata.missionId,
                            StandardCharsets.UTF_8.name()
                    ).replace(
                            "+",
                            "%20"
                    );

            String endpoint =
                    trimTrailingSlash(
                            UploadServerConfig.BASE_URL
                    )
                            + "/api/v1/missions/"
                            + missionIdEncoded
                            + "/photos";

            URL url =
                    new URL(
                            endpoint
                    );

            String boundary =
                    "DronePlannerBoundary"
                            + UUID.randomUUID();

            connection =
                    (HttpURLConnection) url
                            .openConnection();

            connection.setRequestMethod(
                    "POST"
            );

            connection.setDoOutput(
                    true
            );

            connection.setUseCaches(
                    false
            );

            connection.setConnectTimeout(
                    20_000
            );

            connection.setReadTimeout(
                    180_000
            );

            connection.setChunkedStreamingMode(
                    64 * 1024
            );

            connection.setRequestProperty(
                    "Accept",
                    "application/json"
            );

            connection.setRequestProperty(
                    "Content-Type",
                    "multipart/form-data; boundary="
                            + boundary
            );

            try (
                    OutputStream output =
                            connection
                                    .getOutputStream()
            ) {

                writeTextPart(
                        output,
                        boundary,
                        "photo_name",
                        nullToEmpty(
                                metadata.photoName
                        )
                );

                writeTextPart(
                        output,
                        boundary,
                        "media_index",
                        asString(
                                metadata.mediaIndex
                        )
                );

                writeTextPart(
                        output,
                        boundary,
                        "local_waypoint_index",
                        asString(
                                metadata
                                        .localWaypointIndex
                        )
                );

                writeTextPart(
                        output,
                        boundary,
                        "global_waypoint_index",
                        asString(
                                metadata
                                        .globalWaypointIndex
                        )
                );

                writeTextPart(
                        output,
                        boundary,
                        "latitude",
                        asString(
                                metadata.latitude
                        )
                );

                writeTextPart(
                        output,
                        boundary,
                        "longitude",
                        asString(
                                metadata.longitude
                        )
                );

                writeTextPart(
                        output,
                        boundary,
                        "altitude",
                        asString(
                                metadata.altitude
                        )
                );

                writeTextPart(
                        output,
                        boundary,
                        "gps_source",
                        nullToEmpty(
                                metadata.gpsSource
                        )
                );

                writeTextPart(
                        output,
                        boundary,
                        "association_status",
                        nullToEmpty(
                                metadata.associationStatus
                        )
                );

                writeTextPart(
                        output,
                        boundary,
                        "capture_timestamp_ms",
                        asString(
                                metadata.captureTimestampMs
                        )
                );

                writeTextPart(
                        output,
                        boundary,
                        "media_created_timestamp_ms",
                        asString(
                                metadata
                                        .mediaCreatedTimestampMs
                        )
                );

                writeFilePart(
                        output,
                        boundary,
                        file,
                        callback
                );

                writeUtf8(
                        output,
                        "--"
                                + boundary
                                + "--"
                                + CRLF
                );

                output.flush();
            }

            int responseCode =
                    connection
                            .getResponseCode();

            String responseBody =
                    readResponseBody(
                            connection,
                            responseCode
                    );

            if (responseCode < 200
                    || responseCode >= 300) {

                callback.onError(
                        "HTTP "
                                + responseCode
                                + " : "
                                + responseBody
                );

                return;
            }

            PhotoUploadResponse response =
                    gson.fromJson(
                            responseBody,
                            PhotoUploadResponse.class
                    );

            if (response == null) {

                callback.onError(
                        "Réponse serveur vide ou invalide."
                );

                return;
            }

            callback.onProgress(
                    100
            );

            callback.onSuccess(
                    response
            );

        } catch (Exception error) {

            callback.onError(
                    error.getClass()
                            .getSimpleName()
                            + " : "
                            + (error.getMessage() == null
                            ? "erreur inconnue"
                            : error.getMessage())
            );

        } finally {

            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static void writeTextPart(
            OutputStream output,
            String boundary,
            String name,
            String value
    ) throws Exception {

        writeUtf8(
                output,
                "--"
                        + boundary
                        + CRLF
        );

        writeUtf8(
                output,
                "Content-Disposition: form-data; name=\""
                        + name
                        + "\""
                        + CRLF
        );

        writeUtf8(
                output,
                "Content-Type: text/plain; charset=UTF-8"
                        + CRLF
        );

        writeUtf8(
                output,
                CRLF
                        + value
                        + CRLF
        );
    }

    private static void writeFilePart(
            OutputStream output,
            String boundary,
            File file,
            Callback callback
    ) throws Exception {

        String safeName =
                file.getName()
                        .replace(
                                "\"",
                                "_"
                        );

        writeUtf8(
                output,
                "--"
                        + boundary
                        + CRLF
        );

        writeUtf8(
                output,
                "Content-Disposition: form-data; name=\"file\"; filename=\""
                        + safeName
                        + "\""
                        + CRLF
        );

        writeUtf8(
                output,
                "Content-Type: image/jpeg"
                        + CRLF
        );

        writeUtf8(
                output,
                CRLF
        );

        long total =
                Math.max(
                        1L,
                        file.length()
                );

        long sent =
                0L;

        int lastPercent =
                -1;

        byte[] buffer =
                new byte[64 * 1024];

        try (
                FileInputStream input =
                        new FileInputStream(
                                file
                        )
        ) {

            int read;

            while ((read = input.read(
                    buffer
            )) != -1) {

                output.write(
                        buffer,
                        0,
                        read
                );

                sent += read;

                int percent =
                        (int) Math.min(
                                99L,
                                (sent * 100L)
                                        / total
                        );

                if (percent
                        != lastPercent) {

                    lastPercent =
                            percent;

                    callback.onProgress(
                            percent
                    );
                }
            }
        }

        writeUtf8(
                output,
                CRLF
        );
    }

    private static String readResponseBody(
            HttpURLConnection connection,
            int responseCode
    ) throws Exception {

        InputStream stream;

        if (responseCode >= 200
                && responseCode < 400) {

            stream =
                    connection
                            .getInputStream();

        } else {

            stream =
                    connection
                            .getErrorStream();
        }

        if (stream == null) {
            return "";
        }

        StringBuilder result =
                new StringBuilder();

        try (
                BufferedReader reader =
                        new BufferedReader(
                                new InputStreamReader(
                                        stream,
                                        StandardCharsets.UTF_8
                                )
                        )
        ) {

            String line;

            while ((line = reader.readLine())
                    != null) {

                result.append(
                        line
                );
            }
        }

        return result.toString();
    }

    private static void writeUtf8(
            OutputStream output,
            String value
    ) throws Exception {

        output.write(
                value.getBytes(
                        StandardCharsets.UTF_8
                )
        );
    }

    private static String asString(
            Object value
    ) {

        return value == null
                ? ""
                : String.valueOf(
                        value
                );
    }

    private static String nullToEmpty(
            String value
    ) {

        return value == null
                ? ""
                : value;
    }

    private static String trimTrailingSlash(
            String value
    ) {

        if (value == null) {
            return "";
        }

        String result =
                value.trim();

        while (result.endsWith(
                "/"
        )) {

            result =
                    result.substring(
                            0,
                            result.length() - 1
                    );
        }

        return result;
    }
}
