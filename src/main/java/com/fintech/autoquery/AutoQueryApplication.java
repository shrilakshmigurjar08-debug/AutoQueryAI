package com.fintech.autoquery;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;

import java.util.List;

/**
 * AutoQuery AI: Self-Healing NL2SQL Engine and Action Gateway
 * 
 * Enterprise FinTech CQRS Architecture:
 * - Reads: Dynamic Schema Introspection, JSqlParser Zero-Trust AST Gate, Self-Healing SQL Loop
 * - Writes: DML Blocking, Spring AI Tool-Calling / Method Security (@PreAuthorize)
 */
@SpringBootApplication
@EnableTransactionManagement
@EnableScheduling
@ConfigurationPropertiesScan
public class AutoQueryApplication {

    public static void main(String[] args) {
        SpringApplication.run(AutoQueryApplication.class, args);
    }

    /**
     * Offline-safe Mock Embedding Model bean to bypass external GitHub ONNX model downloads.
     */
    @Bean
    @Primary
    public EmbeddingModel embeddingModel() {
        return new EmbeddingModel() {
            @Override
            public EmbeddingResponse call(org.springframework.ai.embedding.EmbeddingRequest request) {
                List<Embedding> embeddings = request.getInstructions().stream()
                        .map(text -> new Embedding(new float[384], 0))
                        .toList();
                return new EmbeddingResponse(embeddings);
            }

            @Override
            public float[] embed(String text) {
                return new float[384];
            }

            @Override
            public float[] embed(Document document) {
                // TODO Auto-generated method stub
                throw new UnsupportedOperationException("Unimplemented method 'embed'");
            }
        };
    }
}