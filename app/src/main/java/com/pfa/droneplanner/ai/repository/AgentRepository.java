package com.pfa.droneplanner.ai.repository;

import androidx.annotation.NonNull;

import com.pfa.droneplanner.ai.model.AgentRequest;
import com.pfa.droneplanner.ai.model.AgentResponse;
import com.pfa.droneplanner.ai.model.MissionSyncRequest;
import com.pfa.droneplanner.ai.model.PhotoSyncRequest;
import com.pfa.droneplanner.ai.model.SyncResponse;
import com.pfa.droneplanner.ai.network.ApiClient;
import com.pfa.droneplanner.ai.network.DronePlannerApi;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Point d'accès réseau unique pour la couche Agent IA.
 *
 * Responsabilités actuelles :
 * - synchronisation des missions ;
 * - synchronisation des métadonnées photo ;
 * - communication avec l'Agent IA.
 */
public final class AgentRepository {

    // ==========================================================
    // CALLBACK SYNCHRONISATION
    // ==========================================================

    public interface ResultCallback {

        void onSuccess(SyncResponse response);

        void onError(
                String message,
                Throwable error
        );
    }


    // ==========================================================
    // CALLBACK AGENT IA
    // ==========================================================

    public interface AgentCallback {

        void onSuccess(AgentResponse response);

        void onError(
                String message,
                Throwable error
        );
    }


    private final DronePlannerApi api;


    public AgentRepository(
            String baseUrl
    ) {

        this.api =
                ApiClient.create(baseUrl);
    }


    // ==========================================================
    // SYNCHRONISATION MISSION
    // ==========================================================

    public void syncMission(
            MissionSyncRequest request,
            ResultCallback callback
    ) {

        enqueueSync(
                api.syncMission(request),
                callback
        );
    }


    // ==========================================================
    // SYNCHRONISATION PHOTOS
    // ==========================================================

    public void syncPhotos(
            String missionId,
            PhotoSyncRequest request,
            ResultCallback callback
    ) {

        enqueueSync(
                api.syncPhotos(
                        missionId,
                        request
                ),
                callback
        );
    }


    // ==========================================================
    // AGENT IA
    // ==========================================================

    public void queryAgent(
            String message,
            AgentCallback callback
    ) {

        AgentRequest request =
                new AgentRequest(message);

        api.queryAgent(request)
                .enqueue(
                        new Callback<AgentResponse>() {

                            @Override
                            public void onResponse(
                                    @NonNull Call<AgentResponse> call,
                                    @NonNull Response<AgentResponse> response
                            ) {

                                if (!response.isSuccessful()) {

                                    callback.onError(
                                            "Erreur HTTP "
                                                    + response.code(),
                                            null
                                    );

                                    return;
                                }

                                AgentResponse body =
                                        response.body();

                                if (body == null) {

                                    callback.onError(
                                            "Réponse Agent vide",
                                            null
                                    );

                                    return;
                                }

                                callback.onSuccess(body);
                            }


                            @Override
                            public void onFailure(
                                    @NonNull Call<AgentResponse> call,
                                    @NonNull Throwable t
                            ) {

                                callback.onError(
                                        "Agent / backend indisponible",
                                        t
                                );
                            }
                        }
                );
    }


    // ==========================================================
    // MÉTHODE COMMUNE DE SYNCHRONISATION
    // ==========================================================

    private void enqueueSync(
            Call<SyncResponse> call,
            ResultCallback callback
    ) {

        call.enqueue(
                new Callback<SyncResponse>() {

                    @Override
                    public void onResponse(
                            @NonNull Call<SyncResponse> call,
                            @NonNull Response<SyncResponse> response
                    ) {

                        if (!response.isSuccessful()) {

                            callback.onError(
                                    "Erreur HTTP "
                                            + response.code(),
                                    null
                            );

                            return;
                        }

                        SyncResponse body =
                                response.body();

                        if (body == null) {

                            callback.onError(
                                    "Réponse backend vide",
                                    null
                            );

                            return;
                        }

                        callback.onSuccess(body);
                    }


                    @Override
                    public void onFailure(
                            @NonNull Call<SyncResponse> call,
                            @NonNull Throwable t
                    ) {

                        callback.onError(
                                "Backend indisponible",
                                t
                        );
                    }
                }
        );
    }
}