package com.fintech.autoquery.exception;

public class SecurityAstViolationException extends RuntimeException {

    private final String attemptedSql;
    private final String violationRule;

    public SecurityAstViolationException(String message, String attemptedSql, String violationRule) {
        super(message);
        this.attemptedSql = attemptedSql;
        this.violationRule = violationRule;
    }

    public String getAttemptedSql() {
        return attemptedSql;
    }

    public String getViolationRule() {
        return violationRule;
    }
}
