package com.example.uberprojectentityservice;

import com.example.contracts.ServiceType;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.Set;

public record ServicesRequest(@NotEmpty Set<@NotNull ServiceType> services) {
}
