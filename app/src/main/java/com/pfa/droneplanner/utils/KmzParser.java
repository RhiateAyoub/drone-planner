package com.pfa.droneplanner.utils;

import android.util.Xml;

import com.google.android.gms.maps.model.LatLng;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Parseur KMZ pour DronePlanner.
 *
 * Un fichier KMZ est une archive ZIP contenant un ou plusieurs fichiers KML.
 * Cette classe cherche le premier Polygon KML valide et retourne son contour
 * extérieur sous forme de List<LatLng>.
 *
 * KML : longitude,latitude[,altitude]
 * Google Maps : LatLng(latitude, longitude)
 */
public final class KmzParser {

    private static final int MAX_KML_SIZE_BYTES = 10 * 1024 * 1024;

    private KmzParser() {
        // Classe utilitaire : pas d'instance.
    }

    /**
     * Extrait le premier Polygon KML valide trouvé dans le KMZ.
     */
    public static List<LatLng> parseKmzPolygon(
            InputStream inputStream
    ) throws IOException {

        if (inputStream == null) {
            throw new IOException("Flux KMZ invalide.");
        }

        IOException lastKmlError = null;
        boolean foundKml = false;

        try (ZipInputStream zipInputStream =
                     new ZipInputStream(inputStream)) {

            ZipEntry entry;

            while ((entry = zipInputStream.getNextEntry()) != null) {

                try {
                    if (entry.isDirectory()
                            || entry.getName() == null
                            || !entry.getName()
                            .toLowerCase(Locale.ROOT)
                            .endsWith(".kml")) {

                        continue;
                    }

                    foundKml = true;

                    byte[] kmlData =
                            readCurrentZipEntry(zipInputStream);

                    try {
                        return parseKmlPolygon(
                                new ByteArrayInputStream(kmlData)
                        );
                    } catch (IOException e) {
                        // Certains KMZ contiennent plusieurs KML.
                        // Si le premier n'a pas de Polygon, on essaie le suivant.
                        lastKmlError = e;
                    }

                } finally {
                    zipInputStream.closeEntry();
                }
            }
        }

        if (!foundKml) {
            throw new IOException(
                    "Le fichier KMZ ne contient aucun fichier KML."
            );
        }

        if (lastKmlError != null) {
            throw new IOException(
                    "Aucun Polygon valide trouvé dans les fichiers KML du KMZ. "
                            + lastKmlError.getMessage(),
                    lastKmlError
            );
        }

        throw new IOException(
                "Aucun Polygon valide trouvé dans le fichier KMZ."
        );
    }

    /**
     * Lit le premier Polygon et son outerBoundaryIs dans un document KML.
     */
    private static List<LatLng> parseKmlPolygon(
            InputStream inputStream
    ) throws IOException {

        if (inputStream == null) {
            throw new IOException("Flux KML invalide.");
        }

        try {
            XmlPullParser parser = Xml.newPullParser();

            parser.setFeature(
                    XmlPullParser.FEATURE_PROCESS_NAMESPACES,
                    true
            );

            parser.setInput(inputStream, null);

            boolean insidePolygon = false;
            boolean insideOuterBoundary = false;

            int eventType = parser.getEventType();

            while (eventType != XmlPullParser.END_DOCUMENT) {

                String tag = parser.getName();

                if (eventType == XmlPullParser.START_TAG) {

                    if ("Polygon".equalsIgnoreCase(tag)) {
                        insidePolygon = true;

                    } else if (insidePolygon
                            && "outerBoundaryIs".equalsIgnoreCase(tag)) {

                        insideOuterBoundary = true;

                    } else if (insidePolygon
                            && insideOuterBoundary
                            && "coordinates".equalsIgnoreCase(tag)) {

                        String coordinatesText = parser.nextText();

                        return parseCoordinates(coordinatesText);
                    }

                } else if (eventType == XmlPullParser.END_TAG) {

                    if ("outerBoundaryIs".equalsIgnoreCase(tag)) {
                        insideOuterBoundary = false;

                    } else if ("Polygon".equalsIgnoreCase(tag)) {
                        insidePolygon = false;
                    }
                }

                eventType = parser.next();
            }

        } catch (XmlPullParserException e) {
            throw new IOException(
                    "Le contenu KML n'est pas valide.",
                    e
            );
        }

        throw new IOException(
                "Aucun Polygon avec outerBoundaryIs trouvé dans le KML."
        );
    }

    /**
     * Convertit les coordonnées KML :
     *
     * longitude,latitude[,altitude]
     *
     * vers :
     *
     * LatLng(latitude, longitude)
     */
    private static List<LatLng> parseCoordinates(
            String coordinatesText
    ) throws IOException {

        if (coordinatesText == null
                || coordinatesText.trim().isEmpty()) {

            throw new IOException(
                    "Le Polygon KML ne contient aucune coordonnée."
            );
        }

        List<LatLng> points = new ArrayList<>();

        String[] tuples =
                coordinatesText.trim().split("\\s+");

        for (String tuple : tuples) {

            if (tuple == null || tuple.trim().isEmpty()) {
                continue;
            }

            String[] values = tuple.trim().split(",");

            if (values.length < 2) {
                continue;
            }

            try {
                double longitude =
                        Double.parseDouble(values[0].trim());

                double latitude =
                        Double.parseDouble(values[1].trim());

                validateCoordinate(latitude, longitude);

                points.add(
                        new LatLng(latitude, longitude)
                );

            } catch (NumberFormatException e) {
                throw new IOException(
                        "Coordonnée KML invalide : " + tuple,
                        e
                );
            }
        }

        if (points.size() < 3) {
            throw new IOException(
                    "Le Polygon KML contient moins de 3 points valides."
            );
        }

        return points;
    }

    private static void validateCoordinate(
            double latitude,
            double longitude
    ) throws IOException {

        if (Double.isNaN(latitude)
                || Double.isInfinite(latitude)
                || latitude < -90.0
                || latitude > 90.0) {

            throw new IOException(
                    "Latitude KML invalide : " + latitude
            );
        }

        if (Double.isNaN(longitude)
                || Double.isInfinite(longitude)
                || longitude < -180.0
                || longitude > 180.0) {

            throw new IOException(
                    "Longitude KML invalide : " + longitude
            );
        }
    }

    /**
     * Lit l'entrée KML courante avec une limite de 10 Mo.
     */
    private static byte[] readCurrentZipEntry(
            ZipInputStream input
    ) throws IOException {

        ByteArrayOutputStream output =
                new ByteArrayOutputStream();

        byte[] buffer = new byte[8192];
        int total = 0;
        int count;

        while ((count = input.read(buffer)) != -1) {

            total += count;

            if (total > MAX_KML_SIZE_BYTES) {
                throw new IOException(
                        "Le fichier KML contenu dans le KMZ dépasse 10 Mo."
                );
            }

            output.write(buffer, 0, count);
        }

        return output.toByteArray();
    }
}
