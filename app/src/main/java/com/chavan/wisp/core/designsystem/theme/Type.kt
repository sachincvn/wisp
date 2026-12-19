package com.chavan.wisp.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.chavan.wisp.R
import kotlin.math.exp

// Inter (OFL) is the closest open font to iOS's San Francisco, which can't be bundled on Android.
// Like SF's Text and Display cuts, Inter has an optical-size axis: 14 for small text, 32 for titles.
@OptIn(ExperimentalTextApi::class)
private fun inter(weight: Int, opticalSize: Float) = Font(
    R.font.inter, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.Setting("opsz", opticalSize)),
)

private fun family(opticalSize: Float) = FontFamily(listOf(400, 500, 600, 700).map { inter(it, opticalSize) })
private val InterText = family(14f)
private val InterDisplay = family(32f)

/** iOS-style text: SF's sizes, Inter's display cut from 20sp up, and Inter's size-based tracking (tighter as text grows). */
private fun ios(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = if (size >= 20) InterDisplay else InterText,
    fontSize = size.sp, lineHeight = line.sp, fontWeight = weight,
    letterSpacing = tracking(size).em,
)

/** Inter's "dynamic metrics" tracking, in em. */
internal fun tracking(size: Int): Float = (-0.0223 + 0.185 * exp(-0.1745 * size)).toFloat()

// Sizes follow the iOS type scale: Large Title 34, Title 28/22, Headline and Body 17, Subhead 15, Footnote 13, Caption 12.
val Typography = Typography(
    displayLarge = ios(40, 46, FontWeight.Bold),
    displayMedium = ios(40, 46, FontWeight.Bold),
    displaySmall = ios(40, 46, FontWeight.Bold),
    headlineLarge = ios(34, 41, FontWeight.Bold),
    headlineMedium = ios(28, 34, FontWeight.Bold),
    headlineSmall = ios(22, 28, FontWeight.Bold),
    titleLarge = ios(22, 28, FontWeight.SemiBold),
    titleMedium = ios(17, 22, FontWeight.SemiBold),
    titleSmall = ios(15, 20, FontWeight.SemiBold),
    bodyLarge = ios(17, 22),
    bodyMedium = ios(15, 20),
    bodySmall = ios(13, 18),
    labelLarge = ios(17, 22, FontWeight.SemiBold),
    labelMedium = ios(13, 18, FontWeight.Medium),
    labelSmall = ios(12, 16, FontWeight.Medium),
)
