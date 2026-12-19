package com.chavan.wisp.feature.agent.domain

const val JEV_MODEL = "jev-1.16.0"
// Reserve the standard rate. TypeSafe bills half price through December 2026 UTC.
val jevPrice = Price(0.042, 0.0)
fun jevCost(input: Int, now: Long): Double =
    jevPrice.cost(input, 0) * if (now < 1798761600000L) 0.5 else 1.0

private val simpleSearch = Regex("""(?:open [\w ]{1,40} and )?search(?: for)? ["“]?([\w -]{1,64})["”]?\.?""", RegexOption.IGNORE_CASE)
private val moreSteps = Regex("""\b(and|then|after|before|also)\b""", RegexOption.IGNORE_CASE)

/** Only verify a completed search. No decision can authorize an action. */
fun searchEvidence(settings: AgentSettings, goal: String, action: Action?, before: Screen?, now: Screen): String? {
    if (!settings.useJev) return null
    if (action !is Action.Type || !action.submit || before == null || before.app != now.app ||
        now.app == UNKNOWN_APP || before == now || needsLook(now)) return null
    val query = simpleSearch.matchEntire(goal.trim())?.groupValues?.get(1)?.trim() ?: return null
    if (query.isBlank() || moreSteps.containsMatchIn(query) || !query.equals(action.text.trim(), true)) return null
    val labels = now.elements.map { it.label.trim() }.filter { it.isNotEmpty() }.distinct()
    if (labels.none { it.equals(query, true) } || labels.size < 3) return null
    return "Goal: $goal\nApp: ${now.app}\nVisible labels:\n" + labels.take(24).joinToString("\n") { it.take(80) }
}

private val simpleNavigation = Regex("""(?:go )?(?:back|next|previous|search|settings|home|close|cancel|dismiss|start date|start time|save as draft|save draft|add lead|add a lead|new lead|apply filters?|clear filters?|open menu|show more|view details)""", RegexOption.IGNORE_CASE)

private val ambiguous = Regex("""\b(ok|yes|accept|agree|continue|allow|apply|save|proceed|finish|submit|share|join|subscribe|start|book|resign|discard)\b""", RegexOption.IGNORE_CASE)

/** Definite risk stays local. Jev can add a confirmation on ambiguous controls. */
fun decisionTarget(action: Action, screen: Screen): String? = when (action) {
    is Action.Tap -> screen.labelOf(action.id)
    is Action.LongPress -> screen.labelOf(action.id)
    is Action.TapAt -> "Unlabelled coordinate"
    is Action.Type -> if (action.submit && !screen.labelOf(action.id).contains("search", true)) "Keyboard submit" else null
    else -> null
}?.takeIf { !isRisky(it) && !simpleNavigation.matches(it.trim()) && (it.isBlank() || action is Action.TapAt || action is Action.Type || ambiguous.containsMatchIn(it)) }

fun decisionState(goal: String, prior: Action?, next: Action, screen: Screen): String {
    fun actionName(action: Action) = if (action is Action.Type) "Fill field" else action.describe(screen::labelOf).take(100)
    val grid = TouchGrid.find(screen)
    val position = if (next is Action.Tap) grid?.position(next.id) else null
    val priorPosition = if (prior is Action.Tap) grid?.position(prior.id) else null
    val labels = screen.elements.asSequence().filter { it.kind != ElementKind.EDIT && it.label.isNotBlank() }
        .take(24).joinToString("\n") { it.label.take(80) }
    return "Goal: ${goal.take(300)}\nApp: ${screen.app}\nPrevious: ${prior?.let(::actionName)} ${priorPosition.orEmpty()}\nNext: ${actionName(next)} ${position.orEmpty()}\nLabels:\n$labels"
}

/** Only the planner picks a destination. Restrict completion checks to a single named page. */
private val openPage = Regex("""open ([\w ]{1,32}) and open ([\w -]{1,50})\.?""", RegexOption.IGNORE_CASE)

fun pageEvidence(goal: String, action: Action?, before: Screen?, now: Screen): String? {
    if (action !is Action.Tap || before == null || before.app != now.app || before == now ||
        now.app == UNKNOWN_APP || needsLook(now)) return null
    val match = openPage.matchEntire(goal.trim()) ?: return null
    val page = match.groupValues[2].trim()
    if (moreSteps.containsMatchIn(page) || moreSteps.containsMatchIn(match.groupValues[1]) || isRisky(page)) return null
    val tapped = before.elements.firstOrNull { it.id == action.id } ?: return null
    if (tapped.kind == ElementKind.CHECK || !tapped.label.substringBefore(" · ").equals(page, true)) return null
    val labels = now.elements.filter { it.kind != ElementKind.EDIT && it.label.isNotBlank() }.take(24)
    if (labels.size < 3 || labels.take(6).none { it.kind == ElementKind.TEXT && it.label.equals(page, true) }) return null
    return "Goal: $goal\nApp: ${now.app}\nVisible labels:\n" + labels.joinToString("\n") { it.label.take(80) }
}
