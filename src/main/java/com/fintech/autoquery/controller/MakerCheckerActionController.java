package com.fintech.autoquery.controller;

import com.fintech.autoquery.model.ActionDtos;
import com.fintech.autoquery.service.ActionGatewayTools;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
public class MakerCheckerActionController {

    private final JdbcTemplate jdbcTemplate;
    private final ActionGatewayTools actionGatewayTools;

    public MakerCheckerActionController(JdbcTemplate jdbcTemplate, ActionGatewayTools actionGatewayTools) {
        this.jdbcTemplate = jdbcTemplate;
        this.actionGatewayTools = actionGatewayTools;
    }

    @GetMapping("/api/v1/admin/actions")
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public ResponseEntity<List<Map<String, Object>>> listActionRequests(
            @RequestParam(defaultValue = "false") boolean all) {
        String sql;
        if (all) {
            sql = "SELECT id::text, action_type, target_entity_type, target_entity_id, "
                + "maker_user_id, maker_role, maker_notes, status, "
                + "checker_user_id, checker_notes, created_at, reviewed_at "
                + "FROM maker_checker_queue "
                + "ORDER BY created_at DESC LIMIT 50";
        } else {
            sql = "SELECT id::text, action_type, target_entity_type, target_entity_id, "
                + "maker_user_id, maker_role, maker_notes, status, "
                + "checker_user_id, checker_notes, created_at, reviewed_at "
                + "FROM maker_checker_queue "
                + "WHERE status = 'PENDING_APPROVAL' "
                + "ORDER BY created_at DESC";
        }

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql);
        return ResponseEntity.ok(rows);
    }

    @PostMapping("/api/v1/admin/actions/{id}/approve")
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public ResponseEntity<Map<String, Object>> approveAndExecuteAction(
            @PathVariable UUID id,
            @RequestBody(required = false) Map<String, String> body) {
        String notes = (body != null && body.get("adminNotes") != null)
                ? body.get("adminNotes")
                : "Approved and executed by Compliance Officer.";
        String checker = getCurrentUser();

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT action_type, target_entity_id, maker_notes, status FROM maker_checker_queue WHERE id = ?",
                id
        );

        if (!"PENDING_APPROVAL".equals(row.get("status"))) {
            throw new IllegalStateException("Action request is already " + row.get("status"));
        }

        String actionType = String.valueOf(row.get("action_type"));
        String targetId = String.valueOf(row.get("target_entity_id"));
        String makerNotes = String.valueOf(row.get("maker_notes"));

        ActionDtos.ActionResponse execResult;
        if ("FREEZE_ACCOUNT".equals(actionType)) {
            execResult = actionGatewayTools.executeFreezeAccount(
                    new ActionDtos.FreezeAccountRequest(targetId, makerNotes, notes));
        } else if ("FLAG_TRANSACTION".equals(actionType)) {
            execResult = actionGatewayTools.executeFlagTransaction(
                    new ActionDtos.FlagTransactionRequest(targetId, makerNotes, "AML-MAKER-CHECKER", 72));
        } else if ("GENERATE_SAR".equals(actionType)) {
            execResult = actionGatewayTools.executeGenerateSAR(
                    new ActionDtos.GenerateSarRequest(targetId, null, makerNotes, "CRITICAL"));
        } else {
            throw new IllegalArgumentException("Unsupported action type: " + actionType);
        }

        String updateSql = "UPDATE maker_checker_queue "
                + "SET status = 'EXECUTED', "
                + "checker_user_id = ?, "
                + "checker_role = 'ROLE_COMPLIANCE_OFFICER', "
                + "checker_notes = ?, "
                + "reviewed_at = NOW() "
                + "WHERE id = ?";
        jdbcTemplate.update(updateSql, checker, notes, id);

        Map<String, Object> response = new HashMap<>();
        response.put("id", id.toString());
        response.put("status", "EXECUTED");
        response.put("message", execResult.message());
        response.put("traceId", execResult.traceId());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/api/v1/admin/actions/{id}/reject")
    @PreAuthorize("hasRole('COMPLIANCE_OFFICER')")
    public ResponseEntity<Map<String, Object>> rejectAction(
            @PathVariable UUID id,
            @RequestBody(required = false) Map<String, String> body) {
        String notes = (body != null && body.get("adminNotes") != null)
                ? body.get("adminNotes")
                : "Rejected by Compliance Officer.";
        String checker = getCurrentUser();

        String updateSql = "UPDATE maker_checker_queue "
                + "SET status = 'REJECTED', "
                + "checker_user_id = ?, "
                + "checker_role = 'ROLE_COMPLIANCE_OFFICER', "
                + "checker_notes = ?, "
                + "reviewed_at = NOW() "
                + "WHERE id = ? AND status = 'PENDING_APPROVAL'";
        jdbcTemplate.update(updateSql, checker, notes, id);

        Map<String, Object> response = new HashMap<>();
        response.put("id", id.toString());
        response.put("status", "REJECTED");
        return ResponseEntity.ok(response);
    }

    @GetMapping("/api/v1/actions/my-notifications")
    public ResponseEntity<List<Map<String,Object>>> getMyActionNotifications() {
        String userId = getCurrentUser();
        String sql = "SELECT id::text, action_type, target_entity_id, status, "
                + "checker_user_id, checker_notes, reviewed_at "
                + "FROM maker_checker_queue "
                + "WHERE maker_user_id = ? "
                + "AND status IN ('EXECUTED', 'REJECTED') "
                + "ORDER BY reviewed_at DESC LIMIT 20";
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, userId);
        return ResponseEntity.ok(rows);
    }

    private String getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return (auth != null && auth.getName() != null) ? auth.getName() : "unknown";
    }
}