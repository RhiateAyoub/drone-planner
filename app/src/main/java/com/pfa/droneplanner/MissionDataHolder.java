package com.pfa.droneplanner;

import com.google.android.gms.maps.model.LatLng;

import java.util.ArrayList;
import java.util.List;

import dji.common.mission.waypoint.Waypoint;

public class MissionDataHolder {

    private static MissionDataHolder instance;

    private List<Waypoint> waypoints = new ArrayList<>();
    private List<LatLng> polygon = new ArrayList<>();

    private MissionDataHolder() {
    }

    public static MissionDataHolder getInstance() {
        if (instance == null) {
            instance = new MissionDataHolder();
        }
        return instance;
    }

    public List<Waypoint> getWaypoints() {
        return waypoints;
    }

    public void setWaypoints(List<Waypoint> waypoints) {
        this.waypoints = waypoints != null ? waypoints : new ArrayList<>();
    }

    public List<LatLng> getPolygon() {
        return polygon;
    }

    public void setPolygon(List<LatLng> polygon) {
        this.polygon = polygon != null ? polygon : new ArrayList<>();
    }
}