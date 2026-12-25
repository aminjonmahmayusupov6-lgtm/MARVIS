# M.A.R.V.I.S

Uzbek-first voice assistant.

## Architecture

- **Cohere** generates assistant responses.
- **NeuronAI** handles speech-to-text (STT) and text-to-speech (TTS).
- **Android** provides the microphone and voice interface.
- **Render** hosts the API backend.

## Repository layout

- `server.js` — Node.js API.
- `android/` — native Android Studio project source.
- `render.yaml` — Render Blueprint configuration.

## Render environment variables

Set these in the Render service's Environment tab. Never commit API keys to GitHub.

- `COHERE_API_KEY`
- `NEURONAI_API_KEY`

Optional:
- `COHERE_MODEL` (default: `command-r-08-2024`)
- `NEURONAI_BASE_URL` (default: `https://my.neuronai.uz/api/v1`)
- `NEURONAI_VOICE_ID` (default: `kamron`)

## Local backend development

Requires Node.js 20+.

```bash
npm install
cp .env.example .env
npm start
```

## Android app

Open the `android` folder in Android Studio. The first version uses push-to-talk: the app requests microphone permission, visibly records only after the user taps the button, sends audio for transcription, asks Cohere for a response, and plays NeuronAI speech.

The Android client points to `https://marvis-api.onrender.com`. Change `apiBase` in `MainActivity.kt` if the Render service URL changes.

## API

- `GET /health` — health check.
- `POST /api/chat` — JSON `{ "message": "Salom" }`, returns an answer.
- `POST /api/voice/transcribe` — multipart form with audio field `file` and optional `language` (default `uz`).
- `POST /api/voice/speak` — JSON `{ "text": "Salom", "language": "uz" }`, returns MP3 audio.
- `POST /api/assistant` — JSON `{ "message": "Salom" }`, returns text and base64 MP3.

## Safety and testing

The app does not run an always-on microphone. It does not silently send messages, make purchases, or change security settings. Any future consequential phone action must be shown to the user and confirmed. The Android source still needs to be built and tested on a physical device.
