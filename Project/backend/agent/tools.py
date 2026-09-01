"""LangChain tool definitions for the inventory management agent — POC-07 Phase 3."""
from __future__ import annotations

import logging

import requests
import structlog
from langchain.tools import tool
from opentelemetry import trace

LOGGER = structlog.get_logger()
_fallback_logger = logging.getLogger(__name__)

tracer = trace.get_tracer("poc-07-agent")

BASE_URL = "http://localhost:8080/api/v1"
POC_ID = "POC-07"
_PHASE = "P3"
_MAX_ITEMS = 20

# Field-name aliases: Java API returns camelCase; mocks may use snake_case
_SKU_FIELDS = ("sku", "productSku")
_NAME_FIELDS = ("name", "productName")
_COST_FIELDS = ("cost_price", "unitCost", "costPrice")
_UOM_FIELDS = ("unit_of_measure", "unitOfMeasure")
_QTY_AVAILABLE_FIELDS = ("quantity_available", "quantityAvailable")
_REORDER_POINT_FIELDS = ("reorder_point", "reorderPoint")


def _coalesce(obj: dict, *keys: str, default: object = None) -> object:
    """Return the first non-None value found for any of the given keys."""
    for key in keys:
        val = obj.get(key)
        if val is not None:
            return val
    return default


def _api_get(path: str, params: dict | None = None) -> dict | list:
    """Make a GET request to the inventory API.

    Returns the parsed JSON on success, or a dict with an 'error' key on
    any failure so callers always receive a consistent type.
    """
    try:
        response = requests.get(
            f"{BASE_URL}{path}",
            params=params or {},
            timeout=10,
        )
        response.raise_for_status()
        return response.json()
    except requests.exceptions.ConnectionError:
        return {"error": "API unavailable"}
    except requests.exceptions.HTTPError as exc:
        if exc.response is not None and exc.response.status_code == 404:
            return {"error": "not_found"}
        return {"error": str(exc)}
    except Exception as exc:  # noqa: BLE001
        return {"error": str(exc)}


@tool("get_low_stock_alerts")
def get_low_stock_alerts(query: str = "") -> str:
    """Use when asked about low stock products, out-of-stock items, products needing reorder,
    or inventory alerts. Returns all products with quantity_available at or below their reorder
    point, including out-of-stock items. Essential for procurement prioritization."""
    with tracer.start_as_current_span("tool.get_low_stock_alerts") as span:
        span.set_attribute("poc_id", POC_ID)
        data = _api_get("/stock/low-alerts")
        if isinstance(data, dict) and "error" in data:
            _fallback_logger.warning("get_low_stock_alerts error: %s", data["error"])
            return f"Error: {data['error']}"
        if not data:
            return "No low stock alerts. All products are above reorder points."

        lines = []
        for p in data[:_MAX_ITEMS]:
            sku = _coalesce(p, *_SKU_FIELDS, default="UNKNOWN")
            name = _coalesce(p, *_NAME_FIELDS, default="Unknown Product")
            qty = _coalesce(p, *_QTY_AVAILABLE_FIELDS, default="?")
            reorder = _coalesce(p, *_REORDER_POINT_FIELDS, default="?")
            lines.append(f"- {sku}: {name} — {qty} available (reorder at {reorder})")

        LOGGER.info("tool_called", poc_id=POC_ID, phase=_PHASE, tool="get_low_stock_alerts",
                    alert_count=len(data))
        return f"{len(data)} products need reorder:\n" + "\n".join(lines)


@tool("get_product_stock")
def get_product_stock(product_id: str) -> str:
    """Use when asked about a specific product's stock level, quantity on hand,
    availability, or recent movements. Returns product details with current stock
    quantities and reorder configuration."""
    with tracer.start_as_current_span("tool.get_product_stock") as span:
        span.set_attribute("poc_id", POC_ID)
        span.set_attribute("product_id", product_id)
        data = _api_get(f"/products/{product_id}")
        if isinstance(data, dict) and "error" in data:
            err = data.get("error", "")
            _fallback_logger.warning("get_product_stock error product_id=%s: %s", product_id, err)
            if "not_found" in str(err):
                return f"Product {product_id} not found."
            return f"Error: {err}"

        stock = {}
        if isinstance(data, dict):
            stock = data.get("stock_level", data.get("stockLevel", {})) or {}

        sku = _coalesce(data, *_SKU_FIELDS, default="UNKNOWN")
        name = _coalesce(data, *_NAME_FIELDS, default="Unknown Product")
        on_hand = stock.get("quantity_on_hand", stock.get("quantityOnHand", 0))
        available = stock.get("quantity_available", stock.get("quantityAvailable", 0))
        reserved = stock.get("quantity_reserved", stock.get("quantityReserved", 0))
        reorder_pt = _coalesce(data, *_REORDER_POINT_FIELDS, default="N/A")
        reorder_qty = data.get("reorder_quantity", data.get("reorderQuantity", "N/A"))

        LOGGER.info("tool_called", poc_id=POC_ID, phase=_PHASE, tool="get_product_stock",
                    product_id=product_id, available=available)
        return (
            f"Product: {sku} — {name}\n"
            f"  On hand: {on_hand}, "
            f"Available: {available}, "
            f"Reserved: {reserved}\n"
            f"  Reorder point: {reorder_pt}, "
            f"Reorder qty: {reorder_qty}"
        )


