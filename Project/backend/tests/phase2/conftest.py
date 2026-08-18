"""Phase 2 test fixtures — sets up offline RAG mode and ingests the manual."""
from __future__ import annotations

import os

import pytest

from rag.ingest import ingest_inventory_manual
from rag.rag_chain import build_rag_chain


@pytest.fixture(scope="session", autouse=True)
def prepare_rag_assets() -> None:
    """Ensure offline mode and a populated ChromaDB collection before any test runs."""
    os.environ["RAG_MODE"] = "offline"
    ingest_inventory_manual(reset=True)


@pytest.fixture(scope="session")
def rag_chain():
    """Return a shared RAG chain for the test session."""
    return build_rag_chain()
