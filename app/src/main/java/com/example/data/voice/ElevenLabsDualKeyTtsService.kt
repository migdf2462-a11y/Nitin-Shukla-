package com.example.data.voice

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.example.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class SynthesizedAudio(
    val filePath: String,
    val fromCache: Boolean,
    val voiceLabel: String,
)

data class VoiceQuotaStats(
    val todayCloudCalls: Int = 0,
    val dailySoftCap: Int = 300,
    val cacheHitsSaved: Int = 0,
    val cachedClipsCount: Int = 0,
    val cooldownRemainingSec: Int = 0,
    val quotaSaverEnabled: Boolean = true,
    val activeKeySlot: Int = 1,
    val key1Configured: Boolean = false,
    val key2Configured: Boolean = false,
    val key1Exhausted: Boolean = false,
    val key2Exhausted: Boolean = false,
    val key1RemainingChars: Int? = null,
    val key2RemainingChars: Int? = null,
)

data class ElevenLabsGirlVoice(
    val key: String,
    val label: String,
    val voiceId: String,
    val premadeFallbackVoiceId: String,
    val stability: Double = 0.42,
    val similarityBoost: Double = 0.80,
    val style: Double = 0.34,
    val speed: Double = 1.00,
)

/**
 * ElevenLabs Hindi/Hinglish & Indian Girl Voices (identical across Key 1 & Key 2).
 * Each preset uses its native Indian Hindi Voice Library ID when the active ElevenLabs key supports
 * library voices, AND automatically pairs with a distinct built-in ElevenLabs female voice
 * (with `eleven_flash_v2_5` + `language_code: "hi"` + Devanagari text) when using Free-tier API keys.
 */
object ElevenLabsGirlVoices {
    const val DEFAULT_KEY = "Anika"

    private const val PREMADE_JESSICA = "cgSgspJ2msm6clMCkdW9" // Young playful warm female
    private const val PREMADE_SARAH = "EXAVITQu4vr4xnSDxMaL"   // Soft friendly confident female
    private const val PREMADE_LAURA = "FGY2WhTYpPnrIDTdsKH5"   // Upbeat expressive female
    private const val PREMADE_RACHEL = "21m00Tcm4TlvDq8ikWAM"  // Calm warm female

    val All: List<ElevenLabsGirlVoice> = listOf(
        ElevenLabsGirlVoice(
            key = "Anika",
            label = "Anika · Cute Hindi Girl (Default)",
            voiceId = "Sm1seazb4gs7RSlUVw7c",
            premadeFallbackVoiceId = PREMADE_JESSICA,
            stability = 0.36,
            similarityBoost = 0.80,
            style = 0.40,
            speed = 1.00,
        ),
        ElevenLabsGirlVoice(
            key = "Priya",
            label = "Priya · Sweet Indian Girl",
            voiceId = "amiAXapsDOAiHJqbsAZj",
            premadeFallbackVoiceId = PREMADE_SARAH,
            stability = 0.36,
            similarityBoost = 0.80,
            style = 0.38,
            speed = 1.00,
        ),
        ElevenLabsGirlVoice(
            key = "Nehal",
            label = "Nehal · Soft Indian Girl",
            voiceId = "cjdvj1xfq4kI74qe4wz1",
            premadeFallbackVoiceId = PREMADE_RACHEL,
            stability = 0.38,
            similarityBoost = 0.80,
            style = 0.34,
            speed = 1.00,
        ),
        ElevenLabsGirlVoice(
            key = "Diya",
            label = "Diya · Melodious Hindi Girl",
            voiceId = "2F1KINpxsttim2WfMbVs",
            premadeFallbackVoiceId = PREMADE_LAURA,
            stability = 0.38,
            similarityBoost = 0.80,
            style = 0.36,
            speed = 1.00,
        ),
        ElevenLabsGirlVoice(
            key = "Monika",
            label = "Monika · Natural Hindi Girl",
            voiceId = "1qEiC6qsybMkmnNdVMbK",
            premadeFallbackVoiceId = PREMADE_SARAH,
            stability = 0.40,
            similarityBoost = 0.80,
            style = 0.32,
            speed = 1.00,
        ),
        ElevenLabsGirlVoice(
            key = "Devi",
            label = "Devi · Clear Hindi Girl",
            voiceId = "MF4J4IDTRo0AxOO4dpFR",
            premadeFallbackVoiceId = PREMADE_JESSICA,
            stability = 0.38,
            similarityBoost = 0.80,
            style = 0.34,
            speed = 1.00,
        ),
        ElevenLabsGirlVoice(
            key = "AnikaWarm",
            label = "Anika Soft · Warm Hinglish Girl",
            voiceId = "90ipbRoKi4CpHXvKVtl0",
            premadeFallbackVoiceId = PREMADE_LAURA,
            stability = 0.40,
            similarityBoost = 0.80,
            style = 0.30,
            speed = 1.00,
        ),
        ElevenLabsGirlVoice(
            key = "MonikaCalm",
            label = "Monika Calm · Gentle Hindi Girl",
            voiceId = "Ms9OTvWb99V6DwRHZn6q",
            premadeFallbackVoiceId = PREMADE_RACHEL,
            stability = 0.44,
            similarityBoost = 0.80,
            style = 0.26,
            speed = 0.99,
        ),
    )

    val PremadeFemalePool: List<String> = listOf(
        PREMADE_JESSICA,
        PREMADE_SARAH,
        PREMADE_LAURA,
        PREMADE_RACHEL,
    )

    fun resolve(key: String?): ElevenLabsGirlVoice {
        val clean = key?.trim().orEmpty()
        return All.firstOrNull { it.key.equals(clean, ignoreCase = true) } ?: All.first()
    }
}

