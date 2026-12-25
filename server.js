import express from "express";
import cors from "cors";
import helmet from "helmet";
import multer from "multer";
import rateLimit from "express-rate-limit";

const app = express();
const PORT = Number(process.env.PORT || 10000);
const NEURON_BASE = (process.env.NEURONAI_BASE_URL || "https://my.neuronai.uz/api/v1").replace(/\/$/, "");

app.use(helmet());
app.use(cors({ origin: process.env.ALLOWED_ORIGIN || "*" }));
app.use(express.json({ limit: "1mb" }));
app.use(rateLimit({ windowMs: 60_000, limit: 60, standardHeaders: "draft-7", legacyHeaders: false }));

const upload = multer({
  storage: multer.memoryStorage(),
  limits: { fileSize: 25 * 1024 * 1024, files: 1 }
});

function requiredEnv(name) {
  const value = process.env[name];
  if (!value) {
    const error = new Error(`Server configuration missing: ${name}`);
    error.status = 503;
    throw error;
  }
  return value;
}

async function readError(response) {
  const body = await response.text().catch(() => "");
  return body.slice(0, 500) || response.statusText;
}

app.get("/", (_req, res) => {
  res.json({ name: "M.A.R.V.I.S API", status: "online", version: "1.0.0" });
});

app.get("/health", (_req, res) => res.json({ ok: true, service: "marvis-api" }));

// Cohere is the assistant's AI brain.
app.post("/api/chat", async (req, res, next) => {
  try {
    const message = String(req.body?.message || "").trim();
    if (!message) return res.status(400).json({ error: "message_required" });
    if (message.length > 12000) return res.status(413).json({ error: "message_too_long" });

    const response = await fetch("https://api.cohere.com/v2/chat", {
      method: "POST",
      headers: {
        Authorization: `Bearer ${requiredEnv("COHERE_API_KEY")}`,
        "Content-Type": "application/json"
      },
      body: JSON.stringify({
        model: process.env.COHERE_MODEL || "command-r-08-2024",
        messages: [
          {
            role: "system",
            content: "You are M.A.R.V.I.S, a helpful, safe, concise voice assistant. Reply in Uzbek when the user speaks Uzbek. Never claim to have performed a phone action unless the Android app confirms it."
          },
          { role: "user", content: message }
        ]
      })
    });
    if (!response.ok) {
      const detail = await readError(response);
      return res.status(response.status >= 500 ? 502 : response.status)
        .json({ error: "cohere_request_failed", detail });
    }
    const data = await response.json();
    const answer = data.message?.content?.find(part => part.type === "text")?.text;
    if (!answer) return res.status(502).json({ error: "empty_ai_response" });
    res.json({ answer, model: data.model || process.env.COHERE_MODEL || "command-r-08-2024" });
  } catch (error) { next(error); }
});

// NeuronAI STT: multipart audio upload, returns data.text.
app.post("/api/voice/transcribe", upload.single("file"), async (req, res, next) => {
  try {
    if (!req.file) return res.status(400).json({ error: "audio_file_required" });
    const form = new FormData();
    form.append("file", new Blob([req.file.buffer], { type: req.file.mimetype || "audio/webm" }), req.file.originalname || "recording.webm");
    form.append("language", req.body?.language || "uz");

    const response = await fetch(`${NEURON_BASE}/stt/transcribe`, {
      method: "POST",
      headers: { Authorization: `Bearer ${requiredEnv("NEURONAI_API_KEY")}` },
      body: form
    });
    if (!response.ok) return res.status(response.status >= 500 ? 502 : response.status)
      .json({ error: "neuronai_stt_failed", detail: await readError(response) });
    const data = await response.json();
    res.json({ text: data.data?.text || "", language: data.data?.language || req.body?.language || "uz", request_id: data.request_id });
  } catch (error) { next(error); }
});

// NeuronAI TTS: audio bytes are returned directly to the Android client.
app.post("/api/voice/speak", async (req, res, next) => {
  try {
    const text = String(req.body?.text || "").trim();
    if (!text) return res.status(400).json({ error: "text_required" });
    if (text.length > 5000) return res.status(413).json({ error: "text_too_long" });

    const response = await fetch(`${NEURON_BASE}/tts/synthesize`, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${requiredEnv("NEURONAI_API_KEY")}`,
        "Content-Type": "application/json"
      },
      body: JSON.stringify({
        text,
        language: req.body?.language || "uz",
        voice_id: process.env.NEURONAI_VOICE_ID || "kamron",
        quality: "standard",
        format: "mp3"
      })
    });
    if (!response.ok) return res.status(response.status >= 500 ? 502 : response.status)
      .json({ error: "neuronai_tts_failed", detail: await readError(response) });

    res.setHeader("Content-Type", response.headers.get("content-type") || "audio/mpeg");
    res.setHeader("Cache-Control", "no-store");
    const audio = Buffer.from(await response.arrayBuffer());
    res.send(audio);
  } catch (error) { next(error); }
});

// One-call flow: recognized text -> Cohere answer -> NeuronAI audio.
app.post("/api/assistant", async (req, res, next) => {
  try {
    const message = String(req.body?.message || "").trim();
    if (!message) return res.status(400).json({ error: "message_required" });
    if (message.length > 12000) return res.status(413).json({ error: "message_too_long" });

    const aiResponse = await fetch("https://api.cohere.com/v2/chat", {
      method: "POST",
      headers: { Authorization: `Bearer ${requiredEnv("COHERE_API_KEY")}`, "Content-Type": "application/json" },
      body: JSON.stringify({
        model: process.env.COHERE_MODEL || "command-r-08-2024",
        messages: [
          { role: "system", content: "You are M.A.R.V.I.S, a helpful, safe, concise voice assistant. Reply in Uzbek when appropriate. Never claim to have performed a phone action." },
          { role: "user", content: message }
        ]
      })
    });
    if (!aiResponse.ok) return res.status(502).json({ error: "cohere_request_failed", detail: await readError(aiResponse) });
    const aiData = await aiResponse.json();
    const answer = aiData.message?.content?.find(part => part.type === "text")?.text;
    if (!answer) return res.status(502).json({ error: "empty_ai_response" });

    const speechResponse = await fetch(`${NEURON_BASE}/tts/synthesize`, {
      method: "POST",
      headers: { Authorization: `Bearer ${requiredEnv("NEURONAI_API_KEY")}`, "Content-Type": "application/json" },
      body: JSON.stringify({ text: answer, language: "uz", voice_id: process.env.NEURONAI_VOICE_ID || "kamron", quality: "standard", format: "mp3" })
    });
    if (!speechResponse.ok) return res.status(502).json({ error: "neuronai_tts_failed", answer, detail: await readError(speechResponse) });

    const audioBase64 = Buffer.from(await speechResponse.arrayBuffer()).toString("base64");
    res.json({ answer, audio_base64: audioBase64, audio_content_type: speechResponse.headers.get("content-type") || "audio/mpeg" });
  } catch (error) { next(error); }
});

app.use((error, _req, res, _next) => {
  console.error("M.A.R.V.I.S API error:", error.message);
  res.status(error.status || 500).json({ error: error.status === 503 ? error.message : "internal_server_error" });
});

app.listen(PORT, "0.0.0.0", () => console.log(`M.A.R.V.I.S API listening on ${PORT}`));
