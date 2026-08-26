"""Chat interface for inventory management — POC-07 Phase 4.

LLM priority: 1) Ollama (local, always available)  2) Google Gemini  3) fallback
"""
from __future__ import annotations

import json
import os
import re
from typing import Any, Dict, List

import structlog
from langsmith import traceable
from langchain_core.tools import StructuredTool

from mcp_server.mcp_app import (
    update_stock,
    create_purchase_order,
    get_low_stock_products,
    get_supplier_catalog,
    get_purchase_orders,
    get_inventory_dashboard,
)

logger = structlog.get_logger()

OLLAMA_BASE_URL = os.getenv("OLLAMA_BASE_URL", "http://localhost:11434")
OLLAMA_MODEL = os.getenv("OLLAMA_MODEL", "smollm")

_TOOL_DEFS = [
    (update_stock,            "Record a stock movement for a product"),
    (create_purchase_order,   "Create a purchase order for a supplier"),
    (get_low_stock_products,  "Get all low stock and out-of-stock products"),
    (get_supplier_catalog,    "Get supplier product catalog with prices"),
    (get_purchase_orders,     "List purchase orders by status or supplier"),
    (get_inventory_dashboard, "Get inventory dashboard metrics"),
]


class ChatSession:
    """Manages conversation state for a single chat session."""

    def __init__(self, session_id: str):
        self.session_id = session_id
        self.history: List[Dict[str, str]] = []

    def add_message(self, role: str, content: str) -> None:
        self.history.append({"role": role, "content": content})

    def get_history_for_llm(self) -> List[Dict[str, str]]:
        """Return the last 10 messages for LLM context."""
        return self.history[-10:]


def _build_tools() -> list:
    return [StructuredTool.from_function(func, description=desc) for func, desc in _TOOL_DEFS]


def _get_ollama_llm():
    """Return a ChatOllama instance if Ollama is reachable, else None."""
    try:
        import requests as _req
        _req.get(f"{OLLAMA_BASE_URL}/api/tags", timeout=3)
        from langchain_ollama import ChatOllama
        llm = ChatOllama(model=OLLAMA_MODEL, base_url=OLLAMA_BASE_URL, temperature=0.1)
        logger.info("llm_selected", poc_id="POC-07", phase="P4",
                    provider="ollama", model=OLLAMA_MODEL)
        return llm
    except Exception as exc:
        logger.warning("ollama_unavailable", poc_id="POC-07", phase="P4", error=str(exc))
        return None


def _get_gemini_llm():
    """Return a ChatGoogleGenerativeAI instance if GOOGLE_API_KEY is set, else None."""
    if not os.getenv("GOOGLE_API_KEY"):
        return None
    try:
        from langchain_google_genai import ChatGoogleGenerativeAI
        llm = ChatGoogleGenerativeAI(model="gemini-2.0-flash", temperature=0.1)
        logger.info("llm_selected", poc_id="POC-07", phase="P4",
                    provider="gemini", model="gemini-2.0-flash")
        return llm
    except Exception as exc:
        logger.warning("gemini_unavailable", poc_id="POC-07", phase="P4", error=str(exc))
        return None