/**
 * Pure 100% ElevenLabs Dual-Key Hindi Girl TTS Service with Zero-Drop Key 1 -> Key 2 Auto-Failover.
 *
 * ZERO Gemini TTS and ZERO robotic Android TextToSpeech anywhere:
 * 1. Uses `ELEVENLABS_API_KEY_1` and `ELEVENLABS_API_KEY_2` from BuildConfig (AI Studio Secrets).
 * 2. Automatically converts Hinglish to Devanagari via [HinglishTtsNormalizer] so ElevenLabs pronounces
 *    Hindi natively instead of with an English accent.
 * 3. Tries the selected Indian Hindi girl preset (`Anika` etc.) first; if an ElevenLabs Free-tier key
 *    blocks Voice Library IDs (`402 library voice`), automatically discovers any Indian/Hindi voice in
 *    that key's `My Voices` OR uses ElevenLabs' built-in young female voices with `eleven_flash_v2_5`
 *    + `"language_code": "hi"` so Hindi still sounds crisp, cute, and genuinely ElevenLabs.
 * 4. As soon as Key 1 credits run out (HTTP 401/402/429, `quota_exceeded`, `character_limit`, or live
 *    subscription balance), immediately switches to Key 2 in the SAME speak() call with zero drop.
 * 5. Permanently caches spoken MP3 clips on-device so repeated lines cost 0 credits.
 */
class ElevenLabsDualKeyTtsService(context: Context) {

    private val appContext = context.applicationContext
    private val cacheDir = File(appContext.filesDir, "maya_elevenlabs_dual_v1").apply { mkdirs() }
    private val prefs = appContext.getSharedPreferences("maya_elevenlabs_dual_prefs_v1", Context.MODE_PRIVATE)

    private val apiKeys: List<String?> = listOf(
        cleanConfiguredKey(BuildConfig.ELEVENLABS_API_KEY_1, "ELEVENLABS_API_KEY_1_DEFAULT_VALUE"),
        cleanConfiguredKey(BuildConfig.ELEVENLABS_API_KEY_2, "ELEVENLABS_API_KEY_2_DEFAULT_VALUE"),
    )

    private val keyExhaustedUntilMs = LongArray(2) { idx ->
        prefs.getLong(prefExhaustedKey(idx), 0L)
    }
    private val keyRemainingChars = arrayOfNulls<Int>(2)
    private val keyCachedIndianVoiceId = arrayOfNulls<String>(2).apply {
        this[0] = prefs.getString("key_1_indian_voice", null)
        this[1] = prefs.getString("key_2_indian_voice", null)
    }
    private val keyCachedPremadeFemaleId = arrayOfNulls<String>(2).apply {
        this[0] = prefs.getString("key_1_premade_voice", null)
        this[1] = prefs.getString("key_2_premade_voice", null)
    }
    private val keyLibraryBlocked = BooleanArray(2) { idx ->
        prefs.getBoolean("key_${idx + 1}_library_blocked", false)
    }

    @Volatile
    private var activeKeyIndex: Int = prefs.getInt(PREF_ACTIVE_KEY_INDEX, 0).coerceIn(0, 1)

    @Volatile
    private var quotaSaverEnabled: Boolean = true

    @Volatile
    private var customCsmEnabled: Boolean = false

    @Volatile
    private var customCsmEndpointUrl: String? = null

    private val _lastCloudTtsStatus = MutableStateFlow(buildInitialStatus())
    val lastCloudTtsStatus: StateFlow<String> = _lastCloudTtsStatus.asStateFlow()

    private val _quotaStats = MutableStateFlow(VoiceQuotaStats())
    val quotaStats: StateFlow<VoiceQuotaStats> = _quotaStats.asStateFlow()

    init {
        ensureValidActiveKeyIndex()
        refreshQuotaStatsLocked()
    }

    private fun buildInitialStatus(): String {
        val k1 = apiKeys[0] != null
        val k2 = apiKeys[1] != null
        return when {
            k1 && k2 -> "Ready · ElevenLabs Key ${activeKeyIndex + 1} (Key 1 → Key 2 Auto-Switch)"
            k1 -> "Ready · ElevenLabs Key 1"
            k2 -> "Ready · ElevenLabs Key 2"
            else -> "Add ELEVENLABS_API_KEY_1 & 2 in Secrets"
        }
    }

    private fun ensureValidActiveKeyIndex() {
        val now = System.currentTimeMillis()
        if (apiKeys[activeKeyIndex] != null && now >= keyExhaustedUntilMs[activeKeyIndex]) return
        val other = 1 - activeKeyIndex
        if (apiKeys[other] != null && now >= keyExhaustedUntilMs[other]) {
            setActiveKeyIndex(other)
        } else if (apiKeys[0] != null) {
            setActiveKeyIndex(0)
        } else if (apiKeys[1] != null) {
            setActiveKeyIndex(1)
        }
    }

    private fun setActiveKeyIndex(index: Int) {
        activeKeyIndex = index.coerceIn(0, 1)
        prefs.edit().putInt(PREF_ACTIVE_KEY_INDEX, activeKeyIndex).apply()
    }

    private fun markKeyExhausted(index: Int, durationMs: Long = KEY_EXHAUSTED_COOLDOWN_MS) {
        val until = System.currentTimeMillis() + durationMs
        keyExhaustedUntilMs[index] = until
        keyRemainingChars[index] = 0
        prefs.edit().putLong(prefExhaustedKey(index), until).apply()
    }

    private fun clearKeyExhaustion(index: Int) {
        keyExhaustedUntilMs[index] = 0L
        prefs.edit().putLong(prefExhaustedKey(index), 0L).apply()
    }

    fun warmUp() {
        refreshQuotaStatsLocked()
    }

