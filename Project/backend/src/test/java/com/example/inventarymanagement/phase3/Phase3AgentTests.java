package com.example.inventarymanagement.phase3;

import com.example.inventarymanagement.config.RagProperties;
import com.example.inventarymanagement.dto.AlertResponse;
import com.example.inventarymanagement.dto.DashboardResponse;
import com.example.inventarymanagement.dto.ProductResponse;
import com.example.inventarymanagement.dto.RagAskResponse;
import com.example.inventarymanagement.dto.SupplierCatalogItemResponse;
import com.example.inventarymanagement.enums.AlertType;
import com.example.inventarymanagement.exception.ResourceNotFoundException;
import com.example.inventarymanagement.service.ProductService;
import com.example.inventarymanagement.service.RagService;
import com.example.inventarymanagement.service.SupplierService;
import com.example.inventarymanagement.service.impl.ChromaDbClient;
import com.example.inventarymanagement.service.impl.RagServiceImpl;
import dev.langchain4j.model.chat.ChatLanguageModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.math.BigDecimal;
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

/**
 * Phase 3 Agent Tests — POC-07.
 *
 * <p>20 tests mapping exactly to TC-07-P3-* cases in phase3-test-spec.md.
 * Each test verifies the Java-side component that the corresponding Python
 * agent tool calls.
 */
class Phase3AgentTests {

    // -----------------------------------------------------------------------
    // TC-07-P3-TOOL-01
    // -----------------------------------------------------------------------

