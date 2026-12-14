package com.example.data.voice

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import org.json.JSONObject

data class CsmServerResult(
    val audioBytes: ByteArray? = null,
    val mimeType: String = "audio/wav",
    val httpCode: Int = 0,
    val errorMessage: String? = null,
)

/**
 * Connects Maya directly to a user-hosted Sesame CSM-1B Hindi TTS Colab / FastAPI endpoint.
 * Uses Android's built-in HttpURLConnection (zero extra APK dependencies) with strict URL validation.
 */
object SesameCsmColabHelper {

    const val UNSLOTH_COLAB_URL =
        "https://colab.research.google.com/github/unslothai/notebooks/blob/main/nb/Sesame_CSM_(1B)-TTS.ipynb"

    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 22_000
    private const val MAX_RESPONSE_BYTES = 12 * 1024 * 1024 // 12 MB cap

    /**
     * Validates and normalizes a user-entered Colab / tunnel URL into a safe `.../tts` endpoint.
     */
    fun normalizeEndpointUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "https" && scheme != "http") return null
        val host = uri.host?.trim().orEmpty()
        if (host.isBlank()) return null

        val cleanBase = withScheme.trimEnd('/')
        return if (cleanBase.endsWith("/tts", ignoreCase = true)) {
            cleanBase
        } else {
            "$cleanBase/tts"
        }
    }

    fun synthesize(
        endpointUrl: String,
        text: String,
        languageCode: String,
    ): CsmServerResult {
        var conn: HttpURLConnection? = null
        return try {
            val payload = JSONObject().apply {
                put("text", text)
                put("language", languageCode)
                put("speaker_id", 0)
            }.toString().toByteArray(Charsets.UTF_8)

            conn = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                doInput = true
                useCaches = false
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "audio/wav, audio/mpeg, application/octet-stream")
                setFixedLengthStreamingMode(payload.size)
            }
            conn.outputStream.use { it.write(payload) }

            val code = conn.responseCode
            val contentType = conn.contentType.orEmpty().ifBlank { "audio/wav" }
            if (code !in 200..299) {
                val errBody = runCatching {
                    conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(240) }
                }.getOrNull().orEmpty()
                return CsmServerResult(
                    httpCode = code,
                    errorMessage = "HTTP $code ${errBody.ifBlank { conn.responseMessage.orEmpty() }}".trim(),
                )
            }

            val out = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buf = ByteArray(16_384)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_RESPONSE_BYTES) {
                        return CsmServerResult(httpCode = code, errorMessage = "Audio payload too large")
                    }
                    out.write(buf, 0, read)
                }
            }
            val bytes = out.toByteArray()
            if (bytes.size < 512) {
                CsmServerResult(httpCode = code, errorMessage = "Empty audio from CSM-1B server")
            } else {
                CsmServerResult(
                    audioBytes = bytes,
                    mimeType = contentType,
                    httpCode = code,
                )
            }
        } catch (e: Exception) {
            CsmServerResult(errorMessage = e.localizedMessage ?: e.javaClass.simpleName)
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    /**
     * Ready-to-paste single Colab cell for the Unsloth Sesame CSM-1B notebook:
     * 1. Uses your fine-tuned Hindi CSM-1B model (or loads namankhurpia/csm-1b-hindi-lora automatically).
     * 2. Plays a Hindi audio preview right inside Colab so you can listen first.
     * 3. Starts a free Cloudflare Tunnel /tts server URL you can paste directly into Maya.
     */
    const val HINDI_COLAB_SERVER_SCRIPT: String = """# === Maya Hindi Sesame CSM-1B Preview + Live Server Cell ===
# Run this cell in Google Colab (T4 GPU) after fine-tuning your Hindi CSM-1B voice
# OR standalone to auto-load the Hindi CSM-1B LoRA and listen first!
!pip -q install fastapi uvicorn soundfile peft transformers accelerate
!wget -q https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-amd64 -O /usr/local/bin/cloudflared && chmod +x /usr/local/bin/cloudflared

import io, re, subprocess, threading, time, torch, soundfile as sf
from IPython.display import Audio, display
from fastapi import FastAPI
from fastapi.responses import Response
from pydantic import BaseModel
import uvicorn

# Reuse your fine-tuned Unsloth CSM-1B model if already in memory; otherwise load Hindi LoRA
if "model" not in globals() or "processor" not in globals():
    from transformers import AutoProcessor, CsmForConditionalGeneration
    from peft import PeftModel
    BASE_ID = "sesame/csm-1b"
    HINDI_LORA = "namankhurpia/csm-1b-hindi-lora"
    base = CsmForConditionalGeneration.from_pretrained(BASE_ID, torch_dtype=torch.float16, device_map="auto")
    model = PeftModel.from_pretrained(base, HINDI_LORA).merge_and_unload().eval()
    processor = AutoProcessor.from_pretrained(BASE_ID)

def synthesize_hindi_wav(text: str, speaker_id: int = 0) -> bytes:
    conversation = [{"role": str(speaker_id), "content": [{"type": "text", "text": text}]}]
    inputs = processor.apply_chat_template(conversation, tokenize=True, return_dict=True)
    inputs = {k: v.to(model.device) for k, v in inputs.items() if hasattr(v, "to")}
    with torch.inference_mode():
        audio = model.generate(**inputs, max_new_tokens=260, output_audio=True)
    wav = audio[0].detach().float().cpu().numpy() if isinstance(audio, (list, tuple)) else audio.detach().float().cpu().numpy()
    buf = io.BytesIO()
    sf.write(buf, wav.squeeze(), 24000, format="WAV", subtype="PCM_16")
    return buf.getvalue()

# 1) Listen to your Hindi sample right here in Colab first!
sample_wav = synthesize_hindi_wav("नमस्ते सर! मैं माया बोल रही हूँ, मेरी नई हिंदी आवाज़ आपको कैसी लग रही है?")
display(Audio(sample_wav, rate=24000))

# 2) Start live /tts server for the Maya Android app
app = FastAPI()
class TtsReq(BaseModel):
    text: str
    language: str = "hi-IN"
    speaker_id: int = 0

@app.post("/tts")
def tts(req: TtsReq):
    return Response(content=synthesize_hindi_wav(req.text, req.speaker_id), media_type="audio/wav")

threading.Thread(target=lambda: uvicorn.run(app, host="127.0.0.1", port=8000, log_level="warning"), daemon=True).start()
time.sleep(2)
tunnel = subprocess.Popen(["cloudflared", "tunnel", "--url", "http://127.0.0.1:8000"], stderr=subprocess.PIPE, text=True)
for line in tunnel.stderr:
    m = re.search(r"https://[a-z0-9-]+\.trycloudflare\.com", line)
    if m:
        print("\n>>> PASTE THIS URL IN MAYA -> Settings -> Voice Engine -> Sesame CSM-1B:\n", m.group(0))
        break
"""
}
