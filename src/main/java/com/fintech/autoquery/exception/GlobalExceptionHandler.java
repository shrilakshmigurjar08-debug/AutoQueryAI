package com.fintech.autoquery.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(SecurityAstViolationException.class)
    public ResponseEntity<Map<String, Object>> handleAstViolation(SecurityAstViolationException ex) {
        String traceId = MDC.get("traceId");
        log.warn("Zero-Trust AST Gate blocked query: rule={}, sql={}, traceId={}", 
                ex.getViolationRule(), ex.getAttemptedSql(), traceId);

        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "error", "ZERO_TRUST_AST_VIOLATION",
                "message", ex.getMessage(),
                "rule", ex.getViolationRule(),
                "traceId", traceId != null ? traceId : "N/A",
                "timestamp", Instant.now().toString()
        ));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleAccessDenied(AccessDeniedException ex) {
        String traceId = MDC.get("traceId");
        log.warn("RBAC Access Denied: {}, traceId={}", ex.getMessage(), traceId);

        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "error", "RBAC_ACCESS_DENIED",
                "message", "Insufficient privileges. Action requires ROLE_COMPLIANCE_OFFICER.",
                "traceId", traceId != null ? traceId : "N/A",
                "timestamp", Instant.now().toString()
        ));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleGenericException(Exception ex) {
        String traceId = MDC.get("traceId");
        log.error("Internal service error: traceId={}, message={}", traceId, ex.getMessage(), ex);

        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                "error", "INTERNAL_SERVER_ERROR",
                "message", "An unexpected error occurred during processing.",
                "traceId", traceId != null ? traceId : "N/A",
                "timestamp", Instant.now().toString()
        ));
    }
    
}

