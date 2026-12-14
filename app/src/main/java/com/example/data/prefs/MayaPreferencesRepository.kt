package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.voice.ElevenLabsGirlVoices
import com.example.ui.theme.MayaCornerStyle
import com.example.ui.theme.MayaFontStyle
import com.example.ui.theme.MayaPalettes
import com.example.ui.theme.MayaSurfaceStyle
import com.example.ui.theme.MayaTextScale
import com.example.ui.theme.MayaThemeTokens
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.mayaDataStore: DataStore<Preferences> by preferencesDataStore(name = "maya_preferences")

data class MayaUserSettings(
    val paletteKey: String = MayaPalettes.Default.key,
    val surfaceStyleKey: String = MayaSurfaceStyle.CLAY.key,
    val cornerStyleKey: String = MayaCornerStyle.ROUNDED.key,
    val fontStyleKey: String = MayaFontStyle.NUNITO.key,
    val textScaleKey: String = MayaTextScale.NORMAL.key,
    val orbStyle: String = "maya_2047",
    val orbHueTheme: String = "persona",
    val orbSizeScale: Float = 1.0f,
    val showOrbRays: Boolean = true,
    val show3dCharacter: Boolean = true,
    val showCharacterAvatar: Boolean = false,
    val avatarDrawableName: String = "agent_technologist",
    val persona: String = "maya", // maya, jarvis, friday, venom
    val language: String = "hinglish", // english, hindi, hinglish
    val mood: String = "warm", // happy, warm, sulky, annoyed
    val vibe: String = "Focused",
    val partnerMode: Boolean = true,
    val energyLevel: Int = 4,
    val godModeAutoSave: Boolean = true,
    val guardianWakePhrase: String = "bachao",
    val guardianCheckInMinutes: Int = 15,
    val wallpaperStyle: String = "character", // character, neon_night, orb
    val ttsEnabled: Boolean = true,
    val autoSpeakReplies: Boolean = true,
    val ttsRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val voicePreset: String = ElevenLabsGirlVoices.DEFAULT_KEY,
    val lockSameVoiceAlways: Boolean = false,
    val preferredLocalVoiceName: String = "",
    val quotaSaverEnabled: Boolean = true,
    val useCustomCsmVoice: Boolean = false,
    val customCsmServerUrl: String = "",
    val userName: String = "Nitin Shukla",
    val userCity: String = "",
    val sosContactName: String = "",
    val sosContactPhone: String = "",
    val sosMessage: String = "Emergency! Please check on me right away.",
    val appLockEnabled: Boolean = false,
    val appLockPin: String = "",
    val typingHaptics: Boolean = true,
    val batterySaverMode: Boolean = false,
    val backgroundControlEnabled: Boolean = true,
    val wakeWordEnabled: Boolean = true,
    val voiceOnlyMode: Boolean = false,
    val busyAutoAnswerCalls: Boolean = false,
    val autoLearnMemories: Boolean = true,
    val proactiveCompanionCheckIn: Boolean = true,
    val savedUnlockGestureJson: String = "",
    val savedUnlockPin: String = "",
    val lastPlayedSong: String = "",
    val detectedUserMood: String = "",
) {
    fun toThemeTokens(): MayaThemeTokens = MayaThemeTokens(
        palette = MayaPalettes.byKey(paletteKey),
        surfaceStyle = MayaSurfaceStyle.fromKey(surfaceStyleKey),
        cornerStyle = MayaCornerStyle.fromKey(cornerStyleKey),
        fontStyle = MayaFontStyle.fromKey(fontStyleKey),
        textScale = MayaTextScale.fromKey(textScaleKey),
    )
}

class MayaPreferencesRepository(context: Context) {
    private val dataStore = context.applicationContext.mayaDataStore

