package com.chavan.wisp.feature.agent.service

import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import com.chavan.wisp.core.designsystem.component.WispMark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.ui.graphics.Color
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.text.font.FontWeight
import com.chavan.wisp.core.designsystem.component.IconTile
import com.chavan.wisp.core.designsystem.theme.StatusColors as Status
import kotlinx.coroutines.flow.MutableStateFlow
import com.chavan.wisp.R
import com.chavan.wisp.core.designsystem.theme.Spacing
import com.chavan.wisp.core.designsystem.theme.StatusColors
import com.chavan.wisp.core.designsystem.theme.WispTheme

class Overlay(private val service: WispService, private val runner: AgentRunner) {
    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val owner = OverlayOwner()
    private val open = MutableStateFlow(false)
    private val asked = MutableStateFlow<String?>(null)
    private var bubbleView: ComposeView? = null
    private var panelView: View? = null
    private var cursorView: ComposeView? = null

    private val bubbleParams = layoutParams(WRAP, WRAP, NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL).apply {
        gravity = Gravity.TOP or Gravity.START
        x = 12
        y = 400
    }

    // Full width, floating above the bottom edge; it lifts above the keyboard while typing.
    private val panelParams = layoutParams(WindowManager.LayoutParams.MATCH_PARENT, WRAP, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL).apply {
        gravity = Gravity.BOTTOM
        softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
    }

    private val cursorParams = layoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }

    fun show() {
        if (bubbleView != null) return
        owner.start()
        // Added first so the bubble and panel stay above the arrow; it never takes touches.
        cursorView = compose { Cursor(runner.pointer.collectAsState().value) }.also { windowManager.addView(it, cursorParams) }
        bubbleView = compose {
            val state by runner.state.collectAsState()
            val isOpen by open.collectAsState()
            val paused by runner.paused.collectAsState()
            val working = state is RunState.Working
            LaunchedEffect(state) {
                if (state is RunState.Confirm || state is RunState.Ask || state is RunState.Finished || state is RunState.Failed || state is RunState.NotSetUp) open.value = true
            }
            // Mid-task the panel only shows while paused, so the agent never taps underneath it.
            val panelUp = isOpen && (!working || paused)
            LaunchedEffect(panelUp, state is RunState.Confirm) { setPanel(panelUp, state is RunState.Confirm) }
            if (!panelUp) {
                Box(Modifier.padding(12.dp)) {
                    Launcher(working, moveBy = ::moveBubble) {
                        if (working) runner.pause()
                        open.value = true
                    }
                }
            }
        }.also { windowManager.addView(it, bubbleParams) }
    }

    fun hide() {
        listOfNotNull(cursorView, bubbleView, panelView).forEach(windowManager::removeView)
        cursorView = null
        bubbleView = null
        panelView = null
        owner.stop()
    }

    /** Hides the bubble and cursor for a screenshot, so the picture shows only the app. */
    fun hideForShot(hidden: Boolean) {
        cursorView?.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
        bubbleView?.visibility = if (hidden || panelView != null) View.INVISIBLE else View.VISIBLE
    }

    private fun setPanel(visible: Boolean, confirming: Boolean = false) {
        // Confirmation has no input. Keep the other app's keyboard, focus and send button in place.
        if (visible) {
            panelParams.flags = if (confirming) panelParams.flags or NOT_FOCUSABLE
                else panelParams.flags and NOT_FOCUSABLE.inv()
            panelParams.softInputMode = if (confirming) WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
                else WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
            panelView?.let { windowManager.updateViewLayout(it, panelParams) }
        }
        // An empty wrap-content window can keep its last frame, so hide the bubble window outright.
        bubbleView?.visibility = if (visible) View.INVISIBLE else View.VISIBLE
        if (visible == (panelView != null)) return
        if (!visible) {
            panelView?.let(windowManager::removeView)
            panelView = null
            return
        }
        panelView = object : FrameLayout(service) {
            // The panel is focusable while up, so Back would otherwise be swallowed here.
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP) open.value = false
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            addView(compose {
                val state by runner.state.collectAsState()
                val paused by runner.paused.collectAsState()
                PanelHost(
                    state = state,
                    paused = paused,
                    asked = asked.collectAsState().value,
                    onSend = { goal ->
                        (state as? RunState.Ask)?.let { it.answer.complete(goal); return@PanelHost }
                        asked.value = goal
                        if (paused || state is RunState.Working) { open.value = false; runner.replace(goal) } else runner.start(goal)
                    },
                    onAllow = {
                        val pending = state as? RunState.Confirm
                        if (pending != null && pending === runner.state.value) {
                            open.value = false
                            setPanel(false)
                            pending.answer.complete(true)
                        }
                    },
                    onStop = runner::stop,
                    onMinimise = { open.value = false; runner.resume() },
                    onClose = {
                        open.value = false
                        asked.value = null
                        when {
                            state is RunState.Ask || state is RunState.Confirm -> runner.stop()
                            paused -> runner.resume()
                            else -> runner.reset()
                        }
                    },
                    moveBy = ::movePanel,
                )
            })
        }
        panelParams.y = 0
        windowManager.addView(panelView, panelParams)
    }

    private fun compose(content: @Composable () -> Unit) = ComposeView(service).apply {
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        setContent { WispTheme { content() } }
    }

    private fun moveBubble(dx: Float, dy: Float) {
        bubbleParams.x = (bubbleParams.x + dx).toInt().coerceAtLeast(0)
        bubbleParams.y = (bubbleParams.y + dy).toInt().coerceAtLeast(0)
        bubbleView?.let { windowManager.updateViewLayout(it, bubbleParams) }
    }

    /** Gravity is BOTTOM, so y grows upward. */
    private fun movePanel(dy: Float) {
        val max = service.resources.displayMetrics.heightPixels / 2
        panelParams.y = (panelParams.y - dy).toInt().coerceIn(0, max)
        panelView?.let { windowManager.updateViewLayout(it, panelParams) }
    }

    private fun layoutParams(width: Int, height: Int, flags: Int) = WindowManager.LayoutParams(
        width, height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT,
    )

    private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val savedState = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

        fun start() {
            if (registry.currentState != Lifecycle.State.INITIALIZED) return
            savedState.performRestore(Bundle())
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun stop() { if (registry.currentState != Lifecycle.State.INITIALIZED) registry.currentState = Lifecycle.State.DESTROYED }
    }

    private companion object {
        const val NOT_FOCUSABLE = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        const val WRAP = WindowManager.LayoutParams.WRAP_CONTENT
    }
}

