"""Private agent API: backend-authenticated, single-use, and without settlement authority."""
import os
import logging
import httpx
from threading import BoundedSemaphore
from uuid import UUID
from threading import Lock
import time
from identity.isolated import compare as compare_identity
from fastapi import FastAPI, Header, HTTPException
from pydantic import BaseModel, Field
from .auth import authenticate
from .provider import investigate
from .tools import BackendTools

app = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)
logger = logging.getLogger("rung.agent")
_SAFE_FAILURE_REASONS = frozenset({
    "model provider is not configured", "investigation limit reached", "investigation budget exceeded",
    "provider response too large", "invalid provider response", "invalid final response",
    "available evidence was not inspected", "unexpected provider stop", "missing tool request",
    "unauthorized tool request", "invalid tool request", "evidence read limit reached",
    "evidence is outside the authorized manifest", "investigation step limit reached",
    "investigation deadline exceeded", "backend tool response too large",
})
_slots = BoundedSemaphore(2)
_identity_slots = BoundedSemaphore(1)
_seen_identity_tokens = {}
_seen_lock = Lock()


class Request(BaseModel):
    runId: UUID
    context: str = Field(max_length=24000)


@app.get("/health")
def health():
    return {"status": "UP"}


@app.post("/internal/analyze")
def analyze(request: Request, authorization: str = Header(default="")):
    if not authorization.startswith("Bearer "):
        raise HTTPException(401, "service credential required")
    token = authorization[7:]
    try:
        authenticate(token, str(request.runId), request.context)
    except PermissionError:
        raise HTTPException(401, "invalid service credential") from None
    if len(request.context.encode("utf-8")) > 24000:
        raise HTTPException(413, "context too large")
    if not _slots.acquire(blocking=False):
        raise HTTPException(429, "agent capacity exceeded")
    stage = "claim"
    try:
        tools = BackendTools(os.getenv("RUNG_BACKEND_INTERNAL_URL", "http://127.0.0.1:8080"), str(request.runId), token)
        tools.claim()
        stage = "investigation"
        result = investigate(request.context, tools)
        return {"recommendationJson": result}
    except Exception as exc:
        # Do not log exception messages or response bodies: they may contain evidence or credentials.
        status = exc.response.status_code if isinstance(exc, httpx.HTTPStatusError) else None
        target = ("provider" if exc.request.url.host == "api.groq.com" else "backend") if isinstance(exc, httpx.HTTPStatusError) else None
        reason = str(exc) if type(exc) in (ValueError, TimeoutError) and str(exc) in _SAFE_FAILURE_REASONS else None
        logger.error("Agent run %s failed at %s: type=%s target=%s status=%s reason=%s",
                     request.runId, stage, type(exc).__name__, target, status, reason)
        raise HTTPException(502, "investigation failed") from None
    finally:
        _slots.release()


class IdentityRequest(BaseModel):
    runId: UUID
    context: str = Field(max_length=2_900_000)


@app.post("/internal/identity/compare")
def identity_compare(request: IdentityRequest, authorization: str = Header(default="")):
    if os.getenv("RUNG_IDENTITY_LOCAL_OCR_ENABLED") != "true":
        raise HTTPException(503, "identity processing is disabled")
    if os.getenv("RUNG_IDENTITY_SYNTHETIC_ONLY") != "true" and os.getenv("RUNG_IDENTITY_SANDBOX_ENFORCED") != "true":
        raise HTTPException(503, "identity worker sandbox is not configured")
    if not authorization.startswith("Bearer "):
        raise HTTPException(401, "service credential required")
    try:
        claims = authenticate(authorization[7:], str(request.runId), request.context, audience="rung-identity")
    except PermissionError:
        raise HTTPException(401, "invalid service credential") from None
    with _seen_lock:
        now = time.time()
        for key, expiry in list(_seen_identity_tokens.items()):
            if expiry <= now:
                del _seen_identity_tokens[key]
        if claims["jti"] in _seen_identity_tokens or len(_seen_identity_tokens) >= 1000:
            raise HTTPException(409, "identity request already used")
        _seen_identity_tokens[claims["jti"]] = claims["exp"]
    if not _identity_slots.acquire(blocking=False):
        raise HTTPException(429, "identity processing capacity exceeded")
    try:
        return compare_identity(request.context)
    except Exception:
        raise HTTPException(502, "local document comparison unavailable") from None
    finally:
        _identity_slots.release()
