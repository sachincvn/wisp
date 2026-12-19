package com.chavan.wisp.feature.agent.domain

enum class Drift { NONE, RETURN, HINT }

const val MAX_RETURNS = 3

/**
 * Did the task's app get replaced by a screen the agent didn't open? [detours] are screens that are never the task
 * (home screen, notification shade, Wisp's own app): those are undone at once. Any other app may be intended
 * (a link opening the browser), so the model is told and decides.
 */
fun drift(taskApp: String?, screenApp: String, lastAction: Action?, detours: Set<String>): Drift = when {
    taskApp == null || screenApp == taskApp || screenApp == UNKNOWN_APP -> Drift.NONE
    lastAction is Action.OpenApp || lastAction is Action.Home -> Drift.NONE
    screenApp in detours -> Drift.RETURN
    lastAction is Action.Back -> Drift.NONE
    else -> Drift.HINT
}

const val UNKNOWN_APP = "unknown"