    private object Keys {
        val PALETTE = stringPreferencesKey("palette")
        val SURFACE = stringPreferencesKey("surface_style")
        val CORNERS = stringPreferencesKey("corners")
        val FONT = stringPreferencesKey("font")
        val TEXT_SCALE = stringPreferencesKey("text_scale")
        val ORB_STYLE = stringPreferencesKey("orb_style")
        val ORB_HUE = stringPreferencesKey("orb_hue")
        val ORB_SIZE = floatPreferencesKey("orb_size")
        val ORB_RAYS = booleanPreferencesKey("orb_rays")
        val SHOW_3D_CHARACTER = booleanPreferencesKey("show_3d_character")
        val SHOW_AVATAR = booleanPreferencesKey("show_avatar")
        val AVATAR_NAME = stringPreferencesKey("avatar_name")
        val PERSONA = stringPreferencesKey("persona")
        val LANGUAGE = stringPreferencesKey("language")
        val MOOD = stringPreferencesKey("mood")
        val VIBE = stringPreferencesKey("vibe")
        val PARTNER_MODE = booleanPreferencesKey("partner_mode")
        val GOD_MODE_AUTO_SAVE = booleanPreferencesKey("god_mode_auto_save")
        val GUARDIAN_PHRASE = stringPreferencesKey("guardian_phrase")
        val GUARDIAN_MINUTES = stringPreferencesKey("guardian_minutes")
        val WALLPAPER_STYLE = stringPreferencesKey("wallpaper_style")
        val TTS_ENABLED = booleanPreferencesKey("tts_enabled")
        val AUTO_SPEAK = booleanPreferencesKey("auto_speak")
        val TTS_RATE = floatPreferencesKey("tts_rate")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val VOICE_PRESET = stringPreferencesKey("voice_preset_hindi_girl_v6")
        val LOCK_SAME_VOICE = booleanPreferencesKey("lock_same_voice_v2")
        val PREFERRED_LOCAL_VOICE = stringPreferencesKey("preferred_local_voice")
        val QUOTA_SAVER_ENABLED = booleanPreferencesKey("quota_saver_enabled")
        val USE_CUSTOM_CSM_VOICE = booleanPreferencesKey("use_custom_csm_voice")
        val CUSTOM_CSM_SERVER_URL = stringPreferencesKey("custom_csm_server_url")
        val USER_NAME = stringPreferencesKey("user_name")
        val USER_CITY = stringPreferencesKey("user_city")
        val SOS_NAME = stringPreferencesKey("sos_name")
        val SOS_PHONE = stringPreferencesKey("sos_phone")
        val SOS_MSG = stringPreferencesKey("sos_msg")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val APP_LOCK_PIN = stringPreferencesKey("app_lock_pin")
        val TYPING_HAPTICS = booleanPreferencesKey("typing_haptics")
        val BATTERY_SAVER = booleanPreferencesKey("battery_saver")
        val BG_CONTROL_ENABLED = booleanPreferencesKey("bg_control_enabled_v2")
        val WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled_v2")
        val VOICE_ONLY_MODE = booleanPreferencesKey("voice_only_mode")
        val BUSY_AUTO_ANSWER_CALLS = booleanPreferencesKey("busy_auto_answer_calls")
        val AUTO_LEARN_MEMORIES = booleanPreferencesKey("auto_learn_memories")
        val PROACTIVE_COMPANION = booleanPreferencesKey("proactive_companion_check_in_v2")
        val SAVED_UNLOCK_GESTURE = stringPreferencesKey("saved_unlock_gesture")
        val SAVED_UNLOCK_PIN = stringPreferencesKey("saved_unlock_pin")
        val LAST_PLAYED_SONG = stringPreferencesKey("last_played_song")
        val DETECTED_USER_MOOD = stringPreferencesKey("detected_user_mood")
    }

