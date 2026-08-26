"""Phase 4 test fixtures — configures offline mode for MCP/chat tests."""
from __future__ import annotations

import os

import pytest


@pytest.fixture(scope="session", autouse=True)
def configure_p4_offline_mode() -> None:
    """Ensure offline RAG mode so Phase 4 tests run without Google API credentials."""
    os.environ.setdefault("RAG_MODE", "offline")


@pytest.fixture(autouse=True)
def seed_mcp_token_cache() -> None:
    """Pre-populate the MCP auth token cache so unit tests never call the live login endpoint."""
    import mcp_server.mcp_app as _app
    original = dict(_app._token_cache)
    _app._token_cache["token"] = "unit-test-token"
    yield
    _app._token_cache.clear()
    _app._token_cache.update(original)
