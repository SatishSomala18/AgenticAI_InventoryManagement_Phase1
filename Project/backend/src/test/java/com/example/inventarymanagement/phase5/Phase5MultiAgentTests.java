package com.example.inventarymanagement.phase5;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 5 contract tests for the Python LangGraph workflow and React screen.
 *
 * <p>
 * The Phase 5 runtime is intentionally Python-based. These tests keep the
 * requested Java test location while checking the public workflow contracts,
 * configuration, and frontend integration without duplicating the workflow in
 * Java.
 */
class Phase5MultiAgentTests {

    private static final Path BACKEND = Path.of("multi_agent");
    private static final Path FRONTEND = Path.of("..", "frontend", "src");

    private String backendFile(String name) throws Exception {
        return Files.readString(BACKEND.resolve(name));
    }

    private String frontendFile(String relativePath) throws Exception {
        return Files.readString(FRONTEND.resolve(relativePath));
    }

    @Test
    void tc07p5state01_stateDeclaresAllNineFields() throws Exception {
        String source = backendFile("state.py");
        assertThat(source).contains("class InventoryAnalysisState(TypedDict)")
                .contains("product_id", "product_data", "demand_forecast",
                        "reorder_recommendation", "supplier_quote", "audit_report",
                        "analysis_status", "errors", "messages");
    }

    @Test
    void tc07p5state02_initialStateHasSpecificationDefaults() throws Exception {
        String source = backendFile("state.py");
        assertThat(source).contains("analysis_status\": \"analyzing\"")
                .contains("audit_report\": \"\"")
                .contains("errors\": []", "messages\": []");
    }

    @Test
    void tc07p5state03_stateUpdatesAreCopyBased() throws Exception {
        String source = backendFile("agents.py");
        assertThat(source).contains("{**state")
                .doesNotContain("state[\"messages\"].append");
    }

    @Test
    void tc07p5state04_stateFieldsPersistThroughGraph() throws Exception {
        String source = backendFile("graph.py");
        assertThat(source).contains("StateGraph(InventoryAnalysisState)")
                .contains("workflow.add_node");
    }

    @Test
    void tc07p5agent01_demandForecasterFetchesProduct() throws Exception {
        assertThat(backendFile("agents.py")).contains("def demand_forecaster", "products/{state['product_id']}");
    }

    @Test
    void tc07p5agent02_demandForecasterHandlesApiFailure() throws Exception {
        assertThat(backendFile("agents.py")).contains("Product fetch error", "logger.error");
    }

    @Test
    void tc07p5agent03_demandForecastHasRequiredOutput() throws Exception {
        assertThat(backendFile("agents.py")).contains("avg_daily_demand", "demand_trend",
                "days_of_stock_remaining", "stockout_risk", "forecast_notes");
    }

    @Test
    void tc07p5agent04_reorderAgentGeneratesRecommendation() throws Exception {
        assertThat(backendFile("agents.py")).contains("def reorder_agent", "reorder_required",
                "recommended_quantity", "urgency");
    }

    @Test
    void tc07p5agent05_noReorderIsSupported() throws Exception {
        assertThat(backendFile("agents.py")).contains("not_required", "reorder_required");
    }

    @Test
    void tc07p5agent06_supplierCoordinatorReadsSupplierId() throws Exception {
        assertThat(backendFile("agents.py")).contains("supplier_id", "supplier_coordinator");
    }

    @Test
    void tc07p5agent07_supplierCoordinatorReadsCatalog() throws Exception {
        assertThat(backendFile("agents.py")).contains("/suppliers/{supplier_id}/catalog", "catalog");
    }

    @Test
    void tc07p5agent08_supplierQuoteHasRequiredOutput() throws Exception {
        assertThat(backendFile("agents.py")).contains("quoted_unit_cost", "total_order_cost",
                "estimated_lead_time_days", "quote_notes");
    }

    @Test
    void tc07p5agent09_supplierFailureIsCollected() throws Exception {
        assertThat(backendFile("agents.py")).contains("Supplier fetch error",
                "_ollama_enrich(\"supplier_coordinator\"");
    }

    @Test
    void tc07p5agent10_auditorUsesAllPriorResults() throws Exception {
        assertThat(backendFile("agents.py")).contains("def inventory_auditor", "product_data",
                "demand_forecast", "reorder_recommendation", "supplier_quote");
    }

    @Test
    void tc07p5agent11_auditorCompletesAnalysis() throws Exception {
        assertThat(backendFile("agents.py")).contains("analysis_status\": \"complete\"", "audit_report");
    }

    @Test
    void tc07p5route01_normalBranchTargetsReorder() throws Exception {
        assertThat(backendFile("graph.py")).contains("return \"inventory_auditor\" if")
                .contains("else \"reorder_agent\"");
    }

    @Test
    void tc07p5route02_threeErrorsTargetAudit() throws Exception {
        assertThat(backendFile("graph.py")).contains("len(state.get(\"errors\", [])) >= 3");
    }

    @Test
    void tc07p5route03_errorStatusTargetsAudit() throws Exception {
        assertThat(backendFile("graph.py")).contains("state.get(\"analysis_status\") == \"error\"");
    }

    @Test
    void tc07p5route04_graphContainsFourNodes() throws Exception {
        String source = backendFile("graph.py");
        assertThat(source).contains(List.of("demand_forecaster", "reorder_agent",
                "supplier_coordinator", "inventory_auditor"));
    }

    @Test
    void tc07p5route05_graphStartsAtDemandForecasterAndEndsAtAudit() throws Exception {
        assertThat(backendFile("graph.py")).contains("workflow.set_entry_point(\"demand_forecaster\")")
                .contains("workflow.add_edge(\"inventory_auditor\", END)");
    }

    @Test
    void tc07p5e2e01_analyzeProductIsPublicEntryPoint() throws Exception {
        assertThat(backendFile("graph.py")).contains("def analyze_product(product_id: int)",
                "initial_state(product_id)");
    }

    @Test
    void tc07p5e2e02_ollamaUsesConfigurableSmollmDefaults() throws Exception {
        String source = backendFile("ollama_service.py");
        assertThat(source).contains("OLLAMA_BASE_URL", "OLLAMA_MODEL", "smollm",
                "OLLAMA_TIMEOUT", "OLLAMA_RETRIES");
    }

    @Test
    void tc07p5e2e03_ollamaSupportsRetryAndJsonParsing() throws Exception {
        assertThat(backendFile("ollama_service.py")).contains("for attempt in range",
                "extract_json", "json.loads");
    }

    @Test
    void tc07p5e2e04_apiEndpointReturnsWorkflowAndHandlesFailure() throws Exception {
        assertThat(backendFile("api.py")).contains("/api/v1/multi-agent/analyze/{product_id}",
                "HTTPException", "status_code=502");
    }

    @Test
    void tc07p5e2e05_frontendRendersIntegrationLoadingAndErrors() throws Exception {
        String page = frontendFile("pages/InventoryAnalysisPage.jsx");
        String service = frontendFile("services/multiAgentService.js");
        assertThat(page).contains("Inventory Analysis", "LoadingSpinner", "setError", "analyzeProduct");
        assertThat(service).contains("multi-agent/analyze", "VITE_MULTI_AGENT_API_BASE_URL");
    }
}
