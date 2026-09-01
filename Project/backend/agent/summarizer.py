"""Context summarizer for long tool outputs — POC-07 Phase 3."""
from __future__ import annotations

import logging
from typing import Any

from langchain_classic.chains.summarize import load_summarize_chain

LOGGER = logging.getLogger(__name__)

SUMMARY_THRESHOLD = 2000


def _summarize_if_long(text: str, llm: Any = None) -> str:
    """Return *text* unchanged when short; return a summary when longer than threshold.

    Args:
        text: The text to (possibly) summarize.
        llm: Optional LLM instance. Defaults to Google Gemini when available.

    Returns:
        The original text or a summarized version.
    """
    if len(text) <= SUMMARY_THRESHOLD:
        return text

    return _do_summarize(text, llm)


def _do_summarize(text: str, llm: Any = None) -> str:
    """Run the summarisation chain and return the result."""
    from langchain_core.documents import Document  # noqa: PLC0415

    try:
        effective_llm = llm or _default_llm()
        chain = load_summarize_chain(effective_llm, chain_type="stuff")
        docs = [Document(page_content=text)]
        return chain.run(docs)
    except Exception as exc:  # noqa: BLE001
        LOGGER.warning("Summarization failed (%s); returning truncated text.", exc)
        return text[:SUMMARY_THRESHOLD] + "... [truncated]"


def _default_llm() -> Any:
    """Return the default LLM for summarisation."""
    from langchain_google_genai import ChatGoogleGenerativeAI  # noqa: PLC0415

    return ChatGoogleGenerativeAI(model="gemini-2.0-flash", temperature=0.2)
