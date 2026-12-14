package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import com.example.control.InstalledAppInfo
import com.example.control.MayaAccessibilityBridge
import com.example.control.MayaControlRuntimeState
import com.example.control.MayaRuntime
import com.example.data.prefs.MayaUserSettings
import com.example.ui.AiTaskState
import com.example.ui.theme.LocalMayaTheme
import com.example.ui.theme.MayaCard
import com.example.ui.theme.MayaPill
import com.example.ui.theme.MayaPrimaryButton
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TerminalScreen(
    memoriesCount: Int,
    rulesCount: Int,
    aiState: AiTaskState,
    onAskAi: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    val history = remember {
        mutableStateListOf(
            "Maya Console v5.2.71 (Android ${Build.VERSION.RELEASE})",
            "Type 'help' for built-in commands or 'ask <question>' for Gemini."
        )
    }
    var command by remember { mutableStateOf("") }

    fun executeCommand(raw: String) {
        val cmd = raw.trim()
        if (cmd.isEmpty()) return
        history.add("$ $cmd")
        when {
            cmd.equals("help", ignoreCase = true) -> {
                history.add("Commands: help, status, date, calc <a+b>, clear, ask <prompt>")
            }
            cmd.equals("clear", ignoreCase = true) -> {
                history.clear()
            }
            cmd.equals("date", ignoreCase = true) -> {
                history.add(SimpleDateFormat("EEE MMM d HH:mm:ss z yyyy", Locale.getDefault()).format(Date()))
            }
            cmd.equals("status", ignoreCase = true) -> {
                history.add("Device: ${Build.MANUFACTURER} ${Build.MODEL} · SDK ${Build.VERSION.SDK_INT}")
                history.add("Memories: $memoriesCount · Rules: $rulesCount · AI: Firebase Gemini Ready")
            }
            cmd.startsWith("calc ", ignoreCase = true) -> {
                val expr = cmd.removePrefix("calc ").trim()
                history.add("Result: ${evalSimpleArithmetic(expr)}")
            }
            cmd.startsWith("ask ", ignoreCase = true) -> {
                val q = cmd.removePrefix("ask ").trim()
                history.add("Routing to Maya AI…")
                onAskAi(q)
            }
            else -> {
                history.add("Routing command to Maya AI…")
                onAskAi("You are a developer terminal assistant. Briefly answer or show the exact command for: $cmd")
            }
        }
    }

    Column(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MayaCard(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            elevated = true,
        ) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                history.forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = if (line.startsWith("$")) palette.primary else palette.textPrimary,
                    )
                }
                if (aiState is AiTaskState.Streaming || aiState is AiTaskState.Success) {
                    val out = when (aiState) {
                        is AiTaskState.Streaming -> aiState.text
                        is AiTaskState.Success -> aiState.text
                        else -> ""
                    }
                    Text(
                        text = out,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = palette.success,
                    )
                } else if (aiState is AiTaskState.Error) {
                    Text(
                        text = "ERR: ${aiState.message}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = palette.error,
                    )
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = command,
                onValueChange = { command = it },
                modifier = Modifier.weight(1f).testTag("terminal_input"),
                placeholder = { Text("help, status, calc 24*7, ask …") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        executeCommand(command)
                        command = ""
                    }
                ),
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = {
                    executeCommand(command)
                    command = ""
                },
                modifier = Modifier.size(48.dp).testTag("terminal_run"),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Run command", tint = palette.primary)
            }
        }
    }
}

