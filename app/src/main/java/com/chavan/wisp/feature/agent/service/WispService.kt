package com.chavan.wisp.feature.agent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.text.InputType
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.chavan.wisp.feature.agent.data.SettingsStore
import com.chavan.wisp.feature.agent.data.TaskLog
import com.chavan.wisp.feature.agent.domain.matchesApproval
import com.chavan.wisp.feature.agent.domain.sameContent
import com.chavan.wisp.feature.agent.domain.sameNavigationPage
import com.chavan.wisp.feature.agent.domain.quietDeadline
import com.chavan.wisp.feature.agent.domain.matchesTarget
import com.chavan.wisp.feature.agent.domain.Action
import com.chavan.wisp.feature.agent.domain.Direction
import com.chavan.wisp.feature.agent.domain.ElementKind
import com.chavan.wisp.feature.agent.domain.Screen
import com.chavan.wisp.feature.agent.domain.FrameSample
import com.chavan.wisp.feature.agent.domain.fieldMatches
import com.chavan.wisp.feature.agent.domain.SaveStatus
import com.chavan.wisp.feature.agent.domain.saveStatus
import com.chavan.wisp.feature.agent.domain.UNKNOWN_APP
import com.chavan.wisp.feature.agent.domain.ScreenElement
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

class WispService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var overlay: Overlay? = null
    private var runner: AgentRunner? = null

    var revision = 0L
        private set
    private var readWindow: Int? = null

    /** Ignore Wisp's overlay, but never dispatch to a different application window. */
    fun sameWindow(): Boolean {
        val active = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive }
        val root = active?.root ?: rootInActiveWindow ?: return false
        return root.windowId == readWindow && root.packageName?.toString() == currentApp && currentApp != OWN_APP
    }

    fun stillCurrent(screen: Screen, atRead: Long, textOnly: Boolean = false, navigation: Boolean = false): Boolean {
        if (revision == atRead) return true
        val fresh = readOnce()
        if (fresh == screen || textOnly && fresh.sameContent(screen)) return true
        if (navigation && fresh.sameNavigationPage(screen)) return true
        Log.i("WispAgent", "changed tree elements=${screen.elements.size}->${fresh.elements.size} " +
            "labelsEqual=${screen.elements.map { it.label }.toSet() == fresh.elements.map { it.label }.toSet()}")
        return false
    }

    @Volatile private var quietUntil = 0L
    private var nodes: Map<Int, AccessibilityNodeInfo> = emptyMap()

    override fun onServiceConnected() {
        val agent = AgentRunner(this, SettingsStore(this), TaskLog(this), scope)
        runner = agent
        overlay = Overlay(this, agent).also { it.show() }
        connected.value = agent
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName == packageName) return
        revision++
        quietUntil = quietDeadline(
            quietUntil, SystemClock.uptimeMillis(),
            windowChanged = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            scrolling = event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED,
        )
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        connected.value = null
        runner?.stop()
        overlay?.hide()
        scope.cancel()
        super.onDestroy()
    }

    // Between batch actions keep the original node ids and screenshot scale.
    suspend fun settleBatch() {
        val start = SystemClock.uptimeMillis()
        delay(80)
        while (true) {
            val remaining = minOf(quietUntil, start + 600) - SystemClock.uptimeMillis()
            if (remaining <= 0) return
            delay(remaining)
        }
    }

    /** Screens that are never the task: home screen(s), the notification shade, Wisp's own app. */
    fun detourApps(): Set<String> = homeApps + setOf("com.android.systemui", OWN_APP)

    private val homeApps: Set<String> by lazy {
        packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }.toSet()
    }

    /** Brings [pkg]'s existing task to the front as it was left, without restarting it. */
    fun bringBack(pkg: String): Boolean {
        val intent = packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    // Some apps (Flutter, custom views) accept the accessibility click but ignore it; a real touch works there.
    private var touchNext: Pair<Int, Int>? = null
    fun preferTouchAt(x: Int, y: Int) { touchNext = x to y }

    /** Apps where a tap through accessibility did nothing (web games, some Flutter): every tap there is a real touch. */
    val touchApps = mutableSetOf<String>()
    fun resetTouchMode() {
        touchNext = null
        touchApps.clear()
    }

    private var currentApp = ""

    /** Picture pixels per screen pixel for the last screenshot; 1 when none was taken this step. */
    private var shotScale = 1f

    /** Screen point for a point of the last screenshot. */
    fun toScreen(x: Int, y: Int): Pair<Int, Int> = (x / shotScale).roundToInt() to (y / shotScale).roundToInt()

    class Shot(val jpegBase64: String, val width: Int, val height: Int, val scale: Float, val sample: FrameSample)

    /** A screenshot without Wisp's own bubble and cursor, scaled down to [SHOT_WIDTH]; null below Android 11 or on failure. */
    suspend fun screenshot(): Shot? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        overlay?.hideForShot(true)
        try {
            delay(60) // let the hidden overlay leave the frame
            val result = suspendCancellableCoroutine<ScreenshotResult?> { cont ->
                takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                    override fun onSuccess(r: ScreenshotResult) { if (cont.isActive) cont.resume(r) else r.hardwareBuffer.close() }
                    override fun onFailure(code: Int) {
                        Log.w(TAG, "screenshot failed: $code")
                        if (cont.isActive) cont.resume(null)
                    }
                })
            } ?: return null
            return withContext(Dispatchers.Default) {
                val buffer = result.hardwareBuffer
                val hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                val full = hardware?.copy(Bitmap.Config.ARGB_8888, false)
                hardware?.recycle()
                buffer.close()
                if (full == null) return@withContext null
                val scale = SHOT_WIDTH.toFloat() / full.width
                val small = Bitmap.createScaledBitmap(full, SHOT_WIDTH, (full.height * scale).roundToInt(), true)
                if (small !== full) full.recycle()
                val preview = Bitmap.createScaledBitmap(small, 108, (small.height / 5).coerceAtLeast(1), true)
                val pixels = IntArray(preview.width * preview.height)
                preview.getPixels(pixels, 0, preview.width, 0, 0, preview.width, preview.height)
                val sample = FrameSample(preview.width, preview.height, pixels)
                preview.recycle()
                val bytes = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 70, it) }.toByteArray()
                shotScale = scale
                Shot(Base64.encodeToString(bytes, Base64.NO_WRAP), small.width, small.height, scale, sample).also { small.recycle() }
            }
        } finally {
            overlay?.hideForShot(false)
        }
    }

    /** Return the same snapshot that passed settling, including its matching node map. */
    suspend fun readScreen(previous: Screen?, changeMs: Long, visualMove: Boolean = false): Screen {
        shotScale = 1f
        val start = SystemClock.uptimeMillis()
        val timeout = when {
            visualMove -> 500L
            previous == null || changeMs == 0L -> 2_500L
            else -> changeMs + 1_500
        }
        if (visualMove) delay(220) else if (changeMs > 0) delay(80)
        while (true) {
            val now = SystemClock.uptimeMillis()
            val remaining = minOf(quietUntil, start + timeout) - now
            if (remaining > 0) {
                delay(remaining)
                continue
            }
            val screen = readOnce()
            if (visualMove && previous?.app == screen.app) return screen
            if (screen.app != OWN_APP && screen.elements.isEmpty()) {
                // A window can appear before its content. Don't count a temporary blank as a change.
                val deadline = SystemClock.uptimeMillis() + 1_500
                var retry: Screen
                do {
                    delay(100)
                    retry = readOnce()
                } while (retry.app != OWN_APP && retry.elements.isEmpty() && SystemClock.uptimeMillis() < deadline)
                return retry
            }
            if (screen != previous || now - start >= changeMs) return screen
            delay(100)
        }
    }

    private fun element(node: AccessibilityNodeInfo, id: Int, rect: Rect): ScreenElement? {
        if (!node.isVisibleToUser) return null
        val label = ownLabel(node)
        val kind = when {
            node.isEditable -> ElementKind.EDIT
            node.isCheckable -> ElementKind.CHECK
            node.isClickable || node.isLongClickable -> ElementKind.BUTTON
            node.isScrollable -> ElementKind.SCROLL
            label.isNotBlank() -> ElementKind.TEXT
            else -> return null
        }
        node.getBoundsInScreen(rect)
        return ScreenElement(id, kind, label.ifBlank { childText(node) }, rect.centerX(), rect.centerY(),
            checked = if (node.isCheckable) node.isChecked else null, focused = node.isFocused)
    }

    /** Observe a batch without rebinding its ids to unrelated nodes after a layout change. */
    fun batchSnapshot(): Screen {
        val original = nodes
        val window = readWindow
        val app = currentApp
        return try { readOnce() } finally {
            nodes = original
            readWindow = window
            currentApp = app
        }
    }

    private fun readOnce(): Screen {
        // Wisp never reads or taps its own app; say so instead of showing the model an empty screen.
        if (rootInActiveWindow?.packageName == packageName && windows.none { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive && it.root?.packageName != packageName }) {
            nodes = emptyMap()
            readWindow = null
            currentApp = OWN_APP
            return Screen(OWN_APP, emptyList())
        }
        val roots = windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .mapNotNull { it.root }
            .filter { it.packageName != packageName }
            .ifEmpty { listOfNotNull(rootInActiveWindow?.takeIf { it.packageName != packageName }) }
        val elements = mutableListOf<ScreenElement>()
        val found = mutableMapOf<Int, AccessibilityNodeInfo>()
        val rect = Rect()
        fun visit(node: AccessibilityNodeInfo) {
            if (!node.isVisibleToUser) return
            element(node, elements.size + 1, rect)?.let {
                elements += it
                found[it.id] = node
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(::visit)
        }
        roots.forEach(::visit)
        nodes = found
        readWindow = roots.firstOrNull()?.windowId
        currentApp = roots.firstOrNull()?.packageName?.toString().orEmpty()
        return Screen(roots.firstOrNull()?.packageName?.toString() ?: UNKNOWN_APP, elements)
    }

    suspend fun perform(action: Action): String? = when (action) {
        // tap() and type() return null on success, so check for a missing node first instead of using ?: on their result.
        is Action.Tap -> node(action.id).let { if (it == null) "no element ${action.id}" else tap(it, long = false) }
        is Action.LongPress -> node(action.id).let { if (it == null) "no element ${action.id}" else tap(it, long = true) }
        is Action.TapAt -> toScreen(action.x, action.y).let { (x, y) -> if (gesture(x.toFloat(), y.toFloat(), x.toFloat(), y.toFloat(), 60)) null else "tap failed" }
        is Action.Type -> node(action.id).let { if (it == null) "no element ${action.id}" else type(it, action.text, action.submit) }
        is Action.Scroll -> scroll(action.id?.let(::node), action.direction)
        is Action.OpenApp -> openApp(action.name)
        is Action.Back -> if (performGlobalAction(GLOBAL_ACTION_BACK)) null else "back failed"
        is Action.Home -> if (performGlobalAction(GLOBAL_ACTION_HOME)) null else "home failed"
        is Action.Wait, is Action.Look -> null
        is Action.Drag -> drag(action.points.map { (x, y) -> toScreen(x, y) })
        is Action.Done, is Action.Ask -> null
    }

    private fun node(id: Int) = nodes[id]

    /** Reacquire invalidated node handles only after focus returns to the original window. */
    suspend fun restoreApprovedTarget(snapshot: Screen, target: ScreenElement?): Boolean {
        val window = readWindow ?: return false
        val deadline = SystemClock.uptimeMillis() + 650
        do {
            if (sameWindow()) {
                val fresh = readOnce()
                if (readWindow != window || fresh.app != snapshot.app) return false
                if (snapshot.matchesApproval(fresh, target)) return true
            }
            delay(60)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }

    fun targetStillMatches(expected: ScreenElement): Boolean {
        val node = nodes[expected.id] ?: return false
        if (!node.refresh()) return false
        return expected.matchesTarget(element(node, expected.id, Rect()) ?: return false)
    }

    private suspend fun tap(node: AccessibilityNodeInfo, long: Boolean): String? {
        val r = Rect().also(node::getBoundsInScreen)
        if (touchNext == r.centerX() to r.centerY() || currentApp in touchApps) {
            touchNext = null
            return if (gesture(r.exactCenterX(), r.exactCenterY(), r.exactCenterX(), r.exactCenterY(), if (long) 650 else 60)) null else "tap failed"
        }
        val action = if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
        var target: AccessibilityNodeInfo? = node
        while (target != null) {
            val can = if (long) target.isLongClickable else target.isClickable
            if (can && target.performAction(action)) return null
            target = target.parent
        }
        return if (gesture(r.exactCenterX(), r.exactCenterY(), r.exactCenterX(), r.exactCenterY(), if (long) 650 else 60)) null else "tap failed"
    }

    // Task-local handles survive renumbering when the keyboard or a validation label appears.
    private val written = mutableMapOf<AccessibilityNodeInfo, String>()
    fun clearFields() = written.clear()
    fun hasFields() = written.isNotEmpty()

    private fun readable(field: AccessibilityNodeInfo) =
        field.refresh() && field.isEditable && field.isEnabled && !field.isPassword &&
            field.windowId == readWindow && field.packageName?.toString() == currentApp

    private fun matches(field: AccessibilityNodeInfo, text: String): Boolean {
        val value = if (field.isShowingHintText) "" else field.text?.toString().orEmpty()
        return fieldMatches(text, value, (field.inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_PHONE)
    }

    fun fieldsVerified(): Boolean = written.isNotEmpty() && written.all { (field, text) ->
        readable(field) && matches(field, text)
    }

    suspend fun observeSave(before: Screen): SaveStatus {
        repeat(12) {
            delay(180)
            val status = saveStatus(before, batchSnapshot())
            if (status != SaveStatus.UNKNOWN) return status
        }
        return SaveStatus.UNKNOWN
    }

    private suspend fun type(field: AccessibilityNodeInfo, text: String, submit: Boolean): String? {
        if (!readable(field) || !field.isVisibleToUser) return "Choose a visible, editable non-password field."
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        val original = field.text?.toString()
        if (!submit) written[field] = text
        val changed = "Field changed or lost focus. Read the form again before typing."
        var verified = false
        for (attempt in 0..1) {
            if (runner?.paused?.value == true || !sameWindow() || !readable(field) || !field.isVisibleToUser) return changed
            if (attempt == 1) {
                // Some custom controls accept SET_TEXT but only bind input after a real touch.
                if (!matches(field, text) && field.text?.toString() != original && !field.isShowingHintText && !field.text.isNullOrEmpty()) return changed
                val r = Rect().also(field::getBoundsInScreen)
                if (r.isEmpty || !gesture(r.exactCenterX(), r.exactCenterY(), r.exactCenterX(), r.exactCenterY(), 60)) return changed
                delay(180)
            } else if (!field.isFocused) {
                field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                delay(100)
            }
            if (runner?.paused?.value == true || !sameWindow() || !readable(field) || !field.isVisibleToUser) return changed
            if (!matches(field, text)) field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            var consecutive = 0
            for (poll in 1..6) {
                delay(85)
                if (runner?.paused?.value == true || !readable(field)) return changed
                consecutive = if (matches(field, text)) consecutive + 1 else 0
                if (consecutive >= 2) { verified = true; break }
            }
            Log.i("WispAgent", "field attempt=${attempt + 1} verified=$verified")
            if (verified) break
        }
        if (!verified) return "Text did not stick. Recheck the field and its format. Do not save."
        if (!submit) return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "Typed, but enter is unsupported."
        if (!sameWindow() || !field.isFocused || !readable(field) || !matches(field, text)) return changed
        return if (field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) null else "Typed, but enter failed."
    }

    private suspend fun scroll(node: AccessibilityNodeInfo?, direction: Direction): String? {
        val forward = direction == Direction.DOWN || direction == Direction.RIGHT
        var target = node
        while (target != null) {
            if (target.isScrollable && target.performAction(
                    if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
                )
            ) return null
            target = target.parent
        }
        // The finger moves against the scroll direction.
        val m = resources.displayMetrics
        val (w, h) = m.widthPixels.toFloat() to m.heightPixels.toFloat()
        val ok = when (direction) {
            Direction.DOWN -> gesture(w / 2, h * 0.7f, w / 2, h * 0.3f, 300)
            Direction.UP -> gesture(w / 2, h * 0.3f, w / 2, h * 0.7f, 300)
            Direction.RIGHT -> gesture(w * 0.8f, h / 2, w * 0.2f, h / 2, 300)
            Direction.LEFT -> gesture(w * 0.2f, h / 2, w * 0.8f, h / 2, 300)
        }
        return if (ok) null else "scroll failed"
    }

    private fun openApp(name: String): String? {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
        val labelled = apps.map { it to it.loadLabel(packageManager).toString() }
        val match = labelled.firstOrNull { it.second.equals(name, ignoreCase = true) }
            ?: labelled.firstOrNull { it.second.contains(name, ignoreCase = true) }
            ?: return "no app named '$name'. Installed: ${labelled.map { it.second }.sorted().take(60).joinToString()}"
        val info = match.first.activityInfo
        startActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(info.packageName, info.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
        )
        return null
    }

    private suspend fun drag(points: List<Pair<Int, Int>>): String? {
        val path = Path().apply {
            moveTo(points[0].first.toFloat(), points[0].second.toFloat())
            points.drop(1).forEach { (x, y) -> lineTo(x.toFloat(), y.toFloat()) }
        }
        // Slow enough for apps to register the movement; long strokes get more time, capped well under the system limit.
        val duration = (250L + 40L * points.size).coerceAtMost(3_000L)
        return if (gesture(path, duration)) null else "drag failed"
    }

    private suspend fun gesture(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean =
        gesture(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, durationMs)

    private suspend fun gesture(path: Path, durationMs: Long): Boolean {
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
        return suspendCancellableCoroutine { cont ->
            val sent = dispatchGesture(
                GestureDescription.Builder().addStroke(stroke).build(),
                object : GestureResultCallback() {
                    override fun onCompleted(g: GestureDescription?) { if (cont.isActive) cont.resume(true) }
                    override fun onCancelled(g: GestureDescription?) { if (cont.isActive) cont.resume(false) }
                },
                null,
            )
            if (!sent && cont.isActive) cont.resume(false)
        }
    }

    private fun ownLabel(node: AccessibilityNodeInfo): String =
        (node.text ?: node.contentDescription ?: node.hintText ?: "").toString().trim()

    private fun childText(node: AccessibilityNodeInfo, depth: Int = 0): String {
        if (depth > 3) return ""
        val parts = mutableListOf<String>()
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val text = ownLabel(child).ifBlank { childText(child, depth + 1) }
            if (text.isNotBlank()) parts += text
            if (parts.size == 2) break
        }
        return parts.joinToString(" · ")
    }

    companion object {
        private const val TAG = "WispAgent"
        private const val SHOT_WIDTH = 540
        const val OWN_APP = "Wisp's own app (you can't use it: open the app you need, or go home)"
        /** The live runner while the service is on, so the app's own screens can start and watch tasks. */
        val connected = MutableStateFlow<AgentRunner?>(null)
    }
}
