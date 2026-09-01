"""Small, reusable Ollama HTTP client used by all Phase 5 agents."""
from __future__ import annotations

import json
import os
import re
import time
from dataclasses import dataclass
from typing import Any

import requests
import structlog

logger = structlog.get_logger()


@dataclass(frozen=True)
class OllamaResponse:
    content: str


class OllamaService:
    """Call Ollama's generate endpoint with bounded retries and safe parsing."""

    _unavailable_until = 0.0

    def __init__(self, base_url: str | None = None, model: str | None = None,
                 timeout: float | None = None, retries: int | None = None):
        configured_url = base_url or os.getenv("OLLAMA_BASE_URL", "http://127.0.0.1:11434")
        self.base_url = configured_url.replace("://localhost:", "://127.0.0.1:").rstrip("/")
        self.model = model or os.getenv("OLLAMA_MODEL", "smollm")
        self.timeout = float(timeout if timeout is not None else os.getenv("OLLAMA_TIMEOUT", "8"))
        self.retries = max(0, int(retries if retries is not None else os.getenv("OLLAMA_RETRIES", "0")))
        self.num_predict = max(32, int(os.getenv("OLLAMA_NUM_PREDICT", "128")))

    def invoke(self, prompt: str) -> OllamaResponse:
        if time.monotonic() < self._unavailable_until:
            raise RuntimeError("Ollama temporarily unavailable; using deterministic fallback")
        payload = {
            "model": self.model,
            "prompt": prompt,
            "stream": False,
            "format": "json",
            "options": {"num_predict": self.num_predict},
        }
        last_error: Exception | None = None
        for attempt in range(self.retries + 1):
            try:
                response = requests.post(f"{self.base_url}/api/generate", json=payload, timeout=self.timeout)
                response.raise_for_status()
                body = response.json()
                content = body.get("response", "") if isinstance(body, dict) else ""
                if not isinstance(content, str) or not content.strip():
                    raise ValueError("Ollama returned an empty response")
                logger.info("ollama_request_complete", model=self.model, attempt=attempt + 1)
                return OllamaResponse(content=content.strip())
            except Exception as exc:
                last_error = exc
                logger.warning("ollama_request_failed", model=self.model, attempt=attempt + 1, error=str(exc))
                if attempt < self.retries:
                    time.sleep(min(0.25 * (2 ** attempt), 1.0))
                self._unavailable_until = time.monotonic() + 15
        raise RuntimeError(f"Ollama unavailable after {self.retries + 1} attempts: {last_error}") from last_error

    @staticmethod
    def extract_json(text: str) -> dict[str, Any]:
        """Extract the first JSON object from plain text or a fenced response."""
        if not text or not isinstance(text, str):
            return {}
        cleaned = re.sub(r"```(?:json)?\s*", "", text, flags=re.IGNORECASE).replace("```", "").strip()
        try:
            value = json.loads(cleaned)
            return value if isinstance(value, dict) else {}
        except json.JSONDecodeError:
            start, end = cleaned.find("{"), cleaned.rfind("}")
            if start < 0 or end <= start:
                return {}
            try:
                value = json.loads(cleaned[start:end + 1])
                return value if isinstance(value, dict) else {}
            except json.JSONDecodeError:
                return {}
