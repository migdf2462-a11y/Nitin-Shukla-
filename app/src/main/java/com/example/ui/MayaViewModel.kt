package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.control.DeviceActionResult
import com.example.control.InstalledAppInfo
import com.example.control.MayaAccessibilityBridge
import com.example.control.MayaBackgroundService
import com.example.control.MayaCommandParser
import com.example.control.MayaControlRuntimeState
import com.example.control.MayaDeviceCommand
import com.example.control.MayaDeviceController
import com.example.control.MayaEmotion
import com.example.control.MayaLiveContext
import com.example.control.MayaRuntime
import com.example.vision.MayaCameraEyesController
import com.example.data.ai.MayaAiRepository
import com.example.data.ai.MayaMemoryLearner
import com.example.data.ai.MayaOfflineResponder
import com.example.data.local.ChatMessageEntity
import com.example.data.local.CodeProjectEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.GeneratedImageEntity
import com.example.data.local.MarketWatchEntity
import com.example.data.local.MarketingItemEntity
import com.example.data.local.MayaDatabase
import com.example.data.local.MemoryEntity
import com.example.data.local.NoticeEntity
import com.example.data.local.RuleEntity
import com.example.data.prefs.MayaPreferencesRepository
import com.example.data.prefs.MayaUserSettings
import com.example.data.voice.VoiceQuotaStats
import com.example.voice.MayaVoiceController
import com.example.voice.VoiceUiState
import com.example.voice.offline.ModelDownloadState
import com.example.voice.offline.OfflineAuditEntry
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.ui.components.LiveCodeBuildState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

private const val TAG = "MayaViewModel"

sealed interface AiTaskState {
    data object Idle : AiTaskState
    data object Loading : AiTaskState
    data class Streaming(val text: String) : AiTaskState
    data class Success(val text: String) : AiTaskState
    data class Error(val message: String) : AiTaskState
}

sealed interface ImageGenState {
    data object Idle : ImageGenState
    data object Loading : ImageGenState
    data class Success(val filePath: String) : ImageGenState
    data class Error(val message: String) : ImageGenState
}

class MayaViewModel(application: Application) : AndroidViewModel(application) {
    private val db = MayaDatabase.getInstance(application)
    private val dao = db.mayaDao()
    val prefs = MayaPreferencesRepository(application)
    private val ai = MayaAiRepository()
    val voice = MayaRuntime.getVoice(application)
    val deviceController = MayaRuntime.getController(application)

