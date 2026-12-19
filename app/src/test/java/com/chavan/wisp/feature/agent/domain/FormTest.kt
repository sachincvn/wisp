package com.chavan.wisp.feature.agent.domain

import org.junit.Assert.*
import org.junit.Test

class FormTest {
    @Test fun verifyActualText() {
        assertFalse(fieldMatches("Demo", "", false))
        assertFalse(fieldMatches("Demo", null, false))
        assertFalse(fieldMatches("Demo", "Name *", false))
        assertTrue(fieldMatches("Demo", "Demo", false))
        assertFalse(fieldMatches("12345", "123-45", false))
        assertTrue(fieldMatches("+1 5550100", "+1 (555) 0100", true))
        assertFalse(fieldMatches("5550100", "5550101", true))
    }

    @Test fun recognizeCommitControls() {
        assertTrue(isFormSave("Save & finish"))
        assertTrue(isFormSave("SAVE AND CLOSE"))
        assertTrue(isFormSave("Create lead"))
        assertFalse(isFormSave("Saved leads"))
        assertFalse(isFormSave("Save and send"))
    }

    private fun page(vararg labels: String) = Screen("form", labels.mapIndexed { i, text ->
        ScreenElement(i, ElementKind.TEXT, text, 50, 50)
    })

    @Test fun requireNewSameAppEvidence() {
        val original = page("Name", "Phone")
        val saved = page("Lead saved successfully")
        assertEquals(SaveStatus.SAVED, saveStatus(original, saved))
        assertEquals(SaveStatus.UNKNOWN, saveStatus(saved, saved))
        assertEquals(SaveStatus.UNKNOWN, saveStatus(original, page()))
        assertEquals(SaveStatus.UNKNOWN, saveStatus(original, saved.copy(app = "other")))
        assertEquals(SaveStatus.INVALID, saveStatus(original, page("Invalid phone number")))
        assertEquals(SaveStatus.INVALID, saveStatus(original, page("Not saved")))
        assertEquals(SaveStatus.INVALID, saveStatus(original, page("Saved", "Name is required")))
    }
}
