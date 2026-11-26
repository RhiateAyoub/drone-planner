package com.pfa.droneplanner.ai.network;

import com.pfa.droneplanner.ai.model.AgentRequest;
import com.pfa.droneplanner.ai.model.AgentResponse;
import com.pfa.droneplanner.ai.model.MissionSyncRequest;
import com.pfa.droneplanner.ai.model.PhotoSyncRequest;
import com.pfa.droneplanner.ai.model.SyncResponse;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.POST;
import retrofit2.http.Path;

public interface DronePlannerApi {

    // ==========================================================
    // SYNCHRONISATION MISSION
    // ==========================================================

    @POST("api/v1/missions/sync")
    Call<SyncResponse> syncMission(
            @Body MissionSyncRequest request
    );


    // ==========================================================
    // SYNCHRONISATION PHOTOS
    // ==========================================================

    @POST("api/v1/missions/{missionId}/photos/sync")
    Call<SyncResponse> syncPhotos(
            @Path("missionId") String missionId,
            @Body PhotoSyncRequest request
    );


    // ==========================================================
    // AGENT IA
    // ==========================================================

    @POST("api/v1/agent/query")
    Call<AgentResponse> queryAgent(
            @Body AgentRequest request
    );
}