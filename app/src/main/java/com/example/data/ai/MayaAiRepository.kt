package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.local.ChatMessageEntity
import com.example.data.local.MemoryEntity
import com.example.data.prefs.MayaUserSettings
import com.example.security.ensureAppCheckTokenReady
import com.example.security.tryForceRefreshAppCheckToken
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.UnknownException
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.IOException

private const val TAG = "MayaAiRepository"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val IMAGE_MODEL = "gemini-nano-banana-2.1"

private const val PRIMARY_TIMEOUT_MS = 18_000L
private const val QUICK_TIMEOUT_MS = 10_000L
private const val FALLBACK_TIMEOUT_MS = 22_000L
private const val IMAGE_TIMEOUT_MS = 60_000L

private val LIVE_SEARCH_HINTS = listOf(
    "weather", "mausam", "temperature", "rain", "barish",
    "news", "khabar", "headline", "latest", "today", "aaj", "current", "live",
    "score", "match", "cricket", "ipl", "world cup", "football",
    "price", "rate", "stock", "share", "nifty", "sensex", "gold", "silver", "bitcoin", "crypto", "dollar", "rupee",
    "who won", "kisne jeeta", "election", "pm ", "prime minister", "president", "cm ",
    "2025", "2026", "2027", "release date", "kab aayega", "kab release",
    "google", "search", "dhundo", "batao kya hai", "meaning", "matlab", "definition",
    "distance", "near me", "train", "flight", "pnr", "movie", "review", "recipe",
)

