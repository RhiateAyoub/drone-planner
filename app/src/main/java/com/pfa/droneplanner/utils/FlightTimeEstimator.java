package com.pfa.droneplanner.utils;

import java.util.List;
import java.util.Locale;

import dji.common.mission.waypoint.Waypoint;

/**
 * Estime le temps de vol d'une mission (ou d'un groupe de missions) à partir
 * de la distance totale entre waypoints consécutifs et de la vitesse de vol.
 *
 * Estimation volontairement simple (vitesse constante, sans modéliser le
 * ralentissement aux virages ni la montée/descente) : suffisante pour comparer
 * au seuil d'alerte FlightSafetyConfig.FLIGHT_TIME_WARNING_MIN et donner un
 * ordre de grandeur fiable, sans complexifier le calcul pour un gain de précision
 * marginal. Le temps réel sera presque toujours légèrement supérieur (vent,
 * virages, stabilisation gimbal/photo à chaque point) — l'estimation est donc
 * plutôt optimiste, raison de plus pour garder une marge avant l'autonomie réelle.
 */
public class FlightTimeEstimator {

    private FlightTimeEstimator() {}

    public static class Estimate {
        public final double distanceMeters;
        public final double durationSeconds;
        public final boolean exceedsWarningThreshold;
        public final boolean exceedsBatteryCapacity;

        Estimate(double distanceMeters, double durationSeconds) {
            this.distanceMeters = distanceMeters;
            this.durationSeconds = durationSeconds;
            double minutes = durationSeconds / 60.0;
            this.exceedsWarningThreshold = minutes > FlightSafetyConfig.FLIGHT_TIME_WARNING_MIN;
            this.exceedsBatteryCapacity = minutes > FlightSafetyConfig.BATTERY_FLIGHT_TIME_MIN;
        }

        /** Formatte la durée en "Xmin Ys" ou "Xs" si moins d'une minute. */
        public String formatDuration() {
            long totalSeconds = Math.round(durationSeconds);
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

    /**
     * Estime le temps de vol pour une seule liste de waypoints (une mission
     * segmentée), à la vitesse donnée.
     */
    public static Estimate estimate(List<Waypoint> waypoints, float speedMs) {
        double distance = totalDistanceMeters(waypoints);
        double seconds = speedMs > 0 ? distance / speedMs : 0;
        return new Estimate(distance, seconds);
    }

    /**
     * Estime le temps de vol cumulé pour TOUTES les missions d'une grille
     * (utile pour donner une vision globale, même si chaque mission segmentée
     * sera volée séparément avec recharge de batterie entre chacune).
     */
    public static Estimate estimateAll(List<List<Waypoint>> allMissions, float speedMs) {
        double totalDistance = 0;
        for (List<Waypoint> mission : allMissions) {
            totalDistance += totalDistanceMeters(mission);
        }
        double seconds = speedMs > 0 ? totalDistance / speedMs : 0;
        return new Estimate(totalDistance, seconds);
    }

    private static double totalDistanceMeters(List<Waypoint> waypoints) {
        double total = 0;
        for (int i = 0; i < waypoints.size() - 1; i++) {
            Waypoint a = waypoints.get(i);
            Waypoint b = waypoints.get(i + 1);
            total += haversineMeters(
                    a.coordinate.getLatitude(), a.coordinate.getLongitude(),
                    b.coordinate.getLatitude(), b.coordinate.getLongitude());
        }
        return total;
    }

    /** Distance grand-cercle entre deux points GPS, en mètres. */
    private static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        final double R = 6371000.0; // rayon moyen de la Terre en mètres
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return R * c;
    }
}