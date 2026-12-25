# M.A.R.V.I.S

Uzbek-first voice assistant backend.

## Architecture

- **Cohere** generates assistant responses.
- **NeuronAI** handles speech-to-text (STT) and text-to-speech (TTS).
- **Android** is the client; **Render** hosts this API.

## Render environment variables

Set these in the Render service's Environment tab. Never commit API keys to GitHub.

- `COHERE_API_KEY`
- `NEURONAI_API_KEY`

Optional:
- `COHERE_MODEL` (default: `command-r-08-2024`)
- `NEURONAI_BASE_URL` (default: `https://my.neuronai.uz/api/v1`)
- `NEURONAI_VOICE_ID` (default: `kamron`)

## Local development

Requires Node.js 20+.

```bash
npm install
cp .env.example .env
npm start
```

## API

- `GET /health` — health check.
- `POST /api/chat` — JSON `{ "message": "Salom" }`, returns an answer.
- `POST /api/voice/transcribe` — multipart form with audio field `file` and optional `language` (default `uz`).
- `POST /api/voice/speak` — JSON `{ "text": "Salom", "language": "uz" }`, returns MP3 audio.
- `POST /api/assistant` — JSON `{ "message": "Salom" }`, returns text and base64 MP3.

## Safety

The backend does not silently control Android settings or perform consequential device actions. The Android client should request microphone permission only when needed, visibly indicate recording, and ask for confirmation before consequential actions.

## Project status

The initial API backend and Render configuration are in this repository. The native Android client is the next development stage and still needs device testing.
