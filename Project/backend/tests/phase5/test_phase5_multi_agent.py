"""Independent Phase 5 multi-agent workflow tests."""
import json
from pathlib import Path
from unittest.mock import MagicMock, patch

import pytest

from multi_agent.state import InventoryAnalysisState, initial_state


PRODUCT = {"id": 1, "sku": "SKU-GRO-0001", "name": "Basmati Rice 5kg", "supplier_id": 1,
           "reorder_point": 20, "reorder_quantity": 100,
           "stock_level": {"quantity_available": 12}}
FORECAST = {"avg_daily_demand": 4.0, "demand_trend": "stable", "days_of_stock_remaining": 3,
            "stockout_risk": "high", "forecast_notes": "Low."}
REORDER = {"reorder_required": True, "recommended_quantity": 100,
           "urgency": "within_3_days", "reason": "Stockout risk."}


def state_with(**values):
    return {**initial_state(1), "product_data": PRODUCT, "demand_forecast": FORECAST, **values}


def llm_response(content):
    response = MagicMock()
    response.content = content
    return response


def test_state_fields():
    assert set(InventoryAnalysisState.__annotations__) == {"product_id", "product_data", "demand_forecast", "reorder_recommendation", "supplier_quote", "audit_report", "analysis_status", "errors", "messages"}


def test_initial_defaults():
    result = initial_state(42)
    assert result["product_id"] == 42
    assert result["analysis_status"] == "analyzing"
    assert result["errors"] == []
    assert result["messages"] == []


def test_state_is_not_mutated():
    original = initial_state(1)
    with patch("multi_agent.agents._api_get", return_value=PRODUCT), patch("multi_agent.agents._llm.invoke", return_value=llm_response(json.dumps(FORECAST))):
        from multi_agent.agents import demand_forecaster
        result = demand_forecaster(original)
    assert original["messages"] == []
    assert result["messages"]


def test_fields_persist():
    result = state_with(reorder_recommendation=REORDER, analysis_status="reorder_required")
    assert result["product_data"]["sku"] == PRODUCT["sku"]
    assert result["demand_forecast"]["stockout_risk"] == "high"


def test_demand_forecaster_success():
    with patch("multi_agent.agents._api_get", return_value=PRODUCT), patch("multi_agent.agents._llm.invoke", return_value=llm_response(json.dumps(FORECAST))):
        from multi_agent.agents import demand_forecaster
        result = demand_forecaster(initial_state(1))
    assert result["product_data"]["sku"] == PRODUCT["sku"]
    assert result["demand_forecast"]["stockout_risk"] == "medium"


def test_demand_forecaster_uses_supplier_code_not_database_id():
    product = {"id": 1427, "sku": "SKU-ELC-0001", "name": "USB-C Hub",
               "quantityAvailable": 228, "reorderPoint": 5, "reorderQuantity": 20,
               "supplierId": 1341}
    with patch("multi_agent.agents._api_get", side_effect=[{"product": product}, {"supplierCode": "SUP-TECH-001"}]):
        from multi_agent.agents import demand_forecaster
        result = demand_forecaster(initial_state(1427))
    assert result["product_data"]["supplier_code"] == "SUP-TECH-001"
    assert "supplier_id" not in result["product_data"]


def test_demand_forecaster_failure():
    with patch("multi_agent.agents._api_get", side_effect=RuntimeError("down")), patch("multi_agent.agents._llm.invoke", side_effect=RuntimeError("offline")):
        from multi_agent.agents import demand_forecaster
        result = demand_forecaster(initial_state(999))
    assert result["errors"]


def test_demand_failure_still_uses_real_product_values():
    camel_product = {"id": 1426, "sku": "SKU-ELC-0001", "name": "USB-C Hub",
                     "quantityAvailable": 228, "reorderPoint": 20, "reorderQuantity": 50,
                     "supplierId": 1341}
    with patch("multi_agent.agents._api_get", return_value={"product": camel_product}), patch("multi_agent.agents._llm.invoke", side_effect=RuntimeError("offline")):
        from multi_agent.agents import demand_forecaster
        result = demand_forecaster(initial_state(1426))
    assert result["product_data"]["quantityAvailable"] == 228
    assert result["demand_forecast"]["stockout_risk"] == "low"
    assert result["demand_forecast"]["forecast_notes"] != "Insufficient data."


def test_forecast_required_fields():
    with patch("multi_agent.agents._api_get", return_value=PRODUCT), patch("multi_agent.agents._llm.invoke", return_value=llm_response(json.dumps(FORECAST))):
        from multi_agent.agents import demand_forecaster
        forecast = demand_forecaster(initial_state(1))["demand_forecast"]
    assert {"avg_daily_demand", "demand_trend", "days_of_stock_remaining", "stockout_risk", "forecast_notes"} <= forecast.keys()


def test_reorder_recommendation_generated():
    with patch("multi_agent.agents._llm.invoke", return_value=llm_response(json.dumps(REORDER))):
        from multi_agent.agents import reorder_agent
        result = reorder_agent(state_with())
    assert result["reorder_recommendation"]["reorder_required"] is True
    assert result["analysis_status"] == "reorder_required"


