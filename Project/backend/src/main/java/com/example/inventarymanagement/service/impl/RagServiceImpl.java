package com.example.inventarymanagement.service.impl;

import com.example.inventarymanagement.config.RagProperties;
import com.example.inventarymanagement.dto.RagAskResponse;
import com.example.inventarymanagement.exception.RagInitializationException;
import com.example.inventarymanagement.exception.RagQueryException;
import com.example.inventarymanagement.service.RagService;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;

import dev.langchain4j.model.chat.ChatLanguageModel;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

@Service
public class RagServiceImpl implements RagService {

    private static final Logger logger = LoggerFactory.getLogger(RagServiceImpl.class);
    private static final String EMBEDDINGS_NOT_SUPPORTED = "does not support embeddings";
    private static final String MODEL_LITERAL = "model";
    private static final String MODEL_NOT_FOUND = "not found";

    private final RagProperties ragProperties;
    private final ResourceLoader resourceLoader;
    private final ChromaDbClient chromaDbClient;
    private final RestClient ollamaRestClient;
    private final Optional<ChatLanguageModel> chatLanguageModel;
    private final Optional<com.example.inventarymanagement.config.ChromaDbAutoStarter> chromaAutoStarter;

    private final AtomicBoolean initialized = new AtomicBoolean(false);
    private volatile String collectionId;

    public RagServiceImpl(
            RagProperties ragProperties,
            ResourceLoader resourceLoader,
            ChromaDbClient chromaDbClient,
            @Qualifier("ollamaRestClient") RestClient ollamaRestClient,
            Optional<ChatLanguageModel> chatLanguageModel,
            Optional<com.example.inventarymanagement.config.ChromaDbAutoStarter> chromaAutoStarter) {
        this.ragProperties = ragProperties;
        this.resourceLoader = resourceLoader;
        this.chromaDbClient = chromaDbClient;
        this.ollamaRestClient = ollamaRestClient;
        this.chatLanguageModel = chatLanguageModel;
        this.chromaAutoStarter = chromaAutoStarter;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initializeKnowledgeBase() {
        tryBootstrap();
    }

    // Retries every 30 s so the app self-heals once ChromaDB/Ollama come up
    @Scheduled(fixedDelay = 30_000, initialDelay = 30_000)
    public void retryIfNotInitialized() {
        if (!initialized.get() && ragProperties.isEnabled()) {
            logger.info("RAG not initialized — retrying bootstrap...");
            tryBootstrap();
        }
    }

    private void tryBootstrap() {
        if (!ragProperties.isEnabled()) {
            logger.info("RAG bootstrap skipped because app.rag.enabled=false");
            return;
        }

        if (chatLanguageModel.isEmpty()) {
            logger.warn("RAG bootstrap skipped: chat model bean not configured.");
            return;
        }

        // Start ChromaDB process if auto-start is enabled and it isn't reachable yet
        if (chromaAutoStarter.isPresent() && !chromaAutoStarter.get().ensureRunning()) {
            logger.warn("RAG bootstrap deferred: ChromaDB could not be started.");
            return;
        }

        try {
            String manual = loadManualText();
            List<String> chunks = chunkText(manual, ragProperties.getChunkSize(), ragProperties.getChunkOverlap());
            if (chunks.isEmpty()) {
                logger.warn("RAG bootstrap skipped: no chunks generated from manual.");
                return;
            }

            this.collectionId = chromaDbClient.ensureCollection();

            List<String> ids = new ArrayList<>();
            List<List<Double>> embeddings = new ArrayList<>();
            for (int i = 0; i < chunks.size(); i++) {
                ids.add("chunk-" + i);
                embeddings.add(generateEmbedding(chunks.get(i)));
            }

            chromaDbClient.replaceDocuments(collectionId, ids, chunks, embeddings);
            initialized.set(true);

            logger.info("RAG bootstrap complete. collection={} chunks={} model={}", collectionId, chunks.size(),
                    ragProperties.getOllama().getChatModel());
        } catch (Exception ex) {
            // Non-fatal: app starts normally; /rag/ask returns 503 until ChromaDB/Ollama
            // become available
            initialized.set(false);
            logger.warn("RAG bootstrap failed — RAG will be unavailable until services are reachable. reason={}",
                    ex.getMessage());
        }
    }

    @Override
    public RagAskResponse ask(String question) {
        if (!ragProperties.isEnabled()) {
            throw new RagQueryException("RAG is disabled. Enable app.rag.enabled to use this endpoint.");
        }

        if (!initialized.get()) {
            throw new RagQueryException("RAG knowledge base is unavailable — ChromaDB or Ollama may not be running.");
        }

        try {
            List<Double> queryEmbedding = generateEmbedding(question);
            List<String> contextChunks = chromaDbClient.queryDocuments(collectionId, queryEmbedding,
                    ragProperties.getTopK());

            if (contextChunks.isEmpty()) {
                return new RagAskResponse("I don't have that information in the inventory manual.", List.of());
            }

            String context = String.join("\n\n", contextChunks);
            String prompt = "You are an inventory management assistant. Use only the given context from the inventory manual.\n"
                    + "If answer is unavailable in context, reply exactly: I don't have that information in the inventory manual.\n\n"
                    + "Context:\n" + context + "\n\n"
                    + "Question: " + question + "\n\n"
                    + "Answer:";

            String answer = chatLanguageModel.orElseThrow(
                    () -> new RagQueryException("RAG chat model is not configured."))
                    .generate(prompt);
            String finalAnswer = answer == null || answer.isBlank()
                    ? "I don't have that information in the inventory manual."
                    : answer.trim();
            return new RagAskResponse(finalAnswer, contextChunks);
        } catch (Exception ex) {
            logger.error("RAG query failed. questionLength={} message={}", question == null ? 0 : question.length(),
                    ex.getMessage(), ex);
            throw new RagQueryException("Failed to process RAG question.", ex);
        }
    }

    private String loadManualText() {
        Resource resource = resourceLoader.getResource(Objects.requireNonNull(ragProperties.getManualLocation()));
        try {
            byte[] content = resource.getInputStream().readAllBytes();
            return new String(content, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new RagInitializationException(
                    "Unable to read inventory manual at " + ragProperties.getManualLocation(), ex);
        }
    }

    private List<String> chunkText(String text, int chunkSize, int chunkOverlap) {
        List<String> chunks = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return chunks;
        }

        String normalized = text.replace("\r", "").trim();
        if (normalized.length() <= chunkSize) {
            chunks.add(normalized);
            return chunks;
        }

        int start = 0;
        while (start < normalized.length()) {
            int end = Math.min(start + chunkSize, normalized.length());
            chunks.add(normalized.substring(start, end).trim());

            if (end == normalized.length()) {
                break;
            }

            start = Math.max(end - chunkOverlap, start + 1);
        }
        return chunks;
    }

    private List<Double> generateEmbedding(String input) {
        try {
            return embedUsingModernApi(input);
        } catch (HttpServerErrorException ex) {
            if (supportsLocalFallback(ex.getResponseBodyAsString())) {
                logger.warn("Ollama embedding endpoint unavailable. Falling back to local hash embeddings.");
                return localHashEmbedding(input);
            }
            throw ex;
        } catch (HttpClientErrorException ex) {
            if (ex.getStatusCode().value() == 404 || supportsLocalFallback(ex.getResponseBodyAsString())) {
                logger.warn("Ollama embedding model unavailable. Falling back to local hash embeddings.");
                return localHashEmbedding(input);
            }
            throw ex;
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 404) {
                return embedUsingLegacyApi(input);
            }
            throw ex;
        } catch (Exception ex) {
            logger.warn("Embedding generation failed. Using local hash embeddings. reason={}", ex.getMessage());
            return localHashEmbedding(input);
        }
    }

