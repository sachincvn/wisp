package com.chavan.wisp.feature.agent.data

import kotlinx.serialization.json.*
import java.io.BufferedReader

/** The root object, never an inner action, is the dispatch boundary. */
internal class ActionStream(private val ready: (String) -> Unit) {
    private val text = StringBuilder()
    private var depth = 0
    private var quoted = false
    private var escaped = false
    private var complete: String? = null
    private var started = false

    fun append(fragment: String) {
        if (complete != null) return
        for (c in fragment) {
            if (!started && c != '{') continue
            started = true
            text.append(c)
            when {
                escaped -> escaped = false
                quoted && c == '\\' -> escaped = true
                c == '"' -> quoted = !quoted
                quoted -> Unit
                c == '{' -> depth++
                c == '}' && --depth == 0 -> {
                    complete = text.toString()
                    ready(text.toString())
                    return
                }
            }
        }
    }

    /** Normalize completed SSE responses into the same billing shape as non-streamed replies. */
    fun read(reader: BufferedReader, anthropic: Boolean): JsonObject {
        val usage = mutableMapOf<String, JsonElement>()
        var stop: String? = null
        var ended = false
        val data = mutableListOf<String>()
        while (true) {
            val line = reader.readLine() ?: break
            if (line.startsWith("data:")) data.add(line.substringAfter(':').trimStart())
            if (line.isNotEmpty() || data.isEmpty()) continue
            val payload = data.joinToString("\n")
            data.clear()
            if (payload == "[DONE]") { ended = true; break }
            val event = Json.parseToJsonElement(payload).jsonObject
            if ("error" in event) throw LlmException("The provider interrupted the stream.")
            (event["usage"] as? JsonObject)?.let { usage.putAll(it) }
            if (anthropic) {
                val delta = event["delta"] as? JsonObject
                when (event["type"]?.jsonPrimitive?.content) {
                    "message_start" -> event["message"]?.jsonObject?.get("usage")?.jsonObject?.let { usage.putAll(it) }
                    "content_block_delta" -> if (delta?.get("type")?.jsonPrimitive?.content == "text_delta")
                        append(delta["text"]!!.jsonPrimitive.content)
                    "message_delta" -> stop = delta?.get("stop_reason")?.jsonPrimitive?.contentOrNull
                    "message_stop" -> { ended = true; break }
                }
            } else {
                val choice = event["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                choice?.get("delta")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull?.let(::append)
                choice?.get("finish_reason")?.jsonPrimitive?.contentOrNull?.let { stop = it }
            }
        }
        val input = usage[if (anthropic) "input_tokens" else "prompt_tokens"]?.jsonPrimitive?.intOrNull
        val output = usage[if (anthropic) "output_tokens" else "completion_tokens"]?.jsonPrimitive?.intOrNull
        if (!ended || stop == null || input == null || input < 0 || output == null || output < 0)
            throw LlmException("Incomplete model stream or usage. Check the screen before trying again.")
        val answer = complete.orEmpty()
        return buildJsonObject {
            put("usage", JsonObject(usage))
            put("stop_reason", stop)
            if (anthropic) putJsonArray("content") {
                addJsonObject { put("type", "text"); put("text", answer) }
            } else putJsonArray("choices") {
                addJsonObject { putJsonObject("message") { put("content", answer) } }
            }
        }
    }
}
