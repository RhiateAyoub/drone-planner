package com.pfa.droneplanner.utils;

/**
 * Configuration centrale de sécurité DronePlanner.
 *
 * IMPORTANT :
 * - Les caractéristiques MAVIC_2_* viennent des spécifications DJI.
 * - Les marges PLANNING_* sont des politiques prudentes de DronePlanner,
 *   PAS des valeurs garanties par DJI.
 * - Les données temps réel DJI doivent toujours avoir priorité
 *   sur les estimations de l'application.
 */
public final class FlightSafetyConfig {

    private FlightSafetyConfig() {
    }

    // ╔══════════════════════════════════════════════════════════════╗
    // ║ 🚁 MAVIC 2 PRO — DONNÉES CONSTRUCTEUR                     ║
    // ╚══════════════════════════════════════════════════════════════╝

    /** Capacité nominale batterie neuve. */
    public static final int MAVIC_2_DESIGN_CAPACITY_MAH = 3850;

    /** Tension nominale LiPo 4S. */
    public static final double MAVIC_2_NOMINAL_VOLTAGE_V = 15.4;

    /** Énergie nominale constructeur. */
    public static final double MAVIC_2_NOMINAL_ENERGY_WH = 59.29;

    /**
     * Référence constructeur uniquement.
     *
     * Ne PAS utiliser 31 minutes comme durée sûre de mission :
     * valeur mesurée dans des conditions idéales sans vent.
     */
    public static final double MAVIC_2_MAX_FLIGHT_TIME_REFERENCE_MIN = 31.0;

    /** Référence constructeur en vol stationnaire sans vent. */
    public static final double MAVIC_2_MAX_HOVER_REFERENCE_MIN = 29.0;

    /** Température minimale d'utilisation constructeur. */
    public static final float MAVIC_2_MIN_OPERATING_TEMP_C = -10f;

    /** Température maximale d'utilisation constructeur. */
    public static final float MAVIC_2_MAX_OPERATING_TEMP_C = 40f;


    // ╔══════════════════════════════════════════════════════════════╗
    // ║ 📍 LIMITES GÉNÉRALES DE VOL                               ║
    // ╚══════════════════════════════════════════════════════════════╝

    public static final float MIN_ALTITUDE_SDK_M = 20f;
    public static final float MAX_ALTITUDE_M = 130f;

    public static final float MIN_SPEED_MS = 0.5f;
    public static final float MAX_SPEED_MS = 15f;

    public static final double MAX_DISTANCE_OUTSIDE_ZONE_M = 50.0;


    // ╔══════════════════════════════════════════════════════════════╗
    // ║ 🧭 WAYPOINTS DJI                                           ║
    // ╚══════════════════════════════════════════════════════════════╝

    /**
     * Limite TECHNIQUE DJI.
     *
     * Ce nombre ne doit plus servir à décider
     * de la taille énergétique d'une mission.
     */
    public static final int MAX_WAYPOINTS_PER_DJI_MISSION = 99;

    /**
     * Une mission waypoint DJI doit contenir au moins 2 points.
     */
    public static final int MIN_WAYPOINTS_PER_DJI_MISSION = 2;


    // ╔══════════════════════════════════════════════════════════════╗
    // ║ 🔋 POLITIQUE BATTERIE DRONEPLANNER                         ║
    // ╚══════════════════════════════════════════════════════════════╝

    /**
     * Batterie souhaitée pour commencer une mission avec une bonne marge.
     * Cette valeur est seulement un CONSEIL UI : elle ne bloque pas le départ.
     */
    public static final int BATTERY_PREFERRED_START_PERCENT = 95;

    /**
     * Seuil métier demandé pour le changement de batterie.
     *
     * Règle :
     * - batterie > 30 % : départ possible si les autres contrôles pré-vol sont OK ;
     * - batterie <= 30 % : ne pas démarrer / demander un remplacement ;
     * - en vol, 30 % est le plancher de retour, sauf si DJI impose un retour plus tôt.
     */
    public static final int BATTERY_CHANGE_THRESHOLD_PERCENT = 30;