    fun setQuotaSaverEnabled(enabled: Boolean) {
        quotaSaverEnabled = enabled
        refreshQuotaStatsLocked()
    }

    fun setCustomCsmServer(enabled: Boolean, serverUrl: String) {
        customCsmEnabled = enabled
        customCsmEndpointUrl = SesameCsmColabHelper.normalizeEndpointUrl(serverUrl)
        if (enabled && customCsmEndpointUrl != null) {
            _lastCloudTtsStatus.value = "Ready · CSM-1B Hindi Server"
        } else if (!enabled && _lastCloudTtsStatus.value.startsWith("CSM-1B")) {
            _lastCloudTtsStatus.value = buildInitialStatus()
        }
    }

    fun resetCloudCooldown() {
        clearKeyExhaustion(0)
        clearKeyExhaustion(1)
        keyCachedIndianVoiceId[0] = null
        keyCachedIndianVoiceId[1] = null
        keyCachedPremadeFemaleId[0] = null
        keyCachedPremadeFemaleId[1] = null
        keyLibraryBlocked[0] = false
        keyLibraryBlocked[1] = false
        prefs.edit()
            .remove("key_1_indian_voice")
            .remove("key_2_indian_voice")
            .remove("key_1_premade_voice")
            .remove("key_2_premade_voice")
            .putBoolean("key_1_library_blocked", false)
            .putBoolean("key_2_library_blocked", false)
            .apply()
        if (apiKeys[0] != null) setActiveKeyIndex(0) else if (apiKeys[1] != null) setActiveKeyIndex(1)
        _lastCloudTtsStatus.value = buildInitialStatus()
        refreshQuotaStatsLocked()
    }

    fun clearCache() {
        runCatching {
            cacheDir.listFiles()?.forEach { it.delete() }
        }
        refreshQuotaStatsLocked()
    }