def test_no_reorder_scenario():
    recommendation = {"reorder_required": False, "recommended_quantity": 0, "urgency": "not_required", "reason": "Ample stock."}
    product = {"sku": "SKU-ELC-0001", "quantityAvailable": 60, "reorderPoint": 20, "reorderQuantity": 100}
    scenario = {**initial_state(1), "product_data": product,
                "demand_forecast": {**FORECAST, "stockout_risk": "none"}}
    with patch("multi_agent.agents._llm.invoke", return_value=llm_response(json.dumps(recommendation))):
        from multi_agent.agents import reorder_agent
        result = reorder_agent(scenario)
    assert result["reorder_recommendation"]["reorder_required"] is False


def test_supplier_quote_generation():
    quote = {"supplier_id": 1, "quoted_unit_cost": 280, "total_order_cost": 28000, "estimated_lead_time_days": 7, "quote_notes": "Standard."}
    with patch("multi_agent.agents._api_get", return_value=[{"sku": PRODUCT["sku"], "cost_price": 280}]), patch("multi_agent.agents._llm.invoke", return_value=llm_response(json.dumps(quote))):
        from multi_agent.agents import supplier_coordinator
        result = supplier_coordinator(state_with(reorder_recommendation=REORDER))
    assert result["supplier_quote"]["total_order_cost"] > 0


def test_supplier_api_failure_handling():
    with patch("multi_agent.agents._api_get", side_effect=RuntimeError("supplier down")), patch("multi_agent.agents._llm.invoke", return_value=llm_response("{}")):
        from multi_agent.agents import supplier_coordinator
        result = supplier_coordinator(state_with(reorder_recommendation=REORDER))
    assert any("Supplier fetch error" in error for error in result["errors"])


def test_supplier_quote_uses_catalog_values_without_placeholder_note():
    quote = {"supplier_id": None, "quoted_unit_cost": 999, "total_order_cost": 999,
             "estimated_lead_time_days": 7, "quote_notes": "text"}
    with patch("multi_agent.agents._api_get", return_value=[{"sku": PRODUCT["sku"], "cost_price": 280}]), patch("multi_agent.agents._llm.invoke", return_value=llm_response(json.dumps(quote))):
        from multi_agent.agents import supplier_coordinator
        result = supplier_coordinator(state_with(reorder_recommendation=REORDER))
    assert result["supplier_quote"]["quote_notes"] == ""
    assert result["supplier_quote"]["quoted_unit_cost"] == 280
    assert result["supplier_quote"]["total_order_cost"] == 28000


def test_inventory_audit_report_generation():
    with patch("multi_agent.agents._llm.invoke", return_value=llm_response("Stock is low. Risk is high. Reorder is recommended. Supplier pricing is available.")):
        from multi_agent.agents import inventory_auditor
        result = inventory_auditor(state_with(reorder_recommendation=REORDER))
    assert len(result["audit_report"]) > 50
    assert result["analysis_status"] == "complete"


def test_conditional_branch_success():
    from multi_agent.graph import should_skip_to_audit
    assert should_skip_to_audit(initial_state(1)) == "reorder_agent"


def test_conditional_branch_error_count():
    from multi_agent.graph import should_skip_to_audit
    assert should_skip_to_audit({**initial_state(1), "errors": ["a", "b", "c"]}) == "inventory_auditor"


def test_conditional_branch_error_status():
    from multi_agent.graph import should_skip_to_audit
    assert should_skip_to_audit({**initial_state(1), "analysis_status": "error"}) == "inventory_auditor"


def test_graph_has_all_nodes():
    from multi_agent.graph import build_inventory_graph
    graph = build_inventory_graph()
    assert {"demand_forecaster", "reorder_agent", "supplier_coordinator", "inventory_auditor"} <= set(graph.nodes)


def test_entry_point_is_demand_forecaster():
    from multi_agent.graph import build_inventory_graph
    assert "demand_forecaster" in build_inventory_graph().nodes


def test_analyze_product_entry_method():
    with patch("multi_agent.agents._api_get", return_value=PRODUCT), patch("multi_agent.agents._llm.invoke", side_effect=[llm_response(json.dumps(FORECAST)), llm_response(json.dumps(REORDER)), llm_response(json.dumps({"supplier_id": 1})), llm_response("Audit complete.")]):
        from multi_agent.graph import analyze_product
        result = analyze_product(1)
    assert result["product_id"] == 1


def test_graph_analysis_status_complete():
    with patch("multi_agent.agents._api_get", return_value=PRODUCT), patch("multi_agent.agents._llm.invoke", side_effect=[llm_response(json.dumps(FORECAST)), llm_response(json.dumps(REORDER)), llm_response(json.dumps({"supplier_id": 1})), llm_response("Audit complete.")]):
        from multi_agent.graph import analyze_product
        assert analyze_product(1)["analysis_status"] == "complete"


