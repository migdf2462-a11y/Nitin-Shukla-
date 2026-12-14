package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Emergency
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.prefs.MayaUserSettings
import com.example.data.voice.ElevenLabsGirlVoices
import com.example.data.voice.SesameCsmColabHelper
import com.example.data.voice.VoiceQuotaStats
import com.example.ui.MayaRoutes
import com.example.ui.theme.LocalMayaTheme
import com.example.ui.theme.MayaCard
import com.example.ui.theme.MayaCornerStyle
import com.example.ui.theme.MayaFontStyle
import com.example.ui.theme.MayaPalettes
import com.example.ui.theme.MayaPill
import com.example.ui.theme.MayaPrimaryButton
import com.example.ui.theme.MayaSurfaceStyle
import com.example.ui.theme.MayaTextScale
import com.example.voice.offline.ModelDownloadState
import kotlinx.coroutines.launch

private data class SettingsEntry(
    val route: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
)

@Composable
fun SettingsHubScreen(
    settings: MayaUserSettings,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    val entries = remember {
        listOf(
            SettingsEntry(MayaRoutes.SETTINGS_THEME, "Theme & Palettes", "9 color palettes, Clay / Soft / Glass / Flat, fonts & corners", Icons.Rounded.Palette),
            SettingsEntry(MayaRoutes.SETTINGS_APPEARANCE, "Appearance & 3D Maya", "3D companion girl toggle, Orb HUD style, color & avatars", Icons.Rounded.ColorLens),
            SettingsEntry(MayaRoutes.GOD_MODE, "God Mode (Agentic)", "Autonomous multi-step task planner & Docs auto-saver", Icons.Rounded.Bolt),
            SettingsEntry(MayaRoutes.VOICE_GUARDIAN, "Voice Guardian", "Trigger keyword watch, check-in timer & instant SOS alert", Icons.Rounded.Security),
            SettingsEntry(MayaRoutes.WALLPAPER_MODE, "Wallpaper Mode", "Fullscreen companion standby or set device home wallpaper", Icons.Rounded.Wallpaper),
            SettingsEntry(MayaRoutes.SETTINGS_MAYA, "Maya Persona & Language", "Switch Maya, Jarvis, Friday, Venom, language & mood", Icons.Rounded.AutoAwesome),
            SettingsEntry(MayaRoutes.SETTINGS_VOICE, "Voice Engine (11Labs Dual)", "ElevenLabs 2-key auto-switch girl voices & MP3 cache", Icons.Rounded.RecordVoiceOver),
            SettingsEntry(MayaRoutes.SETTINGS_PERSONAL, "About You & Profile", "Your name, city, and personal assistant context", Icons.Rounded.Person),
            SettingsEntry(MayaRoutes.SETTINGS_BEHAVIOUR, "Behaviour & Battery", "Typing haptics, lightweight mode, sub-agent defaults", Icons.Rounded.Tune),
            SettingsEntry(MayaRoutes.SETTINGS_BACKUP, "Backup & Restore", "Export or import all memories, notes, rules, and theme as JSON", Icons.Rounded.Backup),
            SettingsEntry(MayaRoutes.SETTINGS_APP_LOCK, "App Lock & Biometrics", "Protect Maya with PIN or device biometrics", Icons.Rounded.Lock),
            SettingsEntry(MayaRoutes.SETTINGS_SOS, "Emergency SOS", "Quick emergency contact & SOS message trigger", Icons.Rounded.Emergency),
            SettingsEntry(MayaRoutes.PERMISSIONS, "Permissions & Privacy", "Manage Camera, Mic & Notification permissions", Icons.Rounded.Security),
        )
    }
    val filtered = remember(query) {
        if (query.isBlank()) entries else entries.filter {
            it.title.contains(query, ignoreCase = true) || it.subtitle.contains(query, ignoreCase = true)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search settings…") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth().testTag("settings_search_input"),
        )

        MayaCard(modifier = Modifier.fillMaxWidth(), elevated = true) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = LocalMayaTheme.current.palette.success)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("All Maya Features Unlocked", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "Active: ${MayaPalettes.byKey(settings.paletteKey).label} · ${settings.persona.replaceFirstChar { it.uppercase() }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalMayaTheme.current.palette.textSecondary,
                    )
                }
            }
        }

        filtered.forEach { item ->
            MayaCard(
                modifier = Modifier.fillMaxWidth().testTag("settings_item_${item.route}"),
                onClick = { onNavigate(item.route) },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(item.icon, contentDescription = null, tint = LocalMayaTheme.current.palette.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = LocalMayaTheme.current.palette.textSecondary)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = LocalMayaTheme.current.palette.textSecondary)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsThemeScreen(
    settings: MayaUserSettings,
    onSelectPalette: (String) -> Unit,
    onSelectSurface: (String) -> Unit,
    onSelectCorners: (String) -> Unit,
    onSelectFont: (String) -> Unit,
    onSelectScale: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Color Palette", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        MayaPalettes.All.forEach { item ->
            val selected = item.key == settings.paletteKey
            MayaCard(
                modifier = Modifier.fillMaxWidth().testTag("theme_palette_${item.key}"),
                elevated = selected,
                accentGlow = if (selected) item.primary else null,
                onClick = { onSelectPalette(item.key) },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(item.background)
                            .border(3.dp, item.primary, CircleShape),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(item.blurb, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                    }
                    if (selected) Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = palette.primary)
                }
            }
        }

        Text("Surface Style", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MayaSurfaceStyle.entries.forEach { s ->
                MayaPill(s.label, s.key == settings.surfaceStyleKey, { onSelectSurface(s.key) }, Modifier.testTag("theme_surface_${s.key}"))
            }
        }

        Text("Corner Radius", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MayaCornerStyle.entries.forEach { c ->
                MayaPill(c.label, c.key == settings.cornerStyleKey, { onSelectCorners(c.key) })
            }
        }

        Text("Font Family", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MayaFontStyle.entries.forEach { f ->
                MayaPill(f.label, f.key == settings.fontStyleKey, { onSelectFont(f.key) })
            }
        }

        Text("Text Scale", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MayaTextScale.entries.forEach { ts ->
                MayaPill(ts.label, ts.key == settings.textScaleKey, { onSelectScale(ts.key) })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsAppearanceScreen(
    settings: MayaUserSettings,
    onUpdateOrb: (style: String?, hue: String?, size: Float?, rays: Boolean?, showAvatar: Boolean?, avatarName: String?, show3dCharacter: Boolean?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val orbStyles = listOf(
        "maya_2047" to "Maya 2047",
        "nova_hud" to "Maya Nova",
        "neural_core" to "J.A.R.V.I.S.",
        "friday" to "F.R.I.D.A.Y.",
        "shard" to "Ultron",
        "liquid_core" to "Liquid Core",
        "particle_swarm" to "Particle Swarm",
    )
    val hueThemes = listOf("persona", "cyan", "blue", "gold", "orange", "violet", "pink", "green", "red")
    val avatars = listOf(
        "agent_technologist", "agent_woman_technologist", "agent_robot", "agent_astronaut",
        "agent_ninja", "agent_scientist", "agent_person_mage", "agent_person_superhero",
        "agent_cat_with_wry_smile", "agent_brain", "agent_alien", "agent_artist",
    )

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MayaCard(modifier = Modifier.fillMaxWidth(), elevated = true) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Show 3D Companion Girl on Home", fontWeight = FontWeight.Bold)
                    Text("Full-body animated Maya girl centerpiece (turn off for Energy Orb)", style = MaterialTheme.typography.bodySmall, color = LocalMayaTheme.current.palette.textSecondary)
                }
                Switch(checked = settings.show3dCharacter, onCheckedChange = { onUpdateOrb(null, null, null, null, null, null, it) })
            }
        }

        Text("Orb Style", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            orbStyles.forEach { (key, label) ->
                MayaPill(label, settings.orbStyle == key, { onUpdateOrb(key, null, null, null, null, null, null) })
            }
        }

        Text("Orb Color", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            hueThemes.forEach { h ->
                MayaPill(h.replaceFirstChar { it.uppercase() }, settings.orbHueTheme == h, { onUpdateOrb(null, h, null, null, null, null, null) })
            }
        }

        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Orb Size (${(settings.orbSizeScale * 100).toInt()}%)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Slider(
                    value = settings.orbSizeScale,
                    onValueChange = { onUpdateOrb(null, null, it, null, null, null, null) },
                    valueRange = 0.75f..1.25f,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Spotlight Particles & Rays")
                    Switch(checked = settings.showOrbRays, onCheckedChange = { onUpdateOrb(null, null, null, it, null, null, null) })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Show Character Avatar inside Orb")
                    Switch(checked = settings.showCharacterAvatar, onCheckedChange = { onUpdateOrb(null, null, null, null, it, null, null) })
                }
            }
        }

        if (settings.showCharacterAvatar) {
            Text("Choose Character Avatar", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                avatars.forEach { name ->
                    val resId = context.resources.getIdentifier(name, "drawable", context.packageName)
                    if (resId != 0) {
                        val selected = settings.avatarDrawableName == name
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .border(if (selected) 3.dp else 1.dp, if (selected) LocalMayaTheme.current.palette.primary else LocalMayaTheme.current.palette.border, CircleShape)
                                .clickable { onUpdateOrb(null, null, null, null, true, name, null) }
                                .padding(4.dp),
                        ) {
                            Image(
                                painter = painterResource(resId),
                                contentDescription = name,
                                modifier = Modifier.fillMaxSize().clip(CircleShape),
                                contentScale = ContentScale.Crop,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsMayaScreen(
    settings: MayaUserSettings,
    onUpdatePersona: (persona: String?, language: String?, mood: String?, partnerMode: Boolean?) -> Unit,
    onToggleProactiveCompanion: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("AI Persona", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("maya" to "Maya", "jarvis" to "J.A.R.V.I.S.", "friday" to "F.R.I.D.A.Y.", "venom" to "Venom").forEach { (k, label) ->
                MayaPill(label, settings.persona == k, { onUpdatePersona(k, null, null, null) })
            }
        }

        Text("Language", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("hinglish" to "Hinglish", "hindi" to "Hindi", "english" to "English").forEach { (k, label) ->
                MayaPill(label, settings.language == k, { onUpdatePersona(null, k, null, null) })
            }
        }

        Text("Current Mood", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("happy" to "Happy", "warm" to "Warm", "sulky" to "Playful", "annoyed" to "Crisp").forEach { (k, label) ->
                MayaPill(label, settings.mood == k, { onUpdatePersona(null, null, k, null) })
            }
        }

        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Companion Closeness Mode", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("Warmer, affectionate personal banter", style = MaterialTheme.typography.bodySmall, color = LocalMayaTheme.current.palette.textSecondary)
                }
                Switch(checked = settings.partnerMode, onCheckedChange = { onUpdatePersona(null, null, null, it) })
            }
        }

        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Proactive GF Check-Ins (Tokna)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "Camera ya apps kholne, ya phone unlock karne par Maya khud poochhegi 'kaha ja rahe ho / kya kar rahe ho'",
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalMayaTheme.current.palette.textSecondary,
                    )
                }
                Switch(
                    checked = settings.proactiveCompanionCheckIn,
                    onCheckedChange = onToggleProactiveCompanion,
                    modifier = Modifier.testTag("settings_proactive_companion_switch"),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsVoiceScreen(
    settings: MayaUserSettings,
    cloudTtsStatus: String = "",
    pocketTtsHindiStatus: String = "",
    modelDownloadState: ModelDownloadState = ModelDownloadState.Idle,
    voiceQuotaStats: VoiceQuotaStats = VoiceQuotaStats(),
    onUpdateVoice: (ttsEnabled: Boolean?, autoSpeak: Boolean?, voicePreset: String?, quotaSaverEnabled: Boolean?) -> Unit,
    onUpdateCsmServer: (enabled: Boolean?, serverUrl: String?) -> Unit = { _, _ -> },
    onDownloadOfflineHindi: () -> Unit = {},
    onTestOfflineHindi: (String) -> Unit = {},
    onTestVoice: (String) -> Unit,
    onRefreshVoice: () -> Unit = {},
    onClearVoiceCache: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val palette = LocalMayaTheme.current.palette
    val voicePresets = ElevenLabsGirlVoices.All
    var csmUrlInput by remember(settings.customCsmServerUrl) { mutableStateOf(settings.customCsmServerUrl) }
    val isCloudHealthy = cloudTtsStatus.startsWith("ElevenLabs Active") ||
        cloudTtsStatus.startsWith("ElevenLabs Cached") ||
        cloudTtsStatus.startsWith("ElevenLabs Auto-Switched") ||
        cloudTtsStatus.contains("Indian Voice") ||
        cloudTtsStatus.startsWith("CSM-1B Hindi Active") ||
        cloudTtsStatus.startsWith("CSM-1B Cached") ||
        cloudTtsStatus.startsWith("Ready") ||
        cloudTtsStatus.isBlank()

    fun formatKeySlotLabel(slot: Int, configured: Boolean, exhausted: Boolean, rem: Int?): String {
        val activeTag = if (voiceQuotaStats.activeKeySlot == slot && configured && !exhausted) " · ACTIVE" else ""
        return when {
            !configured -> "Key $slot: Not set in Secrets"
            exhausted -> "Key $slot: Credits empty (Auto-switched)"
            rem != null -> "Key $slot: $rem chars left$activeTag"
            else -> "Key $slot: Ready$activeTag"
        }
    }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MayaCard(modifier = Modifier.fillMaxWidth(), elevated = true) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("100% ElevenLabs Dual-Key · Hindi Girl Voice", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    text = "Status: ${cloudTtsStatus.ifBlank { "Ready · ElevenLabs Dual-Key (Key 1 → Key 2)" }}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isCloudHealthy) palette.success else palette.warning,
                )
                if (cloudTtsStatus.contains("Free", ignoreCase = true)) {
                    Text(
                        text = "Tip: Add 'Anika' or 'Monika' to your ElevenLabs 'My Voices' for custom library timbre — otherwise Maya uses ElevenLabs Hindi Flash v2.5 automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.primary,
                    )
                }
                Text(
                    text = "${formatKeySlotLabel(1, voiceQuotaStats.key1Configured, voiceQuotaStats.key1Exhausted, voiceQuotaStats.key1RemainingChars)}\n" +
                        formatKeySlotLabel(2, voiceQuotaStats.key2Configured, voiceQuotaStats.key2Exhausted, voiceQuotaStats.key2RemainingChars),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Credit Saver & Permanent MP3 Cache", fontWeight = FontWeight.Bold)
                        Text(
                            "Auto-switches Key 1 → Key 2 with the exact same girl voice when credits run out, and caches MP3 clips so repeats cost 0 credits",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    }
                    Switch(
                        checked = settings.quotaSaverEnabled,
                        onCheckedChange = { onUpdateVoice(null, null, null, it) },
                        modifier = Modifier.testTag("voice_quota_shield_switch"),
                    )
                }

                Text(
                    text = "Today: ${voiceQuotaStats.todayCloudCalls}/${voiceQuotaStats.dailySoftCap} calls · " +
                        "${voiceQuotaStats.cacheHitsSaved} cached plays · ${voiceQuotaStats.cachedClipsCount} saved MP3 clips",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.primary,
                )

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MayaPill(
                        text = "Refresh Credits & Reset Switch",
                        selected = !isCloudHealthy,
                        onClick = onRefreshVoice,
                        modifier = Modifier.testTag("voice_retry_cloud_btn"),
                    )
                    if (voiceQuotaStats.cachedClipsCount > 0) {
                        MayaPill(
                            text = "Clear Voice Cache (${voiceQuotaStats.cachedClipsCount})",
                            selected = false,
                            onClick = onClearVoiceCache,
                            modifier = Modifier.testTag("voice_clear_cache_btn"),
                        )
                    }
                }

                Text("Hindi Indian Girl Voices (Anika Default · Key 1 & Key 2)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    voicePresets.forEach { preset ->
                        MayaPill(
                            text = preset.label,
                            selected = settings.voicePreset.equals(preset.key, ignoreCase = true),
                            onClick = {
                                onUpdateVoice(null, null, preset.key, null)
                            },
                            modifier = Modifier.testTag("voice_preset_${preset.key}"),
                        )
                    }
                }
            }
        }

        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Enable Voice Output", fontWeight = FontWeight.Bold)
                    Switch(checked = settings.ttsEnabled, onCheckedChange = { onUpdateVoice(it, null, null, null) })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Auto-Speak Replies", fontWeight = FontWeight.Bold)
                    Switch(checked = settings.autoSpeakReplies, onCheckedChange = { onUpdateVoice(null, it, null, null) })
                }
            }
        }

        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Sesame CSM-1B · Hindi Colab Voice", fontWeight = FontWeight.Bold)
                        Text(
                            "Run your Hindi CSM-1B voice on free Google Colab T4 GPU, listen there first, then paste the Cloudflare URL below",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    }
                    Switch(
                        checked = settings.useCustomCsmVoice,
                        onCheckedChange = { enabled ->
                            if (enabled && SesameCsmColabHelper.normalizeEndpointUrl(csmUrlInput) == null) {
                                Toast.makeText(context, "Paste a valid Colab server URL first", Toast.LENGTH_SHORT).show()
                            } else {
                                onUpdateCsmServer(enabled, csmUrlInput.trim())
                            }
                        },
                        modifier = Modifier.testTag("csm_custom_voice_switch"),
                    )
                }

                OutlinedTextField(
                    value = csmUrlInput,
                    onValueChange = { csmUrlInput = it },
                    label = { Text("Colab CSM-1B URL (https://...trycloudflare.com)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("csm_server_url_input"),
                )

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MayaPill(
                        text = "Save & Activate CSM-1B",
                        selected = settings.useCustomCsmVoice,
                        onClick = {
                            val normalized = SesameCsmColabHelper.normalizeEndpointUrl(csmUrlInput)
                            if (normalized == null) {
                                Toast.makeText(context, "Enter a valid https:// URL from Colab", Toast.LENGTH_SHORT).show()
                            } else {
                                onUpdateCsmServer(true, csmUrlInput.trim())
                                Toast.makeText(context, "CSM-1B Hindi server connected!", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.testTag("csm_save_url_btn"),
                    )
                    MayaPill(
                        text = "Copy Hindi Colab Cell",
                        selected = false,
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(
                                ClipData.newPlainText("Maya Hindi CSM-1B Colab", SesameCsmColabHelper.HINDI_COLAB_SERVER_SCRIPT),
                            )
                            Toast.makeText(context, "Copied! Paste in Colab cell to hear & connect Hindi CSM-1B", Toast.LENGTH_LONG).show()
                        },
                        modifier = Modifier.testTag("csm_copy_colab_script_btn"),
                    )
                    MayaPill(
                        text = "Open Unsloth Colab",
                        selected = false,
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SesameCsmColabHelper.UNSLOTH_COLAB_URL)))
                            }
                        },
                        modifier = Modifier.testTag("csm_open_colab_btn"),
                    )
                }
            }
        }

        MayaCard(modifier = Modifier.fillMaxWidth(), elevated = true) {
            val isOfflineReady = pocketTtsHindiStatus.startsWith("Ready", ignoreCase = true) ||
                pocketTtsHindiStatus.startsWith("Pocket TTS Hindi Active", ignoreCase = true) ||
                pocketTtsHindiStatus.startsWith("Pocket TTS Hindi Cached", ignoreCase = true) ||
                pocketTtsHindiStatus.contains("Synthesizing", ignoreCase = true)
            val isDownloading = modelDownloadState is ModelDownloadState.Downloading
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Offline Hindi Engine · Pocket TTS INT8 (Maya)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    text = pocketTtsHindiStatus.ifBlank { "Checking Pocket TTS Hindi offline bundle…" },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isOfflineReady) palette.success else palette.warning,
                )
                if (modelDownloadState is ModelDownloadState.Downloading) {
                    val progress = (modelDownloadState.progressPercent / 100f).coerceIn(0f, 1f)
                    if (modelDownloadState.totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().testTag("pocket_tts_download_progress"),
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().testTag("pocket_tts_download_progress"),
                        )
                    }
                    Text(
                        text = "Downloading ${modelDownloadState.fileName} (${modelDownloadState.progressPercent}%)",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.primary,
                    )
                } else if (modelDownloadState is ModelDownloadState.Failed) {
                    Text(
                        text = modelDownloadState.error,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.error,
                    )
                }
                if (!isOfflineReady && !isDownloading) {
                    MayaPrimaryButton(
                        text = "Download Offline Hindi Models (~182 MB)",
                        onClick = onDownloadOfflineHindi,
                        modifier = Modifier.fillMaxWidth().testTag("download_pocket_tts_hindi_btn"),
                    )
                }
                OutlinedButton(
                    onClick = {
                        onTestOfflineHindi("नमस्ते! मैं माया हूँ, अब मेरी असली हिंदी आवाज़ ऑफलाइन भी सुनाई दे रही है।")
                    },
                    modifier = Modifier.fillMaxWidth().testTag("test_offline_pocket_hindi_btn"),
                ) {
                    Text("Test Offline Pocket TTS Hindi (AudioTrack)")
                }
            }
        }

        MayaPrimaryButton(
            text = "Test Cute Indian Girl Voice (Hinglish)",
            onClick = {
                onTestVoice("Arre suno na! Main Maya bol rahi hoon... ab meri yeh cute Indian aawaz tumhe kaisi lag rahi hai?")
            },
            modifier = Modifier.fillMaxWidth().testTag("test_maya_voice_btn"),
        )
        OutlinedButton(
            onClick = {
                onTestVoice("अरे सुनो ना! मैं माया बोल रही हूँ... अब मेरी ये प्यारी इंडियन आवाज़ तुम्हें कैसी लग रही है?")
            },
            modifier = Modifier.fillMaxWidth().testTag("test_maya_hindi_voice_btn"),
        ) {
            Text("Test Pure Hindi Cute Girl Sample")
        }
    }
}

