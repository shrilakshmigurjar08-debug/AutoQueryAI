package com.fintech.autoquery.controller;

import com.fintech.autoquery.config.AppProperties;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthMockController {

    private static final String ADMIN_EMAIL = "sarah.jenkins@institutional-bank.com";
    private static final String ADMIN_PASSWORD = "123456";
    private static final String ADMIN_DISPLAY_NAME = "Sarah Jenkins (VP FinCrime & Sanctions)";

    private final AppProperties appProperties;
    private final JdbcTemplate jdbcTemplate;
    private final SecretKey signingKey;

    public AuthMockController(AppProperties appProperties, JdbcTemplate jdbcTemplate) {
        this.appProperties = appProperties;
        this.jdbcTemplate = jdbcTemplate;
        byte[] keyBytes = appProperties.security().jwtSecret().getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            byte[] padded = new byte[32];
            System.arraycopy(keyBytes, 0, padded, 0, keyBytes.length);
            this.signingKey = Keys.hmacShaKeyFor(padded);
        } else {
            this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        }
    }

    public record TokenRequest(
            String username,
            String password,
            String profile // "compliance" or "analyst"
    ) {}

    public record TokenResponse(
            String token,
            String tokenType,
            long expiresIn,
            String username,
            String displayName,
            List<String> roles
    ) {}

    @PostMapping("/token")
    public ResponseEntity<?> issueToken(@RequestBody(required = false) TokenRequest req) {
        if (req == null || req.username() == null || req.username().isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Work email is required."));
        }

        if (req.password() == null || req.password().isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Password is required."));
        }

        String email = req.username().trim().toLowerCase();
        String password = req.password();
        String profile = (req.profile() != null && !req.profile().isBlank())
                ? req.profile().trim().toLowerCase()
                : "compliance";

        String username;
        String displayName;
        List<String> roles;

        if ("analyst".equals(profile)) {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT full_name, requested_role, status FROM user_requests WHERE LOWER(email) = ? ORDER BY created_at DESC LIMIT 1",
                    email
            );

            if (rows.isEmpty()) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(Map.of("message", "No analyst access request found for " + email + ". Submit a Request Access form and wait for Admin approval."));
            }

            Map<String, Object> candidate = rows.get(0);
            String status = String.valueOf(candidate.get("status"));
            if (!"APPROVED".equalsIgnoreCase(status)) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(Map.of("message", "Account status is " + status + ". Compliance Officer approval is required before signing in."));
            }

            String fullName = candidate.get("full_name") != null ? String.valueOf(candidate.get("full_name")) : email;
            username = email;
            displayName = fullName + " (Risk Analyst)";
            roles = List.of("ROLE_ANALYST");
        } else if ("compliance".equals(profile)) {
            if (!ADMIN_EMAIL.equals(email) || !ADMIN_PASSWORD.equals(password)) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(Map.of("message", "Invalid Admin email or password."));
            }
            username = ADMIN_EMAIL;
            displayName = ADMIN_DISPLAY_NAME;
            roles = List.of("ROLE_COMPLIANCE_OFFICER", "ROLE_ANALYST");
        } else {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Unsupported role profile: " + profile));
        }

        Instant now = Instant.now();
        Instant expiry = now.plusSeconds(appProperties.security().tokenValiditySeconds());

        String jwt = Jwts.builder()
                .subject(username)
                .claim("name", displayName)
                .claim("roles", roles)
                .claim("iss", "https://auth.institutional-bank.internal")
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry))
                .signWith(this.signingKey)
                .compact();

        return ResponseEntity.ok(new TokenResponse(
                jwt,
                "Bearer",
                appProperties.security().tokenValiditySeconds(),
                username,
                displayName,
                roles
        ));
    }

    @GetMapping("/me")
    public ResponseEntity<?> getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return ResponseEntity.status(401).body(Map.of("error", "UNAUTHENTICATED"));
        }

        List<String> roles = auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();

        return ResponseEntity.ok(Map.of(
                "username", auth.getName(),
                "roles", roles,
                "isComplianceOfficer", roles.contains("ROLE_COMPLIANCE_OFFICER")
        ));
    }
}