package com.chavan.wisp.feature.agent.data

import com.chavan.wisp.feature.agent.domain.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ActionStreamTest {
    private fun String.events() = lineSequence().filter { it.isNotBlank() }
        .joinToString("") { "data: ${it.trim()}\n\n" }.reader().buffered()

    @Test fun nestedObjectAndEscapedQuotesNeverTriggerPartialDispatch() {
        val actions = mutableListOf<String>()
        val stream = ActionStream { actions.add(it) }
        val root = """{"actions":[{"action":"tap","id":1,"why":"quoted \" }"},{"action":"back"}]}"""
        root.dropLast(1).forEach { stream.append(it.toString()) }
        assertTrue(actions.isEmpty())
        stream.append("}")
        stream.append(root)
        assertEquals(listOf(root), actions)
        assertEquals(2, parseActions(actions.single()).size)
    }

    @Test fun claudeEmitsBeforeTrailerAndMergesCacheUsage() {
        val ready = mutableListOf<String>()
        val result = ActionStream { ready.add(it) }.read("""
            {"type":"message_start","message":{"usage":{"input_tokens":58,"cache_read_input_tokens":110,"output_tokens":1}}}
            {"type":"content_block_delta","delta":{"type":"thinking_delta","thinking":"{}"}}
            {"type":"content_block_delta","delta":{"type":"text_delta","text":"{\"action\":"}}
            {"type":"content_block_delta","delta":{"type":"text_delta","text":"\"back\"}"}}
            {"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":22}}
            {"type":"message_stop"}
        """.events(), true)
        assertEquals(Action.Back(), parseActions(ready.single()).single())
        val usage = result["usage"]!!.jsonObject
        assertEquals("58", usage["input_tokens"].toString())
        assertEquals("110", usage["cache_read_input_tokens"].toString())
        assertEquals("22", usage["output_tokens"].toString())
    }

    @Test fun compatibleUsageArrivesAfterFinish() {
        val result = ActionStream {}.read("""
            {"choices":[{"delta":{"content":"{\"action\":\"home\"}"},"finish_reason":null}]}
            {"choices":[{"delta":{},"finish_reason":"stop"}]}
            {"choices":[],"usage":{"prompt_tokens":100,"completion_tokens":6,"cost":0.01}}
            [DONE]
        """.events(), false)
        assertEquals("0.01", result["usage"]!!.jsonObject["cost"].toString())
    }

    @Test fun incompleteTrailerNeverReplays() {
        var count = 0
        try {
            ActionStream { count++ }.read("""
                {"choices":[{"delta":{"content":"{\"action\":\"home\"}"},"finish_reason":"stop"}]}
                [DONE]
            """.events(), false)
            fail("missing billing data")
        } catch (_: LlmException) { assertEquals(1, count) }
    }

    @Test fun directJevRequiresConfidenceAcrossTheWholeBatch() {
        fun outcome(risk: Double, done: Double, replan: Double): String {
            val response = Json.parseToJsonElement("""{"answers":{"risk":{"type":"noul","noul":$risk},"step_done":{"type":"noul","noul":$done},"needs_replan":{"type":"noul","noul":$replan}},"usage":{"input_tokens":120,"output_tokens":50}}""").jsonObject
            return parseDecision(response, gateRequest("evidence", true)["questions"]!!.jsonObject.keys).text
        }
        assertEquals("continue", outcome(0.001, 0.99, 0.01))
        assertEquals("continue", outcome(0.05, 0.99, 0.01))
        assertEquals("confirm", outcome(0.10, 0.99, 0.01))
        assertEquals("confirm", outcome(0.5, 0.99, 0.01))
        assertEquals("replan", outcome(0.001, 0.7, 0.01))
        assertEquals("replan", outcome(0.001, 0.99, 0.9))
    }

    @Test fun pricesChangeAtUtcBoundary() {
        assertEquals(0.021, jevCost(1_000_000, 1798761599999L), 1e-9)
        assertEquals(0.042, jevCost(1_000_000, 1798761600000L), 1e-9)
    }
}
