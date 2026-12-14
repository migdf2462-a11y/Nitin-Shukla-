package com.example.control

import org.json.JSONObject

data class ScreenAutomationAction(
    val type: String,
    val target: String = "",
    val text: String = "",
    val delayMs: Long = 0L,
)

sealed interface MayaDeviceCommand {
    data class PlayYouTube(val query: String) : MayaDeviceCommand
    data class OpenApp(val appName: String) : MayaDeviceCommand
    data object AnswerCall : MayaDeviceCommand
    data object EndCall : MayaDeviceCommand
    data class MakeCall(val target: String) : MayaDeviceCommand
    data class Speakerphone(val on: Boolean) : MayaDeviceCommand
    data class Media(val action: MediaControlAction) : MayaDeviceCommand
    data class Volume(val increase: Boolean) : MayaDeviceCommand
    data class Mute(val mute: Boolean) : MayaDeviceCommand
    data class Torch(val on: Boolean) : MayaDeviceCommand
    data class Nav(val action: String) : MayaDeviceCommand
    data class Scroll(val forward: Boolean) : MayaDeviceCommand
    data class ClickText(val text: String) : MayaDeviceCommand
    data class TypeText(val text: String) : MayaDeviceCommand
    data class OpenPanel(val panel: String) : MayaDeviceCommand
    data class WebSearch(val query: String) : MayaDeviceCommand
    data class BackgroundMode(val enable: Boolean) : MayaDeviceCommand
    data class AutoAnswerMode(val enable: Boolean) : MayaDeviceCommand
    data class WhatsAppSend(val target: String, val message: String) : MayaDeviceCommand
    data class TimerSeconds(val seconds: Int) : MayaDeviceCommand
    data class AlarmTime(val hour: Int, val minute: Int) : MayaDeviceCommand
    data object GrantControlPermissions : MayaDeviceCommand
    data object OpenAccessibilitySettings : MayaDeviceCommand
    data object OpenControlHub : MayaDeviceCommand
    data object ActivateSos : MayaDeviceCommand
    data class AppSearchAndAct(val appName: String, val query: String) : MayaDeviceCommand
    data class SwipeGesture(val direction: String) : MayaDeviceCommand
    data object DoubleTapScreen : MayaDeviceCommand
    data object ReadScreen : MayaDeviceCommand
    data object OpenAlarms : MayaDeviceCommand
    data class NetworkToggle(val enable: Boolean, val wifiOnly: Boolean) : MayaDeviceCommand
    data class WakeWordMode(val enable: Boolean) : MayaDeviceCommand
    data object WakeAndUnlockPhone : MayaDeviceCommand
    data class SkipYouTubeAd(val nextIfNoAd: Boolean = false) : MayaDeviceCommand
    data object PlayLastSong : MayaDeviceCommand
    data class ExecuteScreenActions(val actions: List<ScreenAutomationAction>) : MayaDeviceCommand
    data class VoiceOnlyMode(val enable: Boolean) : MayaDeviceCommand
    data class CreateWebApp(val spec: String) : MayaDeviceCommand
    data class CreateCode(val language: String, val spec: String) : MayaDeviceCommand
    data class CreateDocument(val title: String, val spec: String) : MayaDeviceCommand
    data class GenerateImage(val prompt: String) : MayaDeviceCommand
    data class SeeUserWithCamera(val useFrontCamera: Boolean, val query: String) : MayaDeviceCommand
    data class ToggleMayaEyes(val enable: Boolean, val useFrontCamera: Boolean? = null) : MayaDeviceCommand
    data class RingerMode(val mode: String) : MayaDeviceCommand
}

enum class MayaEmotion {
    HAPPY,
    CARING,
    PLAYFUL,
    THINKING,
    NEUTRAL,
    ;

    companion object {
        fun fromRaw(raw: String?): MayaEmotion {
            return when (raw?.trim()?.uppercase()) {
                "HAPPY", "EXCITED", "CHEERFUL" -> HAPPY
                "CARING", "EMPATHETIC", "WARM", "SWEET", "LOVING" -> CARING
                "PLAYFUL", "WITTY", "TEASING", "FUNNY" -> PLAYFUL
                "THINKING", "CURIOUS", "FOCUSED" -> THINKING
                else -> NEUTRAL
            }
        }

        fun inferFromText(text: String): MayaEmotion {
            val lower = text.lowercase()
            return when {
                lower.contains("thak") || lower.contains("tension") || lower.contains("fikr") ||
                    lower.contains("dhyan") || lower.contains("aaram") || lower.contains("ghabrao") ||
                    lower.contains("sorry") || lower.contains("care") || lower.contains("rest") -> CARING
                lower.contains("haha") || lower.contains("pagal") || lower.contains("oye") ||
                    lower.contains("nakhre") || lower.contains("mazak") || lower.contains("chupke") ||
                    lower.contains("kya baat") -> PLAYFUL
                lower.contains("ho gaya") || lower.contains("arre haan") || lower.contains("khush") ||
                    lower.contains("mast") || lower.contains("chala rahi") || lower.contains("bajao") ||
                    lower.contains("yay") -> HAPPY
                lower.contains("ruko dekhti") || lower.contains("soch") || lower.contains("check") -> THINKING
                else -> NEUTRAL
            }
        }
    }
}

data class ParsedAiAction(
    val cleanReply: String,
    val command: MayaDeviceCommand?,
    val emotion: MayaEmotion = MayaEmotion.NEUTRAL,
    val needsFollowUp: Boolean = false,
    val heardTranscript: String = "",
)

object MayaCommandParser {

    private val ACTION_TAG_REGEX = Regex("\\[MAYA_CMD:\\s*([A-Z_]+)(?:\\s*\\|\\s*([^\\]]*))?\\s*\\]", RegexOption.IGNORE_CASE)

    private val NON_CREATIVE_CARD_REGEX = Regex("\\b(credit|debit|aadhar|aadhaar|pan|sim|sd|memory|voter|ration|atm|bank|gift|sim)\\s+card\\b")

    fun isWebsiteCreationRequest(rawInput: String): Boolean {
        val lower = rawInput.trim().lowercase()
        val hasHardwareOrBankCard = NON_CREATIVE_CARD_REGEX.containsMatchIn(lower)
        val hasGreetingOrVisualCard = !hasHardwareOrBankCard && (
            lower.contains("greeting card") ||
                lower.contains("birthday card") ||
                lower.contains("diwali card") ||
                lower.contains("holi card") ||
                lower.contains("eid card") ||
                lower.contains("anniversary card") ||
                lower.contains("wedding card") ||
                lower.contains("love card") ||
                lower.contains("wish card") ||
                lower.contains("invitation card") ||
                lower.contains("invitation") ||
                lower.contains("e-card") ||
                lower.contains("ecard") ||
                Regex("\\bcard\\b").containsMatchIn(lower)
            )
        val hasWebOrInteractiveArtifact = lower.contains("website") ||
            lower.contains("web site") ||
            lower.contains("webpage") ||
            lower.contains("web page") ||
            lower.contains("landing page") ||
            lower.contains("web app") ||
            lower.contains("webapp") ||
            lower.contains("html page") ||
            lower.contains("html file") ||
            lower.contains("portfolio") ||
            lower.contains("dashboard") ||
            lower.contains("quiz") ||
            lower.contains("calculator") ||
            lower.contains("flashcard") ||
            lower.contains("resume") ||
            lower.contains("biodata") ||
            lower.contains("tic tac toe") ||
            lower.contains("snake game") ||
            lower.contains("memory game") ||
            Regex("\\b(site|mini\\s*app|todo|to-do|game|invoice)\\b").containsMatchIn(lower) ||
            hasGreetingOrVisualCard
        val hasBuildVerb = lower.contains("create") ||
            lower.contains("banao") ||
            lower.contains("bana do") ||
            lower.contains("bana de") ||
            lower.contains("banani") ||
            lower.contains("banana") ||
            lower.contains("banaye") ||
            lower.contains("build") ||
            lower.contains("make") ||
            lower.contains("design") ||
            lower.contains("generate") ||
            lower.contains("taiyaar") ||
            lower.contains("tayyar") ||
            lower.contains("likh") ||
            lower.contains("code")
        return hasWebOrInteractiveArtifact && hasBuildVerb
    }

