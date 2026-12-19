package com.chavan.wisp.feature.agent.domain

private val phoneCharacters = Regex("""[+\d(). -]+""")

/** Ignore display punctuation only for phone inputs, never for names, amounts or IDs. */
fun fieldMatches(expected: String, actual: String?, phone: Boolean): Boolean {
    if (actual == null) return false
    if (expected == actual) return true
    if (!phone || !expected.matches(phoneCharacters) || !actual.matches(phoneCharacters)) return false
    val digits = expected.filter(Char::isDigit)
    return digits.isNotEmpty() && digits == actual.filter(Char::isDigit)
}

private val saveLabel = Regex("""(?:save(?:\s*(?:&|and)\s*(?:finish|close|exit|continue|next|new)| changes| draft| lead)?|submit(?: form)?|create(?: lead| contact| record)?|add lead|update(?: lead| contact| record)?)""", RegexOption.IGNORE_CASE)
private val validation = Regex("""\b(required field|field is required|is required|please enter|invalid|already exists|could not save|couldn't save|failed to save|not saved|unable to save|save failed|duplicate lead)\b""", RegexOption.IGNORE_CASE)
private val receipt = Regex("""^(?:(?:lead|contact|record|changes|form|data)\s+)?(?:has been )?(?:successfully )?(?:saved|created|added|updated|submitted)(?: successfully)?[.!]?$""", RegexOption.IGNORE_CASE)

fun isFormSave(label: String?) = label != null && saveLabel.matches(label.trim())

enum class SaveStatus { SAVED, INVALID, UNKNOWN }

fun saveStatus(before: Screen, after: Screen): SaveStatus {
    if (before.app != after.app) return SaveStatus.UNKNOWN
    fun messages(screen: Screen) = screen.elements.filter { it.kind == ElementKind.TEXT }.map { it.label.trim() }
    val fresh = messages(after) - messages(before).toSet()
    return when {
        fresh.any(validation::containsMatchIn) -> SaveStatus.INVALID
        fresh.any(receipt::matches) -> SaveStatus.SAVED
        else -> SaveStatus.UNKNOWN
    }
}
