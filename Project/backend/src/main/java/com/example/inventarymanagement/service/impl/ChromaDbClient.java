package com.example.inventarymanagement.service.impl;

import com.example.inventarymanagement.config.RagProperties;
import com.example.inventarymanagement.exception.RagInitializationException;
import com.example.inventarymanagement.exception.RagQueryException;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.time.Duration;

@Component
public class ChromaDbClient {

    private static final Logger logger = LoggerFactory.getLogger(ChromaDbClient.class);
    private static final String TENANT = "default_tenant";
    private static final String DATABASE = "default_database";
    private static final int LIST_RETRIES = 6;

    private final RestClient chromaRestClient;
    private final RagProperties ragProperties;

    public ChromaDbClient(@Qualifier("chromaRestClient") RestClient chromaRestClient, RagProperties ragProperties) {
        this.chromaRestClient = chromaRestClient;
        this.ragProperties = ragProperties;
    }

    public String ensureCollection() {
        String existing = findCollectionIdByName(ragProperties.getChroma().getCollection());
        if (existing != null && !existing.isBlank()) {
            return existing;
        }

        Map<String, Object> payload = new HashMap<>();
        payload.put("name", ragProperties.getChroma().getCollection());
        payload.put("get_or_create", true);

        try {
            JsonNode created = chromaRestClient.post()
                    .uri("/api/v2/tenants/{tenant}/databases/{database}/collections", TENANT, DATABASE)
                    .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                    .body(payload)
                    .retrieve()
                    .body(JsonNode.class);

            String collectionId = readText(created, "id");
            if (collectionId == null || collectionId.isBlank()) {
                throw new RagInitializationException("ChromaDB did not return collection id.");
            }
            logger.info("Created ChromaDB collection {} with id {}", ragProperties.getChroma().getCollection(),
                    collectionId);
            return collectionId;
        } catch (Exception ex) {
            throw new RagInitializationException("Failed to create ChromaDB collection.", ex);
        }
    }

    public void replaceDocuments(String collectionId, List<String> ids, List<String> documents,
            List<List<Double>> embeddings) {
        List<Map<String, Object>> metadatas = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            metadatas.add(Map.of("chunkIndex", i));
        }

        Map<String, Object> payload = new HashMap<>();
        payload.put("ids", ids);
        payload.put("documents", documents);
        payload.put("embeddings", embeddings);
        payload.put("metadatas", metadatas);

        try {
            chromaRestClient.post()
                    .uri("/api/v2/tenants/{tenant}/databases/{database}/collections/{collectionId}/upsert", TENANT,
                            DATABASE, collectionId)
                    .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            throw new RagInitializationException("Failed to persist embeddings to ChromaDB.", ex);
        }
    }

    public List<String> queryDocuments(String collectionId, List<Double> queryEmbedding, int limit) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("query_embeddings", List.of(queryEmbedding));
        payload.put("n_results", limit);

        try {
            JsonNode response = chromaRestClient.post()
                    .uri("/api/v2/tenants/{tenant}/databases/{database}/collections/{collectionId}/query", TENANT,
                            DATABASE, collectionId)
                    .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                    .body(payload)
                    .retrieve()
                    .body(JsonNode.class);

            JsonNode documentsNode = response == null ? null : response.path("documents");
            if (documentsNode == null || !documentsNode.isArray() || documentsNode.isEmpty()) {
                return List.of();
            }

            JsonNode firstQueryDocs = documentsNode.get(0);
            if (firstQueryDocs == null || !firstQueryDocs.isArray()) {
                return List.of();
            }

            List<String> docs = new ArrayList<>();
            for (JsonNode node : firstQueryDocs) {
                if (node.isTextual()) {
                    docs.add(node.asText());
                }
            }
            return docs;
        } catch (Exception ex) {
            throw new RagQueryException("Failed to query ChromaDB.", ex);
        }
    }

    private String findCollectionIdByName(String collectionName) {
        for (int attempt = 1; attempt <= LIST_RETRIES; attempt++) {
            try {
                JsonNode response = chromaRestClient.get()
                        .uri("/api/v2/tenants/{tenant}/databases/{database}/collections", TENANT, DATABASE)
                        .retrieve()
                        .body(JsonNode.class);

                JsonNode collections = response;
                if (collections == null || !collections.isArray()) {
                    return null;
                }

                for (JsonNode collectionNode : collections) {
                    String name = readText(collectionNode, "name");
                    if (collectionName.equals(name)) {
                        return readText(collectionNode, "id");
                    }
                }
                return null;
            } catch (ResourceAccessException ex) {
                if (attempt == LIST_RETRIES) {
                    throw new RagInitializationException("Failed to list ChromaDB collections.", ex);
                }
                logger.warn("ChromaDB not reachable yet (attempt {}/{}). Retrying...", attempt, LIST_RETRIES);
                sleep(Duration.ofSeconds(1));
            } catch (Exception ex) {
                throw new RagInitializationException("Failed to list ChromaDB collections.", ex);
            }
        }
        return null;
    }

    private void sleep(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException interruptedException) {
            Thread.currentThread().interrupt();
        }
    }

    private String readText(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.isNull() || !value.isTextual()) {
            return null;
        }
        return value.asText();
    }
}
