"""Phase 5 inventory analysis agents."""
from __future__ import annotations

import json
import os
from contextvars import ContextVar
from typing import Any

import requests
import structlog
from langsmith import traceable

from .ollama_service import OllamaService
from .state import InventoryAnalysisState

logger = structlog.get_logger()
BASE_URL = os.getenv("PHASE5_BASE_URL", os.getenv("MCP_BASE_URL", "http://localhost:8080/api/v1")).rstrip("/")
_llm = OllamaService()
_request_authorization: ContextVar[str | None] = ContextVar("phase5_request_authorization", default=None)
_ollama_enrichment_enabled = os.getenv("PHASE5_ENABLE_OLLAMA", "true").lower() == "true"


def set_request_authorization(value: str | None):
    """Set the current user's bearer token and return a reset handle."""
    return _request_authorization.set(value)


def reset_request_authorization(handle) -> None:
    _request_authorization.reset(handle)


def _response_text(response: Any) -> str:
    return response.content if hasattr(response, "content") else str(response)


def _ollama_enrich(agent: str, prompt: str) -> dict[str, Any]:
    """Run optional local-model enrichment without replacing verified inventory facts."""
    if not _ollama_enrichment_enabled:
        return {}
    try:
        response = OllamaService.extract_json(_response_text(_llm.invoke(prompt)))
        logger.info("ollama_enrichment_complete", agent=agent)
        return response
    except Exception as exc:
        logger.warning("ollama_enrichment_unavailable", agent=agent, error=str(exc))
        return {}


def _api_get(path: str) -> Any:
    authorization = _request_authorization.get()
    if authorization:
        headers = {"Authorization": authorization}
    else:
        from mcp_server.mcp_app import _auth_headers
        headers = _auth_headers()
    response = requests.get(f"{BASE_URL}{path}", headers=headers, timeout=10)
    response.raise_for_status()
    return response.json()


def _append(state: InventoryAnalysisState, message: str, error: str | list[str] | None = None) -> dict[str, Any]:
    errors = list(state.get("errors", []))
    if isinstance(error, list):
        errors.extend(error)
    elif error:
        errors.append(error)
    messages = list(state.get("messages", []))
    messages.append(message)
    return {"errors": errors, "messages": messages}


def _number(value: Any, default: float = 0) -> float:
    try:
        return float(value)
    except (TypeError, ValueError):
        return default


def _available_quantity(product: dict[str, Any]) -> float:
    stock = product.get("stock_level", {})
    return _number(product.get("quantityAvailable", product.get("quantity_available", stock.get("quantityAvailable", stock.get("quantity_available")))))


def _reorder_point(product: dict[str, Any]) -> float:
    return _number(product.get("reorderPoint", product.get("reorder_point")))


def _sales_per_day(product: dict[str, Any]) -> float:
    movements = product.get("recent_movements", [])
    sales = [movement for movement in movements if str(movement.get("movementType", movement.get("movement_type", ""))).upper() == "SALE"]
    if not sales:
        return 0
    dates = [str(movement.get("recordedAt", movement.get("recorded_at", "")))[:10] for movement in sales]
    dated_sales = [date for date in dates if date]
    days_observed = max(1, len(set(dated_sales)))
    return round(sum(abs(_number(movement.get("quantity"))) for movement in sales) / days_observed, 2)


def _forecast_fallback(product: dict[str, Any]) -> dict[str, Any]:
    available = _available_quantity(product)
    avg_daily_demand = _sales_per_day(product)
    days = round(available / avg_daily_demand, 1) if avg_daily_demand else 0
    reorder_point = _reorder_point(product)
    if available <= 0:
        risk = "high"
    elif available <= reorder_point:
        risk = "medium"
    else:
        risk = "low"
    return {"avg_daily_demand": avg_daily_demand, "demand_trend": "unknown",
            "days_of_stock_remaining": days, "stockout_risk": risk,
            "forecast_notes": ""}


def _reorder_fallback(product: dict[str, Any], forecast: dict[str, Any]) -> dict[str, Any]:
    available = _available_quantity(product)
    point = _reorder_point(product)
    quantity = max(0, int(_number(product.get("reorderQuantity", product.get("reorder_quantity")), 0)))
    required = available <= point or forecast.get("stockout_risk") == "high"
    urgency = "not_required"
    if required:
        urgency = "immediate" if forecast.get("stockout_risk") == "high" else "within_week"
    return {"reorder_required": required, "recommended_quantity": quantity if required else 0,
            "urgency": urgency,
            "reason": "Stock is at or below the reorder level." if required else "Current stock is above the reorder level."}


