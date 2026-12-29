package com.example.uberprojectentityservice;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RevealRequest(@NotBlank @Size(max = 500) String reason) {
}
