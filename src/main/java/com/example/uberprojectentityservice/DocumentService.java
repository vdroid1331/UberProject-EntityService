package com.example.uberprojectentityservice;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The file is saved first and the database row second, so a row never points to a file that is not there. */
@Service
public class DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);
    /** What files really start with. The name and type a browser sends can be anything. */
    private static final Map<String, byte[]> ALLOWED = Map.of(
            "application/pdf", "%PDF-".getBytes(StandardCharsets.US_ASCII),
            "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF},
            "image/png", new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});

    private final DriverDocumentRepository documents;
    private final ProfileService profiles;
    private final DocumentStore store;

    DocumentService(DriverDocumentRepository documents, ProfileService profiles, DocumentStore store) {
        this.documents = documents;
        this.profiles = profiles;
        this.store = store;
    }

    public DocumentView save(Long driverId, DocumentType type, LocalDate expiresOn, byte[] content) {
        if (expiresOn.isBefore(DriverDocument.today())) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "This document has already expired.");
        }
        String contentType = ALLOWED.entrySet().stream().filter(t -> Arrays.equals(t.getValue(), Arrays.copyOf(content, t.getValue().length)))
                .map(Map.Entry::getKey).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Please upload a PDF, JPEG or PNG file."));
        profiles.driver(driverId);
        DriverDocument document = documents.findByDriverIdAndType(driverId, type).orElseGet(DriverDocument::new);
        String oldKey = document.getObjectKey();
        String key = "drivers/" + driverId + "/" + type + "/" + UUID.randomUUID();
        store.put(key, contentType, content);
        document.setDriverId(driverId);
        document.setType(type);
        document.setExpiresOn(expiresOn);
        document.setObjectKey(key);
        document.setContentType(contentType);
        document.setSize(content.length);
        document.setUploadedAt(Instant.now());
        try {
            document = profiles.saveDocument(document);
        } catch (RuntimeException ex) {
            remove(key);
            throw ex;
        }
        if (oldKey != null) {
            remove(oldKey);
        }
        return DocumentView.of(document);
    }

    private void remove(String key) {
        try {
            store.delete(key);
        } catch (RuntimeException ex) {
            log.warn("Could not delete {}: {}", key, ex.toString());
        }
    }

    public List<DocumentView> all(Long driverId) {
        return documents.findByDriverIdOrderByType(driverId).stream().map(DocumentView::of).toList();
    }

    record File(DocumentView details, byte[] content) {
    }

    File file(Long driverId, DocumentType type) {
        DriverDocument document = documents.findByDriverIdAndType(driverId, type)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found"));
        return new File(DocumentView.of(document), store.get(document.getObjectKey()));
    }
}
