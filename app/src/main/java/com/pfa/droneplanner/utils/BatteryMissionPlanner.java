package com.pfa.droneplanner.utils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import dji.common.mission.waypoint.Waypoint;

/**
 * Estimateur énergétique DronePlanner.
 *
 * IMPORTANT : cette classe NE découpe plus la mission selon la batterie.
 * Le découpage éventuel dans {@link Plan#missions} est uniquement technique,
 * afin de respecter la limite DJI de 99 waypoints par WaypointMission.
 *
 * La logique batterie demandée est maintenant :
 * - planification : estimer durée totale + nombre indicatif de batteries ;
 * - exécution : lire la batterie réellement installée ;
 * - si le seuil de retour est atteint : checkpoint -> RTH -> remplacement
 *   batterie -> nouveau pré-vol -> reprise de la partie restante.
 *
 * Les estimations restent des hypothèses DronePlanner et ne remplacent jamais
 * GoHomeAssessment, BatteryThresholdBehavior, Smart RTH ni le Flight Controller DJI.
 */
public final class BatteryMissionPlanner {

    private BatteryMissionPlanner() {
    }

    private static final double PHOTO_CAPTURE_BUDGET_SEC_PER_WAYPOINT = 4.0;

    public static final class SegmentEstimate {
        public final int firstGlobalWaypointIndex;
        public final int lastGlobalWaypointIndex;
        public final int waypointCount;

        public final double homeToFirstM;
        public final double workDistanceM;
        public final double lastToHomeM;
        public final double totalHorizontalDistanceM;
        public final double farthestDistanceFromHomeM;

        public final double estimatedDurationSec;
        public final double estimatedEnergyWh;
        public final double estimatedBatteryUsePercent;
        public final double predictedBatteryAtHomePercent;

        public final int protectedReservePercent;
        public final int minimumStartBatteryPercent;
        public final boolean energyAcceptable;

        private SegmentEstimate(
                int firstGlobalWaypointIndex,
                int lastGlobalWaypointIndex,
                int waypointCount,
                double homeToFirstM,
                double workDistanceM,
                double lastToHomeM,
                double totalHorizontalDistanceM,
                double farthestDistanceFromHomeM,
                double estimatedDurationSec,
                double estimatedEnergyWh,
                double estimatedBatteryUsePercent,
                double predictedBatteryAtHomePercent,
                int protectedReservePercent,
                int minimumStartBatteryPercent,
                boolean energyAcceptable
        ) {
            this.firstGlobalWaypointIndex = firstGlobalWaypointIndex;
            this.lastGlobalWaypointIndex = lastGlobalWaypointIndex;
            this.waypointCount = waypointCount;
            this.homeToFirstM = homeToFirstM;
            this.workDistanceM = workDistanceM;
            this.lastToHomeM = lastToHomeM;
            this.totalHorizontalDistanceM = totalHorizontalDistanceM;
            this.farthestDistanceFromHomeM = farthestDistanceFromHomeM;
            this.estimatedDurationSec = estimatedDurationSec;
            this.estimatedEnergyWh = estimatedEnergyWh;
            this.estimatedBatteryUsePercent = estimatedBatteryUsePercent;
            this.predictedBatteryAtHomePercent = predictedBatteryAtHomePercent;
            this.protectedReservePercent = protectedReservePercent;
            this.minimumStartBatteryPercent = minimumStartBatteryPercent;
            this.energyAcceptable = energyAcceptable;
        }

        public double getDurationMinutes() {
            return estimatedDurationSec / 60.0;
        }

        public String formatDuration() {
            int totalSeconds = Math.max(0, (int) Math.round(estimatedDurationSec));
            int minutes = totalSeconds / 60;
            int seconds = totalSeconds % 60;
            return String.format(Locale.FRANCE, "%d min %02d s", minutes, seconds);
        }

        public String formatDistance() {
            if (totalHorizontalDistanceM >= 1000.0) {
                return String.format(Locale.FRANCE, "%.2f km", totalHorizontalDistanceM / 1000.0);
            }
            return String.format(Locale.FRANCE, "%.0f m", totalHorizontalDistanceM);
        }

        public String formatEnergy() {
            return String.format(Locale.FRANCE, "%.1f Wh", estimatedEnergyWh);
        }

        public String formatBatteryUse() {
            return String.format(Locale.FRANCE, "%.1f %%", estimatedBatteryUsePercent);
        }
    }

