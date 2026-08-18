"""Phase 3 test fixtures — configures offline mode for agent tests."""
from __future__ import annotations

import os

import pytest


@pytest.fixture(scope="session", autouse=True)
def configure_offline_mode() -> None:
    """Force offline RAG mode so Phase 3 tests run without Google API credentials."""
    os.environ.setdefault("RAG_MODE", "offline")