    private boolean supportsLocalFallback(String responseBody) {
        if (responseBody == null) {
            return false;
        }
        String text = responseBody.toLowerCase();
        return text.contains(EMBEDDINGS_NOT_SUPPORTED)
                || text.contains(MODEL_LITERAL) && text.contains(MODEL_NOT_FOUND);
    }

    private List<Double> localHashEmbedding(String input) {
        String text = input == null ? "" : input;
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new RagQueryException("Failed to compute local embedding hash.", e);
        }

        List<Double> vector = new ArrayList<>(digest.length);
        for (byte value : digest) {
            vector.add((value & 0xFF) / 255.0d);
        }
        return vector;
    }

    private List<Double> embedUsingModernApi(String input) {
        Map<String, Object> payload = new HashMap<>();
        payload.put(MODEL_LITERAL, ragProperties.getOllama().getEmbeddingModel());
        payload.put("input", input);

        JsonNode response = ollamaRestClient.post()
                .uri("/api/embed")
                .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                .body(payload)
                .retrieve()
                .body(JsonNode.class);

        JsonNode embeddingsNode = response == null ? null : response.path("embeddings");
        if (embeddingsNode == null || !embeddingsNode.isArray() || embeddingsNode.isEmpty()) {
            throw new RagQueryException("Ollama /api/embed did not return embeddings.");
        }

        return readNumberArray(embeddingsNode.get(0));
    }

    private List<Double> embedUsingLegacyApi(String input) {
        Map<String, Object> payload = new HashMap<>();
        payload.put(MODEL_LITERAL, ragProperties.getOllama().getEmbeddingModel());
        payload.put("prompt", input);

        JsonNode response = ollamaRestClient.post()
                .uri("/api/embeddings")
                .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                .body(payload)
                .retrieve()
                .body(JsonNode.class);

        JsonNode embeddingNode = response == null ? null : response.path("embedding");
        if (embeddingNode == null || !embeddingNode.isArray() || embeddingNode.isEmpty()) {
            throw new RagQueryException("Ollama /api/embeddings did not return embedding vector.");
        }

        return readNumberArray(embeddingNode);
    }

    private List<Double> readNumberArray(JsonNode node) {
        if (node == null || !node.isArray()) {
            throw new RagQueryException("Embedding payload is invalid.");
        }

        List<Double> result = new ArrayList<>();
        for (JsonNode value : node) {
            result.add(value.asDouble());
        }
        return result;
    }
}
