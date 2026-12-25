package com.fintech.autoquery.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.autoquery.model.ActionDtos;
import com.fintech.autoquery.model.ChatDtos;
import com.fintech.autoquery.service.ActionGatewayTools;
import com.fintech.autoquery.service.AnalyticsEngineService;
import com.fintech.autoquery.service.ChatHistoryService;
import com.fintech.autoquery.service.HybridIntentRouter;
import com.fintech.autoquery.service.VectorRagService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);

    private final HybridIntentRouter intentRouter;
    private final AnalyticsEngineService analyticsEngine;
    private final VectorRagService vectorRagService;
    private final ActionGatewayTools actionGateway;
    private final ChatHistoryService historyService;
    private final ObjectMapper objectMapper;

    public ChatController(HybridIntentRouter intentRouter,
                          AnalyticsEngineService analyticsEngine,
                          VectorRagService vectorRagService,
                          ActionGatewayTools actionGateway,
                          ChatHistoryService historyService,
                          ObjectMapper objectMapper) {
        this.intentRouter = intentRouter;
        this.analyticsEngine = analyticsEngine;
        this.vectorRagService = vectorRagService;
        this.actionGateway = actionGateway;
        this.historyService = historyService;
        this.objectMapper = objectMapper;
    }

    /**
     * Server-Sent Events (SSE) Stream Endpoint for Reactive Token & Event Streaming.
     */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> streamChatGet(
            @RequestParam("prompt") String prompt,
            @RequestParam(value = "sessionId", required = false) UUID sessionId,
            @RequestParam(value = "maxRows", defaultValue = "50") int maxRows) {

        return executeChatStream(prompt, sessionId, maxRows);
    }

    @PostMapping(value = "/stream", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> streamChatPost(@RequestBody ChatDtos.ChatRequest request) {
        return executeChatStream(
                request.prompt(),
                request.sessionId(),
                request.maxRows() != null ? request.maxRows() : 50
        );
    }

    private Flux<ServerSentEvent<String>> executeChatStream(String prompt, UUID sessionId, int maxRows) {
        String traceId = MDC.get("traceId");
        if (traceId == null) traceId = "tr-" + UUID.randomUUID().toString().substring(0, 10);
        final String currentTrace = traceId;

        // Capture ThreadLocal SecurityContext & MDC before spawning the virtual thread
        final SecurityContext securityContext = SecurityContextHolder.getContext();
        final Map<String, String> mdcContextMap = MDC.getCopyOfContextMap();

        Authentication auth = securityContext.getAuthentication();
        String userId = (auth != null && auth.getName() != null) ? auth.getName() : "sarah.jenkins@institutional-bank.com";
        String userRole = (auth != null && !auth.getAuthorities().isEmpty()) ?
                auth.getAuthorities().iterator().next().getAuthority() : "ROLE_COMPLIANCE_OFFICER";

        // Ensure active session
        UUID activeSessionId = (sessionId != null) ? sessionId : historyService.createSession(
                generateSessionTitle(prompt), userId, userRole
        ).id();

        // Record User Prompt in Chat History
        historyService.recordMessage(activeSessionId, "USER", prompt, null, null, null, 0, null);

        Sinks.Many<ServerSentEvent<String>> sink = Sinks.many().unicast().onBackpressureBuffer();

        // Process asynchronously on virtual thread with propagated SecurityContext & MDC
        Thread.startVirtualThread(() -> {
            SecurityContextHolder.setContext(securityContext);
            if (mdcContextMap != null) {
                MDC.setContextMap(mdcContextMap);
            }
            long startTime = System.currentTimeMillis();
            try {
                // Step 1: Hybrid Intent Routing (Groq LLM)
                emitEvent(sink, ChatDtos.ChatStreamEvent.thinking("Evaluating intent with Hybrid AI Router (Groq LLM)..."));
                HybridIntentRouter.RoutingDecision routing = intentRouter.route(prompt);
                emitEvent(sink, ChatDtos.ChatStreamEvent.intent(routing.path().name(), routing.explanation()));
                Thread.sleep(150);

                switch (routing.path()) {
                    case ACTION_GATEWAY -> {
                        // --- PATH C: Action Gateway (Write Path) ---
                        emitEvent(sink, ChatDtos.ChatStreamEvent.thinking("Action Gateway activated: Executing verified state mutation..."));
                        ActionDtos.ActionResponse actionResp = actionGateway.dispatchIntent(prompt);

                        ChatDtos.ActionGatewayResult actionResult = new ChatDtos.ActionGatewayResult(
                                actionResp.actionName(),
                                "FINANCIAL_ENTITY",
                                actionResp.targetId(),
                                actionResp.success() ? "EXECUTED" : "FAILED",
                                actionResp.authorizedRole(),
                                actionResp.message(),
                                actionResp.details()
                        );

                        emitEvent(sink, ChatDtos.ChatStreamEvent.action(actionResult, currentTrace));

                        String explanation = "Compliance Action Confirmed: " + actionResp.message() +
                                " Immutable audit log recorded under trace " + currentTrace + ".";
                        streamTokens(sink, explanation);

                        long duration = System.currentTimeMillis() - startTime;
                        historyService.recordMessage(activeSessionId, "AI", explanation, null, (int) duration, 1, 0,
                                Map.of("action", actionResp.actionName(), "target", actionResp.targetId(), "route", "ACTION_GATEWAY"));

                        emitEvent(sink, ChatDtos.ChatStreamEvent.done("Action Gateway execution finalized.", duration, currentTrace, "ACTION_GATEWAY"));
                    }

                    case UNSTRUCTURED_RAG -> {
                        // --- PATH B: Unstructured RAG Multi-File Knowledge Base ---
                        emitEvent(sink, ChatDtos.ChatStreamEvent.thinking("Querying pgvector Multi-File Knowledge Base (Local ONNX MiniLM)..."));
                        VectorRagService.RagResult ragResult = vectorRagService.queryKnowledgeBase(prompt, event -> emitEvent(sink, event));

                        // Stream grounded answer tokens
                        streamTokens(sink, ragResult.answer());

                        long duration = System.currentTimeMillis() - startTime;
                        historyService.recordMessage(activeSessionId, "AI", ragResult.answer(), null, (int) duration,
                                ragResult.citations().size(), 0, Map.of("route", "UNSTRUCTURED_RAG", "citationCount", ragResult.citations().size()));

                        emitEvent(sink, ChatDtos.ChatStreamEvent.done("Multi-File RAG synthesis finalized with verified source citations.",
                                duration, currentTrace, "UNSTRUCTURED_RAG"));
                    }

                    case STRUCTURED_SQL -> {
                        // --- PATH A: Structured SQL Analytics Engine ---
                        ChatDtos.TableResult result = analyticsEngine.processNaturalQuery(
                                prompt,
                                maxRows,
                                event -> emitEvent(sink, event)
                        );

                        long duration = System.currentTimeMillis() - startTime;

                        String summary = "Retrieved " + result.totalRows() + " institutional records matching compliance criteria." +
                                (result.cacheHit() ? " Served from Semantic Cache." : " Validated via Zero-Trust AST Gate.");
                        streamTokens(sink, summary);

                        emitEvent(sink, ChatDtos.ChatStreamEvent.table(result, result.generatedSql(), duration, currentTrace));

                        historyService.recordMessage(activeSessionId, "AI", summary, result.generatedSql(),
                                (int) duration, result.totalRows(), 0, Map.of("cacheHit", result.cacheHit(), "route", "STRUCTURED_SQL"));

                        emitEvent(sink, ChatDtos.ChatStreamEvent.done("Query execution and AST verification complete.", duration, currentTrace, "STRUCTURED_SQL"));
                    }
                }

                sink.tryEmitComplete();
            } catch (Exception ex) {
                log.error("Error during streaming chat processing: {}", ex.getMessage(), ex);
                emitEvent(sink, ChatDtos.ChatStreamEvent.error(ex.getMessage(), currentTrace));
                sink.tryEmitComplete();
            } finally {
                SecurityContextHolder.clearContext();
                MDC.clear();
            }
        });

        return sink.asFlux();
    }

    private void emitEvent(Sinks.Many<ServerSentEvent<String>> sink, ChatDtos.ChatStreamEvent event) {
        try {
            String json = objectMapper.writeValueAsString(event);
            sink.tryEmitNext(ServerSentEvent.<String>builder()
                    .event(event.eventType())
                    .data(json)
                    .build());
        } catch (Exception ex) {
            log.error("Failed emitting SSE event: {}", ex.getMessage());
        }
    }

    private void streamTokens(Sinks.Many<ServerSentEvent<String>> sink, String fullText) {
        String[] words = fullText.split(" ");
        for (String word : words) {
            emitEvent(sink, ChatDtos.ChatStreamEvent.token(word + " "));
            try {
                Thread.sleep(20);
            } catch (InterruptedException ignored) {}
        }
    }

    private String generateSessionTitle(String prompt) {
        if (prompt.length() > 40) {
            return prompt.substring(0, 37) + "...";
        }
        return prompt;
    }

    // --- Session History REST Endpoints ---

    @GetMapping("/sessions")
    public List<ChatDtos.ChatSessionDto> getSessions() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String userId = (auth != null) ? auth.getName() : "sarah.jenkins@institutional-bank.com";
        return historyService.listUserSessions(userId);
    }

    @PostMapping("/sessions")
    public ChatDtos.ChatSessionDto createSession(@RequestBody Map<String, String> body) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String userId = (auth != null) ? auth.getName() : "sarah.jenkins@institutional-bank.com";
        String role = (auth != null && !auth.getAuthorities().isEmpty()) ?
                auth.getAuthorities().iterator().next().getAuthority() : "ROLE_COMPLIANCE_OFFICER";
        return historyService.createSession(body.get("title"), userId, role);
    }

    @GetMapping("/sessions/{sessionId}/messages")
    public List<ChatDtos.ChatMessageDto> getSessionMessages(@PathVariable UUID sessionId) {
        return historyService.getSessionMessages(sessionId);
    }
}