package com.example.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.app.Notification
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import kotlin.coroutines.resume
import kotlin.math.abs

private const val TAG = "MayaAccessibility"
private val DURATION_REGEX = Regex("\\b\\d{1,2}:\\d{2}\\b")

object MayaAccessibilityBridge {
    private var serviceRef: MayaAccessibilityService? = null

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _activePackage = MutableStateFlow("")
    val activePackage: StateFlow<String> = _activePackage.asStateFlow()

    private val _foregroundAppSwitches = MutableSharedFlow<String>(extraBufferCapacity = 12)
    val foregroundAppSwitches: SharedFlow<String> = _foregroundAppSwitches.asSharedFlow()

    @Volatile
    private var lastDispatchedAppPkg: String = ""

    internal fun attach(service: MayaAccessibilityService) {
        serviceRef = service
        _isConnected.value = true
    }

    internal fun detach() {
        serviceRef = null
        _isConnected.value = false
    }

    internal fun onPackageChanged(pkg: String, isWindowStateChanged: Boolean = false) {
        _activePackage.value = pkg
        if (!isWindowStateChanged) return
        val lower = pkg.lowercase()
        val isHomeOrLauncher = lower.contains("launcher") || lower.contains("trebuchet")
        if (isHomeOrLauncher) {
            lastDispatchedAppPkg = ""
            return
        }
        val isNoisePackage = lower == "com.example" ||
            lower == "android" ||
            lower.contains("systemui") ||
            lower.contains("inputmethod") ||
            lower.contains("gboard") ||
            lower.contains("keyboard") ||
            lower.contains("permissioncontroller") ||
            lower.contains("packageinstaller") ||
            lower.contains("incallui") ||
            lower.contains("dialer") ||
            lower.contains("telecom")
        if (!isNoisePackage && !lower.equals(lastDispatchedAppPkg, ignoreCase = true)) {
            lastDispatchedAppPkg = lower
            _foregroundAppSwitches.tryEmit(pkg)
        }
    }

