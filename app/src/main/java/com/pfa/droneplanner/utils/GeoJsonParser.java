package com.pfa.droneplanner.utils;

import com.google.android.gms.maps.model.LatLng;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class GeoJsonParser {

    /**
     * Parse un GeoJSON de type Polygon et retourne la liste de LatLng
     * du premier ring (contour extérieur).
     *
     * Format attendu :
     * {
     *   "type": "Polygon",
     *   "coordinates": [[ [lng, lat], [lng, lat], ... ]]
     * }
     */
    public static List<LatLng> parsePolygon(String geoJson) throws JSONException {
        List<LatLng> points = new ArrayList<>();
        JSONObject obj = new JSONObject(geoJson);
        JSONArray rings = obj.getJSONArray("coordinates");
        JSONArray ring = rings.getJSONArray(0); // premier ring = contour extérieur

        for (int i = 0; i < ring.length(); i++) {
            JSONArray coord = ring.getJSONArray(i);
            double lng = coord.getDouble(0); // GeoJSON : [longitude, latitude]
            double lat = coord.getDouble(1);
            points.add(new LatLng(lat, lng));
        }
        return points;
    }

    /**
     * Retourne le polygone de Sidi Maafa codé en dur.
     *
     * @deprecated Depuis l'ajout du dessin de zone manuel dans MainActivity,
     * l'app ne charge plus ce polygone automatiquement (on teste désormais sur
     * d'autres terrains). Conservé uniquement pour compatibilité / référence ;
     * peut être supprimé si plus aucun code ne l'utilise.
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