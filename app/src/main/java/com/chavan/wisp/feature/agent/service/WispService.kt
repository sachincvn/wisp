package com.chavan.wisp.feature.agent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.chavan.wisp.feature.agent.data.SettingsStore
import com.chavan.wisp.feature.agent.data.TaskLog
import com.chavan.wisp.feature.agent.domain.Action
import com.chavan.wisp.feature.agent.domain.Direction
import com.chavan.wisp.feature.agent.domain.ElementKind
import com.chavan.wisp.feature.agent.domain.Screen
import com.chavan.wisp.feature.agent.domain.ScreenElement
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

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

    suspend fun settle(quietMs: Long = 300, maxMs: Long = 2_500) {
        val start = SystemClock.uptimeMillis()
        delay(80) // let the action's first events arrive
        while (SystemClock.uptimeMillis() - start < maxMs && SystemClock.uptimeMillis() - lastEventAt < quietMs) delay(50)
    }

    /** A new screen can report its window before its content; poll briefly instead of handing the model a blank screen. */
    suspend fun readScreen(maxWaitMs: Long = 1_500): Screen {
        val start = SystemClock.uptimeMillis()
        while (true) {
            val screen = readOnce()
            if (screen.elements.isNotEmpty() || SystemClock.uptimeMillis() - start >= maxWaitMs) return screen
            delay(100)
        }
    }

    private fun readOnce(): Screen {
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
        return Screen(roots.firstOrNull()?.packageName?.toString() ?: "unknown", elements)
    }

    suspend fun perform(action: Action): String? = when (action) {
        is Action.Tap -> node(action.id)?.let { tap(it, long = false) } ?: "no element ${action.id}"
        is Action.LongPress -> node(action.id)?.let { tap(it, long = true) } ?: "no element ${action.id}"
        is Action.Type -> node(action.id)?.let { type(it, action.text) } ?: "no element ${action.id}"
        is Action.Scroll -> scroll(action.id?.let(::node), action.direction)
        is Action.OpenApp -> openApp(action.name)
        is Action.Back -> if (performGlobalAction(GLOBAL_ACTION_BACK)) null else "back failed"
        is Action.Home -> if (performGlobalAction(GLOBAL_ACTION_HOME)) null else "home failed"
        is Action.Wait -> { delay(1_000); null }
        is Action.Done -> null
    }

    private fun node(id: Int) = nodes[id]

    private suspend fun tap(node: AccessibilityNodeInfo, long: Boolean): String? {
        val action = if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
        var target: AccessibilityNodeInfo? = node
        while (target != null) {
            val can = if (long) target.isLongClickable else target.isClickable
            if (can && target.performAction(action)) return null
            target = target.parent
        }
        val r = Rect().also(node::getBoundsInScreen)
        return if (gesture(r.exactCenterX(), r.exactCenterY(), r.exactCenterX(), r.exactCenterY(), if (long) 650 else 60)) null else "tap failed"
    }

    private fun type(node: AccessibilityNodeInfo, text: String): String? {
        val field = if (node.isEditable) node else node.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            ?: return "element is not a text field"
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        if (!field.isFocused) field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        return if (field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) null else "could not type there"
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

    private suspend fun gesture(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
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
        /** The live runner while the service is on, so the app's own screens can start and watch tasks. */
        val connected = MutableStateFlow<AgentRunner?>(null)
    }
}