    fun detectCreationTask(rawInput: String): MayaDeviceCommand? {
        val text = rawInput.trim()
        if (text.isBlank()) return null
        val lower = text.lowercase()

        if (isWebsiteCreationRequest(text)) {
            return MayaDeviceCommand.CreateWebApp(text)
        }

        val hasBuildVerb = Regex(
            "\\b(create|banao|bana\\s+do|bana\\s+de|banani|banana|build|make|design|generate|write|likho|likh\\s+do|likh\\s+de|draft|prepare|taiyaar|tayyar|draw)\\b"
        ).containsMatchIn(lower)
        if (!hasBuildVerb) return null

        val codeLang = when {
            lower.contains("python") || Regex("\\bpy\\b").containsMatchIn(lower) -> "Python"
            lower.contains("kotlin") -> "Kotlin"
            lower.contains("javascript") || Regex("\\bjs\\b").containsMatchIn(lower) -> "JavaScript"
            lower.contains("typescript") -> "TypeScript"
            Regex("\\bjava\\b").containsMatchIn(lower) -> "Java"
            lower.contains("c++") || lower.contains("cpp") -> "C++"
            lower.contains("sql") -> "SQL"
            lower.contains("bash") || lower.contains("shell script") -> "Bash"
            lower.contains("html") || lower.contains("css") -> "HTML"
            lower.contains("script") || lower.contains("program") || lower.contains("algorithm") || lower.contains("code") -> "Code"
            else -> null
        }
        if (codeLang != null && !lower.contains("youtube") && !lower.contains("whatsapp")) {
            return MayaDeviceCommand.CreateCode(language = codeLang, spec = text)
        }

        val hasImageArtifact = Regex(
            "\\b(image|photo|picture|tasveer|pic|wallpaper|portrait|logo|illustration|painting|sketch|poster|avatar)\\b"
        ).containsMatchIn(lower)
        if (hasImageArtifact) {
            return MayaDeviceCommand.GenerateImage(prompt = text)
        }

        val docTitlePrefix = when {
            lower.contains("email") || Regex("\\bmail\\b").containsMatchIn(lower) -> "Email Draft"
            lower.contains("leave") && lower.contains("application") -> "Leave Application"
            lower.contains("application") || lower.contains("letter") -> "Letter / Application"
            lower.contains("essay") || lower.contains("article") || lower.contains("blog") -> "Article / Essay"
            lower.contains("notes") || lower.contains("summary") || lower.contains("study") -> "Study Notes"
            lower.contains("diet") || lower.contains("workout") || lower.contains("fitness") -> "Fitness & Diet Plan"
            lower.contains("itinerary") || lower.contains("trip plan") || lower.contains("travel plan") -> "Trip Itinerary"
            lower.contains("schedule") || lower.contains("timetable") || lower.contains("routine") || lower.contains("plan") -> "Action Plan"
            lower.contains("shayari") || lower.contains("poem") || lower.contains("kavita") -> "Shayari & Poetry"
            lower.contains("story") || lower.contains("kahani") -> "Story"
            lower.contains("speech") || lower.contains("caption") || lower.contains("bio") -> "Speech & Copy"
            lower.contains("recipe") -> "Recipe"
            lower.contains("report") || lower.contains("proposal") || lower.contains("document") -> "Document"
            else -> null
        }
        if (docTitlePrefix != null) {
            return MayaDeviceCommand.CreateDocument(title = docTitlePrefix, spec = text)
        }

        return null
    }

