package com.example.ui.screens

import android.Manifest
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Emergency
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.local.DocumentEntity
import com.example.data.prefs.MayaUserSettings
import com.example.ui.AiTaskState
import com.example.ui.components.MayaOrb
import com.example.ui.components.OrbVisualMode
import com.example.ui.theme.LocalMayaTheme
import com.example.ui.theme.MayaCard
import com.example.ui.theme.MayaPill
import com.example.ui.theme.MayaPrimaryButton
import com.example.voice.VoiceUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ==================== 1. GOD MODE (ADVANCED AGENTIC MODE) ====================
@Composable
fun GodModeScreen(
    settings: MayaUserSettings,
    aiState: AiTaskState,
    onRunMission: (goal: String, autoSave: Boolean) -> Unit,
    onToggleAutoSave: (Boolean) -> Unit,
    onSaveDoc: (DocumentEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    val context = LocalContext.current
    var goalInput by remember { mutableStateOf("") }

    val presets = remember {
        listOf(
            "7-Day Study Sprint" to "Design a complete 7-day study & revision timetable with daily milestones, Pomodoro blocks, and self-test prompts.",
            "Startup Launch" to "Create an end-to-end Android app launch checklist: positioning, store assets, beta feedback loop, and 14-day content calendar.",
            "System Architecture" to "Architect a scalable offline-first mobile app with clean MVVM, local Room caching, and background sync.",
            "Fitness & Routine" to "Build a balanced daily morning + evening fitness, hydration, and deep-work schedule tailored for busy weekdays.",
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MayaCard(modifier = Modifier.fillMaxWidth(), elevated = true, accentGlow = palette.primary) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Bolt, contentDescription = null, tint = Color(0xFFFBBF24), modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("God Mode · Autonomous Agent", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                        Text(
                            "Multi-step reasoning, task decomposition & auto-saving into Maya Docs.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Auto-save completed missions to Docs", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    Switch(checked = settings.godModeAutoSave, onCheckedChange = onToggleAutoSave)
                }

                OutlinedTextField(
                    value = goalInput,
                    onValueChange = { goalInput = it },
                    label = { Text("Enter complex mission or multi-step goal") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("god_mode_goal_input"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    presets.forEach { (label, prompt) ->
                        MayaPill(text = label, selected = false, onClick = { goalInput = prompt })
                    }
                }

                MayaPrimaryButton(
                    text = if (aiState is AiTaskState.Loading || aiState is AiTaskState.Streaming) "Executing Mission…" else "Launch God Mode Mission",
                    onClick = {
                        if (goalInput.isNotBlank()) {
                            onRunMission(goalInput.trim(), settings.godModeAutoSave)
                        }
                    },
                    enabled = goalInput.isNotBlank() && aiState !is AiTaskState.Loading && aiState !is AiTaskState.Streaming,
                    modifier = Modifier.fillMaxWidth().testTag("god_mode_launch_btn"),
                )
            }
        }

        if (aiState !is AiTaskState.Idle) {
            AiResultCard("Autonomous Agent Execution", aiState)
            if (aiState is AiTaskState.Success) {
                OutlinedButton(
                    onClick = {
                        onSaveDoc(
                            DocumentEntity(
                                title = "God Mode: ${goalInput.take(40).ifBlank { "Mission Report" }}",
                                body = aiState.text,
                                folder = "God Mode",
                            )
                        )
                        Toast.makeText(context, "Saved mission output to Documents", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(Icons.Rounded.Description, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Save Mission Output to Documents")
                }
            }
        }
    }
}

// ==================== 2. VOICE GUARDIAN ====================
@Composable
fun VoiceGuardianScreen(
    settings: MayaUserSettings,
    voiceState: VoiceUiState,
    onUpdateGuardianConfig: (phrase: String, minutes: Int) -> Unit,
    onStartVoiceListener: ((String) -> Unit) -> Unit,
    onStopVoiceListener: () -> Unit,
    onLogGuardianNotice: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    val context = LocalContext.current

    var phrase by remember(settings.guardianWakePhrase) { mutableStateOf(settings.guardianWakePhrase) }
    var minutes by remember(settings.guardianCheckInMinutes) { mutableIntStateOf(settings.guardianCheckInMinutes) }
    var guardArmed by remember { mutableStateOf(false) }
    var remainingSeconds by remember { mutableIntStateOf(minutes * 60) }
    val decisionLog = remember { mutableStateListOf("Guardian standby ready.") }

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            guardArmed = true
            remainingSeconds = minutes * 60
            decisionLog.add(0, "Mic granted — Voice Guardian armed.")
        } else {
            Toast.makeText(context, "Microphone permission required for voice watch.", Toast.LENGTH_SHORT).show()
        }
    }

    fun triggerAlert(reason: String) {
        decisionLog.add(0, "ALERT: $reason")
        onLogGuardianNotice("Voice Guardian Alert", reason)
        runCatching {
            val tone = ToneGenerator(AudioManager.STREAM_ALARM, 90)
            tone.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 900)
        }
        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= 31) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (Build.VERSION.SDK_INT >= 26) {
                vib.vibrate(VibrationEffect.createOneShot(700, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(700)
            }
        }
        if (settings.sosContactPhone.isNotBlank()) {
            val sms = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${settings.sosContactPhone}")).apply {
                putExtra("sms_body", "${settings.sosMessage} ($reason)")
            }
            context.startActivity(sms)
        }
    }

    LaunchedEffect(guardArmed) {
        while (guardArmed && remainingSeconds > 0) {
            delay(1000L)
            remainingSeconds -= 1
            if (remainingSeconds == 0) {
                guardArmed = false
                triggerAlert("Check-in timer expired with no response!")
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MayaCard(modifier = Modifier.fillMaxWidth(), elevated = true, accentGlow = if (guardArmed) palette.success else null) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Security,
                        contentDescription = null,
                        tint = if (guardArmed) palette.success else palette.primary,
                        modifier = Modifier.size(26.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (guardArmed) "Voice Guardian ARMED" else "Voice Guardian",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            text = if (guardArmed) {
                                "Check-in countdown: ${remainingSeconds / 60}m ${remainingSeconds % 60}s"
                            } else {
                                "Listens for your distress trigger word & tracks safety check-in timer."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    }
                }

                OutlinedTextField(
                    value = phrase,
                    onValueChange = { phrase = it },
                    label = { Text("Distress Trigger Keyword (e.g. bachao, help me)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("guardian_phrase_input"),
                )

                Text("Safety Check-In Timer", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 15, 30, 60).forEach { m ->
                        MayaPill(
                            text = "${m}m",
                            selected = minutes == m,
                            onClick = {
                                minutes = m
                                remainingSeconds = m * 60
                                onUpdateGuardianConfig(phrase.trim().ifBlank { "bachao" }, m)
                            },
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MayaPrimaryButton(
                        text = if (guardArmed) "Disarm Guard" else "Arm Guardian",
                        onClick = {
                            if (guardArmed) {
                                guardArmed = false
                                onStopVoiceListener()
                                decisionLog.add(0, "Guardian disarmed by user.")
                            } else {
                                onUpdateGuardianConfig(phrase.trim().ifBlank { "bachao" }, minutes)
                                val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                    PackageManager.PERMISSION_GRANTED
                                if (ok) {
                                    guardArmed = true
                                    remainingSeconds = minutes * 60
                                    decisionLog.add(0, "Guardian armed (${minutes}m timer, keyword '$phrase').")
                                } else {
                                    micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("guardian_arm_btn"),
                    )

                    if (guardArmed) {
                        OutlinedButton(
                            onClick = {
                                remainingSeconds = minutes * 60
                                decisionLog.add(0, "Safety check-in confirmed — timer reset.")
                            },
                            modifier = Modifier.height(48.dp),
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = palette.success)
                            Spacer(Modifier.width(6.dp))
                            Text("I'm Safe")
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                        if (!ok) {
                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            onStartVoiceListener { spoken ->
                                decisionLog.add(0, "Heard: \"$spoken\"")
                                val triggers = phrase.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() } + listOf("help", "bachao", "emergency")
                                if (triggers.any { spoken.lowercase().contains(it) }) {
                                    triggerAlert("Trigger keyword detected in \"$spoken\"")
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("guardian_listen_check_btn"),
                ) {
                    Icon(if (voiceState is VoiceUiState.Listening) Icons.Rounded.Stop else Icons.Rounded.Mic, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (voiceState is VoiceUiState.Listening) "Listening for trigger…" else "Test Voice Trigger Scan")
                }

                MayaPrimaryButton(
                    text = "Trigger Instant SOS Alert",
                    onClick = { triggerAlert("Manual SOS Panic button pressed") },
                    containerColor = palette.error,
                    modifier = Modifier.fillMaxWidth().testTag("guardian_panic_btn"),
                )
            }
        }

        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Decision Log", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                decisionLog.take(8).forEach { entry ->
                    Text("• $entry", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                }
            }
        }
    }
}

// ==================== 3. WALLPAPER MODE (STANDBY + PHONE WALLPAPER) ====================
@Composable
fun WallpaperModeScreen(
    settings: MayaUserSettings,
    voiceState: VoiceUiState,
    onSelectWallpaperStyle: (String) -> Unit,
    onOrbOrMicClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fullscreenStandby by remember { mutableStateOf(false) }
    var applyingWallpaper by remember { mutableStateOf(false) }

    val styles = listOf(
        "character" to "Maya 3D Girl",
        "neon_night" to "Neon Night",
        "orb" to "Orb Spotlight",
    )

    if (fullscreenStandby) {
        FullscreenWallpaperStandbyDialog(
            style = settings.wallpaperStyle,
            settings = settings,
            voiceState = voiceState,
            onTapTalk = onOrbOrMicClick,
            onExit = { fullscreenStandby = false },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MayaCard(modifier = Modifier.fillMaxWidth(), elevated = true) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Wallpaper, contentDescription = null, tint = palette.primary, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("Maya Wallpaper Mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                        Text(
                            "Run interactive fullscreen companion standby OR apply Maya directly as your device wallpaper.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    styles.forEach { (key, label) ->
                        MayaPill(
                            text = label,
                            selected = settings.wallpaperStyle == key,
                            onClick = { onSelectWallpaperStyle(key) },
                            modifier = Modifier.testTag("wallpaper_style_$key"),
                        )
                    }
                }

                // Live Wallpaper Preview
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(290.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFF0E152B)),
                    contentAlignment = Alignment.Center,
                ) {
                    when (settings.wallpaperStyle) {
                        "neon_night" -> Image(
                            painter = painterResource(R.drawable.splash_neon_night),
                            contentDescription = "Neon Night wallpaper preview",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                        "orb" -> MayaOrb(
                            mode = OrbVisualMode.IDLE,
                            orbStyle = settings.orbStyle,
                            orbHueTheme = settings.orbHueTheme,
                            persona = settings.persona,
                            showRays = true,
                            showAvatar = false,
                            avatarDrawableName = settings.avatarDrawableName,
                            size = 190.dp,
                            onClick = onOrbOrMicClick,
                        )
                        else -> Image(
                            painter = painterResource(R.drawable.img_maya_wallpaper),
                            contentDescription = "Maya 3D wallpaper preview",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    Text(
                        text = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date()),
                        style = MaterialTheme.typography.displayMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White.copy(alpha = 0.92f),
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 18.dp),
                    )
                }

                MayaPrimaryButton(
                    text = "Launch Fullscreen Standby Mode",
                    onClick = { fullscreenStandby = true },
                    modifier = Modifier.fillMaxWidth().testTag("wallpaper_standby_btn"),
                )

                OutlinedButton(
                    onClick = {
                        applyingWallpaper = true
                        scope.launch {
                            val ok = applyDeviceWallpaper(context, settings.wallpaperStyle)
                            applyingWallpaper = false
                            Toast.makeText(
                                context,
                                if (ok) "Applied Maya Wallpaper to your phone!" else "Could not apply wallpaper on this device.",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    enabled = !applyingWallpaper,
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("wallpaper_apply_btn"),
                ) {
                    if (applyingWallpaper) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    } else {
                        Icon(Icons.Rounded.Fullscreen, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Set as Phone Home & Lock Wallpaper")
                }
            }
        }
    }
}

@Composable
private fun FullscreenWallpaperStandbyDialog(
    style: String,
    settings: MayaUserSettings,
    voiceState: VoiceUiState,
    onTapTalk: () -> Unit,
    onExit: () -> Unit,
) {
    var timeStr by remember { mutableStateOf(SimpleDateFormat("hh:mm", Locale.getDefault()).format(Date())) }
    var dateStr by remember { mutableStateOf(SimpleDateFormat("EEEE, d MMM", Locale.getDefault()).format(Date())) }

    LaunchedEffect(Unit) {
        while (true) {
            timeStr = SimpleDateFormat("hh:mm", Locale.getDefault()).format(Date())
            dateStr = SimpleDateFormat("EEEE, d MMM", Locale.getDefault()).format(Date())
            delay(15_000L)
        }
    }

    val anim = rememberInfiniteTransition(label = "standby_breath")
    val breath by anim.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.022f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breath",
    )

    Dialog(
        onDismissRequest = onExit,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF0A0E1E), Color(0xFF141D3D))))
                .clickable { onTapTalk() },
        ) {
            when (style) {
                "neon_night" -> Image(
                    painter = painterResource(R.drawable.splash_neon_night),
                    contentDescription = "Neon Night Standby",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
                "orb" -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    MayaOrb(
                        mode = if (voiceState is VoiceUiState.Listening) OrbVisualMode.LISTENING else OrbVisualMode.IDLE,
                        orbStyle = settings.orbStyle,
                        orbHueTheme = settings.orbHueTheme,
                        persona = settings.persona,
                        showRays = true,
                        showAvatar = false,
                        avatarDrawableName = settings.avatarDrawableName,
                        size = 260.dp,
                        onClick = onTapTalk,
                    )
                }
                else -> Image(
                    painter = painterResource(R.drawable.img_maya_wallpaper),
                    contentDescription = "Maya Standby Companion",
                    modifier = Modifier.fillMaxSize().scale(breath),
                    contentScale = ContentScale.Crop,
                )
            }

            // Clock + Status Overlay
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 36.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(timeStr, style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.ExtraBold, color = Color.White)
                Text(dateStr, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.8f))
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 28.dp, start = 24.dp, end = 24.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.5f))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.Mic, contentDescription = null, tint = Color(0xFF3BA3FF))
                Text(
                    text = if (voiceState is VoiceUiState.Listening) "Sun rahi hai…" else "Tap anywhere to talk to Maya",
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                )
                IconButton(onClick = onExit, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Exit standby", tint = Color.White)
                }
            }
        }
    }
}

private suspend fun applyDeviceWallpaper(context: Context, style: String): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
            val wm = WallpaperManager.getInstance(context)
            val resId = if (style == "neon_night") R.drawable.splash_neon_night else R.drawable.img_maya_wallpaper
            val src = BitmapFactory.decodeResource(context.resources, resId) ?: return@runCatching false
            val targetW = 1080
            val targetH = 1920
            val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(android.graphics.Color.parseColor("#121933"))
            val scale = maxOf(targetW.toFloat() / src.width, targetH.toFloat() / src.height)
            val dw = src.width * scale
            val dh = src.height * scale
            val left = (targetW - dw) / 2f
            val top = (targetH - dh) / 2f
            val dst = android.graphics.RectF(left, top, left + dw, top + dh)
            canvas.drawBitmap(src, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
            wm.setBitmap(out, null, true, WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)
            true
        }.getOrDefault(false)
    }
