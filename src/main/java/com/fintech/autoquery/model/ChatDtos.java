package com.fintech.autoquery.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class ChatDtos {

    public record ChatRequest(
            UUID sessionId,
            String prompt,
            Integer maxRows
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ChatStreamEvent(
            String eventType,          // THINKING, INTENT_ROUTED, AST_VALIDATION, SQL_GENERATED, SELF_HEALING, DATA_TABLE, TOOL_ACTION, RAG_RETRIEVAL, TOKEN_CHUNK, DONE, ERROR
            String message,
            String sqlQuery,
            AstValidationResult astValidation,
            HealingStep healingStep,
            TableResult tableResult,
            ActionGatewayResult actionResult,
            List<SourceCitation> citations,
            String traceId,
            Long durationMs,
            String routePath           // STRUCTURED_SQL, UNSTRUCTURED_RAG, ACTION_GATEWAY
    ) {
        public static ChatStreamEvent token(String text) {
            return new ChatStreamEvent("TOKEN_CHUNK", text, null, null, null, null, null, null, null, null, null);
        }

        public static ChatStreamEvent thinking(String status) {
            return new ChatStreamEvent("THINKING", status, null, null, null, null, null, null, null, null, null);
        }

        public static ChatStreamEvent intent(String path, String explanation) {
            return new ChatStreamEvent("INTENT_ROUTED", explanation, null, null, null, null, null, null, null, null, path);
        }

        public static ChatStreamEvent sql(String sql) {
            return new ChatStreamEvent("SQL_GENERATED", "Synthesized target SQL statement", sql, null, null, null, null, null, null, null, "STRUCTURED_SQL");
        }

        public static ChatStreamEvent astPass(String sql, AstValidationResult ast) {
            return new ChatStreamEvent("AST_VALIDATION", "Zero-Trust AST Gate: Query Verified", sql, ast, null, null, null, null, null, null, "STRUCTURED_SQL");
        }

        public static ChatStreamEvent healing(HealingStep step) {
            return new ChatStreamEvent("SELF_HEALING", "Self-Healing Loop Active", null, null, step, null, null, null, null, null, "STRUCTURED_SQL");
        }

        public static ChatStreamEvent table(TableResult table, String sql, long durationMs, String traceId) {
            return new ChatStreamEvent("DATA_TABLE", "Query executed successfully", sql, null, null, table, null, null, traceId, durationMs, "STRUCTURED_SQL");
        }

        public static ChatStreamEvent ragRetrieved(List<SourceCitation> citations, String traceId) {
            return new ChatStreamEvent("RAG_RETRIEVAL", "Vector Search: Retrieved " + citations.size() + " verified knowledge base chunks", null, null, null, null, null, citations, traceId, null, "UNSTRUCTURED_RAG");
        }

        public static ChatStreamEvent action(ActionGatewayResult action, String traceId) {
            return new ChatStreamEvent("TOOL_ACTION", "Action Gateway state mutation executed", null, null, null, null, action, null, traceId, null, "ACTION_GATEWAY");
        }

        public static ChatStreamEvent done(String summary, long durationMs, String traceId, String routePath) {
            return new ChatStreamEvent("DONE", summary, null, null, null, null, null, null, traceId, durationMs, routePath);
        }

        public static ChatStreamEvent error(String errMessage, String traceId) {
            return new ChatStreamEvent("ERROR", errMessage, null, null, null, null, null, null, traceId, null, null);
        }
    }

    public record SourceCitation(
            UUID documentId,
            String filename,
            int chunkIndex,
            double similarityScore,
            String similarityPercent,
            String excerpt,
            String category,
            String pageReference
    ) {}

    public record AstValidationResult(
            boolean isSelectOnly,
            boolean tableWhitelistPassed,
            boolean limitEnforced,
            int rowLimit,
            List<String> detectedTables,
            List<String> securityRulesPassed,
            String status
    ) {}

    public record HealingStep(
            int attemptNumber,
            String failedSql,
            String caughtError,
            String dbErrorCode,
            String diagnosticCorrection,
            String healedSql,
            boolean resolved
    ) {}

    public record TableResult(
            List<ColumnMeta> columns,
            List<Map<String, Object>> rows,
            int totalRows,
            boolean cacheHit,
            String generatedSql
    ) {}

    public record ColumnMeta(
            String name,
            String type,       // VARCHAR, NUMERIC, TIMESTAMP, etc.
            boolean isNumeric,
            boolean isCurrency,
            boolean isStatus
    ) {}

    public record ActionGatewayResult(
            String actionName,
            String targetEntity,
            String targetId,
            String status,
            String authorizationRole,
            String confirmationNotes,
            Map<String, Object> stateChanges
    ) {}

    public record ChatSessionDto(
            UUID id,
            String title,
            String userId,
            String userRole,
            String status,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record ChatMessageDto(
            UUID id,
            UUID sessionId,
            String sender,
            String content,
            String sqlQuery,
            Integer executionTimeMs,
            Integer resultRowCount,
            Integer healedAttempts,
            Map<String, Object> metadata,
            Instant createdAt
    ) {}
}