    fun parseDirect(rawInput: String): MayaDeviceCommand? {
        val text = rawInput.trim()
        if (isWebsiteCreationRequest(text) || detectCreationTask(text) != null) {
            return null
        }
        val lower = text.lowercase()
            .replace(Regex("^(?:hey|hi|hello|ok|okay|sun|suno|oye|are|arey)\\s+(?:maya|maaya|miya|ji)[,.:;!?\\s]+"), "")
            .replace(Regex("^(?:maya|maaya|miya)[,.:;!?\\s]+"), "")
            .replace(Regex("\\b(youbte|youtub|utube|you tube)\\b"), "youtube")
            .replace(Regex("\\b(whtsapp|watsapp|whatsaap|whastapp|whatspp|wp)\\b"), "whatsapp")
            .replace(Regex("\\b(pattle|patrn|pattrn|patern)\\b"), "pattern")
            .replace(Regex("\\b(masssge|massege|massage|mesage|msg)\\b"), "message")
            .replace(Regex("\\b(dudhkar|dhundkar|dhundhkar|dhundh kar|dhoondh kar|dhoondhkar)\\b"), "dhundhkar")
            .replace(Regex("\\b(gana|gane)\\b"), "gaana")
            .replace(Regex("\\b(bajo|bajoo|bajaa|bajado)\\b"), "bajao")
            .replace(Regex("\\b(per|pai)\\b"), "par")
            .replace(Regex("permis+on[s]?"), "permission")
            .trim()
        if (lower.isBlank()) return null

        // Avoid intercepting multi-sentence AI prompts (e.g., quick pills asking for suggestions)
        if (lower.startsWith("suggest ") || lower.startsWith("share one ") || lower.startsWith("ask me ") || lower.startsWith("give me a quick")) {
            return null
        }

        // Route multi-step third-party app commands (e.g., "open ChatGPT, type ..., and click Send")
        // directly to Gemini so it generates a full structured JSON action sequence for AccessibilityService.
        val hasMultiStepScreenChain =
            (lower.contains("open") || lower.contains("kholo") || lower.contains("launch") || lower.contains("chatgpt") || lower.contains("chat gpt")) &&
                (
                    lower.contains("type ") ||
                        lower.contains("likh") ||
                        lower.contains("prompt") ||
                        lower.contains("click ") ||
                        lower.contains("tap ") ||
                        lower.contains("send") ||
                        lower.contains("bhejo") ||
                        lower.contains("ask ") ||
                        lower.contains("pooch") ||
                        lower.contains("and then") ||
                        lower.contains("aur fir") ||
                        lower.contains("aur phir")
                    )
        if (hasMultiStepScreenChain && !lower.contains("whatsapp")) {
            return null
        }

        // -2. Live Maya Eyes / Camera Vision ("mujhe dekho", "main kaisa lag raha", "mere saamne kya hai", "maya eyes on/off")
        if (
            lower.contains("maya eyes") || lower.contains("camera vision") ||
            lower.contains("dekhna shuru") || lower.contains("dekhna band") ||
            lower.contains("camera band") || lower.contains("eyes band") ||
            lower.contains("eyes off") || lower.contains("eyes on")
        ) {
            val disable = lower.contains("off") || lower.contains("band") || lower.contains("stop") || lower.contains("close")
            val lensFront = when {
                lower.contains("back") || lower.contains("peeche") || lower.contains("piche") || lower.contains("rear") -> false
                lower.contains("front") || lower.contains("selfie") || lower.contains("mujhe") -> true
                else -> null
            }
            return MayaDeviceCommand.ToggleMayaEyes(enable = !disable, useFrontCamera = lensFront)
        }
        val asksSelfieLook = lower.contains("mujhe dekho") || lower.contains("mujhe dekh") ||
            lower.contains("dekh ke batao") || lower.contains("dekhkar batao") ||
            lower.contains("kaisa lag raha") || lower.contains("kaisi lag rahi") ||
            lower.contains("kaise lag rahe") || lower.contains("mera chehra") ||
            lower.contains("mera mood dekh") || lower.contains("mera look") ||
            lower.contains("look at me") || lower.contains("see me") ||
            lower.contains("how do i look") || lower.contains("batao main kaisa")
        val asksFrontOrRearObject = lower.contains("mere saamne kya") || lower.contains("mere samne kya") ||
            lower.contains("saamne kya hai") || lower.contains("samne kya hai") ||
            lower.contains("what is in front") || lower.contains("back camera se dekho") ||
            lower.contains("ye kya hai dekh") || lower.contains("yeh kya hai dekh") ||
            lower.contains("camera se dekho")
        if (asksSelfieLook || asksFrontOrRearObject) {
            val useFront = if (asksFrontOrRearObject && !asksSelfieLook) false else true
            return MayaDeviceCommand.SeeUserWithCamera(useFrontCamera = useFront, query = text)
        }

        // -1. SOS Emergency activation ("maya sos activate kar do", "sos bhejo", "emergency")
        if (
            lower.contains("sos") ||
            lower.contains("emergency") ||
            lower.contains("bachao")
        ) {
            return MayaDeviceCommand.ActivateSos
        }

        // 0. Permission / Full control / Accessibility direct triggers
        if (
            lower.contains("permission") ||
            lower.contains("full control") ||
            lower.contains("phone ka control") ||
            lower.contains("control do") ||
            lower.contains("control le lo")
        ) {
            return if (lower.contains("accessibility")) {
                MayaDeviceCommand.OpenAccessibilitySettings
            } else {
                MayaDeviceCommand.GrantControlPermissions
            }
        }
        if (lower.contains("accessibility")) {
            return MayaDeviceCommand.OpenAccessibilitySettings
        }
        if (lower.contains("control hub") || lower.contains("control panel")) {
            return MayaDeviceCommand.OpenControlHub
        }

        // 1. Background service & 24/7 Wake-Word & Voice-Only mode
        if (lower.contains("voice only") || lower.contains("voice-only") || lower.contains("hands free") || lower.contains("hands-free") || lower.contains("continuous mode")) {
            val enable = !(lower.contains("off") || lower.contains("band") || lower.contains("stop") || lower.contains("disable"))
            return MayaDeviceCommand.VoiceOnlyMode(enable)
        }
        if (lower.contains("wake word") || lower.contains("wake-word") || lower.contains("always listen") || lower.contains("24/7") || lower.contains("24 7")) {
            val enable = !(lower.contains("off") || lower.contains("band") || lower.contains("stop") || lower.contains("disable"))
            return MayaDeviceCommand.WakeWordMode(enable)
        }
        if ((lower.contains("background") && (lower.contains("band") || lower.contains("stop") || lower.contains("off")))) {
            return MayaDeviceCommand.BackgroundMode(false)
        }
        if (lower.contains("background") && (lower.contains("chal") || lower.contains("on") || lower.contains("start") || lower.contains("enable") || lower.contains("me"))) {
            return MayaDeviceCommand.BackgroundMode(true)
        }

        // 1b. Phone wake / unlock / replay saved gesture ("maya open phone", "phone kholo", "pattern kholo")
        if (
            lower.contains("open my phone") || lower.contains("open the phone") ||
            lower.contains("open phone") || lower.contains("phone open") ||
            lower.contains("unlock my phone") || lower.contains("unlock the phone") ||
            lower.contains("phone khol") || lower.contains("mera phone khol") ||
            lower.contains("my phone khol") || lower.contains("phone unlock") ||
            lower.contains("unlock phone") || lower.contains("unlock karo") ||
            lower.contains("mobile khol") || lower.contains("device khol") ||
            lower.contains("device unlock") || lower.contains("tala khol") ||
            lower.contains("taala khol") || lower.contains("lockscreen khol") ||
            lower.contains("lock screen khol") || lower.contains("phone ka lock khol") ||
            lower.contains("lock khol") || lower.contains("lock open") ||
            lower.contains("pattern khol") || lower.contains("pattern chalao") ||
            lower.contains("pattern unlock") || lower.contains("gesture chalao") ||
            lower.contains("screen khol") || lower.contains("wake up phone")
        ) {
            return MayaDeviceCommand.WakeAndUnlockPhone
        }

        // 1c. Internet / Mobile Data / Wi-Fi toggle ("net on karo", "internet on", "data on", "wifi off")
        val hasNetWord = Regex("\\b(net|internet|wifi|wi-fi|mobile data|data)\\b").containsMatchIn(lower)
        if (hasNetWord && (lower.contains("on") || lower.contains("chalu") || lower.contains("chalao") || lower.contains("start") || lower.contains("enable") || lower.contains("kholo") || lower.contains("khol"))) {
            return MayaDeviceCommand.NetworkToggle(enable = true, wifiOnly = lower.contains("wifi") || lower.contains("wi-fi"))
        }
        if (hasNetWord && (lower.contains("off") || lower.contains("band") || lower.contains("stop") || lower.contains("disable"))) {
            return MayaDeviceCommand.NetworkToggle(enable = false, wifiOnly = lower.contains("wifi") || lower.contains("wi-fi"))
        }

        // 2. Busy Mode / Auto-Answer Calls toggle (normal + WhatsApp calls)
        if (
            lower.contains("auto answer") || lower.contains("auto-answer") ||
            lower.contains("busy mode") || lower.contains("main busy") || lower.contains("mai busy") ||
            lower.contains("busy hu") || lower.contains("busy hoon") ||
            lower.contains("call utha lena") || lower.contains("call utha liya") ||
            lower.contains("calls utha lena") || lower.contains("sab call uthao")
        ) {
            val disable = lower.contains("off") || lower.contains("band") || lower.contains("disable") ||
                lower.contains("free ho gaya") || lower.contains("free hoon") || lower.contains("not busy")
            return MayaDeviceCommand.AutoAnswerMode(!disable)
        }

        // 3. Incoming call receive / answer / reject (normal + WhatsApp calls)
        if (
            lower.contains("call receive") || lower.contains("call uthao") ||
            lower.contains("call utha lo") || lower.contains("whatsapp call uthao") ||
            lower.contains("phone uthao") || lower.contains("answer call") ||
            lower.contains("answer the call") || lower.contains("pick up") ||
            lower.contains("pickup call") || lower.contains("receive call") ||
            lower == "uthao" || lower == "receive karo"
        ) {
            return MayaDeviceCommand.AnswerCall
        }

        if (
            lower.contains("call cut") || lower.contains("call kaat") ||
            lower.contains("end call") || lower.contains("reject call") ||
            lower.contains("disconnect call") || lower.contains("phone kaat")
        ) {
            return MayaDeviceCommand.EndCall
        }

        if (lower.contains("speaker on")) return MayaDeviceCommand.Speakerphone(true)
        if (lower.contains("speaker off") || lower.contains("speaker band")) return MayaDeviceCommand.Speakerphone(false)

        // 4. Make a phone call ("mummy ko call lagao", "call rahul", "dial 98...")
        val callPatterns = listOf(
            Regex("^(?:call|dial|phone lagao|call lagao|call karo)\\s+(.+)$"),
            Regex("^(.+?)\\s+(?:ko|pe|par)\\s+(?:call|phone)\\s+(?:lagao|karo|laga do|mila do)$"),
        )
        for (p in callPatterns) {
            val m = p.find(lower)
            if (m != null) {
                val target = m.groupValues[1]
                    .removePrefix("to ")
                    .trim()
                if (target.isNotBlank() && !target.contains("receive") && !target.contains("uthao")) {
                    return MayaDeviceCommand.MakeCall(target)
                }
            }
        }

        // 5. YouTube / Song playback (smartly turns vague requests like "achaa sa gaana" into real hit songs,
        // and remembers "wahi gaana phir se bajao" as PlayLastSong)
        val isLastSongReplay = (
            lower.contains("wahi") || lower.contains("wohi") || lower.contains("vahi") ||
                lower.contains("same song") || lower.contains("same gaana") ||
                lower.contains("pichla") || lower.contains("pichhla") ||
                lower.contains("last song") || lower.contains("last gaana") ||
                lower.contains("it again") || lower == "phir se bajao" || lower == "fir se bajao" ||
                lower == "phir se gaana bajao" || lower == "fir se gaana bajao"
            ) && (
            lower.contains("bajao") || lower.contains("chalao") || lower.contains("play") ||
                lower.contains("sunao") || lower.contains("lagao")
            )
        if (isLastSongReplay) {
            return MayaDeviceCommand.PlayLastSong
        }

        val ytExplicit = listOf(
            Regex("(?:youtube|yt)\\s*(?:se|pe|par|me|mein|on)?\\s+(.+?)\\s*(?:gaana|song|video)?\\s*(?:search karke)?\\s*(?:bajao|baja|chalao|chala do|play|play karo|lagao|sunao)$"),
            Regex("(?:play|bajao|chalao|sunao|lagao)\\s+(.+?)\\s+(?:on|in|pe|par|me|mein|se)\\s+(?:youtube|yt)$"),
            Regex("(?:youtube|yt)\\s+(?:play|search)\\s+(.+)$"),
            Regex("^(?:gaana|song|music)\\s+(?:bajao|chalao|play|sunao|lagao)\\s+(.+)$"),
            Regex("^(?:play|bajao|chalao|sunao|lagao)\\s+(.+?)\\s*(?:gaana|song)?$"),
            Regex("^(.+?)\\s+(?:gaana|song|music)\\s*(?:bajao|baja|chalao|chala do|play|sunao|lagao)$"),
            Regex("^(.+?)\\s+(?:bajao|baja do|sunao|lagao)$"),
        )
        val nonMusicKeywords = setOf(
            "chess", "ludo", "carrom", "snakes", "game", "alarm", "timer", "torch",
            "speaker", "background", "net", "internet", "wifi", "wi-fi", "data", "pattern", "gesture"
        )
        for (p in ytExplicit) {
            val m = p.find(lower)
            if (m != null) {
                val rawCapture = m.groupValues[1].trim()
                if (nonMusicKeywords.none { rawCapture.contains(it) }) {
                    val smartSong = smartYouTubeQuery(rawCapture)
                    return MayaDeviceCommand.PlayYouTube(smartSong)
                }
            }
        }
        if ((lower.contains("youtube") || lower.contains("gaana") || lower.contains("song")) &&
            (lower.contains("bajao") || lower.contains("play") || lower.contains("chalao") || lower.contains("sunao") || lower.contains("lagao"))
        ) {
            return MayaDeviceCommand.PlayYouTube(smartYouTubeQuery(lower))
        }

        // 5b. YouTube Ad Skip & Song/Video Skip ("skip ad", "ad skip karo", "skip karo", "gaana skip")
        if (
            lower.contains("skip ad") || lower.contains("skip ads") ||
            lower.contains("ad skip") || lower.contains("add skip") ||
            lower.contains("ad hatao") || lower.contains("ads hatao")
        ) {
            return MayaDeviceCommand.SkipYouTubeAd(nextIfNoAd = false)
        }
        if (
            lower == "skip" || lower == "skip karo" || lower == "skip it" ||
            lower.contains("gaana skip") || lower.contains("song skip") ||
            lower.contains("video skip") || lower.contains("skip song") ||
            lower.contains("skip video") || lower.contains("youtube skip")
        ) {
            return MayaDeviceCommand.SkipYouTubeAd(nextIfNoAd = true)
        }

        // 6. Media playback keys
        if (lower == "pause" || lower.contains("gaana roko") || lower.contains("pause music") || lower.contains("music pause") || lower.contains("video pause")) {
            return MayaDeviceCommand.Media(MediaControlAction.PLAY_PAUSE)
        }
        if (lower == "resume" || lower.contains("play pause") || lower.contains("resume music")) {
            return MayaDeviceCommand.Media(MediaControlAction.PLAY_PAUSE)
        }
        if (lower.contains("next song") || lower.contains("agla gaana") || lower.contains("next video") || lower.contains("agla video") || lower == "next") {
            return MayaDeviceCommand.SkipYouTubeAd(nextIfNoAd = true)
        }
        if (lower.contains("previous song") || lower.contains("pichhla gaana") || lower == "previous") {
            return MayaDeviceCommand.Media(MediaControlAction.PREVIOUS)
        }
        if (lower.contains("stop music") || lower.contains("gaana band")) {
            return MayaDeviceCommand.Media(MediaControlAction.STOP)
        }

        // 7. Volume & Flashlight
        if (lower.contains("volume up") || lower.contains("awaz badhao") || lower.contains("volume badhao") || lower.contains("sound badhao")) {
            return MayaDeviceCommand.Volume(true)
        }
        if (lower.contains("volume down") || lower.contains("awaz kam") || lower.contains("volume kam") || lower.contains("sound kam")) {
            return MayaDeviceCommand.Volume(false)
        }
        if (lower == "mute" || lower.contains("mute karo") || lower.contains("awaz band")) {
            return MayaDeviceCommand.Mute(true)
        }
        if (lower == "unmute" || lower.contains("unmute karo")) {
            return MayaDeviceCommand.Mute(false)
        }
        if (lower.contains("torch on") || lower.contains("flashlight on") || lower.contains("flash on") || lower.contains("torch jala")) {
            return MayaDeviceCommand.Torch(true)
        }
        if (lower.contains("torch off") || lower.contains("flashlight off") || lower.contains("torch band") || lower.contains("flashlight band")) {
            return MayaDeviceCommand.Torch(false)
        }

        // 8. Accessibility global navigation & screen interaction
        if (lower == "back" || lower == "back jao" || lower == "go back" || lower == "pichhe jao") {
            return MayaDeviceCommand.Nav("back")
        }
        if (lower == "home" || lower == "home screen" || lower == "home jao" || lower == "go home") {
            return MayaDeviceCommand.Nav("home")
        }
        if (lower.contains("recent apps") || lower == "recents") {
            return MayaDeviceCommand.Nav("recents")
        }
        if (lower.contains("notifications kholo") || lower.contains("open notifications")) {
            return MayaDeviceCommand.Nav("notifications")
        }
        if (lower.contains("quick settings")) {
            return MayaDeviceCommand.Nav("quick_settings")
        }
        if (lower.contains("screenshot")) {
            return MayaDeviceCommand.Nav("screenshot")
        }
        if (lower.contains("lock screen") || lower.contains("screen lock")) {
            return MayaDeviceCommand.Nav("lock")
        }
        if (lower.contains("scroll down") || lower.contains("neeche scroll")) {
            return MayaDeviceCommand.Scroll(true)
        }
        if (lower.contains("scroll up") || lower.contains("upar scroll")) {
            return MayaDeviceCommand.Scroll(false)
        }
        if (lower.contains("swipe left") || lower.contains("left swipe") || lower.contains("baayein swipe")) {
            return MayaDeviceCommand.SwipeGesture("left")
        }
        if (lower.contains("swipe right") || lower.contains("right swipe") || lower.contains("daayein swipe")) {
            return MayaDeviceCommand.SwipeGesture("right")
        }
        if (lower.contains("double tap") || lower == "like karo" || lower == "reel like karo") {
            return MayaDeviceCommand.DoubleTapScreen
        }
        if (lower.contains("read screen") || lower.contains("screen padho") || lower.contains("screen par kya") || lower.contains("screen pe kya")) {
            return MayaDeviceCommand.ReadScreen
        }

        val clickMatch = Regex("^(?:click|tap|press)\\s+(.+)$").find(lower)
            ?: Regex("^(.+?)\\s+(?:pe|par)?\\s*(?:click karo|dabao|tap karo)$").find(lower)
        if (clickMatch != null) {
            val target = clickMatch.groupValues[1].trim()
            if (target.isNotBlank()) return MayaDeviceCommand.ClickText(target)
        }

        val typeMatch = Regex("^(?:type|likho)\\s+(.+)$", RegexOption.IGNORE_CASE).find(text)
        if (typeMatch != null) {
            return MayaDeviceCommand.TypeText(typeMatch.groupValues[1].trim())
        }

        // 8b. Automatic Alarms & Timers (Hinglish & English)
        if (lower.contains("alarm dikhao") || lower.contains("alarms dikhao") || lower.contains("show alarm")) {
            return MayaDeviceCommand.OpenAlarms
        }
        parseAlarmCommand(lower)?.let { return it }

        val minTimerMatch = Regex("(\\d+)\\s*(?:min|minute|minutes)\\s*(?:ka\\s*|ke\\s*|baad\\s*)?(?:timer|alarm|uthana|utha dena|jagana)").find(lower)
        if (minTimerMatch != null) {
            val mins = minTimerMatch.groupValues[1].toIntOrNull() ?: 1
            return MayaDeviceCommand.TimerSeconds(mins * 60)
        }
        val hourTimerMatch = Regex("(\\d+)\\s*(?:hr|hrs|hour|hours|ghante|ghanta)\\s*(?:baad|ka|ke)?\\s*(?:timer|alarm|uthana|utha dena)").find(lower)
        if (hourTimerMatch != null) {
            val hrs = hourTimerMatch.groupValues[1].toIntOrNull() ?: 1
            return MayaDeviceCommand.TimerSeconds(hrs * 3600)
        }

        // 9. Settings panels & Ringer Modes
        if (lower.contains("silent mode") || lower.contains("phone silent") || lower == "silent karo") {
            return MayaDeviceCommand.RingerMode("silent")
        }
        if (lower.contains("vibrate mode") || lower.contains("vibration mode") || lower.contains("vibrate karo")) {
            return MayaDeviceCommand.RingerMode("vibrate")
        }
        if (lower.contains("ring mode") || lower.contains("normal mode") || lower.contains("ringer on")) {
            return MayaDeviceCommand.RingerMode("normal")
        }
        if (lower.contains("wifi settings") || lower.contains("wi-fi settings")) return MayaDeviceCommand.OpenPanel("wifi")
        if (lower.contains("bluetooth settings") || lower.contains("bluetooth kholo")) return MayaDeviceCommand.OpenPanel("bluetooth")
        if (lower.contains("hotspot settings") || lower.contains("hotspot kholo")) return MayaDeviceCommand.OpenPanel("hotspot")
        if (lower.contains("location settings") || lower.contains("gps settings")) return MayaDeviceCommand.OpenPanel("location")
        if (lower.contains("display settings") || lower.contains("brightness settings")) return MayaDeviceCommand.OpenPanel("display")
        if (lower.contains("battery settings")) return MayaDeviceCommand.OpenPanel("battery")
        if (lower.contains("storage settings")) return MayaDeviceCommand.OpenPanel("storage")
        if (lower.contains("accessibility settings")) return MayaDeviceCommand.OpenPanel("accessibility")

        // 10. WhatsApp quick message (supports multi-word contact names, contact lookup & Hinglish phrasings)
        val waSource = text.trim()
            .replace(Regex("^(?:hey|hi|hello|ok|okay|sun|suno|oye|are|arey)\\s+(?:maya|maaya|miya|ji)[,.:;!?\\s]+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^(?:maya|maaya|miya)[,.:;!?\\s]+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\b(whtsapp|watsapp|whatsaap|whastapp|whatspp|wp)\\b", RegexOption.IGNORE_CASE), "whatsapp")
            .replace(Regex("\\b(dudhkar|dhundkar|dhundhkar|dhundh kar|dhoondh kar|dhoondhkar)\\b", RegexOption.IGNORE_CASE), "dhundhkar")
            .replace(Regex("\\b(masssge|massege|massage|mesage|msg)\\b", RegexOption.IGNORE_CASE), "message")
            .trim()
        val waPatterns = listOf(
            Regex("^whatsapp\\s+(?:contact\\s+)?([a-zA-Z0-9+][a-zA-Z0-9+\\s]{0,30}?)\\s+dhundhkar\\s+(?:message\\s+)?(.+?)(?:\\s+(?:bhejo|bhej do|send karo|send|sent|karo|likho))?$", RegexOption.IGNORE_CASE),
            Regex("^whatsapp\\s+(?:pe|par|se|to|on|me|mein|contact)?\\s*([a-zA-Z0-9+][a-zA-Z0-9+\\s]{0,30}?)\\s+(?:ko|to)\\s+(?:dhundhkar\\s+)?(?:message\\s+(?:karo|bhejo|likho)\\s+)?(.+?)(?:\\s+(?:bhejo|bhej do|send karo|send|sent|karo|likho))?$", RegexOption.IGNORE_CASE),
            Regex("^([a-zA-Z0-9+][a-zA-Z0-9+\\s]{0,30}?)\\s+ko\\s+whatsapp\\s+(?:pe|par|karo|bhejo|mein|se)?\\s*(.+?)(?:\\s+(?:bhejo|bhej do|send karo|send|sent|likho))?$", RegexOption.IGNORE_CASE),
            Regex("^(?:send\\s+)?whatsapp\\s+(?:message\\s+)?(?:to\\s+)?([a-zA-Z0-9+]+)\\s+(.+)$", RegexOption.IGNORE_CASE),
        )
        for (p in waPatterns) {
            val m = p.find(waSource)
            if (m != null) {
                val target = m.groupValues[1]
                    .replace(Regex("\\b(contact|pe|par|se|ka|ko|dhundhkar)\\b", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                val msg = m.groupValues[2]
                    .replace(Regex("^(?:message|ki|that|bolna|likhna|likho|bolo)\\s+", RegexOption.IGNORE_CASE), "")
                    .trim()
                if (target.isNotBlank() && msg.isNotBlank() &&
                    !target.equals("kholo", true) && !target.equals("open", true)
                ) {
                    return MayaDeviceCommand.WhatsAppSend(target, msg)
                }
            }
        }

        // 10b. Universal In-App Search & Control ("spotify pe kesariya bajao", "flipkart pe shoes search karo", "search pizza on swiggy")
        val appSearchOnMatch = Regex("^(?:search|play|find|open|dhundho|khojo)\\s+(.+?)\\s+(?:on|in|pe|par|mein)\\s+([a-zA-Z0-9 ]+)$").find(lower)
        if (appSearchOnMatch != null) {
            val q = appSearchOnMatch.groupValues[1].trim()
            val app = appSearchOnMatch.groupValues[2].trim()
            if (app == "google" || app == "web") {
                return MayaDeviceCommand.WebSearch(q)
            }
            if (app == "youtube" || app == "yt") {
                return MayaDeviceCommand.PlayYouTube(q)
            }
            if (q.isNotBlank() && app.isNotBlank()) {
                return MayaDeviceCommand.AppSearchAndAct(app, q)
            }
        }
        val appPrefixedMatch = Regex("^([a-zA-Z][a-zA-Z0-9 ]{1,18})\\s+(?:pe|par|mein|me|on|in)\\s+(.+?)\\s+(?:search karo|search|dhundho|khojo|chalao|bajao|play karo|play|dikhao|kholo|order karo|mangao)$").find(lower)
        if (appPrefixedMatch != null) {
            val app = appPrefixedMatch.groupValues[1].trim()
            val q = appPrefixedMatch.groupValues[2].trim()
            if (app == "google") return MayaDeviceCommand.WebSearch(q)
            if (app == "youtube" || app == "yt") return MayaDeviceCommand.PlayYouTube(q)
            if (app.isNotBlank() && q.isNotBlank() && app != "screen") {
                return MayaDeviceCommand.AppSearchAndAct(app, q)
            }
        }

        // 11. Web Search
        val searchMatch = Regex("^(?:google|search)\\s+(?:pe|par|for)?\\s*(.+)$").find(lower)
            ?: Regex("^(.+?)\\s+(?:google pe|search karo)$").find(lower)
        if (searchMatch != null && !lower.contains("youtube")) {
            val q = searchMatch.groupValues[1].trim()
            if (q.isNotBlank()) return MayaDeviceCommand.WebSearch(q)
        }

        // 12. Open any installed app ("whatsapp kholo", "open instagram", "launch spotify")
        val openPatterns = listOf(
            Regex("^(?:open|launch|start|kholo|chalao)\\s+(.+)$"),
            Regex("^(.+?)\\s+(?:app\\s+)?(?:kholo|khol do|open karo|chalao|chala do|launch karo)$"),
        )
        for (p in openPatterns) {
            val m = p.find(lower)
            if (m != null) {
                val app = m.groupValues[1]
                    .replace(Regex("\\b(app|please|zara)\\b"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                if (app.isNotBlank()) return MayaDeviceCommand.OpenApp(app)
            }
        }

        return null
    }

    private fun parseAlarmCommand(lower: String): MayaDeviceCommand.AlarmTime? {
        val hasWakeIntent = lower.contains("alarm") ||
            lower.contains("utha") ||
            lower.contains("jagana") ||
            lower.contains("jagna") ||
            lower.contains("wake me")
        if (!hasWakeIntent) return null
        if (lower.contains("timer")) return null

        val isPmWord = lower.contains("shaam") || lower.contains("evening") ||
            lower.contains("raat") || lower.contains("night") ||
            lower.contains("dopahar") || lower.contains("afternoon") ||
            Regex("\\bpm\\b").containsMatchIn(lower)
        val isAmWord = lower.contains("subah") || lower.contains("morning") ||
            Regex("\\bam\\b").containsMatchIn(lower)

        val saade = Regex("\\bsaade\\s+(\\d{1,2})\\b").find(lower)
        val sawa = Regex("\\bsawa\\s+(\\d{1,2})\\b").find(lower)
        val numeric = Regex("\\b(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?\\s*(?:baje|o'clock|ka|ko)?").find(lower)

        var rawHour: Int? = null
        var rawMin = 0
        var inlineAmPm = ""

        when {
            saade != null -> {
                rawHour = saade.groupValues[1].toIntOrNull()
                rawMin = 30
            }
            sawa != null -> {
                rawHour = sawa.groupValues[1].toIntOrNull()
                rawMin = 15
            }
            numeric != null -> {
                rawHour = numeric.groupValues[1].toIntOrNull()
                rawMin = numeric.groupValues[2].toIntOrNull() ?: 0
                inlineAmPm = numeric.groupValues[3].lowercase()
            }
        }

        if (rawHour == null) {
            // Default morning wake-up if user asks for "subah utha dena" / "time se uthana alarm"
            return if (isAmWord || lower.contains("time se") || lower.contains("tim se")) {
                MayaDeviceCommand.AlarmTime(6, 0)
            } else {
                null
            }
        }

        var hour = rawHour.coerceIn(0, 23)
        val min = rawMin.coerceIn(0, 59)
        if (inlineAmPm == "pm" || (inlineAmPm.isEmpty() && isPmWord)) {
            if (hour in 1..11) hour += 12
        } else if (inlineAmPm == "am" || isAmWord) {
            if (hour == 12) hour = 0
        }
        return MayaDeviceCommand.AlarmTime(hour, min)
    }

    private var curatedSongCursor = 0

    private val curatedHitSongs = listOf(
        "Kesariya Arijit Singh",
        "Chaleya Jawan Song",
        "Apna Bana Le Arijit Singh",
        "Heeriye Jasleen Royal",
        "Tum Hi Ho Arijit Singh",
        "Tere Vaaste Zara Hatke",
        "O Maahi Dunki Song",
    )

    fun isCuratedAutoPick(query: String): Boolean = query in curatedHitSongs

    fun smartYouTubeQuery(rawInput: String): String {
        val lower = rawInput.lowercase()
            .replace(
                Regex("\\b(youtube|yt|pe|par|me|mein|on|in|gaana|gane|song|songs|video|music|search|karke|krke|kar|dhund|dhundh|dhundho|khoj|khojo|khud|bajao|baja|bajaye|chalao|chala|do|dena|play|karo|sunao|lagao|please|plz|zara|ek|koi|accha|achaa|achha|acha|acche|badiya|badhiya|mast|super|best|nice|good|awesome|pyara|sa|si|se|wala|wali|wale|yaar|bhai|maya|mera|mere|mood|ke|hisab)\\b"),
                " "
            )
            .replace(Regex("\\s+"), " ")
            .trim()

        // Mood/genre-aware smart picks when user asks generally
        return when {
            lower == "romantic" || lower == "love" || lower == "pyar" -> "Apna Bana Le Arijit Singh"
            lower == "sad" || lower == "dukh" || lower == "dard" -> "Agar Tum Saath Ho Arijit Singh"
            lower == "party" || lower == "dance" || lower == "dj" -> "Kala Chashma Song"
            lower == "punjabi" -> "Softly Karan Aujla"
            lower == "lofi" || lower == "chill" -> "Kesariya Lofi Slowed Reverb"
            lower == "bhajan" || lower == "bhakti" || lower == "devotional" -> "Ram Siya Ram Song"
            lower == "old" || lower == "purana" || lower == "retro" -> "Lag Ja Gale Lata Mangeshkar"
            lower.isBlank() || lower == "hindi" || lower == "new" || lower == "trending" -> {
                val pick = curatedHitSongs[curatedSongCursor % curatedHitSongs.size]
                curatedSongCursor++
                pick
            }
            else -> lower
        }
    }

    private val CODE_FENCE_JSON_REGEX = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
    private val SYSTEM_CONTEXT_ECHO_REGEX = Regex("\\[SYSTEM_CONTEXT:[^\\]]*\\]", RegexOption.IGNORE_CASE)
    private val STREAM_REPLY_KEY_REGEX = Regex("\"reply\"\\s*:\\s*\"")
    private val STREAM_EMOTION_REGEX = Regex("\"emotion\"\\s*:\\s*\"([A-Za-z_]+)\"")

    fun extractPartialEmotion(rawText: String): MayaEmotion? {
        val m = STREAM_EMOTION_REGEX.find(rawText) ?: return null
        return MayaEmotion.fromRaw(m.groupValues[1])
    }

    /**
     * Extracts readable spoken text during live Gemini streaming, supporting both:
     * - Structured JSON: {"emotion":"HAPPY","action":"NONE","target":"","reply":"Arre haan!..."}
     * - Legacy plain text + optional trailing JSON / [MAYA_CMD: ...]
     */
    fun extractStreamingDisplayText(rawText: String): String {
        if (rawText.isBlank()) return ""
        val trimmed = rawText.trimStart()
        val looksJsonEnvelope = trimmed.startsWith("{") || trimmed.startsWith("```")
        if (looksJsonEnvelope) {
            extractPartialJsonStringValue(rawText, STREAM_REPLY_KEY_REGEX)?.let { partialReply ->
                return partialReply
                    .replace(ACTION_TAG_REGEX, " ")
                    .replace(SYSTEM_CONTEXT_ECHO_REGEX, " ")
                    .replace(Regex("\\s{2,}"), " ")
                    .trim()
            }
            // Wait quietly while opening JSON keys stream before "reply" arrives
            if (!trimmed.contains("\"reply\"") && trimmed.length < 220) {
                return ""
            }
        }
        return stripJsonAndCommandBlocks(rawText)
    }

    private fun extractPartialJsonStringValue(rawText: String, keyRegex: Regex): String? {
        val match = keyRegex.find(rawText) ?: return null
        val start = match.range.last + 1
        val sb = StringBuilder()
        var i = start
        var escaped = false
        while (i < rawText.length) {
            val ch = rawText[i]
            if (escaped) {
                when (ch) {
                    'n' -> sb.append(' ')
                    'r' -> {}
                    't' -> sb.append(' ')
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    else -> sb.append(ch)
                }
                escaped = false
            } else {
                when (ch) {
                    '\\' -> escaped = true
                    '"' -> return sb.toString()
                    else -> sb.append(ch)
                }
            }
            i++
        }
        return sb.toString()
    }

    /**
     * Strips any JSON action objects, fenced code blocks, [MAYA_CMD: ...], and [SYSTEM_CONTEXT: ...]
     * tags so TTS NEVER speaks code or braces out loud.
     * If the input is a structured Maya JSON object containing "reply", extracts that "reply" cleanly.
     */
    fun stripJsonAndCommandBlocks(rawText: String): String {
        if (rawText.isBlank()) return ""

        // If structured Maya JSON response with "reply" exists, surface its "reply" text first.
        extractFirstStructuredJsonObject(rawText)?.let { root ->
            val embeddedReply = root.optString("reply").trim()
            if (embeddedReply.isNotBlank()) {
                return embeddedReply
                    .replace(ACTION_TAG_REGEX, " ")
                    .replace(SYSTEM_CONTEXT_ECHO_REGEX, " ")
                    .replace(Regex("\\s{2,}"), " ")
                    .trim()
            }
        }

        var text = rawText
            .replace(CODE_FENCE_JSON_REGEX, " ")
            .replace(ACTION_TAG_REGEX, " ")
            .replace(SYSTEM_CONTEXT_ECHO_REGEX, " ")

        text = removeAllJsonObjectBlocks(text)
        // Also remove any trailing partial/unclosed JSON fragment during streaming
        val trailingActionIdx = text.indexOf("{\"actions\"")
        if (trailingActionIdx >= 0) {
            text = text.substring(0, trailingActionIdx)
        }
        val trailingBraceIdx = text.lastIndexOf('{')
        if (trailingBraceIdx >= 0 && text.indexOf('}', trailingBraceIdx) < 0) {
            val tail = text.substring(trailingBraceIdx)
            if (tail.contains("\"actions\"") || tail.contains("\"type\"") || tail.contains("\"target\"") ||
                tail.contains("\"emotion\"") || tail.contains("\"action\"") || tail.contains("\"reply\"")
            ) {
                text = text.substring(0, trailingBraceIdx)
            }
        }
        return text
            .replace(Regex("```[a-zA-Z]*"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }

    private fun extractFirstStructuredJsonObject(replyText: String): JSONObject? {
        val candidates = mutableListOf<String>()
        CODE_FENCE_JSON_REGEX.findAll(replyText).forEach { m ->
            val inner = m.groupValues.getOrNull(1)?.trim().orEmpty()
            if (inner.startsWith("{")) candidates.add(inner)
        }
        var searchFrom = 0
        while (searchFrom < replyText.length) {
            val start = replyText.indexOf('{', searchFrom)
            if (start < 0) break
            val end = findMatchingBraceEnd(replyText, start)
            if (end <= start) break
            candidates.add(replyText.substring(start, end + 1))
            searchFrom = end + 1
        }
        for (block in candidates) {
            val parsed = runCatching { JSONObject(block) }.getOrNull() ?: continue
            if (parsed.has("reply") || parsed.has("emotion") || parsed.has("action") || parsed.has("actions")) {
                return parsed
            }
        }
        return null
    }

    private fun removeAllJsonObjectBlocks(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            if (input[i] == '{') {
                val endIdx = findMatchingBraceEnd(input, i)
                if (endIdx > i) {
                    val candidate = input.substring(i, endIdx + 1)
                    val looksLikeJson = candidate.contains("\":") ||
                        candidate.contains("\" :") ||
                        candidate.contains("\"actions\"") ||
                        candidate.contains("\"emotion\"") ||
                        candidate.contains("\"action\"") ||
                        candidate.contains("\"reply\"") ||
                        candidate.contains("\"type\"")
                    if (looksLikeJson) {
                        sb.append(' ')
                        i = endIdx + 1
                        continue
                    }
                }
            }
            sb.append(input[i])
            i++
        }
        return sb.toString()
    }

    private fun findMatchingBraceEnd(text: String, openIndex: Int): Int {
        var depth = 0
        var inString = false
        var escaped = false
        for (idx in openIndex until text.length) {
            val ch = text[idx]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) return idx
                }
            }
        }
        return -1
    }

    private fun parseActionsArray(root: JSONObject): List<ScreenAutomationAction>? {
        val arr = root.optJSONArray("actions") ?: return null
        val list = buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val type = item.optString("type").trim().lowercase()
                if (type.isBlank()) continue
                val target = item.optString("target").trim()
                val text = item.optString("text").trim()
                val delayMs = item.optLong("delay_ms", item.optLong("delayMs", 0L))
                add(
                    ScreenAutomationAction(
                        type = type,
                        target = target,
                        text = text,
                        delayMs = delayMs,
                    )
                )
            }
        }
        return list.takeIf { it.isNotEmpty() }
    }