@Composable
private fun Launcher(working: Boolean, moveBy: (Float, Float) -> Unit, onTap: () -> Unit) {
    val label = stringResource(if (working) R.string.bubble_pause else R.string.bubble_open)
    val haptic = LocalHapticFeedback.current
    // 40dp visual inside a 48dp touch target.
    Box(
        Modifier
            .size(48.dp)
            .semantics { contentDescription = label }
            .pointerInput(Unit) { detectDragGestures { change, drag -> change.consume(); moveBy(drag.x, drag.y) } }
            .clickable(interactionSource = null, indication = null) { haptic.performHapticFeedback(HapticFeedbackType.ContextClick); onTap() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .shadow(4.dp, CircleShape)
                .background(MaterialTheme.colorScheme.primary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (working) CircularProgressIndicator(Modifier.size(34.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 1.5.dp)
            Icon(WispMark, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun PanelHost(
    state: RunState,
    paused: Boolean,
    asked: String?,
    onSend: (String) -> Unit,
    onAllow: () -> Unit,
    onStop: () -> Unit,
    onMinimise: () -> Unit,
    onClose: () -> Unit,
    moveBy: (Float) -> Unit,
) {
    val shown = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(
        visibleState = shown,
        enter = fadeIn(tween(200)) + androidx.compose.animation.slideInVertically(tween(260)) { it / 3 },
    ) {
        Panel(state, paused, asked, onSend, onAllow, onStop, onMinimise, onClose, moveBy)
    }
}

@Composable
private fun Panel(
    state: RunState,
    paused: Boolean,
    asked: String?,
    onSend: (String) -> Unit,
    onAllow: () -> Unit,
    onStop: () -> Unit,
    onMinimise: () -> Unit,
    onClose: () -> Unit,
    moveBy: (Float) -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val working = paused && state is RunState.Working
    val answer = if (working) (state as RunState.Working).status else statusText(state)
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 12.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        Column(Modifier.padding(bottom = Spacing.md)) {
            // Header doubles as the drag handle.
            Column(
                Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) { detectDragGestures { change, drag -> change.consume(); moveBy(drag.y) } },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .padding(top = 8.dp)
                        .size(width = 32.dp, height = 4.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant, CircleShape),
                )
                Row(Modifier.fillMaxWidth().padding(start = Spacing.md, end = Spacing.xxs), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(WispMark, size = 32)
                    Spacer(Modifier.width(Spacing.sm))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(if (working) stringResource(R.string.panel_paused, (state as RunState.Working).step) else headline(state), style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onMinimise) { Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.minimise), tint = muted) }
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, stringResource(R.string.close), tint = muted) }
                }
            }
            if (asked != null || answer != null || state is RunState.Ask) {
                Column(Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs)) {
                    asked?.let { ChatBubble(it, fromUser = true) }
                    answer?.let { ChatBubble(it, fromUser = false, error = state is RunState.Failed || state is RunState.NotSetUp) }
                    if (state is RunState.Ask) ChatBubble(state.question, fromUser = false)
                }
            }
            Column(Modifier.padding(horizontal = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                when {
                    state is RunState.Confirm -> ConfirmCard(state.label, onAllow, onStop)
                    working -> InputPill(onSend, hint = R.string.change_hint, autoFocus = false, onStop = onStop)
                    state is RunState.Ask -> {
                        if (state.options.isNotEmpty()) OptionChips(state.options) { onSend(it) }
                        InputPill(onSend, hint = R.string.answer_hint, autoFocus = state.options.isEmpty(), onStop = onStop)
                    }
                    else -> InputPill(onSend)
                }
                Text(
                    stringResource(
                        when {
                            state is RunState.Confirm -> R.string.panel_note_confirm
                            state is RunState.Ask -> R.string.panel_note_ask
                            working -> R.string.panel_note_paused
                            else -> R.string.panel_note
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                    modifier = Modifier.padding(horizontal = Spacing.xs),
                )
            }
        }
    }
}

@Composable
private fun headline(state: RunState): String = when (state) {
    is RunState.Confirm -> stringResource(R.string.panel_needs_ok)
    is RunState.Ask -> stringResource(R.string.panel_needs_answer)
    is RunState.Finished -> stringResource(R.string.panel_done)
    is RunState.Failed, RunState.NotSetUp -> stringResource(R.string.panel_problem)
    RunState.Stopped -> stringResource(R.string.status_stopped)
    else -> stringResource(R.string.status_ready)
}

@Composable
private fun ChatBubble(text: String, fromUser: Boolean, error: Boolean = false) {
    val big = 18.dp
    val tail = 6.dp
    Box(Modifier.fillMaxWidth().padding(bottom = Spacing.xs), contentAlignment = if (fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = when {
                fromUser -> MaterialTheme.colorScheme.onPrimary
                error -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurface
            },
            maxLines = if (fromUser) 3 else 8,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth(0.85f)
                .wrapContentWidth(if (fromUser) Alignment.End else Alignment.Start)
                .background(
                    if (fromUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                    RoundedCornerShape(big, big, if (fromUser) tail else big, if (fromUser) big else tail),
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun OptionChips(options: List<String>, onPick: (String) -> Unit) {
    val haptic = LocalHapticFeedback.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        options.forEach { option ->
            SuggestionChip(
                onClick = { haptic.performHapticFeedback(HapticFeedbackType.Confirm); onPick(option) },
                label = { Text(option, style = MaterialTheme.typography.bodyMedium) },
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.heightIn(min = 40.dp),
            )
        }
    }
}

@Composable
private fun InputPill(
    onSend: (String) -> Unit,
    @StringRes hint: Int = R.string.prompt_hint,
    autoFocus: Boolean = true,
    onStop: (() -> Unit)? = null,
) {
    val haptic = LocalHapticFeedback.current
    var goal by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    fun send() {
        if (goal.isBlank()) return
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        onSend(goal.trim())
        goal = ""
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(28.dp))
            .padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).padding(vertical = 16.dp)) {
            if (goal.isEmpty()) Text(stringResource(hint), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BasicTextField(
                value = goal,
                onValueChange = { goal = it },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                maxLines = 4,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        // While a task is under way the empty field's button is Stop; typing turns it back into send.
        if (onStop != null && goal.isBlank()) {
            FilledIconButton(
                onClick = { haptic.performHapticFeedback(HapticFeedbackType.Reject); onStop() },
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Status.Stop, contentColor = Color.White),
                modifier = Modifier.size(40.dp),
            ) {
                Icon(Icons.Rounded.Stop, contentDescription = stringResource(R.string.stop), modifier = Modifier.size(20.dp))
            }
        } else {
            FilledIconButton(onClick = ::send, enabled = goal.isNotBlank(), modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.ArrowUpward, contentDescription = stringResource(R.string.go), modifier = Modifier.size(20.dp))
            }
        }
    }
    LaunchedEffect(Unit) { if (autoFocus) runCatching { focus.requestFocus() } }
}

@Composable
private fun ConfirmCard(label: String, onAllow: () -> Unit, onStop: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(20.dp))
            .padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            IconTile(Icons.Rounded.WarningAmber, tint = Status.Warning, size = 32)
            Text(stringResource(R.string.status_confirm, label), style = MaterialTheme.typography.titleMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            OutlinedButton(onClick = onStop, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.stop), color = Status.Stop) }
            Button(onClick = onAllow, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.allow)) }
        }
    }
}

@Composable
private fun statusText(state: RunState): String? = when (state) {
    is RunState.Finished -> state.message.ifBlank { null }
    is RunState.Failed -> stringResource(R.string.status_error, state.reason)
    RunState.NotSetUp -> stringResource(R.string.status_no_setup)
    RunState.Stopped -> stringResource(R.string.status_stopped)
    else -> null
}
