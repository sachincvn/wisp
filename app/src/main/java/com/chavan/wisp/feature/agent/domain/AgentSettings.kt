package com.chavan.wisp.feature.agent.domain

enum class Provider(val label: String, val baseUrl: String, val models: List<String>) {
    ANTHROPIC("Anthropic", "https://api.anthropic.com/v1", listOf("claude-opus-5-5", "claude-sonnet-5-5", "claude-haiku-5-5")),
    OPENAI("OpenAI", "https://api.openai.com/v1", listOf("gpt-4.1-mini", "gpt-4.1")),
    GEMINI("Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", listOf("gemini-2.5-flash", "gemini-2.5-pro")),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1", listOf("anthropic/claude-haiku-5.5", "openai/gpt-4.1-mini")),
    CUSTOM("Custom", "http://10.0.2.2:11434/v1", emptyList());

    val defaultModel: String get() = models.firstOrNull().orEmpty()
}

data class Limits(
    val maxReplyTokens: Int = 1_024,
    val taskMicros: Long = 250_000,
    val dayMicros: Long = 2_000_000,
    val maxSteps: Int = 25,
)

data class AgentSettings(
    val provider: Provider = Provider.ANTHROPIC,
    val model: String = "",
    val baseUrl: String = "",
    val apiKey: String = "",
    val customPrice: Price? = null,
    val limits: Limits = Limits(),
    val jevEnabled: Boolean = false,
    val jevKey: String = "",
) {
    val useJev: Boolean get() = jevEnabled && jevKey.isNotBlank()
    val price: Price? get() = customPrice ?: builtInPrice(effectiveModel)
    val effectiveModel: String get() = model.ifBlank { provider.defaultModel }
    val effectiveBaseUrl: String get() = if (provider == Provider.CUSTOM) baseUrl.ifBlank { provider.baseUrl }.trimEnd('/') else provider.baseUrl
    val credentialScope: String get() = if (provider == Provider.CUSTOM) "CUSTOM:$effectiveBaseUrl" else provider.name
    val isReady: Boolean get() = apiKey.isNotBlank() && effectiveModel.isNotBlank()
}
