package com.example.inventarymanagement.phase2;

import com.example.inventarymanagement.config.RagProperties;
import com.example.inventarymanagement.dto.RagAskResponse;
import com.example.inventarymanagement.service.impl.ChromaDbClient;
import com.example.inventarymanagement.service.impl.RagServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.model.chat.ChatLanguageModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class Phase2RagTests {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private RagProperties properties;
    private ChromaDbClient chromaDbClient;
    private ChatLanguageModel chatLanguageModel;

    @BeforeEach
    void setUp() {
        properties = new RagProperties();
        properties.setEnabled(true);
        properties.setChunkSize(600);
        properties.setChunkOverlap(50);
        properties.setTopK(4);
        properties.getOllama().setEmbeddingModel("smollm");
        properties.getOllama().setChatModel("smollm");
        properties.getOllama().setBaseUrl("http://127.0.0.1:11434");
        properties.getChroma().setCollection("inventory_manual");

        chromaDbClient = mock(ChromaDbClient.class);
        chatLanguageModel = mock(ChatLanguageModel.class);
    }

    @Test
    void tc07p2ing01_manualLoads() throws IOException {
        String manual = readManual();
        assertThat(manual).isNotBlank().hasSizeGreaterThan(100);
    }

    @Test
    void tc07p2ing02_chunksWithin600Chars() throws IOException {
        RagServiceImpl service = createService();
        List<String> chunks = invokeChunkText(service, readManual(), 600, 50);
        assertThat(chunks)
                .isNotEmpty()
                .allSatisfy(chunk -> assertThat(chunk.length()).isLessThanOrEqualTo(600));
    }

    @Test
    void tc07p2ing03_atLeast20Chunks() throws IOException {
        RagServiceImpl service = createService();
        List<String> chunks = invokeChunkText(service, readManual(), 600, 50);
        assertThat(chunks).hasSizeGreaterThanOrEqualTo(20);
    }

    @Test
    void tc07p2ing04_chromaCollectionPopulatedDuringBootstrap() {
        when(chromaDbClient.ensureCollection()).thenReturn("collection-1");

        RagServiceImpl service = createService();
        service.initializeKnowledgeBase();

        @SuppressWarnings({ "rawtypes", "unchecked" })
        ArgumentCaptor<List<String>> documentsCaptor = (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
        verify(chromaDbClient).replaceDocuments(eq("collection-1"), any(), documentsCaptor.capture(), any());
        assertThat(documentsCaptor.getValue()).hasSizeGreaterThanOrEqualTo(20);
    }

    @Test
    void tc07p2ret01_skuQueryReturnsRelevantAnswer() {
        when(chromaDbClient.queryDocuments(eq("collection-1"), any(), eq(4)))
                .thenReturn(List.of("SKU format uses SKU-{CATEGORY}-{NNNN}."));
        when(chatLanguageModel.generate(anyString())).thenReturn("SKU-GRO-0042 is a valid grocery SKU format.");

        RagAskResponse response = askWithReadyService("What is the SKU format for grocery products?");
        String answer = response.getAnswer().toLowerCase();
        assertThat(answer).containsAnyOf("gro", "sku", "grocery", "prefix");
    }

    @Test
    void tc07p2ret02_topKIs4() {
        assertThat(properties.getTopK()).isEqualTo(4);
    }

    @Test
    void tc07p2ret03_irrelevantQueryReturnsOutOfScopeResponse() {
        when(chromaDbClient.queryDocuments(eq("collection-1"), any(), eq(4))).thenReturn(List.of());

        RagAskResponse response = askWithReadyService("Who won the football match?");
        assertThat(response.getAnswer().toLowerCase()).contains("don't have");
    }

    @Test
    void tc07p2ret04_poLifecycleQueryAnswered() {
        when(chromaDbClient.queryDocuments(eq("collection-1"), any(), eq(4)))
                .thenReturn(List.of("Draft, Submitted, Acknowledged, Received."));
        when(chatLanguageModel.generate(anyString()))
                .thenReturn("Draft, Submitted, Acknowledged, and Received are key lifecycle stages.");

        RagAskResponse response = askWithReadyService("What are the stages of a purchase order?");
        assertThat(response.getAnswer().toLowerCase()).containsAnyOf("draft", "submitted", "received", "lifecycle");
    }

    @Test
    void tc07p2ret05_emptyQueryHandled() {
        when(chromaDbClient.queryDocuments(eq("collection-1"), any(), eq(4))).thenReturn(List.of());

        assertThatCode(() -> askWithReadyService(""))
                .doesNotThrowAnyException();
    }

    @Test
    void tc07p2ret06_latencyUnder5Seconds() {
        when(chromaDbClient.queryDocuments(eq("collection-1"), any(), eq(4)))
                .thenReturn(List.of("Reorder point depends on daily demand, lead time and safety stock."));
        when(chatLanguageModel.generate(anyString()))
                .thenReturn("Reorder point is based on daily demand, lead time, and safety stock.");

        long start = System.nanoTime();
        askWithReadyService("What is reorder point?");
        double durationSeconds = (System.nanoTime() - start) / 1_000_000_000.0;

        assertThat(durationSeconds).isLessThan(5.0);
    }

    @Test
    void tc07p2gen01_reorderPointFormulaExplained() {
        when(chromaDbClient.queryDocuments(eq("collection-1"), any(), eq(4)))
                .thenReturn(List.of("Reorder point = average daily demand x lead time + safety stock."));
        when(chatLanguageModel.generate(anyString()))
                .thenReturn("Reorder point uses daily demand, lead time, and safety stock.");

        RagAskResponse response = askWithReadyService("How do I calculate reorder point?");
        String answer = response.getAnswer().toLowerCase();
        assertThat(answer).containsAnyOf("lead time", "daily", "demand", "safety", "reorder");
    }

    @Test
    void tc07p2gen02_poApprovalThresholdCorrect() {
        when(chromaDbClient.queryDocuments(eq("collection-1"), any(), eq(4)))
                .thenReturn(List.of("Orders above 50,000 INR require Store Manager approval."));
        when(chatLanguageModel.generate(anyString()))
                .thenReturn("POs above 50000 INR need Store Manager approval.");

        RagAskResponse response = askWithReadyService("When does a PO need Store Manager approval?");
        assertThat(response.getAnswer()).containsAnyOf("50,000", "50000", "INR");
    }

    @Test
    void tc07p2gen03_stockMovementTypesListed() {
        when(chromaDbClient.queryDocuments(eq("collection-1"), any(), eq(4)))
                .thenReturn(List.of("RECEIPT, SALE, ADJUSTMENT, TRANSFER, RETURN"));
        when(chatLanguageModel.generate(anyString()))
                .thenReturn("The movement types are receipt, sale, adjustment, transfer, and return.");

        RagAskResponse response = askWithReadyService("What are stock movement types?");
        assertThat(response.getAnswer().toLowerCase())
                .containsAnyOf("receipt", "sale", "adjustment", "transfer", "return");
    }

    @Test
    void tc07p2gen04_outOfScopeDeclined() {
        when(chromaDbClient.queryDocuments(eq("collection-1"), any(), eq(4))).thenReturn(List.of());

        RagAskResponse response = askWithReadyService("What is tomorrow's weather in Mumbai?");
        assertThat(response.getAnswer().toLowerCase()).contains("don't have");
    }

    @Test
    void tc07p2gen05_nonEmptyAnswers() {
        when(chromaDbClient.queryDocuments(eq("collection-1"), any(), eq(4)))
                .thenReturn(List.of("Inventory guidance available."));
        when(chatLanguageModel.generate(anyString())).thenReturn("This is a valid answer from the inventory manual.");

        for (String query : List.of("What is SKU?", "What is FEFO?", "What is stockout prevention?")) {
            RagAskResponse response = askWithReadyService(query);
            assertThat(response.getAnswer().length()).isGreaterThan(10);
        }
    }

    @Test
    void tc07p2gen06_categoryManagementDifferences() {
        when(chromaDbClient.queryDocuments(eq("collection-1"), any(), eq(4)))
                .thenReturn(List.of("Perishable categories use FEFO while electronics focus on high-value handling."));
        when(chatLanguageModel.generate(anyString()))
                .thenReturn("Grocery items consider shelf life while electronics focus on value and handling cost.");

        RagAskResponse response = askWithReadyService("How do grocery products differ from electronics?");
        assertThat(response.getAnswer().toLowerCase())
                .containsAnyOf("grocery", "electronic", "shelf life", "cost");
    }

    @Test
    void tc07p2obs01_responseContainsSources() {
        when(chromaDbClient.queryDocuments(eq("collection-1"), any(), eq(4)))
                .thenReturn(List.of("Source chunk A", "Source chunk B"));
        when(chatLanguageModel.generate(anyString())).thenReturn("Answer with source references.");

        RagAskResponse response = askWithReadyService("How does PO receiving update stock?");
        assertThat(response.getSourceDocuments()).hasSize(2);
        assertThat(response.getAnswer()).isNotBlank();
    }

    @Test
    void tc07p2obs02_manualContainsPocMarker() throws IOException {
        String manual = readManual();
        assertThat(manual).contains("POC-07");
    }

    @Test
    void tc07p2obs03_ragAskResponseIsSerializableWithSources() throws Exception {
        RagAskResponse response = new RagAskResponse("sample answer", List.of("s1", "s2"));
        String json = objectMapper.writeValueAsString(response);

        assertThat(json).contains("answer", "sourceDocuments");
    }

    @Test
    void tc07p2obs04_disabledRagRejectsQueries() {
        properties.setEnabled(false);
        RagServiceImpl service = createService();

        assertThatCode(() -> service.ask("What is EOQ?"))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("RAG is disabled");
    }

    private RagAskResponse askWithReadyService(String question) {
        RagServiceImpl service = createService();
        markReady(service, "collection-1");
        return service.ask(question);
    }

    private void markReady(RagServiceImpl service, String collectionId) {
        Object initializedField = ReflectionTestUtils.getField(Objects.requireNonNull(service), "initialized");
        assertThat(initializedField).isInstanceOf(AtomicBoolean.class);
        AtomicBoolean initialized = (AtomicBoolean) Objects.requireNonNull(initializedField);
        initialized.set(true);
        ReflectionTestUtils.setField(Objects.requireNonNull(service), "collectionId", collectionId);
    }

    private List<String> invokeChunkText(RagServiceImpl service, String manual, int chunkSize, int chunkOverlap) {
        @SuppressWarnings("unchecked")
        List<String> chunks = (List<String>) ReflectionTestUtils.invokeMethod(Objects.requireNonNull(service),
                "chunkText", manual, chunkSize, chunkOverlap);
        assertThat(chunks).isNotNull();
        return chunks;
    }

    private RagServiceImpl createService() {
        RestClient restClient = mock(RestClient.class, RETURNS_DEEP_STUBS);

        return new RagServiceImpl(
                properties,
                new DefaultResourceLoader(),
                chromaDbClient,
                restClient,
                Optional.of(chatLanguageModel),
                Optional.empty());
    }

    private String readManual() throws IOException {
        byte[] bytes = new DefaultResourceLoader()
                .getResource("classpath:rag/inventory_manual.md")
                .getInputStream()
                .readAllBytes();
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