private fun evalSimpleArithmetic(expr: String): String {
    return runCatching {
        val clean = expr.replace(" ", "")
        when {
            "+" in clean -> clean.split("+").sumOf { it.toDouble() }.toString()
            "-" in clean -> {
                val p = clean.split("-")
                (p[0].toDouble() - p.drop(1).sumOf { it.toDouble() }).toString()
            }
            "*" in clean -> clean.split("*").fold(1.0) { acc, s -> acc * s.toDouble() }.toString()
            "/" in clean -> {
                val p = clean.split("/")
                (p[0].toDouble() / p[1].toDouble()).toString()
            }
            else -> clean.toDouble().toString()
        }
    }.getOrElse { "Syntax error (supports +, -, *, /)" }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    pendingUrl: String? = null,
    onConsumePendingUrl: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    val context = LocalContext.current
    var urlInput by remember { mutableStateOf(pendingUrl?.takeIf { it.isNotBlank() } ?: "https://www.google.com") }
    var webView by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(pendingUrl, webView) {
        val target = pendingUrl?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        urlInput = target
        webView?.loadUrl(target)
        onConsumePendingUrl()
    }

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = { if (webView?.canGoBack() == true) webView?.goBack() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Browser back", tint = palette.textPrimary)
            }
            IconButton(onClick = { if (webView?.canGoForward() == true) webView?.goForward() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Browser forward", tint = palette.textPrimary)
            }
            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.weight(1f).testTag("browser_url_input"),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(
                    onGo = {
                        val target = normalizeUrl(urlInput)
                        urlInput = target
                        webView?.loadUrl(target)
                    }
                ),
            )
            IconButton(onClick = { webView?.reload() }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Reload", tint = palette.primary)
            }
            IconButton(
                onClick = {
                    runCatching {
                        val current = urlInput.trim()
                        val viewUri = if (current.startsWith("file://")) {
                            val file = File(Uri.parse(current).path.orEmpty())
                            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                        } else {
                            Uri.parse(normalizeUrl(current))
                        }
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(viewUri, if (current.startsWith("file://")) "text/html" else null)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                },
                modifier = Modifier.testTag("browser_open_external"),
            ) {
                Icon(Icons.Rounded.OpenInBrowser, contentDescription = "Open in external browser", tint = palette.primary)
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "Google" to "https://www.google.com",
                "Wikipedia" to "https://en.wikipedia.org",
                "GitHub" to "https://github.com",
            ).forEach { (label, url) ->
                MayaPill(text = label, selected = false, onClick = {
                    urlInput = url
                    webView?.loadUrl(url)
                })
            }
        }
        Spacer(Modifier.height(8.dp))

        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(18.dp)),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = true
                    settings.allowContentAccess = true
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (!url.isNullOrBlank()) urlInput = url
                        }
                    }
                    loadUrl(urlInput)
                    webView = this
                }
            },
        )
        Spacer(Modifier.height(10.dp))
    }
}

private fun normalizeUrl(raw: String): String {
    val t = raw.trim()
    return when {
        t.startsWith("http://") || t.startsWith("https://") || t.startsWith("file://") -> t
        "." in t && " " !in t -> "https://$t"
        else -> "https://www.google.com/search?q=${Uri.encode(t)}"
    }
}

private data class DrawStroke(
    val points: List<Offset>,
    val color: Color,
)

