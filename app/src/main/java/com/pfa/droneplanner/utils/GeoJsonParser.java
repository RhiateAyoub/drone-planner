package com.pfa.droneplanner.utils;

import com.google.android.gms.maps.model.LatLng;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Utilitaire de lecture des zones GeoJSON.
 * <p>
 * Formats acceptés :
 * - Polygon
 * - MultiPolygon
 * - Feature contenant un Polygon ou MultiPolygon
 * - FeatureCollection contenant un Polygon ou MultiPolygon
 */
public final class GeoJsonParser {

    private GeoJsonParser() {
        // Empêche la création d'une instance.
    }

    /**
     * Retourne le contour extérieur du premier Polygon valide trouvé.
     * <p>
     * GeoJSON utilise : [longitude, latitude]
     * Google Maps utilise : LatLng(latitude, longitude)
     */
    public static List<LatLng> parsePolygon(String geoJson)
            throws JSONException {

        if (geoJson == null || geoJson.trim().isEmpty()) {
            throw new JSONException("Le fichier GeoJSON est vide.");
        }

        JSONObject root = new JSONObject(geoJson);
        JSONObject geometry = findPolygonGeometry(root);

        if (geometry == null) {
            throw new JSONException(
                    "Aucune géométrie Polygon ou MultiPolygon trouvée."
            );
        }

        String geometryType = geometry.optString("type", "");

        if ("Polygon".equalsIgnoreCase(geometryType)) {
            return parsePolygonCoordinates(
                    geometry.getJSONArray("coordinates")
            );
        }

        if ("MultiPolygon".equalsIgnoreCase(geometryType)) {
            JSONArray multiPolygonCoordinates =
                    geometry.getJSONArray("coordinates");

            if (multiPolygonCoordinates.length() == 0) {
                throw new JSONException(
                        "Le MultiPolygon ne contient aucune zone."
                );
            }

            // Cette version importe le premier Polygon du MultiPolygon.
            JSONArray firstPolygon =
                    multiPolygonCoordinates.getJSONArray(0);

            return parsePolygonCoordinates(firstPolygon);
        }

        throw new JSONException(
                "Type de géométrie non supporté : " + geometryType
        );
    }

    /**
     * Cherche récursivement une géométrie Polygon ou MultiPolygon.
     */
    private static JSONObject findPolygonGeometry(JSONObject object)
            throws JSONException {

        String type = object.optString("type", "");

        if ("Polygon".equalsIgnoreCase(type)
                || "MultiPolygon".equalsIgnoreCase(type)) {
            return object;
        }

        if ("Feature".equalsIgnoreCase(type)) {
            JSONObject geometry = object.optJSONObject("geometry");

            if (geometry == null) {
                return null;
            }

            return findPolygonGeometry(geometry);
        }

        if ("FeatureCollection".equalsIgnoreCase(type)) {
            JSONArray features = object.optJSONArray("features");

            if (features == null) {
                return null;
            }

            for (int i = 0; i < features.length(); i++) {
                JSONObject feature = features.optJSONObject(i);

                if (feature == null) {
                    continue;
                }

                JSONObject geometry = findPolygonGeometry(feature);

                if (geometry != null) {
                    return geometry;
                }
            }
        }

        return null;
    }

    /**
     * Lit le premier ring, c'est-à-dire le contour extérieur du Polygon.
     */
    private static List<LatLng> parsePolygonCoordinates(
            JSONArray polygonCoordinates
    ) throws JSONException {

        if (polygonCoordinates.length() == 0) {
            throw new JSONException(
                    "Le Polygon ne contient aucun contour."
            );
        }

        JSONArray exteriorRing = polygonCoordinates.getJSONArray(0);
        List<LatLng> points = new ArrayList<>();

        for (int i = 0; i < exteriorRing.length(); i++) {
            JSONArray coordinate = exteriorRing.getJSONArray(i);

            if (coordinate.length() < 2) {
                continue;
            }

            double longitude = coordinate.getDouble(0);
            double latitude = coordinate.getDouble(1);

            validateCoordinate(latitude, longitude);
            points.add(new LatLng(latitude, longitude));
        }

        if (points.size() < 3) {
            throw new JSONException(
                    "Le Polygon contient moins de 3 points valides."
            );
        }

        return points;
    }

    /**
     * Vérifie que latitude et longitude sont possibles.
     */
    private static void validateCoordinate(
            double latitude,
            double longitude
    ) throws JSONException {

        if (Double.isNaN(latitude)
                || Double.isInfinite(latitude)) {
            throw new JSONException("Latitude non numérique.");
        }

        if (Double.isNaN(longitude)
                || Double.isInfinite(longitude)) {
            throw new JSONException("Longitude non numérique.");
        }

        if (latitude < -90.0 || latitude > 90.0) {
            throw new JSONException(
                    "Latitude invalide : " + latitude
            );
        }

        if (longitude < -180.0 || longitude > 180.0) {
            throw new JSONException(
                    "Longitude invalide : " + longitude
            );
        }
    }

    /**
     * Ancienne zone de Sidi Maafa conservée uniquement comme référence.
     */
    @Deprecated
    public static List<LatLng> getSidiMaafaPolygon() {
        List<LatLng> polygon = new ArrayList<>();

        polygon.add(new LatLng(34.631584, -1.899480));
        polygon.add(new LatLng(34.643500, -1.899480));
        polygon.add(new LatLng(34.643500, -1.872500));
        polygon.add(new LatLng(34.631584, -1.872500));
        polygon.add(new LatLng(34.631584, -1.899519));

        return polygon;
    }
}
