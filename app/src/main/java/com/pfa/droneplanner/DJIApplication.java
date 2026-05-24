package com.pfa.droneplanner;

import android.content.Context;
import android.util.Log;

import androidx.multidex.MultiDexApplication;

import com.secneo.sdk.Helper;

import dji.common.error.DJIError;
import dji.common.error.DJISDKError;
import dji.sdk.base.BaseComponent;
import dji.sdk.base.BaseProduct;
import dji.sdk.sdkmanager.DJISDKInitEvent;
import dji.sdk.sdkmanager.DJISDKManager;

public class DJIApplication extends MultiDexApplication {

    private static final String TAG = "DJIApplication";

    @Override
    protected void attachBaseContext(Context paramContext) {
        super.attachBaseContext(paramContext);
        Helper.install(DJIApplication.this); // ← CRITIQUE : charge les classes DJI
    }

    @Override
    public void onCreate() {
        super.onCreate();
        DJISDKManager.getInstance().registerApp(this, new DJISDKManager.SDKManagerCallback() {

            @Override
            public void onRegister(DJIError error) {
                if (error == DJISDKError.REGISTRATION_SUCCESS) {
                    Log.d(TAG, "SDK enregistré avec succès");
                    DJISDKManager.getInstance().startConnectionToProduct();
                } else {
                    Log.e(TAG, "Échec enregistrement : " + error.getDescription());
                }
            }

            @Override
            public void onProductDisconnect() {
                Log.d(TAG, "Drone déconnecté");
            }

            @Override
            public void onProductConnect(BaseProduct product) {
                if (product != null) {
                    Log.d(TAG, "Drone connecté : " + product.getModel());
                }
            }

            @Override
            public void onProductChanged(BaseProduct product) {
                Log.d(TAG, "Produit changé : " + (product != null ? product.getModel() : "null"));
            }

            @Override
            public void onComponentChange(BaseProduct.ComponentKey key,
                                          BaseComponent oldComponent,
                                          BaseComponent newComponent) {
                Log.d(TAG, "Composant changé : " + key.name());
            }

            @Override
            public void onInitProcess(DJISDKInitEvent event, int totalProcess) {
                Log.d(TAG, "Init SDK : " + event.getInitializationState());
            }

            @Override
            public void onDatabaseDownloadProgress(long current, long total) {
                Log.d(TAG, "DB : " + current + "/" + total);
            }
        });
    }
}