@Composable
fun SettingsPersonalScreen(
    settings: MayaUserSettings,
    onSaveProfile: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var name by remember(settings.userName) { mutableStateOf(settings.userName) }
    var city by remember(settings.userCity) { mutableStateOf(settings.userCity) }
    Column(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Your Name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = city, onValueChange = { city = it }, label = { Text("City / Timezone Context") }, modifier = Modifier.fillMaxWidth())
                MayaPrimaryButton(
                    text = "Save Profile",
                    onClick = {
                        onSaveProfile(name.trim(), city.trim())
                        Toast.makeText(context, "Saved profile", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
fun SettingsBehaviourScreen(
    settings: MayaUserSettings,
    onUpdateBehaviour: (Boolean?, Boolean?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Tactile Haptics", fontWeight = FontWeight.Bold)
                    Switch(checked = settings.typingHaptics, onCheckedChange = { onUpdateBehaviour(it, null) })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.BatterySaver, contentDescription = null, tint = LocalMayaTheme.current.palette.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Battery Saver Mode", fontWeight = FontWeight.Bold)
                    }
                    Switch(checked = settings.batterySaverMode, onCheckedChange = { onUpdateBehaviour(null, it) })
                }
            }
        }
    }
}

@Composable
fun SettingsBackupScreen(
    onExportJson: suspend () -> String,
    onImportJson: suspend (String) -> Result<Int>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var lastJsonPreview by remember { mutableStateOf("") }

    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            scope.launch {
                val json = onExportJson()
                lastJsonPreview = json
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                }
                Toast.makeText(context, "Backup exported!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val raw = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                }.getOrNull().orEmpty()
                if (raw.isNotBlank()) {
                    val res = onImportJson(raw)
                    res.onSuccess { count ->
                        Toast.makeText(context, "Restored $count items!", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.localizedMessage ?: "Invalid backup JSON", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    Column(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Full Local Backup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Export or restore all Maya memories, documents, rules, persona, and theme configuration as a JSON file.",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalMayaTheme.current.palette.textSecondary,
                )
                MayaPrimaryButton(
                    text = "Export Backup (.json)",
                    onClick = { createDoc.launch("maya_backup_${System.currentTimeMillis()}.json") },
                    modifier = Modifier.fillMaxWidth().testTag("backup_export_btn"),
                )
                OutlinedButton(
                    onClick = { openDoc.launch(arrayOf("application/json", "text/*")) },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("backup_import_btn"),
                ) {
                    Text("Import Backup (.json)")
                }
            }
        }
        if (lastJsonPreview.isNotBlank()) {
            MayaCard(modifier = Modifier.fillMaxWidth()) {
                Text(lastJsonPreview.take(900), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun SettingsSafetyScreen(
    mode: String, // "app_lock", "sos", "permissions", "privacy", "about"
    settings: MayaUserSettings,
    onSaveAppLock: (Boolean, String) -> Unit,
    onSaveSos: (String, String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val palette = LocalMayaTheme.current.palette
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (mode) {
            "app_lock" -> {
                var enabled by remember(settings.appLockEnabled) { mutableStateOf(settings.appLockEnabled) }
                var pin by remember(settings.appLockPin) { mutableStateOf(settings.appLockPin) }
                MayaCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Enable PIN Lock on Launch", fontWeight = FontWeight.Bold)
                            Switch(checked = enabled, onCheckedChange = { enabled = it })
                        }
                        OutlinedTextField(
                            value = pin,
                            onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pin = it },
                            label = { Text("4–6 Digit PIN") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        MayaPrimaryButton(
                            text = "Save App Lock",
                            onClick = {
                                if (enabled && pin.length < 4) {
                                    Toast.makeText(context, "Enter at least 4 digits for PIN", Toast.LENGTH_SHORT).show()
                                } else {
                                    onSaveAppLock(enabled, pin)
                                    Toast.makeText(context, "App Lock updated", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            "sos" -> {
                var cName by remember(settings.sosContactName) { mutableStateOf(settings.sosContactName) }
                var cPhone by remember(settings.sosContactPhone) { mutableStateOf(settings.sosContactPhone) }
                var cMsg by remember(settings.sosMessage) { mutableStateOf(settings.sosMessage) }
                MayaCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(value = cName, onValueChange = { cName = it }, label = { Text("Emergency Contact Name") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = cPhone, onValueChange = { cPhone = it }, label = { Text("Phone Number") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = cMsg, onValueChange = { cMsg = it }, label = { Text("SOS Message") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                        MayaPrimaryButton(
                            text = "Save SOS Contact",
                            onClick = {
                                onSaveSos(cName.trim(), cPhone.trim(), cMsg.trim())
                                Toast.makeText(context, "SOS contact saved", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (cPhone.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    val sms = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$cPhone")).apply {
                                        putExtra("sms_body", cMsg)
                                    }
                                    context.startActivity(sms)
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Text("Compose Emergency SMS Now", color = palette.error)
                            }
                        }
                    }
                }
            }

            "permissions" -> {
                val micOk = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                val camOk = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                val callOk = if (Build.VERSION.SDK_INT >= 26) {
                    ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
                } else true
                val contactsOk = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
                val notifOk = if (Build.VERSION.SDK_INT >= 33) {
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                } else true

                val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
                MayaCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Microphone: ${if (micOk) "Granted" else "Not granted"}", fontWeight = FontWeight.SemiBold)
                        Text("Camera: ${if (camOk) "Granted" else "Not granted"}", fontWeight = FontWeight.SemiBold)
                        Text("Answer & Manage Calls: ${if (callOk) "Granted" else "Not granted"}", fontWeight = FontWeight.SemiBold)
                        Text("Contacts (Voice Dial): ${if (contactsOk) "Granted" else "Not granted"}", fontWeight = FontWeight.SemiBold)
                        Text("Notifications: ${if (notifOk) "Granted" else "Not granted"}", fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        MayaPrimaryButton(
                            text = "Request Runtime Permissions",
                            onClick = {
                                val perms = buildList {
                                    add(Manifest.permission.RECORD_AUDIO)
                                    add(Manifest.permission.CAMERA)
                                    add(Manifest.permission.CALL_PHONE)
                                    add(Manifest.permission.READ_PHONE_STATE)
                                    add(Manifest.permission.READ_CONTACTS)
                                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                                    add(Manifest.permission.ACCESS_COARSE_LOCATION)
                                    if (Build.VERSION.SDK_INT >= 26) add(Manifest.permission.ANSWER_PHONE_CALLS)
                                    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                                }.toTypedArray()
                                launcher.launch(perms)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedButton(
                            onClick = {
                                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) { Text("System App Info") }
                    }
                }
            }

            "privacy" -> {
                MayaCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Privacy & Local Data Guarantee", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "• Your chat history, memories, notes, rules, watchlist, and images are stored locally on your device using Android Room and DataStore.\n" +
                                "• AI prompts and scanned images are processed over encrypted Firebase AI Logic connections protected by Firebase App Check.\n" +
                                "• You can export or delete all chat and memory data at any time.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            else -> {
                MayaCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(painterResource(R.drawable.maya_logo), contentDescription = "Maya", modifier = Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)))
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text("Maya AI Assistant", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                                Text("v5.2.71 · The Hunter AI", style = MaterialTheme.typography.bodySmall, color = palette.primary)
                            }
                        }
                        Text(
                            "Full-featured Jetpack Compose companion featuring animated Orb UI, 9 Maya themes, Voice STT/TTS, Vision Scanner, Image Studio, Memories, Coding & Market tools, Games, and Automation Rules — with all features unlocked.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}