    fun performBack(): Boolean =
        serviceRef?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) == true

    fun performHome(): Boolean =
        serviceRef?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) == true

    fun performRecents(): Boolean =
        serviceRef?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS) == true

    fun openNotifications(): Boolean =
        serviceRef?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) == true

    fun openQuickSettings(): Boolean =
        serviceRef?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS) == true

    fun lockScreen(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            serviceRef?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) == true
        } else {
            false
        }
    }

    fun takeScreenshot(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            serviceRef?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT) == true
        } else {
            false
        }
    }

    fun clickNodeByText(targetText: String): Boolean {
        val svc = serviceRef ?: return false
        val root = svc.rootInActiveWindow ?: return false
        val query = targetText.trim().lowercase()
        if (query.isEmpty()) return false

        val matched = findClickableNodeByText(root, query) ?: return false
        return clickOrTapNode(svc, matched)
    }

    fun scroll(forward: Boolean): Boolean {
        val svc = serviceRef ?: return false
        val root = svc.rootInActiveWindow ?: return false
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        val scrollable = findScrollableNode(root)
        if (scrollable != null && scrollable.performAction(action)) {
            return true
        }
        return performSwipe(if (forward) "up" else "down")
    }

    fun performSwipe(direction: String): Boolean {
        val svc = serviceRef ?: return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val dm = svc.resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val (sx, sy, ex, ey) = when (direction.lowercase()) {
            "left" -> listOf(w * 0.82f, h * 0.50f, w * 0.18f, h * 0.50f)
            "right" -> listOf(w * 0.18f, h * 0.50f, w * 0.82f, h * 0.50f)
            "down" -> listOf(w * 0.50f, h * 0.30f, w * 0.50f, h * 0.76f)
            else -> listOf(w * 0.50f, h * 0.74f, w * 0.50f, h * 0.26f) // "up" / scroll down
        }
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 280L)
        return svc.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun doubleTapCenter(): Boolean {
        val svc = serviceRef ?: return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val dm = svc.resources.displayMetrics
        val cx = dm.widthPixels * 0.5f
        val cy = dm.heightPixels * 0.48f
        val path1 = Path().apply { moveTo(cx, cy) }
        val path2 = Path().apply { moveTo(cx, cy) }
        val s1 = GestureDescription.StrokeDescription(path1, 0L, 50L)
        val s2 = GestureDescription.StrokeDescription(path2, 110L, 50L)
        return svc.dispatchGesture(GestureDescription.Builder().addStroke(s1).addStroke(s2).build(), null, null)
    }

    fun longClickNodeByText(targetText: String): Boolean {
        val svc = serviceRef ?: return false
        val root = svc.rootInActiveWindow ?: return false
        val query = targetText.trim().lowercase()
        if (query.isEmpty()) return false
        val matched = findClickableNodeByText(root, query) ?: return false
        var current: AccessibilityNodeInfo? = matched
        while (current != null) {
            if (current.isLongClickable && current.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
                return true
            }
            current = current.parent
        }
        return false
    }

    fun readVisibleScreenSummary(): String? {
        val svc = serviceRef ?: return null
        val root = svc.rootInActiveWindow ?: return null
        val pkg = root.packageName?.toString().orEmpty()
        val clickableLabels = LinkedHashSet<String>()
        val editableLabels = LinkedHashSet<String>()
        val textItems = LinkedHashSet<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 160) {
            visited++
            val node = queue.removeFirst()
            val txt = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                node.hintText?.toString()?.trim().orEmpty()
            } else ""
            val label = txt.ifBlank { desc }.ifBlank { hint }.take(60)
            if (label.length >= 2) {
                when {
                    node.isEditable -> if (editableLabels.size < 6) editableLabels.add(label)
                    node.isClickable || node.parent?.isClickable == true -> if (clickableLabels.size < 14) clickableLabels.add(label)
                    else -> if (textItems.size < 14) textItems.add(label)
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        if (clickableLabels.isEmpty() && editableLabels.isEmpty() && textItems.isEmpty()) return null
        return buildString {
            if (pkg.isNotBlank()) append("App: ").append(pkg).append(" | ")
            if (editableLabels.isNotEmpty()) append("Inputs: ").append(editableLabels.joinToString(", ")).append(" | ")
            if (clickableLabels.isNotEmpty()) append("Buttons: ").append(clickableLabels.joinToString(", ")).append(" | ")
            if (textItems.isNotEmpty()) append("Text: ").append(textItems.joinToString(". "))
        }.trim().trimEnd('|').trim()
    }

    fun typeIntoFocusedField(text: String): Boolean {
        val svc = serviceRef ?: return false
        val root = svc.rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findEditableNode(root)
            ?: return false
        return setTextOrPaste(svc, focused, text)
    }

    /**
     * Executes a structured JSON action plan produced by Gemini on ANY third-party app screen
     * (e.g., {"actions": [{"type": "open_app", "target": "ChatGPT"}, {"type": "type_text", "text": "..."}, {"type": "click", "target": "Send"}]}).
     */
    suspend fun executeActionSequence(
        context: Context,
        actions: List<ScreenAutomationAction>,
    ): Boolean {
        if (actions.isEmpty()) return false
        val appCtx = context.applicationContext
        val controller = MayaRuntime.getController(appCtx)
        var anySucceeded = false
        var expectedPkgHint: String? = null
        var lastEditedBounds: Rect? = null

        for ((index, action) in actions.withIndex()) {
            val stepType = action.type.trim().lowercase()
            Log.d(TAG, "Executing JSON step #${index + 1}: type=$stepType target='${action.target}' textLen=${action.text.length}")

            when (stepType) {
                "open_app", "launch_app", "open" -> {
                    val targetApp = action.target.ifBlank { action.text }
                    if (targetApp.isNotBlank()) {
                        val res = controller.openAppByName(targetApp)
                        if (res.success) {
                            anySucceeded = true
                            expectedPkgHint = res.targetPackage
                            MayaControlRuntimeState.recordEvent("Automation: Opened $targetApp")
                            waitForAppWindow(expectedPkgHint, timeoutMs = 3_200L)
                            delay(320L)
                        } else {
                            Log.w(TAG, "open_app failed for '$targetApp': ${res.spokenFeedback}")
                            MayaControlRuntimeState.recordEvent("App nahi mila: $targetApp")
                        }
                    }
                }

                "type_text", "type", "input_text", "enter_text" -> {
                    val payload = action.text.ifBlank { action.target }
                    val targetHint = if (action.text.isNotBlank()) action.target else ""
                    if (payload.isNotBlank()) {
                        val typed = waitAndTypeText(
                            text = payload,
                            targetHint = targetHint,
                            expectedPkgHint = expectedPkgHint,
                            onBoundsCaptured = { lastEditedBounds = it },
                        )
                        if (typed) {
                            anySucceeded = true
                            MayaControlRuntimeState.recordEvent("Automation: Typed text (${payload.take(28)})")
                            delay(220L)
                        } else {
                            Log.w(TAG, "type_text could not find an editable field for hint='$targetHint'")
                        }
                    }
                }

                "click", "tap", "press", "click_text" -> {
                    val label = action.target.ifBlank { action.text }
                    if (label.isNotBlank()) {
                        val clicked = waitAndClickTarget(
                            targetLabel = label,
                            lastEditedBounds = lastEditedBounds,
                        )
                        if (clicked) {
                            anySucceeded = true
                            MayaControlRuntimeState.recordEvent("Automation: Clicked '$label'")
                            delay(250L)
                        } else {
                            Log.w(TAG, "click target '$label' not found on screen")
                        }
                    }
                }

                "long_click", "long_press" -> {
                    val label = action.target.ifBlank { action.text }
                    if (label.isNotBlank() && longClickNodeByText(label)) {
                        anySucceeded = true
                        MayaControlRuntimeState.recordEvent("Automation: Long-clicked '$label'")
                        delay(240L)
                    }
                }

                "double_tap" -> {
                    if (doubleTapCenter()) anySucceeded = true
                    delay(200L)
                }

                "enter", "submit", "ime_enter" -> {
                    val svc = serviceRef
                    val root = svc?.rootInActiveWindow
                    val targetNode = root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                        ?: root?.let { findEditableNode(it) }
                    val submitted = if (targetNode != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        targetNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                    } else {
                        false
                    }
                    if (submitted) anySucceeded = true
                    delay(220L)
                }

                "wait", "delay", "sleep" -> {
                    val ms = (if (action.delayMs > 0L) action.delayMs else 500L).coerceIn(150L, 4_000L)
                    delay(ms)
                }

                "scroll" -> {
                    val forward = !action.target.equals("up", ignoreCase = true)
                    if (scroll(forward)) anySucceeded = true
                    delay(220L)
                }

                "swipe" -> {
                    if (performSwipe(action.target.ifBlank { "up" })) anySucceeded = true
                    delay(450L)
                }

                "back" -> {
                    if (performBack()) anySucceeded = true
                    delay(450L)
                }

                "home" -> {
                    if (performHome()) anySucceeded = true
                    delay(450L)
                }

                "recents" -> {
                    if (performRecents()) anySucceeded = true
                    delay(450L)
                }

                "notifications" -> {
                    if (openNotifications()) anySucceeded = true
                    delay(450L)
                }

                "quick_settings" -> {
                    if (openQuickSettings()) anySucceeded = true
                    delay(450L)
                }

                "screenshot" -> {
                    if (takeScreenshot()) anySucceeded = true
                    delay(450L)
                }

                "volume_up" -> {
                    controller.adjustVolume(true)
                    anySucceeded = true
                }

                "volume_down" -> {
                    controller.adjustVolume(false)
                    anySucceeded = true
                }

                "torch_on" -> {
                    controller.setFlashlight(true)
                    anySucceeded = true
                }

                "torch_off" -> {
                    controller.setFlashlight(false)
                    anySucceeded = true
                }
            }
        }
        return anySucceeded
    }

    private suspend fun waitForAppWindow(expectedPackage: String?, timeoutMs: Long) {
        val deadline = System.currentTimeMillis() + timeoutMs
        delay(550L)
        while (System.currentTimeMillis() < deadline) {
            val svc = serviceRef ?: return
            val root = svc.rootInActiveWindow
            val pkg = root?.packageName?.toString().orEmpty()
            if (pkg.isNotBlank() && pkg != svc.packageName) {
                if (expectedPackage.isNullOrBlank() || pkg.equals(expectedPackage, ignoreCase = true)) {
                    return
                }
            }
            delay(300L)
        }
    }

    private suspend fun waitAndTypeText(
        text: String,
        targetHint: String,
        expectedPkgHint: String?,
        onBoundsCaptured: (Rect) -> Unit,
    ): Boolean {
        for (attempt in 0 until 16) {
            val svc = serviceRef ?: return false
            val root = svc.rootInActiveWindow
            if (root == null) {
                delay(380L)
                continue
            }
            val pkg = root.packageName?.toString().orEmpty()
            if (pkg == svc.packageName && !expectedPkgHint.isNullOrBlank() && attempt < 6) {
                delay(400L)
                continue
            }

            val editable = findBestEditableNode(root, targetHint)
            if (editable != null) {
                val rect = Rect()
                editable.getBoundsInScreen(rect)
                if (!rect.isEmpty) onBoundsCaptured(rect)

                // Focus and click input first so Jetpack Compose / React Native / ChatGPT composer activates
                editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                clickOrTapNode(svc, editable)
                delay(280L)

                val freshRoot = svc.rootInActiveWindow ?: root
                val freshEditable = freshRoot.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    ?: findBestEditableNode(freshRoot, targetHint)
                    ?: editable

                if (setTextOrPaste(svc, freshEditable, text)) {
                    return true
                }
            } else if (targetHint.isNotBlank()) {
                // Some apps show a clickable prompt/search trigger before revealing an EditText
                findSmartClickableNode(svc, root, targetHint, null)?.let { trigger ->
                    clickOrTapNode(svc, trigger)
                    delay(450L)
                    continue
                }
            }
            delay(400L)
        }
        return false
    }

    private suspend fun waitAndClickTarget(
        targetLabel: String,
        lastEditedBounds: Rect?,
    ): Boolean {
        for (attempt in 0 until 14) {
            val svc = serviceRef ?: return false
            val root = svc.rootInActiveWindow
            if (root == null) {
                delay(350L)
                continue
            }
            val node = findSmartClickableNode(svc, root, targetLabel, lastEditedBounds)
            if (node != null && clickOrTapNode(svc, node)) {
                return true
            }

            // Fallback for "Send" button right beside the composer box (e.g., ChatGPT / messaging apps)
            val lower = targetLabel.trim().lowercase()
            val isSendIntent = lower == "send" || lower.contains("send") || lower == "submit" || lower == "bhejo" || lower == "ask"
            if (isSendIntent && attempt >= 4) {
                val dm = svc.resources.displayMetrics
                val box = lastEditedBounds ?: findEditableNode(root)?.let { ed ->
                    Rect().also { ed.getBoundsInScreen(it) }
                }
                if (box != null && !box.isEmpty && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    val tapX = (dm.widthPixels * 0.91f).coerceAtLeast(box.right.toFloat() - 28f)
                        .coerceAtMost(dm.widthPixels * 0.95f)
                    val tapY = box.centerY().toFloat()
                    if (tapCoordinates(svc, tapX, tapY)) {
                        return true
                    }
                }
                // Try IME Enter as final submit fallback
                val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditableNode(root)
                if (focused != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                ) {
                    return true
                }
            }
            delay(380L)
        }
        return false
    }

    private fun setTextOrPaste(
        svc: AccessibilityService,
        node: AccessibilityNodeInfo,
        text: String,
    ): Boolean {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            return true
        }
        // Clipboard paste fallback for custom Compose / WebView text inputs
        return runCatching {
            val cm = svc.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("maya_input", text))
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }.getOrDefault(false)
    }

    private fun findBestEditableNode(
        root: AccessibilityNodeInfo,
        targetHint: String,
    ): AccessibilityNodeInfo? {
        val hintLower = targetHint.trim().lowercase()
        val editables = mutableListOf<AccessibilityNodeInfo>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val cls = node.className?.toString()?.lowercase().orEmpty()
            val supportsSetText = node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }
            if (node.isEditable || supportsSetText || cls.contains("edittext") || cls.contains("autocompletetextview")) {
                if (node.isVisibleToUser) {
                    editables.add(node)
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        if (editables.isEmpty()) return null
        if (hintLower.isNotBlank()) {
            editables.firstOrNull { n ->
                val text = n.text?.toString()?.lowercase().orEmpty()
                val desc = n.contentDescription?.toString()?.lowercase().orEmpty()
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) n.hintText?.toString()?.lowercase().orEmpty() else ""
                val id = n.viewIdResourceName?.lowercase().orEmpty()
                text.contains(hintLower) || desc.contains(hintLower) || hint.contains(hintLower) || id.contains(hintLower)
            }?.let { return it }
        }
        // Prefer currently focused editable, otherwise bottom-most composer/message box (ChatGPT, WhatsApp, etc.)
        editables.firstOrNull { it.isFocused }?.let { return it }
        return editables.maxByOrNull { n ->
            val r = Rect()
            n.getBoundsInScreen(r)
            r.centerY()
        }
    }

    private fun findSmartClickableNode(
        svc: AccessibilityService,
        root: AccessibilityNodeInfo,
        targetLabel: String,
        lastEditedBounds: Rect?,
    ): AccessibilityNodeInfo? {
        val query = targetLabel.trim().lowercase()
        if (query.isEmpty()) return null

        val aliases = buildList {
            add(query)
            when {
                query == "send" || query.contains("send") || query == "bhejo" || query == "submit" -> {
                    add("send prompt")
                    add("send message")
                    add("submit")
                    add("send")
                    add("ask")
                    add("भेजें")
                }
                query == "search" || query.contains("search") || query == "dhundho" -> {
                    add("search")
                    add("खोजें")
                }
                query == "new chat" || query.contains("new chat") -> {
                    add("new chat")
                    add("compose")
                }
            }
        }.distinct()

        val allRoots = buildList {
            add(root)
            runCatching {
                svc.windows.orEmpty().forEach { w ->
                    val r = w.root
                    if (r != null && r != root && r.packageName?.toString() != svc.packageName) {
                        add(r)
                    }
                }
            }
        }

        var bestNode: AccessibilityNodeInfo? = null
        var bestScore = 0
        val dm = svc.resources.displayMetrics
        val isSendQuery = aliases.contains("send")

        for (windowRoot in allRoots) {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(windowRoot)
            while (queue.isNotEmpty()) {
                val node = queue.removeFirst()
                val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
                val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    node.hintText?.toString()?.trim()?.lowercase().orEmpty()
                } else {
                    ""
                }
                val id = node.viewIdResourceName?.lowercase().orEmpty()

                var score = 0
                for (alias in aliases) {
                    when {
                        text == alias || desc == alias -> score = maxOf(score, 100)
                        desc.contains(alias) || text.contains(alias) -> score = maxOf(score, 80)
                        id.endsWith(":id/$alias") || id.contains(alias.replace(" ", "_")) -> score = maxOf(score, 75)
                        hint.contains(alias) -> score = maxOf(score, 60)
                    }
                }

                // Avoid clicking the EditText itself when looking for the Send button
                if (isSendQuery && node.isEditable) {
                    score = 0
                }
                // Avoid accidentally clicking voice/mic button when searching for Send
                if (isSendQuery && (desc.contains("voice") || desc.contains("dictate") || desc.contains("microphone") || desc.contains("mic"))) {
                    score = 0
                }

                if (score > 0) {
                    if (node.isClickable || node.parent?.isClickable == true) {
                        score += 15
                    }
                    if (node.isVisibleToUser) {
                        score += 10
                    }
                    if (score > bestScore) {
                        bestScore = score
                        bestNode = node
                    }
                } else if (isSendQuery && lastEditedBounds != null && node.isClickable && node.isVisibleToUser && !node.isEditable) {
                    val r = Rect()
                    node.getBoundsInScreen(r)
                    val sameRowAsInput = abs(r.centerY() - lastEditedBounds.centerY()) < (dm.density * 48f)
                    val onRightSide = r.left >= dm.widthPixels * 0.72f
                    val notMic = !desc.contains("voice") && !desc.contains("mic") && !desc.contains("attach") && !desc.contains("camera") && !desc.contains("plus")
                    if (sameRowAsInput && onRightSide && notMic && bestScore < 55) {
                        bestScore = 55
                        bestNode = node
                    }
                }

                for (i in 0 until node.childCount) {
                    node.getChild(i)?.let { queue.add(it) }
                }
            }
        }
        return bestNode
    }

    /**
     * Watches briefly for Clock app confirmation UI in case OEM ignores EXTRA_SKIP_UI.
     */
    suspend fun automateClockAlarmConfirm(): Boolean {
        delay(650L)
        for (attempt in 0 until 8) {
            val svc = serviceRef ?: return false
            val root = svc.rootInActiveWindow
            if (root != null) {
                val pkg = root.packageName?.toString().orEmpty().lowercase()
                if (pkg.contains("clock") || pkg.contains("deskclock") || pkg.contains("alarm")) {
                    val confirmBtn = findClickableNodeByExactOrContains(
                        root,
                        listOf("save", "done", "ok", "set alarm", "create")
                    )
                    if (confirmBtn != null && clickOrTapNode(svc, confirmBtn)) {
                        return true
                    }
                }
            }
            delay(400L)
        }
        return false
    }

    /**
     * Universal cross-app automation: waits for the target app, opens its Search bar if needed,
     * types the query, submits search, and optionally taps the first matching result.
     */
    suspend fun automateInAppSearch(
        targetPackageHint: String?,
        query: String,
        autoTapFirstResult: Boolean = true,
    ): Boolean {
        if (query.isBlank()) return false
        var typedQuery = false
        delay(900L)

        for (attempt in 0 until 18) {
            val svc = serviceRef ?: return false
            val root = svc.rootInActiveWindow
            if (root == null) {
                delay(450L)
                continue
            }
            val pkg = root.packageName?.toString().orEmpty()
            if (pkg == svc.packageName) {
                delay(450L)
                continue
            }
            if (!targetPackageHint.isNullOrBlank() &&
                !pkg.equals(targetPackageHint, ignoreCase = true) &&
                attempt < 5
            ) {
                delay(450L)
                continue
            }

            // Dismiss promo/onboarding popups
            findClickableNodeByExactOrContains(
                root,
                listOf("no thanks", "not now", "dismiss", "skip", "allow")
            )?.let { clickOrTapNode(svc, it) }

            val dm = svc.resources.displayMetrics
            if (!typedQuery) {
                val editable = findEditableNode(root)
                if (editable != null) {
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query)
                    }
                    editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        editable.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                    }
                    typedQuery = true
                    delay(750L)
                    continue
                }
                val searchBtn = findAnySearchNode(root)
                if (searchBtn != null && clickOrTapNode(svc, searchBtn)) {
                    delay(550L)
                    continue
                }
            } else {
                // Results are loading or shown: tap first clear matching non-ad card if requested
                if (autoTapFirstResult) {
                    val firstMatch = findClickableNodeByText(root, query.lowercase().take(18))
                        ?: findTopLargeCardRect(svc, root)?.let { r ->
                            if (tapCoordinates(svc, r.centerX().toFloat(), r.centerY().toFloat())) {
                                return true
                            }
                            null
                        }
                    if (firstMatch != null && !firstMatch.isEditable && clickOrTapNode(svc, firstMatch)) {
                        MayaRuntime.getVoice(svc).speak("\"$query\" khol diya hai!")
                        return true
                    }
                } else {
                    return true
                }
            }

            // Fallback: tap upper search bar area if app hides search Accessibility labels
            if (!typedQuery && attempt == 6 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                tapCoordinates(svc, dm.widthPixels * 0.45f, dm.heightPixels * 0.11f)
            }
            delay(450L)
        }
        return typedQuery
    }

    /**
     * Multi-step YouTube auto-play automation (runs in MayaRuntime backgroundScope):
     * Works for both YouTube app and browser m.youtube.com, skips popups/ads,
     * clicks/gesture-taps the first real video result automatically (avoiding Shorts/chips/ads/3-dot menus),
     * verifies video player opened, and auto-skips pre-roll ads.
     */
    suspend fun automateYouTubePlay(query: String, announceOnPlay: Boolean = false): Boolean {
        var searchedManually = false
        var tappedVideo = false
        delay(400L)

        for (attempt in 0 until 20) {
            val svc = serviceRef ?: return false
            val root = svc.rootInActiveWindow
            if (root == null) {
                delay(220L)
                continue
            }
            val pkg = root.packageName?.toString().orEmpty()
            val isYouTubeOrBrowser = pkg.contains("youtube", ignoreCase = true) ||
                pkg.contains("chrome", ignoreCase = true) ||
                pkg.contains("browser", ignoreCase = true) ||
                pkg.contains("webview", ignoreCase = true)

            if (!isYouTubeOrBrowser) {
                delay(220L)
                continue
            }

            // Dismiss promo/consent popups or skip ads if shown
            findClickableNodeByExactOrContains(
                root,
                listOf("skip ad", "skip ads", "विज्ञापन छोड़ें", "no thanks", "not now", "dismiss", "reject all", "accept all")
            )?.let { clickOrTapNode(svc, it) }

            if (isYouTubePlayerActive(svc, root)) {
                tappedVideo = true
                break
            }

            val dm = svc.resources.displayMetrics
            // Try finding an explicit video item by duration/views metadata
            val videoNode = findYouTubePlayableNode(svc, root)
            if (videoNode != null) {
                val rect = Rect()
                videoNode.getBoundsInScreen(rect)
                // Prefer clicking safe thumbnail/title area left of the 3-dot overflow menu
                val clicked = if (!rect.isEmpty && rect.width() > dm.widthPixels * 0.55f) {
                    val safeX = minOf(rect.centerX().toFloat(), dm.widthPixels * 0.40f)
                    tapCoordinates(svc, safeX, rect.centerY().toFloat()) || clickOrTapNode(svc, videoNode)
                } else {
                    clickOrTapNode(svc, videoNode)
                }
                if (clicked) {
                    delay(1000L)
                    val verifyRoot = svc.rootInActiveWindow
                    if (verifyRoot != null && isYouTubePlayerActive(svc, verifyRoot)) {
                        tappedVideo = true
                        break
                    }
                    tappedVideo = true
                    break
                }
            }

            // If YouTube opened Home (or needs search submit), trigger in-app Search first
            if (!searchedManually && attempt >= 2 && query.isNotBlank() && pkg.contains("youtube", true)) {
                val existingEdit = findEditableNode(root)
                if (existingEdit != null) {
                    searchedManually = true
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query)
                    }
                    existingEdit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        existingEdit.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                    }
                    delay(650L)
                    svc.rootInActiveWindow?.let { r ->
                        findClickableNodeByText(r, query.lowercase().take(16))
                            ?.let { clickOrTapNode(svc, it) }
                    }
                    delay(750L)
                    continue
                }
                val searchBtn = findClickableNodeByExactOrContains(root, listOf("search", "खोजें"))
                if (searchBtn != null && clickOrTapNode(svc, searchBtn)) {
                    searchedManually = true
                    delay(500L)
                    val newRoot = svc.rootInActiveWindow
                    val edit = newRoot?.let { findEditableNode(it) }
                    if (edit != null) {
                        val args = Bundle().apply {
                            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query)
                        }
                        edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            edit.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                        }
                        delay(550L)
                        svc.rootInActiveWindow?.let { r ->
                            findClickableNodeByText(r, query.lowercase().take(16))
                                ?.let { clickOrTapNode(svc, it) }
                        }
                    }
                    delay(750L)
                    continue
                }
            }

            // Guaranteed visual fallback if YouTube Litho/WebView hid accessibility labels on search results
            if (attempt >= 4 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val fallbackRect = findTopLargeCardRect(svc, root)
                val tapX = if (fallbackRect != null) {
                    minOf(fallbackRect.centerX().toFloat(), dm.widthPixels * 0.40f)
                } else {
                    dm.widthPixels * 0.36f
                }
                val tapY = if (attempt <= 5) {
                    fallbackRect?.centerY()?.toFloat() ?: (dm.heightPixels * 0.33f)
                } else {
                    dm.heightPixels * 0.46f
                }
                if (tapCoordinates(svc, tapX, tapY)) {
                    delay(480L)
                    val verifyRoot = svc.rootInActiveWindow
                    if (verifyRoot == null || isYouTubePlayerActive(svc, verifyRoot) || attempt >= 6) {
                        tappedVideo = true
                        break
                    }
                }
            }

            delay(240L)
        }

        if (tappedVideo) {
            if (announceOnPlay) {
                serviceRef?.let { svc ->
                    MayaRuntime.getVoice(svc).speak("YouTube par gaana play kar diya hai!")
                }
            }
            // Watch for skippable pre-roll ads for ~14 seconds after video opens
            for (i in 0 until 18) {
                delay(750L)
                val svc = serviceRef ?: break
                val root = svc.rootInActiveWindow ?: continue
                val pkg = root.packageName?.toString().orEmpty().lowercase()
                if (!pkg.contains("youtube") && !pkg.contains("chrome") && !pkg.contains("browser")) {
                    break
                }
                if (tryClickYouTubeSkipAdNode(svc, root)) {
                    delay(450L)
                }
            }
        }
        return tappedVideo
    }

    /**
     * Tries to click YouTube's Skip Ad button immediately; optionally taps YouTube Player's Next button.
     * Returns: 1 = Ad skipped, 2 = Next video tapped, 0 = nothing clicked on screen.
     */
    fun skipYouTubeAdOrNext(nextIfNoAd: Boolean): Int {
        val svc = serviceRef ?: return 0
        val root = svc.rootInActiveWindow ?: return 0
        if (tryClickYouTubeSkipAdNode(svc, root)) {
            return 1
        }
        if (nextIfNoAd) {
            val nextNode = findYouTubeNextVideoNode(root)
            if (nextNode != null && clickOrTapNode(svc, nextNode)) {
                return 2
            }
        }
        return 0
    }

    private var lastAutoSkipScanMs = 0L

    internal fun onWindowContentCheckForYouTubeAds(svc: MayaAccessibilityService, pkg: String) {
        val lowerPkg = pkg.lowercase()
        if (!lowerPkg.contains("youtube") && !lowerPkg.contains("chrome") && !lowerPkg.contains("browser")) {
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastAutoSkipScanMs < 650L) return
        lastAutoSkipScanMs = now
        val root = svc.rootInActiveWindow ?: return
        if (tryClickYouTubeSkipAdNode(svc, root)) {
            MayaControlRuntimeState.recordEvent("YouTube Ad auto-skipped")
        }
    }

    private fun tryClickYouTubeSkipAdNode(svc: AccessibilityService, root: AccessibilityNodeInfo): Boolean {
        val dm = svc.resources.displayMetrics
        val playerZoneMaxBottom = (dm.heightPixels * 0.62f).toInt()
        val inPlayer = isYouTubePlayerActive(svc, root)
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val id = node.viewIdResourceName?.lowercase().orEmpty()
            val isSkipId = id.contains("skip_ad_button") ||
                id.contains("modern_skip_ad_button") ||
                id.contains("ad_skip_button") ||
                id.contains("skip_button")
            val isExplicitSkipAd = text == "skip ad" || text == "skip ads" ||
                desc == "skip ad" || desc == "skip ads" ||
                text.contains("skip ad") || desc.contains("skip ad") ||
                text.contains("विज्ञापन छोड़ें") || desc.contains("विज्ञापन छोड़ें") ||
                text.contains("स्किप") || desc.contains("स्किप")
            val isPlayerSkip = if (inPlayer && (text == "skip" || desc == "skip" || text == "skip >" || desc == "skip >")) {
                val r = Rect()
                node.getBoundsInScreen(r)
                r.bottom in 1..playerZoneMaxBottom && r.left > dm.widthPixels * 0.40f
            } else {
                false
            }
            if ((isSkipId || isExplicitSkipAd || isPlayerSkip) && clickOrTapNode(svc, node)) {
                return true
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return false
    }

    private fun findYouTubeNextVideoNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val id = node.viewIdResourceName?.lowercase().orEmpty()
            if (id.contains("player_control_next_button") ||
                desc == "next video" ||
                desc == "next" ||
                text == "next video"
            ) {
                return node
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    /**
     * Automates toggling Wi-Fi / Mobile Data switch inside Android's Internet Settings Panel,
     * then closes the panel via "Done".
     */
    suspend fun automateInternetToggle(enable: Boolean, wifiOnly: Boolean): Boolean {
        delay(350L)
        var toggled = false
        for (attempt in 0 until 14) {
            val svc = serviceRef ?: return false
            val root = svc.rootInActiveWindow
            if (root == null) {
                delay(200L)
                continue
            }
            val pkg = root.packageName?.toString().orEmpty()
            if (pkg == svc.packageName) {
                delay(200L)
                continue
            }

            if (!toggled) {
                val preferredKeywords = if (wifiOnly) {
                    listOf("wi-fi", "wifi")
                } else {
                    listOf("mobile data", "cellular", "sim", "wi-fi", "wifi", "internet")
                }
                val switchNode = findTargetToggleSwitch(root, preferredKeywords)
                if (switchNode != null) {
                    val isCurrentlyChecked = switchNode.isChecked
                    if (isCurrentlyChecked != enable) {
                        clickOrTapNode(svc, switchNode)
                        delay(240L)
                    }
                    toggled = true
                }
            }

            if (toggled) {
                val doneBtn = findClickableNodeByExactOrContains(root, listOf("done", "close"))
                if (doneBtn != null) {
                    clickOrTapNode(svc, doneBtn)
                }
                return true
            }
            delay(200L)
        }
        return toggled
    }

    /**
     * Wakes/swipes lock face, detects real SystemUI LockPatternView or PIN keypad bounds,
     * replays the user's saved pattern or enters saved PIN digits, and verifies unlock status.
     */
    suspend fun performUnlockGestureOrSwipe(
        savedGestureJson: String,
        savedPin: String = "",
    ): Boolean {
        val svc = serviceRef ?: return false
        val km = svc.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km?.isKeyguardLocked == false) return true

        delay(160L)
        val alreadyOnBouncer = findRealLockPatternBounds(svc) != null || isPinKeypadVisible(svc)

        // Swipe up only if lockscreen bouncer (pattern/PIN) is not already visible
        if (!alreadyOnBouncer) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val dm = svc.resources.displayMetrics
                val path = Path().apply {
                    moveTo(dm.widthPixels * 0.5f, dm.heightPixels * 0.84f)
                    lineTo(dm.widthPixels * 0.5f, dm.heightPixels * 0.24f)
                }
                val stroke = GestureDescription.StrokeDescription(path, 0L, 220L)
                dispatchGestureSuspend(svc, stroke)
            } else {
                performSwipe("up")
            }
            delay(360L)
        }

        if (km?.isKeyguardLocked == false) return true

        // 1. Replay Pattern on real LockPatternView bounds (or adaptive square fallback)
        val points = if (savedGestureJson.isNotBlank()) parseNormalizedGestureJson(savedGestureJson) else emptyList()
        if (points.size >= 2) {
            replayNormalizedGesture(points)
            delay(420L)
            if (km?.isKeyguardLocked == false) return true
        }

        // 2. Try PIN entry if user saved lockscreen PIN
        val cleanPin = savedPin.filter { it.isDigit() }
        if (cleanPin.isNotEmpty()) {
            if (enterLockscreenPin(svc, cleanPin)) {
                delay(420L)
                if (km?.isKeyguardLocked == false) return true
            }
        }

        return km?.isKeyguardLocked != true
    }

    suspend fun replayNormalizedGesture(points: List<Pair<Float, Float>>): Boolean {
        val svc = serviceRef ?: return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || points.size < 2) return false
        val dm = svc.resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()

        // Prefer live SystemUI LockPatternView bounds so dots land dead-center on any screen size
        val liveBounds = findRealLockPatternBounds(svc)
        val boxLeft: Float
        val boxTop: Float
        val boxWidth: Float
        val boxHeight: Float
        if (liveBounds != null) {
            boxLeft = liveBounds.left.toFloat()
            boxTop = liveBounds.top.toFloat()
            boxWidth = liveBounds.width().toFloat()
            boxHeight = liveBounds.height().toFloat()
        } else {
            val side = w * 0.72f
            boxLeft = w * 0.14f
            boxWidth = side
            boxHeight = side
            boxTop = (h * 0.85f - side).coerceAtLeast(h * 0.43f)
        }

        // Convert trainer dot space [0.22, 0.50, 0.78] to Android LockPatternView centers [1/6, 3/6, 5/6]
        fun toPatternCellCoord(rawNorm: Float): Float {
            return (((rawNorm - 0.22f) / 0.56f) * (2f / 3f) + (1f / 6f)).coerceIn(0.06f, 0.94f)
        }

        val simplified = mutableListOf<Pair<Float, Float>>()
        for (i in points.indices) {
            val pt = points[i]
            val prev = simplified.lastOrNull()
            if (prev == null || i == points.lastIndex ||
                abs(pt.first - prev.first) >= 0.05f || abs(pt.second - prev.second) >= 0.05f
            ) {
                simplified.add(pt)
            }
        }
        if (simplified.size < 2) return false

        val path = Path()
        val first = simplified.first()
        path.moveTo(
            boxLeft + toPatternCellCoord(first.first) * boxWidth,
            boxTop + toPatternCellCoord(first.second) * boxHeight,
        )
        for (i in 1 until simplified.size) {
            val pt = simplified[i]
            path.lineTo(
                boxLeft + toPatternCellCoord(pt.first) * boxWidth,
                boxTop + toPatternCellCoord(pt.second) * boxHeight,
            )
        }
        val durationMs = (simplified.size * 65L).coerceIn(480L, 1450L)
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        return dispatchGestureSuspend(svc, stroke)
    }

    private suspend fun dispatchGestureSuspend(
        svc: AccessibilityService,
        stroke: GestureDescription.StrokeDescription,
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        return suspendCancellableCoroutine { cont ->
            val dispatched = svc.dispatchGesture(
                GestureDescription.Builder().addStroke(stroke).build(),
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null,
            )
            if (!dispatched && cont.isActive) {
                cont.resume(false)
            }
        }
    }

    private fun collectSystemUiRoots(svc: AccessibilityService): List<AccessibilityNodeInfo> {
        val roots = ArrayList<AccessibilityNodeInfo>()
        runCatching {
            svc.windows.orEmpty().forEach { win ->
                val r = win.root ?: return@forEach
                val pkg = r.packageName?.toString()?.lowercase().orEmpty()
                if (pkg.contains("systemui") || pkg == "android") {
                    roots.add(r)
                }
            }
        }
        svc.rootInActiveWindow?.let { activeRoot ->
            if (roots.none { it == activeRoot }) roots.add(activeRoot)
        }
        return roots
    }

    private fun findRealLockPatternBounds(svc: AccessibilityService): Rect? {
        for (root in collectSystemUiRoots(svc)) {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            while (queue.isNotEmpty()) {
                val node = queue.removeFirst()
                val id = node.viewIdResourceName?.lowercase().orEmpty()
                val cls = node.className?.toString()?.lowercase().orEmpty()
                val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
                val isPattern = id.contains("lockpattern") ||
                    id.contains("lock_pattern") ||
                    cls.contains("lockpatternview") ||
                    desc.contains("pattern area")
                if (isPattern) {
                    val r = Rect()
                    node.getBoundsInScreen(r)
                    if (r.width() >= 180 && r.height() >= 180) {
                        return r
                    }
                }
                for (i in 0 until node.childCount) {
                    node.getChild(i)?.let { queue.add(it) }
                }
            }
        }
        return null
    }

    private fun isPinKeypadVisible(svc: AccessibilityService): Boolean {
        for (root in collectSystemUiRoots(svc)) {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            while (queue.isNotEmpty()) {
                val node = queue.removeFirst()
                val id = node.viewIdResourceName?.lowercase().orEmpty()
                if (id.endsWith(":id/pinentry") || id.endsWith(":id/key1") || id.endsWith(":id/key0")) {
                    return true
                }
                for (i in 0 until node.childCount) {
                    node.getChild(i)?.let { queue.add(it) }
                }
            }
        }
        return false
    }

    private suspend fun enterLockscreenPin(svc: AccessibilityService, pinDigits: String): Boolean {
        var tappedCount = 0
        for (ch in pinDigits) {
            var tappedThisDigit = false
            for (root in collectSystemUiRoots(svc)) {
                val queue = ArrayDeque<AccessibilityNodeInfo>()
                queue.add(root)
                while (queue.isNotEmpty()) {
                    val node = queue.removeFirst()
                    val id = node.viewIdResourceName?.lowercase().orEmpty()
                    val text = node.text?.toString()?.trim().orEmpty()
                    val desc = node.contentDescription?.toString()?.trim().orEmpty()
                    if (id.endsWith(":id/key$ch") || text == "$ch" || desc == "$ch") {
                        if (clickOrTapNode(svc, node)) {
                            tappedThisDigit = true
                            tappedCount++
                            break
                        }
                    }
                    for (i in 0 until node.childCount) {
                        node.getChild(i)?.let { queue.add(it) }
                    }
                }
                if (tappedThisDigit) break
            }
            delay(130L)
        }
        if (tappedCount == 0) return false
        delay(180L)
        // Tap Enter/OK key if present (some phones require Enter after PIN)
        for (root in collectSystemUiRoots(svc)) {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            while (queue.isNotEmpty()) {
                val node = queue.removeFirst()
                val id = node.viewIdResourceName?.lowercase().orEmpty()
                val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
                if (id.endsWith(":id/key_enter") || desc == "enter" || desc == "ok" || desc == "done") {
                    clickOrTapNode(svc, node)
                    return true
                }
                for (i in 0 until node.childCount) {
                    node.getChild(i)?.let { queue.add(it) }
                }
            }
        }
        return true
    }

    private fun parseNormalizedGestureJson(rawJson: String): List<Pair<Float, Float>> {
        return runCatching {
            val arr = JSONArray(rawJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONArray(i) ?: continue
                    if (item.length() >= 2) {
                        add(item.optDouble(0, 0.5).toFloat() to item.optDouble(1, 0.5).toFloat())
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Multi-step WhatsApp auto-send automation:
     * Handles direct wa.me chats, Share/Forward picker ("Send to..."), and WhatsApp Home contact search fallback
     * so contacts are found by name and messages are sent automatically without user intervention.
     */
    suspend fun automateWhatsAppSend(targetName: String? = null, prefilledMessage: String? = null): Boolean {
        var contactPicked = false
        var searchedInHome = false
        delay(380L)

        for (attempt in 0 until 26) {
            val svc = serviceRef ?: return false
            val root = svc.rootInActiveWindow
            if (root == null) {
                delay(220L)
                continue
            }
            val pkg = root.packageName?.toString().orEmpty()
            if (!pkg.contains("whatsapp", ignoreCase = true)) {
                delay(220L)
                continue
            }

            val dm = svc.resources.displayMetrics
            val screenH = dm.heightPixels
            val screenW = dm.widthPixels

            // Handle any "Continue to chat" / "Continue" prompt from wa.me deep link
            findClickableNodeByExactOrContains(root, listOf("continue to chat", "continue"))
                ?.let {
                    clickOrTapNode(svc, it)
                    delay(350L)
                    continue
                }

            // 1. Check if we are ALREADY inside a WhatsApp Chat screen (bottom message EditText exists)
            val bottomMessageBox = findBottomEditText(root, screenH)
            if (bottomMessageBox != null) {
                val existingText = bottomMessageBox.text?.toString().orEmpty()
                if ((existingText.isBlank() || existingText.equals("message", true) || existingText.equals("type a message", true)) &&
                    !prefilledMessage.isNullOrBlank()
                ) {
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, prefilledMessage)
                    }
                    bottomMessageBox.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                    delay(200L)
                }

                val updatedRoot = svc.rootInActiveWindow ?: root
                val sendBtn = findWhatsAppSendButton(updatedRoot, screenW, screenH)
                if (sendBtn != null && clickOrTapNode(svc, sendBtn)) {
                    delay(180L)
                    MayaRuntime.getVoice(svc).speak("WhatsApp par message bhej diya hai!")
                    return true
                }
                // Gesture fallback at bottom-right Send button next to message bar
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    val boxRect = Rect()
                    bottomMessageBox.getBoundsInScreen(boxRect)
                    val tapX = (screenW * 0.92f).coerceAtLeast(boxRect.right.toFloat() + 16f)
                        .coerceAtMost(screenW * 0.95f)
                    val tapY = boxRect.centerY().toFloat()
                    if (tapCoordinates(svc, tapX, tapY)) {
                        delay(180L)
                        MayaRuntime.getVoice(svc).speak("WhatsApp par message bhej diya hai!")
                        return true
                    }
                }
            }

            // 2. WhatsApp "Send to..." Share Picker or Home Chats Search
            if (!contactPicked && !targetName.isNullOrBlank()) {
                val topSearchBox = findTopEditText(root, screenH)
                if (topSearchBox != null) {
                    val currentSearch = topSearchBox.text?.toString().orEmpty()
                    if (!currentSearch.equals(targetName, ignoreCase = true)) {
                        val args = Bundle().apply {
                            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, targetName)
                        }
                        topSearchBox.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                        delay(380L)
                    }
                    val updatedRoot = svc.rootInActiveWindow ?: root
                    val row = findContactRow(updatedRoot, targetName.lowercase(), screenH)
                    if (row != null && clickOrTapNode(svc, row)) {
                        contactPicked = true
                        delay(350L)
                        // Check if Share picker immediately exposes a Send FAB or transitions into Chat
                        val afterPickRoot = svc.rootInActiveWindow ?: updatedRoot
                        val quickFab = findWhatsAppSendButton(afterPickRoot, screenW, screenH)
                        if (quickFab != null && clickOrTapNode(svc, quickFab)) {
                            delay(180L)
                            MayaRuntime.getVoice(svc).speak("WhatsApp par message bhej diya hai!")
                            return true
                        }
                        continue
                    }
                } else if (!searchedInHome) {
                    val searchIcon = findTopSearchIcon(root, screenH)
                    if (searchIcon != null && clickOrTapNode(svc, searchIcon)) {
                        searchedInHome = true
                        delay(280L)
                        continue
                    }
                }
            }

            // 3. Check for Send / Forward FAB on picker
            if (contactPicked) {
                val fabSend = findWhatsAppSendButton(svc.rootInActiveWindow ?: root, screenW, screenH)
                if (fabSend != null && clickOrTapNode(svc, fabSend)) {
                    delay(180L)
                    MayaRuntime.getVoice(svc).speak("WhatsApp par message bhej diya hai!")
                    return true
                }
            }

            delay(220L)
        }
        return false
    }

    fun tapYouTubeFirstVideoIfVisible(): Boolean {
        val svc = serviceRef ?: return false
        val root = svc.rootInActiveWindow ?: return false
        val pkg = root.packageName?.toString().orEmpty()
        if (!pkg.contains("youtube", ignoreCase = true)) return false
        val candidate = findYouTubePlayableNode(svc, root) ?: return false
        return clickOrTapNode(svc, candidate)
    }

    private fun tapCoordinates(svc: AccessibilityService, x: Float, y: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 70L)
        return svc.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun clickOrTapNode(svc: AccessibilityService, node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            current = current.parent
        }
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (!rect.isEmpty) {
            return tapCoordinates(svc, rect.centerX().toFloat(), rect.centerY().toFloat())
        }
        return false
    }

    private fun findAnySearchNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val needles = listOf("search", "explore", "discover", "find", "खोजें", "what do you want to listen")
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val text = node.text?.toString()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            val id = node.viewIdResourceName?.lowercase().orEmpty()
            if (needles.any { text.contains(it) || desc.contains(it) } || id.contains("search")) {
                return node
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun findClickableNodeByText(root: AccessibilityNodeInfo, query: String): AccessibilityNodeInfo? {
        val candidates = buildList {
            add(query)
            when (query) {
                "bhejo", "bhej", "send karo" -> add("send")
                "chalao", "bajao", "play karo" -> add("play")
                "dhundho", "khojo" -> add("search")
                "pasand", "like karo" -> add("like")
                "band", "band karo" -> { add("close"); add("cancel"); add("dismiss") }
                "agla", "aage" -> add("next")
                "rakh", "bachao" -> add("save")
                "theek" -> add("ok")
            }
        }
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var nonClickableFallback: AccessibilityNodeInfo? = null
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val text = node.text?.toString()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                node.hintText?.toString()?.lowercase().orEmpty()
            } else {
                ""
            }
            if (candidates.any { c -> text.contains(c) || desc.contains(c) || hint.contains(c) }) {
                if (node.isClickable || node.parent?.isClickable == true) {
                    return node
                }
                if (nonClickableFallback == null) {
                    nonClickableFallback = node
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return nonClickableFallback
    }

    private fun findClickableNodeByExactOrContains(
        root: AccessibilityNodeInfo,
        needles: List<String>,
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val text = node.text?.toString()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            if (needles.any { text.contains(it) || desc.contains(it) }) {
                return node
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun findBottomEditText(root: AccessibilityNodeInfo, screenH: Int): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.isEditable) {
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.top > screenH * 0.45f) return node
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun findTopEditText(root: AccessibilityNodeInfo, screenH: Int): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.isEditable) {
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.top < screenH * 0.28f) return node
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun findTopSearchIcon(root: AccessibilityNodeInfo, screenH: Int): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            val id = node.viewIdResourceName?.lowercase().orEmpty()
            val r = Rect()
            node.getBoundsInScreen(r)
            if (r.top < screenH * 0.25f && (desc.contains("search") || id.contains("search"))) {
                return node
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun findContactRow(root: AccessibilityNodeInfo, query: String, screenH: Int): AccessibilityNodeInfo? {
        val tokens = query.split(Regex("\\s+")).filter { it.length >= 2 }
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var partialCandidate: AccessibilityNodeInfo? = null
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.isEditable) continue
            val r = Rect()
            node.getBoundsInScreen(r)
            if (r.top > screenH * 0.16f && r.bottom < screenH * 0.88f) {
                val text = node.text?.toString()?.lowercase().orEmpty()
                val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
                val combined = "$text $desc".trim()
                if (combined.contains(query)) {
                    return node
                }
                if (partialCandidate == null && tokens.isNotEmpty() && tokens.all { combined.contains(it) }) {
                    partialCandidate = node
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return partialCandidate
    }

    private fun findWhatsAppSendButton(root: AccessibilityNodeInfo, screenW: Int, screenH: Int): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var positionalCandidate: AccessibilityNodeInfo? = null
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            val id = node.viewIdResourceName?.lowercase().orEmpty()
            val isExplicitSend = desc == "send" ||
                desc == "भेजें" ||
                id.endsWith(":id/send") ||
                id.endsWith(":id/send_button")
            if (isExplicitSend) {
                return node
            }
            val r = Rect()
            node.getBoundsInScreen(r)
            if (node.isClickable && r.left > screenW * 0.78f && r.top > screenH * 0.50f &&
                !desc.contains("voice") && !desc.contains("mic") && !desc.contains("record")
            ) {
                positionalCandidate = node
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return positionalCandidate
    }

    private fun findScrollableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.isScrollable) return node
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun findEditableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.isEditable) return node
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun collectSubtreeText(node: AccessibilityNodeInfo, maxDepth: Int = 6): String {
        val sb = StringBuilder()
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(node to 0)
        while (queue.isNotEmpty()) {
            val (cur, depth) = queue.removeFirst()
            cur.text?.let { sb.append(it).append(' ') }
            cur.contentDescription?.let { sb.append(it).append(' ') }
            if (depth < maxDepth) {
                for (i in 0 until cur.childCount) {
                    cur.getChild(i)?.let { queue.add(it to depth + 1) }
                }
            }
        }
        return sb.toString().lowercase()
    }

    private fun isYouTubePlayerActive(svc: AccessibilityService, root: AccessibilityNodeInfo): Boolean {
        val dm = svc.resources.displayMetrics
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val id = node.viewIdResourceName?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            val r = Rect()
            node.getBoundsInScreen(r)
            if (id.contains("watch_player") ||
                id.contains("player_fragment") ||
                (r.top < dm.heightPixels * 0.45f && (desc.contains("pause video") || desc.contains("enter fullscreen") || desc.contains("minimize player")))
            ) {
                return true
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return false
    }

    private fun findTargetToggleSwitch(root: AccessibilityNodeInfo, keywords: List<String>): AccessibilityNodeInfo? {
        val switches = mutableListOf<AccessibilityNodeInfo>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val cls = node.className?.toString()?.lowercase().orEmpty()
            if (node.isCheckable || cls.endsWith("switch") || cls.endsWith("togglebutton")) {
                switches.add(node)
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        if (switches.isEmpty()) return null
        for (kw in keywords) {
            val match = switches.firstOrNull { sw ->
                val own = "${sw.text?.toString().orEmpty()} ${sw.contentDescription?.toString().orEmpty()}".lowercase()
                val parentText = sw.parent?.let { collectSubtreeText(it, 2) }.orEmpty()
                own.contains(kw) || parentText.contains(kw)
            }
            if (match != null) return match
        }
        return switches.firstOrNull()
    }

    private fun findYouTubePlayableNode(svc: AccessibilityService, root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val dm = svc.resources.displayMetrics
        val minTop = (dm.heightPixels * 0.16f).toInt()
        val maxBottom = (dm.heightPixels * 0.85f).toInt()
        val minWidth = (dm.widthPixels * 0.35f).toInt()

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)

        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val isNotRightEdgeMenu = rect.left < dm.widthPixels * 0.80f
            if (isNotRightEdgeMenu && rect.top > minTop && rect.bottom < maxBottom && rect.width() >= minWidth && rect.height() >= 110) {
                val own = "${node.text?.toString().orEmpty()} ${node.contentDescription?.toString().orEmpty()}".lowercase()
                val sub = if (node.isClickable) collectSubtreeText(node) else own
                val combined = if (sub.isNotBlank()) sub else own
                val isAdOrNonVideo = combined.contains("sponsored") ||
                    combined.contains("visit advertiser") ||
                    combined.contains("ad ·") ||
                    combined.contains("shorts") ||
                    combined.contains("more options") ||
                    combined.contains("action menu") ||
                    combined.contains("subscribe")
                if (!isAdOrNonVideo) {
                    val looksLikeVideo = DURATION_REGEX.containsMatchIn(combined) ||
                        combined.contains("minute") ||
                        combined.contains("second") ||
                        combined.contains("views") ||
                        combined.contains("lakh") ||
                        combined.contains("crore") ||
                        combined.contains("ago") ||
                        combined.contains("play video")
                    if (looksLikeVideo) {
                        return node
                    }
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun findTopLargeCardRect(svc: AccessibilityService, root: AccessibilityNodeInfo): Rect? {
        val dm = svc.resources.displayMetrics
        val minTop = (dm.heightPixels * 0.21f).toInt()
        val maxTop = (dm.heightPixels * 0.58f).toInt()
        val minWidth = (dm.widthPixels * 0.42f).toInt()

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val r = Rect()
            node.getBoundsInScreen(r)
            if (r.top in minTop..maxTop && r.width() >= minWidth && r.height() in 150..(dm.heightPixels / 2)) {
                val text = collectSubtreeText(node, 3)
                if (!text.contains("sponsored") && !text.contains("visit advertiser") && !text.contains("shorts")) {
                    return r
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private var lastCallAutoAnswerMs = 0L
    private var lastCallWindowCheckMs = 0L

    /**
     * Automatically answers incoming WhatsApp voice/video calls and normal phone calls
     * using Accessibility notification actions or incoming-call UI controls.
     */
    internal fun onNotificationForAutoAnswer(svc: MayaAccessibilityService, event: AccessibilityEvent) {
        if (!MayaControlRuntimeState.autoAnswerCalls.value) return
        val pkg = event.packageName?.toString()?.lowercase().orEmpty()
        val isCallSource = pkg.contains("whatsapp") ||
            pkg.contains("dialer") ||
            pkg.contains("incallui") ||
            pkg.contains("telecom") ||
            pkg.contains("phone")
        if (!isCallSource) return

        val now = System.currentTimeMillis()
        if (now - lastCallAutoAnswerMs < 4_000L) return

        val notif = event.parcelableData as? Notification ?: return
        val extras = notif.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.lowercase().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.lowercase().orEmpty()
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.lowercase().orEmpty()
        val eventText = event.text?.joinToString(" ")?.lowercase().orEmpty()
        val combined = "$title $text $bigText $eventText"

        val isIncomingCall = notif.category == Notification.CATEGORY_CALL ||
            combined.contains("incoming") ||
            combined.contains("voice call") ||
            combined.contains("video call") ||
            combined.contains("is calling") ||
            combined.contains("ringing")

        if (!isIncomingCall) return

        val actions = notif.actions.orEmpty()
        val answerAction = actions.firstOrNull { act ->
            val label = act.title?.toString()?.lowercase().orEmpty()
            label.contains("answer") ||
                label.contains("accept") ||
                label.contains("receive") ||
                label.contains("pick up") ||
                label.contains("उत्तर") ||
                label.contains("उठाएं")
        }

        if (answerAction?.actionIntent != null) {
            runCatching {
                answerAction.actionIntent.send()
                lastCallAutoAnswerMs = now
                val kind = if (pkg.contains("whatsapp")) "WhatsApp call" else "Phone call"
                MayaControlRuntimeState.recordEvent("Busy Mode: $kind auto-answered!")
                MayaRuntime.getVoice(svc).speak("Busy mode ON hai, maine $kind receive kar li hai!")
            }.onFailure { e ->
                Log.w(TAG, "Failed firing incoming call notification Answer action", e)
            }
        }
    }

    internal fun onWindowCheckForIncomingCall(svc: MayaAccessibilityService, pkg: String) {
        if (!MayaControlRuntimeState.autoAnswerCalls.value) return
        val lowerPkg = pkg.lowercase()
        val isCallScreenPkg = lowerPkg.contains("whatsapp") ||
            lowerPkg.contains("dialer") ||
            lowerPkg.contains("incallui") ||
            lowerPkg.contains("telecom") ||
            lowerPkg.contains("systemui")
        if (!isCallScreenPkg) return

        val now = System.currentTimeMillis()
        if (now - lastCallAutoAnswerMs < 4_000L || now - lastCallWindowCheckMs < 550L) return
        lastCallWindowCheckMs = now

        if (tryAnswerIncomingCallUi(svc, lowerPkg)) {
            lastCallAutoAnswerMs = now
            val kind = if (lowerPkg.contains("whatsapp")) "WhatsApp call" else "Call"
            MayaControlRuntimeState.recordEvent("Busy Mode: $kind auto-answered")
        }
    }

    fun answerIncomingWhatsAppOrDialerCall(): Boolean {
        val svc = serviceRef ?: return false
        val root = svc.rootInActiveWindow ?: return false
        val pkg = root.packageName?.toString()?.lowercase().orEmpty()
        return tryAnswerIncomingCallUi(svc, pkg, requireCallPkgCheck = false)
    }

    private fun tryAnswerIncomingCallUi(
        svc: AccessibilityService,
        pkg: String,
        requireCallPkgCheck: Boolean = true,
    ): Boolean {
        val root = svc.rootInActiveWindow ?: return false
        val summary = collectSubtreeText(root, maxDepth = 5)

        val looksLikeIncomingCall = summary.contains("incoming") ||
            summary.contains("voice call") ||
            summary.contains("video call") ||
            summary.contains("slide up") ||
            summary.contains("swipe up") ||
            summary.contains("is calling") ||
            ((summary.contains("answer") || summary.contains("accept")) &&
                (summary.contains("decline") || summary.contains("reject")))

        if (requireCallPkgCheck && !looksLikeIncomingCall) return false
        if (!looksLikeIncomingCall && !pkg.contains("whatsapp") && !pkg.contains("dialer") && !pkg.contains("incallui")) {
            return false
        }

        // 1. Direct clickable/accessibility Answer / Accept button (works for heads-up notifications & call screens)
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val id = node.viewIdResourceName?.lowercase().orEmpty()

            val isAnswerNode = text == "answer" || text == "accept" ||
                desc == "answer" || desc == "accept" ||
                desc.contains("answer call") || desc.contains("accept call") ||
                desc.contains("answer voice") || desc.contains("answer video") ||
                id.contains("accept_button") || id.contains("answer_call") ||
                id.endsWith(":id/accept") || id.endsWith(":id/answer")

            if (isAnswerNode && !desc.contains("decline") && !desc.contains("reject")) {
                if (clickOrTapNode(svc, node)) {
                    return true
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }

        // 2. WhatsApp full-screen incoming call often uses an upward swipe on the green call pill
        if (pkg.contains("whatsapp") && looksLikeIncomingCall && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val dm = svc.resources.displayMetrics
            val path = Path().apply {
                moveTo(dm.widthPixels * 0.50f, dm.heightPixels * 0.83f)
                lineTo(dm.widthPixels * 0.50f, dm.heightPixels * 0.34f)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 380L)
            return svc.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        }
        return false
    }
}

class MayaAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        MayaAccessibilityBridge.attach(this)
        Log.i(TAG, "Maya Accessibility Service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        if (event.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            MayaAccessibilityBridge.onNotificationForAutoAnswer(this, event)
        }
        if (!pkg.isNullOrBlank()) {
            val isWindowSwitch = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            MayaAccessibilityBridge.onPackageChanged(pkg, isWindowSwitch)
            MayaAccessibilityBridge.onWindowContentCheckForYouTubeAds(this, pkg)
            MayaAccessibilityBridge.onWindowCheckForIncomingCall(this, pkg)
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "Maya Accessibility Service interrupted")
    }

    override fun onDestroy() {
        super.onDestroy()
        MayaAccessibilityBridge.detach()
    }
}
