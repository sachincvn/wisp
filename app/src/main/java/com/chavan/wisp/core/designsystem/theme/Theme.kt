package com.chavan.wisp.core.designsystem.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Immutable
data class GroupedColors(val screen: Color, val card: Color)

val LocalGroupedColors = staticCompositionLocalOf { GroupedColors(Color(0xFFF2F4F5), Color.White) }

object StatusColors {
    val Granted = Color(0xFF34C759)
    val Warning = Color(0xFFFF9500)
    val Stop = Color(0xFFFF3B30)
}

private val Shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private fun scheme(dark: Boolean) = run {
    // Monochrome: white is the accent on near-black; colour is kept for meaning only (StatusColors).
    val accent = if (dark) Color(0xFFF5F5F7) else Color(0xFF111113)
    val screen = if (dark) Color(0xFF0A0A0B) else Color(0xFFF4F4F5)
    val card = if (dark) Color(0xFF17171A) else Color.White
    val label = if (dark) Color(0xFFF5F5F7) else Color(0xFF111113)
    val secondary = if (dark) Color(0xFF8E8E93) else Color(0xFF6C6C72)
    val separator = if (dark) Color(0xFF2A2A2E) else Color(0xFFDCDCE0)
    val container = accent.copy(alpha = if (dark) 0.12f else 0.08f).compositeOver(card)
    val onAccent = if (dark) Color(0xFF0A0A0B) else Color.White
    (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = accent, onPrimary = onAccent,
        primaryContainer = container, onPrimaryContainer = accent,
        secondary = accent, onSecondary = onAccent,
        secondaryContainer = container, onSecondaryContainer = accent,
        background = screen, onBackground = label,
        surface = screen, onSurface = label, onSurfaceVariant = secondary,
        surfaceContainerLowest = card, surfaceContainerLow = card, surfaceContainer = card,
        surfaceContainerHigh = card, surfaceContainerHighest = card,
        outline = secondary, outlineVariant = separator,
    ) to GroupedColors(screen, card)
}

@Composable
fun WispTheme(content: @Composable () -> Unit) {
    // Dark only: the monochrome look is designed for it.
    val dark = true
    val (colors, grouped) = scheme(dark)
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalGroupedColors provides grouped) {
        MaterialTheme(colorScheme = colors, typography = Typography, shapes = Shapes, content = content)
    }
}
