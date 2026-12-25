package com.fintech.autoquery.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.autoquery.model.MakerCheckerDtos.UserAccessRequestDto;
import com.fintech.autoquery.model.MakerCheckerDtos.UserAccessRequestSubmission;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class UserRequestService {

    private static final Logger log = LoggerFactory.getLogger(UserRequestService.class);

    private static final Set<String> ALLOWED_ROLES = Set.of(
            "ROLE_COMPLIANCE_OFFICER",
            "ROLE_ANALYST",
            "ROLE_AUDITOR",
            "ROLE_ADMIN_OVERSIGHT"
    );

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    private final RowMapper<UserAccessRequestDto> requestRowMapper = this::mapRowToUserRequest;

    public UserRequestService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * Submit a new User Access Request (Public endpoint for onboarding/role elevation).
     */
    @Transactional
    public UserAccessRequestDto submitRequest(UserAccessRequestSubmission submission) {
        if (submission == null) {
            throw new IllegalArgumentException("Submission payload cannot be null.");
        }

        String email = submission.email().trim().toLowerCase();
        String fullName = submission.fullName().trim();
        String justification = submission.justification().trim();
        String role = submission.requestedRole().trim();

        if (!role.startsWith("ROLE_")) {
            role = "ROLE_" + role.toUpperCase();
        }

        if (!ALLOWED_ROLES.contains(role)) {
            throw new IllegalArgumentException("Invalid role requested: " + role + ". Allowed roles: " + ALLOWED_ROLES);
        }

        UUID requestId = UUID.randomUUID();
        String traceId = getTraceId();

        String insertSql = """
            INSERT INTO user_requests (id, email, full_name, requested_role, justification, status, created_at)
            VALUES (?, ?, ?, ?, ?, 'PENDING_APPROVAL', NOW())
        """;

        jdbcTemplate.update(insertSql, requestId, email, fullName, role, justification);

        recordAuditLog(traceId, email, "SUBMIT_USER_ACCESS_REQUEST", "USER_REQUEST", requestId.toString(), Map.of(
                "email", email,
                "fullName", fullName,
                "requestedRole", role,
                "status", "PENDING_APPROVAL"
        ));

        log.info("[MAKER-CHECKER] User access request submitted: id={}, email={}, role={} (trace: {})",
                requestId, email, role, traceId);

        return getRequestById(requestId);
    }

    /**
     * List all pending access requests for compliance officer review queue.
     */
    public List<UserAccessRequestDto> listPendingRequests() {
        String sql = """
            SELECT id, email, full_name, requested_role, justification, status,
                   reviewed_by, review_notes, reviewed_at, created_at
            FROM user_requests
            WHERE status = 'PENDING_APPROVAL'
            ORDER BY created_at DESC
        """;
        return jdbcTemplate.query(sql, requestRowMapper);
    }

    /**
     * List all access requests with history.
     */
    public List<UserAccessRequestDto> listAllRequests() {
        String sql = """
            SELECT id, email, full_name, requested_role, justification, status,
                   reviewed_by, review_notes, reviewed_at, created_at
            FROM user_requests
            ORDER BY created_at DESC
        """;
        return jdbcTemplate.query(sql, requestRowMapper);
    }

    /**
     * Retrieve a specific access request by ID.
     */
    public UserAccessRequestDto getRequestById(UUID id) {
        String sql = """
            SELECT id, email, full_name, requested_role, justification, status,
                   reviewed_by, review_notes, reviewed_at, created_at
            FROM user_requests
            WHERE id = ?
        """;
        List<UserAccessRequestDto> results = jdbcTemplate.query(sql, requestRowMapper, id);
        if (results.isEmpty()) {
            throw new IllegalArgumentException("User access request not found: " + id);
        }
        return results.get(0);
    }

    /**
     * Senior Compliance Officer approves an access request under Maker-Checker dual control.
     */
    @Transactional
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public UserAccessRequestDto approveRequest(UUID id, String adminNotes, String reviewerId) {
        String traceId = getTraceId();
        String notes = (adminNotes != null && !adminNotes.isBlank()) ? adminNotes.trim() : "Approved by Compliance Officer.";
        String reviewer = (reviewerId != null && !reviewerId.isBlank()) ? reviewerId : "compliance.officer";

        String updateSql = """
            UPDATE user_requests
            SET status = 'APPROVED',
                reviewed_by = ?,
                review_notes = ?,
                reviewed_at = NOW()
            WHERE id = ? AND status = 'PENDING_APPROVAL'
        """;

        int rowsUpdated = jdbcTemplate.update(updateSql, reviewer, notes, id);
        if (rowsUpdated == 0) {
            UserAccessRequestDto existing = getRequestById(id);
            throw new IllegalStateException("Request " + id + " cannot be approved; current status is: " + existing.status());
        }

        UserAccessRequestDto updated = getRequestById(id);

        recordAuditLog(traceId, reviewer, "APPROVE_USER_ACCESS", "USER_REQUEST", id.toString(), Map.of(
                "email", updated.email(),
                "approvedRole", updated.requestedRole(),
                "reviewer", reviewer,
                "notes", notes
        ));

        log.info("[MAKER-CHECKER-APPROVED] Access request {} approved by {} for {} (trace: {})",
                id, reviewer, updated.email(), traceId);

        return updated;
    }

    /**
     * Senior Compliance Officer rejects an access request under Maker-Checker dual control.
     */
    @Transactional
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public UserAccessRequestDto rejectRequest(UUID id, String adminNotes, String reviewerId) {
        String traceId = getTraceId();
        String notes = (adminNotes != null && !adminNotes.isBlank()) ? adminNotes.trim() : "Rejected by Compliance Officer: Justification insufficient.";
        String reviewer = (reviewerId != null && !reviewerId.isBlank()) ? reviewerId : "compliance.officer";

        String updateSql = """
            UPDATE user_requests
            SET status = 'REJECTED',
                reviewed_by = ?,
                review_notes = ?,
                reviewed_at = NOW()
            WHERE id = ? AND status = 'PENDING_APPROVAL'
        """;

        int rowsUpdated = jdbcTemplate.update(updateSql, reviewer, notes, id);
        if (rowsUpdated == 0) {
            UserAccessRequestDto existing = getRequestById(id);
            throw new IllegalStateException("Request " + id + " cannot be rejected; current status is: " + existing.status());
        }

        UserAccessRequestDto updated = getRequestById(id);

        recordAuditLog(traceId, reviewer, "REJECT_USER_ACCESS", "USER_REQUEST", id.toString(), Map.of(
                "email", updated.email(),
                "requestedRole", updated.requestedRole(),
                "reviewer", reviewer,
                "notes", notes
        ));

        log.info("[MAKER-CHECKER-REJECTED] Access request {} rejected by {} for {} (trace: {})",
                id, reviewer, updated.email(), traceId);

        return updated;
    }

    public long countPending() {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM user_requests WHERE status = 'PENDING_APPROVAL'", Long.class);
        return count != null ? count : 0L;
    }

    private UserAccessRequestDto mapRowToUserRequest(ResultSet rs, int rowNum) throws SQLException {
        Timestamp reviewedAtTs = rs.getTimestamp("reviewed_at");
        Timestamp createdAtTs = rs.getTimestamp("created_at");

        return new UserAccessRequestDto(
                rs.getObject("id", UUID.class),
                rs.getString("email"),
                rs.getString("full_name"),
                rs.getString("requested_role"),
                rs.getString("justification"),
                rs.getString("status"),
                rs.getString("reviewed_by"),
                rs.getString("review_notes"),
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
            log.error("Failed recording user request audit log: {}", ex.getMessage());
        }
    }

    private String getTraceId() {
        String tid = MDC.get("traceId");
        return tid != null ? tid : "tr-req-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
