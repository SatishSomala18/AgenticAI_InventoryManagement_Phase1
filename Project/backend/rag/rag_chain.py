"""RAG chain for inventory management policy Q&A — POC-07 Phase 2."""
from __future__ import annotations

import logging
import os
import re
from pathlib import Path
from typing import Any

from langchain_core.prompts import PromptTemplate
from langsmith import traceable
from opentelemetry import trace

POC_ID = "POC-07"
COLLECTION_NAME = "inventory_manual"

ROOT_DIR = Path(__file__).parent
MANUAL_PATH = ROOT_DIR / "inventory_manual.md"
CHROMA_DIR = ROOT_DIR.parent / "chroma_db"

LOGGER = logging.getLogger(__name__)

tracer = trace.get_tracer("poc-07-rag")

INVENTORY_RAG_PROMPT = PromptTemplate(
    input_variables=["context", "question"],
    template="""You are an inventory management expert assistant for a retail operations system (POC-07).
Answer questions about inventory policies, procurement procedures, stock management, and supplier guidelines
using only the provided context.

Context:
{context}

Question: {question}

If the information is not available in the context, say: "I don't have that information in the inventory manual."
Provide specific rules, formulas, and thresholds where available.

Answer:""",
)

# Keywords that indicate a live-data query requiring API access rather than the manual
_LIVE_DATA_PATTERNS = [
    r"\bwhich products?\b",
    r"\bwhat products?\b",
    r"\blist.*products?\b",
    r"\bshow.*products?\b",
    r"\bcurrent (stock|inventory|levels?)\b",
    r"\bhow many (units?|items?|pieces?)\b",
    r"\bright now\b",
    r"\bat this moment\b",
    r"\btoday('?s)?\b",
    r"\bactual (stock|quantity|count)\b",
    r"\bspecific products?\b",
    r"\bunder reorder\b",
    r"\bbelow reorder\b",
    r"\bneed.* restock\b",
    r"\bneed.* reorder\b",
    r"\bwhich items?\b",
    r"\bwhat items?\b",
]

# Out-of-scope indicator phrases (clearly non-inventory topics)
_OUT_OF_SCOPE_PHRASES = [
    "weather", "cricket", "football", "politics", "movie", "recipe", "cooking",
    "health", "medical", "travel", "sports", "news", "celebrity",
]

# Stop words excluded from keyword extraction
_STOP_WORDS = frozenset({
    "what", "is", "are", "the", "a", "an", "for", "of", "in", "how", "do", "i",
    "when", "does", "which", "can", "to", "be", "was", "were", "will", "have",
    "has", "had", "not", "no", "and", "or", "but", "if", "on", "at", "by",
    "this", "that", "these", "those", "with", "from", "they", "their", "between",
    "about", "should", "would", "could", "my", "your", "our", "its", "we",
    "it", "me", "us", "him", "her", "them", "also", "just", "very", "so",
    "get", "give", "make", "take", "put", "tell", "go", "know", "need",
    "please", "thank", "explain", "describe", "list", "show", "provide",
})

_all_docs: list = []


def _extract_terms(query: str) -> list[str]:
    """Extract meaningful search terms from a query."""
    words = re.findall(r"\b[a-z]{2,}\b", query.lower())
    return [w for w in words if w not in _STOP_WORDS]


def _is_out_of_scope(query: str) -> bool:
    """Return True if the query is clearly unrelated to inventory management."""
    q_lower = query.lower()
    return any(phrase in q_lower for phrase in _OUT_OF_SCOPE_PHRASES)


def _requires_live_data(query: str) -> bool:
    """Return True when the query asks for live product/stock data rather than policy."""
    q_lower = query.lower()
    return any(re.search(pattern, q_lower) for pattern in _LIVE_DATA_PATTERNS)


