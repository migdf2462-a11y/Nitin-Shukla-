package com.example.data.ai

import android.content.Context
import android.util.Log
import com.example.data.local.MayaDao
import com.example.data.local.MemoryEntity
import com.example.data.local.NoticeEntity
import com.example.data.prefs.MayaPreferencesRepository
import com.example.data.prefs.MayaUserSettings
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "MayaMemoryLearner"
private const val PREF_PERSONAL_MEMORY = "maya_personal_memory"
private const val KEY_LAST_PLAYED_SONG = "last_played_song"
private const val KEY_LAST_USER_MOOD = "last_user_mood"
private const val KEY_LAST_USER_MOOD_TIME = "last_user_mood_time"

/**
 * Continuous, quota-friendly memory learning engine used across Home, Chat, and 24/7 Background Voice.
 * 1. Immediately extracts explicit facts, names, relationships, contacts, music tastes, moods, reminders, and routines (0 API cost).
 * 2. Persists cross-session recall keys (like last played song and latest user mood) in SharedPreferences & Room.
 * 3. Periodically runs Gemini structured memory extraction every few meaningful conversational turns (or when asked to remember).
 */
object MayaMemoryLearner {
    private val turnCounter = AtomicInteger(0)
    private val extractMutex = Mutex()
    private var lastCloudExtractMs = 0L

