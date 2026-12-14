package com.example.control

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.ai.MayaAiRepository
import com.example.data.ai.MayaMemoryLearner
import com.example.data.ai.MayaOfflineResponder
import com.example.data.local.ChatMessageEntity
import com.example.data.local.MayaDatabase
import com.example.data.local.MemoryEntity
import com.example.data.prefs.MayaPreferencesRepository
import com.example.data.prefs.MayaUserSettings
import com.example.ui.MayaRoutes
import com.example.voice.MayaVoiceController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar

private const val TAG = "MayaRuntime"

/**
 * Process-scoped holder so Maya's voice engine, device controller, wake-word pipeline,
 * and automation coroutines keep running seamlessly in the background even if MainActivity is closed or screen is off.
 */
object MayaRuntime {
    @Volatile
    private var voiceController: MayaVoiceController? = null

    @Volatile
    private var deviceController: MayaDeviceController? = null

    @Volatile
    private var aiRepo: MayaAiRepository? = null

    @Volatile
    private var contextAwarenessManager: MayaContextAwarenessManager? = null

    val backgroundScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var lastProactiveGlobalMs = 0L

    @Volatile
    private var lastVoiceInteractionMs = 0L

    @Volatile
    private var lastProactiveLine = ""

    private val _proactiveReplies = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val proactiveReplies: SharedFlow<String> = _proactiveReplies.asSharedFlow()

    data class LiveVoiceTurn(
        val userText: String,
        val modelReply: String,
        val emotion: MayaEmotion = MayaEmotion.NEUTRAL,
        val needsFollowUp: Boolean = false,
    )

    private val _liveCaptionedTurns = MutableSharedFlow<LiveVoiceTurn>(extraBufferCapacity = 8)
    val liveCaptionedTurns: SharedFlow<LiveVoiceTurn> = _liveCaptionedTurns.asSharedFlow()

    private val _pendingAppTaskRequests = MutableSharedFlow<MayaDeviceCommand>(extraBufferCapacity = 8)
    val pendingAppTaskRequests: SharedFlow<MayaDeviceCommand> = _pendingAppTaskRequests.asSharedFlow()

    private val lastProactivePerAppMs = HashMap<String, Long>()

    fun markUserVoiceActivity() {
        lastVoiceInteractionMs = System.currentTimeMillis()
    }

    fun getLastActivityMs(): Long = maxOf(lastProactiveGlobalMs, lastVoiceInteractionMs)

    fun getVoice(context: Context): MayaVoiceController {
        return voiceController ?: synchronized(this) {
            voiceController ?: MayaVoiceController(context.applicationContext).also {
                voiceController = it
            }
        }
    }

    fun getController(context: Context): MayaDeviceController {
        return deviceController ?: synchronized(this) {
            deviceController ?: MayaDeviceController(context.applicationContext).also {
                deviceController = it
            }
        }
    }

    private fun getAiRepo(): MayaAiRepository {
        return aiRepo ?: synchronized(this) {
            aiRepo ?: MayaAiRepository().also { aiRepo = it }
        }
    }

    fun getContextAwareness(context: Context): MayaContextAwarenessManager {
        return contextAwarenessManager ?: synchronized(this) {
            contextAwarenessManager ?: MayaContextAwarenessManager(context.applicationContext).also {
                contextAwarenessManager = it
            }
        }
    }

