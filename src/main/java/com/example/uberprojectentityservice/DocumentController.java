package com.example.uberprojectentityservice;

import com.example.websupport.Caller;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.exception.SdkException;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

/** Drivers reach their own documents. Staff who check drivers can read them, but not change them, and each time is logged. */
@RestController
@RequestMapping("/api/v1/drivers")
class DocumentController {

    private static final Logger log = LoggerFactory.getLogger(DocumentController.class);

    private final DocumentService documents;
    private final ProfileSearch search;

    DocumentController(DocumentService documents, ProfileSearch search) {
        this.documents = documents;
        this.search = search;
    }

    @PutMapping("/me/documents/{type}")
    @PreAuthorize("hasRole('DRIVER')")
    DocumentView save(Authentication caller, @PathVariable DocumentType type, @RequestParam LocalDate expiresOn, @RequestParam MultipartFile file) throws IOException {
        return documents.save(Caller.of(caller).id(), type, expiresOn, file.getBytes());
    }

    @GetMapping("/me/documents")
    @PreAuthorize("hasRole('DRIVER')")
    List<DocumentView> mine(Authentication caller) {
        return documents.all(Caller.of(caller).id());
    }

    @GetMapping("/me/documents/{type}/file")
    @PreAuthorize("hasRole('DRIVER')")
    ResponseEntity<byte[]> myFile(Authentication caller, @PathVariable DocumentType type) {
        return download(documents.file(Caller.of(caller).id(), type));
    }

    @GetMapping("/{id}/documents")
    @PreAuthorize("hasAuthority('driver:view')")
    List<DocumentView> all(@PathVariable Long id) {
        return documents.all(id);
    }

    @GetMapping("/{id}/documents/{type}/file")
    @PreAuthorize("hasAuthority('driver:view')")
    ResponseEntity<byte[]> file(Authentication caller, @PathVariable Long id, @PathVariable DocumentType type) {
        DocumentService.File file = documents.file(id, type);
        search.documentOpened(Caller.of(caller).id(), id, type);
        return download(file);
    }

    /** As a download, so a browser never opens an uploaded file as part of this site. */
    private static ResponseEntity<byte[]> download(DocumentService.File file) {
        String name = file.details().type().name().toLowerCase(Locale.ROOT) + "." + MediaType.parseMediaType(file.details().contentType()).getSubtype();
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(file.details().contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString()).body(file.content());
    }

    @ExceptionHandler
    ProblemDetail storageFailed(SdkException ex) {
        log.error("The document storage failed", ex);
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "Documents are not available right now. Please try again later.");
    }

    @ExceptionHandler
    ProblemDetail savedTwice(DataIntegrityViolationException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "This document is being saved already.");
    }
}