def _load_manual_docs() -> list:
    """Load and cache the inventory manual documents."""
    global _all_docs
    if _all_docs:
        return _all_docs

    if not MANUAL_PATH.exists():
        LOGGER.warning("Inventory manual not found at %s", MANUAL_PATH)
        return []

    try:
        from langchain_community.document_loaders import TextLoader  # noqa: PLC0415
        from langchain_text_splitters import RecursiveCharacterTextSplitter  # noqa: PLC0415

        loader = TextLoader(str(MANUAL_PATH), encoding="utf-8")
        raw_docs = loader.load()
        splitter = RecursiveCharacterTextSplitter(chunk_size=600, chunk_overlap=50)
        _all_docs = splitter.split_documents(raw_docs)
        LOGGER.info(
            "Loaded %d chunks from inventory manual (poc_id=%s)", len(_all_docs), POC_ID
        )
    except Exception as exc:
        LOGGER.error("Failed to load manual: %s", exc)
        _all_docs = []

    return _all_docs


def _google_stack_ready() -> bool:
    """Return True when Google API credentials are available and mode is not offline."""
    return (
        bool(os.getenv("GOOGLE_API_KEY"))
        and os.getenv("RAG_MODE", "google") != "offline"
    )


def _format_answer_from_docs(question: str, docs: list) -> str:
    """Build a structured, readable answer from the retrieved policy chunks.

    For live-data questions the policy context is returned together with a
    redirect note that points to the real-time API tool.
    """
    if not docs:
        return "I don't have that information in the inventory manual."

    combined = "\n\n".join(doc.page_content for doc in docs)

    if _requires_live_data(question):
        # Provide the policy context AND explain where live data lives
        policy_excerpt = combined[:600].strip()
        return (
            f"According to the inventory policy:\n{policy_excerpt}\n\n"
            "For real-time product data (actual quantities and specific products "
            "below their reorder point), use the inventory API's low-stock alerts "
            "endpoint or the get_low_stock_alerts agent tool."
        )

    return combined[:1200].strip()


# Alias kept for backward compatibility
_answer_with_rules = _format_answer_from_docs


class KeywordRetriever:
    """Simple keyword-based retriever for offline operation without an LLM."""

    def __init__(self, docs: list) -> None:
        self._docs = docs
        self.search_kwargs: dict = {"k": 4}

    def get_relevant_documents(self, query: str) -> list:
        """Return top-k documents ranked by keyword frequency overlap with the query."""
        if _is_out_of_scope(query):
            LOGGER.debug("Query classified as out-of-scope: %r", query[:80])
            return []

        terms = _extract_terms(query)
        if not terms:
            return self._docs[: self.search_kwargs.get("k", 4)]

        scored: list[tuple[int, Any]] = []
        for doc in self._docs:
            content = doc.page_content.lower()
            score = sum(content.count(term) for term in terms)
            if score > 0:
                scored.append((score, doc))

        scored.sort(key=lambda x: x[0], reverse=True)
        k = self.search_kwargs.get("k", 4)
        top_docs = [doc for _, doc in scored[:k]]

        LOGGER.debug(
            "Retrieval: query=%r terms=%s hits=%d top_score=%d",
            query[:60],
            terms[:5],
            len(scored),
            scored[0][0] if scored else 0,
        )
        return top_docs

    def invoke(self, input_dict: dict) -> list:
        return self.get_relevant_documents(input_dict.get("query", ""))


class OfflineRagChain:
    """Keyword-based RAG chain used when Google API key is unavailable."""

    def __init__(self, retriever: KeywordRetriever) -> None:
        self.retriever = retriever

    def invoke(self, inputs: dict) -> dict:
        query = inputs.get("query", "")
        with tracer.start_as_current_span("rag.retrieve") as span:
            span.set_attribute("poc_id", POC_ID)
            span.set_attribute("mode", "offline")
            span.set_attribute("query_len", len(query))
            docs = self.retriever.get_relevant_documents(query)
            span.set_attribute("docs_retrieved", len(docs))

        answer = _format_answer_from_docs(query, docs)
        LOGGER.info(
            "poc_id=%s phase=P2 mode=offline query_len=%d docs_retrieved=%d answer_len=%d",
            POC_ID, len(query), len(docs), len(answer),
        )
        return {"result": answer, "source_documents": docs}


