package com.pfa.droneplanner.utils;

/**
 * Centralise TOUTES les limites de sécurité de vol de l'application.
 *
 * Objectif : un seul endroit où on définit "ce qui est permis", pour éviter
 * que des valeurs dangereuses se glissent dans un coin du code sans contrôle.
 *
 * Deux modes :
 *  - TEST       : pensé pour les premiers vols réels, zone réduite, altitude
 *                 et vitesse minimales autorisées par le SDK DJI.
 *  - PRODUCTION : paramètres de mission réelle (ex : Sidi Maafa).
 *
 * IMPORTANT — limite logicielle DJI :
 * Le SDK DJI Waypoint Mission v4 refuse en général les altitudes de mission
 * inférieures à ~MIN_ALTITUDE_SDK_M (dépend du firmware/produit, mais 20m est
 * une valeur sûre et largement supportée). Pour voler à 1-2m, il faut piloter
 * MANUELLEMENT (stick), pas via une mission automatique. L'app ne doit jamais
 * laisser croire qu'une mission automatique peut descendre sous cette limite.
 */
public final class FlightSafetyConfig {

    private FlightSafetyConfig() {}

    // ─────────────────────────────────────────────────────────────────────
    // Limites absolues (jamais dépassées, quel que soit le mode)
    // ─────────────────────────────────────────────────────────────────────

    /** Altitude minimale acceptée par une mission waypoint DJI (SDK v4). */
    public static final float MIN_ALTITUDE_SDK_M = 20f;

    /** Altitude maximale autorisée par l'app (sécurité + réglementation locale habituelle). */
    public static final float MAX_ALTITUDE_M = 130f;

    /** Vitesse minimale qu'on autorise sur une mission automatique. */
    public static final float MIN_SPEED_MS = 0.5f;

    /** Vitesse maximale autorisée par l'app (Mavic 2 Pro plafonné en mission auto). */
    public static final float MAX_SPEED_MS = 15f;

    /** Seuil de batterie où on déclenche un RTH automatique si pas déjà en retour. */
    public static final int BATTERY_AUTO_RTH_PERCENT = 25;

    /** Seuil de batterie critique : on log/alerte fortement même si déjà en RTH. */
    public static final int BATTERY_CRITICAL_PERCENT = 15;

    /** Distance maximale (mètres) tolérée hors du polygone de mission avant alerte "hors zone". */
    public static final double MAX_DISTANCE_OUTSIDE_ZONE_M = 50.0;

    /**
     * Autonomie batterie estimée du drone, en minutes (annoncée/mesurée pour ce modèle).
     * Utilisée uniquement pour comparer le temps de vol estimé d'une mission à
     * l'autonomie réelle — PAS comme garantie ; le vent, le froid, l'âge de la
     * batterie réduisent cette valeur en pratique.
     */
    public static final double BATTERY_FLIGHT_TIME_MIN = 20.0;

    /**
     * Seuil d'alerte sur le temps de vol estimé d'UNE mission (avant segmentation
     * en plusieurs si besoin). Volontairement sous BATTERY_FLIGHT_TIME_MIN (20 min)
     * pour garder une marge de sécurité : vent, virages, RTH en fin de mission,
     * vieillissement de la batterie consomment du temps non compté dans une
     * estimation simple "distance / vitesse".
     */
    public static final double FLIGHT_TIME_WARNING_MIN = 15.0;

    // ─────────────────────────────────────────────────────────────────────
    // Mode TEST — premier vol terrain, zone réduite, drone neuf pour l'app
    // ─────────────────────────────────────────────────────────────────────

    /** Altitude par défaut en mode test : la plus basse acceptée par le SDK. */
    public static final float TEST_DEFAULT_ALTITUDE_M = MIN_ALTITUDE_SDK_M; // 20m

    /** Vitesse par défaut en mode test : très lente. */
    public static final float TEST_DEFAULT_SPEED_MS = 0.5f;

    /** Surface max raisonnable pour un premier test (zone genre terrain de foot / parking). */
    public static final double TEST_MAX_AREA_HA = 1.0;

    /**
     * Overlap/sidelap en mode TEST : volontairement réduits par rapport à la
     * production. Ces valeurs ne servent qu'à valider que le système fonctionne
     * (segmentation, upload, vol séquentiel, RTH) — PAS à produire des photos
     * exploitables en photogrammétrie. Avec l'altitude minimale du mode TEST
     * (20m), un overlap/sidelap de production (80%/70%) générerait un nombre de
     * waypoints disproportionné pour une petite zone de test (ex : ~190 WP sur
     * 0.5 ha), sans aucune valeur ajoutée puisque les photos ne sont pas utilisées.
     */
    public static final double TEST_OVERLAP_PCT = 0.20;
    public static final double TEST_SIDELAP_PCT = 0.20;

