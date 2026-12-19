package com.chavan.wisp.feature.agent.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PrepareBatchTest {
    private val field = ScreenElement(1, ElementKind.EDIT, "Search", 10, 10)
    private val screen = Screen("app", listOf(field))
    private val type = Action.Type(1, "test")
    private val pair = listOf(Action.Tap(1), type)

    @Test fun typingAlreadyFocusesField() {
        assertEquals(listOf(type), prepareBatch(pair, screen))
    }

    @Test fun neverRemoveRiskyOrUnrelatedTaps() {
        for (element in listOf(field.copy(label = "Send"), field.copy(id = 2), field.copy(kind = ElementKind.BUTTON))) {
            assertEquals(pair, prepareBatch(pair, Screen("app", listOf(element))))
        }
    }

    @Test fun navigationEndsBatch() {
        for (action in listOf(type.copy(submit = true), Action.Scroll(1, Direction.DOWN))) {
            assertEquals(listOf(action), prepareBatch(listOf(action, Action.Tap(2)), screen))
        }
        val fill = listOf(type, Action.Tap(2))
        assertEquals(fill, prepareBatch(fill, screen))
    }
}
