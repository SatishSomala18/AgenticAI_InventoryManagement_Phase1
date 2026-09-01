"""ReAct agent executor for inventory management queries — POC-07 Phase 3."""
from __future__ import annotations

import logging
import os
from dataclasses import dataclass, field
from typing import Any

from agent.tools import (
    get_dashboard_stats,
    get_low_stock_alerts,
    get_product_stock,
    get_supplier_catalog,
    search_inventory_policy,
)

LOGGER = logging.getLogger(__name__)

TOOLS = [
    get_low_stock_alerts,
    get_product_stock,
    get_supplier_catalog,
    get_dashboard_stats,
    search_inventory_policy,
]


@dataclass
class AgentExecutorWrapper:
    """Holds registered tools and an optional underlying LLM-backed executor."""

    tools: list = field(default_factory=list)
    _executor: Any = field(default=None, repr=False)

    def invoke(self, inputs: dict) -> dict:
        """Invoke the agent.  Falls back to a no-op message when no LLM is configured."""
        if self._executor is not None:
            return self._executor.invoke(inputs)
        return {"output": "Agent executor not configured with an LLM."}


def _build_react_executor() -> Any | None:
    """Build a LangChain ReAct AgentExecutor when API credentials are available."""
    try:
        from langchain_classic.agents import AgentExecutor, create_react_agent  # noqa: PLC0415
        from langchain_core.prompts import PromptTemplate  # noqa: PLC0415
        from langchain_google_genai import ChatGoogleGenerativeAI  # noqa: PLC0415

        from agent.prompts import INVENTORY_AGENT_SYSTEM_PROMPT  # noqa: PLC0415

        react_template = (
            INVENTORY_AGENT_SYSTEM_PROMPT
            + "\n\n{tools}\n\nTool names: {tool_names}\n\n"
            "{input}\n\n{agent_scratchpad}"
        )
        prompt = PromptTemplate.from_template(react_template)
        llm = ChatGoogleGenerativeAI(model="gemini-2.0-flash", temperature=0.2)
        agent = create_react_agent(llm, TOOLS, prompt)
        return AgentExecutor(
            agent=agent,
            tools=TOOLS,
            verbose=True,
            handle_parsing_errors=True,
        )
    except Exception as exc:
        LOGGER.warning("Could not build LLM executor: %s", exc)
        return None


def build_agent_executor() -> AgentExecutorWrapper:
    """Build and return the agent executor with all registered inventory tools."""
    underlying = None
    if os.getenv("GOOGLE_API_KEY"):
        underlying = _build_react_executor()

    return AgentExecutorWrapper(tools=TOOLS, _executor=underlying)
