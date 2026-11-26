package com.pfa.droneplanner.ai.network;

import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

public final class ApiClient {

    private ApiClient() {
    }

    public static DronePlannerApi create(String baseUrl) {
        if (baseUrl == null || baseUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("Backend URL absente");
        }

        String normalized = baseUrl.trim();
        if (!normalized.endsWith("/")) {
            normalized += "/";
        }

        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(normalized)
                .addConverterFactory(GsonConverterFactory.create())
                .build();

        return retrofit.create(DronePlannerApi.class);
    }
}
