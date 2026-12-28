package com.example.uberprojectentityservice;

import com.example.contracts.GeoPoint;

public record PlaceView(String label, String address, GeoPoint location) {
}