@Composable
fun WhiteboardScreen(
    aiState: AiTaskState,
    onSolveBitmap: (Bitmap, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    val strokes = remember { mutableStateListOf<DrawStroke>() }
    var currentPoints by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var activeColor by remember { mutableStateOf(palette.primary) }
    var canvasSizePx by remember { mutableStateOf(Pair(900, 700)) }

    val brushColors = listOf(palette.primary, palette.error, palette.success, palette.warning, palette.textPrimary)

    Column(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                brushColors.forEach { c ->
                    Box(
                        modifier = Modifier
                            .size(if (c == activeColor) 32.dp else 24.dp)
                            .clip(CircleShape)
                            .background(c)
                            .clickable { activeColor = c },
                    )
                }
            }
            Row {
                IconButton(onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) }) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo stroke", tint = palette.textPrimary)
                }
                IconButton(onClick = { strokes.clear() }) {
                    Icon(Icons.Rounded.Clear, contentDescription = "Clear board", tint = palette.error)
                }
            }
        }

        MayaCard(
            modifier = Modifier.fillMaxWidth().height(320.dp),
            contentPadding = 4.dp,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (palette.isLight) Color.White else Color(0xFF0E1324))
                    .pointerInput(activeColor) {
                        canvasSizePx = size.width.coerceAtLeast(300) to size.height.coerceAtLeast(300)
                        detectDragGestures(
                            onDragStart = { offset -> currentPoints = listOf(offset) },
                            onDrag = { change, _ ->
                                change.consume()
                                currentPoints = currentPoints + change.position
                            },
                            onDragEnd = {
                                if (currentPoints.isNotEmpty()) {
                                    strokes.add(DrawStroke(currentPoints, activeColor))
                                    currentPoints = emptyList()
                                }
                            },
                        )
                    },
            ) {
                val drawList = if (currentPoints.isNotEmpty()) {
                    strokes + DrawStroke(currentPoints, activeColor)
                } else {
                    strokes
                }
                drawList.forEach { s ->
                    if (s.points.size >= 2) {
                        val path = Path().apply {
                            moveTo(s.points.first().x, s.points.first().y)
                            s.points.drop(1).forEach { lineTo(it.x, it.y) }
                        }
                        drawPath(
                            path = path,
                            color = s.color,
                            style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    }
                }
            }
        }

        MayaPrimaryButton(
            text = "Ask Maya to Explain or Solve Sketch",
            onClick = {
                val bmp = renderStrokesToBitmap(
                    strokes = strokes.toList(),
                    width = canvasSizePx.first,
                    height = canvasSizePx.second,
                    bgColor = if (palette.isLight) Color.White else Color(0xFF0E1324),
                )
                onSolveBitmap(bmp, "Read the handwritten math, diagram, or sketch on this whiteboard and solve or explain it clearly.")
            },
            enabled = strokes.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().testTag("whiteboard_solve_btn"),
        )

        Box(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            AiResultCard("Whiteboard Vision", aiState)
        }
    }
}

private fun renderStrokesToBitmap(
    strokes: List<DrawStroke>,
    width: Int,
    height: Int,
    bgColor: Color,
): Bitmap {
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    canvas.drawColor(bgColor.toArgb())
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 8f
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND
    }
    strokes.forEach { s ->
        if (s.points.size >= 2) {
            paint.color = s.color.toArgb()
            val path = android.graphics.Path()
            path.moveTo(s.points.first().x, s.points.first().y)
            s.points.drop(1).forEach { path.lineTo(it.x, it.y) }
            canvas.drawPath(path, paint)
        }
    }
    return bmp
}