    fun buildAllControlPermissions(): Array<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.CAMERA)
        add(Manifest.permission.CALL_PHONE)
        add(Manifest.permission.READ_PHONE_STATE)
        add(Manifest.permission.READ_CONTACTS)
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            add(Manifest.permission.ACTIVITY_RECOGNITION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            add(Manifest.permission.ANSWER_PHONE_CALLS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }.toTypedArray()

    private fun commandRequiresUnlockedScreen(cmd: MayaDeviceCommand): Boolean = when (cmd) {
        is MayaDeviceCommand.PlayYouTube,
        is MayaDeviceCommand.OpenApp,
        is MayaDeviceCommand.AppSearchAndAct,
        is MayaDeviceCommand.WebSearch,
        is MayaDeviceCommand.WhatsAppSend,
        is MayaDeviceCommand.AlarmTime,
        is MayaDeviceCommand.OpenAlarms,
        is MayaDeviceCommand.NetworkToggle,
        is MayaDeviceCommand.OpenPanel,
        is MayaDeviceCommand.Nav,
        is MayaDeviceCommand.Scroll,
        is MayaDeviceCommand.ClickText,
        is MayaDeviceCommand.TypeText,
        is MayaDeviceCommand.SwipeGesture,
        is MayaDeviceCommand.DoubleTapScreen,
        is MayaDeviceCommand.ReadScreen,
        is MayaDeviceCommand.ExecuteScreenActions,
        -> true
        else -> false
    }

    fun executeDeviceCommand(
        context: Context,
        cmd: MayaDeviceCommand,
        settings: MayaUserSettings,
        memories: List<MemoryEntity> = emptyList(),
        onRequestPermissions: ((Array<String>) -> Unit)? = null,
        onOpenRoute: ((String) -> Unit)? = null,
    ): DeviceActionResult {
        val ctx = context.applicationContext
        val controller = getController(ctx)
        val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager

        // If phone is currently locked and user asked for an app/action command, auto-unlock first!
        if (km.isKeyguardLocked && commandRequiresUnlockedScreen(cmd)) {
            controller.wakeScreenUp(15_000L)
            if (MayaAccessibilityBridge.isConnected.value) {
                backgroundScope.launch {
                    val unlocked = MayaAccessibilityBridge.performUnlockGestureOrSwipe(
                        settings.savedUnlockGestureJson,
                        settings.savedUnlockPin,
                    )
                    if (unlocked) {
                        delay(180L)
                        executeDeviceCommandImmediate(ctx, cmd, settings, memories, onRequestPermissions, onOpenRoute)
                    } else {
                        MayaControlRuntimeState.recordEvent("Phone abhi locked hai — pattern/PIN Control Hub mein check karo")
                        if (settings.ttsEnabled) {
                            getVoice(ctx).speak("Phone lock nahi khul paaya — Control Hub mein pattern ya PIN save kar lo!")
                        }
                    }
                }
                val res = DeviceActionResult(true, "Phone unlock karke aapka kaam chala rahi hoon!")
                MayaControlRuntimeState.recordEvent(res.spokenFeedback)
                return res
            }
        }

        return executeDeviceCommandImmediate(ctx, cmd, settings, memories, onRequestPermissions, onOpenRoute)
    }

    private fun executeDeviceCommandImmediate(
        context: Context,
        cmd: MayaDeviceCommand,
        settings: MayaUserSettings,
        memories: List<MemoryEntity> = emptyList(),
        onRequestPermissions: ((Array<String>) -> Unit)? = null,
        onOpenRoute: ((String) -> Unit)? = null,
    ): DeviceActionResult {
        val ctx = context.applicationContext
        val controller = getController(ctx)
        val prefs = MayaPreferencesRepository(ctx)

        val result = when (cmd) {
            is MayaDeviceCommand.PlayYouTube -> {
                val effectiveQuery = if (MayaCommandParser.isCuratedAutoPick(cmd.query)) {
                    MayaMemoryLearner.personalizeYouTubeQueryFromMemories(cmd.query, memories, wasGenericRequest = true)
                } else {
                    cmd.query
                }
                MayaMemoryLearner.saveLastPlayedSong(ctx, effectiveQuery)
                backgroundScope.launch { prefs.updateLastPlayedSong(effectiveQuery) }
                val res = controller.playYouTubeSong(effectiveQuery)
                if (res.success) {
                    if (MayaAccessibilityBridge.isConnected.value) {
                        backgroundScope.launch {
                            MayaAccessibilityBridge.automateYouTubePlay(
                                query = effectiveQuery,
                                announceOnPlay = settings.ttsEnabled,
                            )
                        }
                        res
                    } else {
                        DeviceActionResult(
                            true,
                            "Arre haan! YouTube par \"$effectiveQuery\" khol diya hai!"
                        )
                    }
                } else {
                    res
                }
            }
            is MayaDeviceCommand.PlayLastSong -> {
                val savedSong = MayaMemoryLearner.getLastPlayedSong(ctx)
                    .ifBlank { settings.lastPlayedSong }
                if (savedSong.isBlank()) {
                    val fallbackPick = MayaMemoryLearner.personalizeYouTubeQueryFromMemories(
                        MayaCommandParser.smartYouTubeQuery(""),
                        memories,
                        wasGenericRequest = true,
                    )
                    MayaMemoryLearner.saveLastPlayedSong(ctx, fallbackPick)
                    backgroundScope.launch { prefs.updateLastPlayedSong(fallbackPick) }
                    val res = controller.playYouTubeSong(fallbackPick)
                    if (res.success && MayaAccessibilityBridge.isConnected.value) {
                        backgroundScope.launch {
                            MayaAccessibilityBridge.automateYouTubePlay(
                                query = fallbackPick,
                                announceOnPlay = settings.ttsEnabled,
                            )
                        }
                    }
                    DeviceActionResult(true, "Pichhla gaana yaad nahi tha abhi, par \"$fallbackPick\" chala diya hai!")
                } else {
                    val res = controller.playYouTubeSong(savedSong)
                    if (res.success && MayaAccessibilityBridge.isConnected.value) {
                        backgroundScope.launch {
                            MayaAccessibilityBridge.automateYouTubePlay(
                                query = savedSong,
                                announceOnPlay = settings.ttsEnabled,
                            )
                        }
                    }
                    if (res.success) {
                        DeviceActionResult(true, "Arre haan! Wahi gaana \"$savedSong\" phir se chala rahi hoon!")
                    } else {
                        res
                    }
                }
            }
            is MayaDeviceCommand.SkipYouTubeAd -> {
                val status = if (MayaAccessibilityBridge.isConnected.value) {
                    MayaAccessibilityBridge.skipYouTubeAdOrNext(cmd.nextIfNoAd)
                } else {
                    0
                }
                when (status) {
                    1 -> DeviceActionResult(true, "YouTube ad skip kar diya!")
                    2 -> DeviceActionResult(true, "Agla video chala rahi hoon!")
                    else -> {
                        if (cmd.nextIfNoAd) {
                            controller.mediaControl(MediaControlAction.NEXT)
                        } else {
                            DeviceActionResult(
                                false,
                                "Ad button screen par abhi nahi dikh raha (auto-skip ke liye Maya Accessibility ON rakho)."
                            )
                        }
                    }
                }
            }
            is MayaDeviceCommand.OpenApp -> controller.openAppByName(cmd.appName)
            is MayaDeviceCommand.AnswerCall -> controller.answerIncomingCall()
            is MayaDeviceCommand.EndCall -> controller.endCurrentCall()
            is MayaDeviceCommand.MakeCall -> controller.makePhoneCall(cmd.target)
            is MayaDeviceCommand.Speakerphone -> controller.setSpeakerphone(cmd.on)
            is MayaDeviceCommand.Media -> controller.mediaControl(cmd.action)
            is MayaDeviceCommand.Volume -> controller.adjustVolume(cmd.increase)
            is MayaDeviceCommand.Mute -> controller.setMute(cmd.mute)
            is MayaDeviceCommand.Torch -> controller.setFlashlight(cmd.on)
            is MayaDeviceCommand.Nav -> {
                val ok = when (cmd.action) {
                    "back" -> MayaAccessibilityBridge.performBack()
                    "home" -> MayaAccessibilityBridge.performHome()
                    "recents" -> MayaAccessibilityBridge.performRecents()
                    "notifications" -> MayaAccessibilityBridge.openNotifications()
                    "quick_settings" -> MayaAccessibilityBridge.openQuickSettings()
                    "screenshot" -> MayaAccessibilityBridge.takeScreenshot()
                    "lock" -> MayaAccessibilityBridge.lockScreen()
                    else -> false
                }
                if (ok) DeviceActionResult(true, "Done!")
                else DeviceActionResult(false, "Is action ke liye Control Hub mein Maya Accessibility Service enable karo.")
            }
            is MayaDeviceCommand.Scroll -> {
                if (MayaAccessibilityBridge.scroll(cmd.forward)) {
                    DeviceActionResult(true, if (cmd.forward) "Neeche scroll kar diya." else "Upar scroll kar diya.")
                } else {
                    DeviceActionResult(false, "Scroll karne ke liye Accessibility Service enable karo.")
                }
            }
            is MayaDeviceCommand.ClickText -> {
                if (MayaAccessibilityBridge.clickNodeByText(cmd.text)) {
                    DeviceActionResult(true, "\"${cmd.text}\" par click kar diya.")
                } else {
                    DeviceActionResult(false, "\"${cmd.text}\" screen par nahi mila (Accessibility enabled honi chahiye).")
                }
            }
            is MayaDeviceCommand.TypeText -> {
                if (MayaAccessibilityBridge.typeIntoFocusedField(cmd.text)) {
                    DeviceActionResult(true, "Text type kar diya.")
                } else {
                    DeviceActionResult(false, "Text type karne ke liye input field select aur Accessibility enable karo.")
                }
            }
            is MayaDeviceCommand.OpenPanel -> controller.openSystemPanel(cmd.panel)
            is MayaDeviceCommand.NetworkToggle -> {
                val res = controller.toggleInternet(cmd.enable, cmd.wifiOnly)
                if (res.success && MayaAccessibilityBridge.isConnected.value) {
                    backgroundScope.launch {
                        MayaAccessibilityBridge.automateInternetToggle(cmd.enable, cmd.wifiOnly)
                    }
                }
                res
            }
            is MayaDeviceCommand.WakeWordMode -> {
                backgroundScope.launch {
                    prefs.updateWakeWordEnabled(cmd.enable)
                    if (cmd.enable) {
                        prefs.updateBackgroundControl(true)
                        MayaBackgroundService.start(ctx)
                    }
                }
                DeviceActionResult(
                    true,
                    if (cmd.enable) "24/7 'Maya' wake-word ON kar diya hai! Screen off ho ya background mein, 'Maya' bologe toh sun loongi."
                    else "'Maya' wake-word OFF kar diya hai."
                )
            }
            is MayaDeviceCommand.WakeAndUnlockPhone -> {
                controller.wakeScreenUp(15_000L)
                val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                val isKeyguardLocked = km.isKeyguardLocked
                val savedGesture = settings.savedUnlockGestureJson
                val savedPin = settings.savedUnlockPin

                if (!isKeyguardLocked) {
                    runCatching {
                        val homeIntent = Intent(Intent.ACTION_MAIN)
                            .addCategory(Intent.CATEGORY_HOME)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        ctx.startActivity(homeIntent)
                    }
                    DeviceActionResult(true, "Phone screen wake karke home par laa di hoon!")
                } else if (MayaAccessibilityBridge.isConnected.value) {
                    backgroundScope.launch {
                        val unlocked = MayaAccessibilityBridge.performUnlockGestureOrSwipe(savedGesture, savedPin)
                        if (unlocked) {
                            MayaControlRuntimeState.recordEvent("Phone unlocked!")
                            if (settings.ttsEnabled) {
                                getVoice(ctx).speak("Lo, phone unlock kar diya! Bolo ab kya kaam hai?")
                            }
                        } else {
                            MayaControlRuntimeState.recordEvent("Unlock pattern/PIN match nahi hua")
                            if (settings.ttsEnabled) {
                                getVoice(ctx).speak("Lockscreen khul nahi paaya — ek baar apna pattern ya PIN Control Hub mein dobara save kar lo.")
                            }
                        }
                    }
                    if (savedGesture.isNotBlank() || savedPin.isNotBlank()) {
                        DeviceActionResult(
                            true,
                            "Screen wake karke aapka saved lock khol rahi hoon!"
                        )
                    } else {
                        DeviceActionResult(
                            true,
                            "Screen wake karke swipe kar rahi hoon! Pattern/PIN lock ke liye Control Hub mein save kar lo."
                        )
                    }
                } else {
                    DeviceActionResult(
                        true,
                        "Screen wake kar di hai! Auto pattern/PIN unlock ke liye Control Hub mein Maya Accessibility ON karo."
                    )
                }
            }
            is MayaDeviceCommand.WebSearch -> controller.webSearch(cmd.query)
            is MayaDeviceCommand.BackgroundMode -> {
                backgroundScope.launch { prefs.updateBackgroundControl(cmd.enable) }
                if (cmd.enable) {
                    MayaBackgroundService.start(ctx)
                    DeviceActionResult(true, "Maya ab 24/7 background mein chalti rahegi!")
                } else {
                    MayaBackgroundService.stop(ctx)
                    DeviceActionResult(true, "Background mode band kar diya hai.")
                }
            }
            is MayaDeviceCommand.AutoAnswerMode -> {
                MayaControlRuntimeState.setAutoAnswerCalls(cmd.enable)
                backgroundScope.launch {
                    prefs.updateBusyAutoAnswer(cmd.enable)
                    if (cmd.enable) {
                        prefs.updateBackgroundControl(true)
                    }
                }
                if (cmd.enable && !MayaControlRuntimeState.isBackgroundActive.value) {
                    MayaBackgroundService.start(ctx)
                }
                DeviceActionResult(
                    true,
                    if (cmd.enable) "Busy Mode ON! Ab normal ya WhatsApp koi bhi call aaye, main khud utha loongi."
                    else "Busy Mode / Auto call receive OFF kar diya hai."
                )
            }
            is MayaDeviceCommand.WhatsAppSend -> {
                val res = controller.sendWhatsAppMessage(cmd.target, cmd.message)
                if (res.success) {
                    if (MayaAccessibilityBridge.isConnected.value) {
                        backgroundScope.launch {
                            MayaAccessibilityBridge.automateWhatsAppSend(cmd.target, cmd.message)
                        }
                        DeviceActionResult(true, "WhatsApp par ${cmd.target} ko message bhej rahi hoon!")
                    } else {
                        DeviceActionResult(true, "WhatsApp khol diya hai! Khud send karne ke liye Control Hub mein Maya Accessibility ON kar do.")
                    }
                } else {
                    res
                }
            }
            is MayaDeviceCommand.TimerSeconds -> controller.setTimer(cmd.seconds)
            is MayaDeviceCommand.AlarmTime -> {
                val res = controller.setAlarm(cmd.hour, cmd.minute)
                if (res.success && MayaAccessibilityBridge.isConnected.value) {
                    backgroundScope.launch {
                        MayaAccessibilityBridge.automateClockAlarmConfirm()
                    }
                }
                res
            }
            is MayaDeviceCommand.OpenAlarms -> controller.showAlarms()
            is MayaDeviceCommand.AppSearchAndAct -> {
                val res = controller.launchAppForSearch(cmd.appName, cmd.query)
                if (res.success && MayaAccessibilityBridge.isConnected.value &&
                    !cmd.appName.equals("youtube", true) && !cmd.appName.equals("yt", true) &&
                    !cmd.appName.equals("chrome", true) && !cmd.appName.equals("google", true)
                ) {
                    backgroundScope.launch {
                        MayaAccessibilityBridge.automateInAppSearch(
                            targetPackageHint = res.targetPackage,
                            query = cmd.query,
                            autoTapFirstResult = true,
                        )
                    }
                }
                res
            }
            is MayaDeviceCommand.SwipeGesture -> {
                if (MayaAccessibilityBridge.performSwipe(cmd.direction)) {
                    DeviceActionResult(true, "${cmd.direction.replaceFirstChar { it.uppercase() }} swipe kar diya.")
                } else {
                    DeviceActionResult(false, "Swipe karne ke liye Control Hub mein Maya Accessibility ON karo.")
                }
            }
            is MayaDeviceCommand.DoubleTapScreen -> {
                if (MayaAccessibilityBridge.doubleTapCenter()) {
                    DeviceActionResult(true, "Double tap kar diya!")
                } else {
                    DeviceActionResult(false, "Double tap karne ke liye Control Hub mein Maya Accessibility ON karo.")
                }
            }
            is MayaDeviceCommand.ReadScreen -> {
                val summary = MayaAccessibilityBridge.readVisibleScreenSummary()
                if (!summary.isNullOrBlank()) {
                    DeviceActionResult(true, "Screen par ye likha hai: $summary")
                } else {
                    DeviceActionResult(false, "Screen padhne ke liye Control Hub mein Maya Accessibility ON karo.")
                }
            }
            is MayaDeviceCommand.GrantControlPermissions -> {
                val allPerms = buildAllControlPermissions()
                val missing = allPerms.filter {
                    ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED
                }
                backgroundScope.launch { prefs.updateBackgroundControl(true) }
                runCatching { MayaBackgroundService.start(ctx) }
                if (missing.isNotEmpty() && onRequestPermissions != null) {
                    onRequestPermissions(missing.toTypedArray())
                    DeviceActionResult(true, "Saari permissions mang rahi hoon — dialog mein Allow dabao! Background mode bhi start kar diya hai.")
                } else if (missing.isNotEmpty()) {
                    DeviceActionResult(
                        false,
                        "Kuch permissions baaki hain — Maya app kholkar Control Hub mein Allow dabao.",
                        needsPermission = missing.first()
                    )
                } else if (!MayaAccessibilityBridge.isConnected.value) {
                    runCatching {
                        ctx.startActivity(
                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                    DeviceActionResult(true, "Saari permissions mil chuki hain aur background service ON hai! Ab Accessibility Settings mein Maya ko ON kar do.")
                } else {
                    DeviceActionResult(true, "Saari permissions, Background mode aur Full Accessibility Control sab ON hain!")
                }
            }
            is MayaDeviceCommand.OpenAccessibilitySettings -> {
                runCatching {
                    ctx.startActivity(
                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                DeviceActionResult(true, "Accessibility Settings khol rahi hoon — Maya ko enable kar do!")
            }
            is MayaDeviceCommand.OpenControlHub -> {
                if (onOpenRoute != null) {
                    onOpenRoute(MayaRoutes.ACCESSIBILITY)
                } else {
                    runCatching {
                        ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let {
                            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            ctx.startActivity(it)
                        }
                    }
                }
                DeviceActionResult(true, "Control Hub khol rahi hoon!")
            }
            is MayaDeviceCommand.ActivateSos -> {
                val gpsLink = controller.getLastKnownLocationLink()
                val sosText = buildString {
                    append("🚨 SOS EMERGENCY 🚨\n")
                    append(settings.sosMessage.ifBlank { "Mujhe turant help chahiye! Please reach immediately." })
                    if (!gpsLink.isNullOrBlank()) {
                        append("\n📍 Location: $gpsLink")
                    }
                    append("\n- Sent automatically by Maya")
                }
                val target = settings.sosContactPhone.ifBlank { settings.sosContactName }
                if (target.isBlank()) {
                    onOpenRoute?.invoke(MayaRoutes.SETTINGS_SOS)
                    DeviceActionResult(false, "Ghabrao mat, pehle Emergency SOS contact save karo — SOS screen khol rahi hoon!")
                } else {
                    controller.sendWhatsAppMessage(target, sosText)
                    if (MayaAccessibilityBridge.isConnected.value) {
                        backgroundScope.launch {
                            MayaAccessibilityBridge.automateWhatsAppSend(settings.sosContactName.ifBlank { target }, sosText)
                            delay(3500L)
                            controller.makePhoneCall(target)
                        }
                    } else {
                        backgroundScope.launch {
                            delay(2500L)
                            controller.makePhoneCall(target)
                        }
                    }
                    DeviceActionResult(true, "Ghabrao mat! SOS activate kar diya hai — $target ko message aur call laga rahi hoon!")
                }
            }
            is MayaDeviceCommand.ExecuteScreenActions -> {
                if (MayaAccessibilityBridge.isConnected.value) {
                    backgroundScope.launch {
                        MayaAccessibilityBridge.executeActionSequence(ctx, cmd.actions)
                    }
                    DeviceActionResult(true, "Accha baba, abhi screen par sab kar deti hoon!")
                } else {
                    // Still execute the first open_app step if present so the user sees immediate action
                    cmd.actions.firstOrNull { it.type.equals("open_app", ignoreCase = true) }?.let { openStep ->
                        if (openStep.target.isNotBlank()) controller.openAppByName(openStep.target)
                    }
                    DeviceActionResult(
                        false,
                        "App khol diya hai, par khud type aur click karne ke liye Settings mein Maya Accessibility ON kar do na!",
                    )
                }
            }
            is MayaDeviceCommand.VoiceOnlyMode -> {
                backgroundScope.launch {
                    prefs.updateVoiceOnlyMode(cmd.enable)
                    if (cmd.enable) {
                        prefs.updateWakeWordEnabled(true)
                        prefs.updateBackgroundControl(true)
                        MayaBackgroundService.start(ctx)
                    }
                }
                DeviceActionResult(
                    true,
                    if (cmd.enable) "Voice-only mode ON kar diya! Ab bina haath lagaye lagataar baat kar sakte ho."
                    else "Voice-only mode band kar diya hai.",
                )
            }
            is MayaDeviceCommand.CreateWebApp,
            is MayaDeviceCommand.CreateCode,
            is MayaDeviceCommand.CreateDocument,
            is MayaDeviceCommand.GenerateImage -> {
                _pendingAppTaskRequests.tryEmit(cmd)
                runCatching {
                    ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let {
                        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        ctx.startActivity(it)
                    }
                }
                DeviceActionResult(true, "Arre haan! Abhi live bana rahi hoon, ek second ruko!")
            }
            is MayaDeviceCommand.RingerMode -> controller.setRingerMode(cmd.mode)
            is MayaDeviceCommand.SeeUserWithCamera,
            is MayaDeviceCommand.ToggleMayaEyes -> {
                _pendingAppTaskRequests.tryEmit(cmd)
                runCatching {
                    ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let {
                        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        ctx.startActivity(it)
                    }
                }
                DeviceActionResult(true, "Arre haan! Maya Eyes camera abhi khol rahi hoon!")
            }
        }

        if (result.needsPermission != null && onRequestPermissions != null) {
            onRequestPermissions(buildAllControlPermissions())
        }
        MayaControlRuntimeState.recordEvent(result.spokenFeedback)
        return result
    }

    /**
     * Handles wake-word detections ("Maya" / "Maya <command>") 24/7 even when the Activity is closed or screen is off.
     */
    suspend fun handleBackgroundVoiceInput(context: Context, rawText: String) {
        val ctx = context.applicationContext
        val voice = getVoice(ctx)
        val controller = getController(ctx)
        val prefs = MayaPreferencesRepository(ctx)

        try {
            val settings = prefs.settings.first()

            if (rawText == "__WAKE_PING__") {
                controller.wakeScreenUp(8_000L)
                voice.showWakeBanner("Hey Maya · Wake phrase sun li")
                voice.armFollowUpWindow(18_000L)
                MayaControlRuntimeState.recordEvent("Wake-word 'Maya' detected")
                val wakeReply = when (settings.language) {
                    "english" -> "Yes, I'm listening! Tell me?"
                    "hindi" -> "हाँ बोलो, मैं सुन रही हूँ!"
                    else -> "Haan bolo, main sun rahi hoon!"
                }
                _liveCaptionedTurns.tryEmit(
                    LiveVoiceTurn(
                        userText = "Hey Maya",
                        modelReply = wakeReply,
                        emotion = MayaEmotion.HAPPY,
                        needsFollowUp = true,
                    )
                )
                if (settings.ttsEnabled) {
                    voice.speak(wakeReply)
                }
                return
            }

            val cleaned = rawText.trim()
            if (cleaned.isBlank()) return

            controller.wakeScreenUp(8_000L)
            markUserVoiceActivity()
            MayaControlRuntimeState.recordEvent("Maya heard: $cleaned")

            val dao = MayaDatabase.getInstance(ctx).mayaDao()
            val memories = dao.getAllMemories()
            val creationTask = MayaCommandParser.detectCreationTask(cleaned)
            if (creationTask != null) {
                dao.insertMessage(ChatMessageEntity(role = "user", text = cleaned, persona = settings.persona))
                val res = executeDeviceCommand(ctx, creationTask, settings, memories = memories)
                _liveCaptionedTurns.tryEmit(
                    LiveVoiceTurn(
                        userText = cleaned,
                        modelReply = res.spokenFeedback,
                        emotion = MayaEmotion.HAPPY,
                        needsFollowUp = false,
                    )
                )
                return
            }

            val directCmd = MayaCommandParser.parseDirect(cleaned)
            if (directCmd != null) {
                val res = executeDeviceCommand(ctx, directCmd, settings, memories = memories)
                _liveCaptionedTurns.tryEmit(
                    LiveVoiceTurn(
                        userText = cleaned,
                        modelReply = res.spokenFeedback,
                        emotion = MayaEmotion.HAPPY,
                        needsFollowUp = false,
                    )
                )
                if (settings.ttsEnabled) {
                    voice.speak(res.spokenFeedback)
                }
                backgroundScope.launch(Dispatchers.IO) {
                    dao.insertMessage(ChatMessageEntity(role = "user", text = cleaned, persona = settings.persona))
                    dao.insertMessage(ChatMessageEntity(role = "model", text = res.spokenFeedback, persona = settings.persona))
                    MayaMemoryLearner.learnFromTurn(
                        userText = cleaned,
                        modelReply = res.spokenFeedback,
                        dao = dao,
                        ai = getAiRepo(),
                        prefs = prefs,
                        settings = settings,
                        networkAvailable = false,
                    )
                }
                return
            }

            val instantReply = MayaOfflineResponder.tryInstantFastReply(ctx, cleaned, settings)
            if (instantReply != null) {
                MayaControlRuntimeState.recordEvent(instantReply)
                _liveCaptionedTurns.tryEmit(
                    LiveVoiceTurn(
                        userText = cleaned,
                        modelReply = instantReply,
                        emotion = MayaEmotion.inferFromText(instantReply),
                        needsFollowUp = false,
                    )
                )
                if (settings.ttsEnabled) {
                    voice.speak(instantReply)
                }
                backgroundScope.launch(Dispatchers.IO) {
                    dao.insertMessage(ChatMessageEntity(role = "user", text = cleaned, persona = settings.persona))
                    dao.insertMessage(ChatMessageEntity(role = "model", text = instantReply, persona = settings.persona))
                }
                return
            }

            // Fast instant offline reply when Internet is OFF (zero hang, works 24/7 offline!)
            if (!MayaOfflineResponder.isNetworkAvailable(ctx)) {
                val offlineReply = MayaOfflineResponder.replyForLocalOrOffline(ctx, cleaned, settings)
                MayaControlRuntimeState.recordEvent(offlineReply)
                _liveCaptionedTurns.tryEmit(
                    LiveVoiceTurn(
                        userText = cleaned,
                        modelReply = offlineReply,
                        emotion = MayaEmotion.CARING,
                        needsFollowUp = false,
                    )
                )
                if (settings.ttsEnabled) {
                    voice.speak(offlineReply)
                }
                backgroundScope.launch(Dispatchers.IO) {
                    dao.insertMessage(ChatMessageEntity(role = "user", text = cleaned, persona = settings.persona))
                    dao.insertMessage(ChatMessageEntity(role = "model", text = offlineReply, persona = settings.persona))
                    MayaMemoryLearner.learnFromTurn(
                        userText = cleaned,
                        modelReply = offlineReply,
                        dao = dao,
                        ai = getAiRepo(),
                        prefs = prefs,
                        settings = settings,
                        networkAvailable = false,
                    )
                }
                return
            }

            runCatching {
                val history = dao.getAllMessages()
                backgroundScope.launch(Dispatchers.IO) {
                    dao.insertMessage(ChatMessageEntity(role = "user", text = cleaned, persona = settings.persona))
                }
                val contextTag = getContextAwareness(ctx).formatSystemContextTag()
                val screenSummary = if (MayaAccessibilityBridge.isConnected.value) {
                    MayaAccessibilityBridge.readVisibleScreenSummary().orEmpty().take(700)
                } else {
                    ""
                }
                val rawReply = getAiRepo().streamChatTurn(
                    userText = cleaned,
                    attachedBitmap = null,
                    history = history,
                    settings = settings,
                    memories = memories,
                    homeCompanionMode = true,
                    systemContextTag = contextTag,
                    liveScreenSummary = screenSummary,
                    onChunk = {},
                )
                val parsed = MayaCommandParser.extractAiActionTag(rawReply)
                if (parsed.command != null) {
                    executeDeviceCommand(ctx, parsed.command, settings, memories = memories)
                }
                val reply = parsed.cleanReply
                if (parsed.needsFollowUp) {
                    voice.armFollowUpWindow(22_000L)
                }
                if (reply.isNotBlank()) {
                    MayaControlRuntimeState.recordEvent(reply)
                    _liveCaptionedTurns.tryEmit(
                        LiveVoiceTurn(
                            userText = cleaned,
                            modelReply = reply,
                            emotion = parsed.emotion,
                            needsFollowUp = parsed.needsFollowUp,
                        )
                    )
                    if (settings.ttsEnabled) {
                        voice.speak(reply)
                    }
                    backgroundScope.launch(Dispatchers.IO) {
                        dao.insertMessage(ChatMessageEntity(role = "model", text = reply, persona = settings.persona))
                        MayaMemoryLearner.learnFromTurn(
                            userText = cleaned,
                            modelReply = reply,
                            dao = dao,
                            ai = getAiRepo(),
                            prefs = prefs,
                            settings = settings,
                            networkAvailable = true,
                        )
                    }
                }
            }.onFailure { e ->
                Log.e(TAG, "Background voice AI handling failed", e)
                val fallbackReply = MayaOfflineResponder.replyForLocalOrOffline(
                    context = ctx,
                    rawText = cleaned,
                    settings = settings,
                    appCheckError = MayaOfflineResponder.isAppCheckTokenError(e),
                )
                dao.insertMessage(ChatMessageEntity(role = "model", text = fallbackReply, persona = settings.persona))
                MayaControlRuntimeState.recordEvent(fallbackReply)
                _liveCaptionedTurns.tryEmit(
                    LiveVoiceTurn(
                        userText = cleaned,
                        modelReply = fallbackReply,
                        emotion = MayaEmotion.CARING,
                        needsFollowUp = false,
                    )
                )
                if (settings.ttsEnabled) {
                    voice.speak(fallbackReply)
                }
            }
        } finally {
            voice.ensureWakeLoopAliveIfIdle(200L)
        }
    }

    /**
     * Processes a voice utterance captured directly via Foreground-Service AudioRecord VAD
     * when Android blocks background SpeechRecognizer.
     */
    suspend fun handleBackgroundAudioClip(
        context: Context,
        wavBytes: ByteArray,
        inFollowUpWindow: Boolean,
    ): Boolean {
        val ctx = context.applicationContext
        val voice = getVoice(ctx)
        val controller = getController(ctx)
        val prefs = MayaPreferencesRepository(ctx)
        var detectedWake = false

        try {
            if (!MayaOfflineResponder.isNetworkAvailable(ctx)) {
                return false
            }
            val settings = prefs.settings.first()
            val dao = MayaDatabase.getInstance(ctx).mayaDao()
            val memories = dao.getAllMemories()
            val history = dao.getAllMessages()
            val screenSummary = if (MayaAccessibilityBridge.isConnected.value) {
                MayaAccessibilityBridge.readVisibleScreenSummary().orEmpty().take(700)
            } else {
                ""
            }

            val contextTag = getContextAwareness(ctx).formatSystemContextTag()
            val rawReply = getAiRepo().detectWakeAndReplyFromAudio(
                wavBytes = wavBytes,
                settings = settings,
                memories = memories,
                history = history,
                inFollowUpWindow = inFollowUpWindow,
                systemContextTag = contextTag,
                liveScreenSummary = screenSummary,
            ) ?: return false

            detectedWake = true
            markUserVoiceActivity()
            controller.wakeScreenUp(8_000L)
            voice.showWakeBanner(
                if (inFollowUpWindow) "Maya sun rahi hai…" else "Hey Maya · Wake phrase sun li"
            )
            val parsed = MayaCommandParser.extractAiActionTag(rawReply)
            val effectiveCommand = parsed.command ?: parsed.heardTranscript
                .takeIf { it.isNotBlank() }
                ?.let { MayaCommandParser.parseDirect(it) }
            if (effectiveCommand != null) {
                executeDeviceCommand(ctx, effectiveCommand, settings, memories = memories)
            }
            if (parsed.needsFollowUp) {
                voice.armFollowUpWindow(22_000L)
            }
            val reply = parsed.cleanReply.ifBlank {
                if (effectiveCommand != null) "Ho gaya, abhi kar diya!" else ""
            }
            val heardUserText = parsed.heardTranscript.ifBlank { "(Voice command)" }
            if (reply.isNotBlank()) {
                MayaControlRuntimeState.recordEvent("Maya (BG): $reply")
                _liveCaptionedTurns.tryEmit(
                    LiveVoiceTurn(
                        userText = heardUserText,
                        modelReply = reply,
                        emotion = parsed.emotion,
                        needsFollowUp = parsed.needsFollowUp,
                    )
                )
                if (settings.ttsEnabled) {
                    voice.speak(reply)
                }
                backgroundScope.launch(Dispatchers.IO) {
                    if (parsed.heardTranscript.isNotBlank()) {
                        dao.insertMessage(ChatMessageEntity(role = "user", text = parsed.heardTranscript, persona = settings.persona))
                    }
                    dao.insertMessage(ChatMessageEntity(role = "model", text = reply, persona = settings.persona))
                    if (parsed.heardTranscript.isNotBlank()) {
                        MayaMemoryLearner.learnFromTurn(
                            userText = parsed.heardTranscript,
                            modelReply = reply,
                            dao = dao,
                            ai = getAiRepo(),
                            prefs = prefs,
                            settings = settings,
                            networkAvailable = true,
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Background audio clip processing failed", e)
        } finally {
            if (!detectedWake) {
                voice.ensureWakeLoopAliveIfIdle(180L)
            }
        }
        return detectedWake
    }

    /**
     * Proactively speaks up in the background like a human girlfriend / close companion
     * whenever the user opens Camera, WhatsApp, Instagram, Maps, unlocks phone, or stays quiet for a while,
     * and opens a 16-second follow-up listening window for their reply.
     */
    suspend fun handleProactiveCompanionEvent(
        context: Context,
        triggerType: String,
        packageName: String = "",
        userJustMoved: String = "",
    ) {
        val ctx = context.applicationContext
        val voice = getVoice(ctx)
        val prefs = MayaPreferencesRepository(ctx)

        val isMotionTrigger = triggerType == "PHONE_PICKED_UP" ||
            triggerType == "WALKING_STARTED" ||
            triggerType == "MOVEMENT_CHANGED" ||
            triggerType == "HIGH_SPEED_RIDE" ||
            triggerType == "PHONE_SHAKEN" ||
            triggerType == "TAKEN_OUT_OF_POCKET" ||
            triggerType == "DARK_ROOM_LATE" ||
            triggerType == "CHARGER_CONNECTED"

        if (!isMotionTrigger && !MayaControlRuntimeState.keepAliveInBackground.value) return
        if (MayaControlRuntimeState.isCallRinging.value) return
        if (voice.isCurrentlySpeakingOrListening) return

        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val audioMode = audioManager?.mode ?: AudioManager.MODE_NORMAL
        if (audioMode == AudioManager.MODE_IN_CALL ||
            audioMode == AudioManager.MODE_IN_COMMUNICATION ||
            audioMode == AudioManager.MODE_RINGTONE
        ) {
            return
        }

        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val allowWhenLockedOrOff = triggerType == "PHONE_LOCK_WAKE" ||
            triggerType == "PERIODIC_CHECKIN" ||
            isMotionTrigger
        if (!allowWhenLockedOrOff && pm != null && !pm.isInteractive) return

        if ((triggerType == "APP_OPENED" || triggerType == "PERIODIC_CHECKIN") && voice.isInForeground) {
            return
        }

        val settings = runCatching { prefs.settings.first() }.getOrNull() ?: return
        if (!settings.ttsEnabled) return
        if (!isMotionTrigger && (!settings.proactiveCompanionCheckIn || !settings.autoSpeakReplies)) {
            return
        }

        val now = System.currentTimeMillis()
        val minGlobalGapMs = when (triggerType) {
            "PERIODIC_CHECKIN" -> 210_000L
            "PHONE_UNLOCKED" -> 90_000L
            "PHONE_LOCK_WAKE" -> 75_000L
            "HIGH_SPEED_RIDE" -> 45_000L
            "PHONE_SHAKEN" -> 30_000L
            "CHARGER_CONNECTED" -> 60_000L
            "PHONE_PICKED_UP", "WALKING_STARTED", "MOVEMENT_CHANGED",
            "TAKEN_OUT_OF_POCKET", "DARK_ROOM_LATE" -> 120_000L
            else -> 28_000L
        }
        if (lastProactiveGlobalMs != 0L && now - lastProactiveGlobalMs < minGlobalGapMs) return
        if (!isMotionTrigger && lastVoiceInteractionMs != 0L && now - lastVoiceInteractionMs < 15_000L) return

        val normalizedPkg = packageName.trim().lowercase()
        if (triggerType == "APP_OPENED" && normalizedPkg.isNotBlank()) {
            val prevAppAt = lastProactivePerAppMs[normalizedPkg] ?: 0L
            if (now - prevAppAt < 110_000L) return
        }

        val appLabel = resolveFriendlyAppLabel(ctx, packageName)
        val hourOfDay = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val dao = MayaDatabase.getInstance(ctx).mayaDao()
        val memories = runCatching { dao.getAllMemories() }.getOrDefault(emptyList())
        val systemContextTag = getContextAwareness(ctx).formatSystemContextTag(
            userJustMovedOverride = userJustMoved.ifBlank { null },
        )

        val rawLine = if (MayaOfflineResponder.isNetworkAvailable(ctx)) {
            runCatching {
                getAiRepo().generateProactiveCompanionReaction(
                    triggerType = triggerType,
                    appLabel = appLabel,
                    packageName = packageName,
                    hourOfDay = hourOfDay,
                    lastReaction = lastProactiveLine,
                    settings = settings,
                    memories = memories,
                    systemContextTag = systemContextTag,
                )
            }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: MayaOfflineResponder.proactiveCompanionFallback(
                    triggerType = triggerType,
                    appLabel = appLabel,
                    packageName = packageName,
                    hourOfDay = hourOfDay,
                    settings = settings,
                    lastReaction = lastProactiveLine,
                )
        } else {
            MayaOfflineResponder.proactiveCompanionFallback(
                triggerType = triggerType,
                appLabel = appLabel,
                packageName = packageName,
                hourOfDay = hourOfDay,
                settings = settings,
                lastReaction = lastProactiveLine,
            )
        }

        val line = MayaCommandParser.stripJsonAndCommandBlocks(rawLine).trim()
        if (line.isBlank()) return
        if (voice.isCurrentlySpeakingOrListening) return

        lastProactiveGlobalMs = System.currentTimeMillis()
        lastProactiveLine = line
        if (isMotionTrigger) {
            getContextAwareness(ctx).markProactiveMotionDelivered()
        }
        if (normalizedPkg.isNotBlank()) {
            lastProactivePerAppMs[normalizedPkg] = lastProactiveGlobalMs
        }

        getController(ctx).wakeScreenUp(10_000L)
        MayaControlRuntimeState.recordEvent("Maya: $line")
        _proactiveReplies.tryEmit(line)
        backgroundScope.launch(Dispatchers.IO) {
            runCatching {
                dao.insertMessage(ChatMessageEntity(role = "model", text = line, persona = settings.persona))
            }
        }
        voice.armFollowUpWindow(16_000L)
        // Force immediate out-loud spoken reply without waiting for user to press mic button
        voice.speak(line)
    }

    private fun resolveFriendlyAppLabel(context: Context, packageName: String): String {
        if (packageName.isBlank()) return ""
        val lower = packageName.lowercase()
        when {
            lower.contains("camera") || lower.contains("opencamera") || lower.contains("gcam") -> return "Camera"
            lower.contains("whatsapp") -> return "WhatsApp"
            lower.contains("instagram") -> return "Instagram"
            lower.contains("youtube") -> return "YouTube"
            lower.contains("maps") -> return "Google Maps"
            lower.contains("snapchat") -> return "Snapchat"
            lower.contains("gallery") || lower.contains("photos") -> return "Gallery"
            lower.contains("chrome") -> return "Chrome"
            lower.contains("spotify") -> return "Spotify"
        }
        return runCatching {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString().trim()
        }.getOrDefault(packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() })
    }
}
