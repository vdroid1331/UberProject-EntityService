package com.example.uberprojectentityservice;

import java.time.Instant;
import java.time.LocalDate;

public record DocumentView(DocumentType type, LocalDate expiresOn, String contentType, long size, Instant uploadedAt) {

    static DocumentView of(DriverDocument d) {
        return new DocumentView(d.getType(), d.getExpiresOn(), d.getContentType(), d.getSize(), d.getUploadedAt());
    }
}
