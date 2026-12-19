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
}

const val MAX_ELEMENTS = 150
const val MAX_LABEL = 80

fun formatScreen(screen: Screen): String = buildString {
    append("App: ").append(screen.app).append('\n')
    if (screen.elements.isEmpty()) append("(nothing readable yet: if an app or page was just opening, reply wait)\n")
    screen.elements.take(MAX_ELEMENTS).forEach { e ->
        append('[').append(e.id).append("] ").append(e.kind.name.lowercase())
        if (e.label.isNotBlank()) append(" \"").append(e.label.take(MAX_LABEL).replace('"', '\'').replace('\n', ' ')).append('"')
        e.checked?.let { append(if (it) " on" else " off") }
        if (e.focused) append(" focused")
        if (e.kind != ElementKind.TEXT) append(" (").append(e.centerX).append(',').append(e.centerY).append(')')
        append('\n')
    }
    if (screen.elements.size > MAX_ELEMENTS) append("(${screen.elements.size - MAX_ELEMENTS} more not shown; scroll to see them)\n")
}
