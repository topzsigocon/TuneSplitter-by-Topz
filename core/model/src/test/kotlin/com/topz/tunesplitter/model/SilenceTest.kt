package com.topz.tunesplitter.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SilenceTest {
    private val settings = DetectionSettings(minTrackUs = 5_000_000)

    /** Builds levels from (seconds, loud) pairs. */
    private fun levels(vararg parts: Pair<Int, Boolean>) = parts
        .flatMap { (seconds, loud) -> List(seconds * 20) { if (loud) -10f else -80f } }
        .toFloatArray()

    private fun detect(data: FloatArray) = detectBoundaries(data, data.size * WINDOW_US, settings)

    @Test
    fun cutsInTheMiddleOfSilence() {
        val result = detect(levels(10 to true, 2 to false, 10 to true))
        assertEquals(listOf(Boundary(11_000_000, 2_000_000)), result)
    }

    @Test
    fun ignoresShortPausesAndEdgeSilence() {
        assertTrue(detect(levels(10 to true, 1 to false, 10 to true)).isEmpty())
        assertTrue(detect(levels(6 to false, 20 to true, 6 to false)).isEmpty())
    }

    @Test
    fun respectsMinimumTrackLength() {
        val result = detect(levels(10 to true, 2 to false, 1 to true, 2 to false, 10 to true))
        assertEquals(1, result.size)
        assertTrue(detect(levels(10 to true, 2 to false, 2 to true)).isEmpty())
    }

    @Test
    fun meterMeasuresLevels() {
        val meter = LevelMeter()
        meter.configure(1000, 2)
        repeat(100) { meter.add(1f) }
        repeat(100) { meter.add(0f) }
        val result = meter.finish()
        assertEquals(2, result.size)
        assertEquals(0f, result[0], 0.01f)
        assertEquals(SILENT_DB, result[1], 0.01f)
    }
}
