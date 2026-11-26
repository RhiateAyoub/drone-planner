package com.pfa.droneplanner.utils;

import com.google.android.gms.maps.model.LatLng;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dji.common.mission.waypoint.Waypoint;
import dji.common.mission.waypoint.WaypointAction;
import dji.common.mission.waypoint.WaypointActionType;
import dji.common.mission.waypoint.WaypointTurnMode;

/** Génération de grille serpentin pour le Mavic 2 Pro. */
public class GridMissionGenerator {

    public static final int MAX_WAYPOINTS = 2000;

    public static List<Waypoint> generate(
            List<LatLng> polygon,
            float altitudeM,
            double overlapPct,
            double sidelapPct
    ) {
        if (polygon == null || polygon.size() < 3) {
            return new ArrayList<>();
        }

        double minLat = Double.MAX_VALUE;
        double maxLat = -Double.MAX_VALUE;
        double minLng = Double.MAX_VALUE;
        double maxLng = -Double.MAX_VALUE;

        for (LatLng point : polygon) {
            if (point.latitude < minLat) minLat = point.latitude;
            if (point.latitude > maxLat) maxLat = point.latitude;
            if (point.longitude < minLng) minLng = point.longitude;
            if (point.longitude > maxLng) maxLng = point.longitude;
        }

        double footprintLatM = 2.0 * altitudeM * Math.tan(Math.toRadians(24.0));
        double footprintLngM = 2.0 * altitudeM * Math.tan(Math.toRadians(32.0));

        double lineSpacingM = footprintLatM * (1.0 - sidelapPct);
        double wpSpacingM = footprintLngM * (1.0 - overlapPct);

        if (lineSpacingM <= 0.0 || wpSpacingM <= 0.0) {
            return new ArrayList<>();
        }

        double midLat = (minLat + maxLat) / 2.0;
        double latPerM = 1.0 / 111320.0;
        double cosMidLat = Math.cos(Math.toRadians(midLat));
        if (Math.abs(cosMidLat) < 1e-9) {
            return new ArrayList<>();
        }
        double lngPerM = 1.0 / (111320.0 * cosMidLat);

        double lineSpacingDeg = lineSpacingM * latPerM;
        double wpSpacingDeg = wpSpacingM * lngPerM;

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

            for (double currentLng : lngsOnLine) {
                Waypoint wp = new Waypoint(lat, currentLng, altitudeM);
                wp.heading = 0;
                wp.cornerRadiusInMeters = 0.2f;
                wp.turnMode = WaypointTurnMode.CLOCKWISE;

                // IMPORTANT : ne pas dupliquer START_TAKE_PHOTO ailleurs.
                wp.addAction(new WaypointAction(WaypointActionType.GIMBAL_PITCH, -90));
                wp.addAction(new WaypointAction(WaypointActionType.START_TAKE_PHOTO, 0));

                waypoints.add(wp);

                if (waypoints.size() >= MAX_WAYPOINTS) {
                    return waypoints;
                }
            }

            lat += lineSpacingDeg;
            leftToRight = !leftToRight;
        }

        return waypoints;
    }

    public static boolean isInsidePolygon(
            double lat,
            double lng,
            List<LatLng> polygon
    ) {
        int n = polygon.size();
        boolean inside = false;

        for (int i = 0, j = n - 1; i < n; j = i++) {
            double xi = polygon.get(i).latitude;
            double yi = polygon.get(i).longitude;
            double xj = polygon.get(j).latitude;
            double yj = polygon.get(j).longitude;

            if (((yi > lng) != (yj > lng))
                    && (lat < (xj - xi) * (lng - yi) / (yj - yi) + xi)) {
                inside = !inside;
            }
        }

        return inside;
    }
}