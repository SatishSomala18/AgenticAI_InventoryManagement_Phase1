# Phase 5 Verification

## Files Added

- `backend/multi_agent/state.py`
- `backend/multi_agent/ollama_service.py`
- `backend/multi_agent/agents.py`
- `backend/multi_agent/graph.py`
- `backend/multi_agent/api.py`
- `backend/multi_agent/__init__.py`
- `backend/tests/phase5/test_phase5_multi_agent.py`
- `frontend/src/pages/InventoryAnalysisPage.jsx`
- `frontend/src/services/multiAgentService.js`

## Files Modified

- `frontend/src/routes/AppRoutes.jsx`
- `frontend/src/components/Sidebar.jsx`
- `frontend/src/utils/accessControl.js`
- `frontend/src/utils/constants.js`
- `backend/multi_agent/agents.py` and `backend/multi_agent/api.py` now forward the logged-in user's bearer token to Spring Boot.

No Phase 4 backend, frontend service, or test implementation was changed.

## API Endpoints Added

- `POST /api/v1/multi-agent/analyze/{productId}`

Run the adapter from `backend` with:

```powershell
python -m uvicorn multi_agent.api:app --host 0.0.0.0 --port 8010
```

Port `8000` is reserved by the existing ChromaDB service in this project.

The adapter calls the existing Spring Boot API at `http://localhost:8080/api/v1` for product and supplier data. Set `PHASE5_BASE_URL` when that API uses another URL.

## Frontend Screen

- `/inventory-analysis`

The page supports product selection, workflow loading state, workflow step progress, backend-sourced product details, sales-based demand estimates, user-friendly reorder recommendations, supplier-code quotes, audit reports, and API failure display. Database IDs and unavailable forecast fields are not displayed. Set `VITE_MULTI_AGENT_API_BASE_URL` when the FastAPI adapter is not at `http://localhost:8010/api/v1`.

## LangGraph Flow

```mermaid
flowchart TD
    A[Demand Forecaster] --> B{errors >= 3 or status == error}
    B -->|No| C[Reorder Agent]
    C --> D[Supplier Coordinator]
    D --> E[Inventory Auditor]
    B -->|Yes| E
    E --> F[END]
```

## Ollama Configuration

The centralized `OllamaService` uses `POST {OLLAMA_BASE_URL}/api/generate` with:

- `OLLAMA_BASE_URL`, default `http://127.0.0.1:11434`
- `OLLAMA_MODEL`, default `smollm`
- `OLLAMA_TIMEOUT`, default `10` seconds per request
- `OLLAMA_RETRIES`, default `1`
- `OLLAMA_NUM_PREDICT`, default `128` generated tokens per request

Start Ollama and make the model available before running a live analysis:

```powershell
ollama serve
ollama pull smollm
```

The service retries transient failures, logs structured request outcomes, rejects empty responses, and exposes `extract_json` for fenced or embedded JSON.

## Test Execution Commands

```powershell
cd backend
\.\mvnw.cmd -q -Dtest=Phase5MultiAgentTests test
python -m pytest tests/phase5 -q
python -m pytest -q
.\mvnw.cmd -q -DskipTests package
cd ..
npm --prefix frontend run build
npm --prefix frontend run lint
```

## Verification Results

- Phase 5 tests: `31 passed`
- Full Python suite: `120 passed, 4 skipped`
- Frontend production build: passed
- Frontend lint: passed with existing warnings outside Phase 5
- Spring Boot package build: passed

## Verification Steps

1. Start MySQL and the existing Spring Boot API on port 8080.
2. Start Ollama with the `smollm` model.
3. Start the Phase 5 adapter from `backend` using the uvicorn command above.
4. Start the frontend with `npm --prefix frontend run dev`.
5. Sign in through the existing application, open **Inventory Analysis**, select a product, and run analysis.
6. Confirm all four workflow steps, result sections, messages, and final `analysis_status` are displayed.
7. Stop Ollama or the adapter and confirm the UI shows an actionable error or warning without affecting Phase 4 screens.

## Expected Results

A successful response contains all nine `InventoryAnalysisState` fields, a non-empty audit report, agent messages, and `analysis_status: "complete"`. Product, supplier, price, stock, reorder, and lead-time values are derived from Spring Boot records. Demand values are shown only when recent sales history supports a calculation. Three or more collected errors or an explicit error status routes directly from Demand Forecaster to Inventory Auditor.

## Troubleshooting

- **Ollama unavailable:** verify `ollama serve`, `OLLAMA_BASE_URL`, and `ollama list`; the workflow records the failure and uses safe fallback outputs.
- **Product API unavailable:** start Spring Boot and verify `PHASE5_BASE_URL`; the workflow records a product fetch error.
- **Supplier catalog failure:** verify the supplier exists and the authenticated API user can read catalogs; the supplier agent records a supplier error.
- **Frontend cannot connect:** verify uvicorn is on port 8010 or set `VITE_MULTI_AGENT_API_BASE_URL`, then restart Vite.
- **Authentication:** the Phase 5 frontend client forwards the current application bearer token. FastAPI forwards it to Spring Boot for each analysis, so multiple logged-in users and roles use their own permissions. `MCP_USERNAME` and `MCP_PASSWORD` remain only as a fallback for direct/background workflow calls without a request token.