class DirectToolExecutor:
    """Keyword-based MCP tool router — same pattern as Phase 3 AgentServiceImpl.java.

    Routing: keyword classification (no LLM, instant).
    Formatting: Python string templates (same as Phase 3 Java formatters).
    Ollama is kept for future policy/RAG questions only.
    """

    # Mirror Phase 3 AgentServiceImpl routing order: specific before general
    def __init__(self, tools: list, llm: Any = None):
        self.tools = tools
        self._llm = llm
        # pre-load live data once so classifiers and finders use real names/SKUs
        self._products: list = self._get_products()
        self._suppliers: list = self._get_suppliers()
        # normalized supplier name cores (strip "Ltd"/"Inc" etc.) for routing
        self._sup_cores = [
            re.sub(r'\b(ltd|inc|llc|pvt|co\.?)\b', '', s.get("name", ""), flags=re.I)
               .strip().lower()
            for s in self._suppliers
        ]
        # significant product-name words (len > 3) for routing
        self._prod_words: set = set()
        for p in self._products:
            for w in p.get("name", "").lower().split():
                if len(w) > 3:
                    self._prod_words.add(w)
            sku = p.get("sku", "").lower()
            if sku:
                self._prod_words.add(sku)

    # ------------------------------------------------------------------
    # Classifiers — instance methods that use pre-loaded live names
    # ------------------------------------------------------------------

    def _is_update_stock(self, q: str) -> bool:
        action_kw = any(k in q for k in ["update stock", "add stock", "record stock",
                                          "stock movement", "stock in", "stock out",
                                          "adjust stock", "receipt", "sold", "sale",
                                          "dispatch", "adjustment"])
        has_units = bool(re.search(r'\b\d+\s*units?', q))
        has_sku   = bool(re.search(r'sku-', q, re.IGNORECASE))
        has_prod  = any(w in q for w in self._prod_words)
        return (action_kw or
                has_sku or
                (has_units and has_prod) or
                bool(re.search(r'add\s+\d+\s+units?', q)))

    def _is_create_po(self, q: str) -> bool:
        # Don't fire if the user is clearly listing/filtering existing POs
        is_list_query = ("purchase order" in q
                         and any(v in q for v in ["list", "show", "get", "display",
                                                   "view", "find", "filter"]))
        if is_list_query:
            return False
        explicit = ("create po" in q or "create purchase" in q or "new purchase order" in q
                    or "make po" in q or "place order" in q or "new po" in q
                    or (("create" in q or "raise" in q or "generate" in q)
                        and ("purchase order" in q or " po " in q))
                    or ("order" in q and "from" in q))
        with_sup = any(c in q for c in self._sup_cores)
        return explicit or (with_sup and ("order" in q or "po" in q))

    def _is_supplier(self, q: str) -> bool:
        explicit = ("supplier catalog" in q or "catalog for supplier" in q
                    or ("supplier" in q and "catalog" in q)
                    or "supplier price" in q)
        by_name  = any(c in q for c in self._sup_cores)
        # "purchase order" queries with a supplier name are PO list requests, not catalog
        if by_name and "purchase order" in q:
            return False
        return (explicit
                or (by_name and any(k in q for k in ["catalog", "sell", "carry",
                                                      "product", "price", "what",
                                                      "show", "list"]))
                or ("catalog" in q and "purchase" not in q and "order" not in q))

    def _is_purchase_orders(self, q: str) -> bool:
        # status-word phrases catch "show cancelled orders", "list draft pos", etc.
        _STATUS_WORDS = ["draft", "submitted", "acknowledged", "received",
                         "cancelled", "cancled", "cancel", "open", "pending"]
        has_status_order = (any(s in q for s in _STATUS_WORDS)
                            and any(k in q for k in ["order", " po ", "pos"]))
        return ("purchase order" in q or " po " in q or "po-" in q
                or "order list" in q or "show order" in q or "list order" in q
                or "all order" in q or "procurement order" in q
                or has_status_order)

    def _is_low_stock(self, q: str) -> bool:
        return ("below reorder" in q or "under reorder" in q
                or "need reorder" in q or "need restocking" in q
                or "needs reorder" in q or "needs restocking" in q
                or "low stock" in q or "low inventory" in q
                or "out of stock" in q or "restock" in q
                or "low on stock" in q or "running low" in q
                or "which products" in q or "what products" in q
                or "which items" in q or "what items" in q
                or "products need" in q or "items need" in q
                or "need to order" in q or "need to reorder" in q
                or "products are below" in q or "items are below" in q
                or "show products" in q or "list products" in q
                or ("alert" in q and "which" in q))

    def _is_dashboard(self, q: str) -> bool:
        return ("dashboard" in q or "overview" in q or "summary" in q
                or "total product" in q or "how many product" in q
                or "stock value" in q or "inventory value" in q
                or "total value" in q or "inventory worth" in q
                or "metrics" in q or "inventory status" in q
                or ("open" in q and "po" in q and "how many" in q)
                or ("how much" in q and "inventory" in q))

    def _route(self, question: str) -> str:
        q = question.lower()
        if self._is_update_stock(q):    return "update_stock"
        if self._is_create_po(q):       return "create_purchase_order"
        if self._is_supplier(q):        return "get_supplier_catalog"
        if self._is_purchase_orders(q): return "get_purchase_orders"
        if self._is_low_stock(q):       return "get_low_stock_products"
        if self._is_dashboard(q):       return "get_inventory_dashboard"
        return "get_low_stock_products"

    # ------------------------------------------------------------------
    # Live-data helpers — fetch products and suppliers once per call
    # ------------------------------------------------------------------

    def _get_products(self) -> list:
        try:
            import requests as _req
            from mcp_server.mcp_app import _auth_headers, BASE_URL
            resp = _req.get(f"{BASE_URL}/products", headers=_auth_headers(), timeout=10)
            return resp.json() if resp.ok else []
        except Exception:
            return []

    def _get_suppliers(self) -> list:
        try:
            import requests as _req
            from mcp_server.mcp_app import _auth_headers, BASE_URL
            resp = _req.get(f"{BASE_URL}/suppliers", headers=_auth_headers(), timeout=10)
            return resp.json() if resp.ok else []
        except Exception:
            return []

    def _find_product(self, text: str, products: list) -> dict | None:
        """Find product by SKU, name substring, or 1-based index in *text*."""
        t = text.lower()
        # 1. Exact SKU (e.g. SKU-GRO-0001)
        sku_m = re.search(r'SKU-[A-Z]{2,5}-\d{4}', text, re.IGNORECASE)
        if sku_m:
            sku = sku_m.group().upper()
            for p in products:
                if p.get("sku", "").upper() == sku:
                    return p
        # 2. Numeric ID from "product <id>"
        id_m = re.search(r'\bproduct\s+(?:id\s+)?(\d+)', text, re.IGNORECASE)
        if id_m:
            pid = int(id_m.group(1))
            for p in products:
                if p["id"] == pid:
                    return p
            # treat as 1-based index
            if 1 <= pid <= len(products):
                return products[pid - 1]
        # 3. Name substring — case-insensitive, longest match wins
        best, best_len = None, 0
        for p in products:
            words = [w.lower() for w in p.get("name", "").split() if len(w) > 2]
            matches = sum(1 for w in words if w in t)
            if matches > best_len:
                best, best_len = p, matches
        if best_len > 0:
            return best
        return None

    def _find_supplier(self, text: str, suppliers: list) -> dict | None:
        """Find supplier by ID or name substring in *text*."""
        t = text.lower()
        # 1. Explicit "supplier <id>"
        m = re.search(r'supplier\s+(\d+)', text, re.IGNORECASE)
        if m:
            sid = int(m.group(1))
            for s in suppliers:
                if s["id"] == sid:
                    return s
            # 1-based index fallback
            if 1 <= sid <= len(suppliers):
                return suppliers[sid - 1]
        # 2. Long numeric token (3+ digits)
        m2 = re.search(r'\b(\d{3,})\b', text)
        if m2:
            sid = int(m2.group(1))
            for s in suppliers:
                if s["id"] == sid:
                    return s
        # 3. Name substring (strip "Ltd", "Inc" etc. for matching)
        for s in suppliers:
            core = re.sub(r'\b(ltd|inc|llc|pvt|co\.?)\b', '', s.get("name", ""), flags=re.I).strip()
            if core.lower() in t or any(w in t for w in core.lower().split() if len(w) > 2):
                return s
        return None

    # ------------------------------------------------------------------
    # Tool callers — fully dynamic parameter extraction
    # ------------------------------------------------------------------

    def _call_tool(self, tool_name: str, question: str) -> tuple[Any, str]:
        q = question.lower()

        if tool_name == "get_inventory_dashboard":
            return get_inventory_dashboard(), "get_inventory_dashboard()"

        if tool_name == "get_low_stock_products":
            return get_low_stock_products(), "get_low_stock_products()"

        if tool_name == "get_purchase_orders":
            # normalise common typos before status matching
            q_norm = q.replace("cancled", "cancelled").replace("cancell", "cancelled")
            for s in ["DRAFT", "SUBMITTED", "ACKNOWLEDGED", "RECEIVED", "CANCELLED"]:
                if s.lower() in q_norm:
                    return get_purchase_orders(status=s), f"get_purchase_orders(status='{s}')"
            sup = self._find_supplier(question, self._suppliers)
            if sup:
                return (get_purchase_orders(supplier_id=sup["id"]),
                        f"get_purchase_orders(supplier_id={sup['id']})")
            return get_purchase_orders(), "get_purchase_orders()"

        if tool_name == "get_supplier_catalog":
            sup = self._find_supplier(question, self._suppliers)
            if sup:
                result = get_supplier_catalog(supplier_id=sup["id"])
                return result, f"get_supplier_catalog(supplier_id={sup['id']} — {sup['name']})"
            if self._suppliers:
                first = self._suppliers[0]
                result = get_supplier_catalog(supplier_id=first["id"])
                return result, f"get_supplier_catalog(supplier_id={first['id']} — {first['name']})"
            return {"message": "No suppliers found."}, "get_supplier_catalog"

        if tool_name == "update_stock":
            return self._handle_update_stock(question, q)

        if tool_name == "create_purchase_order":
            return self._handle_create_po(question, q)

        return get_inventory_dashboard(), "get_inventory_dashboard()"

    # ------------------------------------------------------------------
    # update_stock — extract product, movement type, quantity from text
    # ------------------------------------------------------------------

    def _handle_update_stock(self, question: str, q: str) -> tuple[Any, str]:
        product = self._find_product(question, self._products)

        movement = "RECEIPT"
        for m, kws in [("SALE",       ["sale", "sold", "sell", "remove", "dispatch", "issued"]),
                        ("ADJUSTMENT", ["adjustment", "adjust", "correction"]),
                        ("TRANSFER",   ["transfer", "moved", "shift"]),
                        ("RETURN",     ["return", "returned", "refund"])]:
            if any(k in q for k in kws):
                movement = m
                break

        # Priority 1: number immediately after a movement keyword (e.g. "receipt 100")
        qty_kw_match = re.search(
            r'(?:receipt|sale|adjustment|transfer|return|add|sold|units?)\s+(\d+)',
            question, re.IGNORECASE)
        if qty_kw_match:
            quantity = int(qty_kw_match.group(1))
        else:
            # Priority 2: "100 units" or "100 bags" pattern
            qty_unit_match = re.search(r'(\d+)\s*(?:units?|kg|bags?|pieces?|pcs?)', question, re.IGNORECASE)
            if qty_unit_match:
                quantity = int(qty_unit_match.group(1))
            else:
                # Priority 3: any standalone number, skipping product ID and SKU numbers
                sku_nums = set(re.findall(r'SKU-[A-Z]+-\d+', question, re.IGNORECASE))
                skip_str = set(re.findall(r'(?<=-)\d+', ''.join(sku_nums)))  # digits within SKUs
                skip_ids = {str(product["id"])} if product else set()
                candidates = [int(n) for n in re.findall(r'\b(\d+)\b', question)
                              if n not in skip_ids and n not in skip_str and int(n) > 1]
                quantity = candidates[0] if candidates else 1

        if not product:
            hint = "\n".join(f"- **{p['id']}** \u2014 {p['name']} ({p['sku']})"
                             for p in self._products[:5])
            return ({"message": f"Product not found. Available products:\n{hint}"},
                    "update_stock (product not found)")

        # Pre-flight check: prevent a SALE when available stock is insufficient
        if movement == "SALE":
            available = product.get("quantityAvailable", 0)
            if quantity > available:
                tip = ("Add stock first with: "
                       f"`Add {quantity} units receipt to {product['name']}`")
                return (
                    {"message": (
                        f"Cannot record sale of **{quantity}** units — "
                        f"only **{available}** available for "
                        f"{product['name']} ({product['sku']}). {tip}"
                    )},
                    f"update_stock (insufficient stock: {available} < {quantity})",
                )

        result = update_stock(product_id=product["id"], movement_type=movement, quantity=quantity)
        return result, f"update_stock(product={product['name']}, {movement}, qty={quantity})"

    # ------------------------------------------------------------------
    # create_purchase_order — extract supplier, product, qty, cost from text
    # ------------------------------------------------------------------

    def _handle_create_po(self, question: str, q: str) -> tuple[Any, str]:
        suppliers = self._get_suppliers()
        products = self._get_products()

        sup = self._find_supplier(question, suppliers)
        if not sup:
            names = "\n".join(f"- **{s['id']}** — {s['name']}" for s in suppliers)
            return ({"message": f"Please specify a supplier. Available:\n{names}"},
                    "create_purchase_order (supplier missing)")

        # Find product mentioned in question
        product = self._find_product(question, products)
        if not product:
            # Use first item from supplier catalog
            catalog = get_supplier_catalog(supplier_id=sup["id"])
            if isinstance(catalog, list) and catalog:
                product = {"id": catalog[0]["productId"], "name": catalog[0].get("name", "?"),
                           "sku": catalog[0].get("sku", "?")}
                catalog_cost = catalog[0].get("unitCost", 1.0)
            else:
                return ({"message": f"No products found in {sup['name']} catalog."},
                        "create_purchase_order (no catalog)")
        else:
            catalog = get_supplier_catalog(supplier_id=sup["id"])
            catalog_cost = 1.0
            if isinstance(catalog, list):
                for c in catalog:
                    if c.get("productId") == product["id"]:
                        catalog_cost = c.get("unitCost", 1.0)
                        break

        # Extract explicit cost from text: "at 320", "@ ₹320", "price 320", "cost 320"
        cost_m = re.search(
            r'(?:at|@|price|cost|unit cost|per unit|for)\s*[₹\$]?\s*(\d+(?:\.\d+)?)',
            question, re.IGNORECASE)
        unit_cost = float(cost_m.group(1)) if cost_m else catalog_cost

        # Extract quantity — skip IDs and costs
        skip_nums = {str(product["id"]), str(sup["id"]),
                     str(int(unit_cost)), str(unit_cost)}
        nums = [int(n) for n in re.findall(r'\b(\d+)\b', question)
                if n not in skip_nums and int(n) > 0 and int(n) < 100000]
        # pick the most sensible quantity: first number that isn't tiny (<1) or huge (>10000)
        qty_candidates = [n for n in nums if 1 <= n <= 10000]
        quantity = qty_candidates[0] if qty_candidates else 10

        from datetime import date, timedelta
        result = create_purchase_order(
            supplier_id=sup["id"],
            order_date=str(date.today()),
            expected_delivery=str(date.today() + timedelta(days=7)),
            items=[{"productId": product["id"],
                    "quantityOrdered": quantity,
                    "unitCost": unit_cost}],
        )
        return (result,
                f"create_purchase_order(supplier={sup['name']}, "
                f"product={product['name']}, qty={quantity}, cost=\u20b9{unit_cost:.2f})")

    def _suppliers_help(self, tried_id: int | None) -> dict:
        names = [f"**{s['id']}** \u2014 {s.get('name','?')}" for s in self._suppliers[:10]]
        msg = "Available suppliers:\n" + "\n".join(f"- {n}" for n in names) if names else "No suppliers found."
        if tried_id:
            msg = f"Supplier {tried_id} not found.\n" + msg
        return {"message": msg}

    # ------------------------------------------------------------------
    # Formatters — mirror Phase 3 AgentServiceImpl format* methods
    # ------------------------------------------------------------------

    def _format(self, question: str, tool_label: str, result: Any) -> str:
        if isinstance(result, dict) and "error" in result:
            return f"\u26a0\ufe0f **{result['error']}**"
        if isinstance(result, dict) and "message" in result:
            return result["message"]

        if tool_label.startswith("get_inventory_dashboard") and isinstance(result, dict):
            val = result.get("totalStockValue", 0)
            return (
                "📊 **Inventory Dashboard**\n\n"
                f"| Metric | Value |\n|---|---|\n"
                f"| Total Products | {result.get('totalProducts', 0)} |\n"
                f"| Low Stock | {result.get('lowStockCount', 0)} |\n"
                f"| Out of Stock | {result.get('outOfStockCount', 0)} |\n"
                f"| Open POs | {result.get('openPoCount', 0)} |\n"
                f"| Total Stock Value | ₹{val:,.2f} |"
            )

        if tool_label.startswith("get_low_stock") and isinstance(result, list):
            if not result:
                return "\u2705 **No low stock alerts** \u2014 all products are above their reorder points."
            lines = [f"\u26a0\ufe0f **{len(result)} alert(s)** \u2014 products need attention\n"]
            prod_map = {p["id"]: p for p in self._products}
            for alert in result:
                sku  = alert.get("productSku", alert.get("sku", "?"))
                name = alert.get("productName", alert.get("name", "?"))
                kind = alert.get("alertType", "LOW_STOCK")
                icon = "\U0001f534" if "OUT_OF_STOCK" in str(kind) else "\U0001f7e1"
                prod = prod_map.get(alert.get("productId"))
                if prod:
                    qty     = prod.get("quantityAvailable", 0)
                    reorder = prod.get("reorderPoint", "?")
                    lines.append(
                        f"- {icon} **{sku}** \u2014 {name}: "
                        f"**{qty}** available (reorder at {reorder})"
                    )
                else:
                    lines.append(f"- {icon} **{sku}** \u2014 {name} ({kind})")
            return "\n".join(lines)

        if tool_label.startswith("get_purchase_orders") and isinstance(result, list):
            if not result:
                return "📋 No purchase orders found."
            lines = [f"📋 **Purchase Orders** ({len(result)} found)\n"]
            for po in result:   # show all, no slice
                lines.append(
                    f"- **{po.get('poNumber','?')}** | {po.get('supplierName','?')} | "
                    f"**{po.get('status','?')}** | ₹{po.get('totalAmount',0):,.2f}")
            return "\n".join(lines)

        if tool_label.startswith("get_supplier_catalog") and isinstance(result, list):
            if not result:
                return "🏭 No catalog items found for this supplier."
            lines = [f"🏭 **Supplier Catalog** ({len(result)} products)\n"]
            for item in result[:20]:
                sku = item.get("sku", "?")
                name = item.get("name", item.get("productName", "?"))
                cost = item.get("unitCost", item.get("costPrice", 0))
                lines.append(f"- **{sku}** — {name} @ ₹{cost:,.2f}")
            return "\n".join(lines)

        if "update_stock" in tool_label and isinstance(result, dict):
            return (
                f"✅ **Stock updated — {result.get('name', result.get('sku', 'Product'))}**\n\n"
                f"| Field | Value |\n|---|---|\n"
                f"| SKU | {result.get('sku', '?')} |\n"
                f"| On Hand | {result.get('quantityOnHand', '?')} |\n"
                f"| Available | {result.get('quantityAvailable', '?')} |\n"
                f"| Reorder Point | {result.get('reorderPoint', '?')} |"
            )

        if "create_purchase_order" in tool_label and isinstance(result, dict):
            return (
                f"✅ **Purchase Order Created**\n\n"
                f"PO Number: **{result.get('poNumber', '?')}**  \n"
                f"Status: {result.get('status', '?')}  \n"
                f"Supplier: {result.get('supplierName', result.get('supplierId', '?'))}"
            )

        return f"```json\n{json.dumps(result, indent=2, default=str)[:600]}\n```"

    def invoke(self, inputs: dict) -> dict:
        question = inputs.get("input", "")
        tool_name = self._route(question)
        result, tool_label = self._call_tool(tool_name, question)
        output = self._format(question, tool_label, result)
        logger.info("mcp_tool_via_chat", poc_id="POC-07", phase="P4",
                    tool=tool_name, question_preview=question[:60])
        return {"output": output, "intermediate_steps": [(tool_label, result)]}


def build_chat_executor():
    """Build executor with all 6 MCP tools.

    Priority: Ollama (smollm) → Gemini → no-LLM DirectToolExecutor.
    """
    tools = _build_tools()
    llm = _get_ollama_llm() or _get_gemini_llm()
    return DirectToolExecutor(tools=tools, llm=llm)


@traceable(project_name="AI-Readiness-POC-07-P4")
def process_message(message: str, session_id: str = "default") -> dict:
    """Process a chat message through the agent and return the response."""
    try:
        executor = build_chat_executor()
        logger.info("chat_message", poc_id="POC-07", phase="P4",
                    session_id=session_id, message_preview=message[:60])
        result = executor.invoke({"input": message})
        return {"output": result.get("output", ""), "session_id": session_id}
    except Exception as e:
        logger.error("chat_error", poc_id="POC-07", phase="P4", error=str(e))
        return {"output": f"Error: {str(e)}", "session_id": session_id}