    /** Le départ doit être strictement au-dessus du seuil de changement. */
    public static final int MIN_BATTERY_TO_START_PERCENT =
            BATTERY_CHANGE_THRESHOLD_PERCENT + 1;

    /**
     * Premier avertissement informatif.
     *
     * Ce seuil NE déclenche pas automatiquement un RTH.
     */
    public static final int BATTERY_LOW_WARNING_PERCENT = 40;

    /**
     * Réserve minimale protégée par DronePlanner.
     *
     * Le futur seuil réel sera :
     *
     * max(
     *      cette valeur,
     *      batterie demandée par DJI pour rentrer + marge
     * )
     */
    public static final int MIN_PROTECTED_RESERVE_PERCENT =
            BATTERY_CHANGE_THRESHOLD_PERCENT;

    /**
     * Marge supplémentaire ajoutée au calcul DJI GoHomeAssessment.
     *
     * Exemple :
     *
     * DJI estime retour = 24 %
     * DronePlanner ajoute 10 %
     * seuil dynamique = 34 %
     *
     * Politique interne DronePlanner.
     */
    public static final int DYNAMIC_RTH_EXTRA_MARGIN_PERCENT = 10;

    /**
     * Ancienne constante conservée pour compatibilité avec
     * le code existant.
     *
     * Elle représente maintenant seulement le plancher de réserve.
     */
    public static final int BATTERY_AUTO_RTH_PERCENT =
            MIN_PROTECTED_RESERVE_PERCENT;

    /**
     * Niveau d'urgence absolue.
     *
     * Il ne sera PLUS utilisé comme seuil principal de retour.
     * Le calcul dynamique DJI doit agir bien avant lorsque nécessaire.
     */
    public static final int BATTERY_CRITICAL_PERCENT = 15;


    // ╔══════════════════════════════════════════════════════════════╗
    // ║ 🌡 TEMPÉRATURE BATTERIE                                    ║
    // ╚══════════════════════════════════════════════════════════════╝

    /**
     * Sous cette température, on augmente fortement la prudence.
     *
     * Ce n'est PAS la limite constructeur.
     * C'est un seuil de warning de DronePlanner.
     */
    public static final float BATTERY_COLD_WARNING_C = 15f;


    // ╔══════════════════════════════════════════════════════════════╗
    // ║ ⚡ MODÈLE ÉNERGÉTIQUE PRÉVISIONNEL                         ║
    // ╚══════════════════════════════════════════════════════════════╝

    /**
     * Puissance de départ utilisée seulement lorsque nous n'avons
     * pas encore suffisamment de mesures électriques réelles.
     *
     * Valeur volontairement prudente.
     *
     * Ce n'est PAS une spécification DJI.
     */
    public static final double PLANNING_BASE_POWER_W = 130.0;

    /**
     * +20 % sur l'énergie estimée pour couvrir :
     * - virages,
     * - ralentissements,
     * - petites corrections,
     * - différence entre modèle et terrain,
     * - variations de batterie.
     *
     * Politique interne DronePlanner.
     */
    public static final double PLANNING_UNCERTAINTY_FACTOR = 1.20;

    /**
     * Facteur supplémentaire lorsque batterie froide.
     */
    public static final double PLANNING_COLD_FACTOR = 1.15;

    /**
     * Facteur supplémentaire si DJI signale un vent LEVEL_1.
     *
     * Un vent LEVEL_2 sera traité comme condition
     * non adaptée au démarrage d'une mission automatique.
     */
    public static final double PLANNING_WIND_LEVEL_1_FACTOR = 1.20;


    // ╔══════════════════════════════════════════════════════════════╗
    // ║ 🛫 MODÈLE DE TRAJET                                        ║
    // ╚══════════════════════════════════════════════════════════════╝

    /**
     * Vitesse utilisée par notre estimation du retour.
     *
     * Ce n'est pas une vitesse RTH garantie par DJI.
     */
    public static final double RETURN_MODEL_SPEED_MS = 8.0;

