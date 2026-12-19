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
fun formatScreen(screen: Screen, scale: Float = 1f, grid: TouchGrid? = null): String = buildString {
    append("App: ").append(screen.app).append('\n')
    if (screen.elements.isEmpty()) append("(nothing readable yet: if an app or page was just opening, reply wait)\n")
    if (grid != null) append(grid.describe(scale))
    screen.elements.take(MAX_ELEMENTS).forEach { e ->
        if (grid != null && e.id in grid.ids) return@forEach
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

/** A look only requests an image. It doesn't cause a transition. */
fun changeWaitMs(action: Action?): Long = when (action) {
    is Action.Look, null -> 0L
    is Action.Wait -> 3_000L
    else -> 1_000L
}

/** A recycled list row can keep its node id while changing its action. */
fun ScreenElement.matchesTarget(current: ScreenElement): Boolean =
    copy(focused = current.focused) == current

/** A later content event must not shorten a window transition already in progress. */
fun quietDeadline(previous: Long, now: Long, windowChanged: Boolean, scrolling: Boolean): Long {
    val quietMs = when {
        windowChanged -> 220L
        scrolling -> 180L
        else -> 120L
    }
    return maxOf(previous, now + quietMs)
}

/** Stop only consecutive identical, ineffective taps. Canvas changes can be invisible to the tree. */
class StalledTaps {
    private var last: Pair<Boolean, Int>? = null
    private var count = 0

    fun shouldStop(action: Action?, unchanged: Boolean, visual: Boolean): Boolean {
        val key = if (!unchanged || visual) null else when (action) {
            is Action.Tap -> false to action.id
            is Action.LongPress -> true to action.id
            else -> null
        }
        count = when {
            key == null -> 0
            key == last -> count + 1
            else -> 1
        }
        last = key
        return count >= 3
    }
}

/** A text-only completion depends on visible content, not animation coordinates or node numbering. */
fun Screen.sameContent(other: Screen): Boolean {
    fun Screen.content() = elements.filter { it.label.isNotBlank() || it.checked != null || it.kind == ElementKind.EDIT }
        .map { Triple(it.kind, it.label, it.checked) }
    val evidence = content()
    return app == other.app && evidence.isNotEmpty() && evidence == other.content()
}

/** Only a read-only round trip with substantial, matching evidence can skip the final model call. */
fun verifiedReturn(start: Screen?, from: Screen?, current: Screen): Boolean =
    start != null && from != null && start.app != UNKNOWN_APP && from.app == start.app &&
        start.elements.map { it.label }.filter { it.isNotBlank() }.distinct().size >= 3 &&
        !start.sameContent(from) && start.sameContent(current) && !needsLook(current)

/** Back has no coordinate target. Permit a few outgoing labels to disappear in the same window. */
fun Screen.sameNavigationPage(earlier: Screen): Boolean {
    if (app != earlier.app) return false
    val labels = elements.filter { it.label.isNotBlank() }.map { it.label to it.checked }
    val old = earlier.elements.filter { it.label.isNotBlank() }.map { it.label to it.checked }
    if (labels.distinct().size < 6 || old.size - labels.size !in 0..2) return false
    var i = 0
    for (item in old) if (labels.getOrNull(i) == item) i++
    return i == labels.size
}

/** An approval belongs to the exact draft and destination visible when the prompt opened. */
fun Screen.matchesApproval(fresh: Screen, target: ScreenElement?): Boolean {
    if (target == null) return this == fresh
    if (!sameContent(fresh)) return false
    val current = fresh.elements.firstOrNull { it.id == target.id } ?: return false
    return target.matchesTarget(current)
}