    public static final class Plan {
        public final boolean valid;
        public final String message;

        /** Blocs TECHNIQUES DJI, jamais des segments calculés selon la batterie. */
        public final List<List<Waypoint>> missions;

        /** Une estimation par bloc technique, même index que missions. */
        public final List<SegmentEstimate> estimates;

        /** Référence conservée pour compatibilité ; l'estimation utilise 100 %. */
        public final int planningStartBatteryPercent;

        public final double estimatedFullBatteryEnergyWh;
        public final int protectedReservePercent;

        /** Sommes sur tous les blocs techniques réellement prévus. */
        public final double totalEstimatedDurationSec;
        public final double totalEstimatedEnergyWh;
        public final double totalEstimatedBatteryUsePercent;

        /** Nombre INDICATIF de batteries pleines nécessaires avec la réserve protégée. */
        public final int estimatedBatteryCount;

        private Plan(
                boolean valid,
                String message,
                List<List<Waypoint>> missions,
                List<SegmentEstimate> estimates,
                int planningStartBatteryPercent,
                double estimatedFullBatteryEnergyWh,
                int protectedReservePercent,
                double totalEstimatedDurationSec,
                double totalEstimatedEnergyWh,
                double totalEstimatedBatteryUsePercent,
                int estimatedBatteryCount
        ) {
            this.valid = valid;
            this.message = message;
            this.missions = missions;
            this.estimates = estimates;
            this.planningStartBatteryPercent = planningStartBatteryPercent;
            this.estimatedFullBatteryEnergyWh = estimatedFullBatteryEnergyWh;
            this.protectedReservePercent = protectedReservePercent;
            this.totalEstimatedDurationSec = totalEstimatedDurationSec;
            this.totalEstimatedEnergyWh = totalEstimatedEnergyWh;
            this.totalEstimatedBatteryUsePercent = totalEstimatedBatteryUsePercent;
            this.estimatedBatteryCount = estimatedBatteryCount;
        }

        public static Plan error(String message) {
            return new Plan(
                    false,
                    message,
                    Collections.emptyList(),
                    Collections.emptyList(),
                    100,
                    0.0,
                    FlightSafetyConfig.MIN_PROTECTED_RESERVE_PERCENT,
                    0.0,
                    0.0,
                    0.0,
                    0
            );
        }

        public int missionCount() {
            return missions.size();
        }

        public double getTotalDurationMinutes() {
            return totalEstimatedDurationSec / 60.0;
        }

        public String formatTotalDuration() {
            int totalSeconds = Math.max(0, (int) Math.round(totalEstimatedDurationSec));
            int minutes = totalSeconds / 60;
            int seconds = totalSeconds % 60;
            return String.format(Locale.FRANCE, "%d min %02d s", minutes, seconds);
        }
    }

