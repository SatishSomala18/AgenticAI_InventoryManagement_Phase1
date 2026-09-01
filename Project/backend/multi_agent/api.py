"""Optional FastAPI adapter for the Phase 5 workflow."""
import os
from typing import Annotated

from fastapi import FastAPI, Header, HTTPException
from fastapi.middleware.cors import CORSMiddleware

from .agents import reset_request_authorization, set_request_authorization
from .graph import analyze_product

app = FastAPI(title="Inventory Multi-Agent Analysis", version="1.0")
app.add_middleware(
    CORSMiddleware,
    allow_origins=[os.getenv("PHASE5_FRONTEND_ORIGIN", "http://localhost:5173")],
    allow_credentials=True,
    allow_methods=["POST", "OPTIONS"],
    allow_headers=["*"]
)


@app.post("/api/v1/multi-agent/analyze/{product_id}", responses={502: {"description": "Inventory analysis service failure"}})
def analyze(product_id: int, authorization: Annotated[str | None, Header()] = None):
    token_handle = set_request_authorization(authorization)
    try:
        return analyze_product(product_id)
    except Exception as exc:
        raise HTTPException(status_code=502, detail=f"Inventory analysis failed: {exc}") from exc
    finally:
        reset_request_authorization(token_handle)
