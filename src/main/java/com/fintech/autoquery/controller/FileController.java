package com.fintech.autoquery.controller;

import com.fintech.autoquery.model.ActionDtos;
import com.fintech.autoquery.service.DocumentIngestionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/files")
public class FileController {

    private static final Logger log = LoggerFactory.getLogger(FileController.class);

    private final DocumentIngestionService ingestionService;

    public FileController(DocumentIngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    /**
     * Secure Multi-File Upload & Ingestion Endpoint
     * Verifies file integrity, runs anti-malware magic byte check, chunks text,
     * computes 384-dim ONNX MiniLM vectors, and saves to pgvector knowledge base.
     */
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('COMPLIANCE_OFFICER', 'ADMIN_OVERSIGHT')")
    public ResponseEntity<ActionDtos.DocumentUploadResponse> uploadFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "category", defaultValue = "KYC_COMPLIANCE") String category,
            @RequestParam(value = "securityClassification", defaultValue = "RESTRICTED") String securityClassification) {

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = auth != null ? auth.getName() : "compliance.officer";
        String role = (auth != null && !auth.getAuthorities().isEmpty()) ?
                auth.getAuthorities().iterator().next().getAuthority() : "ROLE_COMPLIANCE_OFFICER";

        log.info("File upload initiated: name={}, size={}, user={}", file.getOriginalFilename(), file.getSize(), username);

        ActionDtos.DocumentUploadResponse response = ingestionService.ingestFile(
                file,
                category,
                securityClassification,
                username,
                role
        );

        return ResponseEntity.ok(response);
    }

    /**
     * Lists all uploaded and indexed documents in the Secure File Vault.
     */
    @GetMapping
    public ResponseEntity<List<ActionDtos.DocumentSummary>> listDocuments() {
        return ResponseEntity.ok(ingestionService.listDocuments());
    }

    /**
     * Deletes a document and cascades deletion to all associated vector chunks.
     */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public ResponseEntity<Map<String, Object>> deleteDocument(@PathVariable("id") UUID id) {
        ingestionService.deleteDocument(id);
        return ResponseEntity.ok(Map.of(
                "success", true,
                "deletedDocumentId", id,
                "message", "Document and vector chunks permanently purged from knowledge base."
        ));
    }
}
