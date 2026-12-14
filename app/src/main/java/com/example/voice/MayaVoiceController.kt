package com.example.voice

import android.Manifest
import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.ai.MayaOfflineResponder
import com.example.data.voice.ElevenLabsDualKeyTtsService
import com.example.data.voice.ElevenLabsGirlVoices
import com.example.data.voice.SynthesizedAudio
import com.example.data.voice.VoiceQuotaStats
import com.example.voice.offline.ActiveVoiceRoute
import com.example.voice.offline.AdaptiveVoiceRouter
import com.example.voice.offline.ModelDownloadState
import com.example.voice.offline.OfflineAuditEntry
import com.example.voice.offline.OfflineVoiceMode
import com.example.voice.offline.OfflineVoiceModelCatalog
import com.example.voice.offline.OfflineVoiceModelManager
import com.example.voice.offline.PocketPcmSynthesisResult
import com.example.voice.offline.PocketTtsHindiOfflineEngine
import com.example.voice.offline.VoiceRouteDecision
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

sealed interface VoiceUiState {
    data object Idle : VoiceUiState
    data class Listening(val partialText: String = "") : VoiceUiState
    data object Speaking : VoiceUiState
    data class Error(val message: String) : VoiceUiState
}

/**
 * Dual-Key ElevenLabs Girl Neural Voice (with instant Key 1 -> Key 2 credit auto-failover
 * and zero Gemini or robotic Android TTS fallback) & SpeechRecognizer controller.
 */
class MayaVoiceController(context: Context) {
    private val appContext = context.applicationContext
    private var speechRecognizer: SpeechRecognizer? = null
    private var currentLanguageKey = "hinglish"
    private var currentVoicePreset = ElevenLabsGirlVoices.DEFAULT_KEY

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lipSyncJob: Job? = null
    private var speakJob: Job? = null
    private var wakeRestartJob: Job? = null
    private var wakeCycleWatchdogJob: Job? = null
    private var bgAudioVadJob: Job? = null

    private var wakeWordEnabledDesired = false
    private var manualListeningActive = false
    private var wakeRecognizerRunning = false
    private var wakeCycleStartedAtMs = 0L
    private var wakeFollowUpUntilMs = 0L
    private var pendingFollowUpExtend = false

    @Volatile
    private var appInForeground = isProcessForegroundNow()
    private var useBgAudioRecordMode = !appInForeground
    private var consecutiveBgSpeechErrors = 0
    private var consecutiveWakeErrors = 0

    private var onWakeCommandCallback: ((String) -> Unit)? = null
    private var onWakeAudioClipCallback: (suspend (ByteArray, Boolean) -> Boolean)? = null

    private var wakeBannerJob: Job? = null

    private val _state = MutableStateFlow<VoiceUiState>(VoiceUiState.Idle)
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private val _wakeWordActive = MutableStateFlow(false)
    val wakeWordActive: StateFlow<Boolean> = _wakeWordActive.asStateFlow()

    private val _speakingCompleted = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val speakingCompleted: SharedFlow<Unit> = _speakingCompleted.asSharedFlow()

    private val _wakeBanner = MutableStateFlow<String?>(null)
    val wakeBanner: StateFlow<String?> = _wakeBanner.asStateFlow()

    /** Real-time normalized mouth openness (0f = closed, 1f = open vowel) synced to neural voice playback. */
    private val _mouthOpenness = MutableStateFlow(0f)
    val mouthOpenness: StateFlow<Float> = _mouthOpenness.asStateFlow()

    /** Real-time lip rounding (0f = relaxed/wide "ee/eh", 1f = rounded "oo/oh") for natural human articulation. */
    private val _mouthRoundness = MutableStateFlow(0f)
    val mouthRoundness: StateFlow<Float> = _mouthRoundness.asStateFlow()

    val isSpeechRecognitionAvailable: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(appContext)

    private val ttsService = ElevenLabsDualKeyTtsService(appContext)
    val cloudTtsStatus: StateFlow<String> = ttsService.lastCloudTtsStatus
    val voiceQuotaStats: StateFlow<VoiceQuotaStats> = ttsService.quotaStats
    private var mediaPlayer: MediaPlayer? = null

    @Volatile
    private var activeAudioTrack: AudioTrack? = null

    private val _isDeviceMediaMuted = MutableStateFlow(false)
    val isDeviceMediaMuted: StateFlow<Boolean> = _isDeviceMediaMuted.asStateFlow()

    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private var preferOfflineSpeech = false
    private val audioEffectsHelper = MayaAudioEffectsHelper()
    private val _audioEffectsStatus = MutableStateFlow(AudioEffectsStatus())
    val audioEffectsStatus: StateFlow<AudioEffectsStatus> = _audioEffectsStatus.asStateFlow()

    val offlineModelManager = OfflineVoiceModelManager(appContext)
    val pocketTtsHindiEngine = PocketTtsHindiOfflineEngine(appContext, offlineModelManager)
    val pocketTtsHindiStatus: StateFlow<String> = pocketTtsHindiEngine.status
    val modelDownloadState: StateFlow<ModelDownloadState> = offlineModelManager.downloadState
    @Volatile
    private var pendingSpeechAfterDownload: String? = null
    private var modelAutoDownloadJob: Job? = null
    private var offlineVoiceMode: OfflineVoiceMode = OfflineVoiceMode.AUTO_PREFER_ONLINE
    private val _offlineModelAudit = MutableStateFlow<List<OfflineAuditEntry>>(emptyList())
    val offlineModelAudit: StateFlow<List<OfflineAuditEntry>> = _offlineModelAudit.asStateFlow()
    private val _voiceRouteDecision = MutableStateFlow(
        VoiceRouteDecision(
            ttsRoute = ActiveVoiceRoute.ONLINE_ELEVENLABS,
            sttAvailableOffline = false,
            vadAvailableOffline = false,
            wakeWordAvailableOffline = false,
            reason = "Checking voice models…",
        )
    )
    val voiceRouteDecision: StateFlow<VoiceRouteDecision> = _voiceRouteDecision.asStateFlow()

    private fun computeCurrentVoiceRoute(): VoiceRouteDecision {
        val ttsSpec = if (currentLanguageKey.equals("english", ignoreCase = true)) {
            OfflineVoiceModelCatalog.PiperEnglishTts
        } else {
            OfflineVoiceModelCatalog.PiperHindiTts
        }
        return AdaptiveVoiceRouter.decide(
            mode = offlineVoiceMode,
            isNetworkAvailable = MayaOfflineResponder.isNetworkAvailable(appContext),
            sttStatus = offlineModelManager.checkModelStatus(OfflineVoiceModelCatalog.WhisperSmallStt),
            ttsStatus = offlineModelManager.checkModelStatus(ttsSpec),
            vadStatus = offlineModelManager.checkModelStatus(OfflineVoiceModelCatalog.SileroVad),
            wakeStatus = offlineModelManager.checkModelStatus(OfflineVoiceModelCatalog.WakeWordKws),
            pocketTtsHindiStatus = offlineModelManager.checkModelStatus(OfflineVoiceModelCatalog.PocketTtsHindiInt8),
            languageKey = currentLanguageKey,
        )
    }

    fun setOfflineVoiceMode(mode: OfflineVoiceMode) {
        offlineVoiceMode = mode
        refreshOfflineVoiceAudit()
    }

    fun refreshOfflineVoiceAudit() {
        scope.launch(Dispatchers.IO) {
            val audit = offlineModelManager.auditAllModels()
            val decision = computeCurrentVoiceRoute()
            _offlineModelAudit.value = audit
            _voiceRouteDecision.value = decision
        }
    }

    // Use CONTENT_TYPE_MUSIC + USAGE_MEDIA for MediaPlayer so Android Audio HAL / Dolby / Dirac
    // never applies narrowband telephony/speech bandpass filtering that makes human voices sound hollow.
    private val speechAudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    init {
        refreshDeviceMediaMuteState()
        refreshOfflineVoiceAudit()
    }

