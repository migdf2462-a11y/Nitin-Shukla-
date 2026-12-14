package com.example.voice.offline

/**
 * Real, verified metadata for legally licensed open-source offline voice components.
 * No proprietary Maya v5.2.71 binaries are referenced or bundled.
 */
enum class OfflineModelKind {
    STT,
    TTS,
    WAKE_WORD,
    VAD,
}

enum class OfflineVoiceMode {
    /** Use ElevenLabs + Cloud AI when online; switch to verified local models or cached audio offline. */
    AUTO_PREFER_ONLINE,
    /** Only allow cloud online engines (cached ElevenLabs clips still play offline). */
    ONLINE_ONLY,
    /** Prefer verified local Sherpa-ONNX models even when online (falls back honestly if missing). */
    PREFER_OFFLINE_IF_READY,
}

data class OfflineModelSpec(
    val id: String,
    val displayName: String,
    val kind: OfflineModelKind,
    val languages: List<String>,
    val license: String,
    val officialSourceUrl: String,
    val requiredFiles: List<String>,
    val minBytesPerFile: Long = 1_024L,
    val estimatedSizeMb: Long = 10L,
    val expectedSha256: Map<String, String> = emptyMap(),
    val supportedAbis: List<String> = listOf("arm64-v8a", "armeabi-v7a"),
    val notes: String,
    val remoteFileUrls: Map<String, String> = emptyMap(),
)

sealed interface OfflineModelAvailability {
    data class Ready(val modelId: String, val directoryPath: String) : OfflineModelAvailability
    data class MissingFiles(val modelId: String, val missingFiles: List<String>) : OfflineModelAvailability
    data class CorruptFile(val modelId: String, val fileName: String, val reason: String) : OfflineModelAvailability
    data class UnsupportedRuntime(val modelId: String, val reason: String) : OfflineModelAvailability
}

data class OfflineAuditEntry(
    val spec: OfflineModelSpec,
    val availability: OfflineModelAvailability,
) {
    val isReady: Boolean get() = availability is OfflineModelAvailability.Ready
}

object OfflineVoiceModelCatalog {
    const val SHERPA_ONNX_MAVEN_COORDINATE = "com.github.k2-fsa:sherpa-onnx:v2.0.1"
    const val SHERPA_ONNX_LICENSE = "Apache-2.0"
    const val SHERPA_ONNX_RELEASES_URL = "https://github.com/k2-fsa/sherpa-onnx/releases"

    val SileroVad = OfflineModelSpec(
        id = "silero_vad_v5",
        displayName = "Silero VAD (ONNX)",
        kind = OfflineModelKind.VAD,
        languages = listOf("language-agnostic"),
        license = "MIT",
        officialSourceUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx",
        requiredFiles = listOf("silero_vad.onnx"),
        minBytesPerFile = 100_000L,
        estimatedSizeMb = 2L,
        notes = "Upstream Silero VAD by snakers4 (MIT). Detects speech start, speech end, and silence.",
    )

    val WhisperSmallStt = OfflineModelSpec(
        id = "sherpa_stt_multilingual",
        displayName = "Sherpa-ONNX Whisper Tiny Multilingual STT (Hindi + English)",
        kind = OfflineModelKind.STT,
        languages = listOf("hi", "en"),
        license = "Apache-2.0 (code) / MIT (Whisper weights)",
        officialSourceUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.tar.bz2",
        requiredFiles = listOf(
            "tiny-encoder.int8.onnx",
            "tiny-decoder.int8.onnx",
            "tiny-tokens.txt",
        ),
        minBytesPerFile = 1_024L,
        estimatedSizeMb = 116L,
        notes = "Official archive (116,204,861 bytes, SHA-256: c46116994e539aa165266d96b325252728429c12535eb9d8b6a2b10f129e66b1). Extract into model directory.",
    )

    val PiperHindiTts = OfflineModelSpec(
        id = "sherpa_tts_hindi_piper",
        displayName = "Sherpa-ONNX Piper Hindi TTS (Priyamvada Female)",
        kind = OfflineModelKind.TTS,
        languages = listOf("hi"),
        license = "Apache-2.0 (engine) / Piper voice dataset license (verify upstream)",
        officialSourceUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-hi_IN-priyamvada-medium.tar.bz2",
        requiredFiles = listOf(
            "hi_IN-priyamvada-medium.onnx",
            "tokens.txt",
        ),
        minBytesPerFile = 1_024L,
        estimatedSizeMb = 65L,
        notes = "Alternatives: vits-piper-hi_IN-pratham-medium, vits-piper-hi_IN-rohan-medium. Includes embedded metadata + espeak-ng-data.",
    )

    val PiperEnglishTts = OfflineModelSpec(
        id = "sherpa_tts_english_piper",
        displayName = "Sherpa-ONNX Piper English TTS (Amy Female)",
        kind = OfflineModelKind.TTS,
        languages = listOf("en"),
        license = "Apache-2.0 (engine) / Piper voice dataset license (verify upstream)",
        officialSourceUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-amy-medium.tar.bz2",
        requiredFiles = listOf(
            "en_US-amy-medium.onnx",
            "tokens.txt",
        ),
        minBytesPerFile = 1_024L,
        estimatedSizeMb = 65L,
        notes = "Pre-packaged Sherpa-ONNX archive with embedded metadata + espeak-ng-data.",
    )

