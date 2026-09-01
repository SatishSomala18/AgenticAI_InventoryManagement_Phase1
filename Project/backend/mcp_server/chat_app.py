"""Streamlit chat interface for Phase 4 MCP Server — POC-07.

Run:  streamlit run mcp_server/chat_app.py
Requires: Spring Boot backend on http://localhost:8080
"""
from __future__ import annotations

import json
import os
import sys
import uuid

# ensure backend/ is on sys.path when Streamlit runs this file directly
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import streamlit as st

st.set_page_config(
    page_title="Inventory Chat — POC-07 Phase 4",
    page_icon="📦",
    layout="wide",
)

# ---------------------------------------------------------------------------
# Session state initialisation
# ---------------------------------------------------------------------------

if "session_id" not in st.session_state:
    st.session_state.session_id = str(uuid.uuid4())[:8]
if "messages" not in st.session_state:
    st.session_state.messages = []

# ---------------------------------------------------------------------------
# Sidebar — API health + MCP tool list
# ---------------------------------------------------------------------------

with st.sidebar:
    st.title("📦 Phase 4 MCP Server")
    st.caption("POC-07 · Inventory Management")
    st.divider()

    st.subheader("🔌 API Status")
    if st.button("Check API Health", use_container_width=True):
        from mcp_server.mcp_app import get_inventory_dashboard
        health = get_inventory_dashboard()
        if isinstance(health, dict) and "error" in health:
            st.error(f"Offline — {health['error']}")
        else:
            st.success("Spring Boot API online ✅")
            col_a, col_b = st.columns(2)
            col_a.metric("Total Products", health.get("totalProducts", 0))
            col_a.metric("Low Stock", health.get("lowStockCount", 0))
            col_b.metric("Out of Stock", health.get("outOfStockCount", 0))
            col_b.metric("Open POs", health.get("openPoCount", 0))
            val = health.get("totalStockValue", 0)
            st.metric("Total Stock Value", f"₹{val:,.2f}")

    st.divider()
    st.subheader("🤖 LLM Status")
    try:
        import requests as _r
        _r.get("http://localhost:11434/api/tags", timeout=2)
        st.success("Ollama running ✅  (`smollm`)")
    except Exception:
        if __import__("os").getenv("GOOGLE_API_KEY"):
            st.info("Gemini (GOOGLE_API_KEY set)")
        else:
            st.warning("No LLM — plain tool output mode")

    st.divider()
    st.subheader("🔧 Registered MCP Tools")
    for tool in [
        "get_inventory_dashboard",
        "get_low_stock_products",
        "get_purchase_orders",
        "get_supplier_catalog",
        "update_stock",
        "create_purchase_order",
    ]:
        st.markdown(f"&nbsp;&nbsp;✅ `{tool}`")

    st.divider()
    st.caption(f"Session `{st.session_state.session_id}`")
    if st.button("🗑 Clear Chat", use_container_width=True):
        st.session_state.messages = []
        st.rerun()

# ---------------------------------------------------------------------------
# Main area
# ---------------------------------------------------------------------------

st.title("💬 Inventory Management Chat")
st.caption("Phase 4 · MCP Server + LangChain Agent · POC-07")

# ---------------------------------------------------------------------------
# Load real data once per session to populate quick-action buttons
# ---------------------------------------------------------------------------

@st.cache_data(ttl=120, show_spinner=False)
def _load_live_context() -> dict:
    try:
        import requests as _req
        from mcp_server.mcp_app import _auth_headers, BASE_URL
        prods = _req.get(f"{BASE_URL}/products", headers=_auth_headers(), timeout=5).json()
        sups  = _req.get(f"{BASE_URL}/suppliers", headers=_auth_headers(), timeout=5).json()
        return {"products": prods or [], "suppliers": sups or []}
    except Exception:
        return {"products": [], "suppliers": []}

ctx = _load_live_context()
prods, sups = ctx["products"], ctx["suppliers"]

# Build meaningful quick-action labels from live data
p1  = prods[0] if len(prods) > 0 else {"name": "product 1", "id": 1}
p2  = prods[1] if len(prods) > 1 else p1
s1  = sups[0]  if len(sups) > 0  else {"name": "supplier 1", "id": 1}
s2  = sups[1]  if len(sups) > 1  else s1

quick = [
    ("📊 Dashboard",
     "Show the inventory dashboard"),
    ("⚠️ Low Stock",
     "Which products are low on stock?"),
    (f"📋 POs · {s1['name'].split()[0]}",
     f"Show purchase orders for {s1['name']}"),
    (f"🏭 {s1['name'].split()[0]} Catalog",
     f"Show {s1['name']} catalog"),
    (f"📥 Restock {p1['name'].split()[0]}",
     f"Add 50 units receipt to {p1['name']}"),
    (f"🛒 PO {s1['name'].split()[0]}→{p2['name'].split()[0]}",
     f"Create PO for {s1['name']}: 30 {p2['name']} at {p2.get('costPrice', 100):.0f}"),
]

st.markdown("**Quick actions**")
cols = st.columns(6)
pending: str | None = None
for col, (label, action) in zip(cols, quick):
    if col.button(label, use_container_width=True, help=action):
        pending = action

# Render chat history
for msg in st.session_state.messages:
    with st.chat_message(msg["role"]):
        st.markdown(msg["content"])
        if msg.get("tool_calls"):
            with st.expander(f"🔧 MCP tools called · {len(msg['tool_calls'])}"):
                for tc in msg["tool_calls"]:
                    st.markdown(f"**`{tc['tool']}`**")
                    st.json(tc)

# Resolve input: quick-action has priority over text box
prompt: str | None = pending or st.chat_input("Ask about inventory, low stock, purchase orders…")

if prompt:
    # Show user turn
    st.session_state.messages.append({"role": "user", "content": prompt})
    with st.chat_message("user"):
        st.markdown(prompt)

    # Run agent
    with st.chat_message("assistant"):
        with st.spinner("Agent working…"):
            try:
                from mcp_server.chat_interface import build_chat_executor
                executor = build_chat_executor()
                result = executor.invoke({"input": prompt})
                output: str = result.get("output", "No response")
                steps = result.get("intermediate_steps", [])

                # Extract tool-call trace from intermediate steps
                tool_calls = []
                for action, observation in steps:
                    tool_calls.append({
                        "tool": str(action),
                        "result": str(observation)[:800],
                    })

                st.markdown(output)

                if tool_calls:
                    with st.expander(f"🔧 MCP tools called · {len(tool_calls)}"):
                        for tc in tool_calls:
                            st.markdown(f"**`{tc['tool']}`**")
                            try:
                                st.json(json.loads(tc["result"]))
                            except Exception:
                                st.code(tc["result"])
                else:
                    st.caption("_(answer from direct tool call)_")

                st.session_state.messages.append({
                    "role": "assistant",
                    "content": output,
                    "tool_calls": tool_calls,
                })

            except Exception as exc:
                msg_err = f"Error: {exc}"
                st.error(msg_err)
                st.session_state.messages.append({"role": "assistant", "content": msg_err})

    st.rerun()
