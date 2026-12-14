package com.example.control

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.prefs.MayaPreferencesRepository
import com.example.data.prefs.MayaUserSettings
import com.example.security.ensureAppCheckForBackgroundService
import com.google.android.gms.location.ActivityRecognition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "MayaBackgroundService"
private const val CHANNEL_ID = "maya_background_control"
private const val NOTIF_ID = 5271

object MayaControlRuntimeState {
    private val _isBackgroundActive = MutableStateFlow(false)
    val isBackgroundActive: StateFlow<Boolean> = _isBackgroundActive.asStateFlow()

    private val _keepAliveInBackground = MutableStateFlow(false)
    val keepAliveInBackground: StateFlow<Boolean> = _keepAliveInBackground.asStateFlow()

    private val _autoAnswerCalls = MutableStateFlow(false)
    val autoAnswerCalls: StateFlow<Boolean> = _autoAnswerCalls.asStateFlow()

    private val _wakeWordEnabled = MutableStateFlow(false)
    val wakeWordEnabled: StateFlow<Boolean> = _wakeWordEnabled.asStateFlow()

    private val _proactiveCompanionEnabled = MutableStateFlow(false)
    val proactiveCompanionEnabled: StateFlow<Boolean> = _proactiveCompanionEnabled.asStateFlow()

    private val _isCallRinging = MutableStateFlow(false)
    val isCallRinging: StateFlow<Boolean> = _isCallRinging.asStateFlow()

    private val _lastControlEvent = MutableStateFlow("Ready")
    val lastControlEvent: StateFlow<String> = _lastControlEvent.asStateFlow()

    internal fun setBackgroundActive(active: Boolean) {
        _isBackgroundActive.value = active
    }

    internal fun setKeepAlive(enabled: Boolean) {
        _keepAliveInBackground.value = enabled
    }

    internal fun setWakeWordEnabled(enabled: Boolean) {
        _wakeWordEnabled.value = enabled
    }

    internal fun setProactiveCompanionEnabled(enabled: Boolean) {
        _proactiveCompanionEnabled.value = enabled
    }

    fun setAutoAnswerCalls(enabled: Boolean) {
        _autoAnswerCalls.value = enabled
        _lastControlEvent.value = if (enabled) {
            "Auto-answer calls ON"
        } else {
            "Auto-answer calls OFF"
        }
    }

    internal fun setCallRinging(ringing: Boolean) {
        _isCallRinging.value = ringing
    }

    fun recordEvent(text: String) {
        _lastControlEvent.value = text
    }
}

class MayaBackgroundService : Service() {

    private lateinit var controller: MayaDeviceController
    private lateinit var prefs: MayaPreferencesRepository
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var settingsJob: Job? = null
    private var wakeWatchdogJob: Job? = null
    private var appSwitchObserverJob: Job? = null
    private var pendingAppReactionJob: Job? = null
    private var periodicCheckInJob: Job? = null
    private var latestSettings: MayaUserSettings? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var promotedWithMic = false
    private var unlockReceiverRegistered = false