    private fun parseJsonScreenActions(replyText: String): List<ScreenAutomationAction>? {
        var searchFrom = 0
        while (searchFrom < replyText.length) {
            val start = replyText.indexOf('{', searchFrom)
            if (start < 0) break
            val end = findMatchingBraceEnd(replyText, start)
            if (end <= start) break
            val block = replyText.substring(start, end + 1)
            if (block.contains("\"actions\"")) {
                val parsed = runCatching { parseActionsArray(JSONObject(block)) }.getOrNull()
                if (!parsed.isNullOrEmpty()) return parsed
            }
            searchFrom = end + 1
        }
        return null
    }

    private fun mapActionTagToCommand(cmdTypeRaw: String, argRaw: String): MayaDeviceCommand? {
        val cmdType = cmdTypeRaw.uppercase().trim()
        val arg = argRaw.trim()
        return when (cmdType) {
            "NONE", "", "NULL", "CHAT", "REPLY" -> null
            "PLAY_LAST_SONG", "SAME_SONG", "REPLAY_LAST_SONG" -> MayaDeviceCommand.PlayLastSong
            "SEARCH_YOUTUBE", "PLAY_YOUTUBE", "YOUTUBE" -> when {
                arg.equals("last", true) || arg.equals("same", true) || arg.equals("wahi", true) -> MayaDeviceCommand.PlayLastSong
                arg.isNotBlank() -> MayaDeviceCommand.PlayYouTube(smartYouTubeQuery(arg))
                else -> MayaDeviceCommand.PlayYouTube(smartYouTubeQuery(""))
            }
            "SKIP_AD" -> MayaDeviceCommand.SkipYouTubeAd(nextIfNoAd = arg.equals("next", true))
            "OPEN_APP" -> if (arg.isNotBlank()) MayaDeviceCommand.OpenApp(arg) else null
            "APP_SEARCH" -> {
                val parts = arg.split("::", limit = 2)
                if (parts.size == 2) MayaDeviceCommand.AppSearchAndAct(parts[0].trim(), parts[1].trim())
                else if (arg.isNotBlank()) MayaDeviceCommand.OpenApp(arg) else null
            }
            "SET_ALARM" -> {
                val parts = arg.split(":", limit = 2)
                val h = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 6
                val m = parts.getOrNull(1)?.trim()?.take(2)?.toIntOrNull() ?: 0
                MayaDeviceCommand.AlarmTime(h, m)
            }
            "SET_TIMER" -> {
                val secs = arg.filter { it.isDigit() }.toIntOrNull() ?: 60
                MayaDeviceCommand.TimerSeconds(secs)
            }
            "NET_ON" -> MayaDeviceCommand.NetworkToggle(enable = true, wifiOnly = arg.equals("wifi", true))
            "NET_OFF" -> MayaDeviceCommand.NetworkToggle(enable = false, wifiOnly = arg.equals("wifi", true))
            "WAKE_WORD_ON" -> MayaDeviceCommand.WakeWordMode(true)
            "WAKE_WORD_OFF" -> MayaDeviceCommand.WakeWordMode(false)
            "UNLOCK_PHONE" -> MayaDeviceCommand.WakeAndUnlockPhone
            "ANSWER_CALL" -> MayaDeviceCommand.AnswerCall
            "END_CALL" -> MayaDeviceCommand.EndCall
            "AUTO_ANSWER_ON" -> MayaDeviceCommand.AutoAnswerMode(true)
            "AUTO_ANSWER_OFF" -> MayaDeviceCommand.AutoAnswerMode(false)
            "CALL", "MAKE_CALL", "PHONE_CALL" -> if (arg.isNotBlank()) MayaDeviceCommand.MakeCall(arg) else null
            "SPEAKER_ON" -> MayaDeviceCommand.Speakerphone(true)
            "SPEAKER_OFF" -> MayaDeviceCommand.Speakerphone(false)
            "MEDIA_CONTROL", "MEDIA" -> when (arg.lowercase()) {
                "next", "skip" -> MayaDeviceCommand.SkipYouTubeAd(nextIfNoAd = true)
                "previous", "prev", "pichhla" -> MayaDeviceCommand.Media(MediaControlAction.PREVIOUS)
                "stop" -> MayaDeviceCommand.Media(MediaControlAction.STOP)
                else -> MayaDeviceCommand.Media(MediaControlAction.PLAY_PAUSE)
            }
            "MEDIA_PLAY_PAUSE" -> MayaDeviceCommand.Media(MediaControlAction.PLAY_PAUSE)
            "MEDIA_NEXT" -> MayaDeviceCommand.Media(MediaControlAction.NEXT)
            "MEDIA_PREV" -> MayaDeviceCommand.Media(MediaControlAction.PREVIOUS)
            "VOLUME_UP" -> MayaDeviceCommand.Volume(true)
            "VOLUME_DOWN" -> MayaDeviceCommand.Volume(false)
            "FLASHLIGHT", "TORCH" -> {
                val off = arg.equals("off", true) || arg.equals("false", true) ||
                    arg.equals("band", true) || arg.equals("disable", true)
                MayaDeviceCommand.Torch(!off)
            }
            "TORCH_ON", "FLASHLIGHT_ON" -> MayaDeviceCommand.Torch(true)
            "TORCH_OFF", "FLASHLIGHT_OFF" -> MayaDeviceCommand.Torch(false)
            "NAV_BACK" -> MayaDeviceCommand.Nav("back")
            "NAV_HOME" -> MayaDeviceCommand.Nav("home")
            "NAV_RECENTS" -> MayaDeviceCommand.Nav("recents")
            "SCREENSHOT" -> MayaDeviceCommand.Nav("screenshot")
            "SCROLL_DOWN" -> MayaDeviceCommand.Scroll(true)
            "SCROLL_UP" -> MayaDeviceCommand.Scroll(false)
            "SWIPE" -> MayaDeviceCommand.SwipeGesture(arg.ifBlank { "left" })
            "DOUBLE_TAP" -> MayaDeviceCommand.DoubleTapScreen
            "READ_SCREEN" -> MayaDeviceCommand.ReadScreen
            "CLICK_TEXT" -> MayaDeviceCommand.ClickText(arg)
            "TYPE_TEXT" -> MayaDeviceCommand.TypeText(arg)
            "WEB_SEARCH" -> if (arg.isNotBlank()) MayaDeviceCommand.WebSearch(arg) else null
            "BACKGROUND_ON" -> MayaDeviceCommand.BackgroundMode(true)
            "BACKGROUND_OFF" -> MayaDeviceCommand.BackgroundMode(false)
            "GRANT_PERMISSIONS" -> MayaDeviceCommand.GrantControlPermissions
            "OPEN_ACCESSIBILITY" -> MayaDeviceCommand.OpenAccessibilitySettings
            "OPEN_CONTROL_HUB" -> MayaDeviceCommand.OpenControlHub
            "SOS_ACTIVATE" -> MayaDeviceCommand.ActivateSos
            "WHATSAPP" -> {
                val parts = arg.split("::", limit = 2)
                if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                    MayaDeviceCommand.WhatsAppSend(parts[0].trim(), parts[1].trim())
                } else if (arg.isNotBlank()) {
                    MayaDeviceCommand.OpenApp("whatsapp")
                } else {
                    MayaDeviceCommand.OpenApp("whatsapp")
                }
            }
            "VOICE_ONLY_ON" -> MayaDeviceCommand.VoiceOnlyMode(true)
            "VOICE_ONLY_OFF" -> MayaDeviceCommand.VoiceOnlyMode(false)
            "CREATE_WEB_APP", "CREATE_WEBSITE", "BUILD_WEBSITE", "CREATE_CARD", "CREATE_GREETING_CARD" ->
                if (arg.isNotBlank()) MayaDeviceCommand.CreateWebApp(arg) else null
            "CREATE_CODE", "WRITE_CODE" -> {
                val parts = arg.split("::", limit = 2)
                if (parts.size == 2 && parts[1].isNotBlank()) {
                    MayaDeviceCommand.CreateCode(parts[0].trim().ifBlank { "Code" }, parts[1].trim())
                } else if (arg.isNotBlank()) {
                    MayaDeviceCommand.CreateCode("Code", arg)
                } else null
            }
            "CREATE_DOCUMENT", "CREATE_DOC", "SAVE_NOTE", "WRITE_DOCUMENT" -> {
                val parts = arg.split("::", limit = 2)
                if (parts.size == 2 && parts[1].isNotBlank()) {
                    MayaDeviceCommand.CreateDocument(parts[0].trim().ifBlank { "Maya Note" }, parts[1].trim())
                } else if (arg.isNotBlank()) {
                    MayaDeviceCommand.CreateDocument("Maya Document", arg)
                } else null
            }
            "GENERATE_IMAGE", "CREATE_IMAGE", "DRAW_IMAGE" ->
                if (arg.isNotBlank()) MayaDeviceCommand.GenerateImage(arg) else null
            "SEE_ME", "LOOK_AT_ME", "CHECK_CAMERA" ->
                MayaDeviceCommand.SeeUserWithCamera(useFrontCamera = !arg.equals("back", true), query = arg.ifBlank { "Mujhe dekho aur batao kaisa lag raha hoon" })
            "MAYA_EYES_ON" -> MayaDeviceCommand.ToggleMayaEyes(enable = true, useFrontCamera = if (arg.equals("back", true)) false else true)
            "MAYA_EYES_OFF" -> MayaDeviceCommand.ToggleMayaEyes(enable = false)
            "RINGER_MODE" -> MayaDeviceCommand.RingerMode(arg.ifBlank { "normal" })
            else -> null
        }
    }

    fun extractAiActionTag(replyText: String): ParsedAiAction {
        val structured = extractFirstStructuredJsonObject(replyText)
        if (structured != null) {
            val rawEmotion = structured.optString("emotion")
            val embeddedReply = structured.optString("reply").trim()
            val heard = structured.optString("heard", structured.optString("transcript", "")).trim()
            val explicitFollowUp = if (structured.has("followUp") || structured.has("follow_up") || structured.has("needsFollowUp")) {
                structured.optBoolean("followUp", structured.optBoolean("follow_up", structured.optBoolean("needsFollowUp", false)))
            } else {
                null
            }
            val clean = if (embeddedReply.isNotBlank()) {
                embeddedReply
                    .replace(ACTION_TAG_REGEX, " ")
                    .replace(SYSTEM_CONTEXT_ECHO_REGEX, " ")
                    .replace(Regex("\\s{2,}"), " ")
                    .trim()
            } else {
                stripJsonAndCommandBlocks(replyText)
            }
            val emotion = if (rawEmotion.isNotBlank()) {
                MayaEmotion.fromRaw(rawEmotion)
            } else {
                MayaEmotion.inferFromText(clean)
            }

            val screenActions = parseActionsArray(structured) ?: parseJsonScreenActions(replyText)
            if (!screenActions.isNullOrEmpty()) {
                return ParsedAiAction(
                    cleanReply = clean,
                    command = MayaDeviceCommand.ExecuteScreenActions(screenActions),
                    emotion = emotion,
                    needsFollowUp = explicitFollowUp ?: false,
                    heardTranscript = heard,
                )
            }

            val actionStr = structured.optString("action").trim()
            val targetStr = structured.optString("target").trim()
            val jsonCmd = mapActionTagToCommand(actionStr, targetStr)
            if (jsonCmd != null) {
                return ParsedAiAction(
                    cleanReply = clean,
                    command = jsonCmd,
                    emotion = emotion,
                    needsFollowUp = explicitFollowUp ?: false,
                    heardTranscript = heard,
                )
            }

            // Fallback to [MAYA_CMD: ...] if model also emitted one inside/after reply
            ACTION_TAG_REGEX.find(replyText)?.let { m ->
                val cmd = mapActionTagToCommand(m.groupValues[1], m.groupValues.getOrNull(2).orEmpty())
                return ParsedAiAction(
                    cleanReply = clean,
                    command = cmd,
                    emotion = emotion,
                    needsFollowUp = explicitFollowUp ?: (cmd == null && clean.trimEnd().endsWith("?")),
                    heardTranscript = heard,
                )
            }

            return ParsedAiAction(
                cleanReply = clean,
                command = null,
                emotion = emotion,
                needsFollowUp = explicitFollowUp ?: clean.trimEnd().endsWith("?"),
                heardTranscript = heard,
            )
        }

        val jsonActions = parseJsonScreenActions(replyText)
        if (!jsonActions.isNullOrEmpty()) {
            val clean = stripJsonAndCommandBlocks(replyText)
            return ParsedAiAction(
                cleanReply = clean,
                command = MayaDeviceCommand.ExecuteScreenActions(jsonActions),
                emotion = MayaEmotion.inferFromText(clean),
                needsFollowUp = false,
            )
        }

        val match = ACTION_TAG_REGEX.find(replyText)
        if (match == null) {
            val clean = stripJsonAndCommandBlocks(replyText)
            return ParsedAiAction(
                cleanReply = clean,
                command = null,
                emotion = MayaEmotion.inferFromText(clean),
                needsFollowUp = clean.trimEnd().endsWith("?"),
            )
        }
        val cmdType = match.groupValues[1].uppercase().trim()
        val arg = match.groupValues.getOrNull(2)?.trim().orEmpty()
        val clean = stripJsonAndCommandBlocks(replyText)
        val command = mapActionTagToCommand(cmdType, arg)

        return ParsedAiAction(
            cleanReply = clean,
            command = command,
            emotion = MayaEmotion.inferFromText(clean),
            needsFollowUp = command == null && clean.trimEnd().endsWith("?"),
        )
    }
}
