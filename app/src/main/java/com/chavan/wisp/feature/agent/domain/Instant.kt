package com.chavan.wisp.feature.agent.domain

/** A command the phone can run without the model; [rest] is what is left for the model, or null when nothing is. */
data class Instant(val action: Action, val rest: String?)

private val openApp = Regex("""^(?:please\s+)?(?:open|launch|start)\s+(?:the\s+)?(.+?)(?:\s+app)?(?:\s*(?:,|\band\b|\bthen\b)\s*(?:then\s+)?(.+))?$""", RegexOption.IGNORE_CASE)
private val simple = mapOf(
    Regex("""^(?:go\s+)?back$""", RegexOption.IGNORE_CASE) to Action.Back(),
    Regex("""^(?:go\s+)?home$""", RegexOption.IGNORE_CASE) to Action.Home(),
    Regex("""^scroll\s+down$""", RegexOption.IGNORE_CASE) to Action.Scroll(null, Direction.DOWN),
    Regex("""^scroll\s+up$""", RegexOption.IGNORE_CASE) to Action.Scroll(null, Direction.UP),
)

fun instantCommand(goal: String): Instant? {
    val g = goal.trim().trimEnd('.', '!')
    simple.entries.firstOrNull { it.key.matches(g) }?.let { return Instant(it.value, null) }
    val m = openApp.matchEntire(g) ?: return null
    val app = m.groupValues[1].trim()
    // "open the door camera in settings" is not an app name; leave anything long to the model.
    if (app.split(' ').size > 3) return null
    return Instant(Action.OpenApp(app), m.groupValues[2].trim().ifEmpty { null })
}
