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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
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
import com.chavan.wisp.R
import com.chavan.wisp.core.designsystem.theme.Spacing
import com.chavan.wisp.core.designsystem.theme.StatusColors
import com.chavan.wisp.core.designsystem.theme.WispTheme

class Overlay(private val service: WispService, private val runner: AgentRunner) {
    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val owner = OverlayOwner()
    private var view: ComposeView? = null
    private var cursorView: ComposeView? = null
    private val cursorParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }
    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = 24
        y = 400
        softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
    }

    fun show() {
        if (view != null) return
        owner.start()
        // Added first so the bubble and panel stay above the arrow; it never takes touches.
        cursorView = ComposeView(service).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent { WispTheme { Cursor(runner.pointer.collectAsState().value) } }
        }
        windowManager.addView(cursorView, cursorParams)
        view = ComposeView(service).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent { WispTheme { OverlayContent(runner, ::moveBy, ::setFocusable) } }
        }
        windowManager.addView(view, params)
    }

    fun hide() {
        view?.let(windowManager::removeView)
        cursorView?.let(windowManager::removeView)
        view = null
        cursorView = null
        owner.stop()
    }

    private fun moveBy(dx: Float, dy: Float) {
        params.x = (params.x + dx).toInt().coerceAtLeast(0)
        params.y = (params.y + dy).toInt().coerceAtLeast(0)
        view?.let { windowManager.updateViewLayout(it, params) }
    }

    /** The panel takes focus only while its text field is up, so the app underneath keeps its keyboard and Back. */
    private fun setFocusable(focusable: Boolean) {
        params.flags = if (focusable) params.flags and NOT_FOCUSABLE.inv() else params.flags or NOT_FOCUSABLE
        view?.let { windowManager.updateViewLayout(it, params) }
    }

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

    private companion object { const val NOT_FOCUSABLE = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE }
}

@Composable
private fun OverlayContent(runner: AgentRunner, moveBy: (Float, Float) -> Unit, setFocusable: (Boolean) -> Unit) {
    val state by runner.state.collectAsState()
    var open by rememberSaveable { mutableStateOf(false) }
    var asked by rememberSaveable { mutableStateOf<String?>(null) }
    val working = state is RunState.Working
    // Out of the way while the agent acts: the arrow and its tag show what is happening.
    val panelUp = open && !working
    LaunchedEffect(panelUp) { setFocusable(panelUp) }
    LaunchedEffect(state) { if (state is RunState.Confirm || state is RunState.Finished || state is RunState.Failed || state is RunState.NotSetUp) open = true }

    // Room around the content so shadows aren't clipped by the wrap-content window.
    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Bottom) {
        Launcher(
            working = working,
            onTap = { if (working) runner.stop() else open = !open },
            moveBy = moveBy,
        )
        Spacer(Modifier.width(Spacing.xs))
        AnimatedVisibility(
            visible = panelUp,
            enter = fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.92f),
            exit = fadeOut(tween(220)) + scaleOut(tween(220), targetScale = 0.92f),
        ) {
            Panel(
                state = state,
                asked = asked,
                onSend = { goal -> asked = goal; runner.start(goal) },
                onAllow = { (state as? RunState.Confirm)?.answer?.complete(true) },
                onStop = runner::stop,
                onMinimise = { open = false },
                onClose = { open = false; asked = null; runner.reset() },
            )
        }
    }
}

@Composable
private fun Launcher(working: Boolean, onTap: () -> Unit, moveBy: (Float, Float) -> Unit) {
    val label = stringResource(if (working) R.string.stop else R.string.bubble_open)
    val haptic = LocalHapticFeedback.current
    Box(
        Modifier
            .size(52.dp)
            .shadow(6.dp, CircleShape)
            .background(MaterialTheme.colorScheme.primary, CircleShape)
            .semantics { contentDescription = label }
            .pointerInput(Unit) { detectDragGestures { change, drag -> change.consume(); moveBy(drag.x, drag.y) } }
            .clickable { if (working) haptic.performHapticFeedback(HapticFeedbackType.Reject); onTap() },
        contentAlignment = Alignment.Center,
    ) {
        if (working) {
            CircularProgressIndicator(Modifier.size(40.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
            Icon(Icons.Rounded.Stop, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
        } else {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(25.dp))
        }
    }
}

/** The last request and its answer as two bubbles, then the input pill. */
@Composable
private fun Panel(
    state: RunState,
    asked: String?,
    onSend: (String) -> Unit,
    onAllow: () -> Unit,
    onStop: () -> Unit,
    onMinimise: () -> Unit,
    onClose: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val answer = statusText(state)
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 10.dp,
        modifier = Modifier.width(300.dp),
    ) {
        Column {
            Row(Modifier.padding(start = 14.dp, top = 2.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = onMinimise) { Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.minimise), tint = muted) }
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, stringResource(R.string.close), tint = muted) }
            }
            if (asked != null || answer != null || state is RunState.Confirm) {
                Column(Modifier.padding(horizontal = 10.dp)) {
                    asked?.let { ChatBubble(it, fromUser = true) }
                    when {
                        state is RunState.Confirm -> ChatBubble(stringResource(R.string.status_confirm, state.label), fromUser = false)
                        answer != null -> ChatBubble(answer, fromUser = false, error = state is RunState.Failed || state is RunState.NotSetUp)
                    }
                }
            }
            Box(Modifier.padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 10.dp)) {
                if (state is RunState.Confirm) ConfirmRow(onAllow, onStop) else InputPill(onSend)
            }
        }
    }
}

@Composable
private fun ChatBubble(text: String, fromUser: Boolean, error: Boolean = false) {
    val accent = MaterialTheme.colorScheme.primary
    val big = 14.dp
    val tail = 4.dp
    Box(Modifier.fillMaxWidth().padding(bottom = 6.dp), contentAlignment = if (fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = when {
                fromUser -> MaterialTheme.colorScheme.onPrimary
                error -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurface
            },
            maxLines = if (fromUser) 2 else 6,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .widthIn(max = 240.dp)
                .background(
                    if (fromUser) accent else MaterialTheme.colorScheme.surfaceContainerHighest,
                    RoundedCornerShape(big, big, if (fromUser) tail else big, if (fromUser) big else tail),
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun InputPill(onSend: (String) -> Unit) {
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
            .heightIn(min = 48.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(24.dp))
            .padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
            if (goal.isEmpty()) Text(stringResource(R.string.prompt_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BasicTextField(
                value = goal,
                onValueChange = { goal = it },
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                maxLines = 3,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        AnimatedVisibility(goal.isNotBlank(), enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
            FilledIconButton(onClick = ::send, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.ArrowUpward, contentDescription = stringResource(R.string.go), modifier = Modifier.size(18.dp))
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
private fun ConfirmRow(onAllow: () -> Unit, onStop: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Button(onClick = onAllow, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.allow)) }
        Button(
            onClick = onStop,
            colors = ButtonDefaults.buttonColors(containerColor = StatusColors.Stop),
            modifier = Modifier.weight(1f),
        ) { Text(stringResource(R.string.stop)) }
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