def _valid_forecast(value: dict[str, Any]) -> bool:
    trends = {"increasing", "stable", "decreasing", "unknown"}
    risks = {"high", "medium", "low", "none", "unknown"}
    return ({"avg_daily_demand", "demand_trend", "days_of_stock_remaining", "stockout_risk", "forecast_notes"} <= value.keys()
            and value.get("demand_trend") in trends and value.get("stockout_risk") in risks
            and isinstance(value.get("forecast_notes"), str)
            and isinstance(value.get("avg_daily_demand"), (int, float))
            and isinstance(value.get("days_of_stock_remaining"), (int, float)))


def _valid_reorder(value: dict[str, Any]) -> bool:
    return ({"reorder_required", "recommended_quantity", "urgency", "reason"} <= value.keys()
            and isinstance(value.get("reorder_required"), bool)
            and value.get("urgency") in {"immediate", "within_3_days", "within_week", "not_required"}
            and isinstance(value.get("reason"), str))


def _valid_quote(value: dict[str, Any]) -> bool:
    return ({"supplier_id", "quoted_unit_cost", "total_order_cost", "estimated_lead_time_days", "quote_notes"} <= value.keys()
            and isinstance(value.get("quote_notes"), str)
            and isinstance(value.get("quoted_unit_cost"), (int, float))
            and isinstance(value.get("total_order_cost"), (int, float)))


def _is_placeholder(value: Any) -> bool:
    return not isinstance(value, str) or not value.strip() or value.strip().lower() in {"text", "string", "unknown", "n/a", "none"}


def _fallback_audit(state: InventoryAnalysisState) -> str:
    product = state["product_data"]
    forecast = state["demand_forecast"]
    reorder = state["reorder_recommendation"]
    quote = state["supplier_quote"]
    name = product.get("name", product.get("sku", "The product"))
    available = _available_quantity(product)
    point = _reorder_point(product)
    supplier = quote.get("supplier_code") or product.get("supplier_code") or "not assigned"
    if reorder.get("reorder_required"):
        return (f"{name} has {int(available)} units available against a reorder level of {int(point)}. "
            f"A replenishment order of {reorder.get('recommended_quantity', 0)} units is recommended. "
            f"Supplier {supplier} can supply the order at {quote.get('quoted_unit_cost', 0)} per unit, with an estimated delivery time of {quote.get('estimated_lead_time_days', 0)} days. "
            f"The expected order value is {quote.get('total_order_cost', 0)}.")
    return (f"{name} has {int(available)} units available against a reorder level of {int(point)}. "
        f"Current stock is sufficient, so no replenishment order is needed. "
        f"The assigned supplier is {supplier}. "
        f"The next review should be performed when stock approaches the reorder level.")


@traceable(project_name="AI-Readiness-POC-07-P5")
def demand_forecaster(state: InventoryAnalysisState) -> InventoryAnalysisState:
    errors: list[str] = []
    product_data: dict[str, Any] = {}
    try:
        result = _api_get(f"/products/{state['product_id']}")
        product_data = result.get("product", result) if isinstance(result, dict) else {}
        if isinstance(result, dict) and isinstance(result.get("recentMovements"), list):
            product_data = {**product_data, "recent_movements": result["recentMovements"]}
        supplier_id = product_data.get("supplierId", product_data.get("supplier_id"))
        if supplier_id:
            supplier = _api_get(f"/suppliers/{supplier_id}")
            if isinstance(supplier, dict):
                product_data = {**product_data, "supplier_code": supplier.get("supplierCode", supplier.get("supplier_code"))}
    except Exception as exc:
        errors.append(f"Product fetch error: {exc}")
        logger.error("agent_error", agent="demand_forecaster", error=str(exc))

    fallback = {"avg_daily_demand": 0, "demand_trend": "unknown", "days_of_stock_remaining": 0,
                "stockout_risk": "unknown", "forecast_notes": "Insufficient data."}
    forecast = _forecast_fallback(product_data) if product_data else fallback
    if product_data:
        prompt = """You are the Demand Forecaster. Return ONLY one valid JSON object, with every field present. Do not repeat the input. Schema: {\"avg_daily_demand\":0,\"demand_trend\":\"increasing|stable|decreasing|unknown\",\"days_of_stock_remaining\":0,\"stockout_risk\":\"high|medium|low|none\",\"forecast_notes\":\"text\"}. Product: """ + json.dumps(product_data)
        model_forecast = _ollama_enrich("demand_forecaster", prompt)
        if _valid_forecast(model_forecast):
            forecast["demand_trend"] = model_forecast["demand_trend"]
    updates = _append(state, f"Demand Forecaster: risk={forecast.get('stockout_risk')}, trend={forecast.get('demand_trend')}", errors)
    logger.info("agent_complete", agent="demand_forecaster", product_id=state["product_id"])
    return {**state, "product_data": product_data, "demand_forecast": forecast, **updates}


