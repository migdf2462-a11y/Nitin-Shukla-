package com.example.voice.offline

import androidx.annotation.Keep

/**
 * JNI bridge to `libpocket_tts_hindi_jni.so` (compiled from official Saryps Labs Pocket TTS Hindi
 * C++ ONNX Runtime inference engine + SentencePiece tokenizer) linked dynamically against the
 * bundled `libonnxruntime.so`.
 */
@Keep
object PocketTtsHindiNative {
    @Volatile
    private var loadAttempted = false

    @Volatile
    private var loaded = false

    @Volatile
    private var loadError: String? = null

    private val loadLock = Any()

    fun ensureLoaded(): Boolean {
        if (loadAttempted) return loaded
        synchronized(loadLock) {
            if (loadAttempted) return loaded
            loadAttempted = true
            val ortRes = runCatching { System.loadLibrary("onnxruntime") }
            if (ortRes.isFailure) {
                val ortErr = ortRes.exceptionOrNull()
                android.util.Log.w(
                    "PocketTtsHindiNative",
                    "[POCKET_JNI_INIT] System.loadLibrary(onnxruntime) pre-load warning: ${ortErr?.javaClass?.simpleName}: ${ortErr?.localizedMessage}",
                )
            } else {
                android.util.Log.i("PocketTtsHindiNative", "[POCKET_JNI_INIT] System.loadLibrary(onnxruntime) OK")
            }
            val res = runCatching {
                System.loadLibrary("pocket_tts_hindi_jni")
            }
            if (res.isSuccess) {
                loaded = true
                loadError = null
                android.util.Log.i("PocketTtsHindiNative", "[POCKET_JNI_INIT] System.loadLibrary(pocket_tts_hindi_jni) OK")
            } else {
                loaded = false
                loadError = res.exceptionOrNull()?.let {
                    "${it.javaClass.simpleName}: ${it.localizedMessage ?: "loadLibrary failed"}"
                } ?: "Failed loading libpocket_tts_hindi_jni.so"
                android.util.Log.e("PocketTtsHindiNative", "[POCKET_JNI_INIT] $loadError", res.exceptionOrNull())
            }
            return loaded
        }
    }

    fun isLibraryLoaded(): Boolean = ensureLoaded()

    fun loadErrorMessage(): String? {
        ensureLoaded()
        return loadError
    }

    @JvmStatic
    external fun nativeGetOrtVersion(): String

    @JvmStatic
    external fun nativeGetLastError(): String

    @JvmStatic
    external fun nativeCreate(
        modelsDir: String,
        voicesDir: String,
        tokenizerPath: String,
        precision: String,
        temperature: Float,
        lsdSteps: Int,
        numThreads: Int,
        eosThreshold: Float,
        appendTerminalPunctuation: Boolean,
        seed: Long,
    ): Long

    @JvmStatic
    external fun nativeGenerateWavPcm16(
        handle: Long,
        text: String,
        voice: String,
        outWavPath: String,
        maxFrames: Int,
    ): Int

    @JvmStatic
    external fun nativeSynthesizePcmFloat(
        handle: Long,
        text: String,
        voice: String,
        maxFrames: Int,
    ): FloatArray?

    @JvmStatic
    external fun nativeDestroy(handle: Long)
}
