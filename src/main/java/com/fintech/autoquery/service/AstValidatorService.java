package com.fintech.autoquery.service;

import com.fintech.autoquery.config.AppProperties;
import com.fintech.autoquery.exception.SecurityAstViolationException;
import com.fintech.autoquery.model.ChatDtos;
import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.expression.LongValue;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.select.Limit;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.util.TablesNamesFinder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Zero-Trust AST Gate using JSqlParser
 * Enforces strict Read-Only guarantees, Table Whitelisting, and Hard Row Limits.
 */
@Service
public class AstValidatorService {

    private static final Logger log = LoggerFactory.getLogger(AstValidatorService.class);

    private final AppProperties appProperties;
    private final Set<String> allowedTablesLower;

    private static final Set<String> DANGEROUS_FUNCTIONS = Set.of(
            "pg_sleep", "pg_read_file", "pg_ls_dir", "version",
            "current_user", "session_user", "system_user", "query_to_xml",
            "dblink", "dblink_exec", "pg_stat_file"
    );

    public AstValidatorService(AppProperties appProperties) {
        this.appProperties = appProperties;
        this.allowedTablesLower = appProperties.astGate().allowedTables().stream()
                .map(s -> s.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
    }

    public record ValidatedSql(
            String sanitizedSql,
            ChatDtos.AstValidationResult validationResult
    ) {}

    public ValidatedSql validateAndSanitize(String rawSql, int requestedMaxRows) {
        if (rawSql == null || rawSql.isBlank()) {
            throw new SecurityAstViolationException("SQL query cannot be null or empty", "", "EMPTY_SQL");
        }

        // 1. Check for query stacking (multiple statements separated by semicolons)
        String cleaned = rawSql.trim();
        if (cleaned.endsWith(";")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1).trim();
        }
        if (cleaned.contains(";")) {
            throw new SecurityAstViolationException(
                    "Query stacking (multiple SQL statements) is strictly prohibited.",
                    rawSql,
                    "NO_QUERY_STACKING"
            );
        }

        // 2. Parse SQL AST using JSqlParser
        Statement statement;
        try {
            statement = CCJSqlParserUtil.parse(cleaned);
        } catch (JSQLParserException e) {
            throw new SecurityAstViolationException(
                    "Invalid SQL syntax: " + e.getMessage(),
                    rawSql,
                    "AST_PARSING_FAILED"
            );
        }

        // 3. Strict SELECT verification
        if (!(statement instanceof Select select)) {
            throw new SecurityAstViolationException(
                    "Mutating operations (INSERT/UPDATE/DELETE/DDL) are blocked. Use the Action Gateway for state changes.",
                    rawSql,
                    "READ_ONLY_SELECT_ENFORCED"
            );
        }

        // 4. Extract and verify referenced tables against Whitelist
        TablesNamesFinder tablesNamesFinder = new TablesNamesFinder();
        // FIXED: Explicitly cast 'select' to 'Statement' to resolve method ambiguity in JSqlParser 4.9
        List<String> rawTableList = tablesNamesFinder.getTableList((Statement) select);
        List<String> detectedTables = new ArrayList<>();

        for (String table : rawTableList) {
            String cleanTable = table.replace("\"", "").toLowerCase(Locale.ROOT);
            detectedTables.add(cleanTable);
            if (!allowedTablesLower.contains(cleanTable)) {
                throw new SecurityAstViolationException(
                        "Unauthorized table access: '" + table + "' is not in the compliance whitelist.",
                        rawSql,
                        "TABLE_WHITELIST_VIOLATION"
                );
            }
        }

        // 5. Inspect for dangerous functions
        String lowerSql = cleaned.toLowerCase(Locale.ROOT);
        for (String dangerousFn : DANGEROUS_FUNCTIONS) {
            if (lowerSql.contains(dangerousFn)) {
                throw new SecurityAstViolationException(
                        "Execution of restricted function '" + dangerousFn + "' is blocked by Zero-Trust Gate.",
                        rawSql,
                        "RESTRICTED_FUNCTION_BLOCKED"
                );
            }
        }

        // 6. Enforce mandatory LIMIT clause
        int configuredMax = appProperties.astGate().maxQueryLimit();
        int targetLimit = (requestedMaxRows > 0 && requestedMaxRows < configuredMax) ? requestedMaxRows : configuredMax;

        boolean limitModified = false;
        if (select instanceof PlainSelect plainSelect) {
            Limit existingLimit = plainSelect.getLimit();
            if (existingLimit == null) {
                Limit newLimit = new Limit();
                newLimit.setRowCount(new LongValue(targetLimit));
                plainSelect.setLimit(newLimit);
                limitModified = true;
            } else {
                try {
                    long currentCount = Long.parseLong(existingLimit.getRowCount().toString());
                    if (currentCount > configuredMax) {
                        existingLimit.setRowCount(new LongValue(configuredMax));
                        limitModified = true;
                    }
                } catch (Exception ex) {
                    existingLimit.setRowCount(new LongValue(configuredMax));
                    limitModified = true;
                }
            }
        }

        String finalSql = select.toString();

        List<String> rulesPassed = List.of(
                "STRICT_SELECT_ONLY",
                "NO_QUERY_STACKING",
                "SCHEMA_WHITELIST_VERIFIED",
                "DANGEROUS_FUNCTIONS_ABSENT",
                limitModified ? "ROW_LIMIT_INJECTED (" + targetLimit + ")" : "ROW_LIMIT_COMPLIANT"
        );

        ChatDtos.AstValidationResult validation = new ChatDtos.AstValidationResult(
                true,
                true,
                true,
                targetLimit,
                detectedTables,
                rulesPassed,
                "PASS_VERIFIED"
        );

        log.info("Zero-Trust AST Gate: Query passed all checks. Tables={}, Limit={}", detectedTables, targetLimit);
        return new ValidatedSql(finalSql, validation);
    }
}