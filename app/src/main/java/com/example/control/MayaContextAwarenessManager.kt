package com.example.control

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityRecognitionClient
import com.google.android.gms.location.ActivityRecognitionResult
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val TAG = "MayaContextAwareness"
internal const val ACTION_ACTIVITY_TRANSITION = "com.example.control.ACTION_ACTIVITY_TRANSITION"
internal const val ACTION_ACTIVITY_POLL = "com.example.control.ACTION_ACTIVITY_POLL"
private const val SPEED_ALERT_THRESHOLD_KMH = 20f
private const val PROACTIVE_MOTION_COOLDOWN_MS = 120_000L // Exact 2-minute cooldown

data class MayaLiveContext(
    val activity: String = "stationary",
    val posture: String = "resting",
    val lighting: String = "indoor",
    val lux: Float = -1f,
    val isNearProximity: Boolean = false,
    val sessionSteps: Int = 0,
    val speedKmh: Float = 0f,
    val lastMotionEvent: String = "none",
    val batteryPercent: Int = -1,
    val isCharging: Boolean = false,
    val headphonesConnected: Boolean = false,
    val networkType: String = "Checking",
    val activeAppLabel: String = "Maya",
    val availableSensorsLabel: String = "",
    val activeSensorsCount: Int = 0,
    val humanSummary: String = "Stationary · Ready",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val timeLabel: String = "",
    val updatedAtMs: Long = 0L,
)

/**
 * Full Smart-Sensor & Context Awareness Engine powered by real Android hardware:
 * 1. FusedLocationProviderClient (live GPS & speed, triggers > 20 km/h)
 * 2. ActivityRecognitionClient (5-second periodic updates + transitions)
 * 3. SensorManager A-to-Z suite:
 *    - TYPE_ACCELEROMETER (pickup, tilt, posture: flat_face_up / face_down / in_hand, rapid shake)
 *    - TYPE_GYROSCOPE (rotational twist/gesture awareness)
 *    - TYPE_PROXIMITY (in pocket / near ear / uncovered)
 *    - TYPE_LIGHT (pitch dark room / dim / indoor / bright outdoor sunlight)
 *    - TYPE_STEP_DETECTOR + TYPE_STEP_COUNTER (live walking/running detection + session step counter)
 * 4. System telemetry: Battery & Charger plug state, Headphones/Bluetooth audio, Wi-Fi/Data/Offline, Active App, Clock
 *
 * Feeds rich `[SYSTEM_CONTEXT: ...]` silently into every Gemini prompt and triggers non-spammy proactive check-ins.
 */
class MayaContextAwarenessManager(context: Context) {
    private val appContext = context.applicationContext
    private val fusedLocationClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(appContext)
    private val activityClient: ActivityRecognitionClient =
        ActivityRecognition.getClient(appContext)
    private val sensorManager: SensorManager? =
        appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val _liveContext = MutableStateFlow(snapshotStaticContext())
    val liveContext: StateFlow<MayaLiveContext> = _liveContext.asStateFlow()

    private val startedAtMs = System.currentTimeMillis()

    @Volatile
    private var locationListening = false

    @Volatile
    private var activityListening = false

    @Volatile
    private var internalSensorsListening = false

    private val isEmulator: Boolean by lazy {
        val fp = Build.FINGERPRINT.orEmpty().lowercase()
        val model = Build.MODEL.orEmpty().lowercase()
        val hw = Build.HARDWARE.orEmpty().lowercase()
        val prod = Build.PRODUCT.orEmpty().lowercase()
        fp.startsWith("generic") ||
            fp.startsWith("unknown") ||
            model.contains("emulator") ||
            model.contains("google_sdk") ||
            prod.contains("sdk") ||
            hw.contains("goldfish") ||
            hw.contains("ranchu") ||
            hw.contains("cutf")
    }

    private val sensorHandler: Handler by lazy {
        val thread = HandlerThread("MayaSensors", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
        Handler(thread.looper)
    }

    // Cached system telemetry (refreshed every 15s or on explicit broadcast) to eliminate Binder IPC storms
    @Volatile
    private var cachedTelemetryAtMs = 0L
    @Volatile
    private var cachedBatteryPct = -1
    @Volatile
    private var cachedCharging = false
    @Volatile
    private var cachedHeadphones = false
    @Volatile
    private var cachedNetworkType = "Checking"
    @Volatile
    private var cachedTimeLabel = ""
    @Volatile
    private var cachedPowerSaveMode = false

    private fun refreshCachedTelemetryIfNeeded(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && cachedTelemetryAtMs != 0L && now - cachedTelemetryAtMs < 15_000L) return
        cachedTelemetryAtMs = now
        val (pct, charging) = readBatteryState()
        cachedBatteryPct = pct
        cachedCharging = charging
        cachedHeadphones = isAudioOutputHeadphonesOrBt()
        cachedNetworkType = readNetworkType()
        cachedTimeLabel = currentTimeLabel()
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        cachedPowerSaveMode = pm?.isPowerSaveMode == true
    }