def test_error_collection():
    with patch("multi_agent.agents._api_get", side_effect=RuntimeError("product unavailable")):
        from multi_agent.agents import demand_forecaster
        assert demand_forecaster(initial_state(1))["errors"]


def test_messages_collection():
    with patch("multi_agent.agents._llm.invoke", return_value=llm_response(json.dumps(REORDER))):
        from multi_agent.agents import reorder_agent
        assert "Reorder Agent" in reorder_agent(state_with())["messages"][-1]


def test_ollama_response_parsing():
    from multi_agent.ollama_service import OllamaService
    assert OllamaService.extract_json('prefix {"value": 3} suffix')["value"] == 3


def test_invalid_json_handling():
    from multi_agent.ollama_service import OllamaService
    assert OllamaService.extract_json("not json") == {}


def test_empty_response_handling():
    from multi_agent.ollama_service import OllamaService
    assert OllamaService.extract_json("") == {}


def test_api_endpoint_success():
    from fastapi.testclient import TestClient
    with patch("multi_agent.api.analyze_product", return_value=initial_state(1)):
        from multi_agent.api import app
        response = TestClient(app).post("/api/v1/multi-agent/analyze/1")
    assert response.status_code == 200
    assert response.json()["product_id"] == 1


def test_api_endpoint_failure():
    from fastapi.testclient import TestClient
    with patch("multi_agent.api.analyze_product", side_effect=RuntimeError("offline")):
        from multi_agent.api import app
        assert TestClient(app).post("/api/v1/multi-agent/analyze/1").status_code == 502


def test_api_forwards_logged_in_user_authorization():
    from fastapi.testclient import TestClient
    with patch("multi_agent.api.analyze_product", return_value=initial_state(1)), \
         patch("multi_agent.api.set_request_authorization") as set_authorization, \
         patch("multi_agent.api.reset_request_authorization"):
        from multi_agent.api import app
        TestClient(app).post("/api/v1/multi-agent/analyze/1", headers={"Authorization": "Bearer user-token"})
    set_authorization.assert_called_once_with("Bearer user-token")


def test_frontend_analysis_page_render_contract():
    page = Path(__file__).parents[2] / ".." / "frontend" / "src" / "pages" / "InventoryAnalysisPage.jsx"
    source = page.resolve().read_text(encoding="utf-8")
    assert "Inventory Analysis" in source
    assert "analyzeProduct" in source


def test_frontend_api_integration_contract():
    service = Path(__file__).parents[2] / ".." / "frontend" / "src" / "services" / "multiAgentService.js"
    assert "multi-agent/analyze" in service.resolve().read_text(encoding="utf-8")


def test_frontend_error_handling_contract():
    page = Path(__file__).parents[2] / ".." / "frontend" / "src" / "pages" / "InventoryAnalysisPage.jsx"
    assert "setError" in page.resolve().read_text(encoding="utf-8")


def test_frontend_loading_state_contract():
    page = Path(__file__).parents[2] / ".." / "frontend" / "src" / "pages" / "InventoryAnalysisPage.jsx"
    source = page.resolve().read_text(encoding="utf-8")
    assert "LoadingSpinner" in source
    assert "Running workflow" in source


def test_forecast_uses_backend_values_without_placeholder_note():
    with patch("multi_agent.agents._api_get", return_value=PRODUCT), patch("multi_agent.agents._llm.invoke", return_value=llm_response('{"avg_daily_demand": 0}')):
        from multi_agent.agents import demand_forecaster
        result = demand_forecaster(initial_state(1))
    assert result["demand_forecast"]["demand_trend"] == "unknown"
    assert result["demand_forecast"]["forecast_notes"] == ""
    assert result["errors"] == []


def test_reorder_uses_backend_values_without_model_error():
    with patch("multi_agent.agents._llm.invoke", return_value=llm_response('{"reorder_required": false}')):
        from multi_agent.agents import reorder_agent
        result = reorder_agent(state_with())
    assert set(result["reorder_recommendation"]) == {"reorder_required", "recommended_quantity", "urgency", "reason"}
    assert result["errors"] == []


def test_raw_json_audit_uses_natural_language_fallback():
    raw_json = '{"product": {"id": 1425}, "forecast": {"stockout_risk": "unknown"}}'
    with patch("multi_agent.agents._llm.invoke", return_value=llm_response(raw_json)):
        from multi_agent.agents import inventory_auditor
        result = inventory_auditor(state_with())
    assert not result["audit_report"].lstrip().startswith("{")
    assert len(result["audit_report"].split(". ")) >= 3
    assert result["errors"] == []


def test_end_to_end_workflow():
    with patch("multi_agent.agents._api_get", return_value=PRODUCT), patch("multi_agent.agents._llm.invoke", side_effect=[llm_response(json.dumps(FORECAST)), llm_response(json.dumps(REORDER)), llm_response(json.dumps({"supplier_id": 1})), llm_response("Inventory audit complete.")]):
        from multi_agent.graph import analyze_product
        result = analyze_product(1)
    assert result["audit_report"]
    assert result["analysis_status"] == "complete"