    val settings: Flow<MayaUserSettings> = dataStore.data.map { prefs ->
        MayaUserSettings(
            paletteKey = prefs[Keys.PALETTE] ?: MayaPalettes.Default.key,
            surfaceStyleKey = prefs[Keys.SURFACE] ?: MayaSurfaceStyle.CLAY.key,
            cornerStyleKey = prefs[Keys.CORNERS] ?: MayaCornerStyle.ROUNDED.key,
            fontStyleKey = prefs[Keys.FONT] ?: MayaFontStyle.NUNITO.key,
            textScaleKey = prefs[Keys.TEXT_SCALE] ?: MayaTextScale.NORMAL.key,
            orbStyle = prefs[Keys.ORB_STYLE] ?: "maya_2047",
            orbHueTheme = prefs[Keys.ORB_HUE] ?: "persona",
            orbSizeScale = prefs[Keys.ORB_SIZE] ?: 1.0f,
            showOrbRays = prefs[Keys.ORB_RAYS] ?: true,
            show3dCharacter = prefs[Keys.SHOW_3D_CHARACTER] ?: true,
            showCharacterAvatar = prefs[Keys.SHOW_AVATAR] ?: false,
            avatarDrawableName = prefs[Keys.AVATAR_NAME] ?: "agent_technologist",
            persona = prefs[Keys.PERSONA] ?: "maya",
            language = prefs[Keys.LANGUAGE] ?: "hinglish",
            mood = prefs[Keys.MOOD] ?: "warm",
            vibe = prefs[Keys.VIBE] ?: "Focused",
            partnerMode = prefs[Keys.PARTNER_MODE] ?: true,
            godModeAutoSave = prefs[Keys.GOD_MODE_AUTO_SAVE] ?: true,
            guardianWakePhrase = prefs[Keys.GUARDIAN_PHRASE] ?: "bachao",
            guardianCheckInMinutes = prefs[Keys.GUARDIAN_MINUTES]?.toIntOrNull() ?: 15,
            wallpaperStyle = prefs[Keys.WALLPAPER_STYLE] ?: "character",
            ttsEnabled = prefs[Keys.TTS_ENABLED] ?: true,
            autoSpeakReplies = prefs[Keys.AUTO_SPEAK] ?: true,
            ttsRate = prefs[Keys.TTS_RATE] ?: 1.0f,
            ttsPitch = prefs[Keys.TTS_PITCH] ?: 1.0f,
            voicePreset = prefs[Keys.VOICE_PRESET] ?: ElevenLabsGirlVoices.DEFAULT_KEY,
            lockSameVoiceAlways = false,
            preferredLocalVoiceName = "",
            quotaSaverEnabled = prefs[Keys.QUOTA_SAVER_ENABLED] ?: true,
            useCustomCsmVoice = prefs[Keys.USE_CUSTOM_CSM_VOICE] ?: false,
            customCsmServerUrl = prefs[Keys.CUSTOM_CSM_SERVER_URL] ?: "",
            userName = prefs[Keys.USER_NAME]
                ?.takeUnless { it.isBlank() || it.equals("sumit", ignoreCase = true) }
                ?: "Nitin Shukla",
            userCity = prefs[Keys.USER_CITY] ?: "",
            sosContactName = prefs[Keys.SOS_NAME] ?: "",
            sosContactPhone = prefs[Keys.SOS_PHONE] ?: "",
            sosMessage = prefs[Keys.SOS_MSG] ?: "Emergency! Please check on me right away.",
            appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
            appLockPin = prefs[Keys.APP_LOCK_PIN] ?: "",
            typingHaptics = prefs[Keys.TYPING_HAPTICS] ?: true,
            batterySaverMode = prefs[Keys.BATTERY_SAVER] ?: false,
            backgroundControlEnabled = prefs[Keys.BG_CONTROL_ENABLED] ?: true,
            wakeWordEnabled = prefs[Keys.WAKE_WORD_ENABLED] ?: true,
            voiceOnlyMode = prefs[Keys.VOICE_ONLY_MODE] ?: false,
            busyAutoAnswerCalls = prefs[Keys.BUSY_AUTO_ANSWER_CALLS] ?: false,
            autoLearnMemories = prefs[Keys.AUTO_LEARN_MEMORIES] ?: true,
            proactiveCompanionCheckIn = prefs[Keys.PROACTIVE_COMPANION] ?: true,
            savedUnlockGestureJson = prefs[Keys.SAVED_UNLOCK_GESTURE] ?: "",
            savedUnlockPin = prefs[Keys.SAVED_UNLOCK_PIN] ?: "",
            lastPlayedSong = prefs[Keys.LAST_PLAYED_SONG] ?: "",
            detectedUserMood = prefs[Keys.DETECTED_USER_MOOD] ?: "",
        )
    }

