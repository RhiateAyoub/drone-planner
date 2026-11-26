package com.pfa.droneplanner.ai.model;

import java.util.ArrayList;
import java.util.List;

public class MissionSyncRequest {
    public String missionId = "";
    public long savedAtMillis;
    public String flightMode = "";
    public float altitudeM;
    public float speedMs;
    public String photoFolderName = "";

    public int expectedWaypointCount;
    public int completedMissionBlocks;
    public int totalMissionBlocks;
    public boolean fullyDone;

    public boolean recoveryPending;
    public int lastReachedGlobalWaypointIndex = -1;
    public int resumeFromGlobalWaypointIndex = -1;
    public String interruptionReason = "";
    public long interruptionTimestamp;

    public List<GeoPointDto> polygon = new ArrayList<>();
}
