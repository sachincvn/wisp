package com.chavan.wisp.feature.agent.service

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Where the agent is about to act, in screen pixels; null x/y keeps the cursor where it was. [press] plays the tap. */
data class Pointer(val x: Int?, val y: Int?, val note: String, val press: Boolean)

const val GLIDE_MS = 280
private val Glide = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)

@Composable
fun Cursor(pointer: Pointer?) {
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    var lastX by remember { mutableIntStateOf(-1) }
    var lastY by remember { mutableIntStateOf(-1) }
    var note by remember { mutableStateOf("") }
    var press by remember { mutableStateOf(false) }
    if (pointer != null) {
        pointer.x?.let { lastX = it }
        pointer.y?.let { lastY = it }
        note = pointer.note
        press = pointer.press
    }
    val visible by animateFloatAsState(if (pointer == null) 0f else 1f, tween(220), label = "cursor")
    if (visible == 0f && pointer == null) return

    BoxWithConstraints(Modifier.fillMaxSize().alpha(visible)) {
        val d = LocalDensity.current
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val margin = with(d) { 8.dp.roundToPx() }
        val target = IntOffset(
            (if (lastX < 0) w / 2 else lastX).coerceIn(margin, (w - margin * 3).coerceAtLeast(margin)),
            (if (lastY < 0) h / 2 else lastY).coerceIn(margin, (h - margin * 3).coerceAtLeast(margin)),
        )
        val tip by animateIntOffsetAsState(target, tween(GLIDE_MS, easing = Glide), label = "glide")

        val beat = remember { Animatable(1f) }
        LaunchedEffect(pointer) {
            if (pointer?.press == true) { beat.snapTo(0f); beat.animateTo(1f, tween(760)) } else beat.snapTo(1f)
        }
        // 0..0.45 is the glide, then the press: a dip and a ring that grows and fades from the tip.
        val p = if (!press || beat.value < 0.45f) 0f else (beat.value - 0.45f) / 0.55f
        val dip = if (p < 0.25f) p / 0.25f else 1 - (p - 0.25f) / 0.75f

        Canvas(Modifier.offset { tip - IntOffset(with(d) { 12.dp.roundToPx() }, with(d) { 12.dp.roundToPx() }) }.size(24.dp)) {
            val c = Offset(12.dp.toPx(), 12.dp.toPx())
            if (p > 0f) {
                val r = 11.dp.toPx() * p
                drawCircle(accent.copy(alpha = 0.18f * (1 - p)), r, c)
                drawCircle(accent.copy(alpha = 1 - p), r, c, style = Stroke(1.5.dp.toPx()))
            }
            val aw = 14.dp.toPx()
            val ah = 20.dp.toPx()
            val arrow = Path().apply {
                moveTo(0f, 0f)
                lineTo(aw, ah * 0.62f)
                lineTo(aw * 0.52f, ah * 0.7f)
                lineTo(aw * 0.28f, ah)
                close()
                translate(c)
            }
            scale(1 - 0.18f * dip, pivot = c) {
                drawPath(arrow, accent)
                drawPath(arrow, onAccent, style = Stroke(1.2.dp.toPx(), join = StrokeJoin.Round))
            }
        }

        if (note.isNotEmpty()) {
            BesideTip(tip, margin) {
                AnimatedContent(note, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(180)) }, label = "note") { text ->
                    Text(
                        text,
                        maxLines = if (press) 1 else 3,
                        overflow = TextOverflow.Ellipsis,
                        color = onAccent,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .widthIn(max = if (press) 200.dp else 260.dp)
                            .shadow(6.dp, RoundedCornerShape(10.dp))
                            .background(accent, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}

/** Below and right of the tip; left of it near the right edge, above it near the bottom. */
@Composable
private fun BesideTip(tip: IntOffset, margin: Int, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    Layout(content, Modifier.fillMaxSize()) { measurables, constraints ->
        val tag = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val right = tip.x + with(d) { 14.dp.roundToPx() }
            val x = if (right + tag.width <= constraints.maxWidth - margin) right else tip.x - with(d) { 6.dp.roundToPx() } - tag.width
            val below = tip.y + with(d) { 22.dp.roundToPx() }
            val y = if (below + tag.height <= constraints.maxHeight - margin) below else tip.y - with(d) { 8.dp.roundToPx() } - tag.height
            tag.place(
                x.coerceIn(margin, (constraints.maxWidth - margin - tag.width).coerceAtLeast(margin)),
                y.coerceIn(margin, (constraints.maxHeight - margin - tag.height).coerceAtLeast(margin)),
            )
        }
    }
}
