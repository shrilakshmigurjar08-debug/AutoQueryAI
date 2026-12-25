package com.fintech.autoquery.model;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.util.UUID;

public class MakerCheckerDtos {

    public record UserAccessRequestSubmission(
            @NotBlank @Email String email,
            @NotBlank String fullName,
            @NotBlank String requestedRole,
            @NotBlank String justification
    ) {}

    public record UserAccessRequestDto(
            UUID id,
            String email,
            String fullName,
            String requestedRole,
            String justification,
            String status,
            String reviewedBy,
            String reviewNotes,
            Instant reviewedAt,
            Instant createdAt
    ) {}

    public record DataIntakeDto(
            UUID id,
            String submitterId,
            String filename,
            String category,
            String fileType,
            long fileSize,
            String status,
            String adminNotes,
            String reviewedBy,
            Instant reviewedAt,
            Instant createdAt
    ) {}

    public record ReviewActionRequest(
            String adminNotes
    ) {}

    public record MakerCheckerSummary(
            long pendingUserRequests,
            long pendingDataIntake,
            long totalApproved,
            long totalRejected
    ) {}
}
