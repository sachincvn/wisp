package com.chavan.wisp.feature.agent.domain

import org.junit.Assert.assertEquals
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
    private val limits = Limits(maxReplyTokens = 100, taskTokens = 1_000, dayTokens = 5_000, maxSteps = 5)

    @Test fun allowsWithinCaps() = assertNull(checkBudget(limits, step = 0, taskUsed = 0, dayUsed = 0, nextCallEstimate = 500))
    @Test fun stopsAtStepLimit() = assertTrue(checkBudget(limits, 5, 0, 0, 10)!!.contains("5 steps"))
    @Test fun stopsBeforeTaskBudgetOverflows() = assertTrue(checkBudget(limits, 1, 600, 600, 350)!!.contains("task"))
    @Test fun stopsBeforeDayBudgetOverflows() = assertTrue(checkBudget(limits, 1, 0, 4_900, 50)!!.contains("today"))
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
        val many = Screen("x", (1..200).map { ScreenElement(it, ElementKind.TEXT, "t$it", 0, 0) })
        val text = formatScreen(many)
        assertFalse(text.contains("[151]"))
        assertTrue(text.contains("50 more not shown"))
    }

    @Test fun turnMessageKeepsOnlyRecentSteps() {
        val msg = turnMessage("goal", (1..12).map { "step $it" }, Screen("x", emptyList()))
        assertFalse(msg.contains("- step 4\n"))
        assertTrue(msg.contains("- step 5\n") && msg.contains("- step 12\n"))
    }
}
