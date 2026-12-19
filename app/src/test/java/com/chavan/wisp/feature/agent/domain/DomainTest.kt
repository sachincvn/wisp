package com.chavan.wisp.feature.agent.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionParserTest {
    @Test fun readsEveryAction() {
        assertEquals(Action.Tap(7, "open search"), parseAction("""{"action":"tap","id":7,"why":"open search"}"""))
        assertEquals(Action.Type(3, "hello"), parseAction("""{"action":"type","id":3,"text":"hello"}"""))
        assertEquals(Action.Scroll(null, Direction.UP), parseAction("""{"action":"scroll","direction":"up"}"""))
        assertEquals(Action.OpenApp("WhatsApp"), parseAction("""{"action":"open_app","name":"WhatsApp"}"""))
        assertEquals(Action.Done("All set"), parseAction("""{"action":"done","message":"All set"}"""))
        assertEquals(Action.Back(), parseAction("""{"action":"back"}"""))
    }

    @Test fun toleratesFencesAndProse() {
        assertEquals(Action.Tap(2), parseAction("Sure:\n```json\n{\"action\":\"tap\",\"id\":2}\n```"))
    }

    @Test fun scrollWithUnknownDirectionGoesDown() {
        assertEquals(Action.Scroll(4, Direction.DOWN), parseAction("""{"action":"scroll","id":4,"direction":"sideways"}"""))
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsMissingId() { parseAction("""{"action":"tap"}""") }
    @Test(expected = IllegalArgumentException::class) fun rejectsUnknownAction() { parseAction("""{"action":"fly"}""") }
    @Test(expected = IllegalArgumentException::class) fun rejectsNoJson() { parseAction("I will tap the button") }
    @Test(expected = IllegalArgumentException::class) fun rejectsBrokenJson() { parseAction("{action: tap") }
}

class CacheAndSubmitTest {
    @Test fun cachedTokensArePricedSeparately() {
        // Haiku 5.5: 1,000 cached read at 10% of $0.10/M, 200 fresh input, 50 output.
        val p = Price(0.10, 0.50)
        assertEquals(10L + 20L + 25L, p.cost(200, 50, cacheReadTokens = 1_000).toMicros())
        assertEquals(125L, p.cost(0, 0, cacheWriteTokens = 1_000).toMicros())
    }
    @Test fun parsesTypeAndSubmit() = assertEquals(
        Action.Type(3, "lofi", submit = true),
        parseAction("""{"action":"type","id":3,"text":"lofi","submit":true}"""),
    )
}

class BatchParseTest {
    @Test fun parsesUpToThreeActions() = assertEquals(
        listOf(Action.Tap(4), Action.Tap(9)),
        parseActions("""{"actions":[{"action":"tap","id":4},{"action":"tap","id":9}]}"""),
    )
    @Test fun singleActionStillWorks() = assertEquals(listOf(Action.Back()), parseActions("""{"action":"back"}"""))
    @Test fun rejectsTooMany() = bad("""{"actions":[{"action":"tap","id":1},{"action":"tap","id":2},{"action":"tap","id":3},{"action":"tap","id":4}]}""")
    @Test fun rejectsDoneInBatch() = bad("""{"actions":[{"action":"tap","id":1},{"action":"done","message":"ok"}]}""")
    @Test fun rejectsLeavingScreenBeforeTheEnd() = bad("""{"actions":[{"action":"back"},{"action":"tap","id":2}]}""")
    @Test fun allowsLeavingScreenLast() = assertEquals(2, parseActions("""{"actions":[{"action":"tap","id":2},{"action":"back"}]}""").size)
    @Test fun rejectsEmpty() = bad("""{"actions":[]}""")

    private fun bad(reply: String) {
        try { parseActions(reply); fail("expected a rejection") } catch (_: IllegalArgumentException) {}
    }
}

class LookTest {
    private fun el(id: Int, label: String = "", kind: ElementKind = ElementKind.BUTTON) = ScreenElement(id, kind, label, id * 10, id * 10)
    @Test fun boardOfBlankCellsNeedsAPicture() = assertTrue(needsLook(Screen("chrome", List(81) { el(it + 1) } + el(90, "Resign"))))
    @Test fun normalAppDoesNot() = assertFalse(needsLook(Screen("settings", List(20) { el(it + 1, "Item $it") } + List(3) { el(30 + it) })))
    @Test fun emptyScreenNeedsAPicture() = assertTrue(needsLook(Screen("x", emptyList())))
    @Test fun parsesTapByPosition() = assertEquals(Action.TapAt(120, 640), parseAction("""{"action":"tap","x":120,"y":640}"""))
    @Test fun listUsesPicturePixels() = assertTrue(formatScreen(Screen("x", listOf(ScreenElement(1, ElementKind.BUTTON, "Go", 1000, 2000))), 0.5f).contains("(500,1000)"))
    @Test fun nearestFindsTheLabelUnderAPoint() {
        val s = Screen("x", listOf(ScreenElement(1, ElementKind.BUTTON, "Resign", 700, 1800), ScreenElement(2, ElementKind.BUTTON, "", 705, 1805)))
        assertEquals("Resign", s.nearest(720, 1820)?.label)
        assertEquals(null, s.nearest(100, 100))
    }
}

class DrawTest {
    @Test fun parsesDrag() = assertEquals(
        Action.Drag(listOf(10 to 20, 30 to 40, 50 to 60)),
        parseAction("""{"action":"drag","points":[[10,20],[30,40],[50,60]]}"""),
    )
    @Test fun dragNeedsTwoPoints() {
        try { parseAction("""{"action":"drag","points":[[10,20]]}"""); fail("expected a rejection") } catch (_: IllegalArgumentException) {}
    }
    @Test fun dragKeepsAtMost50Points() =
        assertEquals(MAX_DRAG_POINTS, (parseAction("""{"action":"drag","points":[${(1..80).joinToString(",") { "[$it,$it]" }}]}""") as Action.Drag).points.size)
    @Test fun strokesCanBeBatched() = assertEquals(2, parseActions("""{"actions":[{"action":"drag","points":[[1,1],[2,2]]},{"action":"drag","points":[[3,3],[4,4]]}]}""").size)
    @Test fun lookGoesLast() {
        try { parseActions("""{"actions":[{"action":"look"},{"action":"tap","id":1}]}"""); fail("expected a rejection") } catch (_: IllegalArgumentException) {}
    }
}

class PromptRulesTest {
    @Test fun asksOnlyWhenBlocked() {
        assertTrue(SYSTEM_PROMPT.contains("Decide by yourself and keep going"))
        assertTrue(SYSTEM_PROMPT.contains("Ask only when you can't go on without the owner"))
    }
}

class AskParseTest {
    @Test fun parsesQuestionWithOptions() = assertEquals(
        Action.Ask("Which source?", listOf("Website", "Referral")),
        parseAction("""{"action":"ask","question":"Which source?","options":["Website"," Referral ",""]}"""),
    )
    @Test fun optionsAreOptional() = assertEquals(Action.Ask("Lead name?"), parseAction("""{"action":"ask","question":"Lead name?"}"""))
    @Test fun answersStayInEveryTurn() {
        val msg = turnMessage("add a lead", List(20) { "Step $it" }, Screen("app", emptyList()), listOf("Lead name? → Rahul"))
        assertTrue(msg.contains("Lead name? → Rahul"))
    }
}

class RiskyTest {
    @Test fun flagsSendingSpendingCallingDeleting() {
        listOf("Send", "Pay ₹500", "Place order", "Call Mom", "Delete chat", "Confirm payment").forEach {
            assertTrue(it, isRisky(it))
        }
    }

    @Test fun leavesOrdinaryTapsAlone() {
        listOf("Search", "Settings", "Sender info".substringBefore(" "), "Chats", "Dark mode").forEach {
            assertFalse(it, isRisky(it))
        }
    }
}

class BudgetTest {
    // $1 in / $10 out per 1M: a 1,000-token prompt plus a 100-token reply costs $0.002 = 2,000 micros.
    private val price = Price(1.0, 10.0)
    private val limits = Limits(maxReplyTokens = 100, taskMicros = 10_000, dayMicros = 50_000, maxSteps = 5)

    @Test fun allowsWithinCaps() = assertNull(checkBudget(limits, price, step = 0, taskMicros = 0, dayMicros = 0, nextInputTokens = 1_000))
    @Test fun stopsAtStepLimit() = assertTrue(checkBudget(limits, price, 5, 0, 0, 10)!!.contains("5 steps"))
    @Test fun stopsBeforeTaskCapOverflows() = assertTrue(checkBudget(limits, price, 1, 8_500, 8_500, 1_000)!!.contains("$0.010"))
    @Test fun stopsBeforeDayCapOverflows() = assertTrue(checkBudget(limits, price, 1, 0, 49_000, 1_000)!!.contains("today"))
    @Test fun refusesUnpricedModel() = assertTrue(checkBudget(limits, null, 0, 0, 0, 10)!!.contains("price"))
    @Test fun freeLocalModelNeverHitsMoneyCaps() = assertNull(checkBudget(limits, Price(0.0, 0.0), 4, 10_000, 50_000, 100_000))
    @Test fun costUsesRealInputAndOutputTokens() = assertEquals(2_000L, price.cost(1_000, 100).toMicros())
    @Test fun knowsAnthropicPrices() = assertEquals(Price(4.0, 20.0, cacheReadFactor = 0.05), builtInPrice("claude-opus-5-5"))
}

class ScreenFormatTest {
    @Test fun listsElementsCompactly() {
        val screen = Screen(
            "com.whatsapp",
            listOf(
                ScreenElement(1, ElementKind.BUTTON, "Search", 540, 120),
                ScreenElement(2, ElementKind.EDIT, "Say \"hi\"", 540, 220, focused = true),
                ScreenElement(3, ElementKind.CHECK, "Dark mode", 900, 400, checked = true),
                ScreenElement(4, ElementKind.TEXT, "Chats", 100, 300),
            ),
        )
        assertEquals(
            """
            App: com.whatsapp
            [1] button "Search" (540,120)
            [2] edit "Say 'hi'" focused (540,220)
            [3] check "Dark mode" on (900,400)
            [4] text "Chats"
            """.trimIndent() + "\n",
            formatScreen(screen),
        )
    }

    @Test fun capsElementCount() {
        val many = Screen("x", (1..MAX_ELEMENTS + 50).map { ScreenElement(it, ElementKind.TEXT, "t$it", 0, 0) })
        val text = formatScreen(many)
        assertFalse(text.contains("[${MAX_ELEMENTS + 1}]"))
        assertTrue(text.contains("50 more not shown"))
    }

    @Test fun turnMessageKeepsOnlyRecentSteps() {
        val msg = turnMessage("goal", (1..12).map { "step $it" }, Screen("x", emptyList()))
        assertFalse(msg.contains("- step 4\n"))
        assertTrue(msg.contains("- step 5\n") && msg.contains("- step 12\n"))
    }
}

class InstantTest {
    @Test fun opensAppAlone() = assertEquals(Instant(Action.OpenApp("YouTube"), null), instantCommand("Open YouTube"))
    @Test fun opensAppThenLeavesRestToModel() =
        assertEquals(Instant(Action.OpenApp("Settings"), "turn on dark mode"), instantCommand("Open Settings and turn on dark mode"))
    @Test fun dropsTheAndAppWords() = assertEquals(Action.OpenApp("Play Store"), instantCommand("launch the Play Store app")?.action)
    @Test fun simpleCommands() {
        assertEquals(Action.Back(), instantCommand("go back")?.action)
        assertEquals(Action.Home(), instantCommand("Home.")?.action)
        assertEquals(Action.Scroll(null, Direction.DOWN), instantCommand("scroll down")?.action)
    }
    @Test fun leavesEverythingElseToModel() {
        assertNull(instantCommand("set a timer for 5 minutes"))
        assertNull(instantCommand("open the latest photo my sister sent me"))
    }
}

class DriftTest {
    private val detours = setOf("launcher", "com.android.systemui")

    @Test fun noTaskAppYet() = assertEquals(Drift.NONE, drift(null, "launcher", null, detours))
    @Test fun sameApp() = assertEquals(Drift.NONE, drift("youtube", "youtube", Action.Tap(1), detours))
    @Test fun homeScreenPoppedUpIsUndone() = assertEquals(Drift.RETURN, drift("youtube", "launcher", Action.Tap(1), detours))
    @Test fun shadeIsUndoneEvenAfterBack() = assertEquals(Drift.RETURN, drift("youtube", "com.android.systemui", Action.Back(), detours))
    @Test fun ownMovesAreNotDrift() {
        assertEquals(Drift.NONE, drift("youtube", "launcher", Action.Home(), detours))
        assertEquals(Drift.NONE, drift("settings", "chrome", Action.OpenApp("Chrome"), detours))
        assertEquals(Drift.NONE, drift("chrome", "gmail", Action.Back(), detours))
    }
    @Test fun otherAppAfterTapIsLeftToModel() = assertEquals(Drift.HINT, drift("leadrat", "chrome", Action.Tap(4), detours))
}