class GoogleRagChain:
    """LLM-backed RAG chain using Google Gemini + ChromaDB."""

    def __init__(self, qa_chain: Any, retriever: Any) -> None:
        self._qa_chain = qa_chain
        self.retriever = retriever

    def invoke(self, inputs: dict) -> dict:
        query = inputs.get("query", "")
        with tracer.start_as_current_span("rag.retrieve_and_answer") as span:
            span.set_attribute("poc_id", POC_ID)
            span.set_attribute("mode", "google")
            result = self._qa_chain.invoke({"query": query})

        LOGGER.info("poc_id=%s phase=P2 mode=google query_len=%d", POC_ID, len(query))
        return {
            "result": result.get("result", ""),
            "source_documents": result.get("source_documents", []),
        }


def _build_offline_chain() -> OfflineRagChain:
    """Build the keyword-based offline chain."""
    docs = _load_manual_docs()
    retriever = KeywordRetriever(docs)
    return OfflineRagChain(retriever)


def _build_google_chain() -> GoogleRagChain:
    """Build the Google Gemini-backed chain using ChromaDB for retrieval."""
    from langchain_community.vectorstores import Chroma  # noqa: PLC0415
    from langchain_classic.chains import RetrievalQA  # noqa: PLC0415
    from langchain_google_genai import (  # noqa: PLC0415
        ChatGoogleGenerativeAI,
        GoogleGenerativeAIEmbeddings,
    )

    embeddings = GoogleGenerativeAIEmbeddings(model="models/text-embedding-004")
    vectorstore = Chroma(
        collection_name=COLLECTION_NAME,
        embedding_function=embeddings,
        persist_directory=str(CHROMA_DIR),
    )
    retriever = vectorstore.as_retriever(search_kwargs={"k": 4})
    llm = ChatGoogleGenerativeAI(model="gemini-2.0-flash", temperature=0.2)
    qa_chain = RetrievalQA.from_chain_type(
        llm=llm,
        chain_type="stuff",
        retriever=retriever,
        return_source_documents=True,
        chain_type_kwargs={"prompt": INVENTORY_RAG_PROMPT},
    )
    return GoogleRagChain(qa_chain, retriever)


def build_rag_chain() -> OfflineRagChain | GoogleRagChain:
    """Build and return the appropriate RAG chain based on environment."""
    if _google_stack_ready():
        try:
            return _build_google_chain()
        except Exception as exc:
            LOGGER.warning(
                "Google chain failed (%s); falling back to offline mode.", exc
            )

    return _build_offline_chain()


@traceable(project_name="AI-Readiness-POC-07-P2")
def ask_question(
    question: str, chain: OfflineRagChain | GoogleRagChain
) -> dict:
    """Ask a question against the inventory manual RAG chain."""
    with tracer.start_as_current_span("rag.ask_question") as span:
        span.set_attribute("poc_id", POC_ID)
        span.set_attribute("question_len", len(question))
        result = chain.invoke({"query": question})
        span.set_attribute("answer_len", len(result.get("result", "")))

    LOGGER.debug("ask_question: question=%r answer_len=%d", question[:60], len(result.get("result", "")))
    return {
        "answer": result.get("result", ""),
        "source_documents": result.get("source_documents", []),
    }


import logging
import os
import re
from pathlib import Path
from typing import Any

from langchain_core.prompts import PromptTemplate
from langsmith import traceable
from opentelemetry import trace

POC_ID = "POC-07"
COLLECTION_NAME = "inventory_manual"

ROOT_DIR = Path(__file__).parent
MANUAL_PATH = ROOT_DIR / "inventory_manual.md"
CHROMA_DIR = ROOT_DIR.parent / "chroma_db"

LOGGER = logging.getLogger(__name__)

tracer = trace.get_tracer("poc-07-rag")