    fun saveLastPlayedSong(context: Context, songQuery: String) {
        val clean = songQuery.trim()
        if (clean.isBlank()) return
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREF_PERSONAL_MEMORY, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_PLAYED_SONG, clean)
                .apply()
        }
    }

    fun getLastPlayedSong(context: Context): String {
        return runCatching {
            context.applicationContext
                .getSharedPreferences(PREF_PERSONAL_MEMORY, Context.MODE_PRIVATE)
                .getString(KEY_LAST_PLAYED_SONG, "")
                .orEmpty()
                .trim()
        }.getOrDefault("")
    }

    fun saveUserMood(context: Context, moodNote: String) {
        val clean = moodNote.trim()
        if (clean.isBlank()) return
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREF_PERSONAL_MEMORY, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_USER_MOOD, clean)
                .putLong(KEY_LAST_USER_MOOD_TIME, System.currentTimeMillis())
                .apply()
        }
    }

    fun getRecentUserMood(context: Context): String {
        return runCatching {
            val sp = context.applicationContext.getSharedPreferences(PREF_PERSONAL_MEMORY, Context.MODE_PRIVATE)
            val savedAt = sp.getLong(KEY_LAST_USER_MOOD_TIME, 0L)
            // Keep mood context fresh for up to 12 hours
            if (savedAt > 0L && System.currentTimeMillis() - savedAt <= 12 * 60 * 60 * 1000L) {
                sp.getString(KEY_LAST_USER_MOOD, "").orEmpty().trim()
            } else {
                ""
            }
        }.getOrDefault("")
    }

    fun detectUserMoodLabel(userText: String): String? {
        val lower = userText.lowercase()
        return when {
            lower.contains("thak") || lower.contains("tired") || lower.contains("exhaust") ||
                lower.contains("sleepy") || lower.contains("neend") -> "Tired / low energy"
            lower.contains("stress") || lower.contains("tension") || lower.contains("pareshan") ||
                lower.contains("overwhelm") || lower.contains("dimag kharab") -> "Stressed / worried"
            lower.contains("sad") || lower.contains("udaas") || lower.contains("dukhi") ||
                lower.contains("mood off") || lower.contains("bura lag") -> "Feeling low / sad"
            lower.contains("happy") || lower.contains("khush") || lower.contains("excited") ||
                lower.contains("maza aa") || lower.contains("party") -> "Happy / upbeat"
            else -> null
        }
    }

    private fun normalize(text: String): String = text.lowercase()
        .replace(Regex("[^a-z0-9\\u0900-\\u097F\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun isDuplicateMemory(candidate: String, existing: List<MemoryEntity>): Boolean {
        val normCand = normalize(candidate)
        if (normCand.length < 4) return true
        val candTokens = normCand.split(" ").filter { it.length >= 3 }.toSet()
        for (item in existing) {
            val normExist = normalize(item.content)
            if (normExist == normCand) return true
            if (normExist.contains(normCand) || normCand.contains(normExist)) return true
            if (candTokens.size >= 3) {
                val existTokens = normExist.split(" ").filter { it.length >= 3 }.toSet()
                if (existTokens.isNotEmpty()) {
                    val overlap = candTokens.intersect(existTokens).size
                    val ratio = overlap.toFloat() / minOf(candTokens.size, existTokens.size).coerceAtLeast(1)
                    if (ratio >= 0.80f) return true
                }
            }
        }
        return false
    }

    private val SENSITIVE_MEMORY_REGEX = Regex(
        "\\b(otp|cvv|cvc|pin|atm\\s*pin|upi\\s*pin|password|passwd|passcode|api[\\s_-]*key|secret[\\s_-]*key|bearer\\s+token|card\\s*number|account\\s*number|aadhaar|aadhar|pan\\s*number|ifsc)\\b|\\b\\d{4}[\\s-]?\\d{4}[\\s-]?\\d{4}[\\s-]?\\d{4}\\b",
        RegexOption.IGNORE_CASE,
    )

    fun containsSensitiveInfo(text: String): Boolean {
        if (text.isBlank()) return false
        return SENSITIVE_MEMORY_REGEX.containsMatchIn(text)
    }

    /**
     * Zero-cost deterministic Hinglish/English/Hindi extractor for personal facts, relationships, music taste, and habits.
     * Automatically skips sensitive credentials, OTPs, PINs, card numbers, and API keys.
     */
    fun extractLocalMemories(userText: String): List<Pair<String, String>> {
        val trimmed = userText.trim()
        if (trimmed.length < 6) return emptyList()
        if (containsSensitiveInfo(trimmed)) return emptyList()
        val lower = trimmed.lowercase()
        val out = mutableListOf<Pair<String, String>>()

        // Skip questions or pure commands unless explicit "yaad rakhna" / "remember"
        val isExplicitRemember = lower.contains("yaad rakh") ||
            lower.contains("yaad rakhna") ||
            lower.contains("bhoolna mat") ||
            lower.contains("bhulna mat") ||
            lower.contains("remember this") ||
            lower.contains("remember that") ||
            lower.contains("note kar") ||
            lower.contains("save kar") ||
            lower.contains("save in memory")

        if (isExplicitRemember) {
            val fact = trimmed
                .replace(Regex("^(?:maya|hey maya|ok maya)?[,\\s]*(?:yaad rakhna|yaad rakho|bhoolna mat|bhulna mat|remember that|remember this|remember|note kar lo|note kar|save kar lo|save in memory)[:\\s-]*", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s+(?:yaad rakhna|yaad rakho|bhoolna mat|bhulna mat)$", RegexOption.IGNORE_CASE), "")
                .trim()
            if (fact.length >= 4) {
                val cat = when {
                    fact.contains("song", true) || fact.contains("gaana", true) || fact.contains("pasand", true) || fact.contains("like", true) -> "Preference"
                    fact.contains("kaam", true) || fact.contains("work", true) || fact.contains("office", true) -> "Work"
                    fact.contains("dost", true) || fact.contains("bhai", true) || fact.contains("mummy", true) || fact.contains("papa", true) -> "People"
                    fact.contains("baje", true) || fact.contains("kal", true) || fact.contains("reminder", true) -> "Reminder"
                    else -> "General"
                }
                out.add(fact to cat)
            }
        }

        // 1. User's own name
        Regex("(?:mera naam|my name is|i am called|mujhe log)\\s+([a-zA-Z]{2,20})(?:\\s+(?:hai|bulaiye|bolo|kehte))?", RegexOption.IGNORE_CASE)
            .find(trimmed)?.let { m ->
                val name = m.groupValues[1].trim()
                if (name.lowercase() !in setOf("maya", "kya", "kaun", "ek", "nahi", "busy")) {
                    out.add("User's name is ${name.replaceFirstChar { it.uppercase() }}" to "People")
                }
            }

        // 2. City / Home location
        Regex("(?:main|mai|i live in|from)\\s+([a-zA-Z]{3,20})\\s+(?:mein|me|se|city)?\\s*(?:rehta|rehti|hoon|hu)?", RegexOption.IGNORE_CASE)
            .find(trimmed)?.let { m ->
                val city = m.groupValues[1].trim()
                if (lower.contains("rehta") || lower.contains("rehti") || lower.contains("live in")) {
                    out.add("Lives in ${city.replaceFirstChar { it.uppercase() }}" to "General")
                }
            }

        // 3. People, relationships & contact numbers
        Regex("([a-zA-Z]{2,20}(?:\\s+[a-zA-Z]{2,15})?)\\s+(?:mera|meri|my)\\s+(dost|friend|best friend|bhai|behen|sister|brother|boss|girlfriend|boyfriend|wife|husband|mummy|papa|colleague)\\s+(?:hai|is)", RegexOption.IGNORE_CASE)
            .find(trimmed)?.let { m ->
                val person = m.groupValues[1].trim()
                val rel = m.groupValues[2].trim().lowercase()
                out.add("$person is user's $rel" to "People")
            }

        Regex("(?:mummy|papa|mom|dad|bhai|behen|dost|boss|gf|bf|wife|husband)\\s+ka\\s+naam\\s+([a-zA-Z]{2,20}(?:\\s+[a-zA-Z]{2,15})?)\\s*(?:hai)?", RegexOption.IGNORE_CASE)
            .find(trimmed)?.let { m ->
                out.add(m.value.trim() to "People")
            }

        Regex("([a-zA-Z]{2,20})\\s+ka\\s+number\\s+([0-9+\\-\\s]{8,16})", RegexOption.IGNORE_CASE)
            .find(trimmed)?.let { m ->
                out.add("${m.groupValues[1].trim()}'s number: ${m.groupValues[2].trim()}" to "People")
            }

        // 4. Music / Singer / Likes / Dislikes / Preferences
        Regex("(?:mujhe|mujhko|i love|i like|mera favourite|my favorite)\\s+(.{3,45}?)\\s+(?:gaane|songs|song|singer|music|khana|food|movie|game|chai|coffee|pasand hai|bohot pasand|bahut pasand|accha lagta|achha lagta|aacha lagta)", RegexOption.IGNORE_CASE)
            .find(trimmed)?.let { m ->
                val pref = m.groupValues[1].trim()
                val suffix = if (lower.contains("song") || lower.contains("gaane") || lower.contains("singer") || lower.contains("music")) "music/songs" else ""
                out.add("Likes $pref $suffix".trim() to "Preference")
            }

        Regex("(?:mujhe|mujhko|i)\\s+(.{3,40}?)\\s+(?:bilkul\\s+)?(?:pasand nahi|nahi pasand|hate|nafrat)", RegexOption.IGNORE_CASE)
            .find(trimmed)?.let { m ->
                out.add("Dislikes ${m.groupValues[1].trim()}" to "Preference")
            }

        Regex("(?:my favorite|mera favourite|mera fav)\\s+(?:song|gaana|singer|artist|food|khana|color|colour|team|movie|game|place)\\s+(?:is|hai)?\\s*([a-zA-Z0-9\\s]{2,35})", RegexOption.IGNORE_CASE)
            .find(trimmed)?.let { m ->
                out.add("Favorite: ${m.value.trim()}" to "Preference")
            }

        // 5. Work / Study / Goal / Plans
        Regex("(?:main|mai|i)\\s+(.{3,35}?)\\s+(?:kaam karta|kaam karti|study karta|padhai karta|padhai karti|prepare kar raha|taiyari kar raha|exam hai)", RegexOption.IGNORE_CASE)
            .find(trimmed)?.let { m ->
                out.add("Work/Study: ${m.value.trim()}" to "Goal")
            }

        Regex("(?:kal|aaj|parso|iss week|next week)\\s+(?:mujhe|humko|mera)\\s+(.{5,60})", RegexOption.IGNORE_CASE)
            .find(trimmed)?.let { m ->
                if (!lower.contains("kya") && !lower.contains("batao")) {
                    out.add("Plan: ${m.value.trim()}" to "Reminder")
                }
            }

        // 6. Routine / Wakeup / Habit
        Regex("(?:main|mai)\\s+(?:roz|daily|har roz|subah|raat ko)\\s+(.{4,45})", RegexOption.IGNORE_CASE)
            .find(trimmed)?.let { m ->
                out.add("Daily routine: ${m.value.trim()}" to "Routine")
            }

        // 7. Important Reminders / Upcoming events
        val isReminderHint = lower.contains("remind") || lower.contains("yaad dila") ||
            lower.contains("meeting") || lower.contains("interview") ||
            lower.contains("exam") || lower.contains("doctor") ||
            lower.contains("appointment") || lower.contains("birthday") ||
            lower.contains("flight") || lower.contains("train")
        if (isReminderHint && trimmed.length >= 10) {
            out.add("Reminder/Event: $trimmed" to "Reminder")
        }

        // 8. Mood / Emotional state
        detectUserMoodLabel(trimmed)?.let { moodLabel ->
            out.add("Recent mood: $moodLabel" to "Mood")
        }

        return out.distinctBy { normalize(it.first) }
    }

    /**
     * Inserts non-duplicate memories and updates profile name/city if learned naturally.
     */
    suspend fun saveUniqueMemories(
        candidates: List<Pair<String, String>>,
        dao: MayaDao,
        prefs: MayaPreferencesRepository? = null,
        currentSettings: MayaUserSettings? = null,
        notifyIfAdded: Boolean = false,
    ): Int {
        if (candidates.isEmpty()) return 0
        val existing = dao.getAllMemories().toMutableList()
        var added = 0
        val addedTexts = mutableListOf<String>()

        for ((rawContent, rawCategory) in candidates) {
            val content = rawContent.trim()
            if (content.length < 4) continue
            if (containsSensitiveInfo(content)) continue
            if (isDuplicateMemory(content, existing)) continue

            val category = rawCategory.ifBlank { "General" }
            val entity = MemoryEntity(content = content, category = category)
            dao.insertMemory(entity)
            existing.add(entity)
            added++
            addedTexts.add(content)

            // Sync user's name if empty
            if (prefs != null && currentSettings != null && currentSettings.userName.isBlank()) {
                Regex("User's name is\\s+([a-zA-Z]{2,20})", RegexOption.IGNORE_CASE)
                    .find(content)?.let { m ->
                        prefs.updateProfile(m.groupValues[1], currentSettings.userCity)
                    }
            }
        }

        if (notifyIfAdded && added > 0) {
            dao.insertNotice(
                NoticeEntity(
                    title = "Maya learned $added new ${if (added == 1) "memory" else "memories"}",
                    body = addedTexts.joinToString(" · "),
                    category = "Memory",
                )
            )
        }
        return added
    }

    /**
     * Called automatically after Home, Chat, Scanner, and Background Voice turns.
     */
    suspend fun learnFromTurn(
        userText: String,
        modelReply: String,
        dao: MayaDao,
        ai: MayaAiRepository,
        prefs: MayaPreferencesRepository,
        settings: MayaUserSettings,
        networkAvailable: Boolean,
    ) {
        if (!settings.autoLearnMemories) return
        val cleanedUser = userText.trim()
        if (cleanedUser.length < 5) return

        // 1. Instant local pattern learning (0 API cost, offline-ready)
        detectUserMoodLabel(cleanedUser)?.let { moodLabel ->
            runCatching { prefs.updateDetectedMood(moodLabel) }
        }
        val localFound = extractLocalMemories(cleanedUser)
        if (localFound.isNotEmpty()) {
            saveUniqueMemories(
                candidates = localFound,
                dao = dao,
                prefs = prefs,
                currentSettings = settings,
                notifyIfAdded = false,
            )
        }

        // 2. Intelligent Gemini memory extraction (runs quickly on meaningful turns or explicit memory requests)
        val count = turnCounter.incrementAndGet()
        val now = System.currentTimeMillis()
        val explicitTrigger = cleanedUser.lowercase().let {
            it.contains("yaad rakh") || it.contains("bhoolna mat") || it.contains("bhulna mat") ||
                it.contains("remember") || it.contains("meri habit") || it.contains("mere bare mein") ||
                it.contains("remind") || it.contains("favourite") || it.contains("favorite") ||
                it.contains("note kar") || it.contains("save kar")
        }
        val cooldownPassed = now - lastCloudExtractMs > 18_000L
        val wordCount = cleanedUser.split(" ").count { it.isNotBlank() }
        if (!networkAvailable || (!explicitTrigger && (!cooldownPassed || (count % 2 != 0 && wordCount < 5)))) {
            return
        }

        if (wordCount < 3 && !explicitTrigger) return

        extractMutex.withLock {
            lastCloudExtractMs = System.currentTimeMillis()
            runCatching {
                val recent = dao.getAllMessages().takeLast(24)
                val transcript = if (recent.size >= 2) {
                    recent.joinToString("\n") { "${it.role}: ${it.text}" }
                } else {
                    "user: $cleanedUser\nmodel: $modelReply"
                }
                val aiExtracted = ai.extractMemories(transcript)
                val saved = saveUniqueMemories(
                    candidates = aiExtracted,
                    dao = dao,
                    prefs = prefs,
                    currentSettings = settings,
                    notifyIfAdded = explicitTrigger,
                )
                if (saved > 0) {
                    Log.i(TAG, "Auto-learned $saved new memories from conversation")
                }
            }.onFailure { e ->
                Log.d(TAG, "Background memory extraction skipped: ${e.message}")
            }
        }
    }

    /**
     * Reads saved Preference memories to tailor vague requests like "koi achaa sa gaana bajao"
     * to artists/genres the user actually enjoys!
     */
    fun personalizeYouTubeQueryFromMemories(query: String, memories: List<MemoryEntity>, wasGenericRequest: Boolean): String {
        if (!wasGenericRequest || memories.isEmpty()) return query
        val musicMem = memories.firstOrNull { mem ->
            val lower = mem.content.lowercase()
            mem.category.equals("Preference", ignoreCase = true) &&
                (lower.contains("song") || lower.contains("gaana") || lower.contains("music") ||
                    lower.contains("singer") || lower.contains("arijit") || lower.contains("punjabi") ||
                    lower.contains("kishore") || lower.contains("lofi") || lower.contains("bhajan"))
        } ?: return query

        val cleaned = musicMem.content
            .replace(Regex("^(?:Likes|Favorite:|User likes)\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\b(music/songs|songs|song|gaane|gaana|is|hai)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (cleaned.length in 3..40) "$cleaned song" else query
    }

    /**
     * Deletes memories matching a user deletion query (e.g., "rahul", "music", "reminder").
     * Returns the count of deleted rows so callers can report the verified result.
     */
    suspend fun deleteMatchingMemories(query: String, dao: MayaDao): Int {
        val normQuery = normalize(query)
        if (normQuery.length < 2) return 0
        val tokens = normQuery.split(" ").filter { it.length >= 2 }.toSet()
        val all = dao.getAllMemories()
        val targets = all.filter { mem ->
            val normMem = normalize(mem.content)
            normMem.contains(normQuery) || (tokens.isNotEmpty() && tokens.all { tok -> normMem.contains(tok) })
        }
        targets.forEach { dao.deleteMemory(it) }
        return targets.size
    }
}
