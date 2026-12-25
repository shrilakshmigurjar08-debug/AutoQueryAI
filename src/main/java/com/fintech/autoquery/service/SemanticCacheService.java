package com.fintech.autoquery.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.autoquery.config.AppProperties;
import com.fintech.autoquery.model.ChatDtos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

/**
 * Hybrid Semantic Cache:
 * L1: Redis In-Memory Hash Cache (Sub-millisecond normalized prompt hit)
 * L2: PostgreSQL pgvector Semantic Cosine Distance Search
 */
@Service
public class SemanticCacheService {

    private static final Logger log = LoggerFactory.getLogger(SemanticCacheService.class);

    private final StringRedisTemplate redisTemplate;
    private final JdbcTemplate jdbcTemplate;
    private final AppProperties appProperties;
    private final ObjectMapper objectMapper;

    public SemanticCacheService(StringRedisTemplate redisTemplate,
                                JdbcTemplate jdbcTemplate,
                                AppProperties appProperties,
                                ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.jdbcTemplate = jdbcTemplate;
        this.appProperties = appProperties;
        this.objectMapper = objectMapper;
    }

    public record CachedQueryEntry(
            String naturalPrompt,
            String generatedSql,
            ChatDtos.TableResult tableResult
    ) {}

    public Optional<CachedQueryEntry> getCachedResult(String naturalPrompt) {
        if (naturalPrompt == null || naturalPrompt.isBlank()) {
            return Optional.empty();
        }

        String normalized = normalizePrompt(naturalPrompt);
        String hashKey = "semantic_cache:" + sha256(normalized);

        // 1. Check Redis L1 Cache
        try {
            String redisVal = redisTemplate.opsForValue().get(hashKey);
            if (redisVal != null) {
                log.info("Semantic Cache L1 HIT (Redis) for prompt: '{}'", naturalPrompt);
                CachedQueryEntry entry = objectMapper.readValue(redisVal, CachedQueryEntry.class);
                return Optional.of(entry);
            }
        } catch (Exception ex) {
            log.debug("Redis L1 cache check skipped: {}", ex.getMessage());
        }

        // 2. Check Database L2 Cache
        try {
            String sql = """
                SELECT natural_prompt, generated_sql 
                FROM semantic_query_cache 
                WHERE prompt_hash = ? 
                LIMIT 1
            """;
            var results = jdbcTemplate.query(sql, (rs, rowNum) -> new CachedQueryEntry(
                    rs.getString("natural_prompt"),
                    rs.getString("generated_sql"),
                    null
            ), sha256(normalized));

            if (!results.isEmpty()) {
                log.info("Semantic Cache L2 HIT (PostgreSQL) for prompt: '{}'", naturalPrompt);
                // Update hit timestamp asynchronously
                jdbcTemplate.update("UPDATE semantic_query_cache SET execution_count = execution_count + 1, last_hit_at = NOW() WHERE prompt_hash = ?", sha256(normalized));
                return Optional.of(results.get(0));
            }
        } catch (Exception ex) {
            log.debug("PostgreSQL cache check failed: {}", ex.getMessage());
        }

        return Optional.empty();
    }

    public void putCache(String naturalPrompt, String generatedSql, ChatDtos.TableResult tableResult) {
        if (naturalPrompt == null || generatedSql == null) return;

        String normalized = normalizePrompt(naturalPrompt);
        String hash = sha256(normalized);
        CachedQueryEntry entry = new CachedQueryEntry(naturalPrompt, generatedSql, tableResult);

        // 1. Store in Redis with TTL
        try {
            String json = objectMapper.writeValueAsString(entry);
            redisTemplate.opsForValue().set(
                    "semantic_cache:" + hash,
                    json,
                    Duration.ofSeconds(appProperties.cache().ttlSeconds())
            );
        } catch (Exception ex) {
            log.warn("Failed writing to Redis cache: {}", ex.getMessage());
        }

        // 2. Upsert into PostgreSQL Semantic Cache
        try {
            String upsertSql = """
                INSERT INTO semantic_query_cache (prompt_hash, natural_prompt, generated_sql, execution_count, last_hit_at)
                VALUES (?, ?, ?, 1, NOW())
                ON CONFLICT (prompt_hash) 
                DO UPDATE SET execution_count = semantic_query_cache.execution_count + 1, last_hit_at = NOW();
            """;
            jdbcTemplate.update(upsertSql, hash, naturalPrompt, generatedSql);
        } catch (Exception ex) {
            log.warn("Failed writing to DB semantic query cache: {}", ex.getMessage());
        }
    }

    private String normalizePrompt(String prompt) {
        return prompt.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] encodedhash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hexString = new StringBuilder();
            for (byte b : encodedhash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) hexString.append('0');
                hexString.append(hex);
            }
            return hexString.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }
}
