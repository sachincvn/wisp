package com.chavan.wisp.feature.agent.domain

data class Price(val inputPerMillion: Double, val outputPerMillion: Double) {
    fun cost(inputTokens: Int, outputTokens: Int): Double =
        (inputTokens * inputPerMillion + outputTokens * outputPerMillion) / 1_000_000
}

// shortcut: Anthropic list prices as of Nov 2026 (Haiku 5.5's rate for prompts under 100K, which every Wisp step is); other providers' prices are set by the user in Settings until we read a pricing API.
private val knownPrices = mapOf(
    "claude-fable-5-2" to Price(8.0, 40.0),
    "claude-opus-5-5" to Price(4.0, 20.0),
    "claude-opus-5" to Price(5.0, 25.0),
    "claude-sonnet-5-5" to Price(2.0, 10.0),
    "claude-sonnet-5" to Price(2.0, 10.0),
    "claude-haiku-5-5" to Price(0.10, 0.50),
    "claude-haiku-4-5" to Price(1.0, 5.0),
)

fun builtInPrice(model: String): Price? = knownPrices[model]

const val MICROS_PER_USD = 1_000_000L

fun Double.toMicros(): Long = Math.round(this * MICROS_PER_USD)
fun Long.toUsd(): Double = this.toDouble() / MICROS_PER_USD
