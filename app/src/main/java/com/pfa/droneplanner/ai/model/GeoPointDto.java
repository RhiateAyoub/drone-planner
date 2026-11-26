package com.pfa.droneplanner.ai.model;

public class GeoPointDto {
    public double latitude;
    public double longitude;

    public GeoPointDto() {
    }

    public GeoPointDto(double latitude, double longitude) {
        this.latitude = latitude;
        this.longitude = longitude;
    }
}
