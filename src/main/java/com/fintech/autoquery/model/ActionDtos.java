package com.fintech.autoquery.model;

import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class ActionDtos {

    public record FreezeAccountRequest(
            @NotBlank String accountNumber,
            @NotBlank String reason,
            String officerNotes
    ) {}

    public record FlagTransactionRequest(
            @NotBlank String referenceNumber,
            @NotBlank String reason,
            String ruleId,
            Integer holdDurationHours
    ) {}

    public record GenerateSarRequest(
            @NotBlank String accountIdentifier,
            String transactionReference,
            @NotBlank String narrative,
            @NotBlank String priority
    ) {}

    public record ActionResponse(
            boolean success,
            String actionName,
            String targetId,
            String message,
            String traceId,
            String authorizedRole,
            Instant timestamp,
            Map<String, Object> details
    ) {}

    public record ExportRequest(
            String title,
            String sqlQuery,
            List<ChatDtos.ColumnMeta> columns,
            List<Map<String, Object>> rows
    ) {}

    public record DocumentSummary(
            UUID id,
            String filename,
            String originalFilename,
            String fileType,
            long fileSize,
            String uploadedBy,
            String userRole,
            int totalChunks,
            String category,
            String securityClassification,
            Instant createdAt
    ) {}

    public record DocumentUploadResponse(
            boolean success,
            UUID documentId,
            String filename,
            int totalChunks,
            String status,
            String traceId,
            String message
    ) {}

    public record MakerCheckerRequestDto(
            UUID id,
            String actionType,
            String targetEntityType,
            String targetEntityId,
            String makerUserId,
            String makerRole,
            String makerNotes,
            Map<String, Object> payload,
            String status,
            String checkerUserId,
            String checkerRole,
            String checkerNotes,
            Instant createdAt,
            Instant reviewedAt
    ) {}
}
