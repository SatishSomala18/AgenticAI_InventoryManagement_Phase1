"""Shared state for the Phase 5 inventory analysis graph."""
from typing import Any, Dict, List, TypedDict


class InventoryAnalysisState(TypedDict):
    product_id: int
    product_data: Dict[str, Any]
    demand_forecast: Dict[str, Any]
    reorder_recommendation: Dict[str, Any]
    supplier_quote: Dict[str, Any]
    audit_report: str
    analysis_status: str
    errors: List[str]
    messages: List[str]


def initial_state(product_id: int) -> InventoryAnalysisState:
    """Create an isolated state object for one product analysis."""
    return {
        "product_id": product_id,
        "product_data": {},
        "demand_forecast": {},
        "reorder_recommendation": {},
        "supplier_quote": {},
        "audit_report": "",
        "analysis_status": "analyzing",
        "errors": [],
        "messages": [],
    }
