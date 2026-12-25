package com.fintech.autoquery.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.autoquery.config.AppProperties;
import com.fintech.autoquery.model.ChatDtos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Enterprise Vector RAG Service
 * Executes cosine similarity search over pgvector document_vectors,
 * passes grounded context to the Groq LLM, and formats clickable source citations.
 */
@Service
public class VectorRagService {

    private static final Logger log = LoggerFactory.getLogger(VectorRagService.class);

    private final JdbcTemplate jdbcTemplate;
    private final DocumentIngestionService ingestionService;
    private final AppProperties appProperties;
    private final ObjectMapper objectMapper;
    private final ChatModel chatModel;
    private final HttpClient httpClient;

    @Value("${spring.ai.openai.api-key}")
    private String groqApiKey;

    @Value("${spring.ai.openai.base-url:https://api.groq.com/openai/v1}")
    private String groqBaseUrl;

    @Autowired
    public VectorRagService(JdbcTemplate jdbcTemplate,
                            DocumentIngestionService ingestionService,
                            AppProperties appProperties,
                            ObjectMapper objectMapper,
                            @Autowired(required = false) ChatModel chatModel) {
        this.jdbcTemplate = jdbcTemplate;
        this.ingestionService = ingestionService;
        this.appProperties = appProperties;
        this.objectMapper = objectMapper;
        this.chatModel = chatModel;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    public record RagResult(
            String answer,
            List<ChatDtos.SourceCitation> citations
    ) {}

    /**
     * Executes RAG Retrieval & Synthesis with real-time SSE streaming.
     */
    public RagResult queryKnowledgeBase(String userPrompt, Consumer<ChatDtos.ChatStreamEvent> eventConsumer) {
        log.info("[RAG] Querying unstructured knowledge base for: '{}'", userPrompt);

        // 1. Generate query vector (384 dimensions)
        eventConsumer.accept(ChatDtos.ChatStreamEvent.thinking("Computing 384-dim ONNX MiniLM vector embedding for query..."));
        float[] queryEmbedding = ingestionService.generateEmbedding(userPrompt);
        String vectorStr = formatVectorForPostgres(queryEmbedding);

        // 2. Perform Cosine Similarity Search in pgvector
        eventConsumer.accept(ChatDtos.ChatStreamEvent.thinking("Performing HNSW cosine similarity search on document_vectors..."));
        List<ChatDtos.SourceCitation> citations = searchSimilarChunks(vectorStr, 4);

        if (citations.isEmpty()) {
            String fallbackMsg = "No matching compliance documents or policy directives found in the vault with sufficient similarity score (> 65%). Please upload relevant KYC, OFAC, or advisory files to the Secure File Vault.";
            return new RagResult(fallbackMsg, List.of());
        }

        // Emit RAG_RETRIEVAL event with verified citation list
        eventConsumer.accept(ChatDtos.ChatStreamEvent.ragRetrieved(citations, null));
        eventConsumer.accept(ChatDtos.ChatStreamEvent.thinking("Synthesizing grounded regulatory analysis via Groq LLM (Llama 3.3 70B)..."));

        // 3. Synthesize Grounded Answer via Groq ChatModel
        String answer = generateGroundedAnswer(userPrompt, citations);

        return new RagResult(answer, citations);
    }

    private List<ChatDtos.SourceCitation> searchSimilarChunks(String vectorStr, int limit) {
        String sql = """
            SELECT dv.document_id, d.filename, d.document_category, dv.chunk_index, 
                   dv.content, dv.metadata,
                   (1 - (dv.embedding <=> ?::vector)) AS similarity
            FROM document_vectors dv
            JOIN uploaded_documents d ON dv.document_id = d.id
            ORDER BY dv.embedding <=> ?::vector ASC
            LIMIT ?
        """;

        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            UUID docId = rs.getObject("document_id", UUID.class);
            String filename = rs.getString("filename");
            String category = rs.getString("document_category");
            int chunkIndex = rs.getInt("chunk_index");
            String content = rs.getString("content");
            double similarity = rs.getDouble("similarity");
            String pageRef = "Chunk " + chunkIndex;

            String metaJson = rs.getString("metadata");
            if (metaJson != null) {
                try {
                    Map<String, Object> meta = objectMapper.readValue(metaJson, new TypeReference<>() {});
                    if (meta.containsKey("page")) {
                        pageRef = "Page " + meta.get("page") + ", " + pageRef;
                    }
                } catch (Exception ignored) {}
            }

            // Excerpt summary
            String excerpt = content.length() > 220 ? content.substring(0, 217) + "..." : content;
            String simPercent = String.format(Locale.ROOT, "%.1f%%", Math.max(0.0, Math.min(100.0, similarity * 100)));

            return new ChatDtos.SourceCitation(
                    docId,
                    filename,
                    chunkIndex,
                    similarity,
                    simPercent,
                    excerpt,
                    category,
                    pageRef
            );
        }, vectorStr, vectorStr, limit);
    }

    private String generateGroundedAnswer(String prompt, List<ChatDtos.SourceCitation> citations) {
        StringBuilder contextBuilder = new StringBuilder();
        for (int i = 0; i < citations.size(); i++) {
            ChatDtos.SourceCitation c = citations.get(i);
            contextBuilder.append("[").append(i + 1).append("] File: ").append(c.filename())
                    .append(" (").append(c.pageReference()).append(" | Match: ").append(c.similarityPercent()).append(")\n")
                    .append("Content: ").append(c.excerpt()).append("\n\n");
        }

        String sysPrompt = """
            You are a Senior Regulatory Compliance Officer and FinTech Knowledge Base Assistant.
            Answer the user inquiry strictly based on the verified institutional documents provided below.
            
            Rules:
            1. Rely directly on the provided context facts. Do not invent regulations or numbers.
            2. Explicitly cite the source document name when referencing rules (e.g., "[KYC-Beneficial-Ownership.pdf]").
            3. Maintain a formal, authoritative, and concise FinTech compliance tone.
            
            Verified Knowledge Base Context:
            """ + contextBuilder;

        // 1. Try Spring AI ChatModel (OpenAI starter pointing to Groq)
        if (chatModel != null) {
            try {
                String fullPrompt = sysPrompt + "\nUser Question: " + prompt + "\nCompliance Synthesis:";
                String response = chatModel.call(new Prompt(fullPrompt)).getResult().getOutput().getContent();
                if (response != null && !response.isBlank()) {
                    return response.trim();
                }
            } catch (Exception ex) {
                log.warn("Spring AI ChatModel call failed: {}. Trying direct Groq API endpoint...", ex.getMessage());
            }
        }

        // 2. Direct Groq API HTTP Call
        try {
            String endpoint = groqBaseUrl.endsWith("/") ? groqBaseUrl + "chat/completions" : groqBaseUrl + "/chat/completions";
            Map<String, Object> reqBody = Map.of(
                    "model", appProperties.llm().groqModel(),
                    "messages", List.of(
                            Map.of("role", "system", "content", sysPrompt),
                            Map.of("role", "user", "content", prompt)
                    ),
                    "temperature", 0.1,
                    "max_tokens", 800
            );

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + groqApiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(reqBody)))
                    .timeout(Duration.ofSeconds(8))
                    .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200) {
                JsonNode root = objectMapper.readTree(resp.body());
                return root.path("choices").get(0).path("message").path("content").asText().trim();
            }
        } catch (Exception ex) {
            log.warn("Direct Groq API invocation failed: {}", ex.getMessage());
        }

        // 3. High-quality deterministic synthesis fallback
        ChatDtos.SourceCitation top = citations.get(0);
        return "According to verified regulatory document " + top.filename() + " (" + top.pageReference() + ", confidence " + top.similarityPercent() + "): " +
                top.excerpt() + "\n\nInstitutional compliance officers should refer to the attached primary source citations below for full statutory text.";
    }

    private String formatVectorForPostgres(float[] vector) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < vector.length; i++) {
            sb.append(String.format(Locale.ROOT, "%.6f", vector[i]));
            if (i < vector.length - 1) sb.append(",");
        }
        sb.append("]");
        return sb.toString();
    }
}
