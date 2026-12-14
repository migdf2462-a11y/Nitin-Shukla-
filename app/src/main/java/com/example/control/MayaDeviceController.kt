package com.example.control

import android.Manifest
import android.annotation.SuppressLint
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat

data class InstalledAppInfo(
    val label: String,
    val packageName: String,
)

enum class MediaControlAction {
    PLAY_PAUSE,
    NEXT,
    PREVIOUS,
    STOP,
}

data class DeviceActionResult(
    val success: Boolean,
    val spokenFeedback: String,
    val needsPermission: String? = null,
    val targetPackage: String? = null,
)

class MayaDeviceController(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val cameraManager = appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var torchEnabled = false

    fun getLaunchableApps(): List<InstalledAppInfo> {
        val pm = appContext.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }
        return resolved
            .map { info ->
                InstalledAppInfo(
                    label = info.loadLabel(pm).toString().trim(),
                    packageName = info.activityInfo.packageName,
                )
            }
            .filter { it.packageName != appContext.packageName }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun openAppByName(spokenName: String): DeviceActionResult {
        val raw = spokenName.trim().lowercase()
        if (raw.isEmpty()) {
            return DeviceActionResult(false, "Kaunsa app kholna hai? Naam batao.")
        }

        val aliasPackageHints = mapOf(
            "yt" to listOf("com.google.android.youtube"),
            "youtube" to listOf("com.google.android.youtube"),
            "youtube music" to listOf("com.google.android.apps.youtube.music"),
            "yt music" to listOf("com.google.android.apps.youtube.music"),
            "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
            "whatsapp business" to listOf("com.whatsapp.w4b", "com.whatsapp"),
            "wp" to listOf("com.whatsapp"),
            "insta" to listOf("com.instagram.android"),
            "instagram" to listOf("com.instagram.android"),
            "spotify" to listOf("com.spotify.music"),
            "jiosaavn" to listOf("com.jio.media.jiobeats"),
            "saavn" to listOf("com.jio.media.jiobeats"),
            "wynk" to listOf("com.bsbportal.music"),
            "chrome" to listOf("com.android.chrome"),
            "telegram" to listOf("org.telegram.messenger", "org.telegram.messenger.web"),
            "snapchat" to listOf("com.snapchat.android"),
            "facebook" to listOf("com.facebook.katana"),
            "fb" to listOf("com.facebook.katana"),
            "twitter" to listOf("com.twitter.android"),
            "x" to listOf("com.twitter.android"),
            "threads" to listOf("com.instagram.barcelona"),
            "discord" to listOf("com.discord"),
            "reddit" to listOf("com.reddit.frontpage"),
            "linkedin" to listOf("com.linkedin.android"),
            "amazon" to listOf("in.amazon.mShop.android.shopping", "com.amazon.mShop.android.shopping"),
            "flipkart" to listOf("com.flipkart.android"),
            "myntra" to listOf("com.myntra.android"),
            "ajio" to listOf("com.ril.ajio"),
            "meesho" to listOf("com.meesho.supply"),
            "swiggy" to listOf("in.swiggy.android"),
            "zomato" to listOf("com.application.zomato"),
            "blinkit" to listOf("com.grofers.customerapp"),
            "zepto" to listOf("com.zeptoconsumerapp"),
            "bigbasket" to listOf("com.bigbasket.mobileapp"),
            "dominos" to listOf("com.Dominos"),
            "uber" to listOf("com.ubercab"),
            "ola" to listOf("com.olacabs.customer"),
            "rapido" to listOf("com.rapido.passenger"),
            "redbus" to listOf("in.redbus.android"),
            "irctc" to listOf("cris.org.in.prs.ima"),
            "makemytrip" to listOf("com.makemytrip"),
            "netflix" to listOf("com.netflix.mediaclient"),
            "hotstar" to listOf("in.startv.hotstar"),
            "jiocinema" to listOf("com.jio.media.ondemand"),
            "sonyliv" to listOf("com.sonyliv"),
            "zee5" to listOf("com.graymatrix.did"),
            "mx player" to listOf("com.mxtech.videoplayer.ad"),
            "vlc" to listOf("org.videolan.vlc"),
            "prime" to listOf("com.amazon.avod.thirdpartyclient"),
            "gmail" to listOf("com.google.android.gm"),
            "drive" to listOf("com.google.android.apps.docs"),
            "meet" to listOf("com.google.android.apps.meetings"),
            "zoom" to listOf("us.zoom.videomeetings"),
            "maps" to listOf("com.google.android.apps.maps"),
            "google maps" to listOf("com.google.android.apps.maps"),
            "play store" to listOf("com.android.vending"),
            "playstore" to listOf("com.android.vending"),
            "files" to listOf("com.google.android.apps.nbu.files", "com.android.documentsui"),
            "camera" to listOf("com.android.camera", "com.google.android.GoogleCamera", "com.sec.android.app.camera"),
            "settings" to listOf("com.android.settings"),
            "phone" to listOf("com.google.android.dialer", "com.android.dialer"),
            "dialer" to listOf("com.google.android.dialer", "com.android.dialer"),
            "contacts" to listOf("com.google.android.contacts", "com.android.contacts"),
            "messages" to listOf("com.google.android.apps.messaging", "com.android.mms"),
            "calculator" to listOf("com.google.android.calculator", "com.android.calculator2"),
            "clock" to listOf("com.google.android.deskclock", "com.android.deskclock", "com.sec.android.app.clockpackage"),
            "alarm" to listOf("com.google.android.deskclock", "com.android.deskclock", "com.sec.android.app.clockpackage"),
            "calendar" to listOf("com.google.android.calendar"),
            "photos" to listOf("com.google.android.apps.photos"),
            "gallery" to listOf("com.google.android.apps.photos", "com.miui.gallery", "com.sec.android.gallery3d"),
            "recorder" to listOf("com.google.android.apps.recorder", "com.android.soundrecorder"),
            "radio" to listOf("com.caf.fmradio", "com.miui.fm"),
            "gpay" to listOf("com.google.android.apps.nbu.paisa.user"),
            "google pay" to listOf("com.google.android.apps.nbu.paisa.user"),
            "phonepe" to listOf("com.phonepe.app"),
            "paytm" to listOf("net.one97.paytm"),
            "cred" to listOf("com.dreamplug.androidapp"),
            "bhim" to listOf("in.org.npci.upiapp"),
            "groww" to listOf("com.nextbillion.groww"),
            "zerodha" to listOf("com.zerodha.kite3"),
            "kite" to listOf("com.zerodha.kite3"),
            "truecaller" to listOf("com.truecaller"),
            "chatgpt" to listOf("com.openai.chatgpt"),
            "chat gpt" to listOf("com.openai.chatgpt"),
            "gpt" to listOf("com.openai.chatgpt"),
            "gemini" to listOf("com.google.android.apps.bard"),
            "claude" to listOf("com.anthropic.claude"),
            "perplexity" to listOf("ai.perplexity.app.android"),
            "copilot" to listOf("com.microsoft.copilot"),
            "canva" to listOf("com.canva.editor"),
            "inshot" to listOf("com.camerasideas.instashot"),
            "adobe" to listOf("com.adobe.reader"),
            "word" to listOf("com.microsoft.office.word"),
            "excel" to listOf("com.microsoft.office.excel"),
            "notes" to listOf("com.google.android.keep", "com.samsung.android.app.notes", "com.miui.notes"),
        )

        val pm = appContext.packageManager
        // 1. Check known package hints first
        val rawTokens = raw.split(Regex("\\s+")).filter { it.length >= 2 }
        for ((alias, pkgs) in aliasPackageHints) {
            val matchedAlias = raw == alias ||
                (alias.length > 2 && raw.contains(alias)) ||
                (alias.length <= 2 && alias in rawTokens)
            if (matchedAlias) {
                for (pkg in pkgs) {
                    val launch = pm.getLaunchIntentForPackage(pkg)
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        val started = runCatching { appContext.startActivity(launch) }.isSuccess
                        if (started) {
                            return DeviceActionResult(
                                success = true,
                                spokenFeedback = "Theek hai, ${alias.replaceFirstChar { it.uppercase() }} khol rahi hoon.",
                                targetPackage = pkg,
                            )
                        }
                    }
                }
            }
        }

        // 2. Fuzzy + token match across ALL installed launcher apps
        val installed = getLaunchableApps()
        val exact = installed.firstOrNull { it.label.equals(raw, ignoreCase = true) }
        val startsWith = installed.firstOrNull { it.label.lowercase().startsWith(raw) }
        val contains = installed.firstOrNull {
            it.label.lowercase().contains(raw) || raw.contains(it.label.lowercase())
        }
        val tokenMatch = if (rawTokens.isNotEmpty()) {
            installed.firstOrNull { info ->
                val labelLower = info.label.lowercase()
                val pkgLower = info.packageName.lowercase()
                rawTokens.all { tok -> labelLower.contains(tok) || pkgLower.contains(tok) }
            } ?: installed.firstOrNull { info ->
                val labelLower = info.label.lowercase()
                rawTokens.any { tok -> tok.length >= 4 && labelLower.contains(tok) }
            }
        } else null
        val match = exact ?: startsWith ?: contains ?: tokenMatch

        if (match != null) {
            val launch = pm.getLaunchIntentForPackage(match.packageName)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val started = runCatching { appContext.startActivity(launch) }.isSuccess
                if (started) {
                    return DeviceActionResult(
                        success = true,
                        spokenFeedback = "${match.label} khol rahi hoon.",
                        targetPackage = match.packageName,
                    )
                }
            }
        }

        // 3. System Settings / Panels fallback
        when {
            raw.contains("bluetooth") -> return openSystemPanel("bluetooth")
            raw.contains("hotspot") || raw.contains("tether") -> return openSystemPanel("hotspot")
            raw.contains("location") || raw.contains("gps") -> return openSystemPanel("location")
            raw.contains("display") || raw.contains("brightness") -> return openSystemPanel("display")
            raw.contains("sound") || raw.contains("volume") -> return openSystemPanel("sound")
            raw.contains("storage") -> return openSystemPanel("storage")
            raw.contains("battery") -> return openSystemPanel("battery")
            raw.contains("setting") -> {
                appContext.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return DeviceActionResult(true, "Phone Settings khol rahi hoon.", targetPackage = "com.android.settings")
            }
        }

        return DeviceActionResult(false, "$spokenName app phone mein nahi mila.")
    }

    fun getInstalledAppsSummary(limit: Int = 40): String {
        val apps = getLaunchableApps()
        if (apps.isEmpty()) return ""
        return apps.take(limit).joinToString(", ") { it.label }
    }

    fun launchAppForSearch(appName: String, query: String): DeviceActionResult {
        val raw = appName.trim().lowercase()
        val cleanQuery = query.trim()
        if (raw.contains("youtube") || raw == "yt") {
            return playYouTubeSong(cleanQuery)
        }
        if (raw.contains("spotify") || raw.contains("yt music") || raw.contains("youtube music") || raw.contains("saavn") || raw.contains("wynk")) {
            val pkg = when {
                raw.contains("spotify") -> "com.spotify.music"
                raw.contains("saavn") -> "com.jio.media.jiobeats"
                raw.contains("wynk") -> "com.bsbportal.music"
                else -> "com.google.android.apps.youtube.music"
            }
            if (appContext.packageManager.getLaunchIntentForPackage(pkg) != null) {
                val playSearch = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                    setPackage(pkg)
                    putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                    putExtra(SearchManager.QUERY, cleanQuery)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (runCatching { appContext.startActivity(playSearch) }.isSuccess) {
                    return DeviceActionResult(
                        success = true,
                        spokenFeedback = "${appName.replaceFirstChar { it.uppercase() }} par \"$cleanQuery\" chala rahi hoon!",
                        targetPackage = pkg,
                    )
                }
            }
        }
        if (raw.contains("play store") || raw.contains("playstore")) {
            val marketIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("market://search?q=${Uri.encode(cleanQuery)}&c=apps"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { appContext.startActivity(marketIntent) }.isSuccess) {
                return DeviceActionResult(
                    success = true,
                    spokenFeedback = "Play Store par \"$cleanQuery\" search kar rahi hoon!",
                    targetPackage = "com.android.vending",
                )
            }
        }
        if (raw.contains("chrome") || raw.contains("google") || raw.contains("browser")) {
            val res = webSearch(cleanQuery)
            return res.copy(targetPackage = "com.android.chrome")
        }
        if (raw.contains("maps") || raw.contains("map") || raw.contains("navigate") || raw.contains("direction")) {
            val uri = if (raw.contains("navigate") || raw.contains("direction")) {
                Uri.parse("google.navigation:q=${Uri.encode(cleanQuery)}")
            } else {
                Uri.parse("geo:0,0?q=${Uri.encode(cleanQuery)}")
            }
            val mapIntent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { appContext.startActivity(mapIntent) }.isSuccess) {
                return DeviceActionResult(
                    success = true,
                    spokenFeedback = "Maps par \"$cleanQuery\" dikha rahi hoon!",
                    targetPackage = "com.google.android.apps.maps",
                )
            }
        }
        return openAppByName(appName)
    }

    fun playYouTubeSong(query: String): DeviceActionResult {
        val cleanQuery = query.trim().ifEmpty { "trending hindi songs" }
        val encoded = Uri.encode(cleanQuery)
        val pm = appContext.packageManager
        val youtubeInstalled = pm.getLaunchIntentForPackage("com.google.android.youtube") != null
        val ytMusicInstalled = pm.getLaunchIntentForPackage("com.google.android.apps.youtube.music") != null

        // 1. Open YouTube directly to search results so Accessibility auto-tap plays video #1 immediately
        if (youtubeInstalled) {
            val ytSearchResults = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.youtube.com/results?search_query=$encoded")
            ).apply {
                setPackage("com.google.android.youtube")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { appContext.startActivity(ytSearchResults) }.isSuccess) {
                return DeviceActionResult(true, "YouTube par \"$cleanQuery\" chala rahi hoon!")
            }

            val ytSearchAction = Intent(Intent.ACTION_SEARCH).apply {
                setPackage("com.google.android.youtube")
                putExtra(SearchManager.QUERY, cleanQuery)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { appContext.startActivity(ytSearchAction) }.isSuccess) {
                return DeviceActionResult(true, "YouTube par \"$cleanQuery\" search karke chala rahi hoon!")
            }
        }

        // 2. Fallback to YouTube Music auto-play search intent
        if (ytMusicInstalled) {
            val playSearch = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                setPackage("com.google.android.apps.youtube.music")
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                putExtra(SearchManager.QUERY, cleanQuery)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { appContext.startActivity(playSearch) }.isSuccess) {
                return DeviceActionResult(true, "YouTube Music par \"$cleanQuery\" chala rahi hoon!")
            }
        }

        // 3. Generic browser YouTube fallback (works on emulators/devices without YouTube APK)
        val fallback = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://m.youtube.com/results?search_query=$encoded")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (runCatching { appContext.startActivity(fallback) }.isSuccess) {
            DeviceActionResult(true, "YouTube par \"$cleanQuery\" khol rahi hoon!")
        } else {
            DeviceActionResult(false, "YouTube open nahi ho paaya.")
        }
    }

    @SuppressLint("MissingPermission")
    fun answerIncomingCall(): DeviceActionResult {
        // Check active incoming call UI first (supports WhatsApp voice/video calls & Dialer heads-up)
        if (MayaAccessibilityBridge.answerIncomingWhatsAppOrDialerCall()) {
            return DeviceActionResult(true, "Call receive kar li hai!")
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return DeviceActionResult(false, "Auto call receive Android 8+ par supported hai.")
        }
        val hasPerm = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ANSWER_PHONE_CALLS
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPerm) {
            return DeviceActionResult(
                success = false,
                spokenFeedback = "Call receive karne ke liye Phone Call permission ya Accessibility enable karo.",
                needsPermission = Manifest.permission.ANSWER_PHONE_CALLS,
            )
        }

        return runCatching {
            val telecom = appContext.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            @Suppress("DEPRECATION")
            telecom.acceptRingingCall()
            DeviceActionResult(true, "Call receive kar li hai!")
        }.getOrElse {
            if (MayaAccessibilityBridge.answerIncomingWhatsAppOrDialerCall()) {
                DeviceActionResult(true, "Call receive kar li hai!")
            } else {
                DeviceActionResult(false, "Abhi koi call ring nahi ho rahi ya receive nahi ho paayi.")
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun endCurrentCall(): DeviceActionResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val hasPerm = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ANSWER_PHONE_CALLS
            ) == PackageManager.PERMISSION_GRANTED
            if (hasPerm) {
                val ended = runCatching {
                    val telecom = appContext.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                    @Suppress("DEPRECATION")
                    telecom.endCall()
                }.getOrDefault(false)
                if (ended) return DeviceActionResult(true, "Call disconnect kar di hai.")
            }
        }
        if (MayaAccessibilityBridge.clickNodeByText("Decline") ||
            MayaAccessibilityBridge.clickNodeByText("Reject") ||
            MayaAccessibilityBridge.clickNodeByText("End call")
        ) {
            return DeviceActionResult(true, "Call cut kar di hai.")
        }
        return DeviceActionResult(false, "Call end karne ke liye Phone Call permission ya Accessibility enable karo.")
    }

    fun makePhoneCall(target: String): DeviceActionResult {
        val clean = target.trim()
        if (clean.isEmpty()) {
            val dial = Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(dial)
            return DeviceActionResult(true, "Dialer khol rahi hoon.")
        }

        val digitsOnly = clean.filter { it.isDigit() || it == '+' }
        val resolvedNumber = if (digitsOnly.length >= 6) {
            digitsOnly
        } else {
            findContactPhoneNumber(clean)
        }

        if (resolvedNumber.isNullOrBlank()) {
            val hasContacts = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.READ_CONTACTS
            ) == PackageManager.PERMISSION_GRANTED
            return if (!hasContacts) {
                DeviceActionResult(
                    false,
                    "\"$clean\" ko call karne ke liye Contacts permission allow karo ya phone number bolo.",
                    needsPermission = Manifest.permission.READ_CONTACTS,
                )
            } else {
                DeviceActionResult(false, "Contacts mein \"$clean\" ka number nahi mila.")
            }
        }

        val canCallDirectly = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        val intent = if (canCallDirectly) {
            Intent(Intent.ACTION_CALL, Uri.parse("tel:$resolvedNumber"))
        } else {
            Intent(Intent.ACTION_DIAL, Uri.parse("tel:$resolvedNumber"))
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val started = runCatching { appContext.startActivity(intent) }.isSuccess
        return if (started) {
            DeviceActionResult(
                true,
                if (canCallDirectly) "$clean ko call laga rahi hoon." else "$clean ka number dialer mein khol diya hai.",
            )
        } else {
            DeviceActionResult(false, "Dialer ya call start nahi ho paaya.")
        }
    }

    private fun findContactPhoneNumber(nameQuery: String): String? {
        val hasContacts = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasContacts) return null

        val needle = nameQuery.lowercase().replace(Regex("\\s+"), " ").trim()
        if (needle.isBlank()) return null
        val needleTokens = needle.split(" ").filter { it.isNotBlank() }

        return runCatching {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
            )
            var bestScore = 0
            var bestNumber: String? = null
            appContext.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val displayName = cursor.getString(nameIdx).orEmpty().lowercase().replace(Regex("\\s+"), " ").trim()
                    val number = cursor.getString(numIdx).orEmpty().trim()
                    if (displayName.isBlank() || number.isBlank()) continue

                    val displayTokens = displayName.split(" ")
                    val score = when {
                        displayName == needle -> 100
                        displayName.startsWith(needle) -> 85
                        needleTokens.size > 1 && needleTokens.all { tok -> displayTokens.any { it.startsWith(tok) } } -> 75
                        displayTokens.any { it == needle } -> 65
                        displayTokens.any { it.startsWith(needle) } -> 50
                        displayName.contains(needle) -> 35
                        else -> 0
                    }
                    if (score > bestScore) {
                        bestScore = score
                        bestNumber = number
                        if (bestScore == 100) break
                    }
                }
            }
            bestNumber
        }.getOrNull()
    }

    fun mediaControl(action: MediaControlAction): DeviceActionResult {
        val keyCode = when (action) {
            MediaControlAction.PLAY_PAUSE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            MediaControlAction.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaControlAction.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            MediaControlAction.STOP -> KeyEvent.KEYCODE_MEDIA_STOP
        }
        val now = SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        val msg = when (action) {
            MediaControlAction.PLAY_PAUSE -> "Media play/pause kar diya."
            MediaControlAction.NEXT -> "Agla gaana chala rahi hoon."
            MediaControlAction.PREVIOUS -> "Pichhla gaana chala rahi hoon."
            MediaControlAction.STOP -> "Media band kar diya."
        }
        return DeviceActionResult(true, msg)
    }

    fun adjustVolume(increase: Boolean): DeviceActionResult {
        val dir = if (increase) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
        return DeviceActionResult(true, if (increase) "Awaz badha di hai." else "Awaz kam kar di hai.")
    }

    fun setMute(mute: Boolean): DeviceActionResult {
        val dir = if (mute) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
        return DeviceActionResult(true, if (mute) "Sound mute kar diya." else "Sound unmute kar diya.")
    }

    fun setSpeakerphone(on: Boolean): DeviceActionResult {
        @Suppress("DEPRECATION")
        audioManager.isSpeakerphoneOn = on
        return DeviceActionResult(true, if (on) "Speaker on kar diya hai." else "Speaker off kar diya hai.")
    }

    fun setFlashlight(on: Boolean): DeviceActionResult {
        return runCatching {
            val camId = cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return DeviceActionResult(false, "Is device mein flashlight available nahi hai.")
            cameraManager.setTorchMode(camId, on)
            torchEnabled = on
            DeviceActionResult(true, if (on) "Torch on kar di hai." else "Torch band kar di hai.")
        }.getOrElse {
            DeviceActionResult(false, "Torch control nahi ho paaya: ${it.localizedMessage}")
        }
    }

    fun toggleFlashlight(): DeviceActionResult = setFlashlight(!torchEnabled)

    fun setAlarm(hour: Int, minute: Int, label: String = "Maya Wakeup Alarm"): DeviceActionResult {
        val safeHour = hour.coerceIn(0, 23)
        val safeMin = minute.coerceIn(0, 59)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, safeHour)
            putExtra(AlarmClock.EXTRA_MINUTES, safeMin)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val hour12 = when {
            safeHour == 0 -> 12
            safeHour > 12 -> safeHour - 12
            else -> safeHour
        }
        val amPm = if (safeHour < 12) "AM" else "PM"
        val periodWord = when (safeHour) {
            in 4..11 -> "Subah"
            in 12..16 -> "Dopahar"
            in 17..19 -> "Shaam"
            else -> "Raat"
        }
        val formattedTime = "$hour12:${safeMin.toString().padStart(2, '0')} $amPm"
        return if (runCatching { appContext.startActivity(intent) }.isSuccess) {
            DeviceActionResult(true, "$periodWord $formattedTime ka alarm automatic set kar diya hai! Time se utha doongi.")
        } else {
            // Fallback without EXTRA_SKIP_UI in case Clock app rejects silent mode
            val uiIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, safeHour)
                putExtra(AlarmClock.EXTRA_MINUTES, safeMin)
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { appContext.startActivity(uiIntent) }.isSuccess) {
                DeviceActionResult(true, "$periodWord $formattedTime ka alarm set kar rahi hoon!")
            } else {
                DeviceActionResult(false, "Alarm app open nahi ho paaya.")
            }
        }
    }

    fun showAlarms(): DeviceActionResult {
        val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (runCatching { appContext.startActivity(intent) }.isSuccess) {
            DeviceActionResult(true, "Alarms list khol rahi hoon.")
        } else {
            openAppByName("clock")
        }
    }

    fun setTimer(seconds: Int, label: String = "Maya Timer"): DeviceActionResult {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceAtLeast(1))
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (runCatching { appContext.startActivity(intent) }.isSuccess) {
            DeviceActionResult(true, "Timer start kar diya hai.")
        } else {
            DeviceActionResult(false, "Timer set nahi ho paaya.")
        }
    }

    private fun resolveWhatsAppPackage(): String? {
        val pm = appContext.packageManager
        return listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { pkg ->
            pm.getLaunchIntentForPackage(pkg) != null
        }
    }

    fun sendWhatsAppMessage(target: String, message: String): DeviceActionResult {
        val waPkg = resolveWhatsAppPackage()
            ?: return DeviceActionResult(false, "Phone mein WhatsApp install nahi mila.")
        val cleanTarget = target.trim()
        val digits = cleanTarget.filter { it.isDigit() }
        val resolved = if (digits.length >= 8) digits else findContactPhoneNumber(cleanTarget)?.filter { it.isDigit() }

        if (!resolved.isNullOrBlank()) {
            val formatted = if (resolved.length == 10) "91$resolved" else resolved
            val uri = Uri.parse("https://wa.me/$formatted?text=${Uri.encode(message)}")
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(waPkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { appContext.startActivity(intent) }.isSuccess) {
                return DeviceActionResult(true, "WhatsApp par $cleanTarget ka chat khol diya hai.")
            }
        }

        // Open WhatsApp Share/Contact Picker so Accessibility can search the contact inside WhatsApp directly
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            setPackage(waPkg)
            putExtra(Intent.EXTRA_TEXT, message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { appContext.startActivity(shareIntent) }.isSuccess) {
            return DeviceActionResult(true, "WhatsApp mein $cleanTarget ko dhoondh kar message bhej rahi hoon!")
        }

        val launch = appContext.packageManager.getLaunchIntentForPackage(waPkg)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (launch != null && runCatching { appContext.startActivity(launch) }.isSuccess) {
            DeviceActionResult(true, "WhatsApp khol kar $cleanTarget ko dhoondh rahi hoon!")
        } else {
            DeviceActionResult(false, "WhatsApp open nahi ho paaya.")
        }
    }

    fun sendSms(target: String, message: String): DeviceActionResult {
        val digits = target.filter { it.isDigit() || it == '+' }
        val number = if (digits.length >= 6) digits else findContactPhoneNumber(target).orEmpty()
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).apply {
            putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val started = runCatching { appContext.startActivity(intent) }.isSuccess
        return if (started) {
            DeviceActionResult(true, "SMS screen khol di hai.")
        } else {
            DeviceActionResult(false, "SMS app open nahi ho paaya.")
        }
    }

    fun setRingerMode(mode: String): DeviceActionResult {
        val m = mode.trim().lowercase()
        val targetMode = when {
            m == "silent" || m == "mute" -> AudioManager.RINGER_MODE_SILENT
            m == "vibrate" || m == "vibration" -> AudioManager.RINGER_MODE_VIBRATE
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        return runCatching {
            audioManager.ringerMode = targetMode
            val label = when (targetMode) {
                AudioManager.RINGER_MODE_SILENT -> "Phone silent mode par kar diya hai."
                AudioManager.RINGER_MODE_VIBRATE -> "Phone vibrate mode par kar diya hai."
                else -> "Phone ring mode normal kar diya hai!"
            }
            DeviceActionResult(true, label)
        }.getOrElse {
            openSystemPanel("sound")
        }
    }

    fun openSystemPanel(panel: String): DeviceActionResult {
        val action = when (panel.lowercase()) {
            "wifi", "wi-fi" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS
            "internet", "net", "data" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIRELESS_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "hotspot", "tethering" -> Settings.ACTION_WIRELESS_SETTINGS
            "location", "gps" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "display", "brightness" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound", "volume" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_VOLUME else Settings.ACTION_SOUND_SETTINGS
            "storage" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val started = runCatching {
            appContext.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        return if (started) {
            DeviceActionResult(true, "$panel settings khol rahi hoon.")
        } else {
            DeviceActionResult(false, "$panel settings open nahi ho paayi.")
        }
    }

    fun toggleInternet(enable: Boolean, wifiOnly: Boolean): DeviceActionResult {
        val action = when {
            wifiOnly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> Settings.Panel.ACTION_WIFI
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> Settings.Panel.ACTION_INTERNET_CONNECTIVITY
            wifiOnly -> Settings.ACTION_WIFI_SETTINGS
            else -> Settings.ACTION_WIRELESS_SETTINGS
        }
        val launched = runCatching {
            appContext.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (!launched) {
            return DeviceActionResult(false, "Internet settings panel open nahi ho paaya.")
        }
        val targetLabel = if (wifiOnly) "Wi-Fi" else "Internet"
        val verb = if (enable) "ON" else "OFF"
        return if (MayaAccessibilityBridge.isConnected.value) {
            DeviceActionResult(true, "$targetLabel $verb kar rahi hoon!")
        } else {
            DeviceActionResult(
                true,
                "$targetLabel panel khol diya hai — switch tap karke $verb kar lo (auto-toggle ke liye Accessibility ON karo)."
            )
        }
    }

    @Suppress("DEPRECATION")
    fun wakeScreenUp(holdMs: Long = 8_000L): Boolean {
        return runCatching {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "maya:screen_wake"
            )
            wl.acquire(holdMs.coerceIn(1_500L, 15_000L))
            true
        }.getOrDefault(false)
    }

    fun webSearch(query: String): DeviceActionResult {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.google.com/search?q=${Uri.encode(query.trim())}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val started = runCatching { appContext.startActivity(intent) }.isSuccess
        return if (started) {
            DeviceActionResult(true, "Google par \"$query\" search kar rahi hoon.")
        } else {
            DeviceActionResult(false, "Browser open nahi ho paaya.")
        }
    }

    @SuppressLint("MissingPermission")
    fun getLastKnownLocationLink(): String? {
        val hasFine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null

        return runCatching {
            val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val providers = lm.getProviders(true)
            var best: Location? = null
            for (provider in providers) {
                val loc = lm.getLastKnownLocation(provider) ?: continue
                if (best == null || loc.accuracy < best.accuracy) {
                    best = loc
                }
            }
            best?.let { "https://maps.google.com/?q=${it.latitude},${it.longitude}" }
        }.getOrNull()
    }
}