    /**
     * Construit un plan d'ESTIMATION.
     *
     * La mission n'est jamais découpée selon le niveau de batterie actuel.
     * Le paramètre planningStartBatteryPercent est conservé pour compatibilité
     * de signature mais n'est pas utilisé pour décider les bornes des blocs.
     */
    public static Plan plan(
            List<Waypoint> allWaypoints,
            double homeLatitude,
            double homeLongitude,
            float missionAltitudeM,
            float missionSpeedMs,
            int planningStartBatteryPercent,
            int fullChargeCapacityMah,
            float batteryTemperatureC,
            int windWarningLevel
    ) {
        if (allWaypoints == null || allWaypoints.isEmpty()) {
            return Plan.error("Aucun waypoint à estimer.");
        }

        if (allWaypoints.size() < FlightSafetyConfig.MIN_WAYPOINTS_PER_DJI_MISSION) {
            return Plan.error(
                    "Une mission DJI nécessite au moins "
                            + FlightSafetyConfig.MIN_WAYPOINTS_PER_DJI_MISSION
                            + " waypoints."
            );
        }

        if (!isValidCoordinate(homeLatitude, homeLongitude)) {
            return Plan.error("Coordonnées du Home Point invalides.");
        }

        float safeSpeed = FlightSafetyConfig.clampSpeed(missionSpeedMs);
        float safeAltitude = FlightSafetyConfig.clampAltitude(missionAltitudeM);

        double fullEnergyWh = FlightSafetyConfig.fullEnergyWhFromCapacity(fullChargeCapacityMah);
        if (fullEnergyWh <= 0.0) {
            fullEnergyWh = FlightSafetyConfig.MAVIC_2_NOMINAL_ENERGY_WH;
        }

        int protectedReserve = FlightSafetyConfig.MIN_PROTECTED_RESERVE_PERCENT;
        final int referenceStartBatteryPercent = 100;

        List<List<Waypoint>> technicalMissions = buildTechnicalSegments(allWaypoints);
        List<SegmentEstimate> estimates = new ArrayList<>();

        int globalStart = 0;
        double totalDurationSec = 0.0;
        double totalEnergyWh = 0.0;

        for (List<Waypoint> segment : technicalMissions) {
            int globalEnd = globalStart + segment.size() - 1;

            SegmentEstimate estimate = estimateSegment(
                    allWaypoints,
                    globalStart,
                    globalEnd,
                    homeLatitude,
                    homeLongitude,
                    safeAltitude,
                    safeSpeed,
                    referenceStartBatteryPercent,
                    fullEnergyWh,
                    protectedReserve,
                    batteryTemperatureC,
                    windWarningLevel
            );

            estimates.add(estimate);
            totalDurationSec += estimate.estimatedDurationSec;
            totalEnergyWh += estimate.estimatedEnergyWh;
            globalStart = globalEnd + 1;
        }

        double totalUsePercent = fullEnergyWh > 0.0
                ? totalEnergyWh * 100.0 / fullEnergyWh
                : 100.0;

        double usablePercentPerBattery = Math.max(
                1.0,
                100.0 - protectedReserve
        );

        int estimatedBatteryCount = Math.max(
                1,
                (int) Math.ceil(totalUsePercent / usablePercentPerBattery)
        );

        String message =
                "Mission complète estimée : "
                        + technicalMissions.size()
                        + " bloc(s) technique(s) DJI, "
                        + estimatedBatteryCount
                        + " batterie(s) estimée(s). Aucun découpage selon la batterie.";

        return new Plan(
                true,
                message,
                technicalMissions,
                estimates,
                referenceStartBatteryPercent,
                fullEnergyWh,
                protectedReserve,
                totalDurationSec,
                totalEnergyWh,
                totalUsePercent,
                estimatedBatteryCount
        );
    }

    private static List<List<Waypoint>> buildTechnicalSegments(List<Waypoint> allWaypoints) {
        List<List<Waypoint>> result = new ArrayList<>();
        int max = FlightSafetyConfig.MAX_WAYPOINTS_PER_DJI_MISSION;
        int min = FlightSafetyConfig.MIN_WAYPOINTS_PER_DJI_MISSION;

        int start = 0;
        while (start < allWaypoints.size()) {
            int remaining = allWaypoints.size() - start;
            int size = Math.min(max, remaining);

            // Éviter un dernier bloc DJI d'un seul waypoint.
            if (remaining > max && remaining - size == 1) {
                size--;
            }

            if (size < min) {
                if (!result.isEmpty()) {
                    List<Waypoint> previous = result.get(result.size() - 1);
                    previous.addAll(allWaypoints.subList(start, allWaypoints.size()));
                }
                break;
            }

            result.add(new ArrayList<>(allWaypoints.subList(start, start + size)));
            start += size;
        }

        return result;
    }