    suspend fun updatePalette(key: String) = dataStore.edit { it[Keys.PALETTE] = key }
    suspend fun updateSurfaceStyle(key: String) = dataStore.edit { it[Keys.SURFACE] = key }
    suspend fun updateCornerStyle(key: String) = dataStore.edit { it[Keys.CORNERS] = key }
    suspend fun updateFontStyle(key: String) = dataStore.edit { it[Keys.FONT] = key }
    suspend fun updateTextScale(key: String) = dataStore.edit { it[Keys.TEXT_SCALE] = key }

    suspend fun updateOrb(
        style: String? = null,
        hue: String? = null,
        size: Float? = null,
        rays: Boolean? = null,
        showAvatar: Boolean? = null,
        avatarName: String? = null,
        show3dCharacter: Boolean? = null,
    ) = dataStore.edit { prefs ->
        style?.let { prefs[Keys.ORB_STYLE] = it }
        hue?.let { prefs[Keys.ORB_HUE] = it }
        size?.let { prefs[Keys.ORB_SIZE] = it }
        rays?.let { prefs[Keys.ORB_RAYS] = it }
        showAvatar?.let { prefs[Keys.SHOW_AVATAR] = it }
        avatarName?.let { prefs[Keys.AVATAR_NAME] = it }
        show3dCharacter?.let { prefs[Keys.SHOW_3D_CHARACTER] = it }
    }

    suspend fun updatePowerModes(
        godModeAutoSave: Boolean? = null,
        guardianPhrase: String? = null,
        guardianMinutes: Int? = null,
        wallpaperStyle: String? = null,
    ) = dataStore.edit { prefs ->
        godModeAutoSave?.let { prefs[Keys.GOD_MODE_AUTO_SAVE] = it }
        guardianPhrase?.let { prefs[Keys.GUARDIAN_PHRASE] = it }
        guardianMinutes?.let { prefs[Keys.GUARDIAN_MINUTES] = it.toString() }
        wallpaperStyle?.let { prefs[Keys.WALLPAPER_STYLE] = it }
    }

    suspend fun updatePersona(
        persona: String? = null,
        language: String? = null,
        mood: String? = null,
        vibe: String? = null,
        partnerMode: Boolean? = null,
    ) = dataStore.edit { prefs ->
        persona?.let { prefs[Keys.PERSONA] = it }
        language?.let { prefs[Keys.LANGUAGE] = it }
        mood?.let { prefs[Keys.MOOD] = it }
        vibe?.let { prefs[Keys.VIBE] = it }
        partnerMode?.let { prefs[Keys.PARTNER_MODE] = it }
    }

