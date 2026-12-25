package com.fintech.autoquery.controller;

import com.fintech.autoquery.model.MakerCheckerDtos.ReviewActionRequest;
import com.fintech.autoquery.model.MakerCheckerDtos.UserAccessRequestDto;
import com.fintech.autoquery.model.MakerCheckerDtos.UserAccessRequestSubmission;
import com.fintech.autoquery.service.UserRequestService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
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

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class UserRequestController {

    private static final Logger log = LoggerFactory.getLogger(UserRequestController.class);

    private final UserRequestService userRequestService;

    public UserRequestController(UserRequestService userRequestService) {
        this.userRequestService = userRequestService;
    }

    /**
     * Public endpoint for new users or employees requesting system access or role changes.
     */
    @PostMapping("/requests/access")
    public ResponseEntity<UserAccessRequestDto> submitAccessRequest(
            @Valid @RequestBody UserAccessRequestSubmission submission) {
        log.info("Received public user access request for: {}", submission.email());
        UserAccessRequestDto created = userRequestService.submitRequest(submission);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /**
     * Admin view of access requests. By default returns pending requests.
     */
    @GetMapping("/admin/requests")
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public ResponseEntity<List<UserAccessRequestDto>> listRequests(
            @RequestParam(value = "all", defaultValue = "false") boolean all) {
        List<UserAccessRequestDto> list = all ?
                userRequestService.listAllRequests() :
                userRequestService.listPendingRequests();
        return ResponseEntity.ok(list);
    }

    /**
     * Compliance Officer approves an access request.
     */
    @PostMapping("/admin/requests/{id}/approve")
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public ResponseEntity<UserAccessRequestDto> approveRequest(
            @PathVariable("id") UUID id,
            @RequestBody(required = false) ReviewActionRequest request) {
        String reviewer = getAuthenticatedUser();
        String notes = request != null ? request.adminNotes() : "Approved by Compliance Officer";
        log.info("Admin {} approving user request {}", reviewer, id);
        UserAccessRequestDto approved = userRequestService.approveRequest(id, notes, reviewer);
        return ResponseEntity.ok(approved);
    }

    /**
     * Compliance Officer rejects an access request.
     */
    @PostMapping("/admin/requests/{id}/reject")
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public ResponseEntity<UserAccessRequestDto> rejectRequest(
            @PathVariable("id") UUID id,
            @RequestBody(required = false) ReviewActionRequest request) {
        String reviewer = getAuthenticatedUser();
        String notes = request != null ? request.adminNotes() : "Rejected: Insufficient regulatory justification";
        log.info("Admin {} rejecting user request {}", reviewer, id);
        UserAccessRequestDto rejected = userRequestService.rejectRequest(id, notes, reviewer);
        return ResponseEntity.ok(rejected);
    }

    private String getAuthenticatedUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : "compliance.officer";
    }
}