@traceable(project_name="AI-Readiness-POC-07-P5")
def reorder_agent(state: InventoryAnalysisState) -> InventoryAnalysisState:
    error = None
    recommendation = {}
    fallback = _reorder_fallback(state["product_data"], state["demand_forecast"])
    recommendation = fallback
    _ollama_enrich("reorder_agent", "Review this reorder decision and return JSON only: " + json.dumps({"product": state["product_data"], "reorder": recommendation}))
    status = "reorder_required" if recommendation.get("reorder_required") else state["analysis_status"]
    updates = _append(state, f"Reorder Agent: required={recommendation.get('reorder_required')}, urgency={recommendation.get('urgency')}", error)
    logger.info("agent_complete", agent="reorder_agent", product_id=state["product_id"])
    return {**state, "reorder_recommendation": recommendation, "analysis_status": status, **updates}


@traceable(project_name="AI-Readiness-POC-07-P5")
def supplier_coordinator(state: InventoryAnalysisState) -> InventoryAnalysisState:
    supplier_id = state["product_data"].get("supplier_id", state["product_data"].get("supplierId"))
    catalog = []
    supplier_data = {}
    error = None
    if supplier_id:
        try:
            result = _api_get(f"/suppliers/{supplier_id}/catalog")
            catalog = result if isinstance(result, list) else result.get("content", [])
            details = _api_get(f"/suppliers/{supplier_id}")
            supplier_data = details if isinstance(details, dict) else {}
        except Exception as exc:
            error = f"Supplier fetch error: {exc}"
            logger.error("agent_error", agent="supplier_coordinator", error=str(exc))
    product_sku = state["product_data"].get("sku")
    matching_catalog = next((item for item in catalog if item.get("sku") == product_sku), None)
    unit_cost = _number((matching_catalog or {}).get("unitCost", (matching_catalog or {}).get("unit_cost", (matching_catalog or {}).get("cost_price", state["product_data"].get("costPrice", state["product_data"].get("cost_price", 0))))))
    quantity = max(0, int(_number(state["reorder_recommendation"].get("recommended_quantity"))))
    prompt = "Return ONLY one valid JSON object with every field present. Do not repeat the input. Schema: {\"supplier_id\":null,\"quoted_unit_cost\":0,\"total_order_cost\":0,\"estimated_lead_time_days\":7,\"quote_notes\":\"text\"}. Data: " + json.dumps({"product": state["product_data"], "reorder": state["reorder_recommendation"], "catalog": catalog[:5]})
    lead_time = int(_number(supplier_data.get("leadTimeDays", supplier_data.get("lead_time_days")), 7))
    supplier_code = supplier_data.get("supplierCode", supplier_data.get("supplier_code", state["product_data"].get("supplier_code")))
    fallback = {"supplier_id": supplier_id, "supplier_code": supplier_code, "quoted_unit_cost": unit_cost,
                "total_order_cost": round(unit_cost * quantity, 2),
                "estimated_lead_time_days": lead_time,
                "quote_notes": ""}
    quote = fallback
    _ollama_enrich("supplier_coordinator", "Review this supplier quote and return JSON only: " + json.dumps(quote))
    updates = _append(state, f"Supplier Coordinator: supplier={quote.get('supplier_id')}, cost={quote.get('total_order_cost', 0)}", error)
    logger.info("agent_complete", agent="supplier_coordinator", product_id=state["product_id"])
    return {**state, "supplier_quote": quote, **updates}


@traceable(project_name="AI-Readiness-POC-07-P5")
def inventory_auditor(state: InventoryAnalysisState) -> InventoryAnalysisState:
    # The final report is deterministic so every displayed fact comes from verified state.
    report = _fallback_audit(state)
    _ollama_enrich("inventory_auditor", "Review this inventory audit for clarity and return JSON only: " + json.dumps({"audit": report}))
    error = None
    updates = _append(state, f"Inventory Auditor: report generated ({len(report)} chars)", error)
    logger.info("agent_complete", agent="inventory_auditor", product_id=state["product_id"])
    return {**state, "audit_report": report, "analysis_status": "complete", **updates}
