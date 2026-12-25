package com.fintech.autoquery.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
public class SecurityConfig {

    private final AppProperties appProperties;

    public SecurityConfig(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAuthenticationFilter jwtFilter) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .cors(cors -> {})
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                .requestMatchers(
                    "/",
                    "/login.html",
                    "/index.html",
                    "/css/**",
                    "/js/**",
                    "/assets/**",
                    "/favicon.ico",
                    "/actuator/**",
                    "/api/auth/**",
                    "/api/v1/requests/access"
                ).permitAll()
                // Admin-only governance, intake, and file mutation endpoints
                .requestMatchers("/api/actions/**", "/api/v1/admin/**", "/api/admin/**", "/api/v1/intake/**").hasRole("COMPLIANCE_OFFICER")
                .requestMatchers(HttpMethod.POST, "/api/files/**").hasRole("COMPLIANCE_OFFICER")
                .requestMatchers(HttpMethod.DELETE, "/api/files/**").hasRole("COMPLIANCE_OFFICER")
                // Authenticated read/query & analyst notification endpoints
                .requestMatchers(HttpMethod.GET, "/api/files/**").authenticated()
                .requestMatchers("/api/chat/**", "/api/export/**", "/api/v1/actions/my-notifications").authenticated()
                .anyRequest().authenticated()
            )
            .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public JwtAuthenticationFilter jwtAuthenticationFilter() {
        return new JwtAuthenticationFilter(appProperties.security().jwtSecret());
    }

    public static class JwtAuthenticationFilter extends OncePerRequestFilter {

        private final SecretKey key;

        public JwtAuthenticationFilter(String secret) {
            byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
            if (keyBytes.length < 32) {
                byte[] padded = new byte[32];
                System.arraycopy(keyBytes, 0, padded, 0, keyBytes.length);
                this.key = Keys.hmacShaKeyFor(padded);
            } else {
                this.key = Keys.hmacShaKeyFor(keyBytes);
            }
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request,
                                        HttpServletResponse response,
                                        FilterChain filterChain) throws ServletException, IOException {
            String authHeader = request.getHeader("Authorization");
            String token = null;

            if (authHeader != null && authHeader.startsWith("Bearer ")) {
                token = authHeader.substring(7).trim();
            } else if (request.getParameter("token") != null) {
                token = request.getParameter("token");
            }

            if (token != null && !token.isBlank()) {
                try {
                    Claims claims = Jwts.parser()
                            .verifyWith(this.key)
                            .build()
                            .parseSignedClaims(token)
                            .getPayload();

                    String username = claims.getSubject();
                    List<SimpleGrantedAuthority> authorities = new ArrayList<>();

                    Object rolesObj = claims.get("roles");
                    if (rolesObj instanceof List<?> rolesList) {
                        for (Object r : rolesList) {
                            String roleStr = r.toString();
                            if (!roleStr.startsWith("ROLE_")) {
                                roleStr = "ROLE_" + roleStr;
                            }
                            authorities.add(new SimpleGrantedAuthority(roleStr));
                        }
                    }

                    Object singleRole = claims.get("role");
                    if (singleRole != null) {
                        String roleStr = singleRole.toString();
                        if (!roleStr.startsWith("ROLE_")) {
                            roleStr = "ROLE_" + roleStr;
                        }
                        authorities.add(new SimpleGrantedAuthority(roleStr));
                    }

                    if (username != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                        UsernamePasswordAuthenticationToken authToken =
                                new UsernamePasswordAuthenticationToken(username, null, authorities);
                        SecurityContextHolder.getContext().setAuthentication(authToken);
                    }
                } catch (Exception ex) {
                    logger.warn("JWT token validation failed: " + ex.getMessage());
                }
            }

            filterChain.doFilter(request, response);
        }
    }
}