    /**
     * Montée conservatrice utilisée par le modèle énergétique.
     */
    public static final double CLIMB_MODEL_SPEED_MS = 2.5;

    /**
     * Descente conservatrice utilisée par le modèle.
     */
    public static final double DESCENT_MODEL_SPEED_MS = 2.0;

    /**
     * Petit coût temporel ajouté pour chaque waypoint/virage.
     */
    public static final double TURN_OVERHEAD_SECONDS = 1.0;

    /**
     * Temps supplémentaire pour stabilisation,
     * accélérations et transitions.
     */
    public static final double FIXED_FLIGHT_OVERHEAD_SECONDS = 20.0;


    // ╔══════════════════════════════════════════════════════════════╗
    // ║ 🛰 GPS / HOME POINT                                        ║
    // ╚══════════════════════════════════════════════════════════════╝

    /**
     * Ancienne validation par nombre de satellites.
     *
     * On la garde comme filet de sécurité.
     * Nous ajouterons ensuite GPSSignalLevel DJI.
     */
    public static final int MIN_GPS_SATELLITES_FOR_MISSION = 6;

    public static final int GPS_COMFORT_SATELLITES = 10;


    // ╔══════════════════════════════════════════════════════════════╗
    // ║ ⏱ ANCIENNE LOGIQUE TEMPS — FILET DE SECOURS               ║
    // ╚══════════════════════════════════════════════════════════════╝

    /**
     * On garde temporairement ces constantes afin de ne pas casser
     * MainActivity/MissionActivity pendant la migration.
     *
     * Elles deviendront secondaires.
     */
    public static final double FLIGHT_TIME_WARNING_MIN = 18.0;

    public static final double FLIGHT_TIME_COMFORT_MAX_MIN = 18.0;

    public static final double FLIGHT_TIME_BLOCK_MIN = 20.0;

    public static final double BATTERY_FLIGHT_TIME_MIN =
            FLIGHT_TIME_BLOCK_MIN;

    /**
     * Temps utilisable indicatif par batterie pour l'estimation précoce dans MainActivity.
     * Valeur interne prudente cohérente avec une réserve de 30 %, pas une garantie DJI.
     */
    public static final double PLANNING_USABLE_TIME_PER_BATTERY_MIN = 20.0;


    // ╔══════════════════════════════════════════════════════════════╗
    // ║ 🧪 MODE TEST                                               ║
    // ╚══════════════════════════════════════════════════════════════╝

    public static final float TEST_DEFAULT_ALTITUDE_M =
            MIN_ALTITUDE_SDK_M;

    public static final float TEST_DEFAULT_SPEED_MS = 0.5f;

    public static final double TEST_MAX_AREA_HA = 1.0;

    public static final double TEST_OVERLAP_PCT = 0.20;
    public static final double TEST_SIDELAP_PCT = 0.20;


    // ╔══════════════════════════════════════════════════════════════╗
    // ║ 🚀 MODE PRODUCTION                                         ║
    // ╚══════════════════════════════════════════════════════════════╝

    public static final float PROD_DEFAULT_ALTITUDE_M = 80f;
    public static final float PROD_DEFAULT_SPEED_MS = 8f;

    public static final double PROD_OVERLAP_PCT = 0.80;
    public static final double PROD_SIDELAP_PCT = 0.70;


    // ╔══════════════════════════════════════════════════════════════╗
    // ║ 🔋 CALCULS BATTERIE                                        ║
    // ╚══════════════════════════════════════════════════════════════╝

    /**
     * Seuil de RTH dynamique.
     *
     * Si DJI fournit 0 ou une donnée indisponible,
     * le plancher de 30 % est utilisé.
     */
    public static int dynamicRthTriggerPercent(
            int djiBatteryNeededToGoHomePercent
    ) {
        int dynamic = MIN_PROTECTED_RESERVE_PERCENT;

        if (djiBatteryNeededToGoHomePercent > 0) {
            dynamic = Math.max(
                    MIN_PROTECTED_RESERVE_PERCENT,
                    djiBatteryNeededToGoHomePercent
                            + DYNAMIC_RTH_EXTRA_MARGIN_PERCENT
            );
        }

        return Math.min(100, dynamic);
    }

