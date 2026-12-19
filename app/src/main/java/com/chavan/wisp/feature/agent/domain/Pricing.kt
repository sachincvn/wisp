package com.chavan.wisp.feature.agent.domain

/** Cached input is billed at [cacheReadFactor] × the input price when read and 1.25× when written (5-minute cache). */
data class Price(val inputPerMillion: Double, val outputPerMillion: Double, val cacheReadFactor: Double = 0.1) {
    fun cost(inputTokens: Int, outputTokens: Int, cacheWriteTokens: Int = 0, cacheReadTokens: Int = 0): Double =
        (inputTokens * inputPerMillion + outputTokens * outputPerMillion +
            cacheWriteTokens * inputPerMillion * CACHE_WRITE_FACTOR + cacheReadTokens * inputPerMillion * cacheReadFactor) / 1_000_000
}

const val CACHE_WRITE_FACTOR = 1.25

// shortcut: Anthropic list prices as of Nov 2026 (Haiku 5.5's rate for prompts under 100K, which every Wisp step is); other providers' prices are set by the user in Settings until we read a pricing API.
private val knownPrices = mapOf(
    "claude-fable-5-2" to Price(8.0, 40.0, cacheReadFactor = 0.025),
    "claude-opus-5-5" to Price(4.0, 20.0, cacheReadFactor = 0.05),
    "claude-opus-5" to Price(5.0, 25.0),
    "claude-sonnet-5-5" to Price(2.0, 10.0, cacheReadFactor = 0.05),
    "claude-sonnet-5" to Price(2.0, 10.0),
    "claude-haiku-5-5" to Price(0.10, 0.50),
    "claude-haiku-4-5" to Price(1.0, 5.0),
)

fun builtInPrice(model: String): Price? = knownPrices[model]

const val MICROS_PER_USD = 1_000_000L

fun Double.toMicros(): Long = Math.round(this * MICROS_PER_USD)
fun Long.toUsd(): Double = this.toDouble() / MICROS_PER_USD
