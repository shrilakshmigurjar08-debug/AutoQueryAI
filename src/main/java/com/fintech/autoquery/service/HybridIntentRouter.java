package com.fintech.autoquery.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.autoquery.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The Intelligent Hybrid Intent Router: The Brain of AutoQuery AI
 * Uses Groq LLM to classify user prompts into:
 * Path A: Structured SQL (AnalyticsEngineService)
 * Path B: Unstructured RAG (VectorRagService)
 * Path C: Action Gateway (ActionGatewayTools / Maker-Checker)
 */
@Service
public class HybridIntentRouter {

    private static final Logger log = LoggerFactory.getLogger(HybridIntentRouter.class);

    public enum RoutePath {
        STRUCTURED_SQL,   // Path A: Relational Database Analytics Engine
        UNSTRUCTURED_RAG, // Path B: Multi-File Knowledge Base RAG
        ACTION_GATEWAY    // Path C: Tool-Calling State Mutation Gateway
    }

    public record RoutingDecision(
            RoutePath path,
            String explanation,
            double confidence
    ) {}

    private final AppProperties appProperties;
    private final ObjectMapper objectMapper;
    private final ChatModel chatModel;
    private final HttpClient httpClient;

    @Value("${spring.ai.openai.api-key}")
    private String groqApiKey;

    @Value("${spring.ai.openai.base-url:https://api.groq.com/openai/v1}")
    private String groqBaseUrl;

    @Autowired
    public HybridIntentRouter(AppProperties appProperties,
                              ObjectMapper objectMapper,
                              @Autowired(required = false) ChatModel chatModel) {
        this.appProperties = appProperties;
        this.objectMapper = objectMapper;
        this.chatModel = chatModel;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    /**
     * Classifies user prompt into Path A (SQL), Path B (RAG), or Path C (Action)
     */
    public RoutingDecision route(String prompt) {
        if (prompt == null || prompt.isBlank()) {
            return new RoutingDecision(RoutePath.STRUCTURED_SQL, "Defaulting empty prompt to structured search.", 1.0);
        }

        // Fast-path heuristic check for state mutations
        if (isActionCommand(prompt)) {
            return new RoutingDecision(RoutePath.ACTION_GATEWAY, "Detected state-mutating compliance directive.", 0.99);
        }

        // Use Groq LLM for intelligent semantic classification
        try {
            RoutingDecision llmDecision = classifyWithGroq(prompt);
            if (llmDecision != null) {
                log.info("[ROUTER] Groq LLM classified prompt as {}: '{}' ({})",
                        llmDecision.path(), prompt, llmDecision.explanation());
                return llmDecision;
            }
        } catch (Exception ex) {
            log.warn("Groq LLM intent classification failed: {}. Falling back to deterministic heuristics.", ex.getMessage());
        }

        // Deterministic Fallback Heuristics
        return heuristicClassify(prompt);
    }

    private RoutingDecision classifyWithGroq(String userPrompt) {
        String classifierPrompt = """
            You are the Intent Router for an institutional FinTech system.
            Classify the user's intent into exactly ONE category:
            
            1. ACTION_GATEWAY: Commands that change state (e.g., freeze account, place hold, flag transaction, file SAR, submit to maker-checker queue).
            2. UNSTRUCTURED_RAG: Inquiries about compliance guidelines, KYC requirements, policies, beneficial ownership laws, OFAC memos, advisory circulars, uploaded PDFs, or documentation.
            3. STRUCTURED_SQL: Inquiries requiring relational database metrics, transaction counts, balance sums, account lists, wire transfer details, or tabular database records.
            
            Return JSON ONLY:
            {"path": "STRUCTURED_SQL" | "UNSTRUCTURED_RAG" | "ACTION_GATEWAY", "reason": "brief rationale"}
            
            User Input: """ + userPrompt;

        // Try Spring AI ChatModel
        if (chatModel != null) {
            try {
                String response = chatModel.call(new Prompt(classifierPrompt)).getResult().getOutput().getContent();
                return parseJsonResponse(response);
            } catch (Exception ignored) {}
        }

        // Try direct Groq endpoint
        try {
            String endpoint = groqBaseUrl.endsWith("/") ? groqBaseUrl + "chat/completions" : groqBaseUrl + "/chat/completions";
            Map<String, Object> reqBody = Map.of(
                    "model", appProperties.llm().groqModel(),
                    "messages", List.of(
                            Map.of("role", "system", "content", "You are a JSON-only intent router for financial systems."),
                            Map.of("role", "user", "content", classifierPrompt)
                    ),
                    "temperature", 0.0,
                    "response_format", Map.of("type", "json_object")
            );

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + groqApiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(reqBody)))
                    .timeout(Duration.ofSeconds(4))
                    .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200) {
                JsonNode root = objectMapper.readTree(resp.body());
                String content = root.path("choices").get(0).path("message").path("content").asText();
                return parseJsonResponse(content);
            }
        } catch (Exception ex) {
            log.debug("Direct Groq router request error: {}", ex.getMessage());
        }

        return null;
    }

    private RoutingDecision parseJsonResponse(String json) {
        try {
            JsonNode node = objectMapper.readTree(json);
            String pathStr = node.path("path").asText().toUpperCase(Locale.ROOT);
            String reason = node.path("reason").asText("Classified by Groq AI Reasoning Engine.");

            RoutePath path = switch (pathStr) {
                case "ACTION_GATEWAY" -> RoutePath.ACTION_GATEWAY;
                case "UNSTRUCTURED_RAG" -> RoutePath.UNSTRUCTURED_RAG;
                default -> RoutePath.STRUCTURED_SQL;
            };

            return new RoutingDecision(path, reason, 0.95);
        } catch (Exception ex) {
            return null;
        }
    }

    private boolean isActionCommand(String prompt) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        return lower.contains("freeze") ||
               lower.contains("block account") ||
               lower.contains("unfreeze") ||
               lower.contains("flag transaction") ||
               lower.contains("place hold") ||
               lower.contains("generate sar") ||
               lower.contains("file sar") ||
               lower.contains("maker checker") ||
               lower.contains("maker-checker");
    }

    private RoutingDecision heuristicClassify(String prompt) {
        String lower = prompt.toLowerCase(Locale.ROOT);

        // Check for Unstructured RAG keywords
        if (lower.contains("policy") ||
            lower.contains("kyc") ||
            lower.contains("beneficial ownership") ||
            lower.contains("handbook") ||
            lower.contains("guideline") ||
            lower.contains("advisory") ||
            lower.contains("circular") ||
            lower.contains("pdf") ||
            lower.contains("document") ||
            lower.contains("vault") ||
            lower.contains("file") ||
            lower.contains("threshold rule") ||
            lower.contains("50 percent rule") ||
            lower.contains("31 cfr") ||
            lower.contains("fincen rule") ||
            lower.contains("what are the requirements") ||
            lower.contains("what is the regulation")) {
            return new RoutingDecision(RoutePath.UNSTRUCTURED_RAG, "Heuristic match: regulatory document & policy inquiry.", 0.88);
        }

        // Default to Structured NL2SQL
        return new RoutingDecision(RoutePath.STRUCTURED_SQL, "Heuristic match: quantitative ledger / database query.", 0.85);
    }
}
