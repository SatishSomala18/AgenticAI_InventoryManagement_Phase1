"""MCP Server for Inventory Management — POC-07 Phase 4."""
from __future__ import annotations

import os
from pathlib import Path

import requests
import structlog
from fastmcp import FastMCP
from opentelemetry import trace

# Load .env from the same directory as this file (ignored by git)
try:
    from dotenv import load_dotenv
    load_dotenv(dotenv_path=Path(__file__).parent / ".env", override=False)
except ImportError:
    pass

logger = structlog.get_logger()
tracer = trace.get_tracer("poc-07-mcp")
BASE_URL = os.getenv("MCP_BASE_URL", "http://localhost:8080/api/v1")
mcp = FastMCP("Inventory Management Server")

# Credentials loaded from .env — no hardcoded fallbacks in source code
_MCP_USERNAME: str = os.getenv("MCP_USERNAME", "")
_MCP_PASSWORD: str = os.getenv("MCP_PASSWORD", "")
_token_cache: dict[str, str] = {}


def _auth_headers() -> dict:
    """Return Authorization header, obtaining a token if not yet cached."""
    if not _token_cache.get("token"):
        _token_cache["token"] = _fetch_token()
    return {"Authorization": f"Bearer {_token_cache['token']}"}


def _fetch_token() -> str:
    """Login and return the JWT access token; return '' on failure."""
    try:
        r = requests.post(
            f"{BASE_URL}/auth/login",
            json={"username": _MCP_USERNAME, "password": _MCP_PASSWORD},
            timeout=10,
        )
        r.raise_for_status()
        token = r.json().get("accessToken", "")
        logger.info("mcp_auth_ok", poc_id="POC-07", phase="P4", user=_MCP_USERNAME)
        return token
    except Exception as e:
        logger.warning("mcp_auth_failed", poc_id="POC-07", phase="P4", error=str(e))
        return ""


def _http_error_message(exc: requests.exceptions.HTTPError) -> str:
    """Extract a readable message from an HTTP error response body."""
    try:
        body = exc.response.json()
        return body.get("message") or body.get("error") or str(exc)
    except Exception:
        return str(exc)


def _get(path: str, params: dict | None = None) -> dict | list:
    """GET request to the inventory API; returns parsed JSON or error dict."""
    try:
        r = requests.get(f"{BASE_URL}{path}", params=params or {},
                         headers=_auth_headers(), timeout=10)
        if r.status_code == 401:
            _token_cache.clear()
            r = requests.get(f"{BASE_URL}{path}", params=params or {},
                             headers=_auth_headers(), timeout=10)
        r.raise_for_status()
        return r.json()
    except requests.exceptions.ConnectionError:
        return {"error": "API unavailable"}
    except requests.exceptions.HTTPError as e:
        return {"error": _http_error_message(e)}
    except Exception as e:
        return {"error": str(e)}


def _post(path: str, payload: dict) -> dict:
    """POST request to the inventory API; returns parsed JSON or error dict."""
    try:
        r = requests.post(f"{BASE_URL}{path}", json=payload,
                          headers=_auth_headers(), timeout=10)
        if r.status_code == 401:
            _token_cache.clear()
            r = requests.post(f"{BASE_URL}{path}", json=payload,
                              headers=_auth_headers(), timeout=10)
        r.raise_for_status()
        return r.json()
    except requests.exceptions.ConnectionError:
        return {"error": "API unavailable"}
    except requests.exceptions.HTTPError as e:
        return {"error": _http_error_message(e)}
    except Exception as e:
        return {"error": str(e)}


def _patch(path: str, payload: dict) -> dict:
    """PATCH request to the inventory API; returns parsed JSON or error dict."""
    try:
        r = requests.patch(f"{BASE_URL}{path}", json=payload,
                           headers=_auth_headers(), timeout=10)
        if r.status_code == 401:
            _token_cache.clear()
            r = requests.patch(f"{BASE_URL}{path}", json=payload,
                               headers=_auth_headers(), timeout=10)
        r.raise_for_status()
        return r.json()
    except requests.exceptions.ConnectionError:
        return {"error": "API unavailable"}
    except requests.exceptions.HTTPError as e:
        return {"error": _http_error_message(e)}
    except Exception as e:
        return {"error": str(e)}