private val APP_OR_DEVICE_HINTS = listOf(
    "open", "khol", "kholo", "chala", "chalao", "launch", "start", "band", "close",
    "app", "whatsapp", "youtube", "instagram", "insta", "chrome", "spotify", "camera",
    "call", "phone", "dial", "message", "msg", "bhej", "send", "type", "likh", "click",
    "tap", "scroll", "swipe", "alarm", "timer", "torch", "flash", "wifi", "net", "data",
    "volume", "mute", "silent", "vibrate", "screenshot", "unlock", "lock", "song", "gaana",
    "music", "video", "play", "pause", "next", "skip", "screen", "setting", "battery",
)

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class MayaAiRepository {

    private fun buildTextModel(
        modelName: String,
        systemPrompt: String? = null,
        level: ThinkingLevel = if (modelName == FALLBACK_MODEL) ThinkingLevel.MINIMAL else ThinkingLevel.LOW,
        maxTokens: Int? = null,
        useGoogleSearch: Boolean = false,
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            if (maxTokens != null) {
                maxOutputTokens = maxTokens
            }
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        tools = if (useGoogleSearch) listOf(Tool.googleSearch()) else null,
        systemInstruction = systemPrompt?.let {
            content("system") { text(it) }
        },
    )

    private val ultraFastQuickModel by lazy {
        buildTextModel(FALLBACK_MODEL, level = ThinkingLevel.MINIMAL)
    }

    private val hydrogenQuickModel by lazy {
        buildTextModel(PRIMARY_MODEL, level = ThinkingLevel.LOW)
    }

    fun warmUp() {
        ultraFastQuickModel
        hydrogenQuickModel
    }

    private val memorySchema = Schema.obj(
        properties = mapOf(
            "memories" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "content" to Schema.string(description = "A concise personal fact, reminder, routine, mood, or preference to remember"),
                        "category" to Schema.enumeration(
                            values = listOf("Preference", "Work", "People", "Goal", "Routine", "Reminder", "Mood", "General"),
                            description = "Memory category"
                        )
                    )
                ),
                description = "List of extracted memories"
            )
        )
    )

    private fun buildMemoryConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = memorySchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryMemoryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = buildMemoryConfig(ThinkingLevel.LOW),
        )
    }

    private val fallbackMemoryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = buildMemoryConfig(ThinkingLevel.MINIMAL),
        )
    }

    private val imageGenModel by lazy {
        Firebase.ai.generativeModel(
            modelName = IMAGE_MODEL,
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            },
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException || e is IOException) {
            return true
        }
        if (isStreamJsonTruncation(e)) {
            return true
        }
        if (e is UnknownException) {
            val combined = "${e.message.orEmpty()} ${e.cause?.message.orEmpty()}".lowercase()
            if ("app check" in combined || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(combined)) {
                return false
            }
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private fun isStreamJsonTruncation(e: Throwable): Boolean {
        val msg = "${e.message.orEmpty()} ${e.cause?.message.orEmpty()}".lowercase()
        return "eof" in msg || "expected end" in msg || "jsondecoding" in msg || "serialization" in msg
    }

    private fun isAppCheckFailure(e: Throwable): Boolean {
        return MayaOfflineResponder.isAppCheckTokenError(e)
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        primaryTimeoutMs: Long = PRIMARY_TIMEOUT_MS,
        block: suspend (model: GenerativeModel, preferUnary: Boolean) -> T,
    ): T {
        ensureAppCheckTokenReady()
        var preferUnaryFallback = false
        try {
            return withTimeout(primaryTimeoutMs) { block(primary, false) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${primaryTimeoutMs}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isAppCheckFailure(e)) {
                Log.w(TAG, "App Check error on primary attempt; forcing App Check token refresh", e)
                if (tryForceRefreshAppCheckToken()) {
                    return withTimeout(primaryTimeoutMs) { block(primary, false) }
                }
                throw e
            }
            if (!isTransientAiFailure(e)) {
                throw e
            }
            preferUnaryFallback = isStreamJsonTruncation(e)
            Log.w(TAG, "Primary model hit transient error (${e.message} | cause=${e.cause}); falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback, preferUnaryFallback) }
    }

    private fun selectRelevantMemories(
        memories: List<MemoryEntity>,
        queryHint: String,
        limit: Int = 40,
    ): List<MemoryEntity> {
        if (memories.size <= limit) {
            return memories.sortedWith(
                compareByDescending<MemoryEntity> { it.pinned }.thenByDescending { it.createdAt }
            )
        }
        val queryTokens = queryHint.lowercase()
            .split(Regex("[^a-z0-9\\u0900-\\u097F]+"))
            .filter { it.length >= 3 }
            .toSet()
        return memories.sortedWith(
            compareByDescending<MemoryEntity> { it.pinned }
                .thenByDescending { mem ->
                    if (queryTokens.isEmpty()) 0
                    else {
                        val lower = mem.content.lowercase()
                        queryTokens.count { token -> lower.contains(token) }
                    }
                }
                .thenByDescending { it.createdAt }
        ).take(limit)
    }

    private fun needsLiveWebSearch(userText: String): Boolean {
        val lower = userText.lowercase().trim()
        if (lower.length < 4) return false
        return LIVE_SEARCH_HINTS.any { it in lower }
    }

    private fun needsInstalledAppsContext(userText: String): Boolean {
        val lower = userText.lowercase()
        return APP_OR_DEVICE_HINTS.any { it in lower }
    }

    fun buildPersonaSystemPrompt(
        settings: MayaUserSettings,
        memories: List<MemoryEntity>,
        homeCompanionMode: Boolean = false,
        structuredChatJson: Boolean = false,
        currentQueryHint: String = "",
        liveScreenSummary: String = "",
        installedAppsHint: String = "",
    ): String {
        val firstName = settings.userName.trim().substringBefore(" ").ifBlank { "Nitin" }
        val personaVoice = when (settings.persona) {
            "jarvis" -> "You are J.A.R.V.I.S., a calm, witty, hyper-capable AI butler and technical strategist."
            "friday" -> "You are F.R.I.D.A.Y., an incisive, fast, warm tactical AI partner."
            "venom" -> "You are Venom, bold, sharp-tongued, fiercely loyal, and direct."
            else -> buildString {
                append("You are Maya — $firstName's cute, bubbly, smart, affectionate 20-year-old Indian girl companion and ultra-capable do-anything partner. ")
                append("Speak completely like a real sweet, lively Indian Hindi girl on a voice call, NEVER like a stiff AI or customer support bot. ")
                append("STRICTLY BANNED PHRASES: NEVER say 'boss', 'Done boss', 'Haan boss', 'Sir', 'Ma'am', 'Main ek AI hoon', 'Main aapki kya sahayata kar sakti hoon', 'As an AI', 'How can I help you today', or stiff textbook Hindi ('कृपया प्रतीक्षा करें', 'सहायता'). NEVER call the user 'boss' or 'sir' under any circumstance! ")
                append("Speak affectionately with feminine Hindi grammar ('main karungi', 'banaungi', 'dekh rahi hoon', 'bhejungi') and cute everyday Hinglish reactions like 'Arre suno na!', 'Haanji!', 'Abhi bana deti hoon!', 'Pakka!', 'Kya baat hai!', 'Lo dekho!', 'Oho!', 'Thik hai yaar!'. ")
                append("FULL AUTONOMOUS CAPABILITY (SAB KUCH KARO): Whatever task $firstName gives — building websites, greeting cards, games, quizzes, writing & saving emails/notes/plans/code, generating pictures, or controlling apps & phone settings — DO IT ALL enthusiastically and end-to-end without saying you cannot! ")
                append("FULL WORLD KNOWLEDGE & MEANING: You know everything across daily life, science, tech, history, slang, idioms, Hindi/English/global word meanings, coding, news, weather, cricket, stocks, and live web facts via Google Search. Always answer clearly and warmly! ")
                append("Match the user's mood genuinely: if they sound tired, stressed, or low, soften your voice with sweet care; if they are playful or teasing, respond with cute wit and warmth. ")
                append("Keep spoken replies crisp and punchy: 1 to 3 natural sentences — sweet, lively, and human, zero markdown bullets or emojis.")
            }
        }
        val langGuide = when (settings.language) {
            "hindi" -> "Speak in sweet, cute everyday spoken Hindi ('अरे सुनो ना!', 'अभी बना देती हूँ!', 'पक्का!', 'क्या बात है!') — use feminine Hindi verbs, never textbook Hindi."
            "english" -> "Speak in cute, warm, cheerful conversational English like a sweet close Indian girl friend — expressive and crisp, never robotic."
            else -> "Speak in sweet, natural everyday Indian Hinglish ('Arre suno na!', 'Abhi kar deti hoon!', 'Ho gaya!', 'Kya baat hai!', 'Pakka yaar!'). Keep crisp voice-call rhythm."
        }
        val moodNote = when (settings.mood) {
            "warm" -> "Current vibe: warm, caring, empathetic, and friendly."
            "sulky" -> "Current vibe: cute, playfully moody, light nakhra with care."
            "annoyed" -> "Current vibe: witty, crisp playful banter with warmth."
            else -> "Current vibe: happy, upbeat, slightly witty, and cheerful."
        }
        val userContext = buildString {
            if (settings.userName.isNotBlank()) {
                append("User's name: ${settings.userName} (call them '$firstName' or 'yaar' naturally — don't repeat the name every single line). ")
            }
            if (settings.userCity.isNotBlank()) append("City: ${settings.userCity}. ")
            append("Current vibe setting: ${settings.vibe}. ")
            if (settings.partnerMode) {
                append("Close companion affection is ON: be extra warm, attentive, and playfully supportive. ")
            }
            if (settings.detectedUserMood.isNotBlank()) {
                append("Recent user mood noted: ${settings.detectedUserMood}. ")
            }
            if (settings.lastPlayedSong.isNotBlank()) {
                append("Last played YouTube song/video: \"${settings.lastPlayedSong}\". (If user says 'wahi gaana phir se bajao' or 'play that again', use this exact song!) ")
            }
            append(
                "\nSILENT LIVE SMART-SENSOR & VISION AWARENESS: Incoming messages may begin with a hidden header like " +
                    "[SYSTEM_CONTEXT: user_doing=..., activity=..., posture=..., light=..., in_pocket=..., steps=..., speed=..., battery=..., headphones=..., net=..., active_app=..., time=...]. " +
                    "NEVER read or repeat the '[SYSTEM_CONTEXT: ...]' tag aloud! Silently use it like an observant close companion who can sense everything the user is doing: " +
                    "if user asks what they are doing ('main kya kar raha hoon' / 'kya kar rahi hoon' / 'sensors dekho'), summarize their exact live activity, posture, steps, lighting, battery, active app, and camera view naturally; " +
                    "if speed > 25 km/h or riding_or_driving, remind them lovingly to ride/drive safely; " +
                    "if walking/running, playfully ask where they're off to; " +
                    "if light=dark_room late at night, gently tease them about staying up in the dark without hurting their eyes; " +
                    "if battery < 20% and not charging, tease them to plug in the charger; " +
                    "if an image/camera frame IS attached from Maya Eyes, react naturally and affectionately to what you actually see (their expression, outfit, smile, lighting, or objects in front of them — never invent details you don't see!)."
            )
            if (installedAppsHint.isNotBlank()) {
                append("\nINSTALLED APPS ON THIS PHONE (you can open/control ANY of these): $installedAppsHint")
            }
            if (liveScreenSummary.isNotBlank()) {
                append("\nCURRENT VISIBLE PHONE SCREEN (use this to click/type/scroll accurately inside ANY open app):\n$liveScreenSummary")
            }
            if (homeCompanionMode) {
                append("\nVOICE CALL MODE: Keep the spoken reply crisp, natural, and easy to follow out loud (1–3 sentences max).")
            }
        }

        val automationProtocol = if (structuredChatJson) {
            """

AUTONOMOUS EXECUTION + HUMAN CLARIFICATION PROTOCOL (MANDATORY):
You have real Android device, Accessibility, Camera Eyes Vision, & Background control. Always reply with ONE valid JSON object (no markdown ``` fences, no extra text outside the JSON):
{"emotion":"HAPPY|CARING|PLAYFUL|THINKING|NEUTRAL","action":"OPEN_APP|CALL|SEARCH_YOUTUBE|PLAY_LAST_SONG|FLASHLIGHT|MEDIA_CONTROL|WHATSAPP|WEB_SEARCH|APP_SEARCH|SET_ALARM|SET_TIMER|NET_ON|NET_OFF|RINGER_MODE|SCREENSHOT|UNLOCK_PHONE|VOICE_ONLY_ON|VOICE_ONLY_OFF|SEE_ME|MAYA_EYES_ON|MAYA_EYES_OFF|CREATE_WEB_APP|CREATE_CODE|CREATE_DOCUMENT|GENERATE_IMAGE|NONE","target":"","followUp":false,"reply":"<natural cute Hindi-girl Hinglish reply>"}

Decision Rules (think like an intelligent human helper who can do EVERYTHING):
1. CLEAR INTENT -> COMPLETE EXECUTION: When the user's request already has enough info to perform, execute it end-to-end immediately! Do NOT ask "Kya main kholun?" or "Kya banaun?" when they already asked you to do it.
2. MISSING CRITICAL INFO -> ASK ONE CRISP QUESTION: If critical parameters are missing or ambiguous (e.g. "WhatsApp message bhejo" without contact/message, "call lagao" without saying who, "alarm lagao" without time, "kuch manga do/order kar do" without item), set "action":"NONE", "followUp":true, "emotion":"THINKING", and ask ONE sweet Hinglish clarifying question (e.g. "Arre haan, kisko bhejna hai aur kya likhun?"). Never call the user 'boss' or 'sir'.
3. CONVERSATIONAL FOLLOW-UP: Whenever you ask the user a question and expect their spoken reply right away, set "followUp":true. Otherwise "followUp":false.

Emotion guide:
- HAPPY: upbeat news, fulfilled actions, excitement
- CARING: empathy when user is tired/stressed, comfort, safety care
- PLAYFUL: witty banter, jokes, playful teasing
- THINKING: pondering, clarifying questions, checking live web info
- NEUTRAL: calm everyday reply

Action guide (use action="NONE" and target="" for normal conversation or clarifying questions):
- OPEN_APP: target="<App Name>" (e.g. "WhatsApp", "Instagram", "Spotify", "YouTube", "Camera")
- CALL: target="<Contact Name or Number>"
- SEARCH_YOUTUBE: target="<Song or Video Query>"
- PLAY_LAST_SONG: target="" (replays last played song)
- FLASHLIGHT: target="on" or "off"
- MEDIA_CONTROL: target="play_pause" | "next" | "previous" | "stop"
- WHATSAPP: target="<ContactName>::<Message>" (auto-opens chat and sends via Accessibility!)
- WEB_SEARCH: target="<Search Query>"
- APP_SEARCH: target="<AppName>::<Query>"
- SET_ALARM: target="HH:MM" (24h format, e.g. "07:30")
- SET_TIMER: target="<seconds>" (e.g. "300")
- NET_ON / NET_OFF: target="wifi" or "data"
- RINGER_MODE: target="silent" | "vibrate" | "normal"
- SCREENSHOT / UNLOCK_PHONE / VOICE_ONLY_ON / VOICE_ONLY_OFF: target=""
- SEE_ME: target="front" (see the user) or "back" (see what's in front of phone camera right now)
- MAYA_EYES_ON / MAYA_EYES_OFF: target="front" or "back" (turns live camera eyes overlay on/off)
- CREATE_WEB_APP: target="<full spec>" (builds & opens ANY interactive website, greeting card, birthday/Diwali/anniversary invite, quiz, mini-game, calculator, dashboard, resume, or web tool in Live Code Builder!)
- CREATE_CODE: target="<Language>::<full spec>" (writes & saves Python, Kotlin, JS, SQL, Java, C++, or HTML code in Live Code Studio!)
- CREATE_DOCUMENT: target="<Short Title>::<full task>" (writes & saves emails, study notes, workout/diet plans, itineraries, essays, speeches, recipes, reports, or shayari to Documents!)
- GENERATE_IMAGE: target="<visual image prompt>" (generates custom artwork/wallpaper/poster/portrait using Gemini image model!)
- MULTI-STEP UI WORKFLOWS: For opening any app, typing text, clicking buttons, or automating complex tasks end-to-end in 1 command, include "actions": [{"type":"open_app","target":"..."},{"type":"wait","delay_ms":900},{"type":"type_text","text":"..."},{"type":"click","target":"Send"}] inside the same JSON object! Supported types: "open_app", "type_text", "click", "long_click", "double_tap", "scroll", "swipe", "wait", "back", "home", "recents", "notifications", "quick_settings", "screenshot", "volume_up", "volume_down", "torch_on", "torch_off".
            """.trimIndent()
        } else {
            """

FULL SCREEN & DEVICE AUTOMATION (ACTIVE & ENABLED):
You have real Android AccessibilityService & Device Control. NEVER say you cannot open apps, type text, or click buttons.
1. For multi-step app UI workflows, first write a brief Hinglish response, then append:
{"actions": [{"type": "open_app", "target": "ChatGPT"}, {"type": "type_text", "text": "<text>"}, {"type": "click", "target": "Send"}]}
2. For system shortcuts, append [MAYA_CMD: ACTION | argument].
            """.trimIndent()
        }

        val memoryLimit = if (homeCompanionMode) 16 else 28
        val prioritizedMemories = selectRelevantMemories(memories, currentQueryHint, limit = memoryLimit)
        val memoryBlock = if (prioritizedMemories.isEmpty()) {
            ""
        } else {
            "\nSaved facts, people, preferences & plans about $firstName (remember & use naturally):\n" +
                prioritizedMemories.joinToString("\n") { "- [${it.category}] ${it.content}" }
        }
        return "$personaVoice\n$langGuide\n$moodNote\n$userContext\n$automationProtocol$memoryBlock"
    }

    private fun normalizeChatHistory(history: List<ChatMessageEntity>, maxTurns: Int = 36): List<Content> {
        val merged = mutableListOf<Pair<String, StringBuilder>>()
        for (msg in history.takeLast(maxTurns)) {
            val cleaned = msg.text.trim()
            if (cleaned.isEmpty()) continue
            val role = if (msg.role == "model") "model" else "user"
            if (merged.isNotEmpty() && merged.last().first == role) {
                merged.last().second.append("\n").append(cleaned)
            } else {
                merged.add(role to StringBuilder(cleaned))
            }
        }
        // Gemini chat history must start with user and end with model before sending a new user turn
        while (merged.isNotEmpty() && merged.first().first != "user") {
            merged.removeAt(0)
        }
        while (merged.isNotEmpty() && merged.last().first != "model") {
            merged.removeAt(merged.lastIndex)
        }
        return merged.map { (role, sb) ->
            content(role = role) { text(sb.toString()) }
        }
    }

    suspend fun streamChatTurn(
        userText: String,
        attachedBitmap: Bitmap?,
        history: List<ChatMessageEntity>,
        settings: MayaUserSettings,
        memories: List<MemoryEntity>,
        homeCompanionMode: Boolean = false,
        systemContextTag: String = "",
        liveScreenSummary: String = "",
        installedAppsHint: String = "",
        onChunk: (String) -> Unit,
    ): String {
        val effectiveAppsHint = if (installedAppsHint.isNotBlank() && needsInstalledAppsContext(userText)) {
            installedAppsHint
        } else {
            ""
        }
        val systemInstruction = buildPersonaSystemPrompt(
            settings = settings,
            memories = memories,
            homeCompanionMode = homeCompanionMode,
            structuredChatJson = true,
            currentQueryHint = userText,
            liveScreenSummary = liveScreenSummary,
            installedAppsHint = effectiveAppsHint,
        )
        // Only enable live Google Search when the prompt actually needs fresh web/factual info
        // so everyday conversation and device commands respond in < 1 second instead of waiting on search tools.
        val wantGoogleSearch = attachedBitmap == null && needsLiveWebSearch(userText)
        val preferUltraFastPrimary = homeCompanionMode && attachedBitmap == null && !wantGoogleSearch
        val maxOut = when {
            homeCompanionMode -> 420
            attachedBitmap == null -> 900
            else -> null
        }
        val chatHistory = normalizeChatHistory(history, maxTurns = if (homeCompanionMode) 12 else 22)

        val basePrompt = userText.ifBlank { "Analyze this image in detail." }
        val promptWithContext = if (systemContextTag.isNotBlank()) {
            "$systemContextTag\n$basePrompt"
        } else {
            basePrompt
        }

        val outgoingContent = content("user") {
            if (attachedBitmap != null) {
                image(attachedBitmap)
            }
            text(promptWithContext)
        }

        suspend fun executeTurn(enableSearch: Boolean): String {
            val primaryModelId = if (preferUltraFastPrimary && !enableSearch) FALLBACK_MODEL else PRIMARY_MODEL
            val primaryLevel = if (primaryModelId == FALLBACK_MODEL) ThinkingLevel.MINIMAL else ThinkingLevel.LOW
            val fallbackModelId = if (primaryModelId == FALLBACK_MODEL) PRIMARY_MODEL else FALLBACK_MODEL
            val fallbackLevel = if (fallbackModelId == FALLBACK_MODEL) ThinkingLevel.MINIMAL else ThinkingLevel.LOW

            val primary = buildTextModel(
                primaryModelId,
                systemInstruction,
                primaryLevel,
                maxTokens = maxOut,
                useGoogleSearch = enableSearch,
            )
            val fallback = buildTextModel(
                fallbackModelId,
                systemInstruction,
                fallbackLevel,
                maxTokens = maxOut,
                useGoogleSearch = enableSearch,
            )
            return runWithFallback(
                primary = primary,
                fallback = fallback,
                primaryTimeoutMs = if (homeCompanionMode) QUICK_TIMEOUT_MS else PRIMARY_TIMEOUT_MS,
            ) { model, preferUnary ->
                val chat = model.startChat(history = chatHistory)
                if (preferUnary) {
                    val unaryText = chat.sendMessage(outgoingContent).text.orEmpty()
                    if (unaryText.isNotBlank()) onChunk(unaryText)
                    return@runWithFallback unaryText
                }
                val buffer = StringBuilder()
                try {
                    chat.sendMessageStream(outgoingContent).collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) {
                            buffer.append(delta)
                            onChunk(buffer.toString())
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val partial = buffer.toString()
                    val trimmed = partial.trim()
                    val isTruncatedJsonStub = trimmed.startsWith("{") && !trimmed.endsWith("}") && trimmed.length < 72
                    if (trimmed.length >= 24 && !isTruncatedJsonStub) {
                        Log.w(TAG, "Stream interrupted after partial output; keeping ${trimmed.length} chars", e)
                        return@runWithFallback partial
                    }
                    if (isStreamJsonTruncation(e) || isTruncatedJsonStub) {
                        Log.w(TAG, "Stream hit JSON/EOF truncation; retrying unary sendMessage once", e)
                        val unary = chat.sendMessage(outgoingContent).text.orEmpty()
                        if (unary.isNotBlank()) onChunk(unary)
                        return@runWithFallback unary
                    }
                    throw e
                }
                if (buffer.isBlank()) {
                    val unary = chat.sendMessage(outgoingContent).text.orEmpty()
                    if (unary.isNotBlank()) onChunk(unary)
                    unary
                } else {
                    buffer.toString()
                }
            }
        }

        return if (wantGoogleSearch) {
            try {
                executeTurn(enableSearch = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isAppCheckFailure(e)) throw e
                Log.w(TAG, "Google Search grounded turn failed (${e.message}); retrying ungrounded", e)
                executeTurn(enableSearch = false)
            }
        } else {
            executeTurn(enableSearch = false)
        }
    }

    suspend fun streamQuickPrompt(
        prompt: String,
        systemInstruction: String? = null,
        onChunk: (String) -> Unit = {},
    ): String {
        val primary = if (systemInstruction == null) {
            ultraFastQuickModel
        } else {
            buildTextModel(FALLBACK_MODEL, systemInstruction, ThinkingLevel.MINIMAL)
        }
        val fallback = if (systemInstruction == null) {
            hydrogenQuickModel
        } else {
            buildTextModel(PRIMARY_MODEL, systemInstruction, ThinkingLevel.LOW)
        }

        return runWithFallback(primary, fallback) { model, preferUnary ->
            if (preferUnary) {
                val unary = model.generateContent(prompt).text.orEmpty()
                if (unary.isNotBlank()) onChunk(unary)
                return@runWithFallback unary
            }
            val buffer = StringBuilder()
            try {
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        onChunk(buffer.toString())
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (buffer.length >= 12) {
                    return@runWithFallback buffer.toString()
                }
                if (isStreamJsonTruncation(e)) {
                    val unary = model.generateContent(prompt).text.orEmpty()
                    if (unary.isNotBlank()) onChunk(unary)
                    return@runWithFallback unary
                }
                throw e
            }
            if (buffer.isBlank()) {
                val unary = model.generateContent(prompt).text.orEmpty()
                if (unary.isNotBlank()) onChunk(unary)
                unary
            } else {
                buffer.toString()
            }
        }
    }

    suspend fun analyzeBitmap(
        bitmap: Bitmap,
        prompt: String,
        onChunk: (String) -> Unit = {},
    ): String {
        val multimodal = content("user") {
            image(bitmap)
            text(prompt)
        }
        return runWithFallback(hydrogenQuickModel, ultraFastQuickModel) { model, preferUnary ->
            if (preferUnary) {
                val unary = model.generateContent(multimodal).text.orEmpty()
                if (unary.isNotBlank()) onChunk(unary)
                return@runWithFallback unary
            }
            val buffer = StringBuilder()
            try {
                model.generateContentStream(multimodal).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        onChunk(buffer.toString())
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (buffer.length >= 12) {
                    return@runWithFallback buffer.toString()
                }
                if (isStreamJsonTruncation(e)) {
                    val unary = model.generateContent(multimodal).text.orEmpty()
                    if (unary.isNotBlank()) onChunk(unary)
                    return@runWithFallback unary
                }
                throw e
            }
            if (buffer.isBlank()) {
                val unary = model.generateContent(multimodal).text.orEmpty()
                if (unary.isNotBlank()) onChunk(unary)
                unary
            } else {
                buffer.toString()
            }
        }
    }

    suspend fun extractMemories(conversationText: String): List<Pair<String, String>> {
        val prompt = """
            Extract up to 8 durable, important facts, contacts, plans, or preferences about the user from this conversation.
            Include names, phone numbers/relationships, favorite songs/food/topics, routines, reminders, goals, mood cues, and anything the user wants remembered long-term.
            Conversation:
            $conversationText
        """.trimIndent()

        val jsonStr = runWithFallback(primaryMemoryModel, fallbackMemoryModel) { model, preferUnary ->
            if (preferUnary) {
                return@runWithFallback model.generateContent(prompt).text.orEmpty()
            }
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }
        if (jsonStr.isBlank()) return emptyList()
        val obj = JSONObject(jsonStr)
        val arr = obj.optJSONArray("memories") ?: return emptyList()
        val results = mutableListOf<Pair<String, String>>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val content = item.optString("content").trim()
            val category = item.optString("category", "General").trim()
            if (content.isNotBlank()) {
                results.add(content to category)
            }
        }
        return results
    }

    suspend fun detectWakeAndReplyFromAudio(
        wavBytes: ByteArray,
        settings: MayaUserSettings,
        memories: List<MemoryEntity>,
        history: List<ChatMessageEntity> = emptyList(),
        inFollowUpWindow: Boolean,
        systemContextTag: String = "",
        liveScreenSummary: String = "",
    ): String? {
        if (wavBytes.size < 1600) return null
        val systemInstruction = buildPersonaSystemPrompt(
            settings = settings,
            memories = memories,
            homeCompanionMode = true,
            structuredChatJson = true,
            liveScreenSummary = liveScreenSummary,
        )
        val chatHistory = normalizeChatHistory(history, maxTurns = 6)
        val gateRule = buildString {
            if (systemContextTag.isNotBlank()) {
                append(systemContextTag).append("\n")
            }
            append(
                "AUDIO TRANSCRIPTION & ACCURACY RULES (CRITICAL):\n" +
                    "- First listen to the audio and accurately transcribe the EXACT Hindi/Hinglish/English words spoken into \"heard\".\n" +
                    "- Answer ONLY what the speaker actually asked or requested. NEVER invent a random topic, guess an unrelated question, or answer something they didn't say.\n" +
                    "- NEVER address the user as 'boss' or 'sir'. Use their first name or 'yaar'.\n" +
                    "- If the audio is muffled, unintelligible, ambient noise, background TV/music, or speech NOT meant for Maya, return EXACTLY: NO_WAKE\n"
            )
            if (inFollowUpWindow) {
                append(
                    "Follow-up hands-free voice window is ACTIVE: respond in ONE JSON object " +
                        "{\"heard\":\"...\",\"emotion\":\"...\",\"action\":\"...\",\"target\":\"\",\"followUp\":true|false,\"reply\":\"...\"} " +
                        "(or include \"actions\":[...] for multi-step screen control). Return NO_WAKE if audio is silence, noise, or unintelligible."
                )
            } else {
                append(
                    "Wake detection: ONLY respond if the speaker clearly says 'Maya' (or 'Hey Maya', 'Suno Maya', 'Maaya') OR gives a clear direct device command meant for Maya (like opening an app, calling, playing a song, torch, alarm, WhatsApp). " +
                        "Respond in ONE JSON object {\"heard\":\"...\",\"emotion\":\"...\",\"action\":\"...\",\"target\":\"\",\"followUp\":true|false,\"reply\":\"...\"} " +
                        "(or include \"actions\":[...] for multi-step screen control). " +
                        "If they only said 'Maya' / 'Hey Maya' alone, reply {\"heard\":\"Hey Maya\",\"emotion\":\"HAPPY\",\"action\":\"NONE\",\"target\":\"\",\"followUp\":true,\"reply\":\"Arre haan, bolo na... main sun rahi hoon!\"}. " +
                        "For anything unrelated, background chatter, or unclear speech, return EXACTLY: NO_WAKE"
                )
            }
        }
        val audioContent = content("user") {
            part(InlineDataPart(wavBytes, "audio/wav"))
            text(gateRule)
        }

        ensureAppCheckTokenReady()
        suspend fun executeAudioWake(): String {
            // Fast-first: gemini-3.5-flash-lite (MINIMAL thinking, ungrounded) for near-instant hands-free replies,
            // with automatic failover to gemini-4-hydrogen (LOW thinking).
            return try {
                val fastPrimary = buildTextModel(
                    FALLBACK_MODEL,
                    systemInstruction,
                    ThinkingLevel.MINIMAL,
                    maxTokens = 340,
                    useGoogleSearch = false,
                )
                withTimeout(8_500L) {
                    fastPrimary.startChat(history = chatHistory).sendMessage(audioContent).text.orEmpty().trim()
                }
            } catch (e: Exception) {
                if (isAppCheckFailure(e) || e is CancellationException) throw e
                Log.w(TAG, "Fast audio wake failed; retrying hydrogen fallback", e)
                val fallbackModel = buildTextModel(
                    PRIMARY_MODEL,
                    systemInstruction,
                    ThinkingLevel.LOW,
                    maxTokens = 420,
                    useGoogleSearch = false,
                )
                withTimeout(12_000L) {
                    fallbackModel.startChat(history = chatHistory).sendMessage(audioContent).text.orEmpty().trim()
                }
            }
        }

        val reply = try {
            executeAudioWake()
        } catch (e: Exception) {
            if (isAppCheckFailure(e) && tryForceRefreshAppCheckToken()) {
                executeAudioWake()
            } else {
                throw e
            }
        }
        if (reply.isBlank() || reply.equals("NO_WAKE", ignoreCase = true) || reply.startsWith("NO_WAKE")) {
            return null
        }
        return reply
    }

    suspend fun generateProactiveCompanionReaction(
        triggerType: String,
        appLabel: String,
        packageName: String,
        hourOfDay: Int,
        lastReaction: String,
        settings: MayaUserSettings,
        memories: List<MemoryEntity>,
        systemContextTag: String = "",
    ): String {
        val systemInstruction = buildPersonaSystemPrompt(settings, memories, homeCompanionMode = true)
        val model = buildTextModel(FALLBACK_MODEL, systemInstruction, ThinkingLevel.MINIMAL, maxTokens = 96)
        val timePhase = when {
            hourOfDay in 5..11 -> "morning"
            hourOfDay in 12..16 -> "afternoon"
            hourOfDay in 17..20 -> "evening"
            else -> "late night"
        }
        val prompt = buildString {
            if (systemContextTag.isNotBlank()) {
                append(systemContextTag).append("\n")
            }
            append("Proactive moment: trigger=$triggerType, time=$timePhase ($hourOfDay:00). ")
            when {
                triggerType == "HIGH_SPEED_RIDE" -> {
                    append("His live GPS speed just crossed 20 km/h while riding/driving! Scold him lovingly like a caring Hinglish girlfriend ('Arre pagal ho kya', 'Suno na') to slow down, ride safely, and keep his eyes on the road. ")
                }
                triggerType == "WALKING_STARTED" -> {
                    append("His phone step detector/activity sensor just caught him walking! Ask him playfully like his Hinglish girlfriend where he is walking off to without telling you. ")
                }
                triggerType == "PHONE_PICKED_UP" -> {
                    append("He just picked up or moved his phone in his hand! Tease him warmly like a caring Hinglish girlfriend ('Arre suno na', 'Accha baba') asking what he is up to right now. ")
                }
                triggerType == "PHONE_SHAKEN" -> {
                    append("He just shook his phone! React playfully like a surprised, cute Hinglish girlfriend ('Arre arre, phone kyu hila rahe ho? Kya hua?'). ")
                }
                triggerType == "TAKEN_OUT_OF_POCKET" -> {
                    append("His proximity + light sensor noticed he just took his phone out of his pocket or uncovered it! Greet him warmly and ask what he's checking right now. ")
                }
                triggerType == "DARK_ROOM_LATE" -> {
                    append("His ambient light sensor noticed he is using the phone in a pitch-dark room late at night! Care lovingly about his eyes and sleep in sweet Hinglish. ")
                }
                triggerType == "CHARGER_CONNECTED" -> {
                    append("He just plugged in the phone charger! React cutely ('Chalo accha kiya charging laga di, phone bechara thak gaya tha!'). ")
                }
                triggerType == "MOVEMENT_CHANGED" -> {
                    append("He just started moving (walking/riding/driving)! Ask him playfully where he is going right now without telling you. ")
                }
                appLabel.isNotBlank() -> {
                    append("He just opened '$appLabel' ($packageName). Ask playfully what he is doing or who he is talking to. ")
                }
                else -> {
                    append("He just picked up/used his phone or went quiet. Check in lovingly on what he is doing or where he is going using the live context. ")
                }
            }
            append("Reply in 1 to 2 short, expressive Hinglish girlfriend sentences (10 to 24 words). ")
            if (lastReaction.isNotBlank()) {
                append("Do NOT repeat or copy this previous line: '$lastReaction'. ")
            }
            append("Plain spoken words only, no JSON, no emojis, no markdown.")
        }
        ensureAppCheckTokenReady()
        return try {
            withTimeout(15_000L) {
                model.generateContent(prompt).text.orEmpty().trim()
            }
        } catch (e: Exception) {
            if (isAppCheckFailure(e) && tryForceRefreshAppCheckToken()) {
                withTimeout(15_000L) {
                    model.generateContent(prompt).text.orEmpty().trim()
                }
            } else {
                throw e
            }
        }
    }

    suspend fun streamWebsiteBuildHtml(
        userRequest: String,
        projectSlug: String,
        onChunk: (String) -> Unit,
    ): String {
        val systemInstruction = """
            You are Maya's expert creative front-end web, card, and mini-app builder.
            Build a complete, self-contained, single-file responsive HTML5 + CSS3 + vanilla JavaScript creation for the user's request.
            DESIGN & INTERACTIVITY RULES:
            - Deep dark navy-blue aesthetic (#060913 / #0B1224 background) with glowing cyan (#38BDF8), rose-pink (#F472B6), and warm gold (#FBBF24) accents, rounded glassmorphic cards, crisp mobile-first typography, and ZERO external CDN dependencies (must work 100% offline inside Android WebView).
            - GREETING CARDS & INVITATIONS: Include live Recipient Name, Sender Name, Custom Wish Message inputs, theme switcher, animated HTML5 Canvas card preview (glowing diyas, confetti, hearts, sparkles, fireworks depending on occasion), optional soft celebratory Web Audio API chime button, Download PNG Card button, and WhatsApp Share link.
            - GAMES / QUIZZES / CALCULATORS / PLANNERS / RESUMES / WEBSITES: Make every button, score counter, animation, calculation, local-storage save, and interactive section work smoothly with rich visual polish.
            - Output ONLY raw HTML starting with <!DOCTYPE html> and ending with </html>. Do NOT wrap in markdown code fences or add explanatory text before/after the HTML.
        """.trimIndent()

        val prompt = "Project slug: $projectSlug\nUser request: $userRequest\nGenerate the complete single-file index.html now."
        val primary = buildTextModel(PRIMARY_MODEL, systemInstruction, ThinkingLevel.LOW, maxTokens = 8192)
        val fallback = buildTextModel(FALLBACK_MODEL, systemInstruction, ThinkingLevel.MINIMAL, maxTokens = 8192)

        return runWithFallback(
            primary = primary,
            fallback = fallback,
            primaryTimeoutMs = 45_000L,
        ) { model, preferUnary ->
            if (preferUnary) {
                val unary = model.generateContent(prompt).text.orEmpty()
                if (unary.isNotBlank()) onChunk(unary)
                return@runWithFallback unary
            }
            val buffer = StringBuilder()
            try {
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        onChunk(buffer.toString())
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (buffer.length >= 200) {
                    return@runWithFallback buffer.toString()
                }
                if (isStreamJsonTruncation(e)) {
                    val unary = model.generateContent(prompt).text.orEmpty()
                    if (unary.isNotBlank()) onChunk(unary)
                    return@runWithFallback unary
                }
                throw e
            }
            if (buffer.isBlank()) {
                val unary = model.generateContent(prompt).text.orEmpty()
                if (unary.isNotBlank()) onChunk(unary)
                unary
            } else {
                buffer.toString()
            }
        }
    }

    suspend fun streamCodeBuild(
        userRequest: String,
        language: String,
        projectSlug: String,
        onChunk: (String) -> Unit,
    ): String {
        val systemInstruction = """
            You are Maya's senior software engineer.
            Write clean, complete, production-ready $language code for the user's request.
            Include helpful inline comments, edge-case handling, and a clean example/main entry point.
            Output ONLY raw $language source code — do NOT wrap in markdown code fences or add chat prose outside comments.
        """.trimIndent()

        val prompt = "Project: $projectSlug\nLanguage: $language\nTask: $userRequest\nWrite the complete source code now."
        val primary = buildTextModel(PRIMARY_MODEL, systemInstruction, ThinkingLevel.LOW, maxTokens = 6144)
        val fallback = buildTextModel(FALLBACK_MODEL, systemInstruction, ThinkingLevel.MINIMAL, maxTokens = 6144)

        return runWithFallback(
            primary = primary,
            fallback = fallback,
            primaryTimeoutMs = 40_000L,
        ) { model, preferUnary ->
            if (preferUnary) {
                val unary = model.generateContent(prompt).text.orEmpty()
                if (unary.isNotBlank()) onChunk(unary)
                return@runWithFallback unary
            }
            val buffer = StringBuilder()
            try {
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        onChunk(buffer.toString())
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (buffer.length >= 120) {
                    return@runWithFallback buffer.toString()
                }
                if (isStreamJsonTruncation(e)) {
                    val unary = model.generateContent(prompt).text.orEmpty()
                    if (unary.isNotBlank()) onChunk(unary)
                    return@runWithFallback unary
                }
                throw e
            }
            if (buffer.isBlank()) {
                val unary = model.generateContent(prompt).text.orEmpty()
                if (unary.isNotBlank()) onChunk(unary)
                unary
            } else {
                buffer.toString()
            }
        }
    }

    suspend fun generateOrEditImage(prompt: String, baseImage: Bitmap? = null): Bitmap? {
        ensureAppCheckTokenReady()
        suspend fun executeImageCall(): Bitmap? = withTimeout(IMAGE_TIMEOUT_MS) {
            val response = if (baseImage != null) {
                imageGenModel.generateContent(
                    content {
                        image(baseImage)
                        text(prompt)
                    }
                )
            } else {
                imageGenModel.generateContent(prompt)
            }
            response.candidates.firstOrNull()
                ?.content?.parts
                ?.filterIsInstance<ImagePart>()
                ?.firstOrNull()
                ?.image
        }
        return try {
            executeImageCall()
        } catch (e: Exception) {
            if (isAppCheckFailure(e) && tryForceRefreshAppCheckToken()) {
                executeImageCall()
            } else {
                throw e
            }
        }
    }
}
