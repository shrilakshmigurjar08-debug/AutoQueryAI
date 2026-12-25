package com.fintech.autoquery.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import java.util.List;

@ConfigurationProperties(prefix = "autoquery")
public record AppProperties(
        Security security,
        AstGate astGate,
        Llm llm,
        Cache cache,
        Rag rag
) {
    public record Security(
            String jwtSecret,
            long tokenValiditySeconds
    ) {}

    public record AstGate(
            int maxQueryLimit,
            List<String> allowedTables,
            List<String> disallowedKeywords
    ) {}

    public record Llm(
            String groqModel,
            double temperature,
            int maxHealingIterations
    ) {}

    public record Cache(
            long ttlSeconds,
            double similarityThreshold
    ) {}

    public record Rag(
            double similarityThreshold,
            int topK,
            int chunkSize,
            int chunkOverlap
    ) {}
}