@mcp.tool()
def update_stock(product_id: int, movement_type: str, quantity: int,
                 reference_number: str = None, notes: str = None) -> dict:
    """Update stock for a product by recording a stock movement. movement_type must be one of:
    receipt, sale, adjustment, transfer, return. Positive quantity = stock in, negative = stock out.
    Automatically triggers low_stock alert if available quantity drops below reorder point."""
    with tracer.start_as_current_span("mcp.tool.update_stock") as span:
        span.set_attribute("poc_id", "POC-07")
        payload = {
            "movementType": movement_type.upper(),
            "quantity": quantity,
            "referenceNumber": reference_number,
            "notes": notes,
        }
        result = _patch(f"/products/{product_id}/stock", payload)
        logger.info("mcp_tool_called", poc_id="POC-07", phase="P4",
                    tool="update_stock", product_id=product_id)
        return result


@mcp.tool()
def create_purchase_order(supplier_id: int, order_date: str,
                           items: list, expected_delivery: str = None) -> dict:
    """Create a new purchase order for a supplier. items should be a list of dicts with
    product_id, quantity_ordered, unit_cost. PO number is auto-generated as PO-YEAR-NNNN.
    Initial status is 'draft'."""
    with tracer.start_as_current_span("mcp.tool.create_purchase_order") as span:
        span.set_attribute("poc_id", "POC-07")
        payload = {
            "supplierId": supplier_id,
            "orderDate": order_date,
            "items": items,
            "expectedDelivery": expected_delivery,
        }
        result = _post("/orders", payload)
        logger.info("mcp_tool_called", poc_id="POC-07", phase="P4",
                    tool="create_purchase_order", supplier_id=supplier_id)
        return result


@mcp.tool()
def get_low_stock_products() -> list:
    """Get all products currently at or below their reorder point. Returns products needing
    immediate procurement attention, sorted by urgency (out-of-stock first, then lowest
    available quantity). Use this to prioritize purchase order creation."""
    with tracer.start_as_current_span("mcp.tool.get_low_stock_products") as span:
        span.set_attribute("poc_id", "POC-07")
        result = _get("/stock/low-alerts")
        logger.info("mcp_tool_called", poc_id="POC-07", phase="P4",
                    tool="get_low_stock_products")
        return result


@mcp.tool()
def get_supplier_catalog(supplier_id: int) -> list:
    """Get a supplier's product catalog with SKUs, product names, and cost prices.
    Use when creating purchase orders or comparing supplier prices for procurement decisions."""
    with tracer.start_as_current_span("mcp.tool.get_supplier_catalog") as span:
        span.set_attribute("poc_id", "POC-07")
        result = _get(f"/suppliers/{supplier_id}/catalog")
        logger.info("mcp_tool_called", poc_id="POC-07", phase="P4",
                    tool="get_supplier_catalog", supplier_id=supplier_id)
        return result


@mcp.tool()
def get_purchase_orders(status: str = None, supplier_id: int = None) -> list:
    """List purchase orders with optional filtering by status (draft/submitted/acknowledged/received/cancelled)
    or supplier. Returns PO number, supplier, status, total amount, and expected delivery date."""
    with tracer.start_as_current_span("mcp.tool.get_purchase_orders") as span:
        span.set_attribute("poc_id", "POC-07")
        params = {}
        if status:
            params["status"] = status
        if supplier_id:
            params["supplierId"] = supplier_id   # Spring Boot expects camelCase
        result = _get("/orders", params)
        logger.info("mcp_tool_called", poc_id="POC-07", phase="P4",
                    tool="get_purchase_orders")
        return result


@mcp.tool()
def get_inventory_dashboard() -> dict:
    """Get the inventory management dashboard with overall health metrics: total products,
    low stock count, out of stock count, open purchase orders, and total stock value in \u20b9."""
    with tracer.start_as_current_span("mcp.tool.get_inventory_dashboard") as span:
        span.set_attribute("poc_id", "POC-07")
        result = _get("/dashboard")
        logger.info("mcp_tool_called", poc_id="POC-07", phase="P4",
                    tool="get_inventory_dashboard")
        return result


if __name__ == "__main__":
    mcp.run()
