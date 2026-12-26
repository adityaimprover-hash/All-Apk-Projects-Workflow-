import base64
import io
import os
import wave

import pytest
from fastapi.testclient import TestClient

import main
from main import app

client = TestClient(app)

API_KEY = "test-backend-key"


def _wav_b64(seconds: float = 0.5, rate: int = 16000) -> str:
    frames = int(seconds * rate)
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(b"\x00\x01" * frames)
    return base64.b64encode(buf.getvalue()).decode()


@pytest.fixture(autouse=True)
def env(monkeypatch):
    monkeypatch.setenv("LYRICS_BACKEND_API_KEY", API_KEY)
    monkeypatch.setenv("LYRICS_AI_PROVIDER", "echo-test")
    yield


def test_health_is_public_and_reports_status():
    r = client.get("/health")
    assert r.status_code == 200
    body = r.json()
    assert body["status"] == "ok"
    assert body["version"]
    assert body["auth_required"] is True
    assert body["provider"] == "echo-test"


def test_transcribe_requires_api_key():
    r = client.post("/v1/lyrics/transcribe", json={"audioBase64": _wav_b64()})
    assert r.status_code == 401


def test_transcribe_rejects_wrong_api_key():
    r = client.post(
        "/v1/lyrics/transcribe",
        json={"audioBase64": _wav_b64()},
        headers={"X-API-Key": "nope"},
    )
    assert r.status_code == 401


def test_transcribe_returns_lines_and_words():
    r = client.post(
        "/v1/lyrics/transcribe",
        json={"language": "en", "audioBase64": _wav_b64(1.0)},
        headers={"X-API-Key": API_KEY},
    )
    assert r.status_code == 200
    body = r.json()
    assert body["language"] == "en"
    assert body["confidence"] > 0
    assert len(body["lines"]) == 1
    line = body["lines"][0]
    assert line["text"] == "test line"
    assert len(line["words"]) == 2
    assert line["words"][0]["text"] == "test"
    assert line["words"][0]["startMs"] == 0
    assert line["words"][1]["startMs"] >= line["words"][0]["startMs"]


def test_transcribe_rejects_invalid_base64():
    r = client.post(
        "/v1/lyrics/transcribe",
        json={"audioBase64": "!!!not-base64!!!"},
        headers={"X-API-Key": API_KEY},
    )
    assert r.status_code == 400


def test_transcribe_rejects_non_wav_payload():
    r = client.post(
        "/v1/lyrics/transcribe",
        json={"audioBase64": base64.b64encode(b"not a wav file").decode()},
        headers={"X-API-Key": API_KEY},
    )
    assert r.status_code == 400


def test_transcribe_503_when_backend_key_not_configured(monkeypatch):
    monkeypatch.delenv("LYRICS_BACKEND_API_KEY", raising=False)
    r = client.post(
        "/v1/lyrics/transcribe",
        json={"audioBase64": _wav_b64()},
        headers={"X-API-Key": "anything"},
    )
    assert r.status_code == 503


def test_bearer_auth_also_accepted():
    r = client.post(
        "/v1/lyrics/transcribe",
        json={"audioBase64": _wav_b64()},
        headers={"Authorization": f"Bearer {API_KEY}"},
    )
    assert r.status_code == 200


def test_whisper_payload_parser_builds_word_timestamps():
    from providers import _parse_whisper_payload

    payload = {
        "language": "english",
        "segments": [
            {
                "start": 1.2,
                "end": 3.4,
                "text": " Hello world",
                "avg_logprob": -0.2,
                "words": [
                    {"word": " Hello", "start": 1.2, "end": 2.2},
                    {"word": " world", "start": 2.2, "end": 3.4},
                ],
            }
        ],
    }
    res = _parse_whisper_payload(payload, None)
    assert res.language == "english"
    assert 0.7 < res.confidence <= 1.0
    assert len(res.lines) == 1
    assert res.lines[0].start_ms == 1200
    assert res.lines[0].end_ms == 3400
    assert [w.text for w in res.lines[0].words] == ["Hello", "world"]
    assert res.lines[0].words[0].start_ms == 1200
    assert res.lines[0].words[1].end_ms == 3400
