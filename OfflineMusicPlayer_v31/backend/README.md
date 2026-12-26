# Cloud AI Lyrics Backend — OfflineMusicPlayer V31

Provider-independent transcription API used by the Android app's Hybrid AI lyrics engine.

- FastAPI (Python 3.12), no database required
- API-key authentication (`X-API-Key` header)
- `/health` liveness probe (public, no auth)
- Word-level timestamps from a Whisper-compatible provider

---

## 1. API endpoints

### `GET /health` (public)

```json
{
  "status": "ok",
  "version": "1.0.0",
  "provider": "openai-whisper",
  "provider_configured": true,
  "auth_required": true
}
```

Use this URL in the app's **Settings → Automatic Lyrics → Test connection** button
(the app calls `{baseUrl}/health`).

### `POST /v1/lyrics/transcribe` (auth required)

Headers:

| Header | Value |
|---|---|
| `Content-Type` | `application/json` |
| `X-API-Key` | the value of `LYRICS_BACKEND_API_KEY` (or `Authorization: Bearer <key>`) |

Request body:

```json
{
  "language": "en",
  "audioBase64": "<base64 of mono 16-bit PCM WAV chunk>"
}
```

Response:

```json
{
  "language": "en",
  "confidence": 0.91,
  "lines": [
    {
      "startMs": 1200,
      "endMs": 3400,
      "text": "Hello world",
      "words": [
        { "text": "Hello", "startMs": 1200, "endMs": 2200 },
        { "text": "world", "startMs": 2200, "endMs": 3400 }
      ]
    }
  ]
}
```

`startMs`/`endMs` are relative to the start of the uploaded chunk; the Android
`AILyricsTranscriptionEngine` adds the chunk offset when merging chunks.

Error responses: `401` bad/missing API key, `400` invalid base64/WAV,
`413` chunk too large, `429` rate limit, `502` provider error, `503` server not configured.

### OpenAPI docs

`GET /docs` (Swagger UI) and `GET /openapi.json` are served automatically.

---

## 2. Environment variables (secure authentication configuration)

| Variable | Required | Purpose |
|---|---|---|
| `LYRICS_BACKEND_API_KEY` | **yes** | Shared secret the Android app must send as `X-API-Key`. Generate with `python -c "import secrets; print(secrets.token_urlsafe(32))"`. If unset the transcribe endpoint fails closed with `503`. |
| `LYRICS_AI_API_KEY` | **yes** | Transcription provider key (server-side only — never in the APK). |
| `LYRICS_AI_ENDPOINT` | no | Provider URL, default `https://api.openai.com/v1/audio/transcriptions` (any Whisper-compatible endpoint works, e.g. Groq). |
| `LYRICS_AI_MODEL` | no | Default `whisper-1`. |
| `LYRICS_AI_PROVIDER` | no | `openai-whisper` (default) or `echo-test` (deterministic, no network — for smoke tests). |
| `LYRICS_AI_TIMEOUT` | no | Provider timeout seconds, default `60`. |
| `LYRICS_RATE_LIMIT` | no | Requests per minute per IP, default `120`. |

Security notes:
- The backend never returns or logs provider keys.
- Auth comparison uses `hmac.compare_digest` (constant-time).
- Request size is capped at 25 MB per chunk; rate limit is per client IP.
- Run behind HTTPS (all deploy options below give you an `https://` URL).

---

## 3. Run locally

```bash
cd OfflineMusicPlayer_v31/backend
python -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt

export LYRICS_BACKEND_API_KEY=dev-key
export LYRICS_AI_PROVIDER=echo-test          # no provider key needed for a smoke test
uvicorn main:app --host 0.0.0.0 --port 8080

curl http://127.0.0.1:8080/health
```

For real transcription set `LYRICS_AI_PROVIDER=openai-whisper` and `LYRICS_AI_API_KEY=sk-...`.

## 4. Tests

```bash
pip install -r requirements-dev.txt
python -m pytest tests -q      # 9 tests: auth, health, validation, word timestamps
```

---

## 5. Deployment (get an HTTPS URL)

All options below produce a public `https://` URL that you paste into
**Settings → Automatic Lyrics → Lyrics AI backend URL**.

### Option A — Render (blueprint, ~2 minutes)

1. Push this repository to GitHub (already done).
2. Render dashboard → **New → Blueprint** → pick the repo → it reads `backend/render.yaml`.
3. Set the two secret env vars in the dashboard: `LYRICS_BACKEND_API_KEY`, `LYRICS_AI_API_KEY`.
4. Deploy. Your URL: `https://<service-name>.onrender.com`.
5. Check: `curl https://<service-name>.onrender.com/health`.

### Option B — Fly.io

```bash
cd OfflineMusicPlayer_v31/backend
fly launch --no-deploy            # accepts fly.toml
fly secrets set LYRICS_BACKEND_API_KEY=... LYRICS_AI_API_KEY=...
fly deploy
# URL: https://offline-musicplayer-lyrics-ai.fly.dev
```

### Option C — Railway / Heroku-style (Procfile)

Create a service from the repo, set root directory `OfflineMusicPlayer_v31/backend`,
add the env vars; Railway detects `Procfile` and the `$PORT` variable automatically.

### Option D — Any VPS with Docker

```bash
docker build -t lyrics-backend .
docker run -d -p 8080:8080 \
  -e LYRICS_BACKEND_API_KEY=... -e LYRICS_AI_API_KEY=... \
  lyrics-backend
# put nginx/Caddy in front for HTTPS
```

### After deploy — app side

1. **Settings → Automatic Lyrics → Lyrics AI backend URL**: `https://<your-host>`
2. **Lyrics AI API key**: the same value as `LYRICS_BACKEND_API_KEY`
3. Toggle **Allow cloud transcription** ON
4. Tap **Test connection** → expect “Backend healthy • provider: …”
5. Play a song that has no online lyrics → the app analyses vocal activity,
   uploads short WAV chunks, and shows the transcribed lyrics with word highlight.

---

## 6. How the Android app calls this backend

`SecureLyricsApiClient.transcribeChunk()` → `POST {baseUrl}/v1/lyrics/transcribe`
with `X-API-Key` and JSON `{language, audioBase64}`.
`AILyricsTranscriptionEngine` plans ≤20 s chunks from detected vocal segments
(with 1.5 s overlap), merges lines, de-duplicates overlap, and stores the result in
the Room `lyrics` table via `LyricsCacheManager`.