@tool("get_supplier_catalog")
def get_supplier_catalog(supplier_id: str) -> str:
    """Use when asked about what products a supplier carries, supplier pricing, or
    which products to include in a purchase order for a specific supplier. Returns
    the supplier's catalog with product names, SKUs, and cost prices."""
    with tracer.start_as_current_span("tool.get_supplier_catalog") as span:
        span.set_attribute("poc_id", POC_ID)
        span.set_attribute("supplier_id", supplier_id)
        data = _api_get(f"/suppliers/{supplier_id}/catalog")
        if isinstance(data, dict) and "error" in data:
            _fallback_logger.warning("get_supplier_catalog error supplier_id=%s: %s",
                                     supplier_id, data["error"])
            return f"Supplier {supplier_id} catalog unavailable."
        if not data:
            return f"Supplier {supplier_id} has no products in catalog."

        lines = []
        for p in data[:_MAX_ITEMS]:
            sku = _coalesce(p, *_SKU_FIELDS, default="UNKNOWN")
            name = _coalesce(p, *_NAME_FIELDS, default="Unknown")
            cost = _coalesce(p, *_COST_FIELDS, default=0.0)
            uom = _coalesce(p, *_UOM_FIELDS, default="unit")
            try:
                cost_str = f"\u20b9{float(cost):.2f}"
            except (TypeError, ValueError):
                cost_str = str(cost)
            lines.append(f"- {sku}: {name} — {cost_str}/{uom}")

        LOGGER.info("tool_called", poc_id=POC_ID, phase=_PHASE, tool="get_supplier_catalog",
                    supplier_id=supplier_id, item_count=len(data))
        return f"Supplier {supplier_id} catalog ({len(data)} products):\n" + "\n".join(lines)


@tool("get_dashboard_stats")
def get_dashboard_stats(query: str = "") -> str:
    """Use when asked for an overall inventory summary, total product count, how many
    items are low stock or out of stock, open purchase orders, or total inventory value.
    Returns the inventory management dashboard metrics."""
    with tracer.start_as_current_span("tool.get_dashboard_stats") as span:
        span.set_attribute("poc_id", POC_ID)
        data = _api_get("/dashboard")
        if isinstance(data, dict) and "error" in data:
            _fallback_logger.warning("get_dashboard_stats error: %s", data["error"])
            return f"Dashboard unavailable: {data['error']}"

        total = data.get("total_products", data.get("totalProducts", 0))
        low = data.get("low_stock_count", data.get("lowStockCount", 0))
        oos = data.get("out_of_stock_count", data.get("outOfStockCount", 0))
        open_po = data.get("open_po_count", data.get("openPoCount", 0))
        value = data.get("total_stock_value", data.get("totalStockValue", 0))

        LOGGER.info("tool_called", poc_id=POC_ID, phase=_PHASE, tool="get_dashboard_stats",
                    total_products=total, low_stock=low)
        try:
            value_str = f"\u20b9{float(value):,.2f}"
        except (TypeError, ValueError):
            value_str = str(value)

        return (
            f"Inventory Dashboard:\n"
            f"  Total products: {total}\n"
            f"  Low stock: {low}\n"
            f"  Out of stock: {oos}\n"
            f"  Open POs: {open_po}\n"
            f"  Total stock value: {value_str}"
        )


@tool("search_inventory_policy")
def search_inventory_policy(question: str) -> str:
    """Use when asked about inventory management rules, reorder point calculation,
    PO process, stock movement types, supplier management policies, stock count
    procedures, or inventory best practices. Searches the operations manual."""
    with tracer.start_as_current_span("tool.search_inventory_policy") as span:
        span.set_attribute("poc_id", POC_ID)
        span.set_attribute("question_len", len(question))
        try:
            from rag.rag_chain import ask_question, build_rag_chain  # noqa: PLC0415

            chain = build_rag_chain()
            result = ask_question(question, chain)
            answer = result.get("answer", "No answer found.")
            LOGGER.info("tool_called", poc_id=POC_ID, phase=_PHASE,
                        tool="search_inventory_policy", answer_len=len(answer))
            return answer
        except Exception as exc:  # noqa: BLE001
            _fallback_logger.error("Policy search error: %s", exc)
            return f"Policy search error: {exc}"
