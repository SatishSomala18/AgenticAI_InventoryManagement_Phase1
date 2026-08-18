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

        // Short-circuit for live-data questions: never pass them to the LLM.
        // Small models like smollm hallucinate product names and values when asked
        // about current stock, so we return a deterministic guidance response instead.
        LiveDataIntent intent = classifyLiveDataIntent(question);
        if (intent != null) {
            logger.info("Live-data question detected — bypassing LLM. question={} intent={}", question, intent.name());
            return buildLiveDataGuidanceResponse(intent);
        }

        try {
            List<Double> queryEmbedding = generateEmbedding(question);
            List<String> contextChunks = chromaDbClient.queryDocuments(collectionId, queryEmbedding,
                    ragProperties.getTopK());

            if (contextChunks.isEmpty()) {
                return new RagAskResponse("I don't have that information in the inventory manual.", List.of());
            }

            String context = String.join("\n---\n", contextChunks);
            String prompt = buildPrompt(question, context);

            String answer = chatLanguageModel.orElseThrow(
                    () -> new RagQueryException("RAG chat model is not configured."))
                    .generate(prompt);
            String finalAnswer = answer == null || answer.isBlank()
                    ? "I don't have that information in the inventory manual."
                    : answer.trim();

            logger.debug("RAG answer generated. questionLength={} answerLength={} contextChunks={}",
                    question.length(), finalAnswer.length(), contextChunks.size());
            return new RagAskResponse(finalAnswer, contextChunks);
        } catch (Exception ex) {
            logger.error("RAG query failed. questionLength={} message={}", question == null ? 0 : question.length(),
                    ex.getMessage(), ex);
            throw new RagQueryException("Failed to process RAG question.", ex);
        }
    }

    /** Categories of live-data question that map to specific app pages. */
    private enum LiveDataIntent {
        LOW_STOCK("/alerts"),
        DASHBOARD("/dashboard"),
        PRODUCTS("/products"),
        STOCK("/stock-movements");

        final String page;

        LiveDataIntent(String page) {
            this.page = page;
        }
    }

    /**
     * Return the intent when the question asks for live inventory data,
     * or {@code null} when the question is purely about policy.
     *
     * <p>
     * Patterns are kept deliberately specific to avoid false-positive matches
     * on policy questions that happen to mention product categories.
     */
    private LiveDataIntent classifyLiveDataIntent(String question) {
        if (question == null) {
            return null;
        }
        String q = question.toLowerCase();

        // Low-stock / reorder queries — require a clear intent to GET A LIST of
        // products
        if (q.contains("below reorder") || q.contains("under reorder")
                || q.contains("need reorder") || q.contains("need restock")
                || q.contains("products are below") || q.contains("products need reorder")
                || q.contains("items are below") || q.contains("items need reorder")
                || (q.contains("which") && q.contains("products") && q.contains("reorder"))
                || (q.contains("which") && q.contains("items") && q.contains("stock"))
                || (q.contains("what") && q.contains("products") && q.contains("reorder"))
                || (q.contains("list") && q.contains("products") && q.contains("stock"))
                || q.contains("products need restocking")
                || q.contains("show me products")
                || q.contains("show products below")) {
            return LiveDataIntent.LOW_STOCK;
        }

        // Dashboard / summary metrics queries
        if (q.contains("total value") || q.contains("inventory value")
                || q.contains("stock value") || q.contains("total stock value")
                || q.contains("total inventory value")
                || (q.contains("how much") && q.contains("inventory"))
                || q.contains("inventory worth")
                || (q.contains("open") && q.contains("purchase order") && q.contains("how many"))
                || q.contains("how many low stock")
                || q.contains("how many out of stock")
                || q.contains("inventory summary metrics")
                || (q.contains("dashboard") && !q.contains("dashboard stats") && !q.contains("dashboard endpoint"))) {
            return LiveDataIntent.DASHBOARD;
        }

        // Specific product stock queries
        if ((q.contains("current stock") && q.contains("of"))
                || (q.contains("stock level") && q.contains("for"))
                || q.contains("quantity on hand")
                || q.contains("how many units of")
                || q.contains("available quantity of")) {
            return LiveDataIntent.PRODUCTS;
        }

        // Stock movements / history
        if (q.contains("recent stock movements") || q.contains("movement history for")) {
            return LiveDataIntent.STOCK;
        }

        return null;
    }

    /**
     * Build a deterministic, hallucination-free guidance response for live-data
     * questions.
     */
    private RagAskResponse buildLiveDataGuidanceResponse(LiveDataIntent intent) {
        String answer;
        switch (intent) {
            case LOW_STOCK:
                answer = "This question asks about current product stock levels, which require live data from the inventory system.\n\n"
                        + "To see products below their reorder point:\n"
                        + "• Go to the Alerts page to see all active low-stock and out-of-stock alerts.\n"
                        + "• Go to the Products page and apply the \"Low Stock\" filter.\n\n"
                        + "The RAG assistant answers policy questions such as \"How is the reorder point calculated?\" "
                        + "or \"What happens when a low stock alert is triggered?\"";
                break;
            case DASHBOARD:
                answer = "This question asks for live inventory metrics (total value, open POs, stock counts) "
                        + "which are not available in the policy manual.\n\n"
                        + "To see live inventory metrics:\n"
                        + "• Go to the Dashboard for total product count, low-stock count, out-of-stock count, "
                        + "open purchase orders, and total stock value.\n\n"
                        + "The RAG assistant answers policy questions such as \"How is inventory valued?\" "
                        + "or \"What is the EOQ formula?\"";
                break;
            case PRODUCTS:
                answer = "This question asks about current stock quantities for specific products, "
                        + "which require live data from the inventory system.\n\n"
                        + "To see current stock levels:\n"
                        + "• Go to the Products page and search by SKU or product name.\n"
                        + "• Select a product to view on-hand quantity, available quantity, and reorder configuration.\n\n"
                        + "The RAG assistant answers policy questions such as \"What does quantity_available mean?\" "
                        + "or \"When should a stock adjustment be raised?\"";
                break;
            default:
                answer = "This question asks about recent stock movements or transaction history, "
                        + "which require live data from the inventory system.\n\n"
                        + "To see stock movements:\n"
                        + "• Go to the Stock Movements page for a full audit trail of receipts, sales, and adjustments.\n\n"
                        + "The RAG assistant answers policy questions about movement types and recording rules.";
                break;
        }
        return new RagAskResponse(answer, List.of(), true, intent.page);
    }

    /**
     * Build an Ollama-optimised prompt for policy questions.
     *
     * <p>
     * The prompt is intentionally concise because smaller Ollama models (e.g.
     * smollm)
     * perform better with short, direct instructions rather than lengthy system
     * preambles.
     */
    private String buildPrompt(String question, String context) {
        return "You are an inventory management assistant. "
                + "Answer using ONLY the context below from the inventory operations manual. "
                + "Do NOT invent product names, SKU codes, quantities, or values. "
                + "If the answer is not in the context, reply exactly: "
                + "I don't have that information in the inventory manual.\n\n"
                + "Context:\n" + context + "\n\n"
                + "Question: " + question + "\n\n"
                + "Answer:";
    }

    private boolean isLiveDataQuestion(String question) {
        return classifyLiveDataIntent(question) != null;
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