    private fun refreshDeviceMediaMuteState(): Boolean {
        val muted = runCatching {
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) <= 0
        }.getOrDefault(false)
        _isDeviceMediaMuted.value = muted
        return muted
    }

    private val speechAudioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                Log.w("MayaVoiceController", "[AUDIO_FOCUS] Focus lost ($focusChange); stopping playback")
                scope.launch { stopSpeaking() }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                Log.d("MayaVoiceController", "[AUDIO_FOCUS] Ducking speech volume")
                runCatching { mediaPlayer?.setVolume(0.25f, 0.25f) }
                runCatching { activeAudioTrack?.setVolume(0.25f) }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                Log.d("MayaVoiceController", "[AUDIO_FOCUS] Focus regained; restoring volume")
                runCatching { mediaPlayer?.setVolume(1.0f, 1.0f) }
                runCatching { activeAudioTrack?.setVolume(1.0f) }
            }
        }
    }

    private fun requestSpeechAudioFocus(): Boolean {
        return runCatching {
            val res = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(speechAudioAttributes)
                    .setOnAudioFocusChangeListener(speechAudioFocusListener)
                    .setAcceptsDelayedFocusGain(false)
                    .build()
                    .also { audioFocusRequest = it }
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    speechAudioFocusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
                )
            }
            val granted = res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            Log.d("MayaVoiceController", "[AUDIO_FOCUS] requestSpeechAudioFocus result=$res granted=$granted streamVol=${audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)}")
            granted
        }.getOrDefault(false)
    }

    private fun abandonSpeechAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(speechAudioFocusListener)
            }
        }
    }

    val isInForeground: Boolean
        get() = appInForeground

    val isCurrentlySpeakingOrListening: Boolean
        get() = manualListeningActive || speakJob?.isActive == true || _state.value is VoiceUiState.Speaking

    fun showWakeBanner(text: String, autoClearMs: Long = 3_600L) {
        wakeBannerJob?.cancel()
        _wakeBanner.value = text
        wakeBannerJob = scope.launch {
            delay(autoClearMs)
            if (_wakeBanner.value == text) {
                _wakeBanner.value = null
            }
        }
    }

    fun clearWakeBanner() {
        wakeBannerJob?.cancel()
        _wakeBanner.value = null
    }

    fun armFollowUpWindow(durationMs: Long = 16_000L) {
        pendingFollowUpExtend = true
        wakeFollowUpUntilMs = System.currentTimeMillis() + durationMs
    }

    fun finishSpeakingState() {
        lipSyncJob?.cancel()
        abandonSpeechAudioFocus()
        _mouthOpenness.value = 0f
        _mouthRoundness.value = 0f
        if (_state.value is VoiceUiState.Speaking) {
            _state.value = VoiceUiState.Idle
        }
        if (pendingFollowUpExtend) {
            pendingFollowUpExtend = false
            wakeFollowUpUntilMs = System.currentTimeMillis() + 18_000L
        }
        _speakingCompleted.tryEmit(Unit)
        scheduleWakeLoopRestartIfWanted(160L)
    }

    private fun hasAnyElevenLabsKeyConfigured(): Boolean {
        val k1 = com.example.BuildConfig.ELEVENLABS_API_KEY_1.trim()
        val k2 = com.example.BuildConfig.ELEVENLABS_API_KEY_2.trim()
        return (k1.isNotBlank() && !k1.contains("DEFAULT_VALUE")) ||
            (k2.isNotBlank() && !k2.contains("DEFAULT_VALUE"))
    }

    private fun startPocketTtsAutoDownloadIfNeeded(trigger: String) {
        if (modelAutoDownloadJob?.isActive == true ||
            modelDownloadState.value is ModelDownloadState.Downloading
        ) {
            return
        }
        modelAutoDownloadJob = scope.launch {
            Log.i("MayaVoiceController", "[POCKET_ONNX_DOWNLOAD] Auto-starting Pocket TTS Hindi download (trigger=$trigger)")
            downloadPocketTtsHindiModels(userConsentGranted = true)
        }
    }

    fun warmUp() {
        refreshDeviceMediaMuteState()
        ttsService.warmUp()
        scope.launch { ttsService.refreshKeyBalances() }
        scope.launch {
            val extractRes = withContext(Dispatchers.IO) {
                pocketTtsHindiEngine.ensureBundledAssetsExtracted()
            }
            refreshOfflineVoiceAudit()
            if (extractRes.isFailure &&
                OfflineVoiceModelManager.isUnmeteredNetworkAvailable(appContext) &&
                (!hasAnyElevenLabsKeyConfigured() || offlineVoiceMode == OfflineVoiceMode.PREFER_OFFLINE_IF_READY)
            ) {
                startPocketTtsAutoDownloadIfNeeded(trigger = "warmUp_unmetered")
            }
        }
    }

    suspend fun downloadPocketTtsHindiModels(userConsentGranted: Boolean = true): Result<File> {
        val result = pocketTtsHindiEngine.downloadMissingModels(userConsentGranted)
        refreshOfflineVoiceAudit()
        if (result.isSuccess) {
            if (_state.value is VoiceUiState.Error) {
                _state.value = VoiceUiState.Idle
            }
            val queued = pendingSpeechAfterDownload
            pendingSpeechAfterDownload = null
            if (!queued.isNullOrBlank() && !isCurrentlySpeakingOrListening) {
                Log.i("MayaVoiceController", "[TTS_DISPATCH] Models ready; auto-speaking queued Hindi text")
                speak(queued, isManualReplay = false)
            }
        }
        return result
    }

    fun speakOfflinePocketHindiSample(text: String) {
        if (text.isBlank()) return
        val clean = text.replace(Regex("\\s+"), " ").trim().take(750)
        wakeRestartJob?.cancel()
        val wasWakeActive = !manualListeningActive && (wakeRecognizerRunning || bgAudioVadJob?.isActive == true)
        if (wasWakeActive) {
            stopWakeRecognizerSilently()
        }
        val prevSpeakJob = speakJob
        stopSpeaking()
        speakJob = scope.launch {
            if (prevSpeakJob != null && prevSpeakJob.isActive) {
                withTimeoutOrNull(400L) { prevSpeakJob.cancelAndJoin() }
            }
            if (wasWakeActive) {
                stopBackgroundAudioRecordWakeLoopAndWait()
                delay(40L)
            }
            refreshDeviceMediaMuteState()
            ensureNormalAudioRouting()
            requestSpeechAudioFocus()
            Log.i("MayaVoiceController", "[TTS_DISPATCH] Direct offline Pocket TTS sample test: '$clean'")
            val pocketRes = withTimeoutOrNull(45_000L) {
                pocketTtsHindiEngine.synthesizeHindiPcm(clean, currentLanguageKey)
            }
            refreshOfflineVoiceAudit()
            val pcmResult = pocketRes?.getOrNull()
            if (pcmResult == null) {
                val reason = pocketRes?.exceptionOrNull()?.localizedMessage
                    ?: "Offline Pocket TTS synthesis failed or timed out"
                Log.w("MayaVoiceController", "[TTS_DISPATCH] Direct offline sample failed: $reason")
                _state.value = VoiceUiState.Error(reason)
                finishSpeakingState()
                return@launch
            }
            val played = playPcmWithAudioTrack(pcmResult.samples, pcmResult.sampleRate, clean)
            if (!played && isActive) {
                _state.value = VoiceUiState.Error("AudioTrack failed playing Pocket TTS PCM audio")
                finishSpeakingState()
            }
        }
    }

    fun refreshCloudVoice() {
        ttsService.resetCloudCooldown()
        scope.launch { ttsService.refreshKeyBalances() }
    }

    fun clearVoiceCache() {
        ttsService.clearCache()
    }

    fun updateTtsConfig(
        languageKey: String,
        voicePreset: String = currentVoicePreset,
        quotaSaverEnabled: Boolean = true,
        useCustomCsmVoice: Boolean = false,
        customCsmServerUrl: String = "",
    ) {
        currentLanguageKey = languageKey
        if (voicePreset.isNotBlank()) {
            currentVoicePreset = voicePreset
        }
        ttsService.setQuotaSaverEnabled(quotaSaverEnabled)
        ttsService.setCustomCsmServer(useCustomCsmVoice, customCsmServerUrl)
        _voiceRouteDecision.value = computeCurrentVoiceRoute()
    }

    fun setVoicePresetNow(voicePreset: String) {
        if (voicePreset.isBlank()) return
        currentVoicePreset = voicePreset
        stopSpeaking()
    }

    fun setAppInForeground(inForeground: Boolean) {
        if (appInForeground == inForeground) return
        appInForeground = inForeground
        if (!wakeWordEnabledDesired || manualListeningActive || _state.value is VoiceUiState.Speaking) {
            return
        }
        // Keep the single steady AudioRecord VAD stream alive seamlessly across foreground/background
        // without stopping and restarting the microphone hardware.
        if (bgAudioVadJob?.isActive == true) {
            return
        }
        if (inForeground) {
            consecutiveBgSpeechErrors = 0
            scheduleWakeLoopRestartIfWanted(350L)
        } else {
            if (shouldUsePersistentVad()) {
                useBgAudioRecordMode = true
                stopWakeRecognizerSilently()
                scheduleWakeLoopRestartIfWanted(300L)
            } else {
                // Never spin SpeechRecognizer rapidly in background — avoids mic ON/OFF blinking.
                stopWakeRecognizerSilently()
            }
        }
    }

    fun setWakeWordLoop(
        enabled: Boolean,
        languageKey: String = currentLanguageKey,
        onWakeAudioClip: (suspend (ByteArray, Boolean) -> Boolean)? = null,
        onWakeCommand: (String) -> Unit,
    ) {
        currentLanguageKey = languageKey
        onWakeCommandCallback = onWakeCommand
        if (onWakeAudioClip != null) {
            onWakeAudioClipCallback = onWakeAudioClip
        }
        wakeWordEnabledDesired = enabled
        if (!enabled) {
            wakeRestartJob?.cancel()
            _wakeWordActive.value = false
            if (!manualListeningActive) {
                stopWakeRecognizerSilently()
                stopBackgroundAudioRecordWakeLoop()
            }
            return
        }
        if (!manualListeningActive && _state.value !is VoiceUiState.Speaking) {
            if (shouldUsePersistentVad()) {
                useBgAudioRecordMode = true
            }
            if (!wakeRecognizerRunning && bgAudioVadJob?.isActive != true) {
                scheduleWakeLoopRestartIfWanted(300L)
            }
        }
    }

    fun ensureWakeLoopAliveIfIdle(delayMs: Long = 550L) {
        if (!wakeWordEnabledDesired || manualListeningActive) return
        if (_state.value is VoiceUiState.Speaking || speakJob?.isActive == true) return
        if (isPhoneCallOrCommActive()) return
        if (wakeRecognizerRunning && System.currentTimeMillis() - wakeCycleStartedAtMs > 18_000L) {
            Log.w("MayaVoiceController", "Stuck wake recognizer cycle detected; resetting")
            stopWakeRecognizerSilently()
        }
        if (wakeRecognizerRunning || bgAudioVadJob?.isActive == true) return
        if (wakeRestartJob?.isActive == true) return
        scheduleWakeLoopRestartIfWanted(delayMs)
    }

    private fun isPhoneCallOrCommActive(): Boolean {
        return runCatching {
            val mode = audioManager.mode
            mode == AudioManager.MODE_IN_CALL ||
                mode == AudioManager.MODE_IN_COMMUNICATION ||
                mode == AudioManager.MODE_RINGTONE
        }.getOrDefault(false)
    }

    private fun isProcessForegroundNow(): Boolean {
        return runCatching {
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return@runCatching false
            val pkg = appContext.packageName
            val inFgProc = am.runningAppProcesses.orEmpty().any { proc ->
                proc.processName == pkg &&
                    proc.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
            }
            val km = appContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            inFgProc && km?.isKeyguardLocked != true
        }.getOrDefault(false)
    }

    private fun shouldUsePersistentVad(): Boolean {
        return onWakeAudioClipCallback != null &&
            MayaOfflineResponder.isNetworkAvailable(appContext)
    }

    private fun shouldUseBackgroundVad(): Boolean = shouldUsePersistentVad()

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun stopWakeRecognizerSilently() {
        wakeCycleWatchdogJob?.cancel()
        wakeRecognizerRunning = false
        if (bgAudioVadJob?.isActive != true) {
            _wakeWordActive.value = false
        }
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
            speechRecognizer = null
        } catch (_: Exception) {
        }
    }

    private fun stopBackgroundAudioRecordWakeLoop() {
        bgAudioVadJob?.cancel()
        bgAudioVadJob = null
        if (!wakeRecognizerRunning) {
            _wakeWordActive.value = false
        }
    }

    private suspend fun stopBackgroundAudioRecordWakeLoopAndWait() {
        val job = bgAudioVadJob
        bgAudioVadJob = null
        if (job != null && job.isActive) {
            runCatching {
                withTimeoutOrNull(260L) {
                    job.cancelAndJoin()
                }
            }
        }
        if (!wakeRecognizerRunning) {
            _wakeWordActive.value = false
        }
    }

    private fun scheduleWakeLoopRestartIfWanted(delayMs: Long) {
        wakeRestartJob?.cancel()
        if (!wakeWordEnabledDesired || manualListeningActive || _state.value is VoiceUiState.Speaking) {
            return
        }
        if (!hasRecordAudioPermission() || isPhoneCallOrCommActive()) {
            _wakeWordActive.value = false
            return
        }
        val canUseAudioVad = shouldUsePersistentVad()
        if (!canUseAudioVad) {
            // Do NOT spin SpeechRecognizer in background (causes repeated mic ON/OFF indicator blinking).
            if (!appInForeground || !SpeechRecognizer.isRecognitionAvailable(appContext)) {
                _wakeWordActive.value = false
                return
            }
        }
        wakeRestartJob = scope.launch {
            delay(delayMs)
            if (!isActive || !wakeWordEnabledDesired || manualListeningActive ||
                _state.value is VoiceUiState.Speaking || isPhoneCallOrCommActive()
            ) {
                return@launch
            }
            if (shouldUsePersistentVad()) {
                useBgAudioRecordMode = true
                startBackgroundAudioRecordWakeLoop()
            } else if (appInForeground) {
                startWakeRecognizerCycle()
            } else {
                _wakeWordActive.value = false
            }
        }
    }

    /**
     * Single persistent AudioRecord VAD stream.
     * Keeps ONE AudioRecord open continuously while wake-word is active instead of stopping,
     * releasing, and recreating the microphone every few seconds (eliminates mic ON/OFF flicker).
     */
    private fun openBestAudioRecord(sampleRate: Int, bufferBytes: Int): Pair<AudioRecord, Int>? {
        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )
        for (source in sources) {
            val candidate = runCatching {
                @Suppress("MissingPermission")
                AudioRecord(
                    source,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes,
                )
            }.getOrNull()
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                val started = runCatching {
                    candidate.startRecording()
                    candidate.recordingState == AudioRecord.RECORDSTATE_RECORDING
                }.getOrDefault(false)
                if (started) {
                    return candidate to source
                }
            }
            runCatching { candidate?.release() }
        }
        return null
    }

    private fun startBackgroundAudioRecordWakeLoop() {
        if (!wakeWordEnabledDesired || manualListeningActive || _state.value is VoiceUiState.Speaking) return
        if (!hasRecordAudioPermission() || onWakeAudioClipCallback == null || isPhoneCallOrCommActive()) return
        if (bgAudioVadJob?.isActive == true) return

        stopWakeRecognizerSilently()
        bgAudioVadJob = scope.launch {
            _wakeWordActive.value = true
            var triggeredWake = false
            var initFailed = false
            var switchToMicRetry = false
            try {
                withContext(Dispatchers.IO) {
                    val sampleRate = 16_000
                    val minBuf = AudioRecord.getMinBufferSize(
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                    )
                    if (minBuf <= 0) {
                        initFailed = true
                        return@withContext
                    }
                    val bufferBytes = maxOf(minBuf * 2, sampleRate)
                    val opened = openBestAudioRecord(sampleRate, bufferBytes)
                    if (opened == null) {
                        initFailed = true
                        return@withContext
                    }
                    var recorder = opened.first
                    var activeSource = opened.second
                    _audioEffectsStatus.value = audioEffectsHelper.attachToSession(recorder.audioSessionId)

                    val frameSamples = 320 // 20ms at 16kHz
                    val frameBuf = ShortArray(frameSamples)
                    val preRollCapacity = 28 // ~560ms pre-roll so "Hey Maya" is never clipped
                    val preRoll = ArrayDeque<ByteArray>(preRollCapacity)
                    val captured = ByteArrayOutputStream()
                    var noiseFloor = 140.0
                    var speechActive = false
                    var speechFrames = 0
                    var silenceFrames = 0
                    var consecutiveZeroRmsFrames = 0

                    try {
                        while (isActive && wakeWordEnabledDesired && !manualListeningActive &&
                            _state.value !is VoiceUiState.Speaking && !isPhoneCallOrCommActive()
                        ) {
                            val read = recorder.read(frameBuf, 0, frameSamples)
                            if (read <= 0) {
                                Thread.sleep(20L)
                                continue
                            }
                            var sumSq = 0.0
                            val frameBytes = ByteArray(read * 2)
                            for (i in 0 until read) {
                                val s = frameBuf[i].toInt()
                                sumSq += s * s.toDouble()
                                frameBytes[i * 2] = (s and 0xFF).toByte()
                                frameBytes[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
                            }
                            val rms = sqrt(sumSq / read)
                            if (rms < 1.0) {
                                consecutiveZeroRmsFrames++
                                if (consecutiveZeroRmsFrames >= 60 && activeSource != MediaRecorder.AudioSource.MIC) {
                                    // Some OEMs silence VOICE_RECOGNITION when screen is off; swap cleanly to MIC
                                    Log.w("MayaVoiceController", "VOICE_RECOGNITION produced silent frames; switching to MIC")
                                    switchToMicRetry = true
                                    break
                                }
                            } else {
                                consecutiveZeroRmsFrames = 0
                            }

                            val threshold = maxOf(260.0, noiseFloor * 2.15)

                            if (!speechActive) {
                                if (rms < threshold) {
                                    noiseFloor = (noiseFloor * 0.96 + rms * 0.04).coerceIn(50.0, 900.0)
                                }
                                if (preRoll.size >= preRollCapacity) preRoll.removeFirst()
                                preRoll.addLast(frameBytes)
                                if (rms >= threshold) {
                                    speechFrames++
                                    if (speechFrames >= 3) { // ~60ms sustained speech onset
                                        speechActive = true
                                        silenceFrames = 0
                                        captured.reset()
                                        while (preRoll.isNotEmpty()) {
                                            captured.write(preRoll.removeFirst())
                                        }
                                    }
                                } else {
                                    speechFrames = 0
                                }
                            } else {
                                captured.write(frameBytes)
                                val utteranceDone = if (rms < threshold * 0.72) {
                                    silenceFrames++
                                    silenceFrames >= 24 // ~480ms trailing silence for snappy hands-free replies
                                } else {
                                    silenceFrames = 0
                                    false
                                }
                                val maxReached = captured.size() >= sampleRate * 2 * 60 / 10 // 6.0s max
                                if (utteranceDone || maxReached) {
                                    val pcm = captured.toByteArray()
                                    captured.reset()
                                    speechActive = false
                                    speechFrames = 0
                                    silenceFrames = 0
                                    if (pcm.size >= sampleRate / 2 &&
                                        MayaOfflineResponder.isNetworkAvailable(appContext)
                                    ) {
                                        val wav = wrapPcm16kMonoAsWav(pcm, sampleRate)
                                        val inFollowUp = System.currentTimeMillis() < wakeFollowUpUntilMs
                                        val triggered = runCatching {
                                            onWakeAudioClipCallback?.invoke(wav, inFollowUp) ?: false
                                        }.getOrDefault(false)
                                        if (triggered) {
                                            triggeredWake = true
                                            pendingFollowUpExtend = true
                                            wakeFollowUpUntilMs = System.currentTimeMillis() + 20_000L
                                            break
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        audioEffectsHelper.release()
                        runCatching {
                            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                                recorder.stop()
                            }
                        }
                        runCatching { recorder.release() }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MayaVoiceController", "Persistent AudioRecord wake loop interrupted", e)
            } finally {
                if (!wakeRecognizerRunning) {
                    _wakeWordActive.value = false
                }
            }
            if (initFailed) {
                if (wakeWordEnabledDesired && !manualListeningActive && hasRecordAudioPermission()) {
                    scheduleWakeLoopRestartIfWanted(2_500L)
                }
            } else if (switchToMicRetry && wakeWordEnabledDesired && !manualListeningActive) {
                scheduleWakeLoopRestartIfWanted(300L)
            } else if (triggeredWake && wakeWordEnabledDesired && !manualListeningActive &&
                _state.value !is VoiceUiState.Speaking && speakJob?.isActive != true
            ) {
                scheduleWakeLoopRestartIfWanted(350L)
            }
        }
    }

    private fun wrapPcm16kMonoAsWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val dataSize = pcm.size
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
        return ByteArray(header.size + pcm.size).also { out ->
            System.arraycopy(header, 0, out, 0, header.size)
            System.arraycopy(pcm, 0, out, header.size, pcm.size)
        }
    }

    private fun startWakeRecognizerCycle() {
        if (!wakeWordEnabledDesired || manualListeningActive || _state.value is VoiceUiState.Speaking) return
        if (!hasRecordAudioPermission() || !SpeechRecognizer.isRecognitionAvailable(appContext)) {
            _wakeWordActive.value = false
            return
        }
        try {
            stopBackgroundAudioRecordWakeLoop()
            runCatching {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            }
            speechRecognizer = null

            val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
            speechRecognizer = recognizer
            wakeRecognizerRunning = true
            wakeCycleStartedAtMs = System.currentTimeMillis()
            _wakeWordActive.value = true

            wakeCycleWatchdogJob?.cancel()
            wakeCycleWatchdogJob = scope.launch {
                delay(12_000L)
                if (wakeRecognizerRunning && speechRecognizer === recognizer) {
                    Log.w("MayaVoiceController", "Wake recognizer timed out without callback; recovering")
                    stopWakeRecognizerSilently()
                    if (!appInForeground && onWakeAudioClipCallback != null &&
                        MayaOfflineResponder.isNetworkAvailable(appContext)
                    ) {
                        useBgAudioRecordMode = true
                    }
                    scheduleWakeLoopRestartIfWanted(300L)
                }
            }

            var lastPartialMatchedWake: String? = null
            var lastAnyPartial = ""
            var handledThisCycle = false

            fun dispatchWakeTranscript(candidates: List<String>) {
                if (handledThisCycle || manualListeningActive) return
                val now = System.currentTimeMillis()
                val matchedCandidate = candidates.firstOrNull { containsMayaWakeWord(it) }
                val best = candidates.firstOrNull { it.isNotBlank() }.orEmpty().trim()
                if (matchedCandidate != null) {
                    handledThisCycle = true
                    showWakeBanner("Hey Maya · Wake phrase sun li")
                    val stripped = stripMayaWakePrefix(matchedCandidate)
                    if (stripped.isBlank()) {
                        pendingFollowUpExtend = true
                        wakeFollowUpUntilMs = now + 18_000L
                        onWakeCommandCallback?.invoke("__WAKE_PING__")
                    } else {
                        pendingFollowUpExtend = false
                        wakeFollowUpUntilMs = 0L
                        onWakeCommandCallback?.invoke(stripped)
                    }
                } else if (now < wakeFollowUpUntilMs && best.isNotBlank()) {
                    handledThisCycle = true
                    pendingFollowUpExtend = false
                    wakeFollowUpUntilMs = 0L
                    onWakeCommandCallback?.invoke(best)
                } else {
                    scheduleWakeLoopRestartIfWanted(300L)
                }
            }

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _wakeWordActive.value = true
                    consecutiveBgSpeechErrors = 0
                    consecutiveWakeErrors = 0
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    wakeCycleWatchdogJob?.cancel()
                    wakeRecognizerRunning = false
                    if (speechRecognizer === recognizer) {
                        runCatching { recognizer.destroy() }
                        speechRecognizer = null
                    }
                    if (manualListeningActive || handledThisCycle) return

                    // Rescue wake-word if Google spotted "Maya" in partial speech before ANY error
                    val rescuedPartial = lastPartialMatchedWake
                        ?: lastAnyPartial.takeIf { it.isNotBlank() && System.currentTimeMillis() < wakeFollowUpUntilMs }
                    if (rescuedPartial != null) {
                        consecutiveWakeErrors = 0
                        dispatchWakeTranscript(listOf(rescuedPartial))
                        return
                    }

                    val isBgBlockedError = error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ||
                        error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                        error == SpeechRecognizer.ERROR_CLIENT ||
                        error == SpeechRecognizer.ERROR_AUDIO ||
                        error >= 10
                    if (!appInForeground && isBgBlockedError) {
                        consecutiveBgSpeechErrors++
                        if (consecutiveBgSpeechErrors >= 1 &&
                            onWakeAudioClipCallback != null &&
                            MayaOfflineResponder.isNetworkAvailable(appContext)
                        ) {
                            useBgAudioRecordMode = true
                            scheduleWakeLoopRestartIfWanted(250L)
                            return
                        }
                    }

                    consecutiveWakeErrors = (consecutiveWakeErrors + 1).coerceAtMost(6)
                    val backoffMultiplier = when (consecutiveWakeErrors) {
                        1 -> 1L
                        2 -> 2L
                        3 -> 4L
                        4 -> 8L
                        else -> 15L
                    }

                    when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            scheduleWakeLoopRestartIfWanted((2_500L * backoffMultiplier).coerceAtMost(30_000L))
                        }
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                            preferOfflineSpeech = !MayaOfflineResponder.isNetworkAvailable(appContext)
                            scheduleWakeLoopRestartIfWanted((1_500L * backoffMultiplier).coerceAtMost(30_000L))
                        }
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                        SpeechRecognizer.ERROR_CLIENT,
                        SpeechRecognizer.ERROR_AUDIO -> {
                            scheduleWakeLoopRestartIfWanted((1_800L * backoffMultiplier).coerceAtMost(30_000L))
                        }
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                            if (MayaOfflineResponder.isNetworkAvailable(appContext)) {
                                preferOfflineSpeech = false
                            }
                            scheduleWakeLoopRestartIfWanted((800L * backoffMultiplier).coerceAtMost(12_000L))
                        }
                        else -> {
                            if (MayaOfflineResponder.isNetworkAvailable(appContext)) {
                                preferOfflineSpeech = false
                            }
                            scheduleWakeLoopRestartIfWanted((1_200L * backoffMultiplier).coerceAtMost(30_000L))
                        }
                    }
                }

                override fun onResults(results: Bundle?) {
                    wakeCycleWatchdogJob?.cancel()
                    wakeRecognizerRunning = false
                    consecutiveBgSpeechErrors = 0
                    consecutiveWakeErrors = 0
                    if (speechRecognizer === recognizer) {
                        runCatching { recognizer.destroy() }
                        speechRecognizer = null
                    }
                    if (manualListeningActive || handledThisCycle) return

                    val alternatives = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        .orEmpty()
                        .map { it.trim() }
                        .filter { it.isNotBlank() }

                    val combined = buildList {
                        addAll(alternatives)
                        lastPartialMatchedWake?.let { add(it) }
                        if (lastAnyPartial.isNotBlank()) add(lastAnyPartial)
                    }
                    if (combined.isEmpty()) {
                        scheduleWakeLoopRestartIfWanted(350L)
                        return
                    }
                    dispatchWakeTranscript(combined)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (manualListeningActive || handledThisCycle) return
                    val partials = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        .orEmpty()
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                    val bestPartial = partials.firstOrNull().orEmpty()
                    if (bestPartial.isNotBlank()) {
                        lastAnyPartial = bestPartial
                    }
                    val matched = partials.firstOrNull { containsMayaWakeWord(it) }
                    if (matched != null) {
                        lastPartialMatchedWake = matched
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val isOffline = !MayaOfflineResponder.isNetworkAvailable(appContext)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 480L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 360L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 240L)
                if (isOffline || preferOfflineSpeech) {
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
                val langTag = if (currentLanguageKey == "hindi") "hi-IN" else "en-IN"
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
            }
            recognizer.startListening(intent)
        } catch (e: Exception) {
            wakeCycleWatchdogJob?.cancel()
            wakeRecognizerRunning = false
            _wakeWordActive.value = false
            Log.w("MayaVoiceController", "Wake loop recognizer cycle failed, retrying", e)
            if (!appInForeground && onWakeAudioClipCallback != null &&
                MayaOfflineResponder.isNetworkAvailable(appContext)
            ) {
                useBgAudioRecordMode = true
                scheduleWakeLoopRestartIfWanted(300L)
            } else {
                scheduleWakeLoopRestartIfWanted(1400L)
            }
        }
    }

    private fun containsMayaWakeWord(text: String): Boolean {
        val lower = text.lowercase()
        return Regex("\\b(maya|maaya|miya|mia|maia|mayaa|miyaan|meya|maiya|mahia|mahiya|mya|mahi|may)\\b").containsMatchIn(lower) ||
            Regex("\\b(ma+\\s+ya+|maa\\s+ya+)\\b").containsMatchIn(lower) ||
            text.contains("माया") ||
            text.contains("मया") ||
            text.contains("मैया")
    }

    private fun stripMayaWakePrefix(text: String): String {
        val cleaned = text
            .replace(Regex("\\b(hey|hi|hello|sun|suno|ok|okay|oy|oye|are|arey)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\b(maya|maaya|miya|mia|maia|mayaa|miyaan|meya|maiya|mahia|mahiya|mya|mahi|ji)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\b(ma+|maa)\\s+(ya+|yaa)\\b", RegexOption.IGNORE_CASE), " ")
            .replace("माया", " ")
            .replace("मया", " ")
            .replace("मैया", " ")
            .replace(Regex("[,.:;!?]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (cleaned.equals("bolo", true) || cleaned.equals("haan", true) || cleaned.equals("ji", true)) "" else cleaned
    }

    fun startListening(languageKey: String, onFinalTranscript: (String) -> Unit) {
        wakeRestartJob?.cancel()
        stopBackgroundAudioRecordWakeLoop()
        wakeCycleWatchdogJob?.cancel()
        wakeRecognizerRunning = false
        _wakeWordActive.value = false
        manualListeningActive = true
        stopSpeaking()
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            manualListeningActive = false
            _state.value = VoiceUiState.Error("Voice mic service unavailable here — tap Maya or type below!")
            return
        }
        try {
            runCatching {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            }
            speechRecognizer = null
            val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
            speechRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _state.value = VoiceUiState.Listening("")
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    manualListeningActive = false
                    if (speechRecognizer === recognizer) {
                        runCatching { recognizer.destroy() }
                        speechRecognizer = null
                    }
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network speech error"
                        SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that — try speaking again"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out"
                        else -> "Speech recognizer stopped ($error)"
                    }
                    _state.value = VoiceUiState.Error(msg)
                    scheduleWakeLoopRestartIfWanted(1200L)
                }

                override fun onResults(results: Bundle?) {
                    manualListeningActive = false
                    if (speechRecognizer === recognizer) {
                        runCatching { recognizer.destroy() }
                        speechRecognizer = null
                    }
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                        .trim()
                    _state.value = VoiceUiState.Idle
                    if (text.isNotBlank()) {
                        onFinalTranscript(text)
                    } else {
                        scheduleWakeLoopRestartIfWanted(700L)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        _state.value = VoiceUiState.Listening(partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 480L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 360L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 240L)
                if (!MayaOfflineResponder.isNetworkAvailable(appContext)) {
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
                val langTag = if (languageKey == "hindi") "hi-IN" else "en-IN"
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
            }
            _state.value = VoiceUiState.Listening("")
            recognizer.startListening(intent)
        } catch (e: Exception) {
            manualListeningActive = false
            _state.value = VoiceUiState.Error(e.localizedMessage ?: "Failed to start microphone")
            scheduleWakeLoopRestartIfWanted(1200L)
        }
    }

    fun stopListening() {
        val wasManual = manualListeningActive
        manualListeningActive = false
        if (wasManual) {
            try {
                speechRecognizer?.stopListening()
                speechRecognizer?.cancel()
            } catch (_: Exception) {
            }
            if (_state.value is VoiceUiState.Listening) {
                _state.value = VoiceUiState.Idle
            }
            scheduleWakeLoopRestartIfWanted(550L)
        } else if (_state.value is VoiceUiState.Listening) {
            _state.value = VoiceUiState.Idle
        }
    }

    fun stopManualListeningOnly() {
        if (!manualListeningActive) return
        stopListening()
    }

    private fun ensureNormalAudioRouting() {
        runCatching {
            if (audioManager.mode == AudioManager.MODE_IN_COMMUNICATION) {
                audioManager.mode = AudioManager.MODE_NORMAL
            }
        }
    }

    private sealed interface AdaptiveSpeechPayload {
        data class CloudAudio(val audio: SynthesizedAudio) : AdaptiveSpeechPayload
        data class OfflinePocketPcm(val pcm: PocketPcmSynthesisResult) : AdaptiveSpeechPayload
    }

    private data class AdaptiveSpeechOutcome(
        val payload: AdaptiveSpeechPayload? = null,
        val failureReason: String? = null,
    )

    fun speak(text: String, isManualReplay: Boolean = false) {
        if (text.isBlank()) return
        val withoutJson = com.example.control.MayaCommandParser.stripJsonAndCommandBlocks(text)
        val clean = withoutJson
            .replace(Regex("[*_`#>]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(750)
        if (clean.isBlank()) return

        Log.i(
            "MayaVoiceController",
            "[TTS_DISPATCH] speak() called lang=$currentLanguageKey mode=$offlineVoiceMode manual=$isManualReplay len=${clean.length} text='${clean.take(120)}'",
        )

        wakeRestartJob?.cancel()
        val wasWakeActive = !manualListeningActive && (wakeRecognizerRunning || bgAudioVadJob?.isActive == true)
        if (wasWakeActive) {
            stopWakeRecognizerSilently()
        }
        val prevSpeakJob = speakJob
        stopSpeaking()

        speakJob = scope.launch {
            if (prevSpeakJob != null && prevSpeakJob.isActive) {
                withTimeoutOrNull(400L) { prevSpeakJob.cancelAndJoin() }
            }
            // Ensure microphone AudioRecord is 100% stopped & released BEFORE speaker playback starts
            // so Android Audio HAL never applies narrowband AEC/telephony muffling to Maya's voice.
            if (wasWakeActive) {
                stopBackgroundAudioRecordWakeLoopAndWait()
                delay(15L)
            }
            refreshDeviceMediaMuteState()
            ensureNormalAudioRouting()
            requestSpeechAudioFocus()

            var playedAudio = false
            var playbackFailure: String? = null
            try {
                val outcome = resolveAdaptiveSpeech(clean, isManualReplay)
                when (val payload = outcome.payload) {
                    is AdaptiveSpeechPayload.OfflinePocketPcm -> {
                        if (isActive) {
                            ensureNormalAudioRouting()
                            Log.i(
                                "MayaVoiceController",
                                "[AUDIO_PLAYBACK] Routing Pocket TTS Hindi PCM (${payload.pcm.samples.size} samples @ ${payload.pcm.sampleRate}Hz, ${payload.pcm.durationMs}ms) to AudioTrack",
                            )
                            playedAudio = playPcmWithAudioTrack(
                                samples = payload.pcm.samples,
                                sampleRate = payload.pcm.sampleRate,
                                spokenText = clean,
                            )
                            if (!playedAudio) {
                                // Secondary fallback: try playing the written WAV via MediaPlayer
                                Log.w("MayaVoiceController", "[AUDIO_PLAYBACK] AudioTrack failed; attempting MediaPlayer on ${payload.pcm.wavFile.name}")
                                playedAudio = playAudioFileWithMediaPlayer(payload.pcm.wavFile.absolutePath, clean)
                            }
                            if (!playedAudio) {
                                playbackFailure = "Offline audio playback failed on AudioTrack & MediaPlayer"
                            }
                        }
                    }
                    is AdaptiveSpeechPayload.CloudAudio -> {
                        val audioFile = File(payload.audio.filePath)
                        if (audioFile.exists() && audioFile.length() > 1024L && isActive) {
                            ensureNormalAudioRouting()
                            Log.i(
                                "MayaVoiceController",
                                "[AUDIO_PLAYBACK] Playing '${audioFile.name}' (${audioFile.length()}B, label=${payload.audio.voiceLabel})",
                            )
                            playedAudio = playAudioFileWithMediaPlayer(payload.audio.filePath, clean)
                            if (!playedAudio && payload.audio.filePath.endsWith(".wav", ignoreCase = true)) {
                                Log.w("MayaVoiceController", "[AUDIO_PLAYBACK] MediaPlayer failed on WAV; attempting direct AudioTrack WAV fallback")
                                playedAudio = playWavFileWithAudioTrack(audioFile, clean)
                            }
                            if (!playedAudio) {
                                playbackFailure = "Playback failed for ${audioFile.name}"
                            }
                        } else {
                            playbackFailure = "Synthesized audio file missing or empty"
                        }
                    }
                    null -> {
                        playbackFailure = outcome.failureReason
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MayaVoiceController", "[AUDIO_PLAYBACK] Speech synthesis/playback failed", e)
                playbackFailure = e.localizedMessage ?: e.javaClass.simpleName
            }

            if (!playedAudio && isActive) {
                val visibleErr = playbackFailure ?: cloudTtsStatus.value.takeIf {
                    it.contains("failed", true) || it.contains("not set", true) || it.contains("missing", true)
                }
                if (!visibleErr.isNullOrBlank()) {
                    Log.w("MayaVoiceController", "[TTS_DISPATCH] No voice played: $visibleErr")
                    _state.value = VoiceUiState.Error(visibleErr)
                }
                finishSpeakingState()
            }
        }
    }

    private suspend fun playAudioFileWithMediaPlayer(filePath: String, spokenText: String): Boolean {
        val lipStepMs = 32
        // Fast path: WAV envelope extraction is pure memory math (<3ms). For MP3/M4A, NEVER block
        // audio playback on full MediaCodec decoding — start MediaPlayer IMMEDIATELY with instant
        // syllable lip-sync, and seamlessly upgrade to exact audio envelope once decoded in background!
        val instantWavLipTrack = if (filePath.endsWith(".wav", ignoreCase = true)) {
            withContext(Dispatchers.IO) { extractWavLipSyncTrackFast(filePath, stepMs = lipStepMs) }
        } else {
            null
        }
        val mp = runCatching {
            withContext(Dispatchers.IO) {
                MediaPlayer().apply {
                    setAudioAttributes(speechAudioAttributes)
                    setVolume(1.0f, 1.0f)
                    setDataSource(filePath)
                    prepare()
                }
            }
        }.onFailure { e ->
            Log.w("MayaVoiceController", "[AUDIO_PLAYBACK] MediaPlayer prepare failed for $filePath", e)
        }.getOrNull() ?: return false

        val durMs = runCatching { mp.duration }.getOrDefault(0)
        if (durMs <= 80) {
            Log.w("MayaVoiceController", "[AUDIO_PLAYBACK] MediaPlayer invalid duration=${durMs}ms for $filePath")
            runCatching { mp.release() }
            return false
        }

        mediaPlayer = mp
        _state.value = VoiceUiState.Speaking
        mp.setOnCompletionListener { player ->
            scope.launch {
                runCatching { player.release() }
                if (mediaPlayer === player) mediaPlayer = null
                finishSpeakingState()
            }
        }
        mp.setOnErrorListener { player, what, extra ->
            scope.launch {
                Log.w("MayaVoiceController", "[AUDIO_PLAYBACK] MediaPlayer error what=$what extra=$extra")
                runCatching { player.release() }
                if (mediaPlayer === player) mediaPlayer = null
                if (isActive) finishSpeakingState()
            }
            true
        }

        return try {
            mp.start()
            if (mp.isPlaying) {
                Log.i("MayaVoiceController", "[AUDIO_PLAYBACK] MediaPlayer started instantly (dur=${durMs}ms, instantLip=${instantWavLipTrack != null})")
                if (instantWavLipTrack != null && instantWavLipTrack.openness.isNotEmpty()) {
                    startEnvelopeLipSync(mp, instantWavLipTrack, stepMs = lipStepMs)
                } else {
                    startMediaPlayerLipSync(mp, spokenText)
                    // Upgrade asynchronously to exact decoded RMS envelope without blocking start
                    scope.launch {
                        val decodedTrack = extractHumanLipSyncTrack(filePath, stepMs = lipStepMs)
                        if (decodedTrack != null && decodedTrack.openness.isNotEmpty() &&
                            mediaPlayer === mp && _state.value is VoiceUiState.Speaking
                        ) {
                            startEnvelopeLipSync(mp, decodedTrack, stepMs = lipStepMs)
                        }
                    }
                }
                true
            } else {
                Log.w("MayaVoiceController", "[AUDIO_PLAYBACK] MediaPlayer failed to start")
                runCatching { mp.release() }
                if (mediaPlayer === mp) mediaPlayer = null
                false
            }
        } catch (e: Exception) {
            Log.w("MayaVoiceController", "[AUDIO_PLAYBACK] MediaPlayer start exception", e)
            runCatching { mp.release() }
            if (mediaPlayer === mp) mediaPlayer = null
            false
        }
    }

    private suspend fun playWavFileWithAudioTrack(wavFile: File, spokenText: String): Boolean {
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = wavFile.readBytes()
                if (bytes.size < 46) return@runCatching null
                val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                var offset = 12
                var sampleRate = 24_000
                var bits = 16
                var channels = 1
                var dataOffset = -1
                var dataSize = 0
                while (offset + 8 <= bytes.size) {
                    val id = String(bytes, offset, 4, Charsets.US_ASCII)
                    val size = buf.getInt(offset + 4).coerceAtLeast(0)
                    val chunkStart = offset + 8
                    if (id == "fmt " && chunkStart + 16 <= bytes.size) {
                        channels = (buf.getShort(chunkStart + 2).toInt() and 0xFFFF).coerceIn(1, 2)
                        sampleRate = buf.getInt(chunkStart + 4).coerceIn(8_000, 48_000)
                        bits = buf.getShort(chunkStart + 14).toInt() and 0xFFFF
                    } else if (id == "data") {
                        dataOffset = chunkStart
                        dataSize = minOf(size, bytes.size - chunkStart)
                        break
                    }
                    offset = chunkStart + size + (size and 1)
                }
                if (bits != 16 || dataOffset < 0 || dataSize < 4) return@runCatching null
                val totalShorts = dataSize / 2
                val sb = ByteBuffer.wrap(bytes, dataOffset, totalShorts * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                val frames = totalShorts / channels
                val floats = FloatArray(frames) { i -> sb.get(i * channels) / 32768.0f }
                floats to sampleRate
            }.getOrNull()
        } ?: return false
        return playPcmWithAudioTrack(decoded.first, decoded.second, spokenText)
    }

    private suspend fun playPcmWithAudioTrack(
        samples: FloatArray,
        sampleRate: Int,
        spokenText: String,
    ): Boolean {
        if (samples.isEmpty() || sampleRate <= 0) return false
        val pcm16 = ShortArray(samples.size) { i ->
            (samples[i].coerceIn(-1.0f, 1.0f) * 32767.0f).roundToInt().coerceIn(-32768, 32767).toShort()
        }
        val minBufBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(sampleRate / 4)
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(speechAudioAttributes)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(maxOf(minBufBytes * 2, sampleRate))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.onFailure { e ->
            Log.e("MayaVoiceController", "[AUDIO_PLAYBACK] AudioTrack.Builder failed", e)
        }.getOrNull() ?: return false

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            Log.e("MayaVoiceController", "[AUDIO_PLAYBACK] AudioTrack not initialized (state=${track.state})")
            runCatching { track.release() }
            return false
        }

        activeAudioTrack = track
        _state.value = VoiceUiState.Speaking
        Log.i("MayaVoiceController", "[AUDIO_PLAYBACK] AudioTrack started @ ${sampleRate}Hz, ${pcm16.size} PCM16 samples for '${spokenText.take(40)}'")

        var completedCleanly = false
        try {
            withContext(Dispatchers.IO) {
                track.setVolume(1.0f)
                val tunedParams = runCatching {
                    val params = track.playbackParams
                    params.pitch = 1.06f
                    params.speed = 1.02f
                    track.playbackParams = params
                    "pitch=1.06,speed=1.02"
                }.onFailure { e ->
                    Log.w("MayaVoiceController", "[AUDIO_PLAYBACK] PlaybackParams tuning skipped: ${e.message}")
                }.getOrDefault("pitch=1.00,speed=1.00")
                Log.d("MayaVoiceController", "[AUDIO_PLAYBACK] AudioTrack active tuning: $tunedParams")
                track.play()
                val chunkSize = ((sampleRate * 30) / 1000).coerceAtLeast(240)
                var offset = 0
                var smoothedOpen = 0f
                var smoothedRound = 0.25f

                while (isActive &&
                    activeAudioTrack === track &&
                    offset < pcm16.size
                ) {
                    val count = minOf(chunkSize, pcm16.size - offset)
                    // Update real-time lip-sync from this chunk before blocking write
                    var sumSq = 0.0
                    var zeroCrossings = 0
                    var prev = 0.0
                    for (i in 0 until count) {
                        val s = pcm16[offset + i] / 32768.0
                        sumSq += s * s
                        if ((s >= 0.0 && prev < 0.0) || (s < 0.0 && prev >= 0.0)) zeroCrossings++
                        prev = s
                    }
                    val rms = sqrt(sumSq / count).toFloat()
                    val zcrNorm = ((zeroCrossings.toFloat() * sampleRate) / (2f * count) / 3200f).coerceIn(0f, 1f)
                    val targetOpen = ((rms - 0.01f) / 0.14f).coerceIn(0f, 0.90f)
                    val targetRound = (0.14f + 0.72f * ((0.52f - zcrNorm) / 0.36f).coerceIn(0f, 1f)).coerceIn(0.10f, 0.88f)
                    val alpha = if (targetOpen >= smoothedOpen) 0.78f else 0.58f
                    smoothedOpen = smoothedOpen * (1f - alpha) + targetOpen * alpha
                    if (targetOpen < 0.04f && smoothedOpen < 0.04f) smoothedOpen = 0f
                    smoothedRound = smoothedRound * 0.68f + targetRound * 0.32f
                    _mouthOpenness.value = smoothedOpen.coerceIn(0f, 1f)
                    _mouthRoundness.value = smoothedRound.coerceIn(0f, 1f)

                    val written = track.write(pcm16, offset, count, AudioTrack.WRITE_BLOCKING)
                    if (written < 0 || (written == 0 && track.playState != AudioTrack.PLAYSTATE_PLAYING)) {
                        Log.w("MayaVoiceController", "[AUDIO_PLAYBACK] AudioTrack write stopped code=$written playState=${track.playState}")
                        break
                    }
                    offset += written
                }
                if (offset >= pcm16.size && activeAudioTrack === track) {
                    // Wait slightly so tail ring buffer drains smoothly out of speakers
                    val drainMs = ((minBufBytes.toLong() * 1000L) / (sampleRate * 2L)).coerceIn(60L, 260L)
                    delay(drainMs)
                    completedCleanly = true
                }
            }
            Log.i("MayaVoiceController", "[AUDIO_PLAYBACK] AudioTrack finished cleanly=$completedCleanly")
            return completedCleanly
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("MayaVoiceController", "[AUDIO_PLAYBACK] AudioTrack playback exception", e)
            return false
        } finally {
            _mouthOpenness.value = 0f
            _mouthRoundness.value = 0f
            if (activeAudioTrack === track) {
                activeAudioTrack = null
            }
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
            if (completedCleanly) {
                finishSpeakingState()
            }
        }
    }

    private suspend fun resolveAdaptiveSpeech(clean: String, isManualReplay: Boolean): AdaptiveSpeechOutcome {
        val isNetworkOnline = MayaOfflineResponder.isNetworkAvailable(appContext)
        val isHindiOrHinglish = !currentLanguageKey.equals("english", ignoreCase = true)
        val routeDecision = computeCurrentVoiceRoute().also { _voiceRouteDecision.value = it }
        var offlineFailureReason: String? = null

        Log.i(
            "MayaVoiceController",
            "[TTS_DISPATCH] resolveAdaptiveSpeech route=${routeDecision.ttsRoute} online=$isNetworkOnline lang=$currentLanguageKey mode=$offlineVoiceMode",
        )

        suspend fun tryOnlineCloud(): AdaptiveSpeechPayload.CloudAudio? =
            withTimeoutOrNull(if (isManualReplay) 14_000L else 10_000L) {
                ttsService.synthesizeSpeech(
                    text = clean,
                    voiceName = currentVoicePreset,
                    languageKey = currentLanguageKey,
                    isManualReplay = isManualReplay,
                )
            }?.let { AdaptiveSpeechPayload.CloudAudio(it) }

        suspend fun tryOfflinePocketHindi(): AdaptiveSpeechPayload.OfflinePocketPcm? {
            if (!isHindiOrHinglish || offlineVoiceMode == OfflineVoiceMode.ONLINE_ONLY) return null
            val res = withTimeoutOrNull(if (isManualReplay) 25_000L else 18_000L) {
                pocketTtsHindiEngine.synthesizeHindiPcm(clean, currentLanguageKey)
            }
            refreshOfflineVoiceAudit()
            if (res == null) {
                offlineFailureReason = "Pocket TTS Hindi synthesis timed out"
                Log.w("MayaVoiceController", "[TTS_DISPATCH] $offlineFailureReason")
                return null
            }
            if (res.isFailure) {
                val missing = offlineModelManager.checkModelStatus(OfflineVoiceModelCatalog.PocketTtsHindiInt8)
                if (missing is com.example.voice.offline.OfflineModelAvailability.MissingFiles) {
                    pendingSpeechAfterDownload = clean
                    if (modelDownloadState.value is ModelDownloadState.Downloading ||
                        modelAutoDownloadJob?.isActive == true
                    ) {
                        offlineFailureReason = "Downloading Hindi voice (~182 MB)… Maya will speak automatically"
                    } else if (OfflineVoiceModelManager.isUnmeteredNetworkAvailable(appContext)) {
                        startPocketTtsAutoDownloadIfNeeded(trigger = "speak_unmetered")
                        offlineFailureReason = "Downloading Hindi voice (~182 MB)… Maya will speak automatically"
                    } else {
                        offlineFailureReason = res.exceptionOrNull()?.localizedMessage ?: "Pocket TTS Hindi synthesis failed"
                    }
                } else {
                    offlineFailureReason = res.exceptionOrNull()?.localizedMessage ?: "Pocket TTS Hindi synthesis failed"
                }
                Log.w("MayaVoiceController", "[TTS_DISPATCH] Offline Pocket TTS unavailable: $offlineFailureReason")
                return null
            }
            return AdaptiveSpeechPayload.OfflinePocketPcm(res.getOrThrow())
        }

        if (isHindiOrHinglish && offlineVoiceMode != OfflineVoiceMode.ONLINE_ONLY) {
            when {
                offlineVoiceMode == OfflineVoiceMode.PREFER_OFFLINE_IF_READY || !isNetworkOnline -> {
                    tryOfflinePocketHindi()?.let { return AdaptiveSpeechOutcome(it) }
                    tryOnlineCloud()?.let { return AdaptiveSpeechOutcome(it) }
                    return AdaptiveSpeechOutcome(null, offlineFailureReason ?: cloudTtsStatus.value)
                }
                routeDecision.ttsRoute == ActiveVoiceRoute.OFFLINE_POCKET_TTS_HINDI -> {
                    tryOfflinePocketHindi()?.let { return AdaptiveSpeechOutcome(it) }
                    tryOnlineCloud()?.let { return AdaptiveSpeechOutcome(it) }
                    return AdaptiveSpeechOutcome(null, offlineFailureReason ?: cloudTtsStatus.value)
                }
                else -> {
                    tryOnlineCloud()?.let { return AdaptiveSpeechOutcome(it) }
                    tryOfflinePocketHindi()?.let { return AdaptiveSpeechOutcome(it) }
                    return AdaptiveSpeechOutcome(null, offlineFailureReason ?: cloudTtsStatus.value)
                }
            }
        }

        val cloudOnly = tryOnlineCloud()
        return if (cloudOnly != null) {
            AdaptiveSpeechOutcome(cloudOnly)
        } else {
            AdaptiveSpeechOutcome(null, cloudTtsStatus.value)
        }
    }

    private data class LipSyncTrack(
        val openness: FloatArray,
        val roundness: FloatArray,
    )

    private fun extractWavLipSyncTrackFast(audioPath: String, stepMs: Int): LipSyncTrack? {
        if (!audioPath.endsWith(".wav", ignoreCase = true)) return null
        return runCatching {
            val bytes = java.io.File(audioPath).readBytes()
            if (bytes.size < 44) return@runCatching null
            if (bytes[0] != 'R'.code.toByte() || bytes[1] != 'I'.code.toByte() ||
                bytes[2] != 'F'.code.toByte() || bytes[3] != 'F'.code.toByte()
            ) return@runCatching null

            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            var offset = 12
            var audioFormat = 1
            var channels = 1
            var sampleRate = 24_000
            var bitsPerSample = 16
            var dataOffset = -1
            var dataSize = 0

            while (offset + 8 <= bytes.size) {
                val id = String(bytes, offset, 4, Charsets.US_ASCII)
                val size = buf.getInt(offset + 4).coerceAtLeast(0)
                val chunkStart = offset + 8
                if (id == "fmt " && chunkStart + 16 <= bytes.size) {
                    audioFormat = buf.getShort(chunkStart).toInt() and 0xFFFF
                    channels = (buf.getShort(chunkStart + 2).toInt() and 0xFFFF).coerceIn(1, 2)
                    sampleRate = buf.getInt(chunkStart + 4).coerceIn(8_000, 48_000)
                    bitsPerSample = buf.getShort(chunkStart + 14).toInt() and 0xFFFF
                } else if (id == "data") {
                    dataOffset = chunkStart
                    dataSize = minOf(size, bytes.size - chunkStart)
                    break
                }
                offset = chunkStart + size + (size and 1)
            }

            val isPcm16 = audioFormat == 1 && bitsPerSample == 16
            val isFloat32 = audioFormat == 3 && bitsPerSample == 32
            if ((!isPcm16 && !isFloat32) || dataOffset < 0 || dataSize < 32) {
                return@runCatching null
            }

            val samplesPerBucket = ((sampleRate * stepMs) / 1000).coerceAtLeast(120)
            val totalSamples = dataSize / (if (isFloat32) 4 else 2)
            val shortBuf = if (isPcm16) {
                ByteBuffer.wrap(bytes, dataOffset, totalSamples * 2)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .asShortBuffer()
            } else {
                null
            }
            val floatBuf = if (isFloat32) {
                ByteBuffer.wrap(bytes, dataOffset, totalSamples * 4)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .asFloatBuffer()
            } else {
                null
            }

            val rmsBuckets = ArrayList<Float>((totalSamples / (samplesPerBucket * channels)) + 4)
            val zcrBuckets = ArrayList<Float>((totalSamples / (samplesPerBucket * channels)) + 4)
            var bucketSumSq = 0.0
            var bucketZeroCrossings = 0
            var bucketSamples = 0
            var prevRaw = 0.0
            var idx = 0

            while (idx + channels <= totalSamples) {
                val s = if (isFloat32) {
                    floatBuf!!.get(idx).toDouble().coerceIn(-1.0, 1.0)
                } else {
                    shortBuf!!.get(idx) / 32768.0
                }
                idx += channels
                if ((s >= 0.0 && prevRaw < 0.0) || (s < 0.0 && prevRaw >= 0.0)) {
                    bucketZeroCrossings++
                }
                prevRaw = s
                bucketSumSq += s * s
                bucketSamples++
                if (bucketSamples >= samplesPerBucket) {
                    rmsBuckets.add(sqrt(bucketSumSq / bucketSamples).toFloat())
                    val zcrHz = (bucketZeroCrossings.toFloat() * sampleRate) / (2f * bucketSamples)
                    zcrBuckets.add((zcrHz / 3200f).coerceIn(0f, 1f))
                    bucketSumSq = 0.0
                    bucketZeroCrossings = 0
                    bucketSamples = 0
                }
            }
            if (bucketSamples > 0) {
                rmsBuckets.add(sqrt(bucketSumSq / bucketSamples).toFloat())
                val zcrHz = (bucketZeroCrossings.toFloat() * sampleRate) / (2f * bucketSamples)
                zcrBuckets.add((zcrHz / 3200f).coerceIn(0f, 1f))
            }
            if (rmsBuckets.isEmpty()) return@runCatching null
            val track = buildHumanLipSyncTrack(rmsBuckets.toFloatArray(), zcrBuckets.toFloatArray())
            if (track.openness.none { it > 0.14f }) null else track
        }.getOrNull()
    }

    private suspend fun extractHumanLipSyncTrack(audioPath: String, stepMs: Int): LipSyncTrack? =
        withContext(Dispatchers.IO) {
            extractWavLipSyncTrackFast(audioPath, stepMs)?.let { return@withContext it }
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                extractor.setDataSource(audioPath)
                var audioTrackIdx = -1
                var format: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val tf = extractor.getTrackFormat(i)
                    val mime = tf.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        audioTrackIdx = i
                        format = tf
                        break
                    }
                }
                if (audioTrackIdx < 0 || format == null) return@withContext null
                extractor.selectTrack(audioTrackIdx)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8_000, 48_000)
                var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                } else {
                    1
                }
                codec = MediaCodec.createDecoderByType(mime).apply {
                    configure(format, null, null, 0)
                    start()
                }

                var samplesPerBucket = ((sampleRate * stepMs) / 1000).coerceAtLeast(120)
                val rmsBuckets = ArrayList<Float>(160)
                val zcrBuckets = ArrayList<Float>(160)
                var bucketSumSq = 0.0
                var bucketZeroCrossings = 0
                var bucketSamples = 0
                var prevRaw = 0.0
                var inputDone = false
                var outputDone = false
                var stallCount = 0
                val info = MediaCodec.BufferInfo()

                while (!outputDone && stallCount < 250) {
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(5_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                val read = extractor.readSampleData(inBuf, 0)
                                if (read < 0) {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                                    extractor.advance()
                                }
                            }
                        }
                    }
                    val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            runCatching {
                                val outFmt = codec.outputFormat
                                if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                    sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8_000, 48_000)
                                }
                                if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                    channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                                }
                                samplesPerBucket = ((sampleRate * stepMs) / 1000).coerceAtLeast(120)
                            }
                            stallCount = 0
                        }
                        outIdx >= 0 -> {
                            stallCount = 0
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                var idx = 0
                                val totalShorts = shortBuf.remaining()
                                while (idx + channels <= totalShorts) {
                                    val s = shortBuf.get(idx) / 32768.0
                                    idx += channels
                                    if ((s >= 0.0 && prevRaw < 0.0) || (s < 0.0 && prevRaw >= 0.0)) {
                                        bucketZeroCrossings++
                                    }
                                    prevRaw = s
                                    bucketSumSq += s * s
                                    bucketSamples++
                                    if (bucketSamples >= samplesPerBucket) {
                                        rmsBuckets.add(sqrt(bucketSumSq / bucketSamples).toFloat())
                                        // Normalized zero-crossing rate in Hz-equivalent (0..1 around 0..4500 Hz)
                                        val zcrHz = (bucketZeroCrossings.toFloat() * sampleRate) / (2f * bucketSamples)
                                        zcrBuckets.add((zcrHz / 3200f).coerceIn(0f, 1f))
                                        bucketSumSq = 0.0
                                        bucketZeroCrossings = 0
                                        bucketSamples = 0
                                    }
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                        else -> {
                            stallCount++
                        }
                    }
                }
                if (bucketSamples > 0) {
                    rmsBuckets.add(sqrt(bucketSumSq / bucketSamples).toFloat())
                    val zcrHz = (bucketZeroCrossings.toFloat() * sampleRate) / (2f * bucketSamples)
                    zcrBuckets.add((zcrHz / 3200f).coerceIn(0f, 1f))
                }
                if (rmsBuckets.isEmpty()) return@withContext null
                val track = buildHumanLipSyncTrack(rmsBuckets.toFloatArray(), zcrBuckets.toFloatArray())
                if (track.openness.none { it > 0.14f }) null else track
            } catch (_: Exception) {
                null
            } finally {
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { extractor.release() }
            }
        }

    /**
     * Converts raw speech RMS & zero-crossing rate into lively, unmistakable human jaw motion:
     * - Real open-AND-close dips on pauses & consonant valleys (0.0..0.12)
     * - Full natural conversational syllables (0.55..0.96) without squashing peaks
     * - Smooth lip rounding from spectral warmth (low ZCR = "oo/oh", high ZCR = "ee/ss")
     */
    private fun buildHumanLipSyncTrack(rawRms: FloatArray, rawZcr: FloatArray): LipSyncTrack {
        val n = rawRms.size
        if (n == 0) return LipSyncTrack(FloatArray(0), FloatArray(0))

        val sorted = rawRms.sortedArray()
        val p88 = sorted[((n - 1) * 0.88f).toInt().coerceIn(0, n - 1)].coerceAtLeast(0.012f)
        val p14 = sorted[((n - 1) * 0.14f).toInt().coerceIn(0, n - 1)]
        val noiseFloor = minOf(p14, p88 * 0.14f)
        val span = (p88 - noiseFloor).coerceAtLeast(0.009f)

        val norm = FloatArray(n) { i ->
            ((rawRms[i] - noiseFloor) / span).coerceIn(0f, 1.25f)
        }

        val rawOpen = FloatArray(n)
        val rawRound = FloatArray(n)
        for (i in 0 until n) {
            val e = norm[i]
            if (e < 0.13f) {
                rawOpen[i] = 0f
                rawRound[i] = 0.20f
            } else {
                // Local syllable window (~160ms) to carve clean dips between syllables while keeping peaks full
                var sum = 0f
                var cnt = 0
                for (k in (i - 2).coerceAtLeast(0)..(i + 2).coerceAtMost(n - 1)) {
                    sum += norm[k]
                    cnt++
                }
                val localMean = sum / cnt.coerceAtLeast(1)
                val syllableContrast = ((e - localMean * 0.36f) / 0.64f).coerceIn(0f, 1.15f)
                val shaped = (e * 0.58f + syllableContrast * 0.48f).coerceIn(0f, 1f)

                // Natural conversational curve: normal syllables sit softly at 0.28..0.58, stressed open vowels reach ~0.86
                val conversational = (shaped.toDouble().pow(1.08).toFloat() * 0.88f).coerceIn(0f, 0.88f)
                val zcr = rawZcr.getOrElse(i) { 0.35f }
                val sibilantDamp = if (zcr > 0.64f) 0.58f else 1.0f
                rawOpen[i] = (conversational * sibilantDamp).coerceIn(0f, 0.88f)

                val warmRound = ((0.52f - zcr) / 0.36f).coerceIn(0f, 1f)
                rawRound[i] = (0.12f + 0.78f * warmRound).coerceIn(0.10f, 0.90f)
            }
        }

        // Peak-preserving 3-tap light smoothing (removes jitter without flattening vowel peaks)
        val smoothOpen = FloatArray(n) { i ->
            val p = rawOpen.getOrElse(i - 1) { rawOpen[i] }
            val c = rawOpen[i]
            val nx = rawOpen.getOrElse(i + 1) { rawOpen[i] }
            val v = p * 0.14f + c * 0.72f + nx * 0.14f
            if (v < 0.05f) 0f else v.coerceIn(0f, 0.98f)
        }

        val smoothRound = FloatArray(n) { i ->
            var s = 0f
            var wSum = 0f
            val weights = floatArrayOf(0.12f, 0.22f, 0.32f, 0.22f, 0.12f)
            for (d in -2..2) {
                val idx = (i + d).coerceIn(0, n - 1)
                val w = weights[d + 2]
                s += rawRound[idx] * w
                wSum += w
            }
            (s / wSum).coerceIn(0.08f, 0.90f)
        }

        return LipSyncTrack(openness = smoothOpen, roundness = smoothRound)
    }

    private fun startEnvelopeLipSync(mp: MediaPlayer, track: LipSyncTrack, stepMs: Int) {
        lipSyncJob?.cancel()
        lipSyncJob = scope.launch {
            var smoothedOpen = 0f
            var smoothedRound = 0.25f
            val startNs = System.nanoTime()
            var maxSeenPosMs = 0
            while (isActive && mediaPlayer === mp && _state.value is VoiceUiState.Speaking) {
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(0)
                val mpPosMs = runCatching { mp.currentPosition }.getOrDefault(0).coerceAtLeast(0)
                val posMs = if (mpPosMs > 15) {
                    maxOf(maxSeenPosMs, mpPosMs)
                } else {
                    maxOf(maxSeenPosMs, elapsedMs)
                }
                maxSeenPosMs = posMs
                val idx = (posMs / stepMs).coerceIn(0, track.openness.lastIndex)
                val targetOpen = track.openness[idx]
                val targetRound = track.roundness[idx]

                // Crisp natural articulation (Compose handles buttery 60fps easing without squashing peaks)
                val openAlpha = if (targetOpen >= smoothedOpen) 0.80f else 0.62f
                smoothedOpen = smoothedOpen * (1f - openAlpha) + targetOpen * openAlpha
                if (targetOpen < 0.05f && smoothedOpen < 0.05f) smoothedOpen = 0f

                smoothedRound = smoothedRound * 0.68f + targetRound * 0.32f

                _mouthOpenness.value = smoothedOpen.coerceIn(0f, 1f)
                _mouthRoundness.value = smoothedRound.coerceIn(0f, 1f)
                delay(stepMs.toLong())
            }
            _mouthOpenness.value = 0f
            _mouthRoundness.value = 0f
        }
    }

    private fun startMediaPlayerLipSync(mp: MediaPlayer, spokenText: String) {
        lipSyncJob?.cancel()
        lipSyncJob = scope.launch {
            val totalChars = spokenText.length.coerceAtLeast(1)
            val fallbackDurMs = (totalChars * 70L).coerceIn(1_000L, 28_000L).toInt()
            val startNs = System.nanoTime()
            var smoothedOpen = 0f
            var smoothedRound = 0.25f
            while (isActive && mediaPlayer === mp && _state.value is VoiceUiState.Speaking) {
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(0)
                val dur = runCatching { mp.duration }.getOrDefault(0).let { if (it > 100) it else fallbackDurMs }
                val mpPos = runCatching { mp.currentPosition }.getOrDefault(0).coerceAtLeast(0)
                val pos = (if (mpPos > 15) mpPos else elapsedMs).coerceIn(0, dur)
                val progress = pos.toFloat() / dur.toFloat().coerceAtLeast(1f)
                val idx = (progress * (totalChars - 1)).toInt().coerceIn(0, totalChars - 1)
                val phoneme = computeNaturalOpennessAt(spokenText, idx)
                val targetRound = phonemeRoundness(spokenText[idx])
                // Natural ~4.8 Hz human syllable rhythm with distinct open peaks and closing valleys
                val wave = (0.5f + 0.5f * kotlin.math.sin(pos * 0.028)).toFloat()
                val targetOpen = if (phoneme <= 0.06f) {
                    0f
                } else {
                    (0.18f + 0.80f * phoneme * (0.28f + 0.72f * wave)).coerceIn(0f, 0.96f)
                }
                val alpha = if (targetOpen >= smoothedOpen) 0.76f else 0.58f
                smoothedOpen = smoothedOpen * (1f - alpha) + targetOpen * alpha
                if (targetOpen < 0.05f && smoothedOpen < 0.05f) smoothedOpen = 0f
                smoothedRound = smoothedRound * 0.70f + targetRound * 0.30f

                _mouthOpenness.value = smoothedOpen.coerceIn(0f, 1f)
                _mouthRoundness.value = smoothedRound.coerceIn(0f, 1f)
                delay(32L)
            }
            _mouthOpenness.value = 0f
            _mouthRoundness.value = 0f
        }
    }

    private fun computeNaturalOpennessAt(text: String, index: Int): Float {
        if (index !in text.indices) return 0f
        val ch = text[index]
        val base = phonemeOpenness(ch)
        if (base <= 0.05f) return base
        val prev = text.getOrNull(index - 1)?.let(::phonemeOpenness) ?: 0f
        val next = text.getOrNull(index + 1)?.let(::phonemeOpenness) ?: 0f
        return (base * 0.64f + (prev + next) * 0.18f).coerceIn(0f, 0.95f)
    }

    private fun phonemeOpenness(rawChar: Char): Float {
        return when (rawChar.lowercaseChar()) {
            ' ', '\t', '\n', '.', ',', '!', '?', ';', ':', '-', '…' -> 0f
            'm', 'b', 'p', 'म', 'ब', 'भ', 'प', 'फ' -> 0.04f
            'a', 'आ', 'ा' -> 0.88f
            'o', 'ओ', 'औ', 'ो', 'ौ' -> 0.68f
            'e', 'अ', 'ए', 'ऐ', 'े', 'ै' -> 0.56f
            'i', 'y', 'इ', 'ई', 'ि', 'ी' -> 0.38f
            'u', 'w', 'उ', 'ऊ', 'ु', 'ू' -> 0.48f
            'f', 'v', 's', 'z', 'स', 'व' -> 0.24f
            else -> 0.34f
        }
    }

    private fun phonemeRoundness(rawChar: Char): Float {
        return when (rawChar.lowercaseChar()) {
            'o', 'u', 'w', 'ओ', 'औ', 'उ', 'ऊ', 'ो', 'ौ', 'ु', 'ू' -> 0.85f
            'a', 'आ', 'अ', 'ा' -> 0.36f
            'e', 'i', 'y', 's', 'z', 'ए', 'ऐ', 'इ', 'ई', 'े', 'ै', 'ि', 'ी', 'स' -> 0.14f
            else -> 0.30f
        }
    }

    fun stopSpeaking() {
        speakJob?.cancel()
        lipSyncJob?.cancel()
        _mouthOpenness.value = 0f
        _mouthRoundness.value = 0f
        val track = activeAudioTrack
        activeAudioTrack = null
        if (track != null) {
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
        }
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
            mediaPlayer = null
        } catch (_: Exception) {}
        abandonSpeechAudioFocus()
        if (_state.value is VoiceUiState.Speaking) {
            _state.value = VoiceUiState.Idle
        }
    }

    fun clearError() {
        if (_state.value is VoiceUiState.Error) {
            _state.value = VoiceUiState.Idle
        }
    }

    fun release() {
        wakeWordEnabledDesired = false
        wakeRestartJob?.cancel()
        wakeCycleWatchdogJob?.cancel()
        stopBackgroundAudioRecordWakeLoop()
        _wakeWordActive.value = false
        stopSpeaking()
        try {
            speechRecognizer?.destroy()
            speechRecognizer = null
        } catch (_: Exception) {}
        pocketTtsHindiEngine.release()
    }
}
