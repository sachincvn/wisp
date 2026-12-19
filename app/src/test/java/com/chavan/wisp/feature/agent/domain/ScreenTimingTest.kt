package com.chavan.wisp.feature.agent.domain

import org.junit.Assert.*
import org.junit.Test

class ScreenTimingTest {
    private val row = ScreenElement(1, ElementKind.BUTTON, "Details", 40, 70)

    @Test fun lookDoesNotWaitForAnUnrelatedChange() {
        assertEquals(0L, changeWaitMs(Action.Look()))
        assertEquals(0L, changeWaitMs(null))
        assertEquals(1_000L, changeWaitMs(Action.Tap(1)))
        assertEquals(3_000L, changeWaitMs(Action.Wait()))
    }

    @Test fun recycledOrMovedTargetsRequireAnotherRead() {
        assertFalse(row.matchesTarget(row.copy(label = "Send")))
        assertFalse(row.matchesTarget(row.copy(centerY = 90)))
        assertFalse(row.matchesTarget(row.copy(kind = ElementKind.EDIT)))
        assertFalse(row.matchesTarget(row.copy(checked = true)))
    }

    @Test fun focusingAnInputDoesNotInvalidateTyping() {
        val field = row.copy(kind = ElementKind.EDIT)
        assertTrue(field.matchesTarget(field.copy(focused = true)))
    }

    @Test fun contentAndScrollSettleSoonerThanNavigation() {
        assertEquals(1120L, quietDeadline(0, 1000, false, false))
        assertEquals(1180L, quietDeadline(0, 1000, false, true))
        assertEquals(1220L, quietDeadline(0, 1000, true, false))
    }

    @Test fun eventsCanExtendButNeverShortenAnActiveDeadline() {
        val window = quietDeadline(0, 1000, true, false)
        assertEquals(window, quietDeadline(window, 1040, false, false))
        assertEquals(1320L, quietDeadline(window, 1200, false, false))
    }

    @Test fun textEvidenceSurvivesLayoutMotionButNotChangedResults() {
        val page = Screen("app", listOf(row))
        assertTrue(page.sameContent(Screen("app", listOf(row.copy(id = 2, centerY = 140)))))
        assertFalse(page.sameContent(page.copy(app = "other")))
        assertFalse(page.sameContent(Screen("app", listOf(row.copy(label = "Error")))))
        assertFalse(page.sameContent(Screen("app", listOf(row.copy(checked = true)))))
    }

    @Test fun returnRequiresTheOriginalPageAndDistinctIntermediatePage() {
        val start = Screen("app", listOf(row, row.copy(id = 2, label = "About"), row.copy(id = 3, label = "Help")))
        val other = Screen("app", listOf(row))
        assertTrue(verifiedReturn(start, other, start))
        assertFalse(verifiedReturn(start, start, start))
        assertFalse(verifiedReturn(start, other, start.copy(app = "another")))
        assertFalse(verifiedReturn(start, other, other))
        assertFalse(verifiedReturn(other, start, other))
        assertEquals(Action.Back(finishOnReturn = "Returned"), parseActions("""{"action":"back","finishOnReturn":"Returned"}""").single())
    }

    @Test fun backAllowsOnlyMinorDisappearanceInTheSameApp() {
        val page = Screen("app", (1..9).map { row.copy(id = it, label = "item $it") })
        assertTrue(page.copy(elements = page.elements.drop(2)).sameNavigationPage(page))
        assertFalse(page.copy(elements = page.elements.drop(3)).sameNavigationPage(page))
        assertFalse(page.copy(elements = page.elements + row).sameNavigationPage(page))
        assertFalse(page.copy(app = "other").sameNavigationPage(page))
    }

    @Test fun confirmationStaysBoundToDraftRecipientAndButton() {
        val send = row.copy(label = "Send")
        val draft = row.copy(id = 2, kind = ElementKind.EDIT, label = "hello")
        val recipient = row.copy(id = 3, kind = ElementKind.TEXT, label = "Sam")
        fun chat(vararg items: ScreenElement) = Screen("chat", items.toList())
        val initial = chat(send, draft, recipient)
        assertTrue(initial.matchesApproval(chat(send, draft.copy(focused = true), recipient), send))
        assertFalse(initial.matchesApproval(chat(send, draft.copy(label = "other"), recipient), send))
        assertFalse(initial.matchesApproval(chat(send, draft, recipient.copy(label = "A")), send))
        assertFalse(initial.matchesApproval(chat(send.copy(centerX = 8), draft, recipient), send))
        assertFalse(initial.matchesApproval(initial.copy(app = "other"), send))
    }
}
