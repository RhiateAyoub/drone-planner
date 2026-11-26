package com.pfa.droneplanner;

import android.content.Context;

import androidx.multidex.MultiDex;
import androidx.multidex.MultiDexApplication;

import com.secneo.sdk.Helper;

public class DJIApplication extends MultiDexApplication {

    @Override
    protected void attachBaseContext(Context paramContext) {
        super.attachBaseContext(paramContext);
        MultiDex.install(this);
        Helper.install(DJIApplication.this); // CRITIQUE : charge les classes DJI
    }

    @Override
    public void onCreate() {
        super.onCreate();
    }
}