INVENTORY_RAG_PROMPT = PromptTemplate(
    input_variables=["context", "question"],
    template="""You are an inventory management expert assistant for a retail operations system (POC-07).
Answer questions about inventory policies, procurement procedures, stock management, and supplier guidelines
using only the provided context.

Context:
{context}

Question: {question}

If the information is not available, say: "I don't have that information in the inventory manual."
Provide specific rules, formulas, and thresholds where available.

Answer:""",
)

# Out-of-scope indicator phrases
_OUT_OF_SCOPE_PHRASES = [
    "weather", "cricket", "football", "politics", "movie", "recipe", "cooking",
    "health", "medical", "travel", "sports", "news", "celebrity",
]

# Stop words excluded from keyword extraction
_STOP_WORDS = frozenset({
    "what", "is", "are", "the", "a", "an", "for", "of", "in", "how", "do", "i",
    "when", "does", "which", "can", "to", "be", "was", "were", "will", "have",
    "has", "had", "not", "no", "and", "or", "but", "if", "on", "at", "by",
    "this", "that", "these", "those", "with", "from", "they", "their", "between",
    "about", "should", "would", "could", "my", "your", "our", "its", "we",
    "it", "me", "us", "him", "her", "them", "also", "just", "very", "so",
    "get", "give", "make", "take", "put", "tell", "go", "know", "need",
    "please", "thank", "explain", "describe", "list", "show", "provide",
})

_all_docs: list = []


def _extract_terms(query: str) -> list[str]:
    """Extract meaningful search terms from a query."""
    words = re.findall(r"\b[a-z]{2,}\b", query.lower())
    return [w for w in words if w not in _STOP_WORDS]


def _is_out_of_scope(query: str) -> bool:
    """Return True if the query is clearly unrelated to inventory management."""
    q_lower = query.lower()
    return any(phrase in q_lower for phrase in _OUT_OF_SCOPE_PHRASES)


def _load_manual_docs() -> list:
    """Load and cache the inventory manual documents."""
    global _all_docs
    if _all_docs:
        return _all_docs

    if not MANUAL_PATH.exists():
        LOGGER.warning("Inventory manual not found at %s", MANUAL_PATH)
        return []

    try:
        from langchain_community.document_loaders import TextLoader
        from langchain_text_splitters import RecursiveCharacterTextSplitter

        loader = TextLoader(str(MANUAL_PATH), encoding="utf-8")
        raw_docs = loader.load()
        splitter = RecursiveCharacterTextSplitter(chunk_size=600, chunk_overlap=50)
        _all_docs = splitter.split_documents(raw_docs)
        LOGGER.info("Loaded %d chunks from inventory manual (poc_id=%s)", len(_all_docs), POC_ID)
    except Exception as exc:
        LOGGER.error("Failed to load manual: %s", exc)
        _all_docs = []

    return _all_docs


def _google_stack_ready() -> bool:
    """Return True when Google API credentials are available and mode is not offline."""
    return (
        bool(os.getenv("GOOGLE_API_KEY"))
        and os.getenv("RAG_MODE", "google") != "offline"
    )


def _answer_with_rules(question: str, docs: list) -> str:
    """Generate an answer from retrieved documents using simple rules."""
    if not docs:
        return "I don't have that information in the inventory manual."

    combined = "\n\n".join(doc.page_content for doc in docs)
    # Trim to a reasonable response length
    answer = combined[:1200].strip()
    if not answer:
        return "I don't have that information in the inventory manual."
    return answer


class KeywordRetriever:
    """Simple keyword-based retriever for offline operation without an LLM."""

    def __init__(self, docs: list) -> None:
        self._docs = docs
        self.search_kwargs: dict = {"k": 4}

    def get_relevant_documents(self, query: str) -> list:
        """Return top-k documents ranked by keyword frequency overlap with the query."""
        if _is_out_of_scope(query):
            return []

        terms = _extract_terms(query)
        if not terms:
            return self._docs[: self.search_kwargs.get("k", 4)]

        scored: list[tuple[int, Any]] = []
        for doc in self._docs:
            content = doc.page_content.lower()
            # Count total occurrences of all terms for better relevance ranking
            score = sum(content.count(term) for term in terms)
            if score > 0:
                scored.append((score, doc))

        scored.sort(key=lambda x: x[0], reverse=True)
        k = self.search_kwargs.get("k", 4)
        return [doc for _, doc in scored[:k]]

    def invoke(self, input_dict: dict) -> list:
        return self.get_relevant_documents(input_dict.get("query", ""))


