package com.example.voice.offline

import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File

sealed interface EngineInitResult {
    data object Ready : EngineInitResult
    data class Blocked(val reason: String) : EngineInitResult
}

/**
 * Real Sherpa-ONNX v2.0.1 engine bridge (Apache-2.0).
 *
 * Wraps the ACTUAL native classes bundled via `com.github.k2-fsa:sherpa-onnx:v2.0.1`:
 * - [OfflineRecognizer] (Whisper multilingual Hindi + English STT)
 * - [OfflineTts] (Piper/VITS Hindi & English TTS)
 * - [Vad] (Silero VAD speech start/end detection)
 * - [KeywordSpotter] (Zipformer wake-word detection)
 *
 * Guarantees:
 * - Never fakes inference or returns dummy audio.
 * - Verifies exact model files & SHA-256 via [OfflineVoiceModelManager] before initializing.
 * - Releases native memory cleanly on [release].
 */
class SherpaOnnxOfflineEngine(
    private val modelManager: OfflineVoiceModelManager,
) {
    private var recognizer: OfflineRecognizer? = null
    private var tts: OfflineTts? = null
    private var vad: Vad? = null
    private var kws: KeywordSpotter? = null

    fun initializeStt(spec: OfflineModelSpec = OfflineVoiceModelCatalog.WhisperSmallStt): EngineInitResult {
        val status = modelManager.checkModelStatus(spec)
        if (status !is OfflineModelAvailability.Ready) {
            return EngineInitResult.Blocked(formatStatus(status))
        }
        return runCatching {
            val dir = File(status.directoryPath)
            val encoderName = spec.requiredFiles.firstOrNull { it.contains("encoder") } ?: "tiny-encoder.int8.onnx"
            val decoderName = spec.requiredFiles.firstOrNull { it.contains("decoder") } ?: "tiny-decoder.int8.onnx"
            val tokensName = spec.requiredFiles.firstOrNull { it.contains("tokens") } ?: "tiny-tokens.txt"
            val config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = 16_000, featureDim = 80),
                modelConfig = OfflineModelConfig(
                    whisper = OfflineWhisperModelConfig(
                        encoder = File(dir, encoderName).absolutePath,
                        decoder = File(dir, decoderName).absolutePath,
                        language = "",
                        task = "transcribe",
                    ),
                    tokens = File(dir, tokensName).absolutePath,
                    numThreads = 2,
                    provider = "cpu",
                ),
            )
            recognizer?.release()
            recognizer = OfflineRecognizer(config = config)
            EngineInitResult.Ready
        }.getOrElse { e ->
            Log.w(TAG, "Sherpa STT init failed: ${e.message}")
            EngineInitResult.Blocked("STT init failed: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    fun transcribePcm16k(samples: FloatArray): Result<String> {
        val engine = recognizer ?: return Result.failure(
            IllegalStateException("Offline STT not initialized (Whisper model files missing or not loaded)."),
        )
        return runCatching {
            val stream = engine.createStream()
            stream.acceptWaveform(samples, 16_000)
            engine.decode(stream)
            val text = engine.getResult(stream).text.trim()
            stream.release()
            text
        }
    }

    fun initializeTts(spec: OfflineModelSpec): EngineInitResult {
        val status = modelManager.checkModelStatus(spec)
        if (status !is OfflineModelAvailability.Ready) {
            return EngineInitResult.Blocked(formatStatus(status))
        }
        return runCatching {
            val dir = File(status.directoryPath)
            val espeakDir = File(dir, "espeak-ng-data")
            val onnxName = spec.requiredFiles.firstOrNull { it.endsWith(".onnx") } ?: "model.onnx"
            val tokensName = spec.requiredFiles.firstOrNull { it.contains("tokens") } ?: "tokens.txt"
            val config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = File(dir, onnxName).absolutePath,
                        tokens = File(dir, tokensName).absolutePath,
                        dataDir = if (espeakDir.exists()) espeakDir.absolutePath else "",
                    ),
                    numThreads = 2,
                    provider = "cpu",
                ),
            )
            tts?.release()
            tts = OfflineTts(config = config)
            EngineInitResult.Ready
        }.getOrElse { e ->
            Log.w(TAG, "Sherpa TTS init failed: ${e.message}")
            EngineInitResult.Blocked("TTS init failed: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    fun synthesizeToWav(text: String, outFile: File, speakerId: Int = 0, speed: Float = 1.0f): Result<File> {
        val engine = tts ?: return Result.failure(
            IllegalStateException("Offline TTS not initialized (Piper/VITS model files missing or not loaded)."),
        )
        if (text.isBlank()) return Result.failure(IllegalArgumentException("Cannot synthesize empty text."))
        return runCatching {
            val audio = engine.generate(text = text, sid = speakerId, speed = speed)
            if (audio.samples.isEmpty()) {
                throw IllegalStateException("Sherpa TTS returned empty audio buffer.")
            }
            val saved = audio.save(outFile.absolutePath)
            if (!saved || !outFile.exists() || outFile.length() <= 44L) {
                throw IllegalStateException("Failed saving synthesized WAV to ${outFile.absolutePath}.")
            }
            outFile
        }
    }

    fun initializeVad(spec: OfflineModelSpec = OfflineVoiceModelCatalog.SileroVad): EngineInitResult {
        val status = modelManager.checkModelStatus(spec)
        if (status !is OfflineModelAvailability.Ready) {
            return EngineInitResult.Blocked(formatStatus(status))
        }
        return runCatching {
            val dir = File(status.directoryPath)
            val config = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = File(dir, "silero_vad.onnx").absolutePath,
                    threshold = 0.5f,
                    minSilenceDuration = 0.5f,
                    minSpeechDuration = 0.25f,
                    windowSize = 512,
                ),
                sampleRate = 16_000,
                numThreads = 1,
                provider = "cpu",
            )
            vad?.release()
            vad = Vad(config = config)
            EngineInitResult.Ready
        }.getOrElse { e ->
            Log.w(TAG, "Silero VAD init failed: ${e.message}")
            EngineInitResult.Blocked("VAD init failed: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    fun acceptVadFrame(samples: FloatArray): Result<Boolean> {
        val engine = vad ?: return Result.failure(
            IllegalStateException("Silero VAD not initialized (silero_vad.onnx missing or not loaded)."),
        )
        return runCatching {
            engine.acceptWaveform(samples)
            engine.isSpeechDetected()
        }
    }

    fun initializeWakeWord(spec: OfflineModelSpec = OfflineVoiceModelCatalog.WakeWordKws): EngineInitResult {
        val status = modelManager.checkModelStatus(spec)
        if (status !is OfflineModelAvailability.Ready) {
            return EngineInitResult.Blocked(formatStatus(status))
        }
        return runCatching {
            val dir = File(status.directoryPath)
            val encoderName = spec.requiredFiles.firstOrNull { it.contains("encoder") } ?: "encoder.int8.onnx"
            val decoderName = spec.requiredFiles.firstOrNull { it.contains("decoder") } ?: "decoder.int8.onnx"
            val joinerName = spec.requiredFiles.firstOrNull { it.contains("joiner") } ?: "joiner.int8.onnx"
            val tokensName = spec.requiredFiles.firstOrNull { it.contains("tokens") } ?: "tokens.txt"
            val keywordsName = spec.requiredFiles.firstOrNull { it.contains("keywords") } ?: "keywords.txt"
            val config = KeywordSpotterConfig(
                featConfig = FeatureConfig(sampleRate = 16_000, featureDim = 80),
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = File(dir, encoderName).absolutePath,
                        decoder = File(dir, decoderName).absolutePath,
                        joiner = File(dir, joinerName).absolutePath,
                    ),
                    tokens = File(dir, tokensName).absolutePath,
                    numThreads = 1,
                    provider = "cpu",
                ),
                keywordsFile = File(dir, keywordsName).absolutePath,
            )
            kws?.release()
            kws = KeywordSpotter(config = config)
            EngineInitResult.Ready
        }.getOrElse { e ->
            Log.w(TAG, "Sherpa KWS init failed: ${e.message}")
            EngineInitResult.Blocked("Wake-word init failed: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    fun release() {
        runCatching { recognizer?.release() }
        runCatching { tts?.release() }
        runCatching { vad?.release() }
        runCatching { kws?.release() }
        recognizer = null
        tts = null
        vad = null
        kws = null
    }

    private fun formatStatus(status: OfflineModelAvailability): String = when (status) {
        is OfflineModelAvailability.MissingFiles -> "Missing model files: ${status.missingFiles.joinToString()}"
        is OfflineModelAvailability.CorruptFile -> "Corrupt model file ${status.fileName}: ${status.reason}"
        is OfflineModelAvailability.UnsupportedRuntime -> status.reason
        is OfflineModelAvailability.Ready -> "Ready"
    }

    companion object {
        private const val TAG = "SherpaOnnxOfflineEngine"
    }
}