    /**
     * Énergie pleine estimée à partir de la capacité réelle
     * mesurée par la batterie DJI.
     */
    public static double fullEnergyWhFromCapacity(
            int fullChargeCapacityMah
    ) {
        if (fullChargeCapacityMah <= 0) {
            return MAVIC_2_NOMINAL_ENERGY_WH;
        }

        return (
                fullChargeCapacityMah
                        * MAVIC_2_NOMINAL_VOLTAGE_V
        ) / 1000.0;
    }

    /**
     * Santé approximative basée sur :
     *
     * FullChargeCapacity / DesignCapacity.
     *
     * Ne constitue pas un diagnostic médical/constructeur de batterie :
     * simplement un indicateur pour l'utilisateur et le planner.
     */
    public static double batteryCapacityHealthPercent(
            int fullChargeCapacityMah,
            int designCapacityMah
    ) {
        int design = designCapacityMah > 0
                ? designCapacityMah
                : MAVIC_2_DESIGN_CAPACITY_MAH;

        if (fullChargeCapacityMah <= 0 || design <= 0) {
            return -1.0;
        }

        return Math.min(
                100.0,
                (fullChargeCapacityMah * 100.0) / design
        );
    }

    /**
     * Énergie restante estimée.
     */
    public static double remainingEnergyWh(
            int fullChargeCapacityMah,
            int batteryPercent
    ) {
        if (batteryPercent < 0) {
            return 0.0;
        }

        return fullEnergyWhFromCapacity(fullChargeCapacityMah)
                * batteryPercent
                / 100.0;
    }

    /**
     * Facteur environnemental de planification.
     *
     * windWarningLevel :
     * 0 = aucun warning DJI
     * 1 = warning vent niveau 1
     * 2 = vent fort niveau 2
     */
    public static double planningEnvironmentFactor(
            float batteryTemperatureC,
            int windWarningLevel
    ) {
        double factor =
                PLANNING_UNCERTAINTY_FACTOR;

        if (batteryTemperatureC > -100
                && batteryTemperatureC < BATTERY_COLD_WARNING_C) {
            factor *= PLANNING_COLD_FACTOR;
        }

        if (windWarningLevel == 1) {
            factor *= PLANNING_WIND_LEVEL_1_FACTOR;
        }

        return factor;
    }


    // ╔══════════════════════════════════════════════════════════════╗
    // ║ ✅ VALIDATIONS                                              ║
    // ╚══════════════════════════════════════════════════════════════╝

    public enum FlightMode {
        TEST,
        PRODUCTION
    }

    public static class ValidationResult {

        public final boolean valid;
        public final String message;
        public final boolean isWarningOnly;

        private ValidationResult(
                boolean valid,
                String message,
                boolean isWarningOnly
        ) {
            this.valid = valid;
            this.message = message;
            this.isWarningOnly = isWarningOnly;
        }

        static ValidationResult ok() {
            return new ValidationResult(
                    true,
                    null,
                    false
            );
        }

        static ValidationResult okWithWarning(
                String warning
        ) {
            return new ValidationResult(
                    true,
                    warning,
                    true
            );
        }

        static ValidationResult error(
                String reason
        ) {
            return new ValidationResult(
                    false,
                    reason,
                    false
            );
        }
    }