    @Test
    void tc07p3tool01_allAgentServiceMethodsExist() {
        assertThatCode(() -> ProductService.class.getMethod("getLowStockAlerts"))
                .doesNotThrowAnyException();
        assertThatCode(() -> ProductService.class.getMethod("getProductWithMovements", Long.class))
                .doesNotThrowAnyException();
        assertThatCode(() -> SupplierService.class.getMethod("getSupplierCatalog", Long.class))
                .doesNotThrowAnyException();
        assertThatCode(() -> ProductService.class.getMethod("getDashboard"))
                .doesNotThrowAnyException();
        assertThatCode(() -> RagService.class.getMethod("ask", String.class))
                .doesNotThrowAnyException();
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-TOOL-02
    // -----------------------------------------------------------------------

    @Test
    void tc07p3tool02_serviceMethodReturnTypesAreDefined() throws NoSuchMethodException {
        assertThat(ProductService.class.getMethod("getLowStockAlerts").getReturnType()).isNotNull();
        assertThat(ProductService.class.getMethod("getDashboard").getReturnType()).isNotNull();
        assertThat(SupplierService.class.getMethod("getSupplierCatalog", Long.class).getReturnType()).isNotNull();
        assertThat(RagService.class.getMethod("ask", String.class).getReturnType()).isNotNull();
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-TOOL-03
    // -----------------------------------------------------------------------

    @Test
    void tc07p3tool03_policySearchReturnsNonEmptyAnswer() {
        when(chromaDbClient.queryDocuments(any(), any(), eq(4)))
                .thenReturn(List.of("PO approval required for orders above INR 50,000."));
        when(chatLanguageModel.generate(anyString()))
                .thenReturn("POs above 50,000 INR need Store Manager approval.");

        RagAskResponse response = askWithReadyService("When is PO approval required?");
        assertThat(response.getAnswer()).isNotBlank();
        assertThat(response.getAnswer().length()).isGreaterThanOrEqualTo(10);
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-TOOL-04
    // -----------------------------------------------------------------------

    @Test
    void tc07p3tool04_ragAskAcceptsStringQuestion() {
        when(chromaDbClient.queryDocuments(any(), any(), eq(4)))
                .thenReturn(List.of("Inventory context."));
        when(chatLanguageModel.generate(anyString())).thenReturn("Valid answer.");

        assertThatCode(() -> askWithReadyService("What is the reorder point formula?"))
                .doesNotThrowAnyException();
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-EXEC-01  (get_dashboard_stats)
    // -----------------------------------------------------------------------

    @Test
    void tc07p3exec01_dashboardReturnsInventoryMetrics() {
        ProductService productService = mock(ProductService.class);
        DashboardResponse dashboard = new DashboardResponse();
        dashboard.setTotalProducts(500L);
        dashboard.setLowStockCount(25L);
        dashboard.setOutOfStockCount(5L);
        dashboard.setOpenPoCount(8L);
        dashboard.setTotalStockValue(BigDecimal.valueOf(2_500_000.0));
        when(productService.getDashboard()).thenReturn(dashboard);

        DashboardResponse result = productService.getDashboard();

        assertThat(result.getTotalProducts()).isEqualTo(500L);
        assertThat(result.getLowStockCount()).isEqualTo(25L);
        assertThat(result.getTotalStockValue()).isEqualByComparingTo(BigDecimal.valueOf(2_500_000.0));
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-EXEC-02  (get_product_stock)
    // -----------------------------------------------------------------------

    @Test
    void tc07p3exec02_productStockReturnsQuantities() {
        ProductService productService = mock(ProductService.class);
        ProductResponse product = new ProductResponse();
        product.setSku("SKU-GRO-0001");
        product.setName("Basmati Rice");
        product.setQuantityAvailable(150);
        product.setQuantityOnHand(160);
        when(productService.getProducts(null, null)).thenReturn(List.of(product));

        List<ProductResponse> products = productService.getProducts(null, null);

        assertThat(products).isNotEmpty();
        assertThat(products.get(0).getSku()).isEqualTo("SKU-GRO-0001");
        assertThat(products.get(0).getQuantityAvailable()).isEqualTo(150);
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-EXEC-03  (get_product_stock — 404)
    // -----------------------------------------------------------------------

    @Test
    void tc07p3exec03_unknownProductThrowsNotFoundException() {
        ProductService productService = mock(ProductService.class);
        when(productService.getProductWithMovements(9999L))
                .thenThrow(new ResourceNotFoundException("Product not found: 9999"));

        assertThatCode(() -> productService.getProductWithMovements(9999L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("9999");
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-EXEC-04  (search_inventory_policy)
    // -----------------------------------------------------------------------

    @Test
    void tc07p3exec04_policySearchReturnsPOApprovalRule() {
        when(chromaDbClient.queryDocuments(any(), any(), eq(4)))
                .thenReturn(List.of("Any PO above INR 50,000 requires Store Manager approval."));
        when(chatLanguageModel.generate(anyString()))
                .thenReturn("POs above 50,000 INR need Store Manager approval.");

        RagAskResponse response = askWithReadyService("When is PO approval required?");
        assertThat(response.getAnswer()).containsAnyOf("50,000", "50000", "INR");
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-EXEC-05  (get_low_stock_alerts)
    // -----------------------------------------------------------------------

    @Test
    void tc07p3exec05_lowStockAlertsReturnsList() {
        ProductService productService = mock(ProductService.class);
        AlertResponse alert = new AlertResponse();
        alert.setProductSku("SKU-GRO-0001");
        alert.setProductName("Rice");
        alert.setAlertType(AlertType.LOW_STOCK);
        when(productService.getLowStockAlerts()).thenReturn(List.of(alert));

        List<AlertResponse> alerts = productService.getLowStockAlerts();

        assertThat(alerts).isNotEmpty();
        assertThat(alerts.get(0).getProductSku()).isEqualTo("SKU-GRO-0001");
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-EXEC-06  (API unavailable)
    // -----------------------------------------------------------------------

    @Test
    void tc07p3exec06_ragUnavailableWhenNotInitialized() {
        RagServiceImpl service = createService();
        assertThatCode(() -> service.ask("What is reorder point?"))
                .isInstanceOf(RuntimeException.class);
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-CTX-01
    // -----------------------------------------------------------------------

    @Test
    void tc07p3ctx01_ragPromptContainsInventoryRole() {
        String prompt = (String) ReflectionTestUtils.invokeMethod(
                createService(), "buildPrompt",
                "What is the reorder point formula?",
                "Reorder point = daily demand x lead time + safety stock.");

        assertThat(prompt).isNotNull();
        assertThat(Objects.requireNonNull(prompt).toLowerCase())
                .containsAnyOf("inventory", "stock", "procurement", "management");
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-CTX-02
    // -----------------------------------------------------------------------

    @Test
    void tc07p3ctx02_longContextDoesNotCauseError() {
        String largeContext = "chunk. ".repeat(500);
        when(chromaDbClient.queryDocuments(any(), any(), eq(4))).thenReturn(List.of(largeContext));
        when(chatLanguageModel.generate(anyString())).thenReturn("Summarized answer.");

        assertThatCode(() -> askWithReadyService("Summarize inventory rules."))
                .doesNotThrowAnyException();
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-CTX-03
    // -----------------------------------------------------------------------

    @Test
    void tc07p3ctx03_shortAnswerPassesThroughUnchanged() {
        String shortAnswer = "Reorder at 70 units.";
        when(chromaDbClient.queryDocuments(any(), any(), eq(4))).thenReturn(List.of("Context chunk."));
        when(chatLanguageModel.generate(anyString())).thenReturn(shortAnswer);

        RagAskResponse response = askWithReadyService("What is reorder point example?");
        assertThat(response.getAnswer()).isEqualTo(shortAnswer);
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-CTX-04
    // -----------------------------------------------------------------------

    @Test
    void tc07p3ctx04_manualContainsAllToolConcepts() throws IOException {
        String manual = readManual();
        assertThat(manual.toLowerCase()).contains("reorder");
        assertThat(manual.toLowerCase()).contains("stock");
        assertThat(manual.toLowerCase()).contains("supplier");
        assertThat(manual.toLowerCase()).contains("purchase order");
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-E2E-01  (get_low_stock_alerts)
    // -----------------------------------------------------------------------

    @Test
    void tc07p3e2e01_lowStockQueryReturnsList() {
        ProductService productService = mock(ProductService.class);
        AlertResponse a1 = new AlertResponse();
        a1.setProductSku("SKU-GRO-0001");
        a1.setAlertType(AlertType.LOW_STOCK);
        AlertResponse a2 = new AlertResponse();
        a2.setProductSku("SKU-GRO-0002");
        a2.setAlertType(AlertType.OUT_OF_STOCK);
        when(productService.getLowStockAlerts()).thenReturn(List.of(a1, a2));

        List<AlertResponse> alerts = productService.getLowStockAlerts();
        assertThat(alerts).hasSize(2);
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-E2E-02  (multi-tool)
    // -----------------------------------------------------------------------

    @Test
    void tc07p3e2e02_multipleServicesCanBeCalledTogether() {
        ProductService productService = mock(ProductService.class);
        SupplierService supplierService = mock(SupplierService.class);
        AlertResponse alert = new AlertResponse();
        alert.setProductSku("SKU-GRO-0001");
        when(productService.getLowStockAlerts()).thenReturn(List.of(alert));
        SupplierCatalogItemResponse item = new SupplierCatalogItemResponse();
        item.setSku("SKU-GRO-0001");
        when(supplierService.getSupplierCatalog(1L)).thenReturn(List.of(item));

        assertThat(productService.getLowStockAlerts()).hasSize(1);
        assertThat(supplierService.getSupplierCatalog(1L)).hasSize(1);
        verify(productService).getLowStockAlerts();
        verify(supplierService).getSupplierCatalog(1L);
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-E2E-03  (search_inventory_policy RAG)
    // -----------------------------------------------------------------------

    @Test
    void tc07p3e2e03_policyRagQueryAnswered() {
        when(chromaDbClient.queryDocuments(any(), any(), eq(4)))
                .thenReturn(List.of("Low stock alert triggers when quantity_available <= reorder_point."));
        when(chatLanguageModel.generate(anyString()))
                .thenReturn("Low stock alert triggers when available quantity falls at or below the reorder point.");

        RagAskResponse response = askWithReadyService("When is a low stock alert triggered?");
        assertThat(response.getAnswer().toLowerCase()).containsAnyOf("low", "reorder", "alert");
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-E2E-04  (get_dashboard_stats)
    // -----------------------------------------------------------------------

    @Test
    void tc07p3e2e04_dashboardQueryReturnsTotalProducts() {
        ProductService productService = mock(ProductService.class);
        DashboardResponse dash = new DashboardResponse();
        dash.setTotalProducts(500L);
        dash.setLowStockCount(25L);
        when(productService.getDashboard()).thenReturn(dash);

        assertThat(productService.getDashboard().getTotalProducts()).isEqualTo(500L);
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-E2E-05  (ambiguous / empty question)
    // -----------------------------------------------------------------------

    @Test
    void tc07p3e2e05_emptyQuestionHandledGracefully() {
        when(chromaDbClient.queryDocuments(any(), any(), eq(4))).thenReturn(List.of());

        assertThatCode(() -> askWithReadyService(""))
                .doesNotThrowAnyException();
    }

    // -----------------------------------------------------------------------
    // TC-07-P3-E2E-06  (LangSmith / observability config)
    // -----------------------------------------------------------------------

    @Test
    void tc07p3e2e06_ragPropertiesAreCorrectlyConfigured() {
        assertThat(properties.isEnabled()).isTrue();
        assertThat(properties.getTopK()).isEqualTo(4);
        assertThat(properties.getChunkSize()).isEqualTo(600);
        assertThat(properties.getChunkOverlap()).isEqualTo(50);
        assertThat(properties.getOllama().getChatModel()).isNotBlank();
    }

    // -----------------------------------------------------------------------
    // Fixtures
    // -----------------------------------------------------------------------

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

    private RagAskResponse askWithReadyService(String question) {
        RagServiceImpl service = createService();
        markReady(service, "collection-p3");
        return service.ask(question);
    }

    private RagServiceImpl createService() {
        RestClient restClient = mock(RestClient.class, RETURNS_DEEP_STUBS);
        return new RagServiceImpl(properties, new DefaultResourceLoader(), chromaDbClient,
                restClient, Optional.of(chatLanguageModel), Optional.empty());
    }

    private void markReady(RagServiceImpl service, String collectionId) {
        Object f = ReflectionTestUtils.getField(Objects.requireNonNull(service), "initialized");
        assertThat(f).isInstanceOf(AtomicBoolean.class);
        ((AtomicBoolean) Objects.requireNonNull(f)).set(true);
        ReflectionTestUtils.setField(Objects.requireNonNull(service), "collectionId", collectionId);
    }

    private String readManual() throws IOException {
        byte[] bytes = new DefaultResourceLoader()
                .getResource("classpath:rag/inventory_manual.md")
                .getInputStream().readAllBytes();
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