    private fun isBatterySaverActive(): Boolean {
        refreshCachedTelemetryIfNeeded(force = false)
        val lowBattery = !cachedCharging && cachedBatteryPct in 0..20
        return cachedPowerSaveMode || lowBattery
    }

    @Volatile
    private var lastRawActivity: String = "stationary"

    @Volatile
    private var lastLocation: Location? = null

    @Volatile
    private var lastProactiveMotionMs = 0L

    // Accelerometer, orientation, shake & burst state
    @Volatile
    private var lastAccelProcessMs = 0L

    @Volatile
    private var prevAx = Float.NaN

    @Volatile
    private var prevAy = Float.NaN

    @Volatile
    private var prevAz = Float.NaN

    @Volatile
    private var motionInFlight = false

    @Volatile
    private var stillSinceMs = System.currentTimeMillis()

    @Volatile
    private var isPhoneResting = true

    @Volatile
    private var motionBurstCount = 0

    @Volatile
    private var motionBurstWindowStartMs = 0L

    @Volatile
    private var shakePeakCount = 0

    @Volatile
    private var shakeWindowStartMs = 0L

    @Volatile
    private var currentPosture: String = "resting"

    // Light & Proximity state
    @Volatile
    private var lastLightProcessMs = 0L

    @Volatile
    private var lastDarkAlertMs = 0L

    @Volatile
    private var proximityMaxRangeCm: Float = 5f

    @Volatile
    private var wasInPocketOrCovered = false

    // Step counter baseline
    @Volatile
    private var stepCounterBaseline: Float = -1f

    @Volatile
    private var fallbackStepCount: Int = 0

    @Volatile
    private var lastGyroProcessMs = 0L

