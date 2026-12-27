package com.topz.tunesplitter.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CutEditorTest {
    private fun editor() = CutEditor(100_000_000, listOf(Boundary(30_000_000, 1), Boundary(60_000_000, 1)))
    private fun CutEditor.positions() = cuts.map { it.positionUs / 1_000_000 }

    @Test
    fun addsRemovesAndUndoes() {
        val editor = editor()
        assertTrue(editor.add(45_000_000))
        assertFalse(editor.add(45_050_000))
        editor.remove(0)
        assertEquals(listOf(45L, 60L), editor.positions())
        editor.undo()
        editor.undo()
        assertEquals(listOf(30L, 60L), editor.positions())
        assertFalse(editor.manual)
        editor.redo()
        assertEquals(listOf(30L, 45L, 60L), editor.positions())
    }

    @Test
    fun moveStopsAtNeighbors() {
        val editor = editor()
        editor.move(0, 90_000_000)
        assertEquals(60_000_000 - MIN_GAP_US, editor.cuts[0].positionUs)
        editor.move(0, -90_000_000)
        assertEquals(MIN_GAP_US, editor.cuts[0].positionUs)
    }

    @Test
    fun detectionNeverOverwritesManualCuts() {
        val editor = editor()
        editor.remove(0)
        editor.detected(emptyList())
        assertEquals(listOf(60L), editor.positions())
        editor.reset(listOf(Boundary(10_000_000, 1)))
        assertEquals(listOf(10L), editor.positions())
        editor.undo()
        assertEquals(listOf(60L), editor.positions())
    }
}
