package com.chavan.wisp.core.designsystem.component

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** The Wisp mark: one bold rounded pointer. Tinted by Icon(). */
val WispMark: ImageVector by lazy {
    val ink = SolidColor(Color.Black)
    ImageVector.Builder("WispMark", 24.dp, 24.dp, 24f, 24f)
        .addPath(PathParser().parsePathString("M6.5,4.5 L19.5,11 L13,12.8 L10.2,19.3 Z").toNodes(), fill = ink, stroke = ink, strokeLineWidth = 3f, strokeLineJoin = StrokeJoin.Round)
        .build()
}