    // ─────────────────────────────────────────────────────────────────────
    // Mode PRODUCTION — mission réelle Sidi Maafa
    // ─────────────────────────────────────────────────────────────────────

    public static final float PROD_DEFAULT_ALTITUDE_M = 80f;
    public static final float PROD_DEFAULT_SPEED_MS = 8f;

    /** Overlap/sidelap de production, pensés pour une photogrammétrie exploitable. */
    public static final double PROD_OVERLAP_PCT = 0.80;
    public static final double PROD_SIDELAP_PCT = 0.70;

    // ─────────────────────────────────────────────────────────────────────
    // Validation
    // ─────────────────────────────────────────────────────────────────────

    public enum FlightMode { TEST, PRODUCTION }

    public static class ValidationResult {
        public final boolean valid;
        public final String message; // explication si invalid, ou avertissement si valid
        public final boolean isWarningOnly;

        private ValidationResult(boolean valid, String message, boolean isWarningOnly) {
            this.valid = valid;
            this.message = message;
            this.isWarningOnly = isWarningOnly;
        }

        static ValidationResult ok() {
            return new ValidationResult(true, null, false);
        }

        static ValidationResult okWithWarning(String warning) {
            return new ValidationResult(true, warning, true);
        }

        static ValidationResult error(String reason) {
            return new ValidationResult(false, reason, false);
        }
    }

    /**
     * Valide une altitude voulue par l'utilisateur.
     * Ne laisse JAMAIS passer une valeur hors des bornes absolues.
     */
    public static ValidationResult validateAltitude(float altitudeM) {
        if (altitudeM < MIN_ALTITUDE_SDK_M) {
            return ValidationResult.error(
                    "Altitude " + altitudeM + "m refusée : le SDK DJI n'accepte pas de mission " +
                            "automatique sous " + (int) MIN_ALTITUDE_SDK_M + "m. " +
                            "Pour voler à " + altitudeM + "m, pilotez MANUELLEMENT avec la télécommande, " +
                            "switch sur P-mode, sans lancer de mission automatique.");
        }
        if (altitudeM > MAX_ALTITUDE_M) {
            return ValidationResult.error(
                    "Altitude " + altitudeM + "m refusée : dépasse le maximum autorisé par l'app (" +
                            (int) MAX_ALTITUDE_M + "m).");
        }
        if (altitudeM <= MIN_ALTITUDE_SDK_M + 10f) {
            return ValidationResult.okWithWarning(
                    "Altitude très basse (" + altitudeM + "m) : risque de collision avec arbres, " +
                            "bâtiments ou reliefs. Vérifiez que la zone est parfaitement dégagée.");
        }
        return ValidationResult.ok();
    }

    /**
     * Valide une vitesse voulue par l'utilisateur.
     */
    public static ValidationResult validateSpeed(float speedMs) {
        if (speedMs < MIN_SPEED_MS) {
            return ValidationResult.error(
                    "Vitesse " + speedMs + " m/s refusée : minimum autorisé " + MIN_SPEED_MS + " m/s.");
        }
        if (speedMs > MAX_SPEED_MS) {
            return ValidationResult.error(
                    "Vitesse " + speedMs + " m/s refusée : maximum autorisé " + MAX_SPEED_MS + " m/s.");
        }
        return ValidationResult.ok();
    }

    /** Clamp utilitaire, à n'utiliser qu'après avoir prévenu l'utilisateur. */
    public static float clampAltitude(float altitudeM) {
        return Math.max(MIN_ALTITUDE_SDK_M, Math.min(MAX_ALTITUDE_M, altitudeM));
    }

    public static float clampSpeed(float speedMs) {
        return Math.max(MIN_SPEED_MS, Math.min(MAX_SPEED_MS, speedMs));
    }

    /** Overlap (frontal) à utiliser pour la génération de grille selon le mode. */
    public static double overlapForMode(FlightMode mode) {
        return mode == FlightMode.TEST ? TEST_OVERLAP_PCT : PROD_OVERLAP_PCT;
    }

    /** Sidelap (latéral) à utiliser pour la génération de grille selon le mode. */
    public static double sidelapForMode(FlightMode mode) {
        return mode == FlightMode.TEST ? TEST_SIDELAP_PCT : PROD_SIDELAP_PCT;
    }
}