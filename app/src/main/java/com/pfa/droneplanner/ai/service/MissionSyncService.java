package com.pfa.droneplanner.ai.service;

import android.content.Context;

import com.google.android.gms.maps.model.LatLng;
import com.pfa.droneplanner.ai.model.GeoPointDto;
import com.pfa.droneplanner.ai.model.MissionSyncRequest;
import com.pfa.droneplanner.ai.model.PhotoSyncItem;
import com.pfa.droneplanner.ai.model.PhotoSyncRequest;
import com.pfa.droneplanner.ai.model.SyncResponse;
import com.pfa.droneplanner.ai.repository.AgentRepository;
import com.pfa.droneplanner.utils.MissionSessionStore;
import com.pfa.droneplanner.utils.PhotoGeoMetadata;
import com.pfa.droneplanner.utils.PhotoGeoStore;

import java.util.List;

/**
 * Construit et synchronise les payloads à partir des stockages existants DronePlanner.
 * Aucune dépendance DJI directe : la couche Agent reste découplée du vol.
 */
public final class MissionSyncService {

    public interface SyncCallback {
        void onMissionSynced(SyncResponse response);
        void onPhotosSynced(SyncResponse response);
        void onError(String stage, String message, Throwable error);
    }

    private final Context appContext;
    private final AgentRepository repository;

    public MissionSyncService(Context context, String backendBaseUrl) {
        this.appContext = context.getApplicationContext();
        this.repository = new AgentRepository(backendBaseUrl);
    }

    /**
     * Synchronise d'abord la mission, puis ses métadonnées photo.
     * Cet ordre évite une course où le backend recevrait les photos avant la mission.
     */
    public void syncMission(String missionId, SyncCallback callback) {
        MissionSessionStore.Session session = MissionSessionStore.load(appContext, missionId);
        if (session == null) {
            callback.onError("mission", "Mission introuvable : " + missionId, null);
            return;
        }

        MissionSyncRequest missionRequest = buildMissionRequest(session);
        PhotoSyncRequest photoRequest = buildPhotoRequest(missionId);

        repository.syncMission(missionRequest, new AgentRepository.ResultCallback() {
            @Override
            public void onSuccess(SyncResponse response) {
                callback.onMissionSynced(response);
                repository.syncPhotos(missionId, photoRequest, new AgentRepository.ResultCallback() {
                    @Override
                    public void onSuccess(SyncResponse photoResponse) {
                        callback.onPhotosSynced(photoResponse);
                    }

                    @Override
                    public void onError(String message, Throwable error) {
                        callback.onError("photos", message, error);
                    }
                });
            }

            @Override
            public void onError(String message, Throwable error) {
                callback.onError("mission", message, error);
            }
        });
    }

    public MissionSyncRequest buildMissionRequest(MissionSessionStore.Session session) {
        MissionSyncRequest request = new MissionSyncRequest();
        request.missionId = safe(session.name);
        request.savedAtMillis = session.savedAtMillis;
        request.flightMode = safe(session.flightMode);
        request.altitudeM = session.altitudeM;
        request.speedMs = session.speedMs;
        request.photoFolderName = safe(session.photoFolderName);
        request.expectedWaypointCount = session.expectedWaypointCount;
        request.completedMissionBlocks = session.countDone();
        request.totalMissionBlocks = session.missionStates == null ? 0 : session.missionStates.length;
        request.fullyDone = session.isFullyDone();
        request.recoveryPending = session.recoveryPending;
        request.lastReachedGlobalWaypointIndex = session.lastReachedGlobalWaypointIndex;
        request.resumeFromGlobalWaypointIndex = session.resumeFromGlobalWaypointIndex;
        request.interruptionReason = safe(session.interruptionReason);
        request.interruptionTimestamp = session.interruptionTimestamp;

        if (session.polygon != null) {
            for (LatLng point : session.polygon) {
                if (point != null) {
                    request.polygon.add(new GeoPointDto(point.latitude, point.longitude));
                }
            }
        }
        return request;
    }

    public PhotoSyncRequest buildPhotoRequest(String missionId) {
        PhotoSyncRequest request = new PhotoSyncRequest();
        request.missionId = safe(missionId);

        List<PhotoGeoMetadata> items = PhotoGeoStore.load(appContext, missionId);
        for (PhotoGeoMetadata source : items) {
            if (source == null) continue;

            PhotoSyncItem item = new PhotoSyncItem();
            item.captureId = safe(source.captureId);
            item.missionId = safe(source.missionId);
            item.photoName = safe(source.photoName);
            item.mediaIndex = source.mediaIndex;
            item.localWaypointIndex = source.localWaypointIndex;
            item.globalWaypointIndex = source.globalWaypointIndex;
            item.latitude = finiteOrNull(source.latitude);
            item.longitude = finiteOrNull(source.longitude);
            item.altitude = finiteOrNull(source.altitude);
            item.plannedLatitude = finiteOrNull(source.plannedLatitude);
            item.plannedLongitude = finiteOrNull(source.plannedLongitude);
            item.waypointReachedTimestampMs = source.waypointReachedTimestampMs;
            item.captureTimestampMs = source.captureTimestampMs;
            item.mediaCreatedTimestampMs = source.mediaCreatedTimestampMs;
            item.captureSequence = source.captureSequence;
            item.associationStatus = safe(source.associationStatus);
            item.gpsSource = safe(source.gpsSource);
            item.associationNote = safe(source.associationNote);
            item.gpsValid = source.hasValidGps();
            request.photos.add(item);
        }
        return request;
    }

    private static Double finiteOrNull(double value) {
        return Double.isFinite(value) ? value : null;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
