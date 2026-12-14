package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.control.MayaEmotion
import com.example.control.MayaLiveContext
import com.example.data.prefs.MayaUserSettings
import com.example.ui.AiTaskState
import com.example.ui.MayaRoutes
import com.example.ui.components.HomeLiveCodeOverlay
import com.example.ui.components.LiveCodeBuildState
import com.example.ui.components.MayaOrb
import com.example.ui.components.OrbVisualMode
import com.example.ui.components.RealisticComposeCharacterStage
import com.example.ui.theme.LocalMayaTheme
import com.example.ui.theme.MayaCard
import com.example.ui.theme.MayaPill
import com.example.vision.MayaCameraEyesController
import com.example.vision.MayaEyesPipCard
import com.example.voice.VoiceUiState
import com.example.voice.offline.ModelDownloadState
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private data class HomeQuickPill(
    val label: String,
    val icon: ImageVector,
    val prompt: String? = null,
    val route: String? = null,
)

@Composable
fun HomeScreen(
    settings: MayaUserSettings,
    voiceState: VoiceUiState,
    mouthOpennessFlow: StateFlow<Float>,
    mouthRoundnessFlow: StateFlow<Float>,
    cloudTtsStatus: String = "Ready",
    pocketTtsHindiStatus: String = "",
    modelDownloadState: ModelDownloadState = ModelDownloadState.Idle,
    isDeviceMediaMuted: Boolean = false,
    aiState: AiTaskState,
    emotion: MayaEmotion = MayaEmotion.NEUTRAL,
    lastUserCaption: String = "",
    wakeBannerText: String? = null,
    liveCodeState: LiveCodeBuildState = LiveCodeBuildState(),
    liveContext: MayaLiveContext = MayaLiveContext(),
    mayaEyesEnabled: Boolean = false,
    mayaEyesFrontCamera: Boolean = true,
    mayaEyesController: MayaCameraEyesController? = null,
    onDownloadPocketHindiModels: () -> Unit = {},
    onToggleMayaEyes: () -> Unit = {},
    onFlipMayaEyes: () -> Unit = {},
    onToggleVoiceOnlyMode: (Boolean) -> Unit = {},
    onToggleCodeMinimize: () -> Unit = {},
    onDismissCodeOverlay: () -> Unit = {},
    onOpenBuiltWebsite: (String) -> Unit = {},
    onOrbClick: () -> Unit,
    onAskPrompt: (String) -> Unit,
    onDismissReply: () -> Unit,
    onCycleMood: () -> Unit,
    onToggleTts: () -> Unit,
    onToggleCharacterStage: () -> Unit,
    onOpenChat: () -> Unit,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    var quickInput by remember { mutableStateOf("") }

    val calendar = remember { Calendar.getInstance() }
    val hour = calendar.get(Calendar.HOUR_OF_DAY)
    val greetingPrefix = when (hour) {
        in 5..11 -> "Good morning,"
        in 12..16 -> "Good afternoon,"
        in 17..20 -> "Good evening,"
        in 21..23 -> "Good night,"
        else -> "Still up,"
    }
    val dayNum = remember { SimpleDateFormat("dd", Locale.getDefault()).format(Date()) }
    val dayMonth = remember { SimpleDateFormat("EEE, MMM", Locale.getDefault()).format(Date()) }
    val displayName = settings.userName.ifBlank { "Nitin Shukla" }

    val orbMode = when {
        voiceState is VoiceUiState.Listening -> OrbVisualMode.LISTENING
        voiceState is VoiceUiState.Speaking -> OrbVisualMode.SPEAKING
        aiState is AiTaskState.Loading || aiState is AiTaskState.Streaming -> OrbVisualMode.THINKING
        else -> OrbVisualMode.IDLE
    }

    val activeCaptionText = when (aiState) {
        is AiTaskState.Streaming -> aiState.text
        is AiTaskState.Success -> aiState.text
        else -> ""
    }
    val isBolRahi = voiceState is VoiceUiState.Speaking
    val isKaamKarRahi = com.example.ui.components.MayaCharacterSignal.detectWorkingContext(
        isLiveCodeActive = liveCodeState.isActive,
        isLiveCodeCompleted = liveCodeState.isCompleted,
        isLoadingOrStreaming = aiState is AiTaskState.Loading || aiState is AiTaskState.Streaming,
        lastUserCaption,
        liveCodeState.projectName,
        liveCodeState.promptText,
        activeCaptionText,
    )
    val isSochRahi = !isKaamKarRahi && (
        aiState is AiTaskState.Loading ||
            emotion == MayaEmotion.THINKING
        )
    val isSunRahi = voiceState is VoiceUiState.Listening
    val isKhush = emotion == MayaEmotion.HAPPY ||
        emotion == MayaEmotion.PLAYFUL ||
        (liveCodeState.isActive && liveCodeState.isCompleted)
    val isDiwaliContext = com.example.ui.components.MayaCharacterSignal.detectDiwaliContext(
        lastUserCaption,
        activeCaptionText,
        liveCodeState.projectName,
        liveCodeState.promptText,
    )

    val moodDisplay = when (settings.mood) {
        "warm" -> "Pyaar bh..." to "Sab badhiya"
        "sulky" -> "Nakhre…" to "Mana lo"
        "annoyed" -> "Teekha" to "Seedhi baat"
        else -> "Khush" to "Sab badhiya"
    }

    val quickPills = remember {
        listOf(
            HomeQuickPill("Allow Control", Icons.Rounded.Bolt, prompt = "full control permission do"),
            HomeQuickPill("Control Hub", Icons.Rounded.Security, route = MayaRoutes.ACCESSIBILITY),
            HomeQuickPill("Gaane", Icons.Rounded.MusicNote, prompt = "youtube pe kesariya gaana bajao"),
            HomeQuickPill("Padhai", Icons.AutoMirrored.Rounded.MenuBook, prompt = "Share one cool study trick or ask me a quick warm question in 2 short Hinglish lines."),
            HomeQuickPill("Journal", Icons.Rounded.EditNote, prompt = "Ask me one caring question about my day in 2 short Hinglish lines."),
            HomeQuickPill("God Mode", Icons.Rounded.AutoAwesome, route = MayaRoutes.GOD_MODE),
            HomeQuickPill("Guardian", Icons.Rounded.Security, route = MayaRoutes.VOICE_GUARDIAN),
            HomeQuickPill("Wallpaper", Icons.Rounded.Wallpaper, route = MayaRoutes.WALLPAPER_MODE),
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        // 1. CHARACTER STAGE
        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("home_character_stage")
                .clickable(role = Role.Button, onClick = onOrbClick),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (settings.show3dCharacter) {
                RealisticComposeCharacterStage(
                    isSpeaking = isBolRahi,
                    isThinking = isSochRahi,
                    isListening = isSunRahi,
                    isWorking = isKaamKarRahi,
                    isHappy = isKhush,
                    isDiwaliContext = isDiwaliContext,
                    emotion = emotion,
                    mouthOpennessFlow = mouthOpennessFlow,
                    mouthRoundnessFlow = mouthRoundnessFlow,
                    blendBackground = palette.background,
                    primaryColor = palette.primary,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    MayaOrb(
                        mode = orbMode,
                        orbStyle = settings.orbStyle,
                        orbHueTheme = settings.orbHueTheme,
                        persona = settings.persona,
                        showRays = settings.showOrbRays,
                        showAvatar = settings.showCharacterAvatar,
                        avatarDrawableName = settings.avatarDrawableName,
                        size = (230f * settings.orbSizeScale).coerceIn(175f, 270f).dp,
                        onClick = onOrbClick,
                    )
                }
            }
        }

        // 1B. LIVE CODE-STREAMING OVERLAY (translucent HUD over Maya when creating websites/apps)
        HomeLiveCodeOverlay(
            state = liveCodeState,
            onToggleMinimize = onToggleCodeMinimize,
            onDismiss = onDismissCodeOverlay,
            onOpenWebsite = onOpenBuiltWebsite,
            modifier = Modifier.fillMaxSize(),
        )

        // 2. TOP FLOATING OVERLAY: Greeting + Energy Pill
        if (!liveCodeState.isActive) {
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(0.55f)) {
                Text(
                    text = greetingPrefix,
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary.copy(alpha = 0.90f),
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = displayName,
                    style = if (displayName.length > 10) {
                        MaterialTheme.typography.headlineSmall
                    } else {
                        MaterialTheme.typography.displayMedium
                    },
                    fontWeight = FontWeight.ExtraBold,
                    color = palette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isDeviceMediaMuted && settings.ttsEnabled) {
                    Text(
                        text = "Phone volume 0 hai",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.warning,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .clickable { onNavigate(MayaRoutes.SETTINGS_VOICE) },
                    )
                }
                if (liveContext.humanSummary.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.surface.copy(alpha = 0.62f))
                            .border(0.75.dp, palette.border.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .clickable { onNavigate(MayaRoutes.ACCESSIBILITY) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("home_live_sensor_badge"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sensors,
                            contentDescription = stringResource(R.string.cd_live_sensors),
                            tint = palette.primary,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = liveContext.humanSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MayaCard(
                    modifier = Modifier.testTag("home_energy_card"),
                    cornerRadiusDp = 18f,
                    contentPadding = 10.dp,
                    onClick = onToggleCharacterStage,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.Bolt,
                            contentDescription = "Toggle 3D Maya / Orb",
                            tint = Color(0xFFFBBF24),
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Column {
                            Text(
                                text = "${settings.energyLevel}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = palette.textPrimary,
                            )
                            Text(
                                text = if (settings.show3dCharacter) "Energy" else "Orb",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary,
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(
                        onClick = onToggleMayaEyes,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (mayaEyesEnabled) palette.primary.copy(alpha = 0.22f)
                                else palette.surface.copy(alpha = 0.65f)
                            )
                            .border(
                                1.dp,
                                if (mayaEyesEnabled) palette.primary else palette.border.copy(alpha = 0.45f),
                                CircleShape,
                            )
                            .testTag("home_maya_eyes_toggle"),
                    ) {
                        Icon(
                            imageVector = if (mayaEyesEnabled) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = stringResource(R.string.cd_maya_eyes),
                            tint = if (mayaEyesEnabled) palette.primary else palette.textSecondary,
                            modifier = Modifier.size(19.dp),
                        )
                    }

                    IconButton(
                        onClick = onToggleTts,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(palette.surface.copy(alpha = 0.65f))
                            .testTag("home_tts_toggle"),
                    ) {
                        Icon(
                            imageVector = if (settings.ttsEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                            contentDescription = stringResource(R.string.cd_speak_text),
                            tint = if (settings.ttsEnabled) palette.primary else palette.disabled,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }
        }

        if (mayaEyesEnabled && mayaEyesController != null && !liveCodeState.isActive) {
            MayaEyesPipCard(
                controller = mayaEyesController,
                useFrontCamera = mayaEyesFrontCamera,
                onFlipCamera = onFlipMayaEyes,
                onClose = onToggleMayaEyes,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 122.dp, end = 16.dp),
            )
        }

        // 2B. TOP FLOATING WAKE PHRASE BANNER ("Hey Maya · Wake phrase sun li")
        AnimatedVisibility(
            visible = !wakeBannerText.isNullOrBlank(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 6.dp, start = 14.dp, end = 14.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.surface.copy(alpha = 0.94f))
                    .border(1.dp, palette.primary.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(palette.primary.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "M",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = palette.primary,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Hey Maya",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = wakeBannerText.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                SpeakingMiniEqualizer(activeColor = palette.primary, isSpeaking = true)
            }
        }

        // 3. BOTTOM FLOATING DOCK
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.45f to Color.Transparent,
                        0.75f to palette.background.copy(alpha = 0.72f),
                        1.0f to palette.background.copy(alpha = 0.94f),
                    )
                )
                .padding(horizontal = 14.dp)
                .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val showMissingOfflineSetup = pocketTtsHindiStatus.contains("Missing", ignoreCase = true) &&
                (cloudTtsStatus.contains("Add ELEVENLABS", ignoreCase = true) ||
                    cloudTtsStatus.contains("Not set", ignoreCase = true) ||
                    voiceState is VoiceUiState.Error)
            if (modelDownloadState is ModelDownloadState.Downloading) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surface.copy(alpha = 0.90f))
                        .border(1.dp, palette.primary.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .clickable { onNavigate(MayaRoutes.SETTINGS_VOICE) }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("home_voice_download_card"),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (modelDownloadState.totalBytes > 0L) {
                            "Downloading Hindi voice (${modelDownloadState.fileName}) · ${modelDownloadState.progressPercent}%"
                        } else {
                            "Downloading Hindi voice (${modelDownloadState.fileName})…"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (modelDownloadState.totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { (modelDownloadState.progressPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            } else if (voiceState is VoiceUiState.Error || showMissingOfflineSetup) {
                val bannerText = when {
                    voiceState is VoiceUiState.Error -> voiceState.message
                    else -> "Offline Hindi voice models (~182 MB) needed"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surface.copy(alpha = 0.90f))
                        .border(1.dp, palette.warning.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .clickable { onNavigate(MayaRoutes.SETTINGS_VOICE) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("home_voice_error_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = bannerText,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.warning,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (pocketTtsHindiStatus.contains("Missing", ignoreCase = true) ||
                        bannerText.contains("Missing", ignoreCase = true) ||
                        bannerText.contains("Downloading", ignoreCase = true)
                    ) {
                        TextButton(
                            onClick = onDownloadPocketHindiModels,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("home_download_pocket_tts_btn"),
                        ) {
                            Text(
                                text = "Download",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = palette.primary,
                            )
                        }
                    }
                }
            }

            val liveUserSpeech = when {
                voiceState is VoiceUiState.Listening && voiceState.partialText.isNotBlank() -> voiceState.partialText
                else -> lastUserCaption
            }
            val mayaCaption = when (aiState) {
                is AiTaskState.Loading -> "Soch rahi hoon..."
                is AiTaskState.Streaming -> aiState.text
                is AiTaskState.Success -> aiState.text
                is AiTaskState.Error -> aiState.message
                else -> ""
            }
            val showCaptionCard = mayaCaption.isNotBlank() || liveUserSpeech.isNotBlank()

            AnimatedVisibility(visible = showCaptionCard) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surface.copy(alpha = 0.78f))
                        .border(1.dp, palette.primary.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
                        .clickable { onOpenChat() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = palette.primary, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = when {
                            aiState is AiTaskState.Error -> mayaCaption
                            mayaCaption.isNotBlank() -> mayaCaption
                            else -> "YOU: $liveUserSpeech"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = if (aiState is AiTaskState.Error) palette.error else palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismissReply, modifier = Modifier.size(22.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = palette.textSecondary, modifier = Modifier.size(14.dp))
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MayaPill(
                    text = if (settings.voiceOnlyMode) "Call ON" else "Voice Call",
                    selected = settings.voiceOnlyMode,
                    onClick = { onToggleVoiceOnlyMode(!settings.voiceOnlyMode) },
                    modifier = Modifier.testTag("home_voice_only_toggle"),
                    leadingContent = {
                        if (settings.voiceOnlyMode) {
                            SpeakingMiniEqualizer(
                                activeColor = palette.primary,
                                isSpeaking = orbMode == OrbVisualMode.SPEAKING || orbMode == OrbVisualMode.LISTENING,
                            )
                        } else {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp), tint = palette.primary)
                        }
                    },
                )
                quickPills.forEach { pill ->
                    MayaPill(
                        text = pill.label,
                        selected = false,
                        onClick = {
                            if (pill.route != null) {
                                onNavigate(pill.route)
                            } else if (pill.prompt != null) {
                                onAskPrompt(pill.prompt)
                            }
                        },
                        modifier = Modifier.testTag("home_qa_${pill.label.lowercase().replace(" ", "_")}"),
                        leadingContent = {
                            Icon(pill.icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = palette.primary)
                        },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MayaCard(
                    modifier = Modifier.weight(1f).testTag("home_widget_mausam"),
                    cornerRadiusDp = 18f,
                    contentPadding = 10.dp,
                    onClick = {
                        val cityPart = if (settings.userCity.isNotBlank()) " in ${settings.userCity}" else ""
                        onAskPrompt("Give me a quick cheerful weather & day-planning tip$cityPart in 2 Hinglish lines.")
                    },
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.WbSunny, contentDescription = null, tint = Color(0xFFFBBF24), modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Mausam", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = if (settings.userCity.isNotBlank()) settings.userCity else "18°",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text("Clear · 73%", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary, maxLines = 1)
                    }
                }

                MayaCard(
                    modifier = Modifier.weight(1f).testTag("home_widget_aaj"),
                    cornerRadiusDp = 18f,
                    contentPadding = 10.dp,
                    onClick = { onNavigate(MayaRoutes.MAYA_HOME) },
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.CalendarToday, contentDescription = null, tint = palette.primary, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Aaj", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(dayNum, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                        Text(dayMonth, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary, maxLines = 1)
                    }
                }

                MayaCard(
                    modifier = Modifier.weight(1f).testTag("home_widget_mood"),
                    cornerRadiusDp = 18f,
                    contentPadding = 10.dp,
                    onClick = onCycleMood,
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Favorite, contentDescription = null, tint = Color(0xFFF472B6), modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Mood", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = moodDisplay.first,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(moodDisplay.second, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary, maxLines = 1)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = quickInput,
                    onValueChange = { quickInput = it },
                    modifier = Modifier.weight(1f).testTag("home_quick_input"),
                    placeholder = { Text("Maya se kuch bhi poochho…") },
                    leadingIcon = {
                        IconButton(onClick = onOrbClick, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.Mic, contentDescription = stringResource(R.string.cd_mic_orb), tint = palette.primary, modifier = Modifier.size(20.dp))
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (quickInput.isNotBlank()) {
                                val q = quickInput.trim()
                                quickInput = ""
                                onAskPrompt(q)
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = palette.surface.copy(alpha = 0.88f),
                        unfocusedContainerColor = palette.surface.copy(alpha = 0.78f),
                        focusedBorderColor = palette.primary,
                        unfocusedBorderColor = palette.border,
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                    ),
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        if (quickInput.isNotBlank()) {
                            val q = quickInput.trim()
                            quickInput = ""
                            onAskPrompt(q)
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(palette.surface.copy(alpha = 0.9f))
                        .border(1.dp, palette.border, CircleShape)
                        .testTag("home_quick_send"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = stringResource(R.string.cd_send_message),
                        tint = palette.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeakingMiniEqualizer(
    activeColor: Color,
    isSpeaking: Boolean,
) {
    val inf = rememberInfiniteTransition(label = "eq")
    val phaseState = inf.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(if (isSpeaking) 450 else 900, easing = LinearEasing)),
        label = "eq_p",
    )
    Canvas(modifier = Modifier.width(18.dp).height(14.dp)) {
        val phase = phaseState.value
        val barCount = 4
        val barW = size.width / 7f
        for (i in 0 until barCount) {
            val amp = 0.32f + 0.68f * abs(sin(phase + i * 1.1f))
            val barH = size.height * amp
            drawRoundRect(
                color = activeColor,
                topLeft = Offset(i * barW * 1.8f, (size.height - barH) / 2f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}
