package com.pfa.droneplanner.utils;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

import dji.common.flightcontroller.FlightControllerState;
import dji.common.battery.BatteryState;
import dji.sdk.flightcontroller.FlightController;
import dji.sdk.products.Aircraft;
import dji.sdk.sdkmanager.DJISDKManager;

/**
 * Surveille en continu l'état vital du drone : altitude, vitesse, batterie,
 * signal GPS, mode de vol (manuel / mission / RTH).
 *
 * Déclenche des callbacks de sécurité (failsafes) :
 *  - batterie faible  → recommandation de RTH
 *  - batterie critique → RTH forcé automatiquement
 *  - perte du nombre de satellites GPS → alerte (le SDK gère lui-même
 *    l'atterrissage/hover de sécurité en cas de perte totale de signal RC,
 *    mais on remonte l'info à l'utilisateur)
 *
 * Cette classe NE remplace PAS les sécurités internes du firmware DJI
 * (failsafe RC, atterrissage auto batterie critique géré par le drone lui
 * même) : elle vient EN PLUS, côté app, pour informer l'utilisateur et lui
 * permettre de réagir plus tôt (avant que le firmware n'agisse seul).
 */
public class FlightTelemetryMonitor {

    public interface TelemetryListener {
        void onTelemetryUpdate(TelemetrySnapshot snapshot);
        /** Appelé une seule fois lors du franchissement du seuil critique. */
        void onAutoRTHTriggered(String reason);
        /** Appelé une seule fois lors du passage sous le seuil "faible". */
        void onLowBatteryWarning(int percent);
    }

    public static class TelemetrySnapshot {
        public float altitudeM = 0f;
        public float horizontalSpeedMs = 0f;
        public float verticalSpeedMs = 0f;
        public int batteryPercent = -1;
        public int gpsSatelliteCount = -1;
        public boolean gpsSignalWeak = false;
        public boolean isFlying = false;
        public boolean isGoingHome = false;
        public boolean motorsOn = false;
        public String flightModeString = "—";
        // Position GPS horizontale du drone, pour le suivi en temps réel sur la carte.
        // hasValidPosition = false si la donnée n'est pas (encore) disponible — le SDK
        // DJI peut retourner des coordonnées invalides (souvent proches de 0,0 ou NaN)
        // tant que le GPS n'a pas de fix, donc on ne se contente pas de vérifier que
        // l'objet location n'est pas null.
        public double latitude = 0.0;
        public double longitude = 0.0;
        public boolean hasValidPosition = false;
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<TelemetryListener> listeners = new ArrayList<>();

    private boolean autoRthFired = false;
    private boolean lowBatteryWarned = false;

    private boolean attached = false;

    public void addListener(TelemetryListener l) {
        listeners.add(l);
    }

    public void removeListener(TelemetryListener l) {
        listeners.remove(l);
    }

    /** Réinitialise les drapeaux "déjà déclenché" — à appeler au début d'une nouvelle mission. */
    public void resetFailsafeFlags() {
        autoRthFired = false;
        lowBatteryWarned = false;
    }

    private FlightController getFlightController() {
        try {
            Object product = DJISDKManager.getInstance().getProduct();
            if (product instanceof Aircraft) {
                return ((Aircraft) product).getFlightController();
            }
        } catch (Exception e) {
            // SDK pas prêt / pas de produit connecté
        }
        return null;
    }

    /**
     * Branche les callbacks SDK. À appeler dans onResume() / onCreate() de l'activité
     * qui doit surveiller le drone.
     */
    public void attach() {
        if (attached) return;
        FlightController fc = getFlightController();
        if (fc == null) return;

        fc.setStateCallback(this::handleState);
        attached = true;
    }

    /** À appeler dans onPause()/onDestroy() pour ne pas garder de callback fantôme. */
    public void detach() {
        FlightController fc = getFlightController();
        if (fc != null) {
            fc.setStateCallback(null);
        }
        attached = false;
    }

    public boolean isAttached() {
        return attached;
    }

