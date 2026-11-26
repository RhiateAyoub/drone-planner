package com.pfa.droneplanner.upload;

import com.google.gson.annotations.SerializedName;

public final class PhotoUploadResponse {

    public boolean success;

    @SerializedName("upload_id")
    public String uploadId;

    @SerializedName("mission_id")
    public String missionId;

    @SerializedName("photo_name")
    public String photoName;

    @SerializedName("stored_name")
    public String storedName;

    @SerializedName("size_bytes")
    public long sizeBytes;

    public String sha256;

    public String message;
}
