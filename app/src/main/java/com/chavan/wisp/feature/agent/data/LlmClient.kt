package com.chavan.wisp.feature.agent.data

import com.chavan.wisp.feature.agent.domain.AgentSettings
import com.chavan.wisp.feature.agent.domain.Provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** [reportedCostUsd] is the provider's own charge when it returns one (OpenRouter). */
data class LlmReply(val text: String, val inputTokens: Int, val outputTokens: Int, val reportedCostUsd: Double? = null) {
    val tokens: Int get() = inputTokens + outputTokens
}

class LlmException(message: String) : IOException(message)

object LlmClient {
    private const val ANTHROPIC_VERSION = "2026-10-21"
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun complete(settings: AgentSettings, system: String, user: String): LlmReply = withContext(Dispatchers.IO) {
        if (settings.provider == Provider.ANTHROPIC) anthropic(settings, system, user) else openAiCompatible(settings, system, user)
    }

    private fun anthropic(s: AgentSettings, system: String, user: String): LlmReply {
        val model = s.effectiveModel
        val withFallback = model in refusalFallbackModels
        val body = buildJsonObject {
            put("model", model)
            put("max_tokens", s.limits.maxReplyTokens)
            put("system", system)
            putJsonArray("messages") { addJsonObject { put("role", "user"); put("content", user) } }
            // Low effort keeps thinking short: a phone step needs a quick pick, not deep reasoning.
            if (supportsEffort(model)) putJsonObject("output_config") { put("effort", "low") }
            if (withFallback) put("fallbacks", "default")
        }
        val headers = buildMap {
            put("x-api-key", s.apiKey)
            put("anthropic-version", ANTHROPIC_VERSION)
            if (withFallback) put("anthropic-beta", "server-side-fallback-2026-07-01")
        }
        val res = post("${s.effectiveBaseUrl}/messages", headers, body)
        if (res["stop_reason"]?.jsonPrimitive?.contentOrNull == "refusal") throw LlmException("the model declined this request")
        val text = res["content"]?.jsonArray.orEmpty()
            .map { it.jsonObject }
            .filter { it["type"]?.jsonPrimitive?.contentOrNull == "text" }
            .joinToString("") { it["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }
        val usage = res["usage"]?.jsonObject
        val input = usage.int("input_tokens") + usage.int("cache_creation_input_tokens") + usage.int("cache_read_input_tokens")
        return LlmReply(text, input, usage.int("output_tokens"))
    }

    private fun openAiCompatible(s: AgentSettings, system: String, user: String): LlmReply {
        val body = buildJsonObject {
            put("model", s.effectiveModel)
            // OpenAI's own API replaced max_tokens; Gemini, OpenRouter and local servers still take it.
            put(if (s.provider == Provider.OPENAI) "max_completion_tokens" else "max_tokens", s.limits.maxReplyTokens)
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", system) }
                addJsonObject { put("role", "user"); put("content", user) }
            }
            if (s.provider == Provider.OPENROUTER) putJsonObject("usage") { put("include", true) }
        }
        val res = post("${s.effectiveBaseUrl}/chat/completions", mapOf("Authorization" to "Bearer ${s.apiKey}"), body)
        val text = res["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
        val usage = res["usage"]?.jsonObject
        val cost = usage?.get("cost")?.jsonPrimitive?.doubleOrNull
        return LlmReply(text, usage.int("prompt_tokens"), usage.int("completion_tokens"), cost)
    }

    private fun post(url: String, headers: Map<String, String>, body: JsonObject): JsonObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 60_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw LlmException("HTTP $code: ${errorMessage(text)}")
            return json.parseToJsonElement(text).jsonObject
        } finally {
            conn.disconnect()
        }
    }

    private fun errorMessage(body: String): String = runCatching {
        val err = json.parseToJsonElement(body).jsonObject["error"]
        (err as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull ?: err?.jsonPrimitive?.contentOrNull
    }.getOrNull() ?: body.take(200)

    private fun JsonObject?.int(key: String): Int = this?.get(key)?.jsonPrimitive?.intOrNull ?: 0

    // shortcut: model-name lists for optional request fields; replace with a Models API lookup if users hit 400s on new models.
    private val refusalFallbackModels = setOf("claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5", "claude-fable-5-2", "claude-fable-5-1")
    private fun supportsEffort(model: String) =
        model.startsWith("claude-") && listOf("haiku-4", "sonnet-4-5", "-3-", "3-5", "3-7").none { it in model }
}

private fun <T> List<T>?.orEmpty(): List<T> = this ?: emptyList()