class OfflineRagChain:
    """Keyword-based RAG chain used when Google API key is unavailable."""

    def __init__(self, retriever: KeywordRetriever) -> None:
        self.retriever = retriever

    def invoke(self, inputs: dict) -> dict:
        query = inputs.get("query", "")
        with tracer.start_as_current_span("rag.retrieve") as span:
            span.set_attribute("poc_id", POC_ID)
            span.set_attribute("mode", "offline")
            docs = self.retriever.get_relevant_documents(query)

        answer = _answer_with_rules(query, docs)
        LOGGER.info("poc_id=%s phase=P2 mode=offline query_len=%d", POC_ID, len(query))
        return {"result": answer, "source_documents": docs}


class GoogleRagChain:
    """LLM-backed RAG chain using Google Gemini + ChromaDB."""

    def __init__(self, qa_chain: Any, retriever: Any) -> None:
        self._qa_chain = qa_chain
        self.retriever = retriever

    def invoke(self, inputs: dict) -> dict:
        query = inputs.get("query", "")
        with tracer.start_as_current_span("rag.retrieve_and_answer") as span:
            span.set_attribute("poc_id", POC_ID)
            span.set_attribute("mode", "google")
            result = self._qa_chain.invoke({"query": query})

        LOGGER.info("poc_id=%s phase=P2 mode=google query_len=%d", POC_ID, len(query))
        return {
            "result": result.get("result", ""),
            "source_documents": result.get("source_documents", []),
        }


def _build_offline_chain() -> OfflineRagChain:
    """Build the keyword-based offline chain."""
    docs = _load_manual_docs()
    retriever = KeywordRetriever(docs)
    return OfflineRagChain(retriever)


def _build_google_chain() -> GoogleRagChain:
    """Build the Google Gemini-backed chain using ChromaDB for retrieval."""
    from langchain_community.vectorstores import Chroma  # noqa: PLC0415
    from langchain_classic.chains import RetrievalQA  # noqa: PLC0415
    from langchain_google_genai import (  # noqa: PLC0415
        ChatGoogleGenerativeAI,
        GoogleGenerativeAIEmbeddings,
    )

    embeddings = GoogleGenerativeAIEmbeddings(model="models/text-embedding-004")
    vectorstore = Chroma(
        collection_name=COLLECTION_NAME,
        embedding_function=embeddings,
        persist_directory=str(CHROMA_DIR),
    )
    retriever = vectorstore.as_retriever(search_kwargs={"k": 4})
    llm = ChatGoogleGenerativeAI(model="gemini-2.0-flash", temperature=0.2)
    qa_chain = RetrievalQA.from_chain_type(
        llm=llm,
        chain_type="stuff",
        retriever=retriever,
        return_source_documents=True,
        chain_type_kwargs={"prompt": INVENTORY_RAG_PROMPT},
    )
    return GoogleRagChain(qa_chain, retriever)


def build_rag_chain() -> OfflineRagChain | GoogleRagChain:
    """Build and return the appropriate RAG chain based on environment."""
    if _google_stack_ready():
        try:
            return _build_google_chain()
        except Exception as exc:
            LOGGER.warning("Google chain failed (%s); falling back to offline mode.", exc)

    return _build_offline_chain()


@traceable(project_name="AI-Readiness-POC-07-P2")
def ask_question(question: str, chain: OfflineRagChain | GoogleRagChain) -> dict:
    """Ask a question against the inventory manual RAG chain."""
    with tracer.start_as_current_span("rag.ask_question") as span:
        span.set_attribute("poc_id", POC_ID)
        result = chain.invoke({"query": question})

    return {
        "answer": result.get("result", ""),
        "source_documents": result.get("source_documents", []),
    }
