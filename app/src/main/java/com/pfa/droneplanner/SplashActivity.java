package com.pfa.droneplanner;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.appcompat.app.AppCompatActivity;

/**
 * Écran de démarrage DronePlanner.
 *
 * Affiche l'identité de l'application au centre
 * et Morocco Flying Labs comme entreprise en bas.
 *
 * IMPORTANT :
 * aucune logique DJI, batterie, caméra ou mission
 * n'est exécutée ici.
 */
public class SplashActivity extends AppCompatActivity {

    /**
     * Durée courte uniquement pour rendre le branding visible.
     *
     * Ne pas utiliser un délai long qui ralentirait inutilement
     * le démarrage de l'application.
     */
    private static final long SPLASH_DURATION_MS = 1100L;

    private final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    private final Runnable openMainActivity = () -> {

        if (isFinishing() || isDestroyed()) {
            return;
        }

        Intent intent =
                new Intent(
                        SplashActivity.this,
                        MainActivity.class
                );

        startActivity(intent);

        /*
         * Supprime SplashActivity de l'historique :
         *
         * utilisateur appuie sur Back dans MainActivity
         * → il ne revient pas au Splash.
         */
        finish();
    };


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(
                R.layout.activity_splash
        );

        mainHandler.postDelayed(
                openMainActivity,
                SPLASH_DURATION_MS
        );
    }


    @Override
    protected void onDestroy() {

        mainHandler.removeCallbacks(
                openMainActivity
        );

        super.onDestroy();
    }
}