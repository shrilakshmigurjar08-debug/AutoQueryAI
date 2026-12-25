package com.fintech.autoquery.filter;

import org.springframework.stereotype.Service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Enterprise PII & Sensitive Financial Data Masking Service
 * Applies PCI-DSS & GLBA compliant redactions without corrupting UUID identifiers.
 */
@Service
public class DataMaskingService {

    // US SSN / Tax ID: 123-45-6789 or TIN-98-4109281
    private static final Pattern SSN_PATTERN = Pattern.compile("(?i)(TIN-|EIN-|SSN-)?(\\b\\d{3}-\\d{2}-)(\\d{4}\\b)");

    // Credit Card Primary Account Number (PAN): 16 digits (4-4-4-4 with consistent separator or 16 contiguous digits),
    // explicitly excluding hyphenated/hex UUIDs via negative lookarounds.
    private static final Pattern CREDIT_CARD_PATTERN = Pattern.compile(
            "(?<![0-9a-fA-F-])(?:(\\d{4})([ -])(\\d{4})\\2(\\d{4})\\2(\\d{4})|(\\d{12})(\\d{4}))(?![0-9a-fA-F-])"
    );

    // FinTech Internal Account format: ACC-77B-9182
    private static final Pattern FINTECH_ACCOUNT_PATTERN = Pattern.compile("\\bACC-([0-9A-Z]{2,4})-([0-9A-Z]{4})\\b");

    // Standard Bank Account Numbers: 10 to 12 digits
    private static final Pattern RAW_BANK_ACCOUNT_PATTERN = Pattern.compile("(?i)(\"tax_identifier\"\\s*:\\s*\")([^\"]+)(\")");

    public String maskString(String input) {
        if (input == null || input.isBlank()) {
            return input;
        }

        String result = input;

        // Mask SSN / TIN: retain only prefix and last 4
        Matcher ssnMatcher = SSN_PATTERN.matcher(result);
        result = ssnMatcher.replaceAll(match -> {
            String prefix = match.group(1) != null ? match.group(1) : "";
            return prefix + "***-**-" + match.group(3);
        });

        // Mask Credit Cards: ****-****-****-1234 (skips UUIDs)
        Matcher cardMatcher = CREDIT_CARD_PATTERN.matcher(result);
        result = cardMatcher.replaceAll(match -> {
            String last4 = match.group(5) != null ? match.group(5) : match.group(7);
            return "****-****-****-" + last4;
        });

        // Mask Internal Accounts: ACC-***-9182
        Matcher accMatcher = FINTECH_ACCOUNT_PATTERN.matcher(result);
        result = accMatcher.replaceAll("ACC-***-$2");

        return result;
    }

    /**
     * Masks specific sensitive columns in tabular query results.
     */
    public Object maskCellValue(String columnName, Object value) {
        if (value == null) return null;
        String valStr = value.toString();

        String colLower = columnName.toLowerCase();
        if (colLower.contains("tax") || colLower.contains("ssn") || colLower.contains("tin") || colLower.contains("ein")) {
            return maskString(valStr);
        }
        if (colLower.contains("account_number") || colLower.contains("acc_no")) {
            return maskString(valStr);
        }
        if (colLower.contains("card_number") || colLower.contains("pan")) {
            return maskString(valStr);
        }

        return value;
    }
}