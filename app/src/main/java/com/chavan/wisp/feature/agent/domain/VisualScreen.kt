package com.chavan.wisp.feature.agent.domain

import kotlin.math.abs

/** Rows of unlabelled controls sharing centres. Preserve real ids even on non-square boards. */
class TouchGrid private constructor(val rows: List<List<ScreenElement>>) {
    val ids = rows.flatten().mapTo(mutableSetOf()) { it.id }

    fun describe(scale: Float): String = buildString {
        append("Unlabelled grid. Tap by id. Column x: ")
        appendLine(rows.first().joinToString(" ") { (it.centerX * scale).toInt().toString() })
        for (row in rows) {
            append("y=${(row.first().centerY * scale).toInt()} ids: ")
            appendLine(row.joinToString(" ") { it.id.toString() })
        }
    }

    /** Point out distinctive colours without claiming the centre pixel identifies a game piece. */
    fun colourHints(picture: Picture, sample: FrameSample): String {
        val cells = rows.flatten()
        val groups = cells.groupBy {
            sample.colour((it.centerX * picture.scale * sample.width / picture.width).toInt(),
                (it.centerY * picture.scale * sample.height / picture.height).toInt())
        }
        return groups.entries.filter { it.key != null && it.value.size <= minOf(12, cells.size / 3) }
            .joinToString("; ") { (colour, group) -> "$colour ids " + group.joinToString(",") { it.id.toString() } }
    }

    fun position(id: Int): String? {
        for ((r, row) in rows.withIndex()) {
            val c = row.indexOfFirst { it.id == id }
            if (c >= 0) return "row ${r + 1}, column ${c + 1} of ${rows.size} by ${row.size} unlabelled controls"
        }
        return null
    }

    companion object {
        fun find(screen: Screen): TouchGrid? {
            val rows = screen.elements.take(MAX_ELEMENTS)
                .filter { it.kind == ElementKind.BUTTON && it.label.isBlank() && !it.focused && it.checked == null }
                .groupBy { it.centerY }.values
                .filter { it.size >= 3 && it.distinctBy { cell -> cell.centerX }.size == it.size }
                .map { it.sortedBy { cell -> cell.centerX } }
                .groupBy { it.map(ScreenElement::centerX) }.values
                .filter { it.size >= 3 }
                .maxByOrNull { it.size * it.first().size } ?: return null
            return TouchGrid(rows.sortedBy { it.first().centerY })
        }
    }
}

/** Compare small local RGB samples. A change is evidence of motion, not proof of a successful move. */
class FrameSample(val width: Int, val height: Int, private val pixels: IntArray) {
    fun colour(x: Int, y: Int): String? {
        if (x !in 0 until width || y !in 0 until height) return null
        val rgb = pixels[y * width + x]
        val r = (rgb shr 16) and 255
        val g = (rgb shr 8) and 255
        val b = rgb and 255
        val high = maxOf(r, g, b)
        val delta = high - minOf(r, g, b)
        if (delta < 40) return when {
            high <= 55 -> "black"
            high >= 210 -> "white"
            else -> null
        }
        val hue = when (high) {
            r -> 60 * (g - b) / delta
            g -> 120 + 60 * (b - r) / delta
            else -> 240 + 60 * (r - g) / delta
        }
        return when ((hue + 360) % 360) {
            in 0..14, in 345..359 -> "red"
            in 15..34 -> "orange"
            in 35..70 -> "gold/yellow"
            in 71..160 -> "green"
            in 161..195 -> "cyan"
            in 196..255 -> "blue"
            in 256..295 -> "purple"
            else -> "pink"
        }
    }

    fun changedFrom(before: FrameSample, center: Pair<Int, Int>? = null): Boolean {
        if (width != before.width || height != before.height) return true
        var count = 0
        // Ignore system bars, small compression differences and isolated blinking pixels.
        val margin = height / 20 * width
        for (i in margin until pixels.size - margin) {
            if (center != null && (abs(i % width - center.first) > 3 || abs(i / width - center.second) > 3)) continue
            val a = pixels[i]
            val b = before.pixels[i]
            fun diff(shift: Int) = abs(((a shr shift) and 255) - ((b shr shift) and 255))
            if (diff(0) + diff(8) + diff(16) > 72 && ++count >= 10) return true
        }
        return false
    }
}

fun Action.visualGesture() = this is Action.Tap || this is Action.LongPress || this is Action.TapAt || this is Action.Drag

/** A missing or stale screenshot must never turn picture coordinates into raw screen coordinates. */
fun Action.fitsPicture(picture: Picture?): Boolean {
    fun inside(x: Int, y: Int) = picture != null && x in 0 until picture.width && y in 0 until picture.height
    return when (this) {
        is Action.TapAt -> inside(x, y)
        is Action.Drag -> points.all { (x, y) -> inside(x, y) }
        else -> true
    }
}

fun visualAttempt(action: Action, screen: Screen): String? = when (action) {
    is Action.Tap -> screen.elements.find { it.id == action.id }?.let { "tap ${it.centerX},${it.centerY}" }
    is Action.LongPress -> "hold ${action.id}"
    is Action.TapAt -> "point ${action.x},${action.y}"
    is Action.Drag -> "drag ${action.points}"
    else -> null
}

private val boardContext = Regex("""\b(board|chess|checkers|puzzle|pawn|barricade|sudoku|tic.tac.toe)\b""", RegexOption.IGNORE_CASE)

/** Only a regular, blank grid in a board task. Labelled buttons stay on the normal approval path. */
fun boardTarget(goal: String, screen: Screen, action: Action, picture: Picture?): Boolean {
    if (picture == null || action !is Action.Tap || !boardContext.containsMatchIn(goal)) return false
    val grid = TouchGrid.find(screen) ?: return false
    if (action.id !in grid.ids || grid.rows.flatten().any { it.centerX <= 0 || it.centerY <= 0 }) return false
    val cell = screen.elements.first { it.id == action.id }
    return screen.elements.none { it.centerX == cell.centerX && it.centerY == cell.centerY && it.label.isNotBlank() }
}