    val WakeWordKws = OfflineModelSpec(
        id = "sherpa_kws_zipformer",
        displayName = "Sherpa-ONNX Zipformer KWS (Wake Word)",
        kind = OfflineModelKind.WAKE_WORD,
        languages = listOf("en"),
        license = "Apache-2.0 (code) / GigaSpeech XL dataset terms (verify before commercial use)",
        officialSourceUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2",
        requiredFiles = listOf(
            "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
            "decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
            "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
            "tokens.txt",
            "keywords.txt",
        ),
        minBytesPerFile = 16L,
        estimatedSizeMb = 25L,
        notes = "3.3M parameter lightweight English KWS archive. Configure custom phrase in keywords.txt.",
    )

    val PocketTtsHindiInt8 = OfflineModelSpec(
        id = "pocket_tts_hindi",
        displayName = "Saryps Pocket TTS Hindi INT8 (Maya Female)",
        kind = OfflineModelKind.TTS,
        languages = listOf("hi", "hi-IN"),
        license = "Apache-2.0 / Saryps Labs Pocket TTS Hindi",
        officialSourceUrl = "https://huggingface.co/saryps-labs/pocket-tts-hindi",
        requiredFiles = listOf(
            "flow_lm_main_int8.onnx",
            "flow_lm_flow_int8.onnx",
            "mimi_encoder.onnx",
            "mimi_decoder_int8.onnx",
            "text_conditioner.onnx",
            "tokenizer.model",
            "bos_before_voice.npy",
            "voices/voice_02_f.wav",
        ),
        minBytesPerFile = 1_024L,
        estimatedSizeMb = 240L,
        expectedSha256 = mapOf(
            "flow_lm_main_int8.onnx" to "f7592dfc5c74bea1b8d6c8e2d6839806d44d833c4995f6da5bb5bddc20857002",
            "flow_lm_flow_int8.onnx" to "a48edf56bafc9874e053700a990395691def264bad0eb6cf152fd520a082545d",
            "mimi_encoder.onnx" to "f88ed9c97c61b7adf26c1f82a9468196dab5d67387e1332f3f08c720d86f11cd",
            "mimi_decoder_int8.onnx" to "62f6540215bba4bd1ef6a55423999e2a18fab0d179ead5573edaedf5c8ab5e33",
            "text_conditioner.onnx" to "3f3d7744da63d975ecaf04f131eec28aea1f91dacd9b06a975c863e3391523e2",
            "tokenizer.model" to "27e09a7096f9d4912e0642182d421458baeeddbf8f25018e77417bf260535326",
            "bos_before_voice.npy" to "c8989f34dfe072c9faf96ce9f836873c7d09b27526187b6c58583260bbbb6aa4",
            "voices/voice_02_f.wav" to "597b7c4befced38b704912c8505ce917f67a1c1cbaec6d9ad2cd75ee439bce3e",
        ),
        supportedAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64"),
        notes = "Official verified Saryps Labs Pocket TTS Hindi INT8 ONNX bundle with Maya female speaker prompt.",
        remoteFileUrls = mapOf(
            "flow_lm_main_int8.onnx" to "https://huggingface.co/saryps-labs/pocket-tts-hindi/resolve/main/onnx/flow_lm_main_int8.onnx",
            "flow_lm_flow_int8.onnx" to "https://huggingface.co/saryps-labs/pocket-tts-hindi/resolve/main/onnx/flow_lm_flow_int8.onnx",
            "mimi_encoder.onnx" to "https://huggingface.co/saryps-labs/pocket-tts-hindi/resolve/main/onnx/mimi_encoder.onnx",
            "mimi_decoder_int8.onnx" to "https://huggingface.co/saryps-labs/pocket-tts-hindi/resolve/main/onnx/mimi_decoder_int8.onnx",
            "text_conditioner.onnx" to "https://huggingface.co/saryps-labs/pocket-tts-hindi/resolve/main/onnx/text_conditioner.onnx",
            "tokenizer.model" to "https://huggingface.co/saryps-labs/pocket-tts-hindi/resolve/main/onnx/tokenizer.model",
            "bos_before_voice.npy" to "https://huggingface.co/saryps-labs/pocket-tts-hindi/resolve/main/onnx/bos_before_voice.npy",
            "voices/voice_02_f.wav" to "https://huggingface.co/saryps-labs/pocket-tts-hindi/resolve/main/samples/voice_02_f.wav",
        ),
    )

    val All: List<OfflineModelSpec> = listOf(
        SileroVad,
        WhisperSmallStt,
        PiperHindiTts,
        PiperEnglishTts,
        WakeWordKws,
        PocketTtsHindiInt8,
    )
}