    suspend fun updateVoice(
        ttsEnabled: Boolean? = null,
        autoSpeak: Boolean? = null,
        rate: Float? = null,
        pitch: Float? = null,
        voicePreset: String? = null,
        lockSameVoiceAlways: Boolean? = null,
        preferredLocalVoiceName: String? = null,
        quotaSaverEnabled: Boolean? = null,
        useCustomCsmVoice: Boolean? = null,
        customCsmServerUrl: String? = null,
    ) = dataStore.edit { prefs ->
        ttsEnabled?.let { prefs[Keys.TTS_ENABLED] = it }
        autoSpeak?.let { prefs[Keys.AUTO_SPEAK] = it }
        rate?.let { prefs[Keys.TTS_RATE] = it }
        pitch?.let { prefs[Keys.TTS_PITCH] = it }
        voicePreset?.let { prefs[Keys.VOICE_PRESET] = it }
        lockSameVoiceAlways?.let { prefs[Keys.LOCK_SAME_VOICE] = it }
        preferredLocalVoiceName?.let { prefs[Keys.PREFERRED_LOCAL_VOICE] = it }
        quotaSaverEnabled?.let { prefs[Keys.QUOTA_SAVER_ENABLED] = it }
        useCustomCsmVoice?.let { prefs[Keys.USE_CUSTOM_CSM_VOICE] = it }
        customCsmServerUrl?.let { prefs[Keys.CUSTOM_CSM_SERVER_URL] = it.trim() }
    }

    suspend fun updateProfile(name: String, city: String) = dataStore.edit { prefs ->
        prefs[Keys.USER_NAME] = name
        prefs[Keys.USER_CITY] = city
    }

    suspend fun updateSos(name: String, phone: String, message: String) = dataStore.edit { prefs ->
        prefs[Keys.SOS_NAME] = name
        prefs[Keys.SOS_PHONE] = phone
        prefs[Keys.SOS_MSG] = message
    }

    suspend fun updateAppLock(enabled: Boolean, pin: String) = dataStore.edit { prefs ->
        prefs[Keys.APP_LOCK_ENABLED] = enabled
        prefs[Keys.APP_LOCK_PIN] = pin
    }

    suspend fun updateBehaviour(typingHaptics: Boolean? = null, batterySaver: Boolean? = null) =
        dataStore.edit { prefs ->
            typingHaptics?.let { prefs[Keys.TYPING_HAPTICS] = it }
            batterySaver?.let { prefs[Keys.BATTERY_SAVER] = it }
        }

    suspend fun updateBackgroundControl(enabled: Boolean) =
        dataStore.edit { prefs ->
            prefs[Keys.BG_CONTROL_ENABLED] = enabled
        }

    suspend fun updateWakeWordEnabled(enabled: Boolean) =
        dataStore.edit { prefs ->
            prefs[Keys.WAKE_WORD_ENABLED] = enabled
        }

    suspend fun updateVoiceOnlyMode(enabled: Boolean) =
        dataStore.edit { prefs ->
            prefs[Keys.VOICE_ONLY_MODE] = enabled
        }

    suspend fun updateBusyAutoAnswer(enabled: Boolean) =
        dataStore.edit { prefs ->
            prefs[Keys.BUSY_AUTO_ANSWER_CALLS] = enabled
        }

    suspend fun updateAutoLearnMemories(enabled: Boolean) =
        dataStore.edit { prefs ->
            prefs[Keys.AUTO_LEARN_MEMORIES] = enabled
        }

    suspend fun updateProactiveCompanionCheckIn(enabled: Boolean) =
        dataStore.edit { prefs ->
            prefs[Keys.PROACTIVE_COMPANION] = enabled
        }

    suspend fun updateSavedUnlockGesture(json: String) =
        dataStore.edit { prefs ->
            prefs[Keys.SAVED_UNLOCK_GESTURE] = json
        }

    suspend fun updateSavedUnlockPin(pin: String) =
        dataStore.edit { prefs ->
            prefs[Keys.SAVED_UNLOCK_PIN] = pin.filter { it.isDigit() }.take(12)
        }

    suspend fun updateLastPlayedSong(song: String) =
        dataStore.edit { prefs ->
            prefs[Keys.LAST_PLAYED_SONG] = song.trim()
        }

    suspend fun updateDetectedMood(mood: String) =
        dataStore.edit { prefs ->
            prefs[Keys.DETECTED_USER_MOOD] = mood.trim()
        }
}
