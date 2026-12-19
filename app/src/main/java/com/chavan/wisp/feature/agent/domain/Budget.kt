package com.chavan.wisp.feature.agent.domain

/** Why a task must stop before the next model call, or null when it may go on. Costs are in micro-dollars. */
fun checkBudget(
    limits: Limits,
    price: Price?,
    step: Int,
    taskMicros: Long,
    dayMicros: Long,
    nextInputTokens: Int,
): String? {
    if (step >= limits.maxSteps) return "reached the limit of ${limits.maxSteps} steps"
    price ?: return "this model has no price yet: set it in Settings so Wisp can keep to your spending limit"
    val next = price.cost(nextInputTokens, limits.maxReplyTokens).toMicros()
    return when {
        taskMicros + next > limits.taskMicros -> "this task reached its limit of ${usd(limits.taskMicros)}"
        dayMicros + next > limits.dayMicros -> "today's limit of ${usd(limits.dayMicros)} is used up"
        else -> null
    }
}

fun usd(micros: Long): String = "$" + String.format(java.util.Locale.US, if (micros < 10 * MICROS_PER_USD / 100) "%.3f" else "%.2f", micros.toUsd())
