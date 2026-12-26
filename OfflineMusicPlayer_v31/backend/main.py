"""Cloud AI Lyrics Backend for OfflineMusicPlayer V31.

Provider-independent transcription API with API-key authentication.

Run locally:
    pip install -r requirements.txt
    LYRICS_BACKEND_API_KEY=dev-key LYRICS_AI_API_KEY=sk-... \
        uvicorn main:app --host 0.0.0.0 --port 8080

Endpoints:
    GET  /health                 -> liveness / readiness probe (public)
    POST /v1/lyrics/transcribe   -> transcribe one vocal chunk (X-API-Key required)
"""
from __future__ import annotations

import base64
import binascii
import hmac
import io
import logging
import os
import time
import wave
from collections import deque
from typing import Deque, Optional

from fastapi import FastAPI, Header, HTTPException, Request
from pydantic import BaseModel, Field

from providers import TranscriptionError, get_provider

logger = logging.getLogger("lyrics_backend")
logging.basicConfig(level=logging.INFO)

APP_VERSION = "1.0.0"
MAX_AUDIO_BYTES = 25 * 1024 * 1024  # 25 MB per chunk
RATE_LIMIT_REQUESTS = int(os.environ.get("LYRICS_RATE_LIMIT", "120"))
RATE_LIMIT_WINDOW_SEC = 60.0

app = FastAPI(title="OfflineMusicPlayer Lyrics AI Backend", version=APP_VERSION)

_requests_by_ip: dict[str, Deque[float]] = {}


def _rate_limit(request: Request) -> None:
    ip = request.client.host if request.client else "unknown"
    now = time.monotonic()
    bucket = _requests_by_ip.setdefault(ip, deque())
    while bucket and now - bucket[0] > RATE_LIMIT_WINDOW_SEC:
        bucket.popleft()
    if len(bucket) >= RATE_LIMIT_REQUESTS:
        raise HTTPException(status_code=429, detail="Rate limit exceeded. Try again shortly.")
    bucket.append(now)


def _expected_api_key() -> str:
    return os.environ.get("LYRICS_BACKEND_API_KEY", "").strip()


def _require_api_key(x_api_key: Optional[str], authorization: Optional[str]) -> None:
    expected = _expected_api_key()
    if not expected:
        # Fail closed: never serve audio transcription to an unauthenticated public endpoint.
        raise HTTPException(
            status_code=503,
            detail="Backend not configured: set LYRICS_BACKEND_API_KEY on the server.",
        )
    supplied = (x_api_key or "").strip()
    if not supplied and authorization:
        parts = authorization.split(" ", 1)
        if len(parts) == 2 and parts[0].lower() == "bearer":
            supplied = parts[1].strip()
    if not supplied or not hmac.compare_digest(supplied, expected):
        raise HTTPException(status_code=401, detail="Invalid or missing API key.")


class TranscribeRequest(BaseModel):
    language: Optional[str] = None
    audioBase64: str = Field(..., min_length=1)


class Word(BaseModel):
    text: str
    startMs: int
    endMs: int


class Line(BaseModel):
    startMs: int
    endMs: int
    text: str
    words: list[Word] = []


class TranscribeResponse(BaseModel):
    language: Optional[str] = None
    confidence: float = 0.0
    lines: list[Line] = []


class HealthResponse(BaseModel):
    status: str
    version: str
    provider: str
    provider_configured: bool
    auth_required: bool


@app.get("/health", response_model=HealthResponse)
def health() -> HealthResponse:
    provider = get_provider()
    return HealthResponse(
        status="ok",
        version=APP_VERSION,
        provider=provider.name,
        provider_configured=provider.is_configured(),
        auth_required=bool(_expected_api_key()),
    )


def _decode_wav(audio_base64: str) -> tuple[bytes, int]:
    try:
        raw = base64.b64decode(audio_base64, validate=False)
    except (binascii.Error, ValueError) as exc:
        raise HTTPException(status_code=400, detail="audioBase64 is not valid base64") from exc
    if len(raw) > MAX_AUDIO_BYTES:
        raise HTTPException(status_code=413, detail="Audio chunk too large")
    try:
        with wave.open(io.BytesIO(raw), "rb") as wav:
            if wav.getnchannels() != 1 or wav.getsampwidth() != 2:
                raise HTTPException(
                    status_code=400, detail="Expected mono 16-bit PCM WAV audio"
                )
            frames = wav.readframes(wav.getnframes())
            rate = wav.getframerate()
    except wave.Error as exc:
        raise HTTPException(status_code=400, detail=f"Invalid WAV payload: {exc}") from exc
    if not frames or rate <= 0:
        raise HTTPException(status_code=400, detail="Empty audio chunk")
    return frames, rate


@app.post("/v1/lyrics/transcribe", response_model=TranscribeResponse)
def transcribe(
    request: Request,
    body: TranscribeRequest,
    x_api_key: Optional[str] = Header(default=None, alias="X-API-Key"),
    authorization: Optional[str] = Header(default=None),
) -> TranscribeResponse:
    _rate_limit(request)
    _require_api_key(x_api_key, authorization)

    pcm, rate = _decode_wav(body.audioBase64)
    provider = get_provider()
    if not provider.is_configured():
        raise HTTPException(
            status_code=503,
            detail="Transcription provider not configured (set LYRICS_AI_API_KEY on the server).",
        )
    try:
        result = provider.transcribe(pcm, rate, body.language)
    except TranscriptionError as exc:
        logger.warning("provider error: %s", exc)
        raise HTTPException(status_code=502, detail=str(exc)) from exc

    return TranscribeResponse(
        language=result.language or body.language,
        confidence=result.confidence,
        lines=[
            Line(
                startMs=line.start_ms,
                endMs=line.end_ms,
                text=line.text,
                words=[Word(text=w.text, startMs=w.start_ms, endMs=w.end_ms) for w in line.words],
            )
            for line in result.lines
        ],
    )
