package com.fintech.autoquery.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.autoquery.model.ActionDtos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Configuration
public class ActionGatewayTools {

    private static final Logger log = LoggerFactory.getLogger(ActionGatewayTools.class);

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public ActionGatewayTools(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @Bean
    public Function<ActionDtos.FreezeAccountRequest, ActionDtos.ActionResponse> freezeAccountTool() {
        return this::executeFreezeAccount;
    }

    @Bean
    public Function<ActionDtos.FlagTransactionRequest, ActionDtos.ActionResponse> flagTransactionTool() {
        return this::executeFlagTransaction;
    }

    @Bean
    public Function<ActionDtos.GenerateSarRequest, ActionDtos.ActionResponse> generateSARTool() {
        return this::executeGenerateSAR;
    }

    @Transactional
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public ActionDtos.ActionResponse executeFreezeAccount(ActionDtos.FreezeAccountRequest request) {
        String traceId = getTraceId();
        String userId = getCurrentUser();

        log.warn("[ACTION-GATEWAY] Executing FREEZE_ACCOUNT on '{}' by user '{}' (trace={})",
                request.accountNumber(), userId, traceId);

        int updated = jdbcTemplate.update("""
            UPDATE accounts 
            SET status = 'FROZEN', 
                available_balance = 0.00,
                updated_at = NOW() 
            WHERE account_number = ?
        """, request.accountNumber());

        if (updated == 0) {
            throw new IllegalArgumentException("Account not found: " + request.accountNumber());
        }

        Map<String, Object> payload = Map.of(
                "action", "FREEZE_ACCOUNT",
                "accountNumber", request.accountNumber(),
                "reason", request.reason(),
                "officerNotes", request.officerNotes() != null ? request.officerNotes() : "Immediate Compliance Hold"
        );
        recordAuditLog(traceId, userId, "FREEZE_ACCOUNT", "ACCOUNT", request.accountNumber(), payload);

        return new ActionDtos.ActionResponse(
                true,
                "FREEZE_ACCOUNT",
                request.accountNumber(),
                "Account " + request.accountNumber() + " has been successfully FROZEN. Available balance sequestered.",
                traceId,
                "ROLE_COMPLIANCE_OFFICER",
                Instant.now(),
                payload
        );
    }

    @Transactional
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public ActionDtos.ActionResponse executeFlagTransaction(ActionDtos.FlagTransactionRequest request) {
        String traceId = getTraceId();
        String userId = getCurrentUser();

        log.warn("[ACTION-GATEWAY] Executing FLAG_TRANSACTION on '{}' by user '{}' (trace={})",
                request.referenceNumber(), userId, traceId);

        int updated = jdbcTemplate.update("""
            UPDATE transactions 
            SET status = 'FLAGGED', 
                flag_reason = ? 
            WHERE reference_number = ?
        """, request.reason(), request.referenceNumber());

        if (updated == 0) {
            throw new IllegalArgumentException("Transaction not found: " + request.referenceNumber());
        }

        Map<String, Object> payload = Map.of(
                "action", "FLAG_TRANSACTION",
                "referenceNumber", request.referenceNumber(),
                "ruleId", request.ruleId() != null ? request.ruleId() : "AML-MANUAL-FLAG",
                "holdDurationHours", request.holdDurationHours() != null ? request.holdDurationHours() : 48
        );
        recordAuditLog(traceId, userId, "FLAG_TRANSACTION", "TRANSACTION", request.referenceNumber(), payload);

        return new ActionDtos.ActionResponse(
                true,
                "FLAG_TRANSACTION",
                request.referenceNumber(),
                "Transaction " + request.referenceNumber() + " flagged and compliance hold applied.",
                traceId,
                "ROLE_COMPLIANCE_OFFICER",
                Instant.now(),
                payload
        );
    }

    @Transactional
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public ActionDtos.ActionResponse executeGenerateSAR(ActionDtos.GenerateSarRequest request) {
        String traceId = getTraceId();
        String userId = getCurrentUser();
        String caseRef = "CASE-SAR-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        log.warn("[ACTION-GATEWAY] Executing GENERATE_SAR for account '{}' case '{}' (trace={})",
                request.accountIdentifier(), caseRef, traceId);

        String accountId = jdbcTemplate.queryForObject(
                "SELECT id::text FROM accounts WHERE account_number = ? LIMIT 1",
                String.class,
                request.accountIdentifier()
        );

        jdbcTemplate.update("""
            INSERT INTO compliance_cases (case_reference, account_id, case_type, priority, assigned_officer, status, narrative_notes)
            VALUES (?, ?::uuid, 'STRUCTURING_SUSPICION', ?, ?, 'ESCALATED_SAR', ?)
        """, caseRef, accountId, request.priority(), userId, request.narrative());

        Map<String, Object> payload = Map.of(
                "caseReference", caseRef,
                "account", request.accountIdentifier(),
                "priority", request.priority(),
                "filingOfficer", userId
        );
        recordAuditLog(traceId, userId, "GENERATE_SAR", "COMPLIANCE_CASE", caseRef, payload);

        return new ActionDtos.ActionResponse(
                true,
                "GENERATE_SAR",
                caseRef,
                "FinCEN Suspicious Activity Report (SAR) case " + caseRef + " generated and escalated.",
                traceId,
                "ROLE_COMPLIANCE_OFFICER",
                Instant.now(),
                payload
        );
    }

    public boolean isMutatingIntent(String prompt) {
        if (prompt == null) return false;
        String lower = prompt.toLowerCase();
        return lower.contains("freeze") ||
               lower.contains("block account") ||
               lower.contains("flag transaction") ||
               lower.contains("place hold") ||
               lower.contains("generate sar") ||
               lower.contains("file sar");
    }

