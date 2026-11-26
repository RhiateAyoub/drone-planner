package com.pfa.droneplanner.utils;

import java.util.List;
import java.util.Locale;

import dji.common.mission.waypoint.Waypoint;

/**
 * Estimation prévisionnelle disponible dès la planification de la grille.
 *
 * Elle sert à afficher :
 * - durée totale estimée ;
 * - distance de travail ;
 * - nombre indicatif de batteries.
 *
 * Elle ne découpe jamais la mission selon la batterie et ne remplace pas
 * les données temps réel du drone ni les protections DJI.
 */
public final class FlightTimeEstimator {

    private static final double PHOTO_SEC_PER_WAYPOINT = 4.0;

    private FlightTimeEstimator() {
    }

    public static class Estimate {
        public final double distanceMeters;
        public final double durationSeconds;

        /** Compatibilité avec l'ancien code. */
        public final boolean exceedsWarningThreshold;
        public final boolean exceedsBatteryCapacity;

        /** Nombre indicatif de batteries complètes à prévoir. */
        public final int estimatedBatteryCount;

        Estimate(double distanceMeters, double durationSeconds) {
            this.distanceMeters = distanceMeters;
            this.durationSeconds = durationSeconds;

            double minutes = getDurationMinutes();
            this.exceedsWarningThreshold =
                    minutes > FlightSafetyConfig.FLIGHT_TIME_COMFORT_MAX_MIN;
            this.exceedsBatteryCapacity =
                    minutes > FlightSafetyConfig.FLIGHT_TIME_BLOCK_MIN;

            double usableMinutes = Math.max(
                    1.0,
                    FlightSafetyConfig.PLANNING_USABLE_TIME_PER_BATTERY_MIN
            );
            this.estimatedBatteryCount = durationSeconds <= 0.0
                    ? 0
                    : Math.max(1, (int) Math.ceil(minutes / usableMinutes));
        }

        public double getDurationMinutes() {
            return durationSeconds / 60.0;
        }

        public boolean isComfortable() {
            return getDurationMinutes() <= FlightSafetyConfig.FLIGHT_TIME_COMFORT_MAX_MIN;
        }

        public boolean isWarningOnly() {
            double minutes = getDurationMinutes();
            return minutes > FlightSafetyConfig.FLIGHT_TIME_COMFORT_MAX_MIN
                    && minutes <= FlightSafetyConfig.FLIGHT_TIME_BLOCK_MIN;
        }

        public boolean isBlocked() {
            return getDurationMinutes() > FlightSafetyConfig.FLIGHT_TIME_BLOCK_MIN;
        }

        public String formatDuration() {
            long totalSeconds = Math.max(0L, Math.round(durationSeconds));
            long min = totalSeconds / 60;
            long sec = totalSeconds % 60;
            if (min == 0) {
                return sec + "s";
            }
            return min + "min " + String.format(Locale.FRANCE, "%02d", sec) + "s";
        }

        public String formatDistance() {
            if (distanceMeters >= 1000) {
                return String.format(Locale.FRANCE, "%.2f km", distanceMeters / 1000.0);
            }
            return String.format(Locale.FRANCE, "%.0f m", distanceMeters);
        }
    }

    /** Ancienne signature conservée. */
    public static Estimate estimate(List<Waypoint> waypoints, float speedMs) {
        return estimate(waypoints, speedMs, 0f);
    }

    /**
     * Estimation de la mission complète sans Home Point.
     * Elle inclut le trajet WP->WP, les virages, le temps photo, montée/descente
     * et un petit overhead fixe. Le calcul plus précis Home/vent/température est
     * ensuite réalisé dans MissionActivity quand les données DJI sont disponibles.
     */
    public static Estimate estimate(
            List<Waypoint> waypoints,
            float speedMs,
            float altitudeM
    ) {
        if (waypoints == null || waypoints.isEmpty()) {
            return new Estimate(0.0, 0.0);
        }

        double distance = totalDistanceMeters(waypoints);
        double safeSpeed = Math.max(FlightSafetyConfig.MIN_SPEED_MS, speedMs);
        double horizontalSec = distance / safeSpeed;

        int waypointCount = waypoints.size();
        int turnCount = Math.max(0, waypointCount - 1);

        double climbSec = Math.max(0f, altitudeM) / FlightSafetyConfig.CLIMB_MODEL_SPEED_MS;
        double descentSec = Math.max(0f, altitudeM) / FlightSafetyConfig.DESCENT_MODEL_SPEED_MS;
        double turnSec = turnCount * FlightSafetyConfig.TURN_OVERHEAD_SECONDS;
        double photoSec = waypointCount * PHOTO_SEC_PER_WAYPOINT;

        double seconds = horizontalSec
                + climbSec
                + descentSec
                + turnSec
                + photoSec
                + FlightSafetyConfig.FIXED_FLIGHT_OVERHEAD_SECONDS;

        return new Estimate(distance, seconds);
    }

    public static Estimate estimateAll(
            List<List<Waypoint>> allMissions,
            float speedMs
    ) {
        if (allMissions == null || allMissions.isEmpty()) {
            return new Estimate(0.0, 0.0);
        }

        double totalDistance = 0.0;
        double totalSeconds = 0.0;

        for (List<Waypoint> mission : allMissions) {
            Estimate estimate = estimate(mission, speedMs, 0f);
            totalDistance += estimate.distanceMeters;
            totalSeconds += estimate.durationSeconds;
        }

        return new Estimate(totalDistance, totalSeconds);
    }

    private static double totalDistanceMeters(List<Waypoint> waypoints) {
        double total = 0.0;
        for (int i = 0; i < waypoints.size() - 1; i++) {
            Waypoint a = waypoints.get(i);
            Waypoint b = waypoints.get(i + 1);
            total += haversineMeters(
                    a.coordinate.getLatitude(),
                    a.coordinate.getLongitude(),
                    b.coordinate.getLatitude(),
                    b.coordinate.getLongitude()
            );
        }
        return total;
    }

    private static double haversineMeters(
            double lat1,
            double lon1,
            double lat2,
            double lon2
    ) {
        final double earthRadiusM = 6_371_000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);

        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);

        a = Math.max(0.0, Math.min(1.0, a));
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return earthRadiusM * c;
    }
}
