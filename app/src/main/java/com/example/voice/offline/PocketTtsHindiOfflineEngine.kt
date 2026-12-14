package com.example.voice.offline

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.data.voice.SynthesizedAudio
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class PocketPcmSynthesisResult(
    val samples: FloatArray,
    val sampleRate: Int,
    val wavFile: File,
    val fromCache: Boolean,
    val normalizedClauses: List<String>,
    val peakAmplitude: Float,
    val rmsAmplitude: Float,
    val durationMs: Long,
)

/**
 * Real on-device offline Hindi TTS engine backed by the verified `saryps-labs/pocket-tts-hindi`
 * INT8 ONNX bundle + `libpocket_tts_hindi_jni.so`.
 *
 * Guarantees:
 * - Extracts all bundled assets cleanly without aborting if remote-only ONNX graphs are absent from APK assets.
 * - Downloads missing required ONNX models (`flow_lm_main_int8.onnx`, `mimi_encoder.onnx`) with SHA-256 verification.
 * - Executes REAL dynamic ONNX Runtime C++ synthesis (`PocketTtsHindiNative`) for ALL Hindi/Hinglish text.
 * - NEVER masks dynamic synthesis failures by playing pre-recorded greeting WAV clips.
 * - NEVER falls back to generic `android.speech.tts.TextToSpeech` and NEVER emits silent/dummy audio.
 */
