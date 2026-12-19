package com.chavan.wisp.feature.agent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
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
import com.chavan.wisp.feature.agent.domain.Action
import com.chavan.wisp.feature.agent.domain.Direction
import com.chavan.wisp.feature.agent.domain.ElementKind
import com.chavan.wisp.feature.agent.domain.Screen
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

    @Volatile private var lastEventAt = 0L
    private var nodes: Map<Int, AccessibilityNodeInfo> = emptyMap()

    override fun onServiceConnected() {
        val agent = AgentRunner(this, SettingsStore(this), TaskLog(this), scope)
        runner = agent
        overlay = Overlay(this, agent).also { it.show() }
        connected.value = agent
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.packageName != packageName) lastEventAt = SystemClock.uptimeMillis()
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        connected.value = null
        runner?.stop()
        overlay?.hide()
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Waits for the screen to go quiet. With [previous], also waits (up to [changeMs]) for it to differ from that screen:
     * events from the old page can go quiet before the next page arrives, and a stale read makes the model repeat its tap.
     */
    /** Returns false when [previous] was given and the screen never changed from it. */
    suspend fun settle(previous: Screen? = null, quietMs: Long = 300, changeMs: Long = 1_000, maxMs: Long = changeMs + 1_500): Boolean {
        val start = SystemClock.uptimeMillis()
        delay(80) // let the action's first events arrive
        while (true) {
            val now = SystemClock.uptimeMillis()
            if (now - start >= maxMs) return previous == null || readOnce().elements != previous.elements
            if (now - lastEventAt >= quietMs) {
                if (previous == null) return true
                if (readOnce().elements != previous.elements) return true
                if (now - start >= changeMs) return false
                delay(100)
            } else delay(50)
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
    private var currentApp = ""

    /** Picture pixels per screen pixel for the last screenshot; 1 when none was taken this step. */
    private var shotScale = 1f

    /** Screen point for a point of the last screenshot. */
    fun toScreen(x: Int, y: Int): Pair<Int, Int> = (x / shotScale).roundToInt() to (y / shotScale).roundToInt()

    class Shot(val jpegBase64: String, val width: Int, val height: Int, val scale: Float)

    /** A screenshot without Wisp's own bubble and cursor, scaled down to [SHOT_WIDTH]; null below Android 11 or on failure. */
    suspend fun screenshot(): Shot? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        overlay?.hideForShot(true)
        try {
            delay(60) // let the hidden overlay leave the frame
            val result = suspendCancellableCoroutine<ScreenshotResult?> { cont ->
                takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                    override fun onSuccess(r: ScreenshotResult) { if (cont.isActive) cont.resume(r) }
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
                full.recycle()
                val bytes = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 70, it) }.toByteArray()
                shotScale = scale
                Shot(Base64.encodeToString(bytes, Base64.NO_WRAP), small.width, small.height, scale).also { small.recycle() }
            }
        } finally {
            overlay?.hideForShot(false)
        }
    }

    /** A new screen can report its window before its content; poll briefly instead of handing the model a blank screen. */
    suspend fun readScreen(maxWaitMs: Long = 1_500): Screen {
        shotScale = 1f
        val start = SystemClock.uptimeMillis()
        while (true) {
            val screen = readOnce()
            if (screen.app == OWN_APP || screen.elements.isNotEmpty() || SystemClock.uptimeMillis() - start >= maxWaitMs) return screen
            delay(100)
        }
    }

    private fun readOnce(): Screen {
        // Wisp never reads or taps its own app; say so instead of showing the model an empty screen.
        if (rootInActiveWindow?.packageName == packageName && windows.none { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive && it.root?.packageName != packageName }) {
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
            val kind = when {
                node.isEditable -> ElementKind.EDIT
                node.isCheckable -> ElementKind.CHECK
                node.isClickable || node.isLongClickable -> ElementKind.BUTTON
                node.isScrollable -> ElementKind.SCROLL
                ownLabel(node).isNotBlank() -> ElementKind.TEXT
                else -> null
            }
            if (kind != null) {
                node.getBoundsInScreen(rect)
                val id = elements.size + 1
                val label = ownLabel(node).ifBlank { if (kind == ElementKind.TEXT) "" else childText(node) }
                elements += ScreenElement(
                    id, kind, label, rect.centerX(), rect.centerY(),
                    checked = if (node.isCheckable) node.isChecked else null,
                    focused = node.isFocused,
                )
                found[id] = node
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(::visit)
        }
        roots.forEach(::visit)
        nodes = found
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
        is Action.Wait, is Action.Look -> null // the next settle waits for the screen to change
        is Action.Drag -> drag(action.points.map { (x, y) -> toScreen(x, y) })
        is Action.Done, is Action.Ask -> null
    }

    private fun node(id: Int) = nodes[id]

    /** False when the element from the last read has gone, so a batched action doesn't land on a changed screen. */
    fun stillThere(id: Int): Boolean = nodes[id]?.refresh() == true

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

    private fun type(node: AccessibilityNodeInfo, text: String, submit: Boolean): String? {
        val field = if (node.isEditable) node else node.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            ?: return "element is not a text field"
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        if (!field.isFocused) field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        if (!field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return "could not type there"
        if (!submit) return null
        // The IME action (search/enter) needs Android 11; older phones tap the search suggestion instead.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "typed, but this Android version can't press enter: tap the search button or a suggestion"
        return if (field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) null else "typed, but enter didn't work: tap the search button or a suggestion"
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
