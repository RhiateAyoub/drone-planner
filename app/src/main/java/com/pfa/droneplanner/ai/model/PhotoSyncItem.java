package com.pfa.droneplanner.ai.model;

public class PhotoSyncItem {
    public String captureId = "";
    public String missionId = "";
    public String photoName = "";
    public int mediaIndex = -1;

    public int localWaypointIndex = -1;
    public int globalWaypointIndex = -1;

    public Double latitude;
    public Double longitude;
    public Double altitude;

    public Double plannedLatitude;
    public Double plannedLongitude;

    public long waypointReachedTimestampMs;
    public long captureTimestampMs;
    public long mediaCreatedTimestampMs;
    public long captureSequence = -1L;

    public String associationStatus = "";
    public String gpsSource = "";
    public String associationNote = "";
    public boolean gpsValid;
}