    /**
     * Queries live remaining character credits for both configured ElevenLabs API keys.
     * Automatically clears exhaustion flags if a key's monthly credits have been refilled.
     */
    suspend fun refreshKeyBalances() = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) return@withContext
        for (idx in 0..1) {
            val key = apiKeys[idx] ?: continue
            val remaining = fetchRemainingCharacters(key) ?: continue
            keyRemainingChars[idx] = remaining
            if (remaining <= MIN_CHARS_RESERVE) {
                markKeyExhausted(idx, durationMs = 60 * 60 * 1000L)
            } else {
                clearKeyExhaustion(idx)
            }
        }
        ensureValidActiveKeyIndex()
        refreshQuotaStatsLocked()
    }

    suspend fun synthesizeSpeech(
        text: String,
        voiceName: String,
        languageKey: String,
        @Suppress("UNUSED_PARAMETER") isManualReplay: Boolean = false,
    ): SynthesizedAudio? = withContext(Dispatchers.IO) {
        val cleaned = sanitizeForNaturalSpeech(text)
        if (cleaned.isBlank()) return@withContext null

        val ttsText = HinglishTtsNormalizer.toTtsFriendlyHinglish(cleaned, languageKey)
        val preferHindiCode = !languageKey.equals("english", ignoreCase = true)

        // Optional Priority 0: User's custom Sesame CSM-1B Colab server if explicitly switched ON
        val csmUrl = customCsmEndpointUrl
        if (customCsmEnabled && csmUrl != null && isNetworkAvailable()) {
            val csmCacheKey = buildCacheKey(ttsText, "csm1b|$csmUrl")
            val cachedWav = File(cacheDir, "$csmCacheKey.wav")
            if (cachedWav.exists() && cachedWav.length() > MIN_VALID_AUDIO_BYTES) {
                cachedWav.setLastModified(System.currentTimeMillis())
                incrementCacheHitLocked()
                _lastCloudTtsStatus.value = "CSM-1B Cached · Hindi Girl"
                return@withContext SynthesizedAudio(cachedWav.absolutePath, fromCache = true, voiceLabel = "CSM-1B Hindi")
            }
            val csmRes = SesameCsmColabHelper.synthesize(
                endpointUrl = csmUrl,
                text = ttsText,
                languageCode = if (preferHindiCode) "hi-IN" else "en-IN",
            )
            if (csmRes.audioBytes != null && csmRes.audioBytes.size >= MIN_VALID_AUDIO_BYTES) {
                val ext = if (csmRes.mimeType.contains("mpeg", true) || csmRes.mimeType.contains("mp3", true)) "mp3" else "wav"
                val saved = writeAudioToCache(csmRes.audioBytes, csmCacheKey, ext)
                if (saved != null) {
                    incrementCloudCallLocked()
                    _lastCloudTtsStatus.value = "CSM-1B Hindi Active"
                    return@withContext SynthesizedAudio(saved.absolutePath, fromCache = false, voiceLabel = "CSM-1B Hindi")
                }
            }
        }

        val preset = ElevenLabsGirlVoices.resolve(voiceName)
        val cacheKey = buildCacheKey(ttsText, "${preset.voiceId}|$languageKey")
        val cachedFile = File(cacheDir, "$cacheKey.mp3")
        if (quotaSaverEnabled && cachedFile.exists() && cachedFile.length() > MIN_VALID_AUDIO_BYTES) {
            cachedFile.setLastModified(System.currentTimeMillis())
            incrementCacheHitLocked()
            _lastCloudTtsStatus.value = "ElevenLabs Cached · Key ${activeKeyIndex + 1} (${preset.key})"
            return@withContext SynthesizedAudio(
                filePath = cachedFile.absolutePath,
                fromCache = true,
                voiceLabel = preset.label,
            )
        }

        if (!isNetworkAvailable()) {
            _lastCloudTtsStatus.value = "Offline · Connect internet for ElevenLabs voice"
            refreshQuotaStatsLocked()
            return@withContext null
        }

        val attemptOrder = buildKeyAttemptOrder(ttsText.length)
        if (attemptOrder.isEmpty()) {
            _lastCloudTtsStatus.value = "Add ELEVENLABS_API_KEY_1 & 2 in Secrets"
            refreshQuotaStatsLocked()
            return@withContext null
        }

        var switchedNotice = false
        val startKeyIndex = activeKeyIndex
        var lastErrorSummary = "ElevenLabs unavailable"

        // Phase 1: Try configured keys using native Indian library voice / account Indian voice first;
        // if a key is Free-tier (blocks library voices) and the OTHER key might allow them, check that
        // key before falling back to ElevenLabs' premade Hindi-mode female voice on the active key!
        var firstBlockedLibrarySlot: Int? = null
        for (slotIdx in attemptOrder) {
            val apiKey = apiKeys[slotIdx] ?: continue
            val result = synthesizeWithSingleKey(
                slotIdx = slotIdx,
                apiKey = apiKey,
                preset = preset,
                text = ttsText,
                preferHindiCode = preferHindiCode,
                allowPremadeFemaleFallback = !canOtherKeyBePaid(slotIdx, attemptOrder),
            )

            if (result.audioBytes != null && result.audioBytes.size >= MIN_VALID_AUDIO_BYTES) {
                val resolvedVoiceKey = result.effectiveVoiceKey.ifBlank { preset.key }
                val resolvedVoiceLabel = result.effectiveVoiceLabel.ifBlank { preset.label }
                val saved = writeAudioToCache(result.audioBytes, cacheKey, "mp3")
                if (saved != null && saved.length() >= MIN_VALID_AUDIO_BYTES) {
                    clearKeyExhaustion(slotIdx)
                    if (slotIdx != startKeyIndex) {
                        switchedNotice = true
                    }
                    setActiveKeyIndex(slotIdx)
                    deductApproxCharsLocked(slotIdx, ttsText.length)
                    incrementCloudCallLocked()
                    pruneCacheIfNeeded()
                    _lastCloudTtsStatus.value = if (switchedNotice) {
                        "ElevenLabs Auto-Switched · Key ${slotIdx + 1} ($resolvedVoiceKey)"
                    } else {
                        "ElevenLabs Active · Key ${slotIdx + 1} ($resolvedVoiceKey)"
                    }
                    refreshQuotaStatsLocked()
                    return@withContext SynthesizedAudio(
                        filePath = saved.absolutePath,
                        fromCache = false,
                        voiceLabel = resolvedVoiceLabel,
                    )
                }
            }

            lastErrorSummary = result.errorSummary
            if (result.isLibraryVoiceBlocked) {
                if (firstBlockedLibrarySlot == null) firstBlockedLibrarySlot = slotIdx
                continue
            }

            if (result.shouldFailoverToNextKey) {
                Log.w(TAG, "ElevenLabs Key ${slotIdx + 1} failed/exhausted (${result.httpCode}: ${result.errorSummary}) — auto-switching to next ElevenLabs key")
                if (result.isQuotaExhausted) {
                    markKeyExhausted(slotIdx, durationMs = KEY_EXHAUSTED_COOLDOWN_MS)
                } else {
                    markKeyExhausted(slotIdx, durationMs = 2 * 60 * 1000L)
                }
                val nextSlot = 1 - slotIdx
                if (apiKeys[nextSlot] != null) {
                    setActiveKeyIndex(nextSlot)
                    switchedNotice = true
                }
                refreshQuotaStatsLocked()
            } else {
                Log.w(TAG, "ElevenLabs Key ${slotIdx + 1} transient error: ${result.errorSummary}")
            }
        }

        // Phase 2: If both keys (or the remaining active key) blocked library voices, synthesize on the
        // first non-exhausted key using ElevenLabs premade female voices with Hindi language_code="hi"
        // (and auto-failover to Key 2 if Key 1 runs out of credits during this attempt).
        if (firstBlockedLibrarySlot != null) {
            for (slotIdx in attemptOrder) {
                val apiKey = apiKeys[slotIdx] ?: continue
                if (System.currentTimeMillis() < keyExhaustedUntilMs[slotIdx] && attemptOrder.size > 1) continue
                val result = synthesizeWithPremadeHindiFemale(
                    slotIdx = slotIdx,
                    apiKey = apiKey,
                    preset = preset,
                    text = ttsText,
                    preferHindiCode = preferHindiCode,
                )
                if (result.audioBytes != null && result.audioBytes.size >= MIN_VALID_AUDIO_BYTES) {
                    val saved = writeAudioToCache(result.audioBytes, cacheKey, "mp3")
                    if (saved != null && saved.length() >= MIN_VALID_AUDIO_BYTES) {
                        clearKeyExhaustion(slotIdx)
                        if (slotIdx != startKeyIndex) switchedNotice = true
                        setActiveKeyIndex(slotIdx)
                        deductApproxCharsLocked(slotIdx, ttsText.length)
                        incrementCloudCallLocked()
                        pruneCacheIfNeeded()
                        _lastCloudTtsStatus.value = if (switchedNotice) {
                            "ElevenLabs Auto-Switched · Key ${slotIdx + 1} (Hindi)"
                        } else {
                            "ElevenLabs Active · Key ${slotIdx + 1} (Hindi)"
                        }
                        refreshQuotaStatsLocked()
                        return@withContext SynthesizedAudio(
                            filePath = saved.absolutePath,
                            fromCache = false,
                            voiceLabel = preset.label,
                        )
                    }
                }
                lastErrorSummary = result.errorSummary
                if (result.shouldFailoverToNextKey) {
                    markKeyExhausted(slotIdx, durationMs = KEY_EXHAUSTED_COOLDOWN_MS)
                    val nextSlot = 1 - slotIdx
                    if (apiKeys[nextSlot] != null) {
                        setActiveKeyIndex(nextSlot)
                        switchedNotice = true
                    }
                    refreshQuotaStatsLocked()
                }
            }
        }

        _lastCloudTtsStatus.value = "$lastErrorSummary · Tap Refresh Credits"
        refreshQuotaStatsLocked()
        null
    }

    private fun canOtherKeyBePaid(currentSlot: Int, attemptOrder: List<Int>): Boolean {
        val other = 1 - currentSlot
        return other in attemptOrder && !keyLibraryBlocked[other]
    }

    private fun deductApproxCharsLocked(slotIdx: Int, charCount: Int) {
        keyRemainingChars[slotIdx]?.let { prev ->
            val updated = (prev - charCount).coerceAtLeast(0)
            keyRemainingChars[slotIdx] = updated
            if (updated <= MIN_CHARS_RESERVE) {
                markKeyExhausted(slotIdx)
                val backup = 1 - slotIdx
                if (apiKeys[backup] != null) setActiveKeyIndex(backup)
            }
        }
    }

    private fun buildKeyAttemptOrder(neededChars: Int): List<Int> {
        val now = System.currentTimeMillis()
        val ordered = ArrayList<Int>(2)
        val first = activeKeyIndex.coerceIn(0, 1)
        val second = 1 - first

        fun isKeyUsable(idx: Int): Boolean {
            if (apiKeys[idx] == null) return false
            if (now < keyExhaustedUntilMs[idx]) return false
            val rem = keyRemainingChars[idx]
            if (rem != null && rem < neededChars + MIN_CHARS_RESERVE) {
                markKeyExhausted(idx)
                return false
            }
            return true
        }

        if (isKeyUsable(first)) ordered.add(first)
        if (isKeyUsable(second)) ordered.add(second)

        // If both were marked exhausted earlier, retry backup once in case credits renewed
        if (ordered.isEmpty()) {
            if (apiKeys[second] != null) ordered.add(second)
            if (apiKeys[first] != null) ordered.add(first)
        }
        return ordered
    }

    private data class SingleKeyResult(
        val audioBytes: ByteArray? = null,
        val httpCode: Int = 0,
        val isQuotaExhausted: Boolean = false,
        val isLibraryVoiceBlocked: Boolean = false,
        val shouldFailoverToNextKey: Boolean = false,
        val errorSummary: String = "",
        val effectiveVoiceKey: String = "",
        val effectiveVoiceId: String = "",
        val effectiveVoiceLabel: String = "",
    )

    private fun synthesizeWithSingleKey(
        slotIdx: Int,
        apiKey: String,
        preset: ElevenLabsGirlVoice,
        text: String,
        preferHindiCode: Boolean,
        allowPremadeFemaleFallback: Boolean,
    ): SingleKeyResult {
        // Step 1: Try the user's selected Hindi Indian Girl library voice using ultra-fast eleven_flash_v2_5 first
        // (~75ms latency instead of ~2.5s on multilingual_v2), with multilingual_v2 fallback only if Flash errors.
        if (!keyLibraryBlocked[slotIdx]) {
            val primary = postElevenLabsTts(
                apiKey = apiKey,
                voiceId = preset.voiceId,
                modelId = MODEL_FLASH_V2_5,
                languageCode = if (preferHindiCode) "hi" else null,
                preset = preset,
                text = text,
            ).copy(
                effectiveVoiceKey = preset.key,
                effectiveVoiceId = preset.voiceId,
                effectiveVoiceLabel = preset.label,
            )
            if (primary.audioBytes != null || primary.shouldFailoverToNextKey) {
                return primary
            }
            if (primary.httpCode in 500..599 || primary.httpCode == 422) {
                val multiRetry = postElevenLabsTts(
                    apiKey = apiKey,
                    voiceId = preset.voiceId,
                    modelId = MODEL_MULTILINGUAL_V2,
                    languageCode = null,
                    preset = preset,
                    text = text,
                ).copy(
                    effectiveVoiceKey = preset.key,
                    effectiveVoiceId = preset.voiceId,
                    effectiveVoiceLabel = preset.label,
                )
                if (multiRetry.audioBytes != null || multiRetry.shouldFailoverToNextKey) {
                    return multiRetry
                }
            }
            if (primary.isLibraryVoiceBlocked || primary.httpCode == 404) {
                keyLibraryBlocked[slotIdx] = true
                prefs.edit().putBoolean("key_${slotIdx + 1}_library_blocked", true).apply()
            } else {
                return primary
            }
        }

        // Step 2: Check user's ElevenLabs account (`GET /v1/voices`) for any Indian/Hindi female voice
        val resolvedIndianId = resolveCachedAccountIndianVoice(slotIdx, apiKey, preset.key)
        if (resolvedIndianId != null && resolvedIndianId != preset.voiceId) {
            val accountVoice = postElevenLabsTts(
                apiKey = apiKey,
                voiceId = resolvedIndianId,
                modelId = MODEL_FLASH_V2_5,
                languageCode = if (preferHindiCode) "hi" else null,
                preset = preset,
                text = text,
            ).copy(
                effectiveVoiceKey = "${preset.key} Hindi",
                effectiveVoiceId = resolvedIndianId,
                effectiveVoiceLabel = preset.label,
            )
            if (accountVoice.audioBytes != null || accountVoice.shouldFailoverToNextKey) {
                return accountVoice
            }
        }

        // Step 3: If caller allows immediate premade Hindi-mode female fallback on this key, do it now;
        // otherwise return `isLibraryVoiceBlocked = true` so the backup key gets a chance to use Anika directly!
        if (!allowPremadeFemaleFallback) {
            return SingleKeyResult(
                httpCode = 402,
                isLibraryVoiceBlocked = true,
                shouldFailoverToNextKey = false,
                errorSummary = "Key ${slotIdx + 1} Free tier",
            )
        }
        return synthesizeWithPremadeHindiFemale(slotIdx, apiKey, preset, text, preferHindiCode)
    }

    private fun synthesizeWithPremadeHindiFemale(
        slotIdx: Int,
        apiKey: String,
        preset: ElevenLabsGirlVoice,
        text: String,
        preferHindiCode: Boolean,
    ): SingleKeyResult {
        val candidateVoiceIds = LinkedHashSet<String>().apply {
            resolveCachedAccountIndianVoice(slotIdx, apiKey, preset.key)?.let { add(it) }
            add(preset.premadeFallbackVoiceId)
            keyCachedPremadeFemaleId[slotIdx]?.let { add(it) }
            addAll(ElevenLabsGirlVoices.PremadeFemalePool)
        }

        var lastRes = SingleKeyResult(errorSummary = "ElevenLabs premade unavailable")
        for (voiceId in candidateVoiceIds) {
            // Priority A on premade voices: eleven_flash_v2_5 with explicit `language_code = "hi"`
            // so Hindi/Hinglish syllables never get spoken with an English accent.
            if (preferHindiCode) {
                val flashHindi = postElevenLabsTts(
                    apiKey = apiKey,
                    voiceId = voiceId,
                    modelId = MODEL_FLASH_V2_5,
                    languageCode = "hi",
                    preset = preset,
                    text = text,
                ).copy(
                    effectiveVoiceKey = "${preset.key} Hindi",
                    effectiveVoiceId = voiceId,
                    effectiveVoiceLabel = preset.label,
                )
                if (flashHindi.audioBytes != null || flashHindi.shouldFailoverToNextKey) {
                    return flashHindi
                }
                lastRes = flashHindi
            }

            // Priority B: eleven_multilingual_v2 reading Devanagari-normalized text
            val multiRes = postElevenLabsTts(
                apiKey = apiKey,
                voiceId = voiceId,
                modelId = MODEL_MULTILINGUAL_V2,
                languageCode = null,
                preset = preset,
                text = text,
            ).copy(
                effectiveVoiceKey = "${preset.key} Hindi",
                effectiveVoiceId = voiceId,
                effectiveVoiceLabel = preset.label,
            )
            if (multiRes.audioBytes != null || multiRes.shouldFailoverToNextKey) {
                return multiRes
            }
            lastRes = multiRes
        }
        return lastRes
    }

    private fun resolveCachedAccountIndianVoice(slotIdx: Int, apiKey: String, preferredName: String): String? {
        val cachedLookup = keyCachedIndianVoiceId[slotIdx]
        return when {
            cachedLookup == NO_INDIAN_VOICE_SENTINEL -> null
            cachedLookup != null -> cachedLookup
            else -> {
                val (indianId, premadeFemaleId) = inspectAccountVoices(apiKey, preferredName)
                val storedIndian = indianId ?: NO_INDIAN_VOICE_SENTINEL
                keyCachedIndianVoiceId[slotIdx] = storedIndian
                prefs.edit().putString("key_${slotIdx + 1}_indian_voice", storedIndian).apply()
                if (premadeFemaleId != null) {
                    keyCachedPremadeFemaleId[slotIdx] = premadeFemaleId
                    prefs.edit().putString("key_${slotIdx + 1}_premade_voice", premadeFemaleId).apply()
                }
                indianId
            }
        }
    }

    private fun postElevenLabsTts(
        apiKey: String,
        voiceId: String,
        modelId: String,
        languageCode: String?,
        preset: ElevenLabsGirlVoice,
        text: String,
    ): SingleKeyResult {
        var conn: HttpURLConnection? = null
        return try {
            val endpoint = "$ELEVENLABS_BASE_URL/text-to-speech/$voiceId?output_format=mp3_44100_64&optimize_streaming_latency=3"
            val bodyJson = JSONObject().apply {
                put("text", text)
                put("model_id", modelId)
                if (!languageCode.isNullOrBlank()) {
                    put("language_code", languageCode)
                }
                put(
                    "voice_settings",
                    JSONObject().apply {
                        put("stability", preset.stability)
                        put("similarity_boost", preset.similarityBoost)
                        if (modelId == MODEL_MULTILINGUAL_V2) {
                            put("style", preset.style)
                        }
                        put("speed", preset.speed)
                        put("use_speaker_boost", true)
                    },
                )
            }.toString().toByteArray(Charsets.UTF_8)

            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                doInput = true
                useCaches = false
                setRequestProperty("xi-api-key", apiKey)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "audio/mpeg")
                setFixedLengthStreamingMode(bodyJson.size)
            }
            conn.outputStream.use { it.write(bodyJson) }

            val code = conn.responseCode
            if (code in 200..299) {
                val out = ByteArrayOutputStream()
                conn.inputStream.use { input ->
                    val buf = ByteArray(16_384)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_AUDIO_BYTES) {
                            return SingleKeyResult(httpCode = code, errorSummary = "Audio clip too large")
                        }
                        out.write(buf, 0, read)
                    }
                }
                val bytes = out.toByteArray()
                if (bytes.size >= MIN_VALID_AUDIO_BYTES) {
                    return SingleKeyResult(audioBytes = bytes, httpCode = code)
                }
                return SingleKeyResult(httpCode = code, errorSummary = "Empty audio returned")
            }

            val errText = runCatching {
                conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(450) }
            }.getOrNull().orEmpty()
            val lowerErr = errText.lowercase(Locale.ROOT)

            val isLibraryVoiceBlocked = (code == 402 || code == 403 || code == 400) && (
                "library voice" in lowerErr ||
                    "library_voice" in lowerErr ||
                    "cannot use library" in lowerErr ||
                    "cannot_use_library" in lowerErr ||
                    "upgrade your subscription to use this voice" in lowerErr ||
                    "voice_not_found" in lowerErr ||
                    "paid_plan_required" in lowerErr
                )
            val isQuota = !isLibraryVoiceBlocked && (
                code == 402 ||
                    code == 429 ||
                    "quota_exceeded" in lowerErr ||
                    "quota" in lowerErr ||
                    "credit" in lowerErr ||
                    "character_limit" in lowerErr ||
                    "insufficient" in lowerErr ||
                    "limit_reached" in lowerErr ||
                    "exceeds" in lowerErr ||
                    "too_many_requests" in lowerErr
                )
            val isAuthBlocked = !isLibraryVoiceBlocked && (
                code == 401 ||
                    code == 403 ||
                    "invalid_api_key" in lowerErr ||
                    "detected_unusual_activity" in lowerErr ||
                    "free_tier" in lowerErr ||
                    "paid_plan" in lowerErr
                )

            val summary = when {
                isLibraryVoiceBlocked -> "ElevenLabs Free library limit"
                isQuota -> "ElevenLabs credits empty"
                isAuthBlocked -> "ElevenLabs key error ($code)"
                else -> "ElevenLabs HTTP $code"
            }
            SingleKeyResult(
                httpCode = code,
                isQuotaExhausted = isQuota || isAuthBlocked,
                isLibraryVoiceBlocked = isLibraryVoiceBlocked,
                shouldFailoverToNextKey = isQuota || isAuthBlocked,
                errorSummary = summary,
            )
        } catch (_: Exception) {
            SingleKeyResult(
                errorSummary = "ElevenLabs network error",
                shouldFailoverToNextKey = false,
            )
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun fetchRemainingCharacters(apiKey: String): Int? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("$ELEVENLABS_BASE_URL/user/subscription").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("xi-api-key", apiKey)
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            val used = json.optInt("character_count", -1)
            val limit = json.optInt("character_limit", -1)
            if (used >= 0 && limit > 0) (limit - used).coerceAtLeast(0) else null
        } catch (_: Exception) {
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    /**
     * Scans the user's ElevenLabs workspace (`GET /v1/voices`) returning:
     * - first: best Indian/Hindi female voice in user's My Voices / Cloned / Generated voices (if any)
     * - second: best built-in young female premade voice in the account (never male!)
     */
    private fun inspectAccountVoices(apiKey: String, preferredName: String): Pair<String?, String?> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("$ELEVENLABS_BASE_URL/voices").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("xi-api-key", apiKey)
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) return null to null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val voices: JSONArray = JSONObject(body).optJSONArray("voices") ?: return null to null
            val indianGirlKeywords = listOf(
                "indian", "hindi", "hinglish", "desi", "hindustani", "cute", "sweet", "bubbly",
                "maya", "anika", "monika", "aisha", "anjali", "kanika", "shreya", "priya",
                "neha", "nehal", "tara", "rhea", "diya", "kavya", "meera", "nisha", "pooja",
                "riya", "sana", "simran", "devi", "khushi", "palak", "sneha", "tanvi",
                "aarti", "isha", "tanya", "muskan", "swati",
            )

            var bestIndianId: String? = null
            var bestIndianScore = 0
            var bestFemaleId: String? = null
            var bestFemaleScore = 0

            for (i in 0 until voices.length()) {
                val item = voices.optJSONObject(i) ?: continue
                val id = item.optString("voice_id")
                if (id.isBlank()) continue
                val name = item.optString("name")
                val category = item.optString("category").lowercase(Locale.ROOT)
                val desc = item.optString("description").lowercase(Locale.ROOT)
                val labels = item.optJSONObject("labels")
                val gender = labels?.optString("gender").orEmpty().lowercase(Locale.ROOT)
                val accent = labels?.optString("accent").orEmpty().lowercase(Locale.ROOT)
                val lang = labels?.optString("language").orEmpty().lowercase(Locale.ROOT)
                val age = labels?.optString("age").orEmpty().lowercase(Locale.ROOT)

                if (gender == "male") continue

                val combined = "${name.lowercase(Locale.ROOT)} $accent $lang $desc"
                val isIndianHint = "indian" in accent ||
                    "hindi" in accent ||
                    "hi" == lang ||
                    "hindi" in lang ||
                    indianGirlKeywords.any { it in combined }
                val isUserOwned = category == "cloned" || category == "generated" || category == "professional"

                var indianScore = 0
                if (name.contains(preferredName, ignoreCase = true) && isIndianHint) indianScore += 120
                if (isIndianHint && gender == "female") indianScore += 90
                else if (isIndianHint) indianScore += 70
                if (isUserOwned && gender != "male") indianScore += 45
                if (indianScore > bestIndianScore) {
                    bestIndianScore = indianScore
                    bestIndianId = id
                }

                if (gender == "female") {
                    var femaleScore = 20
                    if ("young" in age) femaleScore += 30
                    if ("jessica" in name.lowercase(Locale.ROOT) || "sarah" in name.lowercase(Locale.ROOT) || "laura" in name.lowercase(Locale.ROOT)) {
                        femaleScore += 40
                    }
                    if (femaleScore > bestFemaleScore) {
                        bestFemaleScore = femaleScore
                        bestFemaleId = id
                    }
                }
            }
            bestIndianId to bestFemaleId
        } catch (_: Exception) {
            null to null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun writeAudioToCache(bytes: ByteArray, baseKey: String, ext: String): File? = runCatching {
        val target = File(cacheDir, "$baseKey.$ext")
        val tmp = File(cacheDir, "$baseKey.tmp")
        tmp.writeBytes(bytes)
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
        target
    }.getOrNull()

    private fun sanitizeForNaturalSpeech(raw: String): String {
        val noMarkdown = raw
            .replace(Regex("https?://\\S+"), " ")
            .replace(Regex("[*_`#>~|]"), " ")
            .replace(Regex("\\[(.*?)\\]\\(.*?\\)"), "$1")
            .replace(Regex("[\\uD83C-\\uDBFF\\uDC00-\\uDFFF]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (noMarkdown.length <= MAX_SPEECH_CHARS) {
            noMarkdown
        } else {
            val cut = noMarkdown.take(MAX_SPEECH_CHARS)
            val lastSentence = max(cut.lastIndexOf('.'), max(cut.lastIndexOf('?'), cut.lastIndexOf('!')))
            if (lastSentence > 120) cut.substring(0, lastSentence + 1) else cut
        }
    }

    private fun buildCacheKey(text: String, voiceId: String): String {
        val normalized = text.trim().lowercase(Locale.ROOT)
        val raw = "el_dual_v11_hindi_only|$voiceId|$normalized"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun pruneCacheIfNeeded() {
        runCatching {
            val files = cacheDir.listFiles { f -> f.isFile && (f.name.endsWith(".mp3") || f.name.endsWith(".wav")) } ?: return
            if (files.size <= MAX_CACHED_CLIPS) return
            files.sortedBy { it.lastModified() }
                .take(files.size - MAX_CACHED_CLIPS)
                .forEach { it.delete() }
        }
    }

    private fun isNetworkAvailable(): Boolean {
        return runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    private fun todayDateKey(): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    private fun getTodayCloudCallsLocked(): Int {
        val today = todayDateKey()
        if (prefs.getString(PREF_QUOTA_DAY, "") != today) {
            prefs.edit()
                .putString(PREF_QUOTA_DAY, today)
                .putInt(PREF_TODAY_CALLS, 0)
                .apply()
            return 0
        }
        return prefs.getInt(PREF_TODAY_CALLS, 0)
    }

    private fun incrementCloudCallLocked() {
        val calls = getTodayCloudCallsLocked() + 1
        prefs.edit().putInt(PREF_TODAY_CALLS, calls).apply()
        refreshQuotaStatsLocked()
    }

    private fun incrementCacheHitLocked() {
        val hits = prefs.getInt(PREF_CACHE_HITS, 0) + 1
        prefs.edit().putInt(PREF_CACHE_HITS, hits).apply()
        refreshQuotaStatsLocked()
    }

    private fun refreshQuotaStatsLocked() {
        val now = System.currentTimeMillis()
        val todayCalls = getTodayCloudCallsLocked()
        val cacheHits = prefs.getInt(PREF_CACHE_HITS, 0)
        val cachedClips = cacheDir.listFiles { f ->
            f.isFile && (f.name.endsWith(".mp3") || f.name.endsWith(".wav")) && f.length() > MIN_VALID_AUDIO_BYTES
        }?.size ?: 0
        _quotaStats.value = VoiceQuotaStats(
            todayCloudCalls = todayCalls,
            dailySoftCap = DAILY_SOFT_CAP,
            cacheHitsSaved = cacheHits,
            cachedClipsCount = cachedClips,
            cooldownRemainingSec = 0,
            quotaSaverEnabled = quotaSaverEnabled,
            activeKeySlot = activeKeyIndex + 1,
            key1Configured = apiKeys[0] != null,
            key2Configured = apiKeys[1] != null,
            key1Exhausted = apiKeys[0] != null && now < keyExhaustedUntilMs[0],
            key2Exhausted = apiKeys[1] != null && now < keyExhaustedUntilMs[1],
            key1RemainingChars = keyRemainingChars[0],
            key2RemainingChars = keyRemainingChars[1],
        )
    }

    private fun prefExhaustedKey(idx: Int): String = "key_${idx + 1}_exhausted_until_ms"

    companion object {
        private const val TAG = "ElevenLabsDualKeyTts"
        private const val ELEVENLABS_BASE_URL = "https://api.elevenlabs.io/v1"
        private const val MODEL_MULTILINGUAL_V2 = "eleven_multilingual_v2"
        private const val MODEL_FLASH_V2_5 = "eleven_flash_v2_5"
        private const val CONNECT_TIMEOUT_MS = 3_500
        private const val READ_TIMEOUT_MS = 6_000
        private const val KEY_EXHAUSTED_COOLDOWN_MS = 30 * 60 * 1000L
        private const val MIN_CHARS_RESERVE = 25
        private const val MIN_VALID_AUDIO_BYTES = 1024
        private const val MAX_AUDIO_BYTES = 8 * 1024 * 1024
        private const val MAX_SPEECH_CHARS = 700
        private const val MAX_CACHED_CLIPS = 150
        private const val DAILY_SOFT_CAP = 300
        private const val PREF_ACTIVE_KEY_INDEX = "active_key_index"
        private const val PREF_QUOTA_DAY = "quota_day"
        private const val PREF_TODAY_CALLS = "today_calls"
        private const val PREF_CACHE_HITS = "cache_hits"
        private const val NO_INDIAN_VOICE_SENTINEL = "__NONE__"

        private fun cleanConfiguredKey(raw: String?, defaultPlaceholder: String): String? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isBlank()) return null
            if (trimmed.equals(defaultPlaceholder, ignoreCase = true)) return null
            if (trimmed.endsWith("_DEFAULT_VALUE", ignoreCase = true)) return null
            return trimmed
        }
    }
}