    private val screenUnlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_USER_PRESENT -> {
                    serviceScope.launch {
                        delay(1_100L)
                        MayaRuntime.handleProactiveCompanionEvent(
                            context = this@MayaBackgroundService,
                            triggerType = "PHONE_UNLOCKED",
                        )
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                    if (km?.isKeyguardLocked == true) {
                        serviceScope.launch {
                            delay(900L)
                            MayaRuntime.handleProactiveCompanionEvent(
                                context = this@MayaBackgroundService,
                                triggerType = "PHONE_LOCK_WAKE",
                            )
                        }
                    }
                }
                Intent.ACTION_POWER_CONNECTED -> {
                    MayaRuntime.getContextAwareness(this@MayaBackgroundService)
                        .onPowerOrPeripheralChanged("charger_plugged", triggerType = "CHARGER_CONNECTED")
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    MayaRuntime.getContextAwareness(this@MayaBackgroundService)
                        .onPowerOrPeripheralChanged("charger_unplugged")
                }
                Intent.ACTION_HEADSET_PLUG -> {
                    val plugged = intent.getIntExtra("state", 0) == 1
                    MayaRuntime.getContextAwareness(this@MayaBackgroundService)
                        .onPowerOrPeripheralChanged(if (plugged) "earphones_connected" else "earphones_removed")
                }
            }
        }
    }

    private var telephonyManager: TelephonyManager? = null
    private var telephonyCallback: Any? = null

    @Suppress("DEPRECATION")
    private var legacyPhoneListener: PhoneStateListener? = null

    private var sensorManager: SensorManager? = null
    private var fullSensorsRegistered = false
    private var activityPollRegistered = false

    private val motionSensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            MayaRuntime.getContextAwareness(this@MayaBackgroundService).onHardwareSensorEvent(event)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    override fun onCreate() {
        super.onCreate()
        ensureAppCheckForBackgroundService(this)
        controller = MayaRuntime.getController(this)
        prefs = MayaPreferencesRepository(this)
        // Warm up singleton voice engine inside service process so speech stays alive when UI closes
        MayaRuntime.getVoice(this)
        createChannel()
        registerCallStateObserver()
        observePreferencesFor24x7Voice()
        startWakeWatchdog()
        startProactiveCompanionObservers()
        startRealtimeMotionAndActivitySensors()
    }

    @SuppressLint("MissingPermission")
    private fun startRealtimeMotionAndActivitySensors() {
        val awareness = MayaRuntime.getContextAwareness(this)
        // Stop duplicate internal sensors inside manager so MayaBackgroundService owns them cleanly
        awareness.stopInternalSensors()
        awareness.start(registerInternalSensors = false)

        if (!fullSensorsRegistered) {
            val sm = sensorManager ?: (getSystemService(Context.SENSOR_SERVICE) as? SensorManager).also {
                sensorManager = it
            }
            val registered = awareness.registerAllHardwareSensors(sm, motionSensorListener)
            if (registered.isNotEmpty()) {
                fullSensorsRegistered = true
                Log.d(TAG, "MayaBackgroundService smart sensors active: ${registered.joinToString()}")
            }
        }

        val hasActivityPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACTIVITY_RECOGNITION,
            ) == PackageManager.PERMISSION_GRANTED
        if (hasActivityPerm && !activityPollRegistered) {
            runCatching {
                val pendingIntent = awareness.buildActivityPendingIntent(ACTION_ACTIVITY_POLL, 6102)
                val intervalMs = if (isBatterySaverActive()) 45_000L else 20_000L
                ActivityRecognition.getClient(this).requestActivityUpdates(intervalMs, pendingIntent)
                    .addOnSuccessListener {
                        activityPollRegistered = true
                        Log.d(TAG, "ActivityRecognition updates registered (${intervalMs}ms) in MayaBackgroundService")
                    }
                    .addOnFailureListener { e ->
                        Log.w(TAG, "ActivityRecognition registration failed", e)
                    }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopRealtimeMotionAndActivitySensors() {
        if (fullSensorsRegistered) {
            runCatching { sensorManager?.unregisterListener(motionSensorListener) }
            fullSensorsRegistered = false
        }
        if (activityPollRegistered) {
            runCatching {
                val pi = MayaRuntime.getContextAwareness(this).buildActivityPendingIntent(ACTION_ACTIVITY_POLL, 6102)
                ActivityRecognition.getClient(this).removeActivityUpdates(pi)
            }
            activityPollRegistered = false
        }
    }

    private fun observePreferencesFor24x7Voice() {
        settingsJob?.cancel()
        settingsJob = serviceScope.launch {
            prefs.settings.collect { s ->
                latestSettings = s
                syncWakeWordFromSettings(s)
            }
        }
    }

    private fun syncWakeWordFromSettings(s: MayaUserSettings) {
        val voice = MayaRuntime.getVoice(this@MayaBackgroundService)
        voice.updateTtsConfig(
            languageKey = s.language,
            voicePreset = s.voicePreset,
            quotaSaverEnabled = s.quotaSaverEnabled,
            useCustomCsmVoice = s.useCustomCsmVoice,
            customCsmServerUrl = s.customCsmServerUrl,
        )
        MayaControlRuntimeState.setWakeWordEnabled(s.wakeWordEnabled)
        MayaControlRuntimeState.setProactiveCompanionEnabled(s.proactiveCompanionCheckIn)
        if (MayaControlRuntimeState.autoAnswerCalls.value != s.busyAutoAnswerCalls) {
            MayaControlRuntimeState.setAutoAnswerCalls(s.busyAutoAnswerCalls)
        }

        val hasMic = ContextCompat.checkSelfPermission(
            this@MayaBackgroundService,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val shouldRunWake = s.wakeWordEnabled && hasMic && MayaControlRuntimeState.keepAliveInBackground.value
        if (shouldRunWake && !promotedWithMic) {
            startAsForeground()
        } else if (!shouldRunWake && promotedWithMic) {
            startAsForeground()
        }

        if (shouldRunWake) {
            acquireCpuWakeLock()
        } else {
            releaseCpuWakeLock()
        }

        voice.setWakeWordLoop(
            enabled = shouldRunWake,
            languageKey = s.language,
            onWakeAudioClip = { wavBytes, inFollowUp ->
                MayaRuntime.handleBackgroundAudioClip(this@MayaBackgroundService, wavBytes, inFollowUp)
            },
            onWakeCommand = { transcript ->
                MayaRuntime.backgroundScope.launch {
                    MayaRuntime.handleBackgroundVoiceInput(this@MayaBackgroundService, transcript)
                }
            },
        )
        refreshNotification()
    }

    private fun isBatterySaverActive(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val systemSaver = pm?.isPowerSaveMode == true
        val explicitSaver = latestSettings?.batterySaverMode == true
        return systemSaver || explicitSaver
    }

    private fun startWakeWatchdog() {
        wakeWatchdogJob?.cancel()
        wakeWatchdogJob = serviceScope.launch {
            while (isActive) {
                val isSaver = isBatterySaverActive()
                delay(if (isSaver) 120_000L else 30_000L)
                val s = latestSettings ?: continue
                if (!s.wakeWordEnabled || !MayaControlRuntimeState.keepAliveInBackground.value) continue
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                if (isSaver && pm?.isInteractive == false) continue
                val hasMic = ContextCompat.checkSelfPermission(
                    this@MayaBackgroundService,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (hasMic) {
                    if (!promotedWithMic) {
                        startAsForeground()
                    }
                    MayaRuntime.getVoice(this@MayaBackgroundService).ensureWakeLoopAliveIfIdle(300L)
                }
            }
        }
    }

    private fun startProactiveCompanionObservers() {
        if (!unlockReceiverRegistered) {
            runCatching {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_USER_PRESENT)
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_POWER_CONNECTED)
                    addAction(Intent.ACTION_POWER_DISCONNECTED)
                    addAction(Intent.ACTION_HEADSET_PLUG)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(screenUnlockReceiver, filter, RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    registerReceiver(screenUnlockReceiver, filter)
                }
                unlockReceiverRegistered = true
            }
        }

        appSwitchObserverJob?.cancel()
        appSwitchObserverJob = serviceScope.launch {
            MayaAccessibilityBridge.foregroundAppSwitches.collect { pkg ->
                pendingAppReactionJob?.cancel()
                pendingAppReactionJob = serviceScope.launch {
                    delay(850L)
                    MayaRuntime.handleProactiveCompanionEvent(
                        context = this@MayaBackgroundService,
                        triggerType = "APP_OPENED",
                        packageName = pkg,
                    )
                }
            }
        }

        periodicCheckInJob?.cancel()
        periodicCheckInJob = serviceScope.launch {
            delay(180_000L)
            while (isActive) {
                val isSaver = isBatterySaverActive()
                delay(if (isSaver) 300_000L else 90_000L)
                if (isSaver) continue // Skip periodic check-ins during battery saver mode
                val lastAt = MayaRuntime.getLastActivityMs()
                if (System.currentTimeMillis() - lastAt >= 240_000L) {
                    MayaRuntime.handleProactiveCompanionEvent(
                        context = this@MayaBackgroundService,
                        triggerType = "PERIODIC_CHECKIN",
                    )
                }
            }
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireCpuWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (isBatterySaverActive() && !pm.isInteractive) {
                releaseCpuWakeLock()
                return
            }
            if (wakeLock == null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "maya:bg_wake_lock").apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire()
            }
        }.onFailure {
            Log.w(TAG, "Unable to acquire partial wake lock", it)
        }
    }

    private fun releaseCpuWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                MayaControlRuntimeState.setKeepAlive(false)
                MayaControlRuntimeState.setBackgroundActive(false)
                MayaRuntime.getVoice(this).setWakeWordLoop(false) {}
                releaseCpuWakeLock()
                MayaControlRuntimeState.recordEvent("Background mode stopped")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_WAKE_WORD -> {
                val next = !MayaControlRuntimeState.wakeWordEnabled.value
                MayaControlRuntimeState.setWakeWordEnabled(next)
                serviceScope.launch {
                    prefs.updateWakeWordEnabled(next)
                }
                MayaControlRuntimeState.recordEvent(
                    if (next) "'Maya' 24/7 wake-word ON" else "'Maya' wake-word paused"
                )
            }
            ACTION_ANSWER_CALL -> {
                val res = controller.answerIncomingCall()
                MayaControlRuntimeState.recordEvent(res.spokenFeedback)
                MayaRuntime.getVoice(this).speak(res.spokenFeedback)
            }
            ACTION_END_CALL -> {
                val res = controller.endCurrentCall()
                MayaControlRuntimeState.recordEvent(res.spokenFeedback)
                MayaRuntime.getVoice(this).speak(res.spokenFeedback)
            }
            ACTION_PLAY_PAUSE -> {
                val res = controller.mediaControl(MediaControlAction.PLAY_PAUSE)
                MayaControlRuntimeState.recordEvent(res.spokenFeedback)
            }
            ACTION_SPEAK_STATUS -> {
                val msg = intent.getStringExtra(EXTRA_SPEAK_TEXT).orEmpty()
                if (msg.isNotBlank()) {
                    MayaRuntime.getVoice(this).speak(msg)
                }
            }
        }

        MayaControlRuntimeState.setKeepAlive(true)
        if (MayaControlRuntimeState.wakeWordEnabled.value) {
            acquireCpuWakeLock()
        } else {
            releaseCpuWakeLock()
        }
        if (telephonyCallback == null && legacyPhoneListener == null) {
            registerCallStateObserver()
        }
        startAsForeground()
        startRealtimeMotionAndActivitySensors()
        MayaControlRuntimeState.setBackgroundActive(true)
        latestSettings?.let { syncWakeWordFromSettings(it) }
        MayaControlRuntimeState.recordEvent(
            if (MayaControlRuntimeState.wakeWordEnabled.value) "24/7 Background + 'Maya' Wake-Word Active"
            else "Maya background control & live motion tracking active"
        )
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // On Android < 12, schedule an alarm restart if user swipes Recents; on 12+, START_STICKY + Accessibility keep the process alive safely.
        if (MayaControlRuntimeState.keepAliveInBackground.value && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            runCatching {
                val restartIntent = Intent(applicationContext, MayaBackgroundService::class.java).apply {
                    action = ACTION_START
                }
                val piFlags = PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
                val pending = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    PendingIntent.getForegroundService(applicationContext, 5272, restartIntent, piFlags)
                } else {
                    PendingIntent.getService(applicationContext, 5272, restartIntent, piFlags)
                }
                val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
                am.set(
                    AlarmManager.ELAPSED_REALTIME,
                    SystemClock.elapsedRealtime() + 800L,
                    pending,
                )
            }.onFailure {
                Log.w(TAG, "Failed to schedule service keep-alive after task removal", it)
            }
        }
    }

    private fun startAsForeground() {
        val notification = buildNotification()
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val hasLocation = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        val wantsMic = hasMic && MayaControlRuntimeState.wakeWordEnabled.value
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                if (wantsMic) {
                    promotedWithMic = true
                    fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    promotedWithMic = false
                }
                if (hasLocation) {
                    fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                }
                startForeground(NOTIF_ID, notification, fgsType)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                promotedWithMic = wantsMic
                var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                if (hasLocation) {
                    fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                }
                startForeground(NOTIF_ID, notification, fgsType)
            } else {
                promotedWithMic = wantsMic
                startForeground(NOTIF_ID, notification)
            }
        }.onFailure {
            Log.w(TAG, "Unable to promote to foreground service cleanly", it)
        }
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_START_VOICE, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val toggleWakeIntent = PendingIntent.getService(
            this,
            5,
            Intent(this, MayaBackgroundService::class.java).setAction(ACTION_TOGGLE_WAKE_WORD),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val answerIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, MayaBackgroundService::class.java).setAction(ACTION_ANSWER_CALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val mediaIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, MayaBackgroundService::class.java).setAction(ACTION_PLAY_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = PendingIntent.getService(
            this,
            4,
            Intent(this, MayaBackgroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val wakeOn = MayaControlRuntimeState.wakeWordEnabled.value && hasMic
        val busyOn = MayaControlRuntimeState.autoAnswerCalls.value

        val status = when {
            MayaControlRuntimeState.isCallRinging.value -> "Incoming call aa rahi hai — Answer Call dabao"
            wakeOn && busyOn -> "24/7 'Maya' Wake-Word ON · Busy Auto-Answer (Calls + WA) ON"
            wakeOn -> "24/7 'Maya' Wake-Word ON · 'Maya' bologe tabhi reply doongi"
            busyOn -> "Busy Auto-Answer ON (Calls + WhatsApp) · Background Active"
            else -> "Background active · Tap Speak · YouTube, Net & Call ready"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_maya)
            .setContentTitle("Maya 24/7 Control Active")
            .setContentText(status)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Speak", openAppIntent)
            .addAction(0, if (wakeOn) "Wake: ON" else "Wake: OFF", toggleWakeIntent)
            .addAction(0, "Answer", answerIntent)
            .addAction(0, "Play/Pause", mediaIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun refreshNotification() {
        if (!MayaControlRuntimeState.isBackgroundActive.value) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun registerCallStateObserver() {
        val hasPhoneState = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhoneState) return

        val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return
        telephonyManager = tm

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        handleCallState(state)
                    }
                }
                telephonyCallback = cb
                tm.registerTelephonyCallback(mainExecutor, cb)
            } else {
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        handleCallState(state)
                    }
                }
                legacyPhoneListener = listener
                @Suppress("DEPRECATION")
                tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            }
        }.onFailure {
            Log.w(TAG, "Failed to register call state listener", it)
        }
    }

    private fun handleCallState(state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                MayaControlRuntimeState.setCallRinging(true)
                MayaControlRuntimeState.recordEvent("Incoming call ringing")
                refreshNotification()
                if (MayaControlRuntimeState.autoAnswerCalls.value) {
                    val res = controller.answerIncomingCall()
                    MayaControlRuntimeState.recordEvent("Auto-answer: ${res.spokenFeedback}")
                    MayaRuntime.getVoice(this).speak(res.spokenFeedback)
                } else {
                    MayaRuntime.getVoice(this).speak("Incoming call aa rahi hai!")
                }
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                MayaControlRuntimeState.setCallRinging(false)
                MayaControlRuntimeState.recordEvent("Call active")
                refreshNotification()
            }
            else -> {
                MayaControlRuntimeState.setCallRinging(false)
                refreshNotification()
            }
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Maya Background Control",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Keeps Maya active 24/7 in the background for wake-word, voice, YouTube, net, and call controls."
            }
            nm.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        settingsJob?.cancel()
        wakeWatchdogJob?.cancel()
        appSwitchObserverJob?.cancel()
        pendingAppReactionJob?.cancel()
        periodicCheckInJob?.cancel()
        if (unlockReceiverRegistered) {
            runCatching { unregisterReceiver(screenUnlockReceiver) }
            unlockReceiverRegistered = false
        }
        serviceScope.cancel()
        stopRealtimeMotionAndActivitySensors()
        MayaRuntime.getContextAwareness(this).stop()
        MayaRuntime.getVoice(this).setWakeWordLoop(false) {}
        releaseCpuWakeLock()
        MayaControlRuntimeState.setBackgroundActive(false)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cb = telephonyCallback as? TelephonyCallback
                if (cb != null) telephonyManager?.unregisterTelephonyCallback(cb)
            } else {
                @Suppress("DEPRECATION")
                legacyPhoneListener?.let { telephonyManager?.listen(it, PhoneStateListener.LISTEN_NONE) }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.example.control.ACTION_START"
        const val ACTION_STOP = "com.example.control.ACTION_STOP"
        const val ACTION_TOGGLE_WAKE_WORD = "com.example.control.ACTION_TOGGLE_WAKE_WORD"
        const val ACTION_ANSWER_CALL = "com.example.control.ACTION_ANSWER_CALL"
        const val ACTION_END_CALL = "com.example.control.ACTION_END_CALL"
        const val ACTION_PLAY_PAUSE = "com.example.control.ACTION_PLAY_PAUSE"
        const val ACTION_SPEAK_STATUS = "com.example.control.ACTION_SPEAK_STATUS"
        const val EXTRA_START_VOICE = "extra_start_voice"
        const val EXTRA_SPEAK_TEXT = "extra_speak_text"

        fun start(context: Context) {
            val intent = Intent(context, MayaBackgroundService::class.java).setAction(ACTION_START)
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onFailure { Log.w(TAG, "Failed to start MayaBackgroundService", it) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, MayaBackgroundService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }
    }
}
