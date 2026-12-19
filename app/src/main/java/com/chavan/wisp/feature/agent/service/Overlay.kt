package com.chavan.wisp.feature.agent.service

import android.graphics.PixelFormat
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import com.chavan.wisp.core.designsystem.theme.LocalGroupedColors
import com.chavan.wisp.core.designsystem.theme.Spacing
import com.chavan.wisp.core.designsystem.theme.StatusColors
import com.chavan.wisp.core.designsystem.theme.WispTheme

class Overlay(private val service: WispService, private val runner: AgentRunner) {
    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val owner = OverlayOwner()
    private var view: ComposeView? = null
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
        view = ComposeView(service).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent { WispTheme { OverlayContent(runner, ::moveBy, ::setFocusable) } }
        }
        windowManager.addView(view, params)
    }

    fun hide() {
        view?.let(windowManager::removeView)
        view = null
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
    val working = state is RunState.Working
    val panelUp = open && !working
    LaunchedEffect(panelUp) { setFocusable(panelUp) }
    LaunchedEffect(state) { if (state is RunState.Confirm || state is RunState.Finished || state is RunState.Failed || state is RunState.NotSetUp) open = true }

    Row(verticalAlignment = Alignment.Top) {
        Bubble(working = working, onTap = { open = !open; if (!open) runner.reset() }, moveBy = moveBy)
        Spacer(Modifier.width(Spacing.xs))
        AnimatedVisibility(visible = panelUp || working) {
            if (working) StatusPill(state as RunState.Working, onStop = runner::stop)
            else Panel(state, runner, onClose = { open = false; runner.reset() })
        }
    }
}

@Composable
private fun Bubble(working: Boolean, onTap: () -> Unit, moveBy: (Float, Float) -> Unit) {
    val label = stringResource(R.string.bubble_open)
    Box(
        Modifier
            .size(56.dp)
            .shadow(6.dp, CircleShape)
            .background(MaterialTheme.colorScheme.primary, CircleShape)
            .semantics { contentDescription = label }
            .pointerInput(Unit) { detectDragGestures { change, drag -> change.consume(); moveBy(drag.x, drag.y) } }
            .clickable(onClick = onTap),
        contentAlignment = Alignment.Center,
    ) {
        if (working) CircularProgressIndicator(Modifier.size(48.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
    }
}

@Composable
private fun StatusPill(state: RunState.Working, onStop: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Surface(shape = CircleShape, color = LocalGroupedColors.current.card, shadowElevation = 6.dp) {
        Row(Modifier.padding(start = Spacing.md, end = Spacing.xxs), verticalAlignment = Alignment.CenterVertically) {
            Text(
                state.status?.let { stringResource(R.string.status_step, state.step, it) } ?: stringResource(R.string.status_thinking, state.step),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 200.dp),
            )
            TextButton(onClick = { haptic.performHapticFeedback(HapticFeedbackType.Reject); onStop() }) {
                Text(stringResource(R.string.stop), color = StatusColors.Stop)
            }
        }
    }
}

@Composable
private fun Panel(state: RunState, runner: AgentRunner, onClose: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    var goal by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    fun go() {
        if (goal.isBlank()) return
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        runner.start(goal)
    }
    Surface(shape = MaterialTheme.shapes.extraLarge, color = LocalGroupedColors.current.card, shadowElevation = 8.dp, modifier = Modifier.width(300.dp)) {
        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close)) }
            }
            if (state is RunState.Confirm) {
                Text(stringResource(R.string.status_confirm, state.label), style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Button(onClick = { state.answer.complete(true) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.allow)) }
                    Button(
                        onClick = { runner.stop() },
                        colors = ButtonDefaults.buttonColors(containerColor = StatusColors.Stop),
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.stop)) }
                }
                return@Column
            }
            TextField(
                value = goal,
                onValueChange = { goal = it },
                placeholder = { Text(stringResource(R.string.prompt_hint)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { go() }),
                maxLines = 3,
                shape = MaterialTheme.shapes.large,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = LocalGroupedColors.current.screen,
                    unfocusedContainerColor = LocalGroupedColors.current.screen,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            statusText(state)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            Button(onClick = ::go, enabled = goal.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.go)) }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
private fun statusText(state: RunState): String? = when (state) {
    is RunState.Finished -> state.message.ifBlank { null }
    is RunState.Failed -> stringResource(R.string.status_error, state.reason)
    RunState.NotSetUp -> stringResource(R.string.status_no_setup)
    RunState.Stopped -> stringResource(R.string.status_stopped)
    else -> null
}