@Composable
fun AccessibilityHelperScreen(
    settings: MayaUserSettings = MayaUserSettings(),
    liveContext: com.example.control.MayaLiveContext = com.example.control.MayaLiveContext(),
    onRunCommand: (String) -> Unit = {},
    onToggleBackground: (Boolean) -> Unit = {},
    onToggleWakeWord: (Boolean) -> Unit = {},
    onToggleProactiveCompanion: (Boolean) -> Unit = {},
    onToggleAutoAnswer: (Boolean) -> Unit = { MayaControlRuntimeState.setAutoAnswerCalls(it) },
    onSaveUnlockGesture: (List<Pair<Float, Float>>) -> Unit = {},
    onSaveUnlockPin: (String) -> Unit = {},
    onTestUnlockGesture: () -> Unit = {},
    onGetLaunchableApps: () -> List<InstalledAppInfo> = { emptyList() },
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    val context = LocalContext.current
    val bgActive by MayaControlRuntimeState.isBackgroundActive.collectAsStateWithLifecycle()
    val autoAnswer by MayaControlRuntimeState.autoAnswerCalls.collectAsStateWithLifecycle()
    val a11yConnected by MayaAccessibilityBridge.isConnected.collectAsStateWithLifecycle()
    val lastEvent by MayaControlRuntimeState.lastControlEvent.collectAsStateWithLifecycle()
    val wakeListening by MayaRuntime.getVoice(context).wakeWordActive.collectAsStateWithLifecycle()

    var customCommand by remember { mutableStateOf("") }
    var appFilter by remember { mutableStateOf("") }
    val installedApps = remember { onGetLaunchableApps() }
    val filteredApps = remember(appFilter, installedApps) {
        if (appFilter.isBlank()) installedApps
        else installedApps.filter { it.label.contains(appFilter, ignoreCase = true) }
    }

    val initialSavedPoints = remember(settings.savedUnlockGestureJson) {
        parseSavedGesturePoints(settings.savedUnlockGestureJson)
    }
    var drawnNormPoints by remember(settings.savedUnlockGestureJson) {
        mutableStateOf(initialSavedPoints)
    }
    var lockPinInput by remember(settings.savedUnlockPin) {
        mutableStateOf(settings.savedUnlockPin)
    }
    var gestureSaveNotice by remember { mutableStateOf("") }

    val controlPermissions = remember {
        MayaRuntime.buildAllControlPermissions()
    }
    val permLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.any { it }) {
            onToggleBackground(true)
        }
    }

    val answerGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.ANSWER_PHONE_CALLS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    } else true

    val micGranted = ContextCompat.checkSelfPermission(
        context,
        android.Manifest.permission.RECORD_AUDIO
    ) == android.content.pm.PackageManager.PERMISSION_GRANTED

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 0. Live A-to-Z Smart Sensors & Maya Vision Telemetry Card
        MayaCard(
            modifier = Modifier.fillMaxWidth().testTag("control_live_sensors_card"),
            elevated = true,
            accentGlow = palette.primary,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Live Smart Sensors & Context (${liveContext.activeSensorsCount} active)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = palette.primary,
                )
                Text(
                    text = liveContext.humanSummary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                )
                val luxLabel = if (liveContext.lux >= 0f) "${liveContext.lux.toInt()} lux" else "N/A"
                val speedLabel = "${liveContext.speedKmh.toInt()} km/h"
                val batLabel = "${liveContext.batteryPercent}%${if (liveContext.isCharging) " ⚡" else ""}"
                Text(
                    text = "Motion: ${liveContext.activity} (${liveContext.posture}) · Speed: $speedLabel · Steps: ${liveContext.sessionSteps}\n" +
                        "Light: ${liveContext.lighting} ($luxLabel) · Proximity: ${if (liveContext.isNearProximity) "Covered / Pocket" else "Open"}\n" +
                        "Power: $batLabel · Audio: ${if (liveContext.headphonesConnected) "Headphones" else "Speaker"} · Net: ${liveContext.networkType}\n" +
                        "Active App: ${liveContext.activeAppLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
                if (liveContext.availableSensorsLabel.isNotBlank()) {
                    Text(
                        text = "Hardware Sensors: ${liveContext.availableSensorsLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.success,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MayaPill(
                        text = "Main kya kar raha hoon?",
                        selected = false,
                        onClick = { onRunCommand("main kya kar raha hoon aur mere sensors kya dikha rahe hain?") },
                        modifier = Modifier.testTag("control_sensor_ask_pill"),
                    )
                    MayaPill(
                        text = "Mujhe Dekho (Maya Eyes)",
                        selected = false,
                        onClick = { onRunCommand("mujhe dekho") },
                        modifier = Modifier.testTag("control_sensor_vision_pill"),
                    )
                    MayaPill(
                        text = "Phone Silent",
                        selected = false,
                        onClick = { onRunCommand("silent mode") },
                    )
                    MayaPill(
                        text = "Ring Normal",
                        selected = false,
                        onClick = { onRunCommand("normal mode") },
                    )
                }
            }
        }

        // 1. 24/7 Background Mode + "Maya" Wake-Word + Battery Keep-Alive
        MayaCard(modifier = Modifier.fillMaxWidth(), elevated = true, accentGlow = if (bgActive) palette.success else null) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("24/7 Background Service", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                        Text(
                            if (bgActive) "Running 24/7 with CPU wake-lock & quick controls."
                            else "Keep Maya active when screen is off or other apps are open.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = bgActive,
                        onCheckedChange = { enable ->
                            if (enable) permLauncher.launch(controlPermissions)
                            onToggleBackground(enable)
                        },
                        modifier = Modifier.testTag("control_bg_switch"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("\"Maya\" 24/7 Wake-Word", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            when {
                                !micGranted -> "Mic permission needed to hear \"Maya\" anytime."
                                settings.wakeWordEnabled && wakeListening -> "Listening for \"Maya\" (screen ON or OFF)."
                                settings.wakeWordEnabled -> "Wake-word ready — turn Background Service ON."
                                else -> "Tap switch to wake Maya hands-free by saying \"Maya\"."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (wakeListening) palette.success else palette.textSecondary,
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = settings.wakeWordEnabled,
                        onCheckedChange = { enable ->
                            if (enable && !micGranted) permLauncher.launch(controlPermissions)
                            onToggleWakeWord(enable)
                        },
                        modifier = Modifier.testTag("control_wake_word_switch"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Proactive GF Check-In (Tokna)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            if (settings.proactiveCompanionCheckIn) {
                                if (a11yConnected) "Camera, WhatsApp, Maps ya unlock par Maya khud poochhegi."
                                else "Unlock par bolegi — Camera/apps ke liye Accessibility ON rakho."
                            } else {
                                "Turn ON so Maya naturally asks 'kaha ja rahe ho / kya kar rahe ho'."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (settings.proactiveCompanionCheckIn && a11yConnected) palette.success else palette.textSecondary,
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = settings.proactiveCompanionCheckIn,
                        onCheckedChange = onToggleProactiveCompanion,
                        modifier = Modifier.testTag("control_proactive_companion_switch"),
                    )
                }

                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }.onFailure {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("control_battery_opt_btn"),
                ) {
                    Text("Allow Unrestricted Battery (Stops 24/7 Kill)")
                }

                Text("Status: $lastEvent", style = MaterialTheme.typography.labelSmall, color = palette.primary)
            }
        }

        // 2. Call Control & Auto-Answer
        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Busy Mode: Auto-Answer All Calls", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Jab aap busy ho toh normal phone call aur WhatsApp voice/video call dono khud receive ho jayengi. Bolo \"Main busy hoon call utha lena\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = autoAnswer,
                        onCheckedChange = { on ->
                            if (on && !answerGranted) permLauncher.launch(controlPermissions)
                            onToggleAutoAnswer(on)
                        },
                        modifier = Modifier.testTag("control_auto_answer_switch"),
                    )
                }
                Text(
                    "Busy Auto-Answer (Normal + WhatsApp): ${if (autoAnswer) "ON" else "OFF"} · Call Permission: ${if (answerGranted) "Granted" else "Needed"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (autoAnswer || answerGranted) palette.success else palette.warning,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onRunCommand("call receive karo") },
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) { Text("Answer Call") }
                    OutlinedButton(
                        onClick = { onRunCommand("call cut karo") },
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) { Text("End Call") }
                }
                MayaPrimaryButton(
                    text = "Grant Call, Mic & Contacts Permissions",
                    onClick = { permLauncher.launch(controlPermissions) },
                    modifier = Modifier.fillMaxWidth().testTag("control_grant_perms_btn"),
                )
            }
        }

        // 3. Voice / Text Full Control Command Runner
        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Run Any Command (YouTube, Net, Apps, Unlock)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = customCommand,
                        onValueChange = { customCommand = it },
                        placeholder = { Text("e.g. youtube pe koi achaa sa gaana bajao") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("control_cmd_input"),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (customCommand.isNotBlank()) {
                                    onRunCommand(customCommand.trim())
                                    customCommand = ""
                                }
                            }
                        ),
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            if (customCommand.isNotBlank()) {
                                onRunCommand(customCommand.trim())
                                customCommand = ""
                            }
                        },
                        modifier = Modifier.size(48.dp).testTag("control_cmd_run"),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Execute command", tint = palette.primary)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        "Smart Song" to "youtube pe koi achaa sa gaana bajao",
                        "Skip Ad" to "skip ad",
                        "Skip / Next" to "skip",
                        "Open Phone" to "maya open phone",
                        (if (autoAnswer) "Busy: ON" else "Busy: OFF") to (if (autoAnswer) "busy mode off" else "main busy hoon call utha lena"),
                        "Answer Call" to "call uthao",
                        "Net ON" to "net on karo",
                        "Net OFF" to "net off karo",
                        "Wi-Fi ON" to "wifi on karo",
                        "6 AM Alarm" to "subah 6 baje ka alarm laga do",
                        "Show Alarms" to "alarms dikhao",
                        "Play/Pause" to "pause",
                        "Next Song" to "next song",
                        "Torch On" to "torch on",
                        "Torch Off" to "torch off",
                        "Volume +" to "volume up",
                        "Volume -" to "volume down",
                        "Scroll Down" to "scroll down",
                        "Swipe Left" to "swipe left",
                        "Read Screen" to "read screen",
                        "Back" to "back",
                        "Home" to "home",
                        "Screenshot" to "screenshot",
                    ).forEach { (label, cmd) ->
                        MayaPill(text = label, selected = false, onClick = { onRunCommand(cmd) })
                    }
                }
            }
        }

        // 4. Screen Gesture / Pattern Trainer (for "Maya phone kholo")
        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Phone Pattern / Gesture Trainer (${if (drawnNormPoints.size >= 2) "Saved" else "Not Set"})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Security Note: Android blocks any app from reading your OS lockscreen PIN/pattern directly. Draw your pattern or unlock swipe here—when you say \"Maya phone kholo\", Maya wakes the screen and replays this gesture (works seamlessly on unlocked/Smart Lock screens).",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )

                val padBg = if (palette.isLight) Color(0xFF15192B) else Color(0xFF0A0E1B)
                val dotColor = palette.textSecondary.copy(alpha = 0.55f)
                val strokeColor = palette.primary
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(padBg),
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("control_pattern_pad")
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { pos ->
                                        val w = size.width.coerceAtLeast(1).toFloat()
                                        val h = size.height.coerceAtLeast(1).toFloat()
                                        gestureSaveNotice = ""
                                        val snapped = snapToPatternDot((pos.x / w).coerceIn(0f, 1f), (pos.y / h).coerceIn(0f, 1f))
                                        drawnNormPoints = listOf(snapped)
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val w = size.width.coerceAtLeast(1).toFloat()
                                        val h = size.height.coerceAtLeast(1).toFloat()
                                        val nx = (change.position.x / w).coerceIn(0f, 1f)
                                        val ny = (change.position.y / h).coerceIn(0f, 1f)
                                        val snapped = snapToPatternDot(nx, ny)
                                        val last = drawnNormPoints.lastOrNull()
                                        if (last == null || ((snapped.first - last.first) * (snapped.first - last.first) + (snapped.second - last.second) * (snapped.second - last.second)) > 0.0004f) {
                                            drawnNormPoints = (drawnNormPoints + snapped).takeLast(80)
                                        }
                                    },
                                )
                            },
                    ) {
                        // Draw 3x3 Android pattern dot guide
                        val cols = listOf(0.22f, 0.50f, 0.78f)
                        val rows = listOf(0.22f, 0.50f, 0.78f)
                        for (ry in rows) {
                            for (cx in cols) {
                                drawCircle(
                                    color = dotColor,
                                    radius = 10.dp.toPx(),
                                    center = Offset(size.width * cx, size.height * ry),
                                    style = Stroke(width = 2.dp.toPx()),
                                )
                                drawCircle(
                                    color = dotColor,
                                    radius = 4.dp.toPx(),
                                    center = Offset(size.width * cx, size.height * ry),
                                )
                            }
                        }

                        if (drawnNormPoints.size >= 2) {
                            val path = Path().apply {
                                val first = drawnNormPoints.first()
                                moveTo(first.first * size.width, first.second * size.height)
                                drawnNormPoints.drop(1).forEach { (nx, ny) ->
                                    lineTo(nx * size.width, ny * size.height)
                                }
                            }
                            drawPath(
                                path = path,
                                color = strokeColor,
                                style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                        }
                    }
                }

                if (gestureSaveNotice.isNotBlank()) {
                    Text(gestureSaveNotice, style = MaterialTheme.typography.labelSmall, color = palette.success)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MayaPrimaryButton(
                        text = "Save Pattern",
                        onClick = {
                            onSaveUnlockGesture(drawnNormPoints)
                            gestureSaveNotice = if (drawnNormPoints.size >= 2) {
                                "Pattern saved! Ab \"Maya phone kholo\" bolkar test karo."
                            } else {
                                "Saved pattern cleared."
                            }
                        },
                        enabled = drawnNormPoints.size >= 2,
                        modifier = Modifier.weight(1f).testTag("control_save_pattern_btn"),
                    )
                    OutlinedButton(
                        onClick = {
                            drawnNormPoints = emptyList()
                            onSaveUnlockGesture(emptyList())
                            gestureSaveNotice = "Pattern cleared."
                        },
                        modifier = Modifier.height(48.dp).testTag("control_clear_pattern_btn"),
                    ) { Text("Clear") }
                    OutlinedButton(
                        onClick = {
                            if (drawnNormPoints.size >= 2) onSaveUnlockGesture(drawnNormPoints)
                            onTestUnlockGesture()
                        },
                        modifier = Modifier.height(48.dp).testTag("control_test_pattern_btn"),
                    ) { Text("Test") }
                }

                Spacer(Modifier.height(4.dp))
                Text(
                    "Or Phone Lockscreen PIN (${if (settings.savedUnlockPin.isNotBlank()) "Saved" else "Optional"})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = lockPinInput,
                        onValueChange = { next -> lockPinInput = next.filter { it.isDigit() }.take(12) },
                        placeholder = { Text("Phone PIN (e.g. 1234)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.weight(1f).testTag("control_unlock_pin_input"),
                    )
                    OutlinedButton(
                        onClick = {
                            onSaveUnlockPin(lockPinInput)
                            gestureSaveNotice = if (lockPinInput.isNotEmpty()) {
                                "Phone PIN saved! Lockscreen par 'Maya phone kholo' bolte hi khul jayega."
                            } else {
                                "Phone PIN cleared."
                            }
                        },
                        modifier = Modifier.height(48.dp).testTag("control_save_pin_btn"),
                    ) { Text("Save PIN") }
                }
            }
        }

        // 5. Accessibility Full Screen & App Control
        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Accessibility App Control: ${if (a11yConnected) "CONNECTED" else "NOT ENABLED"}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (a11yConnected) palette.success else palette.textPrimary,
                )
                Text(
                    "Enable Maya in Android Accessibility Settings so she can auto-play YouTube videos, toggle Net/Wi-Fi, replay your unlock gesture, auto-send WhatsApp, scroll apps, and go Back/Home.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
                MayaPrimaryButton(
                    text = if (a11yConnected) "Accessibility Connected (Settings)" else "Enable Maya Accessibility Service",
                    onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                    modifier = Modifier.fillMaxWidth().testTag("control_a11y_btn"),
                )
                OutlinedButton(
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Text("Open Maya App Info & Permissions")
                }
            }
        }

        // 6. All Installed Apps Control List
        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Installed Apps Under Maya Control (${installedApps.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = appFilter,
                    onValueChange = { appFilter = it },
                    placeholder = { Text("Search any app or say \"<name> kholo\"…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                filteredApps.take(24).forEach { app ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onRunCommand("open ${app.label}") }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.label, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            Text(app.packageName, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        }
                        Text("Open", style = MaterialTheme.typography.labelMedium, color = palette.primary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

private fun snapToPatternDot(nx: Float, ny: Float): Pair<Float, Float> {
    val coords = listOf(0.22f, 0.50f, 0.78f)
    for (ry in coords) {
        for (cx in coords) {
            val dx = nx - cx
            val dy = ny - ry
            if (dx * dx + dy * dy <= 0.0072f) { // ~0.085 normalized snap radius
                return cx to ry
            }
        }
    }
    return nx to ny
}

private fun parseSavedGesturePoints(rawJson: String): List<Pair<Float, Float>> {
    if (rawJson.isBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(rawJson)
        buildList {
            for (i in 0 until arr.length()) {
                val pair = arr.optJSONArray(i) ?: continue
                if (pair.length() >= 2) {
                    add(pair.optDouble(0, 0.5).toFloat() to pair.optDouble(1, 0.5).toFloat())
                }
            }
        }
    }.getOrDefault(emptyList())
}
