package com.fintech.autoquery.controller;

import com.fintech.autoquery.model.MakerCheckerDtos.DataIntakeDto;
import com.fintech.autoquery.model.MakerCheckerDtos.MakerCheckerSummary;
import com.fintech.autoquery.model.MakerCheckerDtos.ReviewActionRequest;
import com.fintech.autoquery.service.DataIntakeService;
import com.fintech.autoquery.service.UserRequestService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class DataIntakeController {

    private static final Logger log = LoggerFactory.getLogger(DataIntakeController.class);

    private final DataIntakeService dataIntakeService;
    private final UserRequestService userRequestService;

    public DataIntakeController(DataIntakeService dataIntakeService,
                                UserRequestService userRequestService) {
        this.dataIntakeService = dataIntakeService;
        this.userRequestService = userRequestService;
    }

    /**
     * Users/Analysts propose an unstructured document (PDF, CSV) to the Maker-Checker intake queue.
     */
    @PostMapping(value = "/intake/submit", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DataIntakeDto> submitIntake(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "category", defaultValue = "KYC_COMPLIANCE") String category) {
        String submitter = getAuthenticatedUser();
        log.info("User {} submitting file '{}' to data intake queue (cat: {})",
                submitter, file.getOriginalFilename(), category);

        DataIntakeDto created = dataIntakeService.submitIntake(file, category, submitter);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /**
     * Senior Compliance Officers review pending data intake files.
     */
    @GetMapping("/admin/intake")
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public ResponseEntity<List<DataIntakeDto>> listIntake(
            @RequestParam(value = "all", defaultValue = "false") boolean all) {
        List<DataIntakeDto> list = all ?
                dataIntakeService.listAllIntake() :
                dataIntakeService.listPendingIntake();
        return ResponseEntity.ok(list);
    }

    /**
     * Senior Compliance Officer approves a data intake file, triggering automatic
     * text extraction, chunking, and ONNX MiniLM vector embedding into pgvector.
     */
    @PostMapping("/admin/intake/{id}/approve")
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public ResponseEntity<DataIntakeDto> approveIntake(
            @PathVariable("id") UUID id,
            @RequestBody(required = false) ReviewActionRequest request) {
        String reviewer = getAuthenticatedUser();
        String notes = request != null ? request.adminNotes() : "Approved for automated pgvector knowledge base ingestion.";
        log.info("Admin {} approving and ingesting data intake {}", reviewer, id);

        DataIntakeDto ingested = dataIntakeService.approveAndIngest(id, notes, reviewer);
        return ResponseEntity.ok(ingested);
    }

    /**
     * Senior Compliance Officer rejects a proposed data intake file.
     */
    @PostMapping("/admin/intake/{id}/reject")
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public ResponseEntity<DataIntakeDto> rejectIntake(
            @PathVariable("id") UUID id,
            @RequestBody(required = false) ReviewActionRequest request) {
        String reviewer = getAuthenticatedUser();
        String notes = request != null ? request.adminNotes() : "Rejected: File rejected during compliance review.";
        log.info("Admin {} rejecting data intake {}", reviewer, id);

        DataIntakeDto rejected = dataIntakeService.rejectIntake(id, notes, reviewer);
        return ResponseEntity.ok(rejected);
    }

    /**
     * Compliance review queue high-level status summary for admin telemetry.
     */
    @GetMapping("/admin/maker-checker/summary")
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public ResponseEntity<MakerCheckerSummary> getSummary() {
        long pendingUsers = userRequestService.countPending();
        long pendingFiles = dataIntakeService.countPending();
        // Return summary metrics
        return ResponseEntity.ok(new MakerCheckerSummary(
                pendingUsers,
                pendingFiles,
                0L, // Approved handled dynamically
                0L
        ));
    }

    private String getAuthenticatedUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : "compliance.officer";
    }
}
