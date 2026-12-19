package com.chavan.wisp.feature.agent.domain

import com.chavan.wisp.feature.agent.data.LlmException
import com.chavan.wisp.feature.agent.data.parseDecision
import com.chavan.wisp.feature.agent.data.searchRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class SearchCheckTest {
    private val settings = AgentSettings(provider = Provider.OPENROUTER, jevEnabled = true, jevKey = "typesafe-secret")
    private val before = Screen("video", emptyList())
    private val results = Screen("video", listOf("lofi", "Results", "LoFi radio").mapIndexed { i, label ->
        ScreenElement(i + 1, ElementKind.TEXT, label, 20, i * 20)
    })
    private fun evidence(s: AgentSettings = settings, goal: String = "Open YouTube and search for lofi",
        action: Action = Action.Type(1, "lofi", true), screen: Screen = results) =
        searchEvidence(s, goal, action, before, screen)

    @Test fun requiresDedicatedOptInCredential() {
        assertNull(evidence(settings.copy(jevEnabled = false)))
        assertNotNull(evidence(settings.copy(provider = Provider.ANTHROPIC)))
        assertNull(evidence(settings.copy(jevKey = "", apiKey = "planner-only")))
        val body = searchRequest(requireNotNull(evidence(settings.copy(apiKey = "secret")))).toString()
        assertTrue(body.contains(JEV_MODEL))
        assertFalse(body.contains("secret"))
    }

    @Test fun requiresEvidenceAndSingleGoal() {
        assertNull(evidence(goal = "search lofi then play"))
        assertNull(evidence(action = Action.Type(1, "lofi")))
        assertNull(evidence(action = Action.Type(1, "different", true)))
        assertNull(evidence(screen = results.copy(app = "other")))
        assertNull(evidence(screen = before))
    }

    private fun parse(score: String, truncated: Boolean = false) = parseDecision(Json.parseToJsonElement(
        """{"truncated":$truncated,"answers":{"complete":{"type":"noul","noul":$score}},"usage":{"input_tokens":400,"output_tokens":0,"cost":0.0000084}}"""
    ).jsonObject)

    @Test fun onlyConfidentNumericAnswersComplete() {
        assertEquals("verified", parse("0.995").text)
        for (score in listOf("null", "0.98", "1.1", "\"1\"")) {
            val reply = parse(score)
            assertEquals("uncertain", reply.text)
            assertEquals(400, reply.tokens)
            assertEquals(jevCost(400, System.currentTimeMillis()), reply.reportedCostUsd!!, 1e-10)
        }
        assertEquals("uncertain", parse("1", true).text)
    }

    @Test(expected = LlmException::class) fun missingUsageStops() {
        parseDecision(Json.parseToJsonElement("{}").jsonObject)
    }

    @Test fun credentialsAreScopedByProviderAndCustomEndpoint() {
        assertNotEquals(settings.credentialScope, AgentSettings().credentialScope)
        val custom = settings.copy(provider = Provider.CUSTOM, baseUrl = "https://example.com/")
        assertNotEquals(custom.credentialScope, custom.copy(baseUrl = "https://other.example").credentialScope)
        assertEquals(custom.credentialScope, custom.copy(baseUrl = "https://example.com").credentialScope)
    }

    @Test fun stallsRequireThreeConsecutiveUnchangedTaps() {
        val guard = StalledTaps()
        fun tap(id: Int = 1, unchanged: Boolean = true, visual: Boolean = false) =
            guard.shouldStop(Action.Tap(id), unchanged, visual)
        repeat(4) { assertFalse(tap(visual = true)) }
        repeat(2) { assertFalse(tap()) }
        assertFalse(tap(2))
        assertFalse(tap(unchanged = false))
        assertFalse(tap())
        assertFalse(tap())
        assertTrue(tap())
    }

    @Test fun verifyOnlySingleDestinationWithVisibleTitle() {
        val start = Screen("app", listOf(ScreenElement(1, ElementKind.BUTTON, "Display · brightness", 1, 1)))
        val page = Screen("app", listOf("Display", "Brightness", "Timeout").mapIndexed { i, t ->
            ScreenElement(i + 1, ElementKind.TEXT, t, 1, 1)
        })
        assertNotNull(pageEvidence("Open Settings and open Display", Action.Tap(1), start, page))
        assertNull(pageEvidence("Open Settings and open Display then go back", Action.Tap(1), start, page))
        assertNull(pageEvidence("Open Settings and open Display", Action.Tap(1), start, page.copy(app = "other")))
        assertNull(pageEvidence("Open Settings and open Display", Action.Tap(1), start, start))
    }

    @Test fun typedValuesStayOutOfGateState() {
        val input = Screen("app", listOf(ScreenElement(1, ElementKind.EDIT, "private value", 1, 1)))
        val state = decisionState("Fill form", Action.Type(1, "private value"), Action.Tap(2), input)
        assertFalse(state.contains("private value"))
    }
}
