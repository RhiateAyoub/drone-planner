package com.pfa.droneplanner.utils;

import com.google.android.gms.maps.model.LatLng;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dji.common.mission.waypoint.WaypointAction;
import dji.common.mission.waypoint.WaypointActionType;
import dji.common.mission.waypoint.Waypoint;

public class GridMissionGenerator {

    public static final int MAX_WAYPOINTS = 99; // limite SDK DJI

    /**
     * Génère une grille de vol en serpentin (boustrophédon) à partir
     * d'un polygone, avec les paramètres optiques du Mavic 2 Pro.
     *
     * @param polygon     Contour de la zone en LatLng
     * @param altitudeM   Altitude de vol en mètres (recommandé : 80m)
     * @param overlapPct  Chevauchement frontal  (ex : 0.80 = 80%)
     * @param sidelapPct  Chevauchement latéral  (ex : 0.70 = 70%)
     * @return Liste de waypoints DJI prête à charger dans une WaypointMission
     */
    public static List<Waypoint> generate(
            List<LatLng> polygon,
            float altitudeM,
            double overlapPct,
            double sidelapPct) {

        // 1. Bounding box
        double minLat = Double.MAX_VALUE, maxLat = -Double.MAX_VALUE;
        double minLng = Double.MAX_VALUE, maxLng = -Double.MAX_VALUE;
        for (LatLng p : polygon) {
            if (p.latitude  < minLat) minLat = p.latitude;
            if (p.latitude  > maxLat) maxLat = p.latitude;
            if (p.longitude < minLng) minLng = p.longitude;
            if (p.longitude > maxLng) maxLng = p.longitude;
        }

        // 2. Empreinte sol Mavic 2 Pro à l'altitude donnée
        // FOV vertical ~48°  → demi-angle 24°
        // FOV horizontal ~64° → demi-angle 32°
        double footprintLatM = 2.0 * altitudeM * Math.tan(Math.toRadians(24.0));
        double footprintLngM = 2.0 * altitudeM * Math.tan(Math.toRadians(32.0));

        double lineSpacingM = footprintLatM * (1.0 - sidelapPct);
        double wpSpacingM   = footprintLngM * (1.0 - overlapPct);

        // 3. Conversion mètres → degrés
        double midLat      = (minLat + maxLat) / 2.0;
        double latPerM     = 1.0 / 111320.0;
        double lngPerM     = 1.0 / (111320.0 * Math.cos(Math.toRadians(midLat)));
        double lineSpacingDeg = lineSpacingM * latPerM;
        double wpSpacingDeg   = wpSpacingM   * lngPerM;

        // 4. Génération serpentin
        List<Waypoint> waypoints = new ArrayList<>();
        boolean leftToRight = true;
        double lat = minLat;

        while (lat <= maxLat) {
            List<Double> lngsOnLine = new ArrayList<>();
            double lng = minLng;
            while (lng <= maxLng) {
                if (isInsidePolygon(lat, lng, polygon)) {
                    lngsOnLine.add(lng);
                }
                lng += wpSpacingDeg;
            }

            if (!leftToRight) {
                Collections.reverse(lngsOnLine);
            }

            for (double l : lngsOnLine) {
                Waypoint wp = new Waypoint(lat, l, altitudeM);
                wp.addAction(new WaypointAction(WaypointActionType.START_TAKE_PHOTO, 0));
                wp.heading = 0;                  // cap Nord
                wp.cornerRadiusInMeters = 0.2f;
                wp.turnMode = dji.common.mission.waypoint.WaypointTurnMode.CLOCKWISE;
                waypoints.add(wp);

                if (waypoints.size() >= MAX_WAYPOINTS) {
                    return waypoints; // limite SDK atteinte
                }
            }

            lat += lineSpacingDeg;
            leftToRight = !leftToRight;
        }

        return waypoints;
    }

    /**
     * Ray casting algorithm — retourne true si (lat, lng) est
     * à l'intérieur du polygone.
     */
    public static boolean isInsidePolygon(double lat, double lng, List<LatLng> polygon) {
        int n = polygon.size();
        boolean inside = false;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double xi = polygon.get(i).latitude,  yi = polygon.get(i).longitude;
            double xj = polygon.get(j).latitude,  yj = polygon.get(j).longitude;
            if (((yi > lng) != (yj > lng)) &&
                    (lat < (xj - xi) * (lng - yi) / (yj - yi) + xi)) {
                inside = !inside;
            }
        }
        return inside;
    }
}