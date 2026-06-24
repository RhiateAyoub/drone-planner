package com.pfa.droneplanner;

import java.util.ArrayList;
import java.util.List;

import com.google.android.gms.maps.model.LatLng;

import dji.common.mission.waypoint.Waypoint;

public class MissionDataHolder {

    private static MissionDataHolder instance;
    private List<Waypoint> waypoints = new ArrayList<>();
    // Polygone source (sommets dessinés sur la carte), transmis à MissionActivity pour
    // pouvoir l'afficher en fond sur la carte de suivi en temps réel du drone.
    private List<LatLng> polygon = new ArrayList<>();

    private MissionDataHolder() {}

    public static MissionDataHolder getInstance() {
        if (instance == null) {
            instance = new MissionDataHolder();
        }
        return instance;
    }

    public List<Waypoint> getWaypoints() { return waypoints; }
    public void setWaypoints(List<Waypoint> waypoints) { this.waypoints = waypoints; }

    public List<LatLng> getPolygon() { return polygon; }
    public void setPolygon(List<LatLng> polygon) { this.polygon = polygon; }
}