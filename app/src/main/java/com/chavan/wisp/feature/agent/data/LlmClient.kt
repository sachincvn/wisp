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
import java.net.UnknownHostException

/** [inputTokens] excludes cached input, which is counted separately. [reportedCostUsd] is the provider's own charge when it returns one (OpenRouter). */
data class LlmReply(
    val text: String,
    val inputTokens: Int,
    val outputTokens: Int,
    val reportedCostUsd: Double? = null,
    val cacheWriteTokens: Int = 0,
    val cacheReadTokens: Int = 0,
) {
    val tokens: Int get() = inputTokens + outputTokens + cacheWriteTokens + cacheReadTokens
}

class LlmException(message: String) : IOException(message)

object LlmClient {
    private const val ANTHROPIC_VERSION = "2026-10-21"
    private const val MAX_RETRIES = 2
    private const val MAX_WAIT_MS = 4_000L
    private val json = Json { ignoreUnknownKeys = true }

    /** [jpeg] is an optional base64 JPEG screenshot sent with the text. */
    suspend fun complete(settings: AgentSettings, system: String, user: String, jpeg: String? = null): LlmReply = withContext(Dispatchers.IO) {
        if (settings.provider == Provider.ANTHROPIC) anthropic(settings, system, user, jpeg) else openAiCompatible(settings, system, user, jpeg)
    }

    private fun anthropic(s: AgentSettings, system: String, user: String, jpeg: String?): LlmReply {
        val model = s.effectiveModel
        val withFallback = model in refusalFallbackModels
        val body = buildJsonObject {
            put("model", model)
            put("max_tokens", s.limits.maxReplyTokens)
            // The system prompt is the same every step, so it is cached: later steps read it at a fraction of the price.
            putJsonArray("system") {
                addJsonObject {
                    put("type", "text")
                    put("text", system)
                    putJsonObject("cache_control") { put("type", "ephemeral") }
                }
            }
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        if (jpeg != null) addJsonObject {
                            put("type", "image")
                            putJsonObject("source") { put("type", "base64"); put("media_type", "image/jpeg"); put("data", jpeg) }
                        }
                        addJsonObject { put("type", "text"); put("text", user) }
                    }
                }
            }
            // Low effort keeps thinking short: a phone step needs a quick pick, not deep reasoning.
            if (supportsEffort(model)) putJsonObject("output_config") { put("effort", "low") }
            // Thinking off where the model allows it: on Haiku it ran 200–1000 tokens a step, cost 1–2 s and cut replies off.
            thinkingOff[model]?.let { putJsonObject("thinking") { put("type", it) } }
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
        return LlmReply(
            text, usage.int("input_tokens"), usage.int("output_tokens"),
            cacheWriteTokens = usage.int("cache_creation_input_tokens"), cacheReadTokens = usage.int("cache_read_input_tokens"),
        )
    }

    private fun openAiCompatible(s: AgentSettings, system: String, user: String, jpeg: String?): LlmReply {
        val body = buildJsonObject {
            put("model", s.effectiveModel)
            // OpenAI's own API replaced max_tokens; Gemini, OpenRouter and local servers still take it.
            put(if (s.provider == Provider.OPENAI) "max_completion_tokens" else "max_tokens", s.limits.maxReplyTokens)
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", system) }
                addJsonObject {
                    put("role", "user")
                    if (jpeg == null) put("content", user) else putJsonArray("content") {
                        addJsonObject { put("type", "text"); put("text", user) }
                        addJsonObject {
                            put("type", "image_url")
                            putJsonObject("image_url") { put("url", "data:image/jpeg;base64,$jpeg") }
                        }
                    }
                }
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

    /** Retries what is usually temporary (rate limits, overload, dropped connections) a few times before giving up. */
    private fun post(url: String, headers: Map<String, String>, body: JsonObject): JsonObject {
        var attempt = 0
        while (true) {
            try {
                return postOnce(url, headers, body)
            } catch (e: Retryable) {
                if (++attempt > MAX_RETRIES) throw LlmException(e.message ?: "the service is busy")
                Thread.sleep(e.waitMs ?: (500L shl (attempt - 1)))
            } catch (e: UnknownHostException) {
                throw LlmException("no internet connection")
            } catch (e: IOException) {
                if (e is LlmException || ++attempt > MAX_RETRIES) throw if (e is LlmException) e else LlmException("network error: ${e.message}")
                Thread.sleep(500L shl (attempt - 1))
            }
        }
    }

    private class Retryable(message: String, val waitMs: Long?) : Exception(message)

    private fun postOnce(url: String, headers: Map<String, String>, body: JsonObject): JsonObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 60_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        // No disconnect(): reading the body to the end lets HttpURLConnection reuse the socket, so later steps skip the TLS handshake.
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code == 429 || code == 408 || code == 529 || code in 500..599) {
            val wait = conn.getHeaderField("retry-after")?.toDoubleOrNull()?.let { (it * 1000).toLong().coerceAtMost(MAX_WAIT_MS) }
            throw Retryable("HTTP $code: ${errorMessage(text)}", wait)
        }
        if (code !in 200..299) throw LlmException("HTTP $code: ${errorMessage(text)}")
        return json.parseToJsonElement(text).jsonObject
    }

    private fun errorMessage(body: String): String = runCatching {
        val err = json.parseToJsonElement(body).jsonObject["error"]
        (err as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull ?: err?.jsonPrimitive?.contentOrNull
    }.getOrNull() ?: body.take(200)

    private fun JsonObject?.int(key: String): Int = this?.get(key)?.jsonPrimitive?.intOrNull ?: 0

    // shortcut: model-name lists for optional request fields; replace with a Models API lookup if users hit 400s on new models.
    // shortcut: models known to accept thinking off at effort low; Opus 5.5 and Fable can't turn it off. Extend as models ship.
    private val thinkingOff = mapOf(
        "claude-haiku-5-5" to "disabled", "claude-sonnet-5" to "disabled", "claude-opus-5" to "disabled",
        "claude-sonnet-5-5" to "between_tools",
    )
    private val refusalFallbackModels = setOf("claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5", "claude-fable-5-2", "claude-fable-5-1")
    private fun supportsEffort(model: String) =
        model.startsWith("claude-") && listOf("haiku-4", "sonnet-4-5", "-3-", "3-5", "3-7").none { it in model }
}

private fun <T> List<T>?.orEmpty(): List<T> = this ?: emptyList()