    val settings: StateFlow<MayaUserSettings> = prefs.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, MayaUserSettings())

    val chatMessages: StateFlow<List<ChatMessageEntity>> = dao.observeMessages()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memories: StateFlow<List<MemoryEntity>> = dao.observeMemories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val documents: StateFlow<List<DocumentEntity>> = dao.observeDocuments()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rules: StateFlow<List<RuleEntity>> = dao.observeRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val codeProjects: StateFlow<List<CodeProjectEntity>> = dao.observeCodeProjects()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val watchlist: StateFlow<List<MarketWatchEntity>> = dao.observeWatchlist()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val generatedImages: StateFlow<List<GeneratedImageEntity>> = dao.observeGeneratedImages()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notices: StateFlow<List<NoticeEntity>> = dao.observeNotices()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val marketingItems: StateFlow<List<MarketingItemEntity>> = dao.observeMarketingItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val voiceState: StateFlow<VoiceUiState> = voice.state
    val mouthOpenness: StateFlow<Float> = voice.mouthOpenness
    val mouthRoundness: StateFlow<Float> = voice.mouthRoundness
    val cloudTtsStatus: StateFlow<String> = voice.cloudTtsStatus
    val pocketTtsHindiStatus: StateFlow<String> = voice.pocketTtsHindiStatus
    val modelDownloadState: StateFlow<ModelDownloadState> = voice.modelDownloadState
    val offlineModelAudit: StateFlow<List<OfflineAuditEntry>> = voice.offlineModelAudit
    val voiceQuotaStats: StateFlow<VoiceQuotaStats> = voice.voiceQuotaStats
    val isDeviceMediaMuted: StateFlow<Boolean> = voice.isDeviceMediaMuted
    val wakeBanner: StateFlow<String?> = voice.wakeBanner

    fun downloadPocketTtsHindiModels() {
        viewModelScope.launch {
            voice.downloadPocketTtsHindiModels(userConsentGranted = true)
        }
    }

    fun testOfflinePocketTtsHindi(text: String) {
        voice.speakOfflinePocketHindiSample(text)
    }

    private val _homeAiState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val homeAiState: StateFlow<AiTaskState> = _homeAiState.asStateFlow()

    private val _lastUserCaption = MutableStateFlow("")
    val lastUserCaption: StateFlow<String> = _lastUserCaption.asStateFlow()

    private val _currentEmotion = MutableStateFlow(MayaEmotion.NEUTRAL)
    val currentEmotion: StateFlow<MayaEmotion> = _currentEmotion.asStateFlow()

    @Volatile
    private var _pendingFollowUpListen = false

    @Volatile
    private var _userStoppedVoice = false

    @Volatile
    private var _voiceOnlySilenceRetries = 0

    private val _chatAiState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val chatAiState: StateFlow<AiTaskState> = _chatAiState.asStateFlow()

    private val _scannerAiState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val scannerAiState: StateFlow<AiTaskState> = _scannerAiState.asStateFlow()

    private val _toolAiState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val toolAiState: StateFlow<AiTaskState> = _toolAiState.asStateFlow()

    private val _imageGenState = MutableStateFlow<ImageGenState>(ImageGenState.Idle)
    val imageGenState: StateFlow<ImageGenState> = _imageGenState.asStateFlow()

    private val _isAppLocked = MutableStateFlow(false)
    val isAppLocked: StateFlow<Boolean> = _isAppLocked.asStateFlow()

    private val _permissionRequests = MutableSharedFlow<Array<String>>(extraBufferCapacity = 4)
    val permissionRequests: SharedFlow<Array<String>> = _permissionRequests.asSharedFlow()

    private val _openRouteRequests = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val openRouteRequests: SharedFlow<String> = _openRouteRequests.asSharedFlow()

    private val _liveCodeBuildState = MutableStateFlow(LiveCodeBuildState())
    val liveCodeBuildState: StateFlow<LiveCodeBuildState> = _liveCodeBuildState.asStateFlow()

    private val _pendingBrowserUrl = MutableStateFlow<String?>(null)
    val pendingBrowserUrl: StateFlow<String?> = _pendingBrowserUrl.asStateFlow()

    val mayaLiveContext: StateFlow<MayaLiveContext> =
        MayaRuntime.getContextAwareness(application).liveContext

    val mayaEyesController = MayaCameraEyesController()

    private val _mayaEyesEnabled = MutableStateFlow(false)
    val mayaEyesEnabled: StateFlow<Boolean> = _mayaEyesEnabled.asStateFlow()

    private val _mayaEyesFrontCamera = MutableStateFlow(true)
    val mayaEyesFrontCamera: StateFlow<Boolean> = _mayaEyesFrontCamera.asStateFlow()

    @Volatile
    private var pendingCameraActionAfterPermission: MayaDeviceCommand.SeeUserWithCamera? = null

    @Volatile
    private var pendingEyesEnableAfterPermission: Boolean = false

    private val cachedInstalledAppsHint: String by lazy {
        runCatching { deviceController.getInstalledAppsSummary(40) }.getOrDefault("")
    }

    fun buildAllControlPermissions(): Array<String> = MayaRuntime.buildAllControlPermissions()

    fun requestAllControlPermissions() {
        _permissionRequests.tryEmit(buildAllControlPermissions())
    }

    fun setMayaEyesEnabled(enable: Boolean, frontCamera: Boolean? = null) {
        if (!enable) {
            _mayaEyesEnabled.value = false
            pendingEyesEnableAfterPermission = false
            pendingCameraActionAfterPermission = null
            return
        }
        if (frontCamera != null) {
            _mayaEyesFrontCamera.value = frontCamera
        }
        val hasCamera = ContextCompat.checkSelfPermission(
            getApplication(),
            android.Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasCamera) {
            _mayaEyesEnabled.value = true
            pendingEyesEnableAfterPermission = false
        } else {
            pendingEyesEnableAfterPermission = true
            _permissionRequests.tryEmit(arrayOf(android.Manifest.permission.CAMERA))
        }
    }

    fun toggleMayaEyes() {
        setMayaEyesEnabled(!_mayaEyesEnabled.value)
    }

    fun flipMayaEyesCamera() {
        _mayaEyesFrontCamera.value = !_mayaEyesFrontCamera.value
    }

    fun onPermissionGrantResults(results: Map<String, Boolean>) {
        val cameraGranted = results[android.Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(
                getApplication(),
                android.Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED
        if (cameraGranted) {
            val pendingLook = pendingCameraActionAfterPermission
            if (pendingLook != null) {
                pendingCameraActionAfterPermission = null
                pendingEyesEnableAfterPermission = false
                viewModelScope.launch {
                    handleMayaEyesLook(pendingLook.useFrontCamera, pendingLook.query, settings.value)
                }
                return
            }
            if (pendingEyesEnableAfterPermission) {
                pendingEyesEnableAfterPermission = false
                _mayaEyesEnabled.value = true
            }
        } else {
            pendingCameraActionAfterPermission = null
            pendingEyesEnableAfterPermission = false
        }
    }

    init {
        viewModelScope.launch {
            settings.collect { s ->
                voice.updateTtsConfig(
                    languageKey = s.language,
                    voicePreset = s.voicePreset,
                    quotaSaverEnabled = s.quotaSaverEnabled,
                    useCustomCsmVoice = s.useCustomCsmVoice,
                    customCsmServerUrl = s.customCsmServerUrl,
                )
                if (MayaControlRuntimeState.autoAnswerCalls.value != s.busyAutoAnswerCalls) {
                    MayaControlRuntimeState.setAutoAnswerCalls(s.busyAutoAnswerCalls)
                }
                MayaControlRuntimeState.setProactiveCompanionEnabled(s.proactiveCompanionCheckIn)
                val hasMic = ContextCompat.checkSelfPermission(
                    getApplication(),
                    android.Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (hasMic &&
                    (s.backgroundControlEnabled || s.wakeWordEnabled) &&
                    !MayaControlRuntimeState.isBackgroundActive.value
                ) {
                    runCatching { MayaBackgroundService.start(getApplication()) }
                }
            }
        }
        voice.warmUp()
        viewModelScope.launch(Dispatchers.IO) {
            ai.warmUp()
        }
        MayaRuntime.getContextAwareness(application).start()
        viewModelScope.launch {
            MayaRuntime.proactiveReplies.collect { reply ->
                if (reply.isNotBlank()) {
                    _currentEmotion.value = MayaEmotion.inferFromText(reply)
                    _homeAiState.value = AiTaskState.Success(reply)
                }
            }
        }
        viewModelScope.launch {
            MayaRuntime.liveCaptionedTurns.collect { turn ->
                if (turn.userText.isNotBlank()) {
                    _lastUserCaption.value = turn.userText
                }
                _currentEmotion.value = turn.emotion
                if (turn.modelReply.isNotBlank()) {
                    _homeAiState.value = AiTaskState.Success(turn.modelReply)
                }
                _pendingFollowUpListen = turn.needsFollowUp
            }
        }
        viewModelScope.launch {
            MayaRuntime.pendingAppTaskRequests.collect { cmd ->
                when (cmd) {
                    is MayaDeviceCommand.ToggleMayaEyes -> {
                        setMayaEyesEnabled(cmd.enable, cmd.useFrontCamera)
                        _openRouteRequests.tryEmit(MayaRoutes.HOME)
                    }
                    is MayaDeviceCommand.SeeUserWithCamera -> {
                        _openRouteRequests.tryEmit(MayaRoutes.HOME)
                        handleMayaEyesLook(cmd.useFrontCamera, cmd.query, settings.value)
                    }
                    else -> dispatchCreationCommand(cmd, settings.value)
                }
            }
        }
        viewModelScope.launch {
            voice.speakingCompleted.collect {
                val shouldContinue = (settings.value.voiceOnlyMode || _pendingFollowUpListen) &&
                    !_userStoppedVoice &&
                    voice.isInForeground
                if (!shouldContinue) return@collect
                _pendingFollowUpListen = false
                delay(150L)
                if (_userStoppedVoice || !voice.isInForeground) return@collect
                val hasMic = ContextCompat.checkSelfPermission(
                    getApplication(),
                    android.Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (hasMic && voice.isSpeechRecognitionAvailable && !voice.isCurrentlySpeakingOrListening) {
                    startVoiceTurn()
                }
            }
        }
        viewModelScope.launch {
            voice.state.collect { st ->
                if (st is VoiceUiState.Error &&
                    settings.value.voiceOnlyMode &&
                    !_userStoppedVoice &&
                    voice.isInForeground
                ) {
                    val isSilenceOrTimeout = st.message.contains("catch", ignoreCase = true) ||
                        st.message.contains("timed out", ignoreCase = true)
                    if (isSilenceOrTimeout && _voiceOnlySilenceRetries < 2) {
                        _voiceOnlySilenceRetries++
                        delay(550L)
                        if (settings.value.voiceOnlyMode && !_userStoppedVoice &&
                            voice.isInForeground && !voice.isCurrentlySpeakingOrListening
                        ) {
                            voice.clearError()
                            startVoiceTurn()
                        }
                    } else if (isSilenceOrTimeout) {
                        _voiceOnlySilenceRetries = 0
                        voice.clearError()
                    }
                }
            }
        }
        viewModelScope.launch {
            val s = settings.value
            if (s.appLockEnabled && s.appLockPin.isNotBlank()) {
                _isAppLocked.value = true
            }
        }
    }

    fun unlockApp() {
        _isAppLocked.value = false
    }

    fun lockAppNow() {
        _isAppLocked.value = true
    }

    private var welcomedThisSession = false

    fun speakWelcomeIfFirstLaunch() {
        if (welcomedThisSession) return
        welcomedThisSession = true
        viewModelScope.launch {
            delay(150L)
            val s = settings.value
            val firstName = s.userName.trim().substringBefore(" ").ifBlank { "Nitin" }
            val greetingLine = when (s.language) {
                "english" -> "Hey $firstName! I'm right here — how's your day going?"
                "hindi" -> "अरे सुनो ना $firstName! मैं माया हूँ, बताओ आज क्या हाल हैं?"
                else -> "Arre suno na $firstName! Main yahin hoon, batao aaj kya haal hain?"
            }
            Log.i(TAG, "[TEXT_DISPLAY] Home welcome shown: '$greetingLine'")
            _currentEmotion.value = MayaEmotion.HAPPY
            _homeAiState.value = AiTaskState.Success(greetingLine)
            if (s.ttsEnabled && s.autoSpeakReplies) {
                Log.i(TAG, "[TTS_DISPATCH] Triggering welcome speech lang=${s.language}")
                voice.speak(greetingLine)
            } else {
                Log.i(TAG, "[TTS_DISPATCH] Welcome speech skipped (ttsEnabled=${s.ttsEnabled}, autoSpeak=${s.autoSpeakReplies})")
            }
        }
    }

    fun dismissHomeReply() {
        _homeAiState.value = AiTaskState.Idle
        _currentEmotion.value = MayaEmotion.NEUTRAL
        _lastUserCaption.value = ""
    }

    fun toggleLiveCodeMinimized() {
        _liveCodeBuildState.value = _liveCodeBuildState.value.let { cur ->
            cur.copy(isMinimized = !cur.isMinimized)
        }
    }

    fun dismissLiveCodeOverlay() {
        _liveCodeBuildState.value = LiveCodeBuildState()
    }

    fun openWebsiteInApp(url: String) {
        if (url.isBlank()) return
        if (url.startsWith("route:")) {
            val route = url.removePrefix("route:").trim()
            if (route.isNotBlank()) {
                _openRouteRequests.tryEmit(route)
            }
            return
        }
        _pendingBrowserUrl.value = url
        _openRouteRequests.tryEmit(MayaRoutes.BROWSER)
    }

    fun consumePendingBrowserUrl() {
        _pendingBrowserUrl.value = null
    }

    // ---- Voice & Home Orb ----
    fun startVoiceTurn(onTranscriptReady: ((String) -> Unit)? = null) {
        _userStoppedVoice = false
        _pendingFollowUpListen = false
        val currentSettings = settings.value
        if (!voice.isSpeechRecognitionAvailable) {
            askMayaFromHome(
                if (currentSettings.language == "english") {
                    "Say hi warmly to me and ask how my day is going in 2 short sentences."
                } else {
                    "Mujhse pyaar se Hinglish me poochho kaise ho aur kya chal raha hai (2 short lines)."
                }
            )
            return
        }
        voice.startListening(currentSettings.language) { spoken ->
            _voiceOnlySilenceRetries = 0
            _lastUserCaption.value = spoken
            onTranscriptReady?.invoke(spoken)
            askMayaFromHome(spoken)
        }
    }

    fun stopVoice() {
        _userStoppedVoice = true
        _pendingFollowUpListen = false
        _voiceOnlySilenceRetries = 0
        voice.stopListening()
        voice.stopSpeaking()
    }

    fun toggleVoiceOnlyMode(enable: Boolean) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            prefs.updateVoiceOnlyMode(enable)
            if (enable) {
                prefs.updateWakeWordEnabled(true)
                prefs.updateBackgroundControl(true)
                runCatching { MayaBackgroundService.start(ctx) }
                _userStoppedVoice = false
                _voiceOnlySilenceRetries = 0
                val hasMic = ContextCompat.checkSelfPermission(
                    ctx,
                    android.Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (hasMic && !voice.isCurrentlySpeakingOrListening) {
                    startVoiceTurn()
                }
            } else {
                stopVoice()
            }
        }
    }

    fun askMayaFromHome(prompt: String) {
        if (prompt.isBlank()) return
        voice.clearError()
        _lastUserCaption.value = prompt
        viewModelScope.launch {
            val currentSettings = settings.value
            val directCmd = MayaCommandParser.parseDirect(prompt)
            if (directCmd is MayaDeviceCommand.ToggleMayaEyes) {
                setMayaEyesEnabled(directCmd.enable, directCmd.useFrontCamera)
                val reply = if (directCmd.enable) {
                    if (directCmd.useFrontCamera == false) "Arre haan! Back camera se dekhna shuru kar diya hai."
                    else "Arre haan! Maya Eyes ON kar di hain — ab main tumhe live dekh sakti hoon!"
                } else {
                    "Theek hai, camera eyes band kar di hain."
                }
                _currentEmotion.value = MayaEmotion.HAPPY
                _homeAiState.value = AiTaskState.Success(reply)
                if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                    voice.speak(reply)
                }
                return@launch
            }
            if (directCmd is MayaDeviceCommand.SeeUserWithCamera) {
                handleMayaEyesLook(directCmd.useFrontCamera, directCmd.query, currentSettings)
                return@launch
            }
            if (directCmd != null) {
                val res = executeDeviceCommand(directCmd)
                if (directCmd is MayaDeviceCommand.VoiceOnlyMode) {
                    if (directCmd.enable) {
                        _userStoppedVoice = false
                        _pendingFollowUpListen = true
                    } else {
                        _userStoppedVoice = true
                        _pendingFollowUpListen = false
                    }
                }
                _currentEmotion.value = MayaEmotion.inferFromText(res.spokenFeedback)
                    .let { if (it == MayaEmotion.NEUTRAL) MayaEmotion.HAPPY else it }
                _homeAiState.value = AiTaskState.Success(res.spokenFeedback)
                if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                    voice.speak(res.spokenFeedback)
                }
                viewModelScope.launch(Dispatchers.IO) {
                    dao.insertMessage(ChatMessageEntity(role = "user", text = prompt, persona = currentSettings.persona))
                    dao.insertMessage(ChatMessageEntity(role = "model", text = res.spokenFeedback, persona = currentSettings.persona))
                    MayaMemoryLearner.learnFromTurn(prompt, res.spokenFeedback, dao, ai, prefs, currentSettings, networkAvailable = false)
                }
                return@launch
            }

            val instantReply = MayaOfflineResponder.tryInstantFastReply(getApplication(), prompt, currentSettings)
            if (instantReply != null) {
                Log.i(TAG, "[TEXT_DISPLAY] Instant reply shown: '$instantReply'")
                _currentEmotion.value = MayaEmotion.inferFromText(instantReply)
                _homeAiState.value = AiTaskState.Success(instantReply)
                if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                    Log.i(TAG, "[TTS_DISPATCH] Speaking instant reply lang=${currentSettings.language}")
                    voice.speak(instantReply)
                }
                viewModelScope.launch(Dispatchers.IO) {
                    dao.insertMessage(ChatMessageEntity(role = "user", text = prompt, persona = currentSettings.persona))
                    dao.insertMessage(ChatMessageEntity(role = "model", text = instantReply, persona = currentSettings.persona))
                }
                return@launch
            }

            if (!MayaOfflineResponder.isNetworkAvailable(getApplication())) {
                val offlineReply = MayaOfflineResponder.replyForLocalOrOffline(getApplication(), prompt, currentSettings)
                Log.i(TAG, "[TEXT_DISPLAY] Offline reply shown: '$offlineReply'")
                _currentEmotion.value = MayaEmotion.inferFromText(offlineReply)
                _homeAiState.value = AiTaskState.Success(offlineReply)
                if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                    Log.i(TAG, "[TTS_DISPATCH] Speaking offline reply lang=${currentSettings.language}")
                    voice.speak(offlineReply)
                }
                viewModelScope.launch(Dispatchers.IO) {
                    dao.insertMessage(ChatMessageEntity(role = "user", text = prompt, persona = currentSettings.persona))
                    dao.insertMessage(ChatMessageEntity(role = "model", text = offlineReply, persona = currentSettings.persona))
                    MayaMemoryLearner.learnFromTurn(prompt, offlineReply, dao, ai, prefs, currentSettings, networkAvailable = false)
                }
                return@launch
            }

            MayaCommandParser.detectCreationTask(prompt)?.let { taskCmd ->
                dispatchCreationCommand(taskCmd, currentSettings)
                return@launch
            }

            _homeAiState.value = AiTaskState.Loading
            _currentEmotion.value = MayaEmotion.THINKING
            val currentMemories = memories.value
            val history = chatMessages.value
            viewModelScope.launch(Dispatchers.IO) {
                dao.insertMessage(
                    ChatMessageEntity(
                        role = "user",
                        text = prompt,
                        persona = currentSettings.persona,
                    )
                )
            }
            try {
                val systemContextTag = MayaRuntime.getContextAwareness(getApplication()).formatSystemContextTag()
                val liveScreenSummary = if (MayaAccessibilityBridge.isConnected.value) {
                    MayaAccessibilityBridge.readVisibleScreenSummary().orEmpty().take(900)
                } else {
                    ""
                }
                val liveEyeBitmap = if (_mayaEyesEnabled.value &&
                    ContextCompat.checkSelfPermission(getApplication(), android.Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED &&
                    mayaEyesController.isReady()
                ) {
                    runCatching { mayaEyesController.captureBitmap(getApplication()) }.getOrNull()
                } else null
                val rawReply = ai.streamChatTurn(
                    userText = prompt,
                    attachedBitmap = liveEyeBitmap,
                    history = history,
                    settings = currentSettings,
                    memories = currentMemories,
                    homeCompanionMode = true,
                    systemContextTag = systemContextTag,
                    liveScreenSummary = liveScreenSummary,
                    installedAppsHint = cachedInstalledAppsHint,
                    onChunk = { partial ->
                        MayaCommandParser.extractPartialEmotion(partial)?.let { em ->
                            _currentEmotion.value = em
                        }
                        val preview = MayaCommandParser.extractStreamingDisplayText(partial)
                        if (preview.isNotEmpty()) {
                            _homeAiState.value = AiTaskState.Streaming(preview)
                        }
                    }
                )
                val parsed = MayaCommandParser.extractAiActionTag(rawReply)
                val creationCmd = parsed.command?.takeIf {
                    it is MayaDeviceCommand.CreateWebApp ||
                        it is MayaDeviceCommand.CreateCode ||
                        it is MayaDeviceCommand.CreateDocument ||
                        it is MayaDeviceCommand.GenerateImage
                }
                if (creationCmd != null) {
                    val intro = parsed.cleanReply.ifBlank { "Arre haan! Abhi bana deti hoon..." }
                    _currentEmotion.value = parsed.emotion
                    _homeAiState.value = AiTaskState.Success(intro)
                    dispatchCreationCommand(creationCmd, currentSettings, skipUserMessageInsert = true)
                    return@launch
                }
                when (val cmd = parsed.command) {
                    is MayaDeviceCommand.ToggleMayaEyes -> setMayaEyesEnabled(cmd.enable, cmd.useFrontCamera)
                    is MayaDeviceCommand.SeeUserWithCamera -> {
                        if (liveEyeBitmap == null) {
                            handleMayaEyesLook(cmd.useFrontCamera, prompt, currentSettings)
                            return@launch
                        }
                    }
                    null -> Unit
                    else -> executeDeviceCommand(cmd)
                }
                _pendingFollowUpListen = parsed.needsFollowUp
                if (parsed.needsFollowUp) {
                    voice.armFollowUpWindow(22_000L)
                }
                val reply = parsed.cleanReply.ifBlank {
                    if (parsed.command != null) "Ho gaya, abhi kar diya!" else ""
                }
                if (reply.isNotBlank()) {
                    Log.i(TAG, "[TEXT_DISPLAY] Home AI reply displayed: '$reply'")
                    _currentEmotion.value = parsed.emotion
                    _homeAiState.value = AiTaskState.Success(reply)
                    if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                        Log.i(TAG, "[TTS_DISPATCH] Speaking Home AI reply lang=${currentSettings.language}")
                        voice.speak(reply)
                    }
                    viewModelScope.launch(Dispatchers.IO) {
                        dao.insertMessage(
                            ChatMessageEntity(
                                role = "model",
                                text = reply,
                                persona = currentSettings.persona,
                            )
                        )
                        MayaMemoryLearner.learnFromTurn(prompt, reply, dao, ai, prefs, currentSettings, networkAvailable = true)
                    }
                } else {
                    _currentEmotion.value = MayaEmotion.NEUTRAL
                    _homeAiState.value = AiTaskState.Error("Maya returned an empty response.")
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Home request timed out", e)
                val fallback = MayaOfflineResponder.replyForLocalOrOffline(
                    context = getApplication(),
                    rawText = prompt,
                    settings = currentSettings,
                    appCheckError = false,
                )
                _currentEmotion.value = MayaEmotion.CARING
                _homeAiState.value = AiTaskState.Success(fallback)
                if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                    voice.speak(fallback)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Home AI failed", e)
                val isAppCheck = MayaOfflineResponder.isAppCheckTokenError(e)
                val fallback = MayaOfflineResponder.replyForLocalOrOffline(
                    context = getApplication(),
                    rawText = prompt,
                    settings = currentSettings,
                    appCheckError = isAppCheck,
                )
                dao.insertMessage(
                    ChatMessageEntity(
                        role = "model",
                        text = fallback,
                        persona = currentSettings.persona,
                    )
                )
                _currentEmotion.value = MayaEmotion.CARING
                _homeAiState.value = AiTaskState.Success(fallback)
                if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                    voice.speak(fallback)
                }
            }
        }
    }

    private suspend fun handleMayaEyesLook(
        useFrontCamera: Boolean,
        userQuery: String,
        currentSettings: MayaUserSettings,
    ) {
        val ctx = getApplication<Application>()
        val hasCamera = ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasCamera) {
            val cmd = MayaDeviceCommand.SeeUserWithCamera(useFrontCamera, userQuery)
            pendingCameraActionAfterPermission = cmd
            _permissionRequests.tryEmit(arrayOf(android.Manifest.permission.CAMERA))
            val msg = if (currentSettings.language == "english") {
                "Allow camera permission first so I can actually see you!"
            } else {
                "Arre pehle camera permission allow karo na, tabhi toh main tumhe dekh paungi!"
            }
            _currentEmotion.value = MayaEmotion.CARING
            _homeAiState.value = AiTaskState.Success(msg)
            if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                voice.speak(msg)
            }
            return
        }

        _mayaEyesFrontCamera.value = useFrontCamera
        _mayaEyesEnabled.value = true
        _currentEmotion.value = MayaEmotion.HAPPY
        _homeAiState.value = AiTaskState.Loading

        if (!mayaEyesController.isReady()) {
            repeat(8) {
                if (mayaEyesController.isReady()) return@repeat
                delay(200L)
            }
            delay(280L)
        } else {
            delay(180L)
        }

        val frame = runCatching { mayaEyesController.captureBitmap(ctx) }.getOrNull()
        if (frame == null) {
            val msg = "Camera preview abhi ready ho raha hai — ek second baad phir bolo 'mujhe dekho'!"
            _currentEmotion.value = MayaEmotion.CARING
            _homeAiState.value = AiTaskState.Success(msg)
            if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                voice.speak(msg)
            }
            return
        }

        if (!MayaOfflineResponder.isNetworkAvailable(ctx)) {
            val offlineMsg = "Camera eyes ON ho gayi hain aur main tumhe dekh sakti hoon, par image samajhne ke liye internet ON karo na!"
            _currentEmotion.value = MayaEmotion.CARING
            _homeAiState.value = AiTaskState.Success(offlineMsg)
            if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                voice.speak(offlineMsg)
            }
            return
        }

        val visionPrompt = buildString {
            append(userQuery.ifBlank { "Mujhe dekho aur batao kaisa lag raha hoon" })
            if (useFrontCamera) {
                append(" (Front selfie camera frame attached from Maya Eyes — react warmly & naturally to how the user looks, their expression/mood/outfit/surroundings in 1-3 cute Hinglish sentences.)")
            } else {
                append(" (Back camera frame attached from Maya Eyes — describe clearly and warmly what you see right in front of them.)")
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertMessage(ChatMessageEntity(role = "user", text = userQuery, persona = currentSettings.persona))
        }
        try {
            val contextTag = MayaRuntime.getContextAwareness(ctx).formatSystemContextTag()
            val rawReply = ai.streamChatTurn(
                userText = visionPrompt,
                attachedBitmap = frame,
                history = chatMessages.value,
                settings = currentSettings,
                memories = memories.value,
                homeCompanionMode = true,
                systemContextTag = contextTag,
                installedAppsHint = cachedInstalledAppsHint,
                onChunk = { partial ->
                    MayaCommandParser.extractPartialEmotion(partial)?.let { em ->
                        _currentEmotion.value = em
                    }
                    val preview = MayaCommandParser.extractStreamingDisplayText(partial)
                    if (preview.isNotEmpty()) {
                        _homeAiState.value = AiTaskState.Streaming(preview)
                    }
                },
            )
            val parsed = MayaCommandParser.extractAiActionTag(rawReply)
            val reply = parsed.cleanReply.ifBlank { "Arre waah, dekh liya! Bohot pyaare lag rahe ho!" }
            _currentEmotion.value = parsed.emotion
            _homeAiState.value = AiTaskState.Success(reply)
            if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                voice.speak(reply)
            }
            viewModelScope.launch(Dispatchers.IO) {
                dao.insertMessage(ChatMessageEntity(role = "model", text = reply, persona = currentSettings.persona))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Maya Eyes look failed", e)
            val err = "Abhi camera image analyse karne me network hiccup aaya, ek baar dubara bolo na!"
            _currentEmotion.value = MayaEmotion.CARING
            _homeAiState.value = AiTaskState.Success(err)
            if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                voice.speak(err)
            }
        }
    }

    private suspend fun dispatchCreationCommand(
        cmd: MayaDeviceCommand,
        currentSettings: MayaUserSettings,
        skipUserMessageInsert: Boolean = false,
    ) {
        when (cmd) {
            is MayaDeviceCommand.CreateWebApp ->
                handleAgenticWebsiteBuild(cmd.spec, currentSettings, skipUserMessageInsert)
            is MayaDeviceCommand.CreateCode ->
                handleAgenticCodeBuild(cmd.spec, cmd.language, currentSettings, skipUserMessageInsert)
            is MayaDeviceCommand.CreateDocument ->
                handleAgenticDocumentTask(cmd.title, cmd.spec, currentSettings, skipUserMessageInsert)
            is MayaDeviceCommand.GenerateImage ->
                handleAgenticImageTask(cmd.prompt, currentSettings, skipUserMessageInsert)
            else -> Unit
        }
    }

    private suspend fun handleAgenticWebsiteBuild(
        prompt: String,
        currentSettings: MayaUserSettings,
        skipUserMessageInsert: Boolean = false,
    ) {
        val lower = prompt.lowercase()
        val slug = when {
            lower.contains("diwali") -> "diwali-card"
            lower.contains("birthday") -> "birthday-card"
            lower.contains("anniversary") -> "anniversary-card"
            lower.contains("holi") -> "holi-card"
            lower.contains("eid") -> "eid-card"
            lower.contains("greeting") || lower.contains("invitation") || Regex("\\bcard\\b").containsMatchIn(lower) -> "maya-greeting-card"
            lower.contains("portfolio") -> "maya-portfolio"
            lower.contains("resume") || lower.contains("cv") || lower.contains("biodata") -> "maya-resume"
            lower.contains("quiz") -> "maya-quiz"
            lower.contains("calculator") -> "maya-calculator"
            lower.contains("game") || lower.contains("tic tac") || lower.contains("snake") -> "maya-mini-game"
            lower.contains("dashboard") || lower.contains("tracker") || lower.contains("planner") -> "maya-dashboard"
            else -> prompt.lowercase()
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
                .split('-')
                .filter { it.length >= 3 && it !in setOf("create", "banao", "website", "webpage", "karo", "wala", "ek", "card") }
                .take(2)
                .joinToString("-")
                .ifBlank { "maya-web" }
        }
        val friendlyTitle = slug.split('-').joinToString(" ") { w ->
            w.replaceFirstChar { it.uppercaseChar() }
        }

        _currentEmotion.value = MayaEmotion.THINKING
        _homeAiState.value = AiTaskState.Loading
        _liveCodeBuildState.value = LiveCodeBuildState(
            isActive = true,
            isMinimized = false,
            projectName = slug,
            promptText = prompt,
            statusText = "Planning architecture...",
            streamedCode = "",
            languageLabel = "HTML",
            fileName = "index.html",
        )

        if (!skipUserMessageInsert) {
            viewModelScope.launch(Dispatchers.IO) {
                dao.insertMessage(ChatMessageEntity(role = "user", text = prompt, persona = currentSettings.persona))
            }
        }

        val introSpeech = when (currentSettings.language) {
            "english" -> "Sure! I've started building $friendlyTitle with glowing dark design and interactive animations. I'll open it live as soon as it's ready!"
            else -> "Arre haan! $friendlyTitle banana shuru kar diya hai... glowing design aur interactive animations ke saath. Taiyaar hote hi screen par khol dungi!"
        }
        if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
            voice.speak(introSpeech)
        }

        try {
            val rawHtml = ai.streamWebsiteBuildHtml(
                userRequest = prompt,
                projectSlug = slug,
                onChunk = { partial ->
                    _liveCodeBuildState.value = _liveCodeBuildState.value.copy(
                        statusText = "Writing index.html...",
                        streamedCode = partial,
                    )
                },
            )
            val cleanedHtml = rawHtml
                .trim()
                .removePrefix("```html")
                .removePrefix("```HTML")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
                .let { code ->
                    if (code.contains("<html", ignoreCase = true) || code.contains("<!doctype", ignoreCase = true)) {
                        code
                    } else {
                        "<!DOCTYPE html><html><body style='background:#060913;color:#f8fafc;font-family:sans-serif;padding:24px'><pre>$code</pre></body></html>"
                    }
                }

            val savedFile = withContext(Dispatchers.IO) {
                val siteDir = File(getApplication<Application>().filesDir, "maya_sites/$slug").apply { mkdirs() }
                val indexFile = File(siteDir, "index.html")
                indexFile.writeText(cleanedHtml, Charsets.UTF_8)
                dao.upsertCodeProject(
                    CodeProjectEntity(
                        name = friendlyTitle,
                        language = "HTML",
                        code = cleanedHtml,
                    )
                )
                indexFile
            }
            val fileUrl = Uri.fromFile(savedFile).toString()

            _liveCodeBuildState.value = _liveCodeBuildState.value.copy(
                statusText = "Ready!",
                streamedCode = cleanedHtml,
                savedFileUrl = fileUrl,
                isCompleted = true,
            )

            val doneSpeech = when (currentSettings.language) {
                "english" -> "$friendlyTitle is ready and open now! Take a look and tell me how it feels."
                else -> "Lo! $friendlyTitle taiyaar hai aur khul bhi gaya! Dekh kar batao kaisa laga, kuch change karna ho toh bolna."
            }
            _currentEmotion.value = MayaEmotion.HAPPY
            _homeAiState.value = AiTaskState.Success(doneSpeech)
            if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                voice.speak(doneSpeech)
            }
            viewModelScope.launch(Dispatchers.IO) {
                dao.insertMessage(ChatMessageEntity(role = "model", text = doneSpeech, persona = currentSettings.persona))
            }

            delay(650L)
            openWebsiteInApp(fileUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Website/Card build failed", e)
            _liveCodeBuildState.value = LiveCodeBuildState()
            val errMsg = if (currentSettings.language == "english") {
                "Couldn't finish building that right now — please try again in a moment."
            } else {
                "Isko banane me thoda network glitch aa gaya, ek baar dubara bolo na!"
            }
            _currentEmotion.value = MayaEmotion.CARING
            _homeAiState.value = AiTaskState.Error(errMsg)
            if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                voice.speak(errMsg)
            }
        }
    }

    private suspend fun handleAgenticCodeBuild(
        prompt: String,
        language: String,
        currentSettings: MayaUserSettings,
        skipUserMessageInsert: Boolean = false,
    ) {
        val ext = when (language.lowercase()) {
            "python" -> "py"
            "kotlin" -> "kt"
            "javascript" -> "js"
            "typescript" -> "ts"
            "java" -> "java"
            "c++" -> "cpp"
            "sql" -> "sql"
            "bash" -> "sh"
            "html" -> "html"
            else -> "txt"
        }
        val slug = prompt.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .split('-')
            .filter { it.length >= 3 && it !in setOf("write", "create", "banao", "likho", "code", "script", "program") }
            .take(2)
            .joinToString("-")
            .ifBlank { "maya-script" }
        val fileName = "$slug.$ext"
        val friendlyTitle = "${language.replaceFirstChar { it.uppercaseChar() }} · ${slug.replace('-', ' ').replaceFirstChar { it.uppercaseChar() }}"

        _currentEmotion.value = MayaEmotion.THINKING
        _homeAiState.value = AiTaskState.Loading
        _liveCodeBuildState.value = LiveCodeBuildState(
            isActive = true,
            isMinimized = false,
            projectName = slug,
            promptText = prompt,
            statusText = "Writing $fileName...",
            streamedCode = "",
            languageLabel = language.uppercase(),
            fileName = fileName,
        )

        if (!skipUserMessageInsert) {
            viewModelScope.launch(Dispatchers.IO) {
                dao.insertMessage(ChatMessageEntity(role = "user", text = prompt, persona = currentSettings.persona))
            }
        }

        val introSpeech = if (currentSettings.language == "english") {
            "Got it! I'm writing your $language code live now and saving it to Code Studio."
        } else {
            "Arre haan! $language code abhi live likh rahi hoon aur Code Studio me save kar dungi!"
        }
        if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
            voice.speak(introSpeech)
        }

        try {
            val rawCode = ai.streamCodeBuild(
                userRequest = prompt,
                language = language,
                projectSlug = slug,
                onChunk = { partial ->
                    _liveCodeBuildState.value = _liveCodeBuildState.value.copy(
                        statusText = "Writing $fileName...",
                        streamedCode = partial,
                    )
                },
            )
            val cleanedCode = rawCode.trim()
                .replace(Regex("^```[a-zA-Z+]*\\s*"), "")
                .removeSuffix("```")
                .trim()

            withContext(Dispatchers.IO) {
                dao.upsertCodeProject(
                    CodeProjectEntity(
                        name = friendlyTitle,
                        language = language,
                        code = cleanedCode,
                    )
                )
            }

            _liveCodeBuildState.value = _liveCodeBuildState.value.copy(
                statusText = "Saved!",
                streamedCode = cleanedCode,
                savedFileUrl = "route:${MayaRoutes.CODE_PROJECTS}",
                isCompleted = true,
            )

            val doneSpeech = if (currentSettings.language == "english") {
                "Done! Your $language code is ready and saved in Code Studio."
            } else {
                "Ho gaya! Poora $language code likh diya hai aur Code Studio me save bhi kar diya!"
            }
            _currentEmotion.value = MayaEmotion.HAPPY
            _homeAiState.value = AiTaskState.Success(doneSpeech)
            if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                voice.speak(doneSpeech)
            }
            viewModelScope.launch(Dispatchers.IO) {
                dao.insertMessage(ChatMessageEntity(role = "model", text = doneSpeech, persona = currentSettings.persona))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Code build failed", e)
            _liveCodeBuildState.value = LiveCodeBuildState()
            val errMsg = "Code likhne me network glitch aa gaya, ek baar dubara bolo na!"
            _currentEmotion.value = MayaEmotion.CARING
            _homeAiState.value = AiTaskState.Error(errMsg)
            if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                voice.speak(errMsg)
            }
        }
    }

    private suspend fun handleAgenticDocumentTask(
        titlePrefix: String,
        prompt: String,
        currentSettings: MayaUserSettings,
        skipUserMessageInsert: Boolean = false,
    ) {
        _currentEmotion.value = MayaEmotion.THINKING
        _homeAiState.value = AiTaskState.Loading
        if (!skipUserMessageInsert) {
            viewModelScope.launch(Dispatchers.IO) {
                dao.insertMessage(ChatMessageEntity(role = "user", text = prompt, persona = currentSettings.persona))
            }
        }
        try {
            val docPrompt = """
                Fulfill the user's request completely, cleanly, and ready-to-use.
                Provide the full finished deliverable (email, notes, plan, essay, shayari, story, itinerary, or guide) clearly structured without filler chatter.
                Request: $prompt
            """.trimIndent()
            val output = ai.streamQuickPrompt(
                prompt = docPrompt,
                systemInstruction = null,
                onChunk = { partial ->
                    _homeAiState.value = AiTaskState.Streaming(partial)
                },
            ).trim()

            if (output.isBlank()) {
                _currentEmotion.value = MayaEmotion.NEUTRAL
                _homeAiState.value = AiTaskState.Error("Couldn't generate content right now.")
                return
            }

            val cleanTitle = "$titlePrefix · ${prompt.take(36)}"
            withContext(Dispatchers.IO) {
                dao.upsertDocument(
                    DocumentEntity(
                        title = cleanTitle,
                        body = output,
                        folder = titlePrefix,
                    )
                )
                dao.insertNotice(
                    NoticeEntity(
                        title = "Saved: $cleanTitle",
                        body = output.take(160),
                        category = "Documents",
                    )
                )
                dao.insertMessage(ChatMessageEntity(role = "model", text = output, persona = currentSettings.persona))
            }

            _currentEmotion.value = MayaEmotion.HAPPY
            _homeAiState.value = AiTaskState.Success(output)
            val speakText = if (output.length > 420) {
                if (currentSettings.language == "english") {
                    "Done! I've written and saved $titlePrefix in Documents for you. Here's the start: ${output.take(240)}"
                } else {
                    "Lo! Tumhara $titlePrefix poora likh kar Documents me save bhi kar diya hai! Dekho: ${output.take(240)}"
                }
            } else {
                output
            }
            if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                voice.speak(speakText)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Document creation failed", e)
            val errMsg = "Document banane me network glitch aa gaya, ek baar dubara try karo!"
            _currentEmotion.value = MayaEmotion.CARING
            _homeAiState.value = AiTaskState.Error(errMsg)
            if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                voice.speak(errMsg)
            }
        }
    }

    private suspend fun handleAgenticImageTask(
        prompt: String,
        currentSettings: MayaUserSettings,
        skipUserMessageInsert: Boolean = false,
    ) {
        _currentEmotion.value = MayaEmotion.THINKING
        _homeAiState.value = AiTaskState.Loading
        if (!skipUserMessageInsert) {
            viewModelScope.launch(Dispatchers.IO) {
                dao.insertMessage(ChatMessageEntity(role = "user", text = prompt, persona = currentSettings.persona))
            }
        }
        val startSpeech = if (currentSettings.language == "english") {
            "Ooh nice idea! Painting your image right now — wait just a second!"
        } else {
            "Arre waah! Abhi yeh pyaari image bana rahi hoon, bas ek second ruko!"
        }
        if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
            voice.speak(startSpeech)
        }
        try {
            val bitmap = ai.generateOrEditImage(prompt)
            val path = if (bitmap != null) {
                saveBitmapToAppFiles(bitmap, "maya_art_${System.currentTimeMillis()}.png")
            } else null

            if (path != null) {
                withContext(Dispatchers.IO) {
                    dao.insertGeneratedImage(GeneratedImageEntity(prompt = prompt.trim(), filePath = path))
                    dao.insertNotice(
                        NoticeEntity(
                            title = "Image Ready",
                            body = prompt.take(120),
                            category = "Pictures",
                        )
                    )
                }
                val doneSpeech = if (currentSettings.language == "english") {
                    "Your picture is ready and saved in My Pictures! Opening it for you now."
                } else {
                    "Lo! Tumhari picture taiyaar hai aur My Pictures me save bhi ho gayi! Khol ke dikha rahi hoon."
                }
                _imageGenState.value = ImageGenState.Success(path)
                _currentEmotion.value = MayaEmotion.HAPPY
                _homeAiState.value = AiTaskState.Success(doneSpeech)
                if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                    voice.speak(doneSpeech)
                }
                delay(550L)
                _openRouteRequests.tryEmit(MayaRoutes.MY_PICTURES)
            } else {
                val errMsg = "Image generate nahi ho paayi — ek baar thoda alag prompt bol kar dekho!"
                _currentEmotion.value = MayaEmotion.CARING
                _homeAiState.value = AiTaskState.Error(errMsg)
                if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                    voice.speak(errMsg)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Image task failed", e)
            val errMsg = "Picture banane me glitch aa gaya, thodi der baad try karo!"
            _currentEmotion.value = MayaEmotion.CARING
            _homeAiState.value = AiTaskState.Error(errMsg)
            if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                voice.speak(errMsg)
            }
        }
    }

    // ---- Chat ----
    fun sendChatMessage(text: String, attachedBitmap: Bitmap? = null) {
        if (text.isBlank() && attachedBitmap == null) return
        viewModelScope.launch {
            val currentSettings = settings.value
            if (attachedBitmap == null) {
                val directCmd = MayaCommandParser.parseDirect(text)
                if (directCmd != null) {
                    val res = executeDeviceCommand(directCmd)
                    _chatAiState.value = AiTaskState.Success(res.spokenFeedback)
                    if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                        voice.speak(res.spokenFeedback)
                    }
                    viewModelScope.launch(Dispatchers.IO) {
                        dao.insertMessage(ChatMessageEntity(role = "user", text = text, persona = currentSettings.persona))
                        dao.insertMessage(ChatMessageEntity(role = "model", text = res.spokenFeedback, persona = currentSettings.persona))
                        MayaMemoryLearner.learnFromTurn(text, res.spokenFeedback, dao, ai, prefs, currentSettings, networkAvailable = false)
                    }
                    return@launch
                }
                val instantReply = MayaOfflineResponder.tryInstantFastReply(getApplication(), text, currentSettings)
                if (instantReply != null) {
                    _chatAiState.value = AiTaskState.Success(instantReply)
                    if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                        voice.speak(instantReply)
                    }
                    viewModelScope.launch(Dispatchers.IO) {
                        dao.insertMessage(ChatMessageEntity(role = "user", text = text, persona = currentSettings.persona))
                        dao.insertMessage(ChatMessageEntity(role = "model", text = instantReply, persona = currentSettings.persona))
                    }
                    return@launch
                }
                if (!MayaOfflineResponder.isNetworkAvailable(getApplication())) {
                    val offlineReply = MayaOfflineResponder.replyForLocalOrOffline(getApplication(), text, currentSettings)
                    _chatAiState.value = AiTaskState.Success(offlineReply)
                    if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                        voice.speak(offlineReply)
                    }
                    viewModelScope.launch(Dispatchers.IO) {
                        dao.insertMessage(ChatMessageEntity(role = "user", text = text, persona = currentSettings.persona))
                        dao.insertMessage(ChatMessageEntity(role = "model", text = offlineReply, persona = currentSettings.persona))
                        MayaMemoryLearner.learnFromTurn(text, offlineReply, dao, ai, prefs, currentSettings, networkAvailable = false)
                    }
                    return@launch
                }
                MayaCommandParser.detectCreationTask(text)?.let { taskCmd ->
                    if (taskCmd is MayaDeviceCommand.CreateWebApp ||
                        taskCmd is MayaDeviceCommand.CreateCode ||
                        taskCmd is MayaDeviceCommand.GenerateImage
                    ) {
                        _openRouteRequests.tryEmit(MayaRoutes.HOME)
                    }
                    dispatchCreationCommand(taskCmd, currentSettings)
                    return@launch
                }
            }

            _chatAiState.value = AiTaskState.Loading
            _currentEmotion.value = MayaEmotion.THINKING
            val currentMemories = memories.value
            val history = chatMessages.value
            val savedPath = if (attachedBitmap != null) {
                saveBitmapToAppFiles(attachedBitmap, "chat_attach_${System.currentTimeMillis()}.jpg")
            } else {
                null
            }
            val userDisplay = text.ifBlank { "Analyze attached image" }
            viewModelScope.launch(Dispatchers.IO) {
                dao.insertMessage(
                    ChatMessageEntity(
                        role = "user",
                        text = userDisplay,
                        imagePath = savedPath,
                        persona = currentSettings.persona,
                    )
                )
            }
            try {
                val systemContextTag = MayaRuntime.getContextAwareness(getApplication()).formatSystemContextTag()
                val liveScreenSummary = if (MayaAccessibilityBridge.isConnected.value) {
                    MayaAccessibilityBridge.readVisibleScreenSummary().orEmpty().take(900)
                } else ""
                val rawReply = ai.streamChatTurn(
                    userText = userDisplay,
                    attachedBitmap = attachedBitmap,
                    history = history,
                    settings = currentSettings,
                    memories = currentMemories,
                    systemContextTag = systemContextTag,
                    liveScreenSummary = liveScreenSummary,
                    installedAppsHint = cachedInstalledAppsHint,
                    onChunk = { partial ->
                        MayaCommandParser.extractPartialEmotion(partial)?.let { em ->
                            _currentEmotion.value = em
                        }
                        val preview = MayaCommandParser.extractStreamingDisplayText(partial)
                        if (preview.isNotEmpty()) {
                            _chatAiState.value = AiTaskState.Streaming(preview)
                        }
                    }
                )
                val parsed = MayaCommandParser.extractAiActionTag(rawReply)
                val creationCmd = parsed.command?.takeIf {
                    it is MayaDeviceCommand.CreateWebApp ||
                        it is MayaDeviceCommand.CreateCode ||
                        it is MayaDeviceCommand.CreateDocument ||
                        it is MayaDeviceCommand.GenerateImage
                }
                if (creationCmd != null) {
                    val intro = parsed.cleanReply.ifBlank { "Arre haan! Abhi bana rahi hoon..." }
                    _chatAiState.value = AiTaskState.Success(intro)
                    _openRouteRequests.tryEmit(MayaRoutes.HOME)
                    dispatchCreationCommand(creationCmd, currentSettings, skipUserMessageInsert = true)
                    return@launch
                }
                if (parsed.command != null) {
                    executeDeviceCommand(parsed.command)
                }
                val reply = parsed.cleanReply.ifBlank {
                    if (parsed.command != null) "Ho gaya, abhi kar diya!" else ""
                }
                if (reply.isNotBlank()) {
                    _currentEmotion.value = parsed.emotion
                    _chatAiState.value = AiTaskState.Success(reply)
                    if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                        voice.speak(reply)
                    }
                    viewModelScope.launch(Dispatchers.IO) {
                        dao.insertMessage(
                            ChatMessageEntity(
                                role = "model",
                                text = reply,
                                persona = currentSettings.persona,
                            )
                        )
                        MayaMemoryLearner.learnFromTurn(userDisplay, reply, dao, ai, prefs, currentSettings, networkAvailable = true)
                    }
                } else {
                    _chatAiState.value = AiTaskState.Error("Maya returned an empty response.")
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Chat timed out", e)
                if (attachedBitmap == null) {
                    val fallback = MayaOfflineResponder.replyForLocalOrOffline(getApplication(), userDisplay, currentSettings)
                    dao.insertMessage(ChatMessageEntity(role = "model", text = fallback, persona = currentSettings.persona))
                    _chatAiState.value = AiTaskState.Success(fallback)
                    if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                        voice.speak(fallback)
                    }
                } else {
                    _chatAiState.value = AiTaskState.Error("Network slow hone se response time out ho gaya — ek baar phir bhejo.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chat failed", e)
                val isAppCheck = MayaOfflineResponder.isAppCheckTokenError(e)
                val isNetOrEof = MayaOfflineResponder.isNetworkOrEofError(e) || !MayaOfflineResponder.isNetworkAvailable(getApplication())
                if (attachedBitmap == null && (isAppCheck || isNetOrEof)) {
                    val fallback = MayaOfflineResponder.replyForLocalOrOffline(
                        context = getApplication(),
                        rawText = userDisplay,
                        settings = currentSettings,
                        appCheckError = isAppCheck,
                    )
                    dao.insertMessage(
                        ChatMessageEntity(
                            role = "model",
                            text = fallback,
                            persona = currentSettings.persona,
                        )
                    )
                    _chatAiState.value = AiTaskState.Success(fallback)
                    if (currentSettings.ttsEnabled && currentSettings.autoSpeakReplies) {
                        voice.speak(fallback)
                    }
                } else {
                    val rawMsg = e.localizedMessage.orEmpty()
                    val detail = e.cause?.localizedMessage?.takeIf { it.isNotBlank() }.orEmpty()
                    val msg = when {
                        isNetOrEof ->
                            "Network abhi unstable hai — ek second baad dubara try karo."
                        detail.isNotBlank() && rawMsg.contains("unexpected", ignoreCase = true) ->
                            "Connection hiccup: $detail"
                        rawMsg.isNotBlank() -> rawMsg
                        else -> "Chat request failed."
                    }
                    _chatAiState.value = AiTaskState.Error(msg)
                }
            }
        }
    }

    // ---- Full Device Control Execution ----
    fun executeDeviceCommand(cmd: MayaDeviceCommand): DeviceActionResult {
        return MayaRuntime.executeDeviceCommand(
            context = getApplication<Application>(),
            cmd = cmd,
            settings = settings.value,
            memories = memories.value,
            onRequestPermissions = { _permissionRequests.tryEmit(it) },
            onOpenRoute = { _openRouteRequests.tryEmit(it) },
        )
    }

    fun toggleBackgroundService(enable: Boolean) {
        val ctx = getApplication<Application>()
        viewModelScope.launch { prefs.updateBackgroundControl(enable) }
        if (enable) MayaBackgroundService.start(ctx) else MayaBackgroundService.stop(ctx)
    }

    fun toggleWakeWord(enable: Boolean) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            prefs.updateWakeWordEnabled(enable)
            if (enable) {
                prefs.updateBackgroundControl(true)
                MayaBackgroundService.start(ctx)
            }
        }
    }

    fun toggleBusyAutoAnswer(enable: Boolean) {
        val ctx = getApplication<Application>()
        MayaControlRuntimeState.setAutoAnswerCalls(enable)
        viewModelScope.launch {
            prefs.updateBusyAutoAnswer(enable)
            if (enable) {
                prefs.updateBackgroundControl(true)
                MayaBackgroundService.start(ctx)
            }
        }
    }

    fun toggleAutoLearnMemories(enable: Boolean) {
        viewModelScope.launch {
            prefs.updateAutoLearnMemories(enable)
        }
    }

    fun toggleProactiveCompanion(enable: Boolean) {
        val ctx = getApplication<Application>()
        MayaControlRuntimeState.setProactiveCompanionEnabled(enable)
        viewModelScope.launch {
            prefs.updateProactiveCompanionCheckIn(enable)
            if (enable) {
                prefs.updateBackgroundControl(true)
                MayaBackgroundService.start(ctx)
            }
        }
    }

    fun saveUnlockGesture(points: List<Pair<Float, Float>>) {
        viewModelScope.launch {
            if (points.size < 2) {
                prefs.updateSavedUnlockGesture("")
                return@launch
            }
            val arr = JSONArray().apply {
                points.forEach { (x, y) ->
                    put(JSONArray().apply {
                        put(x.toDouble())
                        put(y.toDouble())
                    })
                }
            }
            prefs.updateSavedUnlockGesture(arr.toString())
            MayaControlRuntimeState.recordEvent("Unlock pattern/gesture saved (${points.size} points)")
        }
    }

    fun saveUnlockPin(pin: String) {
        viewModelScope.launch {
            val clean = pin.filter { it.isDigit() }.take(12)
            prefs.updateSavedUnlockPin(clean)
            MayaControlRuntimeState.recordEvent(
                if (clean.isNotEmpty()) "Lockscreen PIN saved for auto-unlock" else "Lockscreen PIN cleared"
            )
        }
    }

    fun testUnlockGesture() {
        val res = executeDeviceCommand(MayaDeviceCommand.WakeAndUnlockPhone)
        if (settings.value.ttsEnabled && settings.value.autoSpeakReplies) {
            voice.speak(res.spokenFeedback)
        }
    }

    fun getLaunchableApps(): List<InstalledAppInfo> = deviceController.getLaunchableApps()

    fun clearChat() {
        viewModelScope.launch {
            dao.clearChat()
            _chatAiState.value = AiTaskState.Idle
        }
    }

    fun extractMemoriesFromRecentChat(onResult: (Int, String?) -> Unit) {
        viewModelScope.launch {
            val msgs = dao.getAllMessages().takeLast(12)
            if (msgs.isEmpty()) {
                onResult(0, "No recent conversation to extract memories from.")
                return@launch
            }
            val transcript = msgs.joinToString("\n") { "${it.role}: ${it.text}" }
            try {
                val localCandidates = msgs
                    .filter { it.role == "user" }
                    .flatMap { MayaMemoryLearner.extractLocalMemories(it.text) }
                val cloudCandidates = if (MayaOfflineResponder.isNetworkAvailable(getApplication())) {
                    ai.extractMemories(transcript)
                } else {
                    emptyList()
                }
                val savedCount = MayaMemoryLearner.saveUniqueMemories(
                    candidates = localCandidates + cloudCandidates,
                    dao = dao,
                    prefs = prefs,
                    currentSettings = settings.value,
                    notifyIfAdded = true,
                )
                onResult(savedCount, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Memory extraction failed", e)
                onResult(0, e.localizedMessage ?: "Failed to extract memories.")
            }
        }
    }

    // ---- Scanner & Vision ----
    fun analyzeScannedBitmap(bitmap: Bitmap, prompt: String) {
        viewModelScope.launch {
            _scannerAiState.value = AiTaskState.Loading
            try {
                val answer = ai.analyzeBitmap(bitmap, prompt) { partial ->
                    _scannerAiState.value = AiTaskState.Streaming(partial)
                }
                if (answer.isNotBlank()) {
                    _scannerAiState.value = AiTaskState.Success(answer)
                    if (settings.value.ttsEnabled && settings.value.autoSpeakReplies) {
                        voice.speak(answer)
                    }
                } else {
                    _scannerAiState.value = AiTaskState.Error("No visual analysis returned.")
                }
            } catch (e: TimeoutCancellationException) {
                _scannerAiState.value = AiTaskState.Error("Scanner timed out. Try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Scanner failed", e)
                _scannerAiState.value = AiTaskState.Error(e.localizedMessage ?: "Scan failed.")
            }
        }
    }

    fun clearScannerState() {
        _scannerAiState.value = AiTaskState.Idle
    }

    // ---- Memories ----
    fun addMemory(content: String, category: String = "General") {
        if (content.isBlank()) return
        viewModelScope.launch {
            dao.insertMemory(MemoryEntity(content = content.trim(), category = category))
        }
    }

    fun toggleMemoryPin(memory: MemoryEntity) {
        viewModelScope.launch {
            dao.updateMemory(memory.copy(pinned = !memory.pinned))
        }
    }

    fun deleteMemory(memory: MemoryEntity) {
        viewModelScope.launch { dao.deleteMemory(memory) }
    }

    fun clearMemories() {
        viewModelScope.launch { dao.clearMemories() }
    }

    // ---- Documents ----
    fun saveDocument(doc: DocumentEntity) {
        viewModelScope.launch {
            dao.upsertDocument(doc.copy(updatedAt = System.currentTimeMillis()))
        }
    }

    fun deleteDocument(doc: DocumentEntity) {
        viewModelScope.launch { dao.deleteDocument(doc) }
    }

    // ---- Rules ----
    fun saveRule(rule: RuleEntity) {
        viewModelScope.launch { dao.upsertRule(rule) }
    }

    fun deleteRule(rule: RuleEntity) {
        viewModelScope.launch { dao.deleteRule(rule) }
    }

    fun runRuleNow(rule: RuleEntity) {
        viewModelScope.launch {
            dao.upsertRule(rule.copy(lastRunAt = System.currentTimeMillis()))
            _toolAiState.value = AiTaskState.Loading
            try {
                val output = ai.streamQuickPrompt(
                    prompt = "Execute this personal assistant automation rule concisely:\nRule: ${rule.title}\nTrigger: ${rule.triggerText}\nAction: ${rule.actionText}",
                    systemInstruction = ai.buildPersonaSystemPrompt(settings.value, memories.value),
                    onChunk = { _toolAiState.value = AiTaskState.Streaming(it) }
                )
                _toolAiState.value = AiTaskState.Success(output)
                dao.insertNotice(
                    NoticeEntity(
                        title = "Rule ran: ${rule.title}",
                        body = output.take(180),
                        category = "Automation",
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _toolAiState.value = AiTaskState.Error(e.localizedMessage ?: "Rule execution failed.")
            }
        }
    }

    fun runGodModeMission(goal: String, autoSave: Boolean) {
        if (goal.isBlank()) return
        viewModelScope.launch {
            _toolAiState.value = AiTaskState.Loading
            try {
                val prompt = """
                    You are Maya running in GOD MODE (Advanced Autonomous Agentic Mode).
                    Break down and execute the user's goal thoroughly in 3 structured phases:
                    1. MISSION PLAN (concise numbered roadmap)
                    2. DEEP EXECUTION (deliver complete concrete steps, drafts, schedules, or solutions)
                    3. NEXT ACTIONS (immediate actions to take today)

                    Goal: $goal
                """.trimIndent()
                val output = ai.streamQuickPrompt(
                    prompt = prompt,
                    systemInstruction = ai.buildPersonaSystemPrompt(settings.value, memories.value),
                    onChunk = { _toolAiState.value = AiTaskState.Streaming(it) }
                )
                if (output.isNotBlank()) {
                    _toolAiState.value = AiTaskState.Success(output)
                    if (autoSave) {
                        dao.upsertDocument(
                            DocumentEntity(
                                title = "God Mode: ${goal.take(42)}",
                                body = output,
                                folder = "God Mode",
                            )
                        )
                        dao.insertNotice(
                            NoticeEntity(
                                title = "God Mode Mission Complete",
                                body = "Saved report for '${goal.take(50)}' to Documents.",
                                category = "God Mode",
                            )
                        )
                    }
                } else {
                    _toolAiState.value = AiTaskState.Error("Mission returned empty output.")
                }
            } catch (e: TimeoutCancellationException) {
                _toolAiState.value = AiTaskState.Error("God Mode timed out. Try a shorter mission.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "God Mode failed", e)
                _toolAiState.value = AiTaskState.Error(e.localizedMessage ?: "God Mode failed.")
            }
        }
    }

    // ---- Shared AI Helper for Productivity & Whiteboard ----
    fun runToolPrompt(prompt: String, systemHint: String? = null) {
        viewModelScope.launch {
            _toolAiState.value = AiTaskState.Loading
            try {
                val result = ai.streamQuickPrompt(
                    prompt = prompt,
                    systemInstruction = systemHint ?: ai.buildPersonaSystemPrompt(settings.value, memories.value),
                    onChunk = { _toolAiState.value = AiTaskState.Streaming(it) }
                )
                _toolAiState.value = if (result.isNotBlank()) {
                    AiTaskState.Success(result)
                } else {
                    AiTaskState.Error("No response returned.")
                }
            } catch (e: TimeoutCancellationException) {
                _toolAiState.value = AiTaskState.Error("Request timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Tool prompt failed", e)
                _toolAiState.value = AiTaskState.Error(e.localizedMessage ?: "Request failed.")
            }
        }
    }

    fun analyzeToolBitmap(bitmap: Bitmap, prompt: String) {
        viewModelScope.launch {
            _toolAiState.value = AiTaskState.Loading
            try {
                val result = ai.analyzeBitmap(bitmap, prompt) { partial ->
                    _toolAiState.value = AiTaskState.Streaming(partial)
                }
                _toolAiState.value = if (result.isNotBlank()) {
                    AiTaskState.Success(result)
                } else {
                    AiTaskState.Error("No visual response returned.")
                }
            } catch (e: TimeoutCancellationException) {
                _toolAiState.value = AiTaskState.Error("Analysis timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Tool bitmap analysis failed", e)
                _toolAiState.value = AiTaskState.Error(e.localizedMessage ?: "Analysis failed.")
            }
        }
    }

    fun clearToolAiState() {
        _toolAiState.value = AiTaskState.Idle
    }

    // ---- Markets ----
    fun saveWatchItem(item: MarketWatchEntity) {
        viewModelScope.launch { dao.upsertWatchItem(item) }
    }

    fun deleteWatchItem(item: MarketWatchEntity) {
        viewModelScope.launch { dao.deleteWatchItem(item) }
    }

    // ---- Marketing ----
    fun saveMarketingItem(item: MarketingItemEntity) {
        viewModelScope.launch { dao.upsertMarketingItem(item) }
    }

    fun deleteMarketingItem(item: MarketingItemEntity) {
        viewModelScope.launch { dao.deleteMarketingItem(item) }
    }

    // ---- Code Projects ----
    fun saveCodeProject(project: CodeProjectEntity) {
        viewModelScope.launch {
            dao.upsertCodeProject(project.copy(updatedAt = System.currentTimeMillis()))
        }
    }

    fun deleteCodeProject(project: CodeProjectEntity) {
        viewModelScope.launch { dao.deleteCodeProject(project) }
    }

    // ---- Image Generation (My Pictures) ----
    fun generateImage(prompt: String, editBitmap: Bitmap? = null) {
        if (prompt.isBlank()) return
        viewModelScope.launch {
            _imageGenState.value = ImageGenState.Loading
            try {
                val bitmap = ai.generateOrEditImage(prompt, editBitmap)
                if (bitmap != null) {
                    val path = saveBitmapToAppFiles(bitmap, "maya_art_${System.currentTimeMillis()}.png")
                    if (path != null) {
                        dao.insertGeneratedImage(GeneratedImageEntity(prompt = prompt.trim(), filePath = path))
                        _imageGenState.value = ImageGenState.Success(path)
                    } else {
                        _imageGenState.value = ImageGenState.Error("Failed to save generated image.")
                    }
                } else {
                    _imageGenState.value = ImageGenState.Error("Model did not return an image.")
                }
            } catch (e: TimeoutCancellationException) {
                _imageGenState.value = ImageGenState.Error("Image generation timed out after 60 seconds.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Image generation failed", e)
                _imageGenState.value = ImageGenState.Error(e.localizedMessage ?: "Image generation failed.")
            }
        }
    }

    fun deleteGeneratedImage(item: GeneratedImageEntity) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { File(item.filePath).delete() }
            }
            dao.deleteGeneratedImage(item)
        }
    }

    // ---- Notices ----
    fun addNotice(title: String, body: String, category: String = "Maya") {
        viewModelScope.launch {
            dao.insertNotice(NoticeEntity(title = title, body = body, category = category))
        }
    }

    fun markAllNoticesRead() {
        viewModelScope.launch { dao.markAllNoticesRead() }
    }

    fun clearNotices() {
        viewModelScope.launch { dao.clearNotices() }
    }

    // ---- Backup JSON Export/Import ----
    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        val root = JSONObject()
        val s = settings.value
        root.put("version", "5.2.71")
        root.put("exportedAt", System.currentTimeMillis())
        root.put(
            "settings",
            JSONObject().apply {
                put("paletteKey", s.paletteKey)
                put("surfaceStyleKey", s.surfaceStyleKey)
                put("cornerStyleKey", s.cornerStyleKey)
                put("fontStyleKey", s.fontStyleKey)
                put("textScaleKey", s.textScaleKey)
                put("persona", s.persona)
                put("language", s.language)
                put("userName", s.userName)
                put("userCity", s.userCity)
                put("orbStyle", s.orbStyle)
            }
        )
        root.put(
            "memories",
            JSONArray().apply {
                dao.getAllMemories().forEach {
                    put(JSONObject().apply {
                        put("content", it.content)
                        put("category", it.category)
                        put("pinned", it.pinned)
                    })
                }
            }
        )
        root.put(
            "documents",
            JSONArray().apply {
                dao.getAllDocuments().forEach {
                    put(JSONObject().apply {
                        put("title", it.title)
                        put("body", it.body)
                        put("folder", it.folder)
                    })
                }
            }
        )
        root.put(
            "rules",
            JSONArray().apply {
                dao.getAllRules().forEach {
                    put(JSONObject().apply {
                        put("title", it.title)
                        put("triggerText", it.triggerText)
                        put("actionText", it.actionText)
                        put("enabled", it.enabled)
                    })
                }
            }
        )
        root.toString(2)
    }

    suspend fun importBackupJson(rawJson: String): Result<Int> = runCatching {
        val root = JSONObject(rawJson)
        var importedCount = 0
        root.optJSONObject("settings")?.let { st ->
            st.optString("paletteKey").takeIf { it.isNotBlank() }?.let { prefs.updatePalette(it) }
            st.optString("surfaceStyleKey").takeIf { it.isNotBlank() }?.let { prefs.updateSurfaceStyle(it) }
            st.optString("cornerStyleKey").takeIf { it.isNotBlank() }?.let { prefs.updateCornerStyle(it) }
            st.optString("fontStyleKey").takeIf { it.isNotBlank() }?.let { prefs.updateFontStyle(it) }
            st.optString("textScaleKey").takeIf { it.isNotBlank() }?.let { prefs.updateTextScale(it) }
            prefs.updatePersona(
                persona = st.optString("persona").takeIf { it.isNotBlank() },
                language = st.optString("language").takeIf { it.isNotBlank() },
            )
            val name = st.optString("userName")
            val city = st.optString("userCity")
            if (name.isNotBlank() || city.isNotBlank()) prefs.updateProfile(name, city)
        }
        root.optJSONArray("memories")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                dao.insertMemory(
                    MemoryEntity(
                        content = obj.getString("content"),
                        category = obj.optString("category", "General"),
                        pinned = obj.optBoolean("pinned", false),
                    )
                )
                importedCount++
            }
        }
        root.optJSONArray("documents")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                dao.upsertDocument(
                    DocumentEntity(
                        title = obj.getString("title"),
                        body = obj.optString("body", ""),
                        folder = obj.optString("folder", "Notes"),
                    )
                )
                importedCount++
            }
        }
        root.optJSONArray("rules")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                dao.upsertRule(
                    RuleEntity(
                        title = obj.getString("title"),
                        triggerText = obj.optString("triggerText", ""),
                        actionText = obj.optString("actionText", ""),
                        enabled = obj.optBoolean("enabled", true),
                    )
                )
                importedCount++
            }
        }
        importedCount
    }

    private suspend fun saveBitmapToAppFiles(bitmap: Bitmap, fileName: String): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(getApplication<Application>().filesDir, "maya_media").apply { mkdirs() }
                val file = File(dir, fileName)
                FileOutputStream(file).use { out ->
                    val format = if (fileName.endsWith(".png")) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                    bitmap.compress(format, 92, out)
                }
                file.absolutePath
            }.getOrNull()
        }

    override fun onCleared() {
        super.onCleared()
        // Keep shared TTS & 24/7 background wake-word alive when Activity is closed/minimized
        voice.stopManualListeningOnly()
    }
}
