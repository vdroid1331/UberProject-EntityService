package com.example.uberprojectentityservice;

import com.example.contracts.GeoPoint;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SavePlaceRequest(@Size(max = 255) String address, @NotNull @Valid GeoPoint location) {
}
