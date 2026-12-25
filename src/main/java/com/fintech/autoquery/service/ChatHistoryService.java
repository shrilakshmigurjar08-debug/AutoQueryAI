package com.fintech.autoquery.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.autoquery.model.ChatDtos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ChatHistoryService {

    private static final Logger log = LoggerFactory.getLogger(ChatHistoryService.class);

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public ChatHistoryService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    public List<ChatDtos.ChatSessionDto> listUserSessions(String userId) {
        String sql = """
            SELECT id, title, user_id, user_role, status, created_at, updated_at
            FROM chat_sessions
            ORDER BY updated_at DESC
            LIMIT 50
        """;
        return jdbcTemplate.query(sql, (rs, rowNum) -> new ChatDtos.ChatSessionDto(
                rs.getObject("id", UUID.class),
                rs.getString("title"),
                rs.getString("user_id"),
                rs.getString("user_role"),
                rs.getString("status"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        ));
    }

    @Transactional
    public ChatDtos.ChatSessionDto createSession(String title, String userId, String userRole) {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        String safeTitle = (title != null && !title.isBlank()) ? title : "Investigation Case #" + id.toString().substring(0, 8);

        jdbcTemplate.update("""
            INSERT INTO chat_sessions (id, title, user_id, user_role, status, created_at, updated_at)
            VALUES (?, ?, ?, ?, 'ACTIVE', NOW(), NOW())
        """, id, safeTitle, userId != null ? userId : "compliance.officer", userRole != null ? userRole : "ROLE_COMPLIANCE_OFFICER");

        return new ChatDtos.ChatSessionDto(id, safeTitle, userId, userRole, "ACTIVE", now, now);
    }

    public List<ChatDtos.ChatMessageDto> getSessionMessages(UUID sessionId) {
        String sql = """
            SELECT id, session_id, sender, content, sql_query, execution_time_ms, 
                   result_row_count, healed_attempts, metadata, created_at
            FROM chat_messages
            WHERE session_id = ?
            ORDER BY created_at ASC
        """;
        return jdbcTemplate.query(sql, new ChatMessageRowMapper(objectMapper), sessionId);
    }

    @Transactional
    public void recordMessage(UUID sessionId, String sender, String content, String sqlQuery,
                              Integer executionTimeMs, Integer rowCount, Integer healedAttempts,
                              Map<String, Object> metadata) {
        UUID id = UUID.randomUUID();
        String jsonMeta = null;
        if (metadata != null) {
            try {
                jsonMeta = objectMapper.writeValueAsString(metadata);
            } catch (Exception ex) {
                log.warn("Could not serialize metadata: {}", ex.getMessage());
            }
        }

        jdbcTemplate.update("""
            INSERT INTO chat_messages (id, session_id, sender, content, sql_query, 
                                      execution_time_ms, result_row_count, healed_attempts, metadata, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, NOW())
        """, id, sessionId, sender, content, sqlQuery, executionTimeMs, rowCount, healedAttempts, jsonMeta);

        jdbcTemplate.update("UPDATE chat_sessions SET updated_at = NOW() WHERE id = ?", sessionId);
    }

    private static class ChatMessageRowMapper implements RowMapper<ChatDtos.ChatMessageDto> {
        private final ObjectMapper mapper;

        public ChatMessageRowMapper(ObjectMapper mapper) {
            this.mapper = mapper;
        }

        @Override
        public ChatDtos.ChatMessageDto mapRow(ResultSet rs, int rowNum) throws SQLException {
            Map<String, Object> meta = null;
            String metaJson = rs.getString("metadata");
            if (metaJson != null) {
                try {
                    meta = mapper.readValue(metaJson, new TypeReference<>() {});
                } catch (Exception ignored) {}
            }

            return new ChatDtos.ChatMessageDto(
                    rs.getObject("id", UUID.class),
                    rs.getObject("session_id", UUID.class),
                    rs.getString("sender"),
                    rs.getString("content"),
                    rs.getString("sql_query"),
                    rs.getObject("execution_time_ms", Integer.class),
                    rs.getObject("result_row_count", Integer.class),
                    rs.getObject("healed_attempts", Integer.class),
                    meta,
                    rs.getTimestamp("created_at").toInstant()
            );
        }
    }
}
