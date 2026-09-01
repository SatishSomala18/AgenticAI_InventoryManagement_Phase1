"""CLI smoke test — call all 6 MCP tools directly and print results.

Run:  python mcp_server/demo_tools.py
Requires: Spring Boot backend running on http://localhost:8080

No LLM / API key needed.  Use this to verify the MCP layer before
starting the full chat interface.
"""
from __future__ import annotations

import json
import os
import sys

# ensure backend/ is on the path when run as a script
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))


def _show(tool_name: str, result: object) -> bool:
    is_error = isinstance(result, dict) and "error" in result
    icon = "❌" if is_error else "✅"
    print(f"\n{icon}  {tool_name}")
    try:
        text = json.dumps(result, indent=2, default=str)
    except Exception:
        text = str(result)
    print(text[:400] + ("…" if len(text) > 400 else ""))
    return not is_error


def main() -> None:
    print("=" * 62)
    print("  Phase 4 MCP Tool Demo — POC-07 Inventory Management")
    print("  Target API : http://localhost:8080/api/v1")
    print("=" * 62)

    from mcp_server.mcp_app import (
        _auth_headers, BASE_URL,
        create_purchase_order,
        get_inventory_dashboard,
        get_low_stock_products,
        get_purchase_orders,
        get_supplier_catalog,
        update_stock,
    )
    import requests as _req

    # Discover real product and supplier IDs from the live database
    try:
        products_resp = _req.get(f"{BASE_URL}/products", headers=_auth_headers(), timeout=10)
        products = products_resp.json() if products_resp.ok else []
        product_id = products[0]["id"] if products else 1
    except Exception:
        product_id = 1

    try:
        suppliers_resp = _req.get(f"{BASE_URL}/suppliers", headers=_auth_headers(), timeout=10)
        suppliers = suppliers_resp.json() if suppliers_resp.ok else []
        supplier_id = suppliers[0]["id"] if suppliers else 1
    except Exception:
        supplier_id = 1

    print(f"  Using product_id={product_id}, supplier_id={supplier_id}\n")

    results = [
        # Tool 1 — dashboard (API health check)
        _show("get_inventory_dashboard()", get_inventory_dashboard()),
        # Tool 2 — low stock list
        _show("get_low_stock_products()", get_low_stock_products()),
        # Tool 3 — purchase orders (no filter)
        _show("get_purchase_orders()", get_purchase_orders()),
        # Tool 4 — purchase orders filtered by status (uppercase enum)
        _show("get_purchase_orders(status='RECEIVED')", get_purchase_orders(status="RECEIVED")),
        # Tool 5 — supplier catalog using real supplier_id
        _show(f"get_supplier_catalog(supplier_id={supplier_id})",
              get_supplier_catalog(supplier_id=supplier_id)),
        # Tool 6 — update stock using real product_id
        _show(
            f"update_stock(product_id={product_id}, receipt, qty=10)",
            update_stock(product_id=product_id, movement_type="receipt", quantity=10,
                         notes="demo smoke test"),
        ),
    ]

    passed = sum(results)
    total = len(results)
    print("\n" + "=" * 62)
    print(f"  Result: {passed}/{total} MCP tools reachable")
    if passed == total:
        print("  All tools OK — start the chat UI with:")
        print("  streamlit run mcp_server/chat_app.py")
    else:
        print("  Some tools failed — check the errors above")
    print("=" * 62)
    sys.exit(0 if passed == total else 1)


if __name__ == "__main__":
    main()