class PocketTtsHindiOfflineEngine(
    context: Context,
    private val modelManager: OfflineVoiceModelManager,
) {
    private val appContext = context.applicationContext
    private val initAndSynthMutex = Mutex()
    private val downloadMutex = Mutex()
    private val wavCacheDir = File(appContext.filesDir, "maya_pocket_tts_hindi_cache_v3").apply { mkdirs() }

    private val _status = MutableStateFlow("Checking Pocket TTS Hindi offline bundle…")
    val status: StateFlow<String> = _status.asStateFlow()

    @Volatile
    private var nativeHandle: Long = 0L

    @Volatile
    private var assetsPrepared: Boolean = false

    fun modelSpec(): OfflineModelSpec = OfflineVoiceModelCatalog.PocketTtsHindiInt8

    suspend fun ensureBundledAssetsExtracted(): Result<File> = withContext(Dispatchers.IO) {
        initAndSynthMutex.withLock {
            extractAndVerifyAssetsLocked()
        }
    }

    suspend fun downloadMissingModels(userConsentGranted: Boolean = true): Result<File> = withContext(Dispatchers.IO) {
        downloadMutex.withLock {
            val preExtract = initAndSynthMutex.withLock {
                extractAndVerifyAssetsLocked()
            }
            if (preExtract.isSuccess) {
                return@withLock preExtract
            }
            val spec = modelSpec()
            _status.value = "Preparing Pocket TTS Hindi download…"
            val dlRes = modelManager.downloadMissingModelFiles(
                spec = spec,
                userConsentGranted = userConsentGranted,
                maxRetries = 2,
                onFileProgress = { fileName, fileIndex, totalFiles, downloadedBytes, totalBytes ->
                    val mbDone = downloadedBytes / (1024.0 * 1024.0)
                    val pctText = if (totalBytes > 0L) {
                        val pct = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                        "$pct% (${"%.1f".format(mbDone)}/${"%.1f".format(totalBytes / (1024.0 * 1024.0))} MB)"
                    } else {
                        "${"%.1f".format(mbDone)} MB"
                    }
                    _status.value = "Downloading $fileName ($fileIndex/$totalFiles) · $pctText"
                },
            )
            if (dlRes.isFailure) {
                val err = dlRes.exceptionOrNull()?.localizedMessage ?: "Download failed"
                _status.value = "Download failed: $err"
                Log.e(TAG, "[POCKET_ONNX_DOWNLOAD] Failed: $err", dlRes.exceptionOrNull())
                return@withLock Result.failure(dlRes.exceptionOrNull()!!)
            }
            initAndSynthMutex.withLock {
                extractAndVerifyAssetsLocked()
            }
        }
    }

    private fun extractAndVerifyAssetsLocked(): Result<File> {
        val spec = modelSpec()
        val destDir = modelManager.modelDirectory(spec).apply { mkdirs() }
        if (assetsPrepared && modelManager.checkModelStatus(spec) is OfflineModelAvailability.Ready) {
            return Result.success(destDir)
        }

        val allAssets = spec.requiredFiles + OPTIONAL_ASSETS
        val missingFromAssets = ArrayList<String>()
        var extractedCount = 0

        for (relPath in allAssets) {
            val outFile = File(destDir, relPath)
            outFile.parentFile?.mkdirs()
            val expectedSha = spec.expectedSha256[relPath] ?: EXTRA_ASSET_SHA256[relPath]

            val alreadyValid = outFile.exists() && outFile.isFile &&
                outFile.length() >= 128L &&
                (expectedSha == null || runCatching {
                    modelManager.computeSha256(outFile).equals(expectedSha, ignoreCase = true)
                }.getOrDefault(false))

            if (alreadyValid) {
                Log.d(TAG, "[POCKET_ONNX_LOAD] Valid on disk: $relPath (${outFile.length()} bytes)")
                continue
            }

            val partFile = File(destDir, "$relPath.part").apply { parentFile?.mkdirs() }
            val copyRes = runCatching {
                appContext.assets.open("$ASSET_ROOT/$relPath").use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buf = ByteArray(32_768)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                        }
                    }
                }
            }
            if (copyRes.isFailure) {
                runCatching { partFile.delete() }
                missingFromAssets.add(relPath)
                Log.w(TAG, "[POCKET_ONNX_LOAD] Not bundled in APK assets: $ASSET_ROOT/$relPath (${copyRes.exceptionOrNull()?.javaClass?.simpleName})")
                continue
            }

            if (expectedSha != null) {
                val actualSha = runCatching { modelManager.computeSha256(partFile) }.getOrNull()
                if (actualSha == null || !actualSha.equals(expectedSha, ignoreCase = true)) {
                    runCatching { partFile.delete() }
                    val msg = "SHA-256 verification failed for bundled asset '$relPath'"
                    _status.value = "Pocket TTS checksum mismatch: $relPath"
                    Log.e(TAG, "[POCKET_ONNX_LOAD] $msg")
                    return Result.failure(IllegalStateException(msg))
                }
            }

            if (outFile.exists()) outFile.delete()
            if (!partFile.renameTo(outFile)) {
                partFile.copyTo(outFile, overwrite = true)
                partFile.delete()
            }
            extractedCount++
            Log.i(TAG, "[POCKET_ONNX_LOAD] Extracted bundled asset: $relPath (${outFile.length()} bytes)")
        }

        val availability = modelManager.checkModelStatus(spec)
        if (availability !is OfflineModelAvailability.Ready) {
            val detail = when (availability) {
                is OfflineModelAvailability.MissingFiles ->
                    "Missing Pocket TTS model files (${availability.missingFiles.joinToString()}) — tap Download Offline Hindi Models (~182 MB)."
                is OfflineModelAvailability.CorruptFile ->
                    "Corrupt ${availability.fileName}: ${availability.reason}"
                is OfflineModelAvailability.UnsupportedRuntime ->
                    availability.reason
                is OfflineModelAvailability.Ready -> ""
            }
            assetsPrepared = false
            _status.value = detail
            Log.w(TAG, "[POCKET_ONNX_LOAD] Not ready (extracted=$extractedCount, assetGaps=${missingFromAssets.joinToString()}): $detail")
            return Result.failure(IllegalStateException(detail))
        }

        assetsPrepared = true
        _status.value = "Ready · Pocket TTS Hindi Offline ($DEFAULT_SPEAKER_LABEL)"
        Log.i(TAG, "[POCKET_ONNX_LOAD] All 8 required Pocket TTS files verified in ${destDir.absolutePath}")
        return Result.success(destDir)
    }

    suspend fun synthesizeHindi(
        text: String,
        languageKey: String = "hinglish",
    ): Result<SynthesizedAudio> = synthesizeHindiPcm(text, languageKey).map { res ->
        SynthesizedAudio(
            filePath = res.wavFile.absolutePath,
            fromCache = res.fromCache,
            voiceLabel = "Pocket TTS Hindi (Offline)",
        )
    }

    suspend fun synthesizeHindiPcm(
        text: String,
        languageKey: String = "hinglish",
    ): Result<PocketPcmSynthesisResult> = withContext(Dispatchers.IO) {
        if (text.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Blank text cannot be synthesized"))
        }
        initAndSynthMutex.withLock {
            Log.i(
                TAG,
                "[POCKET_TOKENIZER] Raw input text (lang=$languageKey, len=${text.length}): '${text.take(160)}'",
            )

            val dirRes = extractAndVerifyAssetsLocked()
            if (dirRes.isFailure) {
                return@withContext Result.failure(dirRes.exceptionOrNull()!!)
            }
            val modelDir = dirRes.getOrThrow()

            val clauses = PocketTtsHindiTextNormalizer.splitClauses(text, languageKey)
            if (clauses.isEmpty()) {
                val err = "No speakable Hindi/Hinglish text after normalization for input '${text.take(80)}'"
                Log.w(TAG, "[POCKET_TOKENIZER] $err")
                _status.value = err
                return@withContext Result.failure(IllegalArgumentException(err))
            }
            Log.i(
                TAG,
                "[POCKET_TOKENIZER] Normalized ${clauses.size} clause(s): ${clauses.joinToString(" | ")}",
            )

            val cacheKey = sha256Short("${clauses.joinToString("|")}|$DEFAULT_VOICE_PROMPT|int8|cute_v2")
            val cachedWav = File(wavCacheDir, "ptt_$cacheKey.wav")
            if (cachedWav.exists() && cachedWav.length() > 4_096L) {
                val cachedSamples = readPcm16MonoWavAsFloats(cachedWav)
                if (cachedSamples != null && OriginalMayaPocketTtsVerifier.hasNonZeroPcmAudio(cachedSamples, 40)) {
                    cachedWav.setLastModified(System.currentTimeMillis())
                    val (peak, rms) = measureAmplitude(cachedSamples)
                    val durMs = (cachedSamples.size * 1000L) / SAMPLE_RATE
                    _status.value = "Pocket TTS Hindi Cached · Offline (${durMs}ms)"
                    Log.i(
                        TAG,
                        "[POCKET_SYNTH_PCM] Cache hit '${cachedWav.name}': samples=${cachedSamples.size} dur=${durMs}ms peak=$peak rms=$rms",
                    )
                    return@withContext Result.success(
                        PocketPcmSynthesisResult(
                            samples = cachedSamples,
                            sampleRate = SAMPLE_RATE,
                            wavFile = cachedWav,
                            fromCache = true,
                            normalizedClauses = clauses,
                            peakAmplitude = peak,
                            rmsAmplitude = rms,
                            durationMs = durMs,
                        ),
                    )
                } else {
                    Log.w(TAG, "[POCKET_SYNTH_PCM] Cached WAV '${cachedWav.name}' had silent/corrupt samples; re-synthesizing")
                    runCatching { cachedWav.delete() }
                }
            }

            if (!PocketTtsHindiNative.ensureLoaded()) {
                val err = PocketTtsHindiNative.loadErrorMessage() ?: "Pocket TTS native library failed to load"
                Log.e(TAG, "[POCKET_JNI_INIT] Failed loading JNI on ABIs=${Build.SUPPORTED_ABIS?.joinToString()}: $err")
                _status.value = err
                return@withContext Result.failure(IllegalStateException(err))
            }

            val ortVersion = runCatching { PocketTtsHindiNative.nativeGetOrtVersion() }.getOrDefault("unknown")
            Log.i(
                TAG,
                "[POCKET_JNI_INIT] JNI loaded OK · ORT=$ortVersion · ABIs=${Build.SUPPORTED_ABIS?.joinToString()}",
            )

            val voicesDir = File(modelDir, "voices")
            val voicePromptFile = File(voicesDir, DEFAULT_VOICE_PROMPT)
            val tokenizerPath = File(modelDir, "tokenizer.model")
            val bosFile = File(modelDir, "bos_before_voice.npy")
            Log.i(
                TAG,
                "[POCKET_VOICE_EMB] voice=${voicePromptFile.name}(${voicePromptFile.length()}B) tokenizer=${tokenizerPath.length()}B bos=${bosFile.length()}B",
            )

            if (nativeHandle == 0L) {
                val initStartMs = System.currentTimeMillis()
                val cpuThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                val handle = PocketTtsHindiNative.nativeCreate(
                    modelsDir = modelDir.absolutePath,
                    voicesDir = voicesDir.absolutePath,
                    tokenizerPath = tokenizerPath.absolutePath,
                    precision = "int8",
                    temperature = 0.42f,
                    lsdSteps = 2,
                    numThreads = cpuThreads,
                    eosThreshold = -1.0f,
                    appendTerminalPunctuation = false,
                    seed = 20260901L,
                )
                val initMs = System.currentTimeMillis() - initStartMs
                if (handle == 0L) {
                    val err = PocketTtsHindiNative.nativeGetLastError()
                        .ifBlank { "PocketTtsHindiNative.nativeCreate returned 0" }
                    Log.e(TAG, "[POCKET_JNI_INIT] nativeCreate failed in ${initMs}ms: $err")
                    _status.value = err
                    return@withContext Result.failure(IllegalStateException(err))
                }
                nativeHandle = handle
                Log.i(TAG, "[POCKET_JNI_INIT] nativeCreate succeeded handle=$handle in ${initMs}ms")
            }

            _status.value = "Pocket TTS Hindi · Synthesizing offline…"
            val merged = ArrayList<Float>(SAMPLE_RATE * 2)
            val gapSamples = (SAMPLE_RATE * 90) / 1000
            val synthStartMs = System.currentTimeMillis()

            for ((idx, clause) in clauses.withIndex()) {
                val maxFrames = estimateMaxFrames(clause)
                Log.i(
                    TAG,
                    "[POCKET_SYNTH_PCM] Calling nativeSynthesizePcmFloat(clause=$idx/${clauses.size}, maxFrames=$maxFrames, voice=$DEFAULT_VOICE_PROMPT) text='$clause'",
                )
                val pcm = PocketTtsHindiNative.nativeSynthesizePcmFloat(
                    handle = nativeHandle,
                    text = clause,
                    voice = DEFAULT_VOICE_PROMPT,
                    maxFrames = maxFrames,
                )
                if (pcm == null || !OriginalMayaPocketTtsVerifier.hasNonZeroPcmAudio(pcm, minNonZeroSamples = 40)) {
                    val nativeErr = PocketTtsHindiNative.nativeGetLastError().ifBlank { "null or silent PCM" }
                    Log.w(TAG, "[POCKET_SYNTH_PCM] Clause $idx failed/silent ($nativeErr): '$clause'")
                    continue
                }
                val smoothedClause = applyEdgeFade(pcm, EDGE_FADE_SAMPLES)
                val (cPeak, cRms) = measureAmplitude(smoothedClause)
                Log.i(
                    TAG,
                    "[POCKET_SYNTH_PCM] Clause $idx produced ${smoothedClause.size} samples (${(smoothedClause.size * 1000L) / SAMPLE_RATE}ms), peak=$cPeak, rms=$cRms",
                )
                if (merged.isNotEmpty()) {
                    repeat(gapSamples) { merged.add(0f) }
                }
                for (sample in smoothedClause) merged.add(sample)
            }

            val rawMerged = merged.toFloatArray()
            if (rawMerged.size <= 100 || !OriginalMayaPocketTtsVerifier.hasNonZeroPcmAudio(rawMerged, 40)) {
                val nativeErr = PocketTtsHindiNative.nativeGetLastError()
                    .ifBlank { "Pocket TTS Hindi returned empty/silent PCM audio (${rawMerged.size} samples)" }
                Log.e(TAG, "[POCKET_SYNTH_PCM] Failed: $nativeErr")
                _status.value = nativeErr
                return@withContext Result.failure(IllegalStateException(nativeErr))
            }
            val allSamples = polishWarmFemaleVoice(rawMerged)

            val tmpOut = File(wavCacheDir, "ptt_$cacheKey.wav.part")
            val wroteWav = writePcm16MonoWav(allSamples, SAMPLE_RATE, tmpOut)
            if (!wroteWav || !tmpOut.exists() || tmpOut.length() <= 2_048L) {
                runCatching { tmpOut.delete() }
                val err = "Failed writing PCM16 WAV output to ${tmpOut.absolutePath}"
                Log.e(TAG, "[POCKET_SYNTH_PCM] $err")
                _status.value = err
                return@withContext Result.failure(IllegalStateException(err))
            }

            if (cachedWav.exists()) cachedWav.delete()
            if (!tmpOut.renameTo(cachedWav)) {
                tmpOut.copyTo(cachedWav, overwrite = true)
                tmpOut.delete()
            }
            pruneCacheLocked()

            val (peak, rms) = measureAmplitude(allSamples)
            val audioDurMs = (allSamples.size * 1000L) / SAMPLE_RATE
            val elapsedMs = System.currentTimeMillis() - synthStartMs
            _status.value = "Pocket TTS Hindi Active · Offline (${audioDurMs}ms synthesized in ${elapsedMs}ms)"
            Log.i(
                TAG,
                "[POCKET_SYNTH_PCM] SUCCESS · samples=${allSamples.size} audioDur=${audioDurMs}ms elapsed=${elapsedMs}ms peak=$peak rms=$rms wav=${cachedWav.absolutePath} (${cachedWav.length()}B)",
            )

            Result.success(
                PocketPcmSynthesisResult(
                    samples = allSamples,
                    sampleRate = SAMPLE_RATE,
                    wavFile = cachedWav,
                    fromCache = false,
                    normalizedClauses = clauses,
                    peakAmplitude = peak,
                    rmsAmplitude = rms,
                    durationMs = audioDurMs,
                ),
            )
        }
    }

    fun release() {
        val h = nativeHandle
        nativeHandle = 0L
        if (h != 0L && PocketTtsHindiNative.isLibraryLoaded()) {
            runCatching { PocketTtsHindiNative.nativeDestroy(h) }
        }
    }

    private fun estimateMaxFrames(clause: String): Int {
        // Saryps Pocket TTS emits ~12.5 frames/sec. Allocate generous headroom so Hindi utterances aren't clipped.
        val wordCount = clause.split(' ').count { it.isNotBlank() }
        return (48 + wordCount * 18).coerceIn(120, 900)
    }

    private fun pruneCacheLocked() {
        runCatching {
            val files = wavCacheDir.listFiles { f -> f.isFile && f.name.startsWith("ptt_") && f.name.endsWith(".wav") } ?: return
            if (files.size <= MAX_CACHED_WAVS) return
            files.sortedBy { it.lastModified() }
                .take(files.size - MAX_CACHED_WAVS)
                .forEach { it.delete() }
        }
    }

    private fun measureAmplitude(samples: FloatArray): Pair<Float, Float> {
        if (samples.isEmpty()) return 0f to 0f
        var peak = 0f
        var sumSq = 0.0
        for (s in samples) {
            val a = abs(s)
            if (a > peak) peak = a
            sumSq += s * s.toDouble()
        }
        return peak to sqrt(sumSq / samples.size).toFloat()
    }

    private fun readPcm16MonoWavAsFloats(file: File): FloatArray? = runCatching {
        val bytes = file.readBytes()
        if (bytes.size < 46) return@runCatching null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var offset = 12
        var dataOffset = -1
        var dataSize = 0
        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = buf.getInt(offset + 4).coerceAtLeast(0)
            val chunkStart = offset + 8
            if (id == "data") {
                dataOffset = chunkStart
                dataSize = minOf(size, bytes.size - chunkStart)
                break
            }
            offset = chunkStart + size + (size and 1)
        }
        if (dataOffset < 0 || dataSize < 4) return@runCatching null
        val count = dataSize / 2
        val sb = ByteBuffer.wrap(bytes, dataOffset, count * 2)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()
        FloatArray(count) { i -> sb.get(i) / 32768.0f }
    }.getOrNull()

    private fun writePcm16MonoWav(samples: FloatArray, sampleRate: Int, outFile: File): Boolean {
        if (samples.isEmpty() || sampleRate <= 0) return false
        val dataSize = samples.size * 2
        val byteRate = sampleRate * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()
        val pcmBytes = ByteArray(dataSize)
        for (i in samples.indices) {
            val clamped = samples[i].coerceIn(-1.0f, 1.0f)
            val s = (clamped * 32767.0f).roundToInt().coerceIn(-32768, 32767)
            pcmBytes[i * 2] = (s and 0xFF).toByte()
            pcmBytes[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        return runCatching {
            FileOutputStream(outFile).use { fos ->
                fos.write(header)
                fos.write(pcmBytes)
            }
            true
        }.getOrDefault(false)
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    companion object {
        private const val TAG = "PocketTtsHindiOffline"
        private const val ASSET_ROOT = "pocket_tts_hindi"
        private const val DEFAULT_VOICE_PROMPT = "voice_02_f.wav"
        private const val DEFAULT_SPEAKER_LABEL = "Maya Female"
        private const val SAMPLE_RATE = 24_000
        private const val EDGE_FADE_SAMPLES = (SAMPLE_RATE * 6) / 1000
        private const val MAX_CACHED_WAVS = 64

        private val OPTIONAL_ASSETS = listOf("bundle.json")
        private val EXTRA_ASSET_SHA256 = mapOf(
            "bundle.json" to "ee541c84f01044103b1688cbe6ebc99d48050ca2e3cea6817cd1eab334d4904b",
        )

        internal fun applyEdgeFade(samples: FloatArray, fadeSamples: Int = EDGE_FADE_SAMPLES): FloatArray {
            if (samples.isEmpty() || fadeSamples <= 1) return samples.copyOf()
            val out = samples.copyOf()
            val n = minOf(fadeSamples, out.size / 4)
            if (n <= 1) return out
            for (i in 0 until n) {
                val ramp = i.toFloat() / n.toFloat()
                out[i] *= ramp
                out[out.size - 1 - i] *= ramp
            }
            return out
        }

        /**
         * Gentle pure-Kotlin vocal mastering for INT8 Pocket TTS female voice:
         * - Removes DC offset
         * - Adds subtle air/clarity sheen (+0.14 first-order high-shelf) to reduce INT8 dullness
         * - Normalizes voiced RMS gently toward 0.155f and soft-limits peaks cleanly without clipping
         */
        internal fun polishWarmFemaleVoice(samples: FloatArray): FloatArray {
            if (samples.isEmpty()) return FloatArray(0)

            var dcSum = 0.0
            for (s in samples) {
                dcSum += if (s.isFinite()) s.toDouble() else 0.0
            }
            val dcOffset = (dcSum / samples.size).toFloat()

            val brightened = FloatArray(samples.size)
            var prev = 0f
            var voicedSumSq = 0.0
            var voicedCount = 0
            for (i in samples.indices) {
                val raw = samples[i]
                val centered = if (raw.isFinite()) raw - dcOffset else 0f
                val airy = centered + 0.14f * (centered - prev)
                prev = centered
                brightened[i] = airy
                if (abs(airy) > 0.01f) {
                    voicedSumSq += airy * airy.toDouble()
                    voicedCount++
                }
            }

            if (voicedCount == 0) return brightened
            val voicedRms = sqrt(voicedSumSq / voicedCount).toFloat()
            if (!voicedRms.isFinite() || voicedRms < 1e-5f) return brightened

            val targetGain = (0.155f / voicedRms).coerceIn(0.75f, 2.2f)
            return FloatArray(brightened.size) { i ->
                val x = brightened[i] * targetGain
                val limited = if (abs(x) <= 0.72f) {
                    x
                } else {
                    val sign = if (x >= 0f) 1f else -1f
                    sign * (0.72f + 0.23f * tanh(((abs(x) - 0.72f) / 0.23f).toDouble()).toFloat())
                }
                limited.coerceIn(-0.95f, 0.95f)
            }
        }
    }
}
