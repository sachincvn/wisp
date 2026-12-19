package com.chavan.wisp.feature.agent.domain

import org.junit.Assert.*
import org.junit.Test

class VisualScreenTest {
    private val board = Screen("board", (0 until 81).map {
        ScreenElement(it + 1, ElementKind.BUTTON, "", (it % 9) * 80 + 40, (it / 9) * 80 + 200)
    }.reversed() + ScreenElement(82, ElementKind.BUTTON, "Resign", 200, 950))

    @Test fun preservesOriginalIdsAndScaledPositions() {
        val grid = requireNotNull(TouchGrid.find(board))
        val compact = formatScreen(board, 0.5f, grid)
        assertTrue(compact.contains("y=100 ids: 1 2 3 4 5 6 7 8 9"))
        assertTrue(compact.contains("Column x: 20 60 100"))
        assertTrue(compact.contains("[82] button"))
        assertEquals(81, grid.ids.size)
        assertTrue(compact.length < formatScreen(board).length / 2)
        assertTrue(decisionState("Move", null, Action.Tap(81), board).contains("row 9, column 9"))
        assertTrue(isRisky("Resign"))
    }

    @Test fun leaveIrregularControlsAlone() {
        assertNull(TouchGrid.find(board.copy(elements = board.elements.map { it.copy(centerX = it.id) })))
        assertNull(TouchGrid.find(board.copy(elements = board.elements.map { it.copy(centerX = 0) })))
    }

    @Test fun rejectPointsOutsideCurrentScreenshot() {
        val p = Picture(540, 1200, 0.5f)
        assertTrue(Action.TapAt(539,1199).fitsPicture(p))
        assertFalse(Action.TapAt(540,1200).fitsPicture(p))
        assertFalse(Action.TapAt(1,2).fitsPicture(null))
        assertFalse(Action.Drag(listOf(0 to 0, -1 to 1)).fitsPicture(p))
    }

    @Test fun detectSmallMoveButIgnoreMinorNoiseAndClock() {
        val blank = FrameSample(100, 100, IntArray(10000))
        val pixels = IntArray(10000) { if (it < 200) 0xffffff else 0x040404 }
        val current = FrameSample(100, 100, pixels)
        assertFalse(current.changedFrom(blank))
        for (i in 0..15) pixels[5020 + i] = 0x00ff00
        assertTrue(current.changedFrom(blank))
        assertFalse(current.changedFrom(blank, 70 to 70))
        for (i in 0..15) pixels[5020 + i % 4 + 100 * (i / 4)] = 0x00ff00
        assertTrue(current.changedFrom(blank, 22 to 52))
    }

    @Test fun localBoardChecksNeverApplyToNamedOrUnrelatedControls() {
        val picture = Picture(540, 1200, 0.5f)
        assertTrue(boardTarget("play board puzzle", board, Action.Tap(55), picture))
        assertFalse(boardTarget("play board puzzle", board, Action.Tap(82), picture))
        assertFalse(boardTarget("fill form", board, Action.Tap(55), picture))
        assertFalse(boardTarget("play chess", board, Action.Tap(55), null))
    }

    @Test fun distinguishNavigationFromCommittingAnAction() {
        fun gate(label: String) = decisionTarget(Action.Tap(1), Screen("x",
            listOf(ScreenElement(1, ElementKind.BUTTON, label, 5, 5))))
        assertNull(gate("Apply filters"))
        assertNull(gate("Start date"))
        assertNotNull(gate("Apply"))
        assertNotNull(gate("Submit"))
        assertTrue(isRisky("Confirm payment"))
    }

    @Test fun centreColourIdsMapBackToOriginalUnsortedCells() {
        val pixels = IntArray(108 * 120)
        pixels[20 * 108 + 4] = 0x198aff
        pixels[84 * 108 + 68] = 0xffc030
        val hints = requireNotNull(TouchGrid.find(board)).colourHints(Picture(540, 600, .5f), FrameSample(108, 120, pixels))
        assertTrue(hints.contains("blue ids 1"))
        assertTrue(hints.contains("gold/yellow ids 81"))
    }
}