    /**
     * Routes mutating intents:
     * - ROLE_COMPLIANCE_OFFICER: executes immediately.
     * - ROLE_ANALYST: queues in maker_checker_queue for Compliance Officer approval.
     */
    @Transactional
    public ActionDtos.ActionResponse dispatchIntent(String prompt) {
        String lower = prompt.toLowerCase();
        boolean isOfficer = isComplianceOfficer();

        // 1. Freeze Account Intent
        if (lower.contains("freeze") || lower.contains("block account")) {
            Matcher m = Pattern.compile("(?i)ACC-[0-9A-Z]{2,4}-[0-9A-Z]{4}").matcher(prompt);
            String account = m.find() ? m.group().toUpperCase() : "ACC-03P-7712";

            if (!isOfficer) {
                return queueMakerCheckerAction("FREEZE_ACCOUNT", "ACCOUNT", account, prompt,
                        Map.of("accountNumber", account, "reason", "Analyst-proposed OFAC/AML freeze"));
            }

            return executeFreezeAccount(new ActionDtos.FreezeAccountRequest(
                    account,
                    "Immediate OFAC/AML compliance risk mitigation",
                    "Automated directive triggered by compliance officer instruction."
            ));
        }

        // 2. Flag Transaction Intent
        if (lower.contains("flag") || lower.contains("hold")) {
            Matcher m = Pattern.compile("(?i)TXN-[0-9A-Z]{4}-[0-9A-Z]{6}-[A-Z]{2}").matcher(prompt);
            String txn = m.find() ? m.group().toUpperCase() : "TXN-2026-098124-CY";

            if (!isOfficer) {
                return queueMakerCheckerAction("FLAG_TRANSACTION", "TRANSACTION", txn, prompt,
                        Map.of("referenceNumber", txn, "reason", "Analyst-proposed structuring hold"));
            }

            return executeFlagTransaction(new ActionDtos.FlagTransactionRequest(
                    txn,
                    "Structuring anomaly below BSA reporting threshold",
                    "AML-RULE-88",
                    72
            ));
        }

        // 3. Generate SAR Intent
        Matcher accMatch = Pattern.compile("(?i)ACC-[0-9A-Z]{2,4}-[0-9A-Z]{4}").matcher(prompt);
        String targetAcc = accMatch.find() ? accMatch.group().toUpperCase() : "ACC-55M-9004";

        if (!isOfficer) {
            return queueMakerCheckerAction("GENERATE_SAR", "COMPLIANCE_CASE", targetAcc, prompt,
                    Map.of("accountIdentifier", targetAcc, "priority", "CRITICAL"));
        }

        return executeGenerateSAR(new ActionDtos.GenerateSarRequest(
                targetAcc,
                null,
                "Suspicious velocity burst detected across multiple offshore nodes.",
                "CRITICAL"
        ));
    }

    private ActionDtos.ActionResponse queueMakerCheckerAction(String actionType,
                                                              String entityType,
                                                              String targetId,
                                                              String prompt,
                                                              Map<String, Object> payload) {
        String traceId = getTraceId();
        String userId = getCurrentUser();
        UUID requestId = UUID.randomUUID();

        try {
            String jsonPayload = objectMapper.writeValueAsString(payload);
            jdbcTemplate.update("""
                INSERT INTO maker_checker_queue
                    (id, action_type, target_entity_type, target_entity_id, maker_user_id, maker_role, maker_notes, payload, status)
                VALUES
                    (?, ?, ?, ?, ?, 'ROLE_ANALYST', ?, ?::jsonb, 'PENDING_APPROVAL')
            """, requestId, actionType, entityType, targetId, userId, prompt, jsonPayload);
        } catch (Exception ex) {
            throw new RuntimeException("Failed queueing Maker-Checker action request: " + ex.getMessage(), ex);
        }

        log.info("[MAKER-CHECKER] Queued {} on {} by analyst '{}' (requestId={})",
                actionType, targetId, userId, requestId);

        return new ActionDtos.ActionResponse(
                true,
                "PENDING_" + actionType,
                targetId,
                "Approval Required: Your " + actionType + " request for " + targetId +
                        " has been sent to the Compliance Officer Review Queue (ID: " + requestId + "). You will be notified once reviewed.",
                traceId,
                "ROLE_ANALYST (MAKER-CHECKER PENDING)",
                Instant.now(),
                Map.of("requestId", requestId.toString(), "status", "PENDING_APPROVAL", "targetId", targetId)
        );
    }

    private boolean isComplianceOfficer() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return false;
        return auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_COMPLIANCE_OFFICER".equals(a.getAuthority()));
    }

    private void recordAuditLog(String traceId, String userId, String action, String entityType, String entityId, Map<String, Object> payload) {
        try {
            String jsonPayload = objectMapper.writeValueAsString(payload);
            jdbcTemplate.update("""
                INSERT INTO audit_logs (trace_id, user_id, user_role, action, target_entity_type, target_entity_id, client_ip, payload_summary)
                VALUES (?, ?, 'ROLE_COMPLIANCE_OFFICER', ?, ?, ?, ?, ?::jsonb)
            """, traceId, userId, action, entityType, entityId, getClientIp(), jsonPayload);
        } catch (Exception ex) {
            log.error("Failed recording audit log: {}", ex.getMessage());
        }
    }

    private String getTraceId() {
        String tid = MDC.get("traceId");
        return tid != null ? tid : "tr-" + UUID.randomUUID().toString().substring(0, 10);
    }

    private String getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return (auth != null && auth.getName() != null) ? auth.getName() : "sarah.jenkins@institutional-bank.com";
    }

    private String getClientIp() {
        String ip = MDC.get("clientIp");
        return ip != null ? ip : "127.0.0.1";
    }
}