package com.chavan.wisp.feature.agent.domain

fun checkBudget(limits: Limits, step: Int, taskUsed: Int, dayUsed: Int, nextCallEstimate: Int): String? {
    val nextCall = nextCallEstimate + limits.maxReplyTokens
    return when {
        step >= limits.maxSteps -> "reached the limit of ${limits.maxSteps} steps"
        taskUsed + nextCall > limits.taskTokens -> "this task used its budget of ${limits.taskTokens} tokens"
        dayUsed + nextCall > limits.dayTokens -> "today's budget of ${limits.dayTokens} tokens is used up"
        else -> null
    }
}
