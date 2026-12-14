package com.example.voice.offline

/**
 * Pure, deterministic routing decision between Online (ElevenLabs + Cloud AI/STT)
 * and verified Offline (Sherpa-ONNX) engines WITHOUT modifying existing UI or falling back
 * to robotic Android TextToSpeech.
 */
enum class ActiveVoiceRoute {
    ONLINE_ELEVENLABS,
    OFFLINE_POCKET_TTS_HINDI,
    OFFLINE_SHERPA_ONNX,
    OFFLINE_CACHE_ONLY,
    UNAVAILABLE,
}

data class VoiceRouteDecision(
    val ttsRoute: ActiveVoiceRoute,
    val sttAvailableOffline: Boolean,
    val vadAvailableOffline: Boolean,
    val wakeWordAvailableOffline: Boolean,
    val reason: String,
)

object AdaptiveVoiceRouter {
    fun decide(
        mode: OfflineVoiceMode,
        isNetworkAvailable: Boolean,
        sttStatus: OfflineModelAvailability,
        ttsStatus: OfflineModelAvailability,
        vadStatus: OfflineModelAvailability,
        wakeStatus: OfflineModelAvailability,
        pocketTtsHindiStatus: OfflineModelAvailability = OfflineModelAvailability.MissingFiles(
            OfflineVoiceModelCatalog.PocketTtsHindiInt8.id,
            OfflineVoiceModelCatalog.PocketTtsHindiInt8.requiredFiles,
        ),
        languageKey: String = "hinglish",
    ): VoiceRouteDecision {
        val sttReady = sttStatus is OfflineModelAvailability.Ready
        val ttsReady = ttsStatus is OfflineModelAvailability.Ready
        val pocketHindiReady = pocketTtsHindiStatus is OfflineModelAvailability.Ready
        val isHindiOrHinglish = !languageKey.equals("english", ignoreCase = true)
        val vadReady = vadStatus is OfflineModelAvailability.Ready
        val wakeReady = wakeStatus is OfflineModelAvailability.Ready

        val (ttsRoute, reason) = when (mode) {
            OfflineVoiceMode.ONLINE_ONLY -> {
                if (isNetworkAvailable) {
                    ActiveVoiceRoute.ONLINE_ELEVENLABS to "Online · ElevenLabs Dual-Key Active"
                } else {
                    ActiveVoiceRoute.OFFLINE_CACHE_ONLY to "Offline · Cached ElevenLabs clips only (Online-Only mode)"
                }
            }
            OfflineVoiceMode.PREFER_OFFLINE_IF_READY -> {
                when {
                    isHindiOrHinglish && pocketHindiReady ->
                        ActiveVoiceRoute.OFFLINE_POCKET_TTS_HINDI to "Offline · Pocket TTS Hindi INT8 Active"
                    ttsReady ->
                        ActiveVoiceRoute.OFFLINE_SHERPA_ONNX to "Offline · Sherpa-ONNX TTS Ready"
                    isNetworkAvailable ->
                        ActiveVoiceRoute.ONLINE_ELEVENLABS to "Online · ElevenLabs fallback (offline TTS model not installed)"
                    else ->
                        ActiveVoiceRoute.OFFLINE_CACHE_ONLY to describeUnavailable(ttsStatus)
                }
            }
            OfflineVoiceMode.AUTO_PREFER_ONLINE -> {
                when {
                    isNetworkAvailable ->
                        ActiveVoiceRoute.ONLINE_ELEVENLABS to "Online · ElevenLabs Dual-Key Active"
                    isHindiOrHinglish && pocketHindiReady ->
                        ActiveVoiceRoute.OFFLINE_POCKET_TTS_HINDI to "Offline · Pocket TTS Hindi INT8 Active"
                    ttsReady ->
                        ActiveVoiceRoute.OFFLINE_SHERPA_ONNX to "Offline · Sherpa-ONNX TTS Ready"
                    else ->
                        ActiveVoiceRoute.OFFLINE_CACHE_ONLY to describeUnavailable(ttsStatus)
                }
            }
        }

        return VoiceRouteDecision(
            ttsRoute = ttsRoute,
            sttAvailableOffline = sttReady,
            vadAvailableOffline = vadReady,
            wakeWordAvailableOffline = wakeReady,
            reason = reason,
        )
    }

    private fun describeUnavailable(status: OfflineModelAvailability): String = when (status) {
        is OfflineModelAvailability.MissingFiles ->
            "Offline · Cached ElevenLabs clips only (missing: ${status.missingFiles.joinToString()})"
        is OfflineModelAvailability.CorruptFile ->
            "Offline · Cached ElevenLabs clips only (corrupt ${status.fileName}: ${status.reason})"
        is OfflineModelAvailability.UnsupportedRuntime ->
            "Offline · Cached ElevenLabs clips only (${status.reason})"
        is OfflineModelAvailability.Ready ->
            "Offline · Ready"
    }
}
