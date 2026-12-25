package com.fintech.autoquery.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.autoquery.model.ActionDtos;
import com.fintech.autoquery.model.MakerCheckerDtos.DataIntakeDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class DataIntakeService {

    private static final Logger log = LoggerFactory.getLogger(DataIntakeService.class);

    private static final Set<String> ALLOWED_CATEGORIES = Set.of(
            "KYC_COMPLIANCE",
            "OFAC_ADVISORY",
            "BENEFICIAL_OWNERSHIP",
            "TRANSACTION_CSV",
            "REGULATORY_CIRCULAR"
    );

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final DocumentIngestionService documentIngestionService;

    private final RowMapper<DataIntakeDto> intakeRowMapper = this::mapRowToDataIntake;

    public DataIntakeService(JdbcTemplate jdbcTemplate,
                             ObjectMapper objectMapper,
                             DocumentIngestionService documentIngestionService) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.documentIngestionService = documentIngestionService;
    }

    /**
     * Submit an unstructured file (PDF/CSV) to the Maker-Checker data intake queue.
     */
    @Transactional
    public DataIntakeDto submitIntake(MultipartFile file, String category, String submitterId) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("File payload cannot be empty.");
        }

        String originalFilename = file.getOriginalFilename() != null ? file.getOriginalFilename() : "unnamed_document";
        String cat = (category != null && !category.isBlank()) ? category.trim().toUpperCase() : "KYC_COMPLIANCE";

        if (!ALLOWED_CATEGORIES.contains(cat)) {
            throw new IllegalArgumentException("Invalid category: " + cat + ". Allowed: " + ALLOWED_CATEGORIES);
        }

        try {
            byte[] bytes = file.getBytes();
            documentIngestionService.validateBytes(bytes, originalFilename);

            UUID intakeId = UUID.randomUUID();
            String traceId = getTraceId();
            String submitter = (submitterId != null && !submitterId.isBlank()) ? submitterId : "analyst.user";
            String fileType = file.getContentType() != null ? file.getContentType() : "application/pdf";

            String insertSql = """
                INSERT INTO data_intake_queue (id, submitter_id, filename, category, file_payload, file_type, file_size, status, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING_REVIEW', NOW())
            """;

            jdbcTemplate.update(insertSql,
                    intakeId,
                    submitter,
                    originalFilename,
                    cat,
                    bytes,
                    fileType,
                    (long) bytes.length
            );

            recordAuditLog(traceId, submitter, "SUBMIT_DATA_INTAKE", "DATA_INTAKE", intakeId.toString(), Map.of(
                    "filename", originalFilename,
                    "category", cat,
                    "fileSize", bytes.length,
                    "fileType", fileType,
                    "status", "PENDING_REVIEW"
            ));

            log.info("[MAKER-CHECKER] Data intake submitted: id={}, file={}, category={}, size={} bytes (trace: {})",
                    intakeId, originalFilename, cat, bytes.length, traceId);

            return getIntakeById(intakeId);

        } catch (Exception ex) {
            log.error("[MAKER-CHECKER-ERROR] Failed to submit file intake: {}", ex.getMessage(), ex);
            if (ex instanceof RuntimeException re) throw re;
            throw new RuntimeException("Failed to submit data intake: " + ex.getMessage(), ex);
        }
    }

    /**
     * List pending data intake requests awaiting compliance officer review.
     */
    public List<DataIntakeDto> listPendingIntake() {
        String sql = """
            SELECT id, submitter_id, filename, category, file_type, file_size,
                   status, admin_notes, reviewed_by, reviewed_at, created_at
            FROM data_intake_queue
            WHERE status = 'PENDING_REVIEW'
            ORDER BY created_at DESC
        """;
        return jdbcTemplate.query(sql, intakeRowMapper);
    }

    /**
     * List all intake records with history.
     */
    public List<DataIntakeDto> listAllIntake() {
        String sql = """
            SELECT id, submitter_id, filename, category, file_type, file_size,
                   status, admin_notes, reviewed_by, reviewed_at, created_at
            FROM data_intake_queue
            ORDER BY created_at DESC
        """;
        return jdbcTemplate.query(sql, intakeRowMapper);
    }

    /**
     * Get intake metadata by ID.
     */
    public DataIntakeDto getIntakeById(UUID id) {
        String sql = """
            SELECT id, submitter_id, filename, category, file_type, file_size,
                   status, admin_notes, reviewed_by, reviewed_at, created_at
            FROM data_intake_queue
            WHERE id = ?
        """;
        List<DataIntakeDto> list = jdbcTemplate.query(sql, intakeRowMapper, id);
        if (list.isEmpty()) {
            throw new IllegalArgumentException("Data intake record not found: " + id);
        }
        return list.get(0);
    }

    /**
     * Compliance Officer approves the proposed file, immediately triggering the
     * chunking, embedding, and vectorization pipeline into pgvector.
     */
    @Transactional
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public DataIntakeDto approveAndIngest(UUID id, String adminNotes, String reviewerId) {
        String traceId = getTraceId();
        String reviewer = (reviewerId != null && !reviewerId.isBlank()) ? reviewerId : "compliance.officer";
        String notes = (adminNotes != null && !adminNotes.isBlank()) ? adminNotes.trim() : "Approved for knowledge base vectorization.";

        // Retrieve raw payload and metadata
        String selectSql = """
            SELECT id, submitter_id, filename, category, file_payload, file_type, file_size, status
            FROM data_intake_queue
            WHERE id = ?
        """;

        Map<String, Object> record;
        try {
            record = jdbcTemplate.queryForMap(selectSql, id);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Data intake item not found: " + id);
        }

        String currentStatus = (String) record.get("status");
        if (!"PENDING_REVIEW".equalsIgnoreCase(currentStatus)) {
            throw new IllegalStateException("Intake item " + id + " cannot be approved; status is: " + currentStatus);
        }

        byte[] payload = (byte[]) record.get("file_payload");
        if (payload == null || payload.length == 0) {
            throw new IllegalStateException("Stored file payload is empty or corrupted for intake item: " + id);
        }

        String filename = (String) record.get("filename");
        String category = (String) record.get("category");
        String fileType = (String) record.get("file_type");
        String submitter = (String) record.get("submitter_id");

        log.info("[MAKER-CHECKER-APPROVE] Approving and vectorizing file '{}' (id: {}, reviewer: {})", filename, id, reviewer);

        // 1. Run local chunking and ONNX MiniLM vectorization
        ActionDtos.DocumentUploadResponse uploadResponse = documentIngestionService.ingestBytes(
                payload,
                filename,
                fileType,
                category,
                "RESTRICTED",
                submitter,
                "ROLE_COMPLIANCE_OFFICER"
        );

        // 2. Mark queue status as INGESTED
        String updateSql = """
            UPDATE data_intake_queue
            SET status = 'INGESTED',
                reviewed_by = ?,
                admin_notes = ?,
                reviewed_at = NOW()
            WHERE id = ?
        """;
        jdbcTemplate.update(updateSql, reviewer, notes, id);

        // 3. Record immutable audit log
        recordAuditLog(traceId, reviewer, "APPROVE_DATA_INTAKE_INGESTION", "DATA_INTAKE", id.toString(), Map.of(
                "filename", filename,
                "category", category,
                "chunksIndexed", uploadResponse.totalChunks(),
                "documentId", uploadResponse.documentId().toString(),
                "reviewer", reviewer,
                "notes", notes
        ));

        log.info("[MAKER-CHECKER-APPROVED] File '{}' successfully ingested and vectorized into {} chunks (trace: {})",
                filename, uploadResponse.totalChunks(), traceId);

        return getIntakeById(id);
    }

    /**
     * Senior Compliance Officer rejects a proposed file intake.
     */
    @Transactional
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public DataIntakeDto rejectIntake(UUID id, String adminNotes, String reviewerId) {
        String traceId = getTraceId();
        String reviewer = (reviewerId != null && !reviewerId.isBlank()) ? reviewerId : "compliance.officer";
        String notes = (adminNotes != null && !adminNotes.isBlank()) ? adminNotes.trim() : "Rejected: File rejected during compliance review.";

        String updateSql = """
            UPDATE data_intake_queue
            SET status = 'REJECTED',
                reviewed_by = ?,
                admin_notes = ?,
                reviewed_at = NOW()
            WHERE id = ? AND status = 'PENDING_REVIEW'
        """;

        int rows = jdbcTemplate.update(updateSql, reviewer, notes, id);
        if (rows == 0) {
            DataIntakeDto existing = getIntakeById(id);
            throw new IllegalStateException("Intake item " + id + " cannot be rejected; current status is: " + existing.status());
        }

        DataIntakeDto updated = getIntakeById(id);

        recordAuditLog(traceId, reviewer, "REJECT_DATA_INTAKE", "DATA_INTAKE", id.toString(), Map.of(
                "filename", updated.filename(),
                "category", updated.category(),
                "reviewer", reviewer,
                "notes", notes
        ));

        log.info("[MAKER-CHECKER-REJECTED] Intake item {} ('{}') rejected by {} (trace: {})",
                id, updated.filename(), reviewer, traceId);

        return updated;
    }

    public long countPending() {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM data_intake_queue WHERE status = 'PENDING_REVIEW'", Long.class);
        return count != null ? count : 0L;
    }

    private DataIntakeDto mapRowToDataIntake(ResultSet rs, int rowNum) throws SQLException {
        Timestamp reviewedAtTs = rs.getTimestamp("reviewed_at");
        Timestamp createdAtTs = rs.getTimestamp("created_at");

        return new DataIntakeDto(
                rs.getObject("id", UUID.class),
                rs.getString("submitter_id"),
                rs.getString("filename"),
                rs.getString("category"),
                rs.getString("file_type"),
                rs.getLong("file_size"),
                rs.getString("status"),
                rs.getString("admin_notes"),
                rs.getString("reviewed_by"),
                reviewedAtTs != null ? reviewedAtTs.toInstant() : null,
                createdAtTs != null ? createdAtTs.toInstant() : Instant.now()
        );
    }

    private void recordAuditLog(String traceId, String userId, String action, String entityType, String entityId, Map<String, Object> payload) {
        try {
            String jsonPayload = objectMapper.writeValueAsString(payload);
            jdbcTemplate.update("""
                INSERT INTO audit_logs (trace_id, user_id, user_role, action, target_entity_type, target_entity_id, client_ip, payload_summary)
                VALUES (?, ?, 'ROLE_COMPLIANCE_OFFICER', ?, ?, ?, '127.0.0.1', ?::jsonb)
            """, traceId, userId, action, entityType, entityId, jsonPayload);
        } catch (Exception ex) {
            log.error("Failed recording data intake audit log: {}", ex.getMessage());
        }
    }

    private String getTraceId() {
        String tid = MDC.get("traceId");
        return tid != null ? tid : "tr-intake-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
