package com.topz.tunesplitter.model

import org.junit.Assert.assertEquals
import org.junit.Test

class SegmentsTest {
    private fun marker(us: Long) = Marker(us, MarkerOrigin.USER)

    @Test
    fun noMarkersGivesWholeSource() {
        assertEquals(listOf(Segment(0, 100)), segmentsFromMarkers(100, emptyList()))
    }

    @Test
    fun markersAreSortedDeduplicatedAndBounded() {
        val result = segmentsFromMarkers(100, listOf(marker(60), marker(30), marker(60), marker(0), marker(200)))
        assertEquals(listOf(Segment(0, 30), Segment(30, 60), Segment(60, 100)), result)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidRangeIsRejected() {
        Segment(50, 50)
    }
}
