package com.pfa.droneplanner.utils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dji.common.mission.waypoint.Waypoint;

/**
 * Outils purs pour la reprise d'une mission interrompue.
 *
 * Important : après un changement de batterie, on ne peut pas compter sur un
 * simple resumeMission() de l'opérateur DJI. DronePlanner reconstruit une
 * nouvelle WaypointMission à partir du checkpoint global sauvegardé.
 */
public final class MissionRecoveryManager {

    /**
     * On répète le dernier waypoint atteint afin de privilégier une photo
     * éventuellement dupliquée plutôt qu'un trou de couverture.
     */
    public static final int DEFAULT_OVERLAP_WAYPOINTS = 1;

    public enum InterruptionReason {
        NONE,
        USER_STOP,
        MANUAL_RTH,
        LOW_BATTERY,
        DJI_GO_HOME,
        CRITICAL_BATTERY,
        CONNECTION_LOSS,
        UNKNOWN
    }

    private MissionRecoveryManager() {
    }

    public static int localToGlobalWaypointIndex(
            int segmentStartGlobalIndex,
            int localWaypointIndex
    ) {
        if (segmentStartGlobalIndex < 0 || localWaypointIndex < 0) {
            return -1;
        }
        return segmentStartGlobalIndex + localWaypointIndex;
    }

    public static int computeResumeGlobalWaypointIndex(
            int segmentStartGlobalIndex,
            int segmentEndGlobalIndex,
            int lastReachedGlobalWaypointIndex,
            int overlapWaypoints
    ) {
        if (segmentStartGlobalIndex < 0 || segmentEndGlobalIndex < segmentStartGlobalIndex) {
            return -1;
        }

        if (lastReachedGlobalWaypointIndex < segmentStartGlobalIndex) {
            return segmentStartGlobalIndex;
        }

        int overlap = Math.max(1, overlapWaypoints);
        int resume = lastReachedGlobalWaypointIndex - (overlap - 1);

        return Math.max(
                segmentStartGlobalIndex,
                Math.min(segmentEndGlobalIndex, resume)
        );
    }

    /**
     * Construit les waypoints restants à uploader.
     * Garantit au moins 2 WP lorsque c'est possible, car une WaypointMission
     * DJI ne doit pas être reconstruite avec un seul waypoint.
     */
    public static List<Waypoint> buildResumeWaypoints(
            List<Waypoint> rawWaypoints,
            int segmentStartGlobalIndex,
            int segmentEndGlobalIndex,
            int resumeFromGlobalWaypointIndex
    ) {
        if (rawWaypoints == null || rawWaypoints.isEmpty()) {
            return Collections.emptyList();
        }

        int maxIndex = rawWaypoints.size() - 1;
        int segmentStart = Math.max(0, segmentStartGlobalIndex);
        int segmentEnd = Math.min(maxIndex, segmentEndGlobalIndex);

        if (segmentEnd < segmentStart) {
            return Collections.emptyList();
        }

        int resume = Math.max(segmentStart, resumeFromGlobalWaypointIndex);
        resume = Math.min(segmentEnd, resume);

        // Un seul WP restant : reprendre également le WP précédent du segment.
        if (segmentEnd - resume + 1 < FlightSafetyConfig.MIN_WAYPOINTS_PER_DJI_MISSION
                && resume > segmentStart) {
            resume--;
        }

        if (segmentEnd - resume + 1 < FlightSafetyConfig.MIN_WAYPOINTS_PER_DJI_MISSION) {
            return Collections.emptyList();
        }

        return new ArrayList<>(rawWaypoints.subList(resume, segmentEnd + 1));
    }

    public static InterruptionReason parseReason(String value) {
        if (value == null) return InterruptionReason.NONE;
        try {
            return InterruptionReason.valueOf(value);
        } catch (IllegalArgumentException e) {
            return InterruptionReason.UNKNOWN;
        }
    }
}