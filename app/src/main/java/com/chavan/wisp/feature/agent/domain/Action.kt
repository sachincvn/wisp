package com.chavan.wisp.feature.agent.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

enum class Direction { UP, DOWN, LEFT, RIGHT }

const val MAX_OPTIONS = 6
const val MAX_BATCH = 3
const val MAX_DRAG_POINTS = 50

sealed interface Action {
    val why: String?

    data class Tap(val id: Int, override val why: String? = null) : Action
    data class LongPress(val id: Int, override val why: String? = null) : Action
    /** A tap at a point of the screenshot (for things that aren't in the element list). */
    data class TapAt(val x: Int, val y: Int, override val why: String? = null) : Action
    data class Type(val id: Int, val text: String, val submit: Boolean = false, override val why: String? = null) : Action
    data class Scroll(val id: Int?, val direction: Direction, override val why: String? = null) : Action
    data class OpenApp(val name: String, override val why: String? = null) : Action
    data class Back(override val why: String? = null, val finishOnReturn: String? = null) : Action
    data class Home(override val why: String? = null) : Action
    data class Wait(override val why: String? = null) : Action
    /** Press, move through [points] (screenshot or list pixels), release: draw, drag a piece, move a slider. */
    data class Drag(val points: List<Pair<Int, Int>>, override val why: String? = null) : Action
    /** Asks for a screenshot with the next turn. */
    data class Look(override val why: String? = null) : Action
    data class Done(val message: String, override val why: String? = null) : Action
    data class Ask(val question: String, val options: List<String> = emptyList(), override val why: String? = null) : Action
}

fun parseAction(reply: String): Action = parseActions(reply).single()

/**
 * One action, or {"actions":[...]} with up to [MAX_BATCH] for steps on the same screen.
 * done and ask must come alone; open_app, back, home and wait leave the screen, so only last.
 */
fun parseActions(reply: String): List<Action> {
    val start = reply.indexOf('{')
    val end = reply.lastIndexOf('}')
    require(start >= 0 && end > start) { "no JSON object in reply" }
    val obj: JsonObject = runCatching { Json.parseToJsonElement(reply.substring(start, end + 1)).jsonObject }
        .getOrElse { throw IllegalArgumentException("reply is not valid JSON") }
    val list = obj["actions"] as? JsonArray ?: return listOf(actionOf(obj))
    val actions = list.map { actionOf(it as? JsonObject ?: throw IllegalArgumentException("actions must be objects")) }
    require(actions.isNotEmpty()) { "actions is empty" }
    require(actions.size <= MAX_BATCH) { "at most $MAX_BATCH actions at once" }
    if (actions.size > 1) {
        require(actions.none { it is Action.Done || it is Action.Ask }) { "done and ask must be sent alone" }
        require(actions.dropLast(1).none { it.leavesScreen() }) { "open_app, back, home and wait can only be last" }
    }
    return actions
}

private fun Action.leavesScreen() = this is Action.OpenApp || this is Action.Back || this is Action.Home || this is Action.Wait || this is Action.Look

private fun actionOf(obj: JsonObject): Action {

    fun str(key: String) = obj[key]?.jsonPrimitive?.contentOrNull
    fun int(key: String) = obj[key]?.jsonPrimitive?.intOrNull
    fun id() = requireNotNull(int("id")) { "missing id" }
    val why = str("why")

    return when (val name = str("action")?.lowercase()) {
        "tap", "click" -> if (int("id") == null && int("x") != null && int("y") != null) Action.TapAt(int("x")!!, int("y")!!, why) else Action.Tap(id(), why)
        "long_press" -> Action.LongPress(id(), why)
        "type" -> Action.Type(id(), requireNotNull(str("text")) { "missing text" }, obj["submit"]?.jsonPrimitive?.booleanOrNull == true, why)
        "scroll" -> Action.Scroll(
            int("id"),
            Direction.entries.firstOrNull { it.name.equals(str("direction"), ignoreCase = true) } ?: Direction.DOWN,
            why,
        )
        "open_app" -> Action.OpenApp(requireNotNull(str("name")) { "missing name" }, why)
        "back" -> Action.Back(why, str("finishOnReturn")?.takeIf { it.isNotBlank() })
        "home" -> Action.Home(why)
        "wait" -> Action.Wait(why)
        "look" -> Action.Look(why)
        "drag", "swipe", "draw" -> Action.Drag(
            (obj["points"] as? JsonArray).orEmpty().mapNotNull { p ->
                val xy = (p as? JsonArray)?.mapNotNull { it.jsonPrimitive.intOrNull }
                if (xy != null && xy.size == 2) xy[0] to xy[1] else null
            }.take(MAX_DRAG_POINTS).also { require(it.size >= 2) { "drag needs at least 2 points [x,y]" } },
            why,
        )
        "done" -> Action.Done(str("message").orEmpty(), why)
        "ask" -> Action.Ask(
            requireNotNull(str("question")) { "missing question" },
            (obj["options"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.ifEmpty { null } }.take(MAX_OPTIONS),
            why,
        )
        else -> throw IllegalArgumentException("unknown action '$name'")
    }
}

private val riskyWords = Regex(
    "\\b(send|pay|payment|buy|purchase|order|call|dial|delete|remove|post|publish|transfer|confirm|checkout|uninstall|resign|forfeit|surrender)\\b",
    RegexOption.IGNORE_CASE,
)

fun isRisky(label: String): Boolean = riskyWords.containsMatchIn(label)

fun Action.describe(labelOf: (Int) -> String): String = when (this) {
    is Action.Tap -> "Tap '${labelOf(id)}'"
    is Action.LongPress -> "Long-press '${labelOf(id)}'"
    is Action.TapAt -> "Tap at ($x,$y)"
    is Action.Drag -> "Drag through ${points.size} points"
    is Action.Look -> "Look at the screen"
    is Action.Type -> "Type \"$text\"" + if (submit) " and submit" else ""
    is Action.Scroll -> "Scroll ${direction.name.lowercase()}"
    is Action.OpenApp -> "Open $name"
    is Action.Back -> "Back"
    is Action.Home -> "Home"
    is Action.Wait -> "Wait"
    is Action.Done -> "Done"
    is Action.Ask -> "Ask \"$question\""
}

/** Typing already focuses an editable field. Never carry old ids across a submit or scroll. */
fun prepareBatch(actions: List<Action>, screen: Screen): List<Action> = buildList {
    for ((index, action) in actions.withIndex()) {
        val next = actions.getOrNull(index + 1)
        if (action is Action.Tap && next is Action.Type && action.id == next.id &&
            screen.elements.any { it.id == action.id && it.kind == ElementKind.EDIT && !isRisky(it.label) }
        ) continue
        add(action)
        if (action is Action.Scroll || action is Action.Type && action.submit) break
    }
}