    private val recentStepTimestamps = ArrayDeque<Long>()

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            handleLocationUpdate(loc)
        }
    }

    private val internalSensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            onHardwareSensorEvent(event)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun hasActivityPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACTIVITY_RECOGNITION,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun start(registerInternalSensors: Boolean = true) {
        refreshStaticFields()
        startLocationUpdatesIfPermitted()
        startActivityUpdatesIfPermitted()
        if (registerInternalSensors) {
            startInternalSensors()
        }
    }

    fun stop() {
        stopLocationUpdates()
        stopActivityUpdates()
        stopInternalSensors()
    }

    /**
     * Registers all available hardware smart sensors onto [listener] (used either internally or by MayaBackgroundService).
     * Returns the human-readable sensor list registered on this device.
     */
    fun registerAllHardwareSensors(
        sm: SensorManager?,
        listener: SensorEventListener,
    ): List<String> {
        if (sm == null) return emptyList()
        val registeredNames = mutableListOf<String>()
        runCatching {
            val maxBatchUs = if (isEmulator) 1_000_000 else 300_000
            sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { accel ->
                sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_NORMAL, maxBatchUs, sensorHandler)
                registeredNames.add("Accel")
            }
            sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { gyro ->
                sm.registerListener(listener, gyro, SensorManager.SENSOR_DELAY_NORMAL, maxBatchUs, sensorHandler)
                registeredNames.add("Gyro")
            }
            sm.getDefaultSensor(Sensor.TYPE_PROXIMITY)?.let { prox ->
                proximityMaxRangeCm = prox.maximumRange.coerceAtLeast(1f)
                sm.registerListener(listener, prox, SensorManager.SENSOR_DELAY_NORMAL, sensorHandler)
                registeredNames.add("Proximity")
            }
            sm.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { light ->
                sm.registerListener(listener, light, SensorManager.SENSOR_DELAY_NORMAL, maxBatchUs, sensorHandler)
                registeredNames.add("Light")
            }
            if (hasActivityPermission()) {
                sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)?.let { step ->
                    sm.registerListener(listener, step, SensorManager.SENSOR_DELAY_NORMAL, sensorHandler)
                    registeredNames.add("Steps")
                }
                sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)?.let { stepCount ->
                    sm.registerListener(listener, stepCount, SensorManager.SENSOR_DELAY_NORMAL, sensorHandler)
                    if ("Steps" !in registeredNames) registeredNames.add("Steps")
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed to register full hardware sensor suite", e)
        }
        if (registeredNames.isNotEmpty()) {
            updateContextWithSummary { cur ->
                cur.copy(
                    availableSensorsLabel = registeredNames.joinToString(" · "),
                    activeSensorsCount = registeredNames.size + (if (locationListening) 1 else 0),
                )
            }
        }
        return registeredNames
    }

    fun startInternalSensors() {
        if (internalSensorsListening) return
        val registered = registerAllHardwareSensors(sensorManager, internalSensorListener)
        if (registered.isNotEmpty()) {
            internalSensorsListening = true
            Log.d(TAG, "Internal SensorManager started: ${registered.joinToString()}")
        }
    }

    fun stopInternalSensors() {
        if (!internalSensorsListening) return
        runCatching {
            sensorManager?.unregisterListener(internalSensorListener)
        }
        internalSensorsListening = false
    }

    /**
     * Unified hardware sensor event router (safe to call from either MayaBackgroundService or internal listener).
     */
    fun onHardwareSensorEvent(event: SensorEvent?) {
        if (event == null) return
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                onAccelerometerValues(event.values[0], event.values[1], event.values[2])
            }
            Sensor.TYPE_GYROSCOPE -> {
                onGyroscopeValues(event.values[0], event.values[1], event.values[2])
            }
            Sensor.TYPE_PROXIMITY -> {
                onProximityValue(event.values[0], event.sensor.maximumRange)
            }
            Sensor.TYPE_LIGHT -> {
                onLightValue(event.values[0])
            }
            Sensor.TYPE_STEP_DETECTOR -> {
                onStepDetected()
            }
            Sensor.TYPE_STEP_COUNTER -> {
                onStepCounterTotal(event.values[0])
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdatesIfPermitted() {
        if (locationListening || !hasLocationPermission()) return
        runCatching {
            val isSaver = isBatterySaverActive() || isEmulator
            val interval = if (isSaver) 45_000L else 10_000L
            val minUpdateInterval = if (isSaver) 30_000L else 5_000L
            val request = LocationRequest.Builder(
                if (isSaver) Priority.PRIORITY_BALANCED_POWER_ACCURACY else Priority.PRIORITY_HIGH_ACCURACY,
                interval,
            )
                .setMinUpdateIntervalMillis(minUpdateInterval)
                .setMinUpdateDistanceMeters(if (isSaver) 25f else 5f)
                .build()

            fusedLocationClient.lastLocation.addOnSuccessListener { loc ->
                if (loc != null) handleLocationUpdate(loc)
            }
            fusedLocationClient.requestLocationUpdates(
                request,
                locationCallback,
                Looper.getMainLooper(),
            )
            locationListening = true
            Log.d(TAG, "FusedLocationProviderClient listener started (saver=$isSaver)")
        }.onFailure { e ->
            Log.w(TAG, "Unable to start FusedLocationProviderClient updates", e)
        }
    }

    private fun stopLocationUpdates() {
        if (!locationListening) return
        runCatching {
            fusedLocationClient.removeLocationUpdates(locationCallback)
        }
        locationListening = false
    }

    @SuppressLint("MissingPermission")
    fun startActivityUpdatesIfPermitted() {
        if (activityListening || !hasActivityPermission()) return
        runCatching {
            val trackedTypes = listOf(
                DetectedActivity.STILL,
                DetectedActivity.WALKING,
                DetectedActivity.RUNNING,
                DetectedActivity.ON_BICYCLE,
                DetectedActivity.IN_VEHICLE,
            )
            val transitions = trackedTypes.map { activityType ->
                ActivityTransition.Builder()
                    .setActivityType(activityType)
                    .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER)
                    .build()
            }
            activityClient.requestActivityTransitionUpdates(
                ActivityTransitionRequest(transitions),
                buildActivityPendingIntent(ACTION_ACTIVITY_TRANSITION, 6101),
            ).addOnFailureListener { e ->
                Log.w(TAG, "Activity transition registration failed", e)
            }

            activityClient.requestActivityUpdates(
                if (isEmulator) 30_000L else 10_000L,
                buildActivityPendingIntent(ACTION_ACTIVITY_POLL, 6102),
            ).addOnFailureListener { e ->
                Log.w(TAG, "Activity recognition registration failed", e)
            }

            activityListening = true
            Log.d(TAG, "ActivityRecognitionClient listener started (5s interval)")
        }.onFailure { e ->
            Log.w(TAG, "Unable to start ActivityRecognitionClient updates", e)
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopActivityUpdates() {
        if (!activityListening) return
        runCatching {
            activityClient.removeActivityTransitionUpdates(
                buildActivityPendingIntent(ACTION_ACTIVITY_TRANSITION, 6101),
            )
            activityClient.removeActivityUpdates(
                buildActivityPendingIntent(ACTION_ACTIVITY_POLL, 6102),
            )
        }
        activityListening = false
    }

    internal fun buildActivityPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(appContext, MayaActivityTransitionReceiver::class.java).apply {
            this.action = action
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getBroadcast(appContext, requestCode, intent, flags)
    }

    private fun onGyroscopeValues(rx: Float, ry: Float, rz: Float) {
        val nowMs = System.currentTimeMillis()
        val throttle = if (isBatterySaverActive() || isEmulator) 3000L else 450L
        if (nowMs - lastGyroProcessMs < throttle) return
        lastGyroProcessMs = nowMs
        val spin = sqrt(rx * rx + ry * ry + rz * rz)
        if (spin >= 3.2f) {
            isPhoneResting = false
            stillSinceMs = nowMs
            currentPosture = if (_liveContext.value.isNearProximity) "in_pocket" else "in_hand"
            updateContextWithSummary { cur ->
                cur.copy(
                    posture = currentPosture,
                    lastMotionEvent = if (spin >= 6.5f) "quick_wrist_twist" else "hand_rotation",
                    updatedAtMs = nowMs,
                )
            }
        }
    }

    private fun onProximityValue(distanceCm: Float, maxRangeCm: Float) {
        val threshold = minOf(maxRangeCm.coerceAtLeast(1f) * 0.6f, 3.5f)
        val isNear = distanceCm < threshold
        val prevNear = _liveContext.value.isNearProximity
        val nowMs = System.currentTimeMillis()
        if (isNear == prevNear) return

        val nextPosture = if (isNear) {
            wasInPocketOrCovered = true
            "in_pocket_or_near_ear"
        } else {
            if (currentPosture == "in_pocket_or_near_ear") "in_hand" else currentPosture
        }
        currentPosture = nextPosture
        val motionEv = when {
            isNear -> "put_in_pocket_or_covered"
            wasInPocketOrCovered -> "taken_out_of_pocket"
            else -> _liveContext.value.lastMotionEvent
        }
        updateContextWithSummary { cur ->
            cur.copy(
                isNearProximity = isNear,
                posture = nextPosture,
                lastMotionEvent = motionEv,
                updatedAtMs = nowMs,
            )
        }
        if (!isNear && wasInPocketOrCovered) {
            wasInPocketOrCovered = false
            maybeTriggerProactiveMotion(
                triggerType = "TAKEN_OUT_OF_POCKET",
                movedEvent = "taken_out_of_pocket",
            )
        }
    }

    private fun onLightValue(luxValue: Float) {
        val nowMs = System.currentTimeMillis()
        val throttle = if (isBatterySaverActive()) 6000L else 1_800L
        if (nowMs - lastLightProcessMs < throttle) return
        lastLightProcessMs = nowMs

        val lux = luxValue.coerceAtLeast(0f)
        val lightLabel = when {
            lux <= 5f -> "dark_room"
            lux <= 45f -> "dim_indoor"
            lux <= 450f -> "indoor"
            else -> "bright_outdoor"
        }
        val prevLight = _liveContext.value.lighting
        updateContextWithSummary { cur ->
            cur.copy(
                lux = lux,
                lighting = lightLabel,
                updatedAtMs = nowMs,
            )
        }
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (lightLabel == "dark_room" && prevLight != "dark_room" &&
            !_liveContext.value.isNearProximity && (hour >= 22 || hour < 5) &&
            nowMs - lastDarkAlertMs > 600_000L
        ) {
            lastDarkAlertMs = nowMs
            maybeTriggerProactiveMotion(
                triggerType = "DARK_ROOM_LATE",
                movedEvent = "dark_room_${lux.roundToInt()}lux",
            )
        }
    }

    /**
     * Called by Sensor.TYPE_ACCELEROMETER (throttled).
     * Detects: posture (flat face-up, face-down, upright in hand), rapid shake, pickup & walking bounce.
     */
    fun onAccelerometerValues(x: Float, y: Float, z: Float) {
        val nowMs = System.currentTimeMillis()
        val throttle = if (isBatterySaverActive() || isEmulator) 1500L else 280L
        if (nowMs - lastAccelProcessMs < throttle) return
        lastAccelProcessMs = nowMs

        val magnitude = sqrt(x * x + y * y + z * z)
        val linearDelta = abs(magnitude - SensorManager.GRAVITY_EARTH)
        val vectorDelta = if (prevAx.isNaN()) {
            0f
        } else {
            val dx = x - prevAx
            val dy = y - prevAy
            val dz = z - prevAz
            sqrt(dx * dx + dy * dy + dz * dz)
        }
        prevAx = x
        prevAy = y
        prevAz = z

        // Infer phone posture cleanly from gravity vector when not near pocket proximity
        val inferredPosture = when {
            _liveContext.value.isNearProximity -> "in_pocket_or_near_ear"
            z < -7.6f && abs(x) < 4.0f && abs(y) < 4.0f -> "face_down_table"
            z > 8.2f && abs(x) < 3.6f && abs(y) < 3.6f -> "flat_on_table"
            y > 5.0f -> "upright_in_hand"
            else -> "tilted_in_hand"
        }
        val postureChanged = inferredPosture != currentPosture
        currentPosture = inferredPosture

        // Shake gesture detection (rapid forceful shake > 13.5 m/s^2 delta twice within 1.4s)
        if (linearDelta >= 13.5f || vectorDelta >= 17.5f) {
            if (nowMs - shakeWindowStartMs > 1_400L) {
                shakeWindowStartMs = nowMs
                shakePeakCount = 1
            } else {
                shakePeakCount++
            }
            if (shakePeakCount >= 2) {
                shakePeakCount = 0
                isPhoneResting = false
                stillSinceMs = nowMs
                updateContextWithSummary { cur ->
                    cur.copy(
                        posture = inferredPosture,
                        activity = if (cur.activity == "stationary") "moving_phone" else cur.activity,
                        lastMotionEvent = "phone_shaken",
                        updatedAtMs = nowMs,
                    )
                }
                maybeTriggerProactiveMotion(
                    triggerType = "PHONE_SHAKEN",
                    movedEvent = "phone_shaken",
                )
                return
            }
        }

        val motionScore = maxOf(linearDelta, vectorDelta * 0.85f)

        if (motionScore < 0.45f) {
            if (nowMs - stillSinceMs >= 1_800L) {
                isPhoneResting = true
                motionBurstCount = 0
                if (postureChanged) {
                    val stationaryAct = if (_liveContext.value.speedKmh < 1.5f) "stationary" else _liveContext.value.activity
                    updateContextWithSummary { cur ->
                        cur.copy(
                            posture = inferredPosture,
                            activity = stationaryAct,
                            lastMotionEvent = if (inferredPosture == "face_down_table") "placed_face_down" else cur.lastMotionEvent,
                            updatedAtMs = nowMs,
                        )
                    }
                }
            }
            return
        }

        stillSinceMs = nowMs

        if (motionScore >= 1.20f) {
            if (nowMs - motionBurstWindowStartMs > 2_800L) {
                motionBurstWindowStartMs = nowMs
                motionBurstCount = 1
            } else {
                motionBurstCount++
            }

            val pickedUpOrTilted = isPhoneResting && motionScore >= 1.35f
            val sustainedHandMotion = motionBurstCount >= 2

            if (pickedUpOrTilted || sustainedHandMotion) {
                isPhoneResting = false
                motionBurstCount = 0
                val motionLabel = when {
                    pickedUpOrTilted -> "phone_picked_up"
                    linearDelta >= 2.2f -> "walking_or_hand_motion"
                    else -> "hand_motion"
                }
                updateContextWithSummary { cur ->
                    val nextActivity = if (cur.activity == "stationary") "moving_phone" else cur.activity
                    cur.copy(
                        activity = nextActivity,
                        posture = inferredPosture,
                        lastMotionEvent = motionLabel,
                        updatedAtMs = nowMs,
                    )
                }
                maybeTriggerProactiveMotion(
                    triggerType = "PHONE_PICKED_UP",
                    movedEvent = motionLabel,
                )
            }
        } else if (postureChanged) {
            updateContextWithSummary { cur ->
                cur.copy(posture = inferredPosture, updatedAtMs = nowMs)
            }
        }
    }

    /** Backwards-compatible helper if caller passes precomputed linear delta. */
    fun onAccelerometerSample(linearDeltaMps2: Float) {
        onAccelerometerValues(0f, SensorManager.GRAVITY_EARTH + linearDeltaMps2, 0f)
    }

    private fun onStepCounterTotal(totalSinceBoot: Float) {
        if (totalSinceBoot < 0f) return
        if (stepCounterBaseline < 0f) {
            stepCounterBaseline = totalSinceBoot
            return
        }
        val delta = (totalSinceBoot - stepCounterBaseline).roundToInt().coerceAtLeast(0)
        if (delta > _liveContext.value.sessionSteps) {
            updateContextWithSummary { cur ->
                cur.copy(
                    sessionSteps = delta,
                    updatedAtMs = System.currentTimeMillis(),
                )
            }
        }
    }

    /**
     * Called by Sensor.TYPE_STEP_DETECTOR whenever a walking step is registered by hardware.
     */
    fun onStepDetected() {
        val nowMs = System.currentTimeMillis()
        fallbackStepCount++
        val cadenceSize: Int
        synchronized(recentStepTimestamps) {
            recentStepTimestamps.addLast(nowMs)
            while (recentStepTimestamps.isNotEmpty() && nowMs - recentStepTimestamps.first() > 10_000L) {
                recentStepTimestamps.removeFirst()
            }
            cadenceSize = recentStepTimestamps.size
        }
        val nextSteps = maxOf(_liveContext.value.sessionSteps, fallbackStepCount)
        if (cadenceSize < 2) {
            updateContextWithSummary { cur -> cur.copy(sessionSteps = nextSteps, updatedAtMs = nowMs) }
            return
        }

        val activityLabel = if (cadenceSize >= 18) "running" else "walking"
        updateContextWithSummary { cur ->
            cur.copy(
                activity = activityLabel,
                sessionSteps = nextSteps,
                lastMotionEvent = if (activityLabel == "running") "running_detected" else "walking_started",
                updatedAtMs = nowMs,
            )
        }
        maybeTriggerProactiveMotion(
            triggerType = "WALKING_STARTED",
            movedEvent = if (activityLabel == "running") "running_detected" else "walking_started",
        )
    }

    /** Called by BroadcastReceiver when charger is plugged/unplugged or headset state changes. */
    fun onPowerOrPeripheralChanged(eventLabel: String, triggerType: String? = null) {
        val nowMs = System.currentTimeMillis()
        refreshCachedTelemetryIfNeeded(force = true)
        updateContextWithSummary { cur ->
            cur.copy(
                lastMotionEvent = eventLabel,
                updatedAtMs = nowMs,
            )
        }
        if (triggerType != null) {
            maybeTriggerProactiveMotion(
                triggerType = triggerType,
                movedEvent = eventLabel,
            )
        }
    }

    private fun handleLocationUpdate(loc: Location) {
        val prev = lastLocation
        var speedMps = if (loc.hasSpeed()) loc.speed.coerceAtLeast(0f) else 0f
        if (speedMps <= 0.1f && prev != null) {
            val dtSec = (loc.time - prev.time) / 1000f
            if (dtSec in 1f..45f) {
                val distMeters = prev.distanceTo(loc)
                if (distMeters > (loc.accuracy.coerceAtLeast(10f) * 0.65f)) {
                    speedMps = distMeters / dtSec
                }
            }
        }
        lastLocation = loc

        val speedKmh = (speedMps * 3.6f).coerceIn(0f, 220f)
        val effectiveActivity = resolveEffectiveActivity(lastRawActivity, speedKmh)
        val nowMs = System.currentTimeMillis()

        updateContextWithSummary { cur ->
            cur.copy(
                activity = effectiveActivity,
                speedKmh = speedKmh,
                lastMotionEvent = if (speedKmh > SPEED_ALERT_THRESHOLD_KMH) "high_speed_ride" else cur.lastMotionEvent,
                latitude = loc.latitude,
                longitude = loc.longitude,
                updatedAtMs = nowMs,
            )
        }

        if (speedKmh > SPEED_ALERT_THRESHOLD_KMH) {
            maybeTriggerProactiveMotion(
                triggerType = "HIGH_SPEED_RIDE",
                movedEvent = "speed_${speedKmh.roundToInt()}_kmh",
            )
        }
    }

    internal fun onDetectedActivity(activityType: Int) {
        val mapped = mapDetectedActivity(activityType)
        val prevActivity = _liveContext.value.activity
        lastRawActivity = mapped
        val currentSpeed = _liveContext.value.speedKmh
        val effective = resolveEffectiveActivity(mapped, currentSpeed)
        val nowMs = System.currentTimeMillis()

        val becameMobile = (prevActivity == "stationary" || prevActivity == "moving_phone") &&
            (effective == "walking" || effective == "running" || effective == "riding_or_driving" || effective == "cycling")

        updateContextWithSummary { cur ->
            cur.copy(
                activity = effective,
                lastMotionEvent = if (becameMobile) "started_$effective" else cur.lastMotionEvent,
                updatedAtMs = nowMs,
            )
        }

        if (becameMobile) {
            val trigger = if (effective == "walking" || effective == "running") "WALKING_STARTED" else "MOVEMENT_CHANGED"
            maybeTriggerProactiveMotion(
                triggerType = trigger,
                movedEvent = "started_$effective",
            )
        }
    }

    /** Called by MayaRuntime ONLY when Maya actually spoke the proactive motion line. */
    internal fun markProactiveMotionDelivered() {
        lastProactiveMotionMs = System.currentTimeMillis()
    }

    private fun maybeTriggerProactiveMotion(triggerType: String, movedEvent: String) {
        val nowMs = System.currentTimeMillis()
        if (motionInFlight) return
        if (nowMs - startedAtMs < 2_000L && triggerType == "PHONE_PICKED_UP") return
        val cooldownMs = when (triggerType) {
            "HIGH_SPEED_RIDE" -> 45_000L
            "PHONE_SHAKEN", "CHARGER_CONNECTED" -> 25_000L
            else -> PROACTIVE_MOTION_COOLDOWN_MS
        }
        if (lastProactiveMotionMs != 0L && nowMs - lastProactiveMotionMs < cooldownMs) return
        if (MayaRuntime.getVoice(appContext).isCurrentlySpeakingOrListening) return

        motionInFlight = true
        val ctx = _liveContext.value
        Log.d(TAG, "Proactive smart-sensor trigger: type=$triggerType moved=$movedEvent summary=${ctx.humanSummary}")
        MayaControlRuntimeState.recordEvent("Sensor: $movedEvent · ${ctx.humanSummary}")
        MayaRuntime.backgroundScope.launch {
            try {
                MayaRuntime.handleProactiveCompanionEvent(
                    context = appContext,
                    triggerType = triggerType,
                    userJustMoved = movedEvent,
                )
            } finally {
                motionInFlight = false
            }
        }
    }

    fun getFreshContext(): MayaLiveContext {
        refreshStaticFields()
        if (!locationListening && hasLocationPermission()) {
            startLocationUpdatesIfPermitted()
        }
        if (!activityListening && hasActivityPermission()) {
            startActivityUpdatesIfPermitted()
        }
        return _liveContext.value
    }

    /**
     * Produces the silent context header injected into every Gemini prompt with ALL real smart sensors.
     */
    fun formatSystemContextTag(userJustMovedOverride: String? = null): String {
        val ctx = getFreshContext()
        val moved = userJustMovedOverride?.takeIf { it.isNotBlank() } ?: ctx.lastMotionEvent
        val speedStr = "${ctx.speedKmh.roundToInt()} km/h"
        val luxStr = if (ctx.lux >= 0f) "${ctx.lux.roundToInt()} lux (${ctx.lighting})" else ctx.lighting
        val batteryStr = when {
            ctx.batteryPercent < 0 -> "unknown"
            ctx.isCharging -> "${ctx.batteryPercent}% (charging)"
            else -> "${ctx.batteryPercent}%"
        }
        val timeStr = ctx.timeLabel.ifBlank { currentTimeLabel() }
        return "[SYSTEM_CONTEXT: user_doing=${ctx.humanSummary}, user_just_moved=$moved, activity=${ctx.activity}, posture=${ctx.posture}, light=$luxStr, in_pocket=${ctx.isNearProximity}, steps=${ctx.sessionSteps}, speed=$speedStr, headphones=${ctx.headphonesConnected}, net=${ctx.networkType}, active_app=${ctx.activeAppLabel}, battery=$batteryStr, time=$timeStr]"
    }

    private fun refreshStaticFields() {
        refreshCachedTelemetryIfNeeded(force = true)
        updateContextWithSummary { it }
    }

    private inline fun updateContextWithSummary(transform: (MayaLiveContext) -> MayaLiveContext) {
        val prev = _liveContext.value
        val updated = transform(prev)
        refreshCachedTelemetryIfNeeded(force = false)
        val activeApp = resolveActiveAppLabel()

        val withSystem = updated.copy(
            batteryPercent = cachedBatteryPct,
            isCharging = cachedCharging,
            headphonesConnected = cachedHeadphones,
            networkType = cachedNetworkType,
            activeAppLabel = activeApp,
            timeLabel = cachedTimeLabel,
        )
        val next = withSystem.copy(
            humanSummary = buildHumanSummary(withSystem),
        )
        // Skip redundant UI StateFlow emissions if only updatedAtMs changed
        if (next.copy(updatedAtMs = prev.updatedAtMs) != prev) {
            _liveContext.value = next
        }
    }

    private fun buildHumanSummary(c: MayaLiveContext): String {
        val parts = mutableListOf<String>()
        when {
            c.speedKmh >= 20f -> parts.add("Riding/Driving (${c.speedKmh.roundToInt()} km/h)")
            c.activity == "running" -> parts.add("Running")
            c.activity == "walking" -> parts.add("Walking")
            c.activity == "cycling" -> parts.add("Cycling")
            c.isNearProximity -> parts.add("Phone in pocket / near ear")
            c.posture == "face_down_table" -> parts.add("Phone face-down")
            c.posture == "flat_on_table" -> parts.add("Phone on table")
            c.posture == "upright_in_hand" -> parts.add("Using phone in hand")
            else -> parts.add("Relaxing / Idle")
        }
        when (c.lighting) {
            "dark_room" -> parts.add("Dark room")
            "dim_indoor" -> parts.add("Dim room")
            "bright_outdoor" -> parts.add("Outdoors/Bright")
        }
        if (c.sessionSteps > 0) {
            parts.add("${c.sessionSteps} steps")
        }
        if (c.isCharging) {
            parts.add("Charging ${c.batteryPercent}%")
        }
        if (c.headphonesConnected) {
            parts.add("Earphones ON")
        }
        if (c.activeAppLabel.isNotBlank() && c.activeAppLabel != "Maya") {
            parts.add("App: ${c.activeAppLabel}")
        }
        return parts.joinToString(" · ")
    }

    private fun snapshotStaticContext(): MayaLiveContext {
        val (batteryPct, charging) = readBatteryState()
        val net = readNetworkType()
        val headphones = isAudioOutputHeadphonesOrBt()
        val base = MayaLiveContext(
            activity = "stationary",
            posture = "resting",
            lighting = "indoor",
            speedKmh = 0f,
            lastMotionEvent = "none",
            batteryPercent = batteryPct,
            isCharging = charging,
            headphonesConnected = headphones,
            networkType = net,
            activeAppLabel = "Maya",
            timeLabel = currentTimeLabel(),
            updatedAtMs = System.currentTimeMillis(),
        )
        return base.copy(humanSummary = buildHumanSummary(base))
    }

    private fun readBatteryState(): Pair<Int, Boolean> {
        return runCatching {
            val bm = appContext.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val statusIntent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val status = statusIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            var pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (pct !in 0..100 && statusIntent != null) {
                val level = statusIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = statusIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (level >= 0 && scale > 0) pct = (level * 100) / scale
            }
            pct.coerceIn(-1, 100) to charging
        }.getOrDefault(-1 to false)
    }

    private fun isAudioOutputHeadphonesOrBt(): Boolean {
        return runCatching {
            val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { dev ->
                dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        (dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET || dev.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
            }
        }.getOrDefault(false)
    }

    private fun readNetworkType(): String {
        return runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return "Offline"
            val caps = cm.getNetworkCapabilities(network) ?: return "Offline"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "Online"
            }
        }.getOrDefault("Offline")
    }

    private fun resolveActiveAppLabel(): String {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm != null && !pm.isInteractive) return "Screen Off"
        val pkg = MayaAccessibilityBridge.activePackage.value
        if (pkg.isBlank() || pkg == appContext.packageName) return "Maya"
        val lower = pkg.lowercase()
        return when {
            lower.contains("whatsapp") -> "WhatsApp"
            lower.contains("youtube") -> "YouTube"
            lower.contains("instagram") -> "Instagram"
            lower.contains("chrome") -> "Chrome"
            lower.contains("maps") -> "Maps"
            lower.contains("spotify") -> "Spotify"
            lower.contains("camera") -> "Camera"
            else -> runCatching {
                val ai = appContext.packageManager.getApplicationInfo(pkg, 0)
                appContext.packageManager.getApplicationLabel(ai).toString().trim()
            }.getOrDefault(pkg.substringAfterLast('.'))
        }
    }

    private fun currentTimeLabel(): String {
        return SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())
    }

    private fun mapDetectedActivity(type: Int): String = when (type) {
        DetectedActivity.IN_VEHICLE -> "riding_or_driving"
        DetectedActivity.ON_BICYCLE -> "cycling"
        DetectedActivity.RUNNING -> "running"
        DetectedActivity.WALKING, DetectedActivity.ON_FOOT -> "walking"
        DetectedActivity.STILL -> "stationary"
        else -> lastRawActivity
    }

    private fun resolveEffectiveActivity(rawActivity: String, speedKmh: Float): String {
        return when {
            speedKmh >= 18f -> "riding_or_driving"
            speedKmh >= 8f && (rawActivity == "stationary" || rawActivity == "moving_phone") -> "cycling"
            speedKmh >= 2.5f && (rawActivity == "stationary" || rawActivity == "moving_phone") -> "walking"
            else -> rawActivity
        }
    }
}

class MayaActivityTransitionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val ctx = context?.applicationContext ?: return
        val incoming = intent ?: return

        if (ActivityTransitionResult.hasResult(incoming)) {
            val result = ActivityTransitionResult.extractResult(incoming)
            val entered = result?.transitionEvents
                ?.lastOrNull { it.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER }
            if (entered != null) {
                Log.d(TAG, "ActivityTransition ENTER: type=${entered.activityType}")
                MayaRuntime.getContextAwareness(ctx).onDetectedActivity(entered.activityType)
                return
            }
        }

        if (ActivityRecognitionResult.hasResult(incoming)) {
            val result = ActivityRecognitionResult.extractResult(incoming)
            val probable = result?.mostProbableActivity
            if (probable != null && probable.confidence >= 50) {
                Log.d(TAG, "ActivityRecognition 5s poll: type=${probable.type}, conf=${probable.confidence}")
                MayaRuntime.getContextAwareness(ctx).onDetectedActivity(probable.type)
            }
        }
    }
}