    public static ValidationResult validateBatteryStart(
            int batteryPercent
    ) {
        if (batteryPercent < 0) {
            return ValidationResult.error(
                    "État de batterie indisponible."
            );
        }

        if (batteryPercent <= BATTERY_CHANGE_THRESHOLD_PERCENT) {
            return ValidationResult.error(
                    "Batterie à "
                            + batteryPercent
                            + "% : le départ exige une charge strictement supérieure à "
                            + BATTERY_CHANGE_THRESHOLD_PERCENT
                            + "%. Remplacez ou rechargez la batterie."
            );
        }

        if (batteryPercent
                < BATTERY_PREFERRED_START_PERCENT) {
            return ValidationResult.okWithWarning(
                    "Batterie à "
                            + batteryPercent
                            + "% : mission autorisable mais "
                            + BATTERY_PREFERRED_START_PERCENT
                            + "% ou plus est préférable."
            );
        }

        return ValidationResult.ok();
    }


    public static ValidationResult validateBatteryTemperature(
            float temperatureC
    ) {
        if (temperatureC < MAVIC_2_MIN_OPERATING_TEMP_C
                || temperatureC > MAVIC_2_MAX_OPERATING_TEMP_C) {

            return ValidationResult.error(
                    "Température batterie "
                            + temperatureC
                            + " °C hors plage d'utilisation "
                            + MAVIC_2_MIN_OPERATING_TEMP_C
                            + " à "
                            + MAVIC_2_MAX_OPERATING_TEMP_C
                            + " °C."
            );
        }

        if (temperatureC < BATTERY_COLD_WARNING_C) {
            return ValidationResult.okWithWarning(
                    "Batterie froide ("
                            + temperatureC
                            + " °C) : capacité et tension peuvent chuter davantage sous charge."
            );
        }

        return ValidationResult.ok();
    }


    public static ValidationResult validateAltitude(
            float altitudeM
    ) {
        if (altitudeM < MIN_ALTITUDE_SDK_M) {
            return ValidationResult.error(
                    "Altitude "
                            + altitudeM
                            + "m refusée : le SDK DJI n'accepte pas de mission "
                            + "automatique sous "
                            + (int) MIN_ALTITUDE_SDK_M
                            + "m. Pour voler à "
                            + altitudeM
                            + "m, pilotez MANUELLEMENT avec la télécommande."
            );
        }

        if (altitudeM > MAX_ALTITUDE_M) {
            return ValidationResult.error(
                    "Altitude "
                            + altitudeM
                            + "m refusée : dépasse le maximum autorisé par l'app ("
                            + (int) MAX_ALTITUDE_M
                            + "m)."
            );
        }

        if (altitudeM <= MIN_ALTITUDE_SDK_M + 10f) {
            return ValidationResult.okWithWarning(
                    "Altitude très basse ("
                            + altitudeM
                            + "m) : risque de collision avec arbres, bâtiments ou reliefs."
            );
        }

        return ValidationResult.ok();
    }


    public static ValidationResult validateSpeed(
            float speedMs
    ) {
        if (speedMs < MIN_SPEED_MS) {
            return ValidationResult.error(
                    "Vitesse "
                            + speedMs
                            + " m/s refusée : minimum autorisé "
                            + MIN_SPEED_MS
                            + " m/s."
            );
        }

        if (speedMs > MAX_SPEED_MS) {
            return ValidationResult.error(
                    "Vitesse "
                            + speedMs
                            + " m/s refusée : maximum autorisé "
                            + MAX_SPEED_MS
                            + " m/s."
            );
        }

        return ValidationResult.ok();
    }


    public static float clampAltitude(
            float altitudeM
    ) {
        return Math.max(
                MIN_ALTITUDE_SDK_M,
                Math.min(
                        MAX_ALTITUDE_M,
                        altitudeM
                )
        );
    }


    public static float clampSpeed(
            float speedMs
    ) {
        return Math.max(
                MIN_SPEED_MS,
                Math.min(
                        MAX_SPEED_MS,
                        speedMs
                )
        );
    }


    public static double overlapForMode(
            FlightMode mode
    ) {
        return mode == FlightMode.TEST
                ? TEST_OVERLAP_PCT
                : PROD_OVERLAP_PCT;
    }


    public static double sidelapForMode(
            FlightMode mode
    ) {
        return mode == FlightMode.TEST
                ? TEST_SIDELAP_PCT
                : PROD_SIDELAP_PCT;
    }
}