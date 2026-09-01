"""LangGraph orchestration for the Phase 5 inventory workflow."""
from __future__ import annotations

import structlog
from langgraph.graph import END, StateGraph
from langsmith import traceable

from .agents import demand_forecaster, inventory_auditor, reorder_agent, supplier_coordinator
from .state import InventoryAnalysisState, initial_state

logger = structlog.get_logger()


def should_skip_to_audit(state: InventoryAnalysisState) -> str:
    return "inventory_auditor" if len(state.get("errors", [])) >= 3 or state.get("analysis_status") == "error" else "reorder_agent"


def build_inventory_graph():
    workflow = StateGraph(InventoryAnalysisState)
    workflow.add_node("demand_forecaster", demand_forecaster)
    workflow.add_node("reorder_agent", reorder_agent)
    workflow.add_node("supplier_coordinator", supplier_coordinator)
    workflow.add_node("inventory_auditor", inventory_auditor)
    workflow.set_entry_point("demand_forecaster")
    workflow.add_conditional_edges("demand_forecaster", should_skip_to_audit, {"reorder_agent": "reorder_agent", "inventory_auditor": "inventory_auditor"})
    workflow.add_edge("reorder_agent", "supplier_coordinator")
    workflow.add_edge("supplier_coordinator", "inventory_auditor")
    workflow.add_edge("inventory_auditor", END)
    return workflow.compile()


@traceable(project_name="AI-Readiness-POC-07-P5")
def analyze_product(product_id: int) -> InventoryAnalysisState:
    logger.info("analysis_started", product_id=product_id)
    result = build_inventory_graph().invoke(initial_state(product_id))
    logger.info("graph_complete", product_id=product_id, status=result.get("analysis_status"), errors=len(result.get("errors", [])))
    return result
