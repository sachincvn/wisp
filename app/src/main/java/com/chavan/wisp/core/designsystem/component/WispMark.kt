package com.chavan.wisp.core.designsystem.component

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** The Wisp mark: a rounded pointer whose tail curls into a wisp, with a spark at the tip. Tinted by Icon(). */
val WispMark: ImageVector by lazy {
    val ink = SolidColor(Color.Black)
    ImageVector.Builder("WispMark", 24.dp, 24.dp, 24f, 24f)
        .addPath(PathParser().parsePathString("M5,3.5 L18.5,11.2 L12.6,12.6 L9.6,18.2 Z").toNodes(), fill = ink, stroke = ink, strokeLineWidth = 1.6f, strokeLineJoin = StrokeJoin.Round)
        .addPath(PathParser().parsePathString("M10.6,20.4 C14.4,21.9 18.6,21 20.7,17.6").toNodes(), stroke = ink, strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round)
        .addPath(PathParser().parsePathString("M19,1.9 L19.85,4.15 L22.1,5 L19.85,5.85 L19,8.1 L18.15,5.85 L15.9,5 L18.15,4.15 Z").toNodes(), fill = ink)
        .build()
}
