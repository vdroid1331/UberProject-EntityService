package com.example.uberprojectentityservice;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

@Entity
@Getter
@Setter
public class DriverDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long driverId;
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private DocumentType type;
    /** The last day it is valid. */
    private LocalDate expiresOn;
    private String objectKey;
    private String contentType;
    private long size;
    private Instant uploadedAt;

    /** In India, wherever the server runs. */
    static LocalDate today() {
        return LocalDate.now(ZoneId.of("Asia/Kolkata"));
    }
}