    private void handleState(FlightControllerState state) {
        TelemetrySnapshot snap = new TelemetrySnapshot();
        try {
            if (state.getAircraftLocation() != null) {
                snap.altitudeM = (float) state.getAircraftLocation().getAltitude();
                double lat = state.getAircraftLocation().getLatitude();
                double lng = state.getAircraftLocation().getLongitude();
                // Avant l'obtention d'un fix GPS valide, le SDK DJI peut retourner des
                // valeurs aberrantes (ex : ~4.58E7 au lieu d'une vraie latitude, observé
                // par d'autres développeurs avant l'acquisition du signal). On vérifie
                // donc des bornes plausibles plutôt que de se fier uniquement à l'objet
                // location non-null, qui peut exister avec des coordonnées invalides.
                boolean plausible = !Double.isNaN(lat) && !Double.isNaN(lng)
                        && lat >= -90.0 && lat <= 90.0
                        && lng >= -180.0 && lng <= 180.0
                        && (lat != 0.0 || lng != 0.0); // (0,0) = quasi-certainement un défaut
                if (plausible) {
                    snap.latitude = lat;
                    snap.longitude = lng;
                    snap.hasValidPosition = true;
                }
            }
        } catch (Exception ignored) {}

        try { snap.horizontalSpeedMs = (float) Math.sqrt(
                state.getVelocityX() * state.getVelocityX() +
                        state.getVelocityY() * state.getVelocityY()); } catch (Exception ignored) {}
        try { snap.verticalSpeedMs = state.getVelocityZ(); } catch (Exception ignored) {}
        try { snap.isFlying = state.isFlying(); } catch (Exception ignored) {}
        try { snap.isGoingHome = state.isGoingHome(); } catch (Exception ignored) {}
        try { snap.motorsOn = state.areMotorsOn(); } catch (Exception ignored) {}
        try {
            snap.gpsSatelliteCount = state.getSatelliteCount();
            snap.gpsSignalWeak = snap.gpsSatelliteCount >= 0 && snap.gpsSatelliteCount < 6;
        } catch (Exception ignored) {}
        try {
            snap.flightModeString = state.getFlightModeString();
        } catch (Exception ignored) {}

        // La batterie passe par un produit différent (BatteryState) sur certains SDK ;
        // on tente une lecture best-effort, mais ce champ peut rester -1 si indisponible
        // via ce callback — voir attachBatteryCallback().
        snap.batteryPercent = lastKnownBatteryPercent;

        evaluateFailsafes(snap);

        mainHandler.post(() -> {
            for (TelemetryListener l : listeners) {
                l.onTelemetryUpdate(snap);
            }
        });
    }

    // ─── Batterie (callback séparé, car porté par BatteryState / Aircraft.getBattery()) ──

    private volatile int lastKnownBatteryPercent = -1;

    public void attachBatteryCallback() {
        try {
            Object product = DJISDKManager.getInstance().getProduct();
            if (product instanceof Aircraft) {
                Aircraft aircraft = (Aircraft) product;
                if (aircraft.getBattery() != null) {
                    aircraft.getBattery().setStateCallback(this::handleBatteryState);
                }
            }
        } catch (Exception ignored) {}
    }

    public void detachBatteryCallback() {
        try {
            Object product = DJISDKManager.getInstance().getProduct();
            if (product instanceof Aircraft) {
                Aircraft aircraft = (Aircraft) product;
                if (aircraft.getBattery() != null) {
                    aircraft.getBattery().setStateCallback(null);
                }
            }
        } catch (Exception ignored) {}
    }

    private void handleBatteryState(BatteryState batteryState) {
        try {
            lastKnownBatteryPercent = batteryState.getChargeRemainingInPercent();
        } catch (Exception ignored) {}
    }

    // ─── Failsafes ──────────────────────────────────────────────────────

    private void evaluateFailsafes(TelemetrySnapshot snap) {
        if (snap.batteryPercent < 0) return; // donnée pas encore disponible

        if (snap.batteryPercent <= FlightSafetyConfig.BATTERY_CRITICAL_PERCENT
                && !autoRthFired) {
            autoRthFired = true;
            String reason = "Batterie critique (" + snap.batteryPercent + "%) — RTH automatique déclenché";
            triggerAutoRTH(reason);
            return;
        }

        if (snap.batteryPercent <= FlightSafetyConfig.BATTERY_AUTO_RTH_PERCENT
                && !lowBatteryWarned) {
            lowBatteryWarned = true;
            int pct = snap.batteryPercent;
            mainHandler.post(() -> {
                for (TelemetryListener l : listeners) {
                    l.onLowBatteryWarning(pct);
                }
            });
        }
    }

    private void triggerAutoRTH(String reason) {
        FlightController fc = getFlightController();
        if (fc != null) {
            fc.startGoHome(djiError -> {
                // on ne peut pas faire grand chose de plus ici si ça échoue,
                // le firmware a ses propres protections batterie critique
            });
        }
        mainHandler.post(() -> {
            for (TelemetryListener l : listeners) {
                l.onAutoRTHTriggered(reason);
            }
        });
    }
}