    private static SegmentEstimate estimateSegment(
            List<Waypoint> allWaypoints,
            int startIndex,
            int endIndex,
            double homeLatitude,
            double homeLongitude,
            float altitudeM,
            float speedMs,
            int startBatteryPercent,
            double fullEnergyWh,
            int protectedReservePercent,
            float batteryTemperatureC,
            int windWarningLevel
    ) {
        Waypoint first = allWaypoints.get(startIndex);
        Waypoint last = allWaypoints.get(endIndex);

        double homeToFirstM = distanceMeters(
                homeLatitude,
                homeLongitude,
                first.coordinate.getLatitude(),
                first.coordinate.getLongitude()
        );

        double workDistanceM = 0.0;
        double farthestDistanceFromHomeM = 0.0;

        for (int i = startIndex; i <= endIndex; i++) {
            Waypoint current = allWaypoints.get(i);

            double currentDistanceFromHome = distanceMeters(
                    homeLatitude,
                    homeLongitude,
                    current.coordinate.getLatitude(),
                    current.coordinate.getLongitude()
            );
            farthestDistanceFromHomeM = Math.max(
                    farthestDistanceFromHomeM,
                    currentDistanceFromHome
            );

            if (i > startIndex) {
                Waypoint previous = allWaypoints.get(i - 1);
                workDistanceM += distanceMeters(
                        previous.coordinate.getLatitude(),
                        previous.coordinate.getLongitude(),
                        current.coordinate.getLatitude(),
                        current.coordinate.getLongitude()
                );
            }
        }

        double lastToHomeM = distanceMeters(
                last.coordinate.getLatitude(),
                last.coordinate.getLongitude(),
                homeLatitude,
                homeLongitude
        );

        double totalHorizontalDistanceM = homeToFirstM + workDistanceM + lastToHomeM;
        double safeSpeedMs = Math.max(FlightSafetyConfig.MIN_SPEED_MS, speedMs);
        double horizontalTimeSec = totalHorizontalDistanceM / safeSpeedMs;

        double climbTimeSec = altitudeM / FlightSafetyConfig.CLIMB_MODEL_SPEED_MS;
        double descentTimeSec = altitudeM / FlightSafetyConfig.DESCENT_MODEL_SPEED_MS;

        int waypointCount = endIndex - startIndex + 1;
        int turnCount = Math.max(0, waypointCount - 1);
        double turnTimeSec = turnCount * FlightSafetyConfig.TURN_OVERHEAD_SECONDS;
        double photoActionTimeSec = waypointCount * PHOTO_CAPTURE_BUDGET_SEC_PER_WAYPOINT;

        double estimatedDurationSec =
                horizontalTimeSec
                        + climbTimeSec
                        + descentTimeSec
                        + turnTimeSec
                        + photoActionTimeSec
                        + FlightSafetyConfig.FIXED_FLIGHT_OVERHEAD_SECONDS;

        double environmentFactor = FlightSafetyConfig.planningEnvironmentFactor(
                batteryTemperatureC,
                windWarningLevel
        );

        double modeledPowerW = FlightSafetyConfig.PLANNING_BASE_POWER_W * environmentFactor;
        double estimatedEnergyWh = modeledPowerW * estimatedDurationSec / 3600.0;

        double estimatedBatteryUsePercent = fullEnergyWh > 0.0
                ? estimatedEnergyWh * 100.0 / fullEnergyWh
                : 100.0;

        double predictedBatteryAtHomePercent =
                startBatteryPercent - estimatedBatteryUsePercent;

        int minimumStartBatteryPercent = clampPercent(
                (int) Math.ceil(estimatedBatteryUsePercent + protectedReservePercent)
        );

        boolean acceptable = predictedBatteryAtHomePercent >= protectedReservePercent;

        return new SegmentEstimate(
                startIndex,
                endIndex,
                waypointCount,
                homeToFirstM,
                workDistanceM,
                lastToHomeM,
                totalHorizontalDistanceM,
                farthestDistanceFromHomeM,
                estimatedDurationSec,
                estimatedEnergyWh,
                estimatedBatteryUsePercent,
                predictedBatteryAtHomePercent,
                protectedReservePercent,
                minimumStartBatteryPercent,
                acceptable
        );
    }

    private static double distanceMeters(
            double lat1,
            double lon1,
            double lat2,
            double lon2
    ) {
        final double earthRadiusM = 6_371_000.0;

        double lat1Rad = Math.toRadians(lat1);
        double lat2Rad = Math.toRadians(lat2);
        double deltaLat = Math.toRadians(lat2 - lat1);
        double deltaLon = Math.toRadians(lon2 - lon1);

        double sinLat = Math.sin(deltaLat / 2.0);
        double sinLon = Math.sin(deltaLon / 2.0);

        double a = sinLat * sinLat
                + Math.cos(lat1Rad) * Math.cos(lat2Rad) * sinLon * sinLon;
        a = Math.max(0.0, Math.min(1.0, a));

        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
        return earthRadiusM * c;
    }

    private static boolean isValidCoordinate(double latitude, double longitude) {
        return !Double.isNaN(latitude)
                && !Double.isNaN(longitude)
                && !Double.isInfinite(latitude)
                && !Double.isInfinite(longitude)
                && latitude >= -90.0
                && latitude <= 90.0
                && longitude >= -180.0
                && longitude <= 180.0;
    }

    private static int clampPercent(int percent) {
        return Math.max(0, Math.min(100, percent));
    }
}
