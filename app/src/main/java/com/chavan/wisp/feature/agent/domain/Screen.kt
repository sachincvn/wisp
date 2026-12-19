package com.chavan.wisp.feature.agent.domain

enum class ElementKind { BUTTON, EDIT, SCROLL, CHECK, TEXT }

data class ScreenElement(
    val id: Int,
    val kind: ElementKind,
    val label: String,
    val centerX: Int,
    val centerY: Int,
    val checked: Boolean? = null,
    val focused: Boolean = false,
)

data class Screen(val app: String, val elements: List<ScreenElement>) {
    fun labelOf(id: Int): String = elements.firstOrNull { it.id == id }?.label ?: "#$id"

    /** The labelled element whose centre is closest to (x, y), within 80 px. */
    fun nearest(x: Int, y: Int): ScreenElement? = elements
        .filter { it.label.isNotBlank() }
        .minByOrNull { (it.centerX - x) * (it.centerX - x) + (it.centerY - y) * (it.centerY - y) }
        ?.takeIf { (it.centerX - x) * (it.centerX - x) + (it.centerY - y) * (it.centerY - y) <= 80 * 80 }
}

const val MAX_ELEMENTS = 300
const val MAX_LABEL = 80

/** [scale] maps screen pixels to the attached screenshot's pixels, so the list and the picture agree. */
fun formatScreen(screen: Screen, scale: Float = 1f): String = buildString {
    append("App: ").append(screen.app).append('\n')
    if (screen.elements.isEmpty()) append("(nothing readable yet: if an app or page was just opening, reply wait)\n")
    screen.elements.take(MAX_ELEMENTS).forEach { e ->
        append('[').append(e.id).append("] ").append(e.kind.name.lowercase())
        if (e.label.isNotBlank()) append(" \"").append(e.label.take(MAX_LABEL).replace('"', '\'').replace('\n', ' ')).append('"')
        e.checked?.let { append(if (it) " on" else " off") }
        if (e.focused) append(" focused")
        if (e.kind != ElementKind.TEXT) append(" (").append((e.centerX * scale).toInt()).append(',').append((e.centerY * scale).toInt()).append(')')
        append('\n')
    }
    if (screen.elements.size > MAX_ELEMENTS) append("(${screen.elements.size - MAX_ELEMENTS} more not shown; scroll to see them)\n")
}

/** A screen of mostly unlabelled buttons (a game board, a canvas, a map) needs a picture to make sense of. */
fun needsLook(screen: Screen): Boolean {
    if (screen.elements.isEmpty()) return true
    val buttons = screen.elements.filter { it.kind != ElementKind.TEXT }
    val blank = buttons.count { it.label.isBlank() }
    return blank >= 12 && blank * 10 >= buttons.size * 3
}

/** Roughly what an image of [width]×[height] pixels costs in input tokens. */
fun imageTokens(width: Int, height: Int): Int = width * height / 750
