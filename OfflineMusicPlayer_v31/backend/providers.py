"""Transcription provider abstraction.

The Android app never talks to a provider directly; this backend owns the
provider credentials (LYRICS_AI_API_KEY). Swap the provider by setting
LYRICS_AI_PROVIDER / LYRICS_AI_ENDPOINT / LYRICS_AI_MODEL.
"""
from __future__ import annotations

import io
import json
import math
import os
import urllib.error
import urllib.request
import wave
from dataclasses import dataclass, field
from typing import List, Optional


class TranscriptionError(RuntimeError):
    """Raised when the upstream transcription provider fails."""


@dataclass
class Word:
    text: str
    start_ms: int
    end_ms: int


@dataclass
class Line:
    start_ms: int
    end_ms: int
    text: str
    words: List[Word] = field(default_factory=list)


@dataclass
class ProviderResult:
    language: Optional[str]
    confidence: float
    lines: List[Line]


class TranscriptionProvider:
    name = "base"

    def is_configured(self) -> bool:  # pragma: no cover - interface
        raise NotImplementedError

    def transcribe(self, pcm: bytes, rate: int, language: Optional[str]) -> ProviderResult:
        raise NotImplementedError


def _pcm_to_wav(pcm: bytes, rate: int) -> bytes:
    out = io.BytesIO()
    with wave.open(out, "wb") as wav:
        wav.setnchannels(1)
        wav.setsampwidth(2)
        wav.setframerate(rate)
        wav.writeframes(pcm)
    return out.getvalue()


class WhisperCompatibleProvider(TranscriptionProvider):
    """OpenAI-compatible /v1/audio/transcriptions provider with word timestamps.

    Works with OpenAI Whisper and any compatible endpoint (Groq Whisper,
    self-hosted faster-whisper server, etc.).
    """

    name = "openai-whisper"

    def __init__(self) -> None:
        self.endpoint = os.environ.get(
            "LYRICS_AI_ENDPOINT", "https://api.openai.com/v1/audio/transcriptions"
        )
        self.model = os.environ.get("LYRICS_AI_MODEL", "whisper-1")
        self.api_key = os.environ.get("LYRICS_AI_API_KEY", "").strip()
        self.timeout = float(os.environ.get("LYRICS_AI_TIMEOUT", "60"))

    def is_configured(self) -> bool:
        return bool(self.api_key)

    def transcribe(self, pcm: bytes, rate: int, language: Optional[str]) -> ProviderResult:
        boundary = "----offlinemusicplayerlyrics"
        body = io.BytesIO()
        body.write(f"--{boundary}\r\n".encode())
        body.write(b'Content-Disposition: form-data; name="file"; filename="chunk.wav"\r\n')
        body.write(b"Content-Type: audio/wav\r\n\r\n")
        body.write(_pcm_to_wav(pcm, rate))
        body.write(b"\r\n")
        for field_name, value in (
            ("model", self.model),
            ("response_format", "verbose_json"),
            ("timestamp_granularities[]", "word"),
            ("timestamp_granularities[]", "segment"),
        ):
            body.write(f"--{boundary}\r\n".encode())
            body.write(
                f'Content-Disposition: form-data; name="{field_name}"\r\n\r\n'.encode()
            )
            body.write(value.encode())
            body.write(b"\r\n")
        if language:
            body.write(f"--{boundary}\r\n".encode())
            body.write(b'Content-Disposition: form-data; name="language"\r\n\r\n')
            body.write(language.encode())
            body.write(b"\r\n")
        body.write(f"--{boundary}--\r\n".encode())

        req = urllib.request.Request(
            self.endpoint,
            data=body.getvalue(),
            headers={
                "Authorization": f"Bearer {self.api_key}",
                "Content-Type": f"multipart/form-data; boundary={boundary}",
            },
        )
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                payload = json.loads(resp.read().decode("utf-8"))
        except urllib.error.HTTPError as exc:
            detail = exc.read().decode("utf-8", "ignore")[:300]
            raise TranscriptionError(f"provider HTTP {exc.code}: {detail}") from exc
        except Exception as exc:  # network errors, bad JSON
            raise TranscriptionError(f"provider request failed: {exc}") from exc

        return _parse_whisper_payload(payload, language)


def _parse_whisper_payload(payload: dict, language: Optional[str]) -> ProviderResult:
    segments = payload.get("segments") or []
    lines: List[Line] = []
    logprob_sum = 0.0
    logprob_count = 0
    for seg in segments:
        start_ms = int(round(float(seg.get("start", 0.0)) * 1000))
        end_ms = int(round(float(seg.get("end", 0.0)) * 1000))
        text = (seg.get("text") or "").strip()
        words: List[Word] = []
        for w in seg.get("words") or []:
            wt = (w.get("word") or "").strip()
            if not wt:
                continue
            ws = int(round(float(w.get("start", seg.get("start", 0.0))) * 1000))
            we = int(round(float(w.get("end", seg.get("end", 0.0))) * 1000))
            words.append(Word(text=wt, start_ms=ws, end_ms=max(we, ws + 1)))
        if text:
            lines.append(Line(start_ms=start_ms, end_ms=max(end_ms, start_ms + 1), text=text, words=words))
        if "avg_logprob" in seg:
            try:
                logprob_sum += float(seg["avg_logprob"])
                logprob_count += 1
            except (TypeError, ValueError):
                pass

    if logprob_count:
        # avg_logprob is natural-log probability of the segment; exp() -> 0..1 confidence.
        confidence = float(min(1.0, max(0.0, math.exp(logprob_sum / logprob_count))))
    else:
        confidence = 0.9 if lines else 0.0

    return ProviderResult(
        language=payload.get("language") or language,
        confidence=confidence,
        lines=lines,
    )


class EchoProvider(TranscriptionProvider):
    """Deterministic provider used by tests and local smoke checks (no network)."""

    name = "echo-test"

    def is_configured(self) -> bool:
        return True

    def transcribe(self, pcm: bytes, rate: int, language: Optional[str]) -> ProviderResult:
        duration_ms = int(len(pcm) / 2 / max(rate, 1) * 1000)
        text = "test line"
        return ProviderResult(
            language=language or "en",
            confidence=0.95,
            lines=[
                Line(
                    start_ms=0,
                    end_ms=duration_ms,
                    text=text,
                    words=[
                        Word(text="test", start_ms=0, end_ms=duration_ms // 2),
                        Word(text="line", start_ms=duration_ms // 2, end_ms=duration_ms),
                    ],
                )
            ],
        )


def get_provider() -> TranscriptionProvider:
    name = os.environ.get("LYRICS_AI_PROVIDER", "openai-whisper").strip().lower()
    if name == "echo-test":
        return EchoProvider()
    return WhisperCompatibleProvider()
