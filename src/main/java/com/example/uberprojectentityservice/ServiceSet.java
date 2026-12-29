package com.example.uberprojectentityservice;

import com.example.contracts.ServiceType;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/** Several services in one column, separated by commas. */
@Converter
class ServiceSet implements AttributeConverter<Set<ServiceType>, String> {

    @Override
    public String convertToDatabaseColumn(Set<ServiceType> services) {
        return services == null ? null : services.stream().sorted().map(Enum::name).collect(Collectors.joining(","));
    }

    @Override
    public Set<ServiceType> convertToEntityAttribute(String text) {
        return text == null ? null : Arrays.stream(text.split(",")).map(ServiceType::valueOf).collect(Collectors.toCollection(() -> EnumSet.noneOf(ServiceType.class)));
    }
}
