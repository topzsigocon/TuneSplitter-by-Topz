package com.topz.tunesplitter.model

enum class MarkerOrigin { DETECTED, USER }

data class Marker(val positionUs: Long, val origin: MarkerOrigin, val confirmed: Boolean = false)

data class Segment(val startUs: Long, val endUs: Long) {
    init {
        require(startUs >= 0) { "Segment start must not be negative." }
        require(endUs > startUs) { "Segment end must be after its start." }
    }
}

/** Builds contiguous segments. Markers outside the source and duplicates are ignored. */
fun segmentsFromMarkers(durationUs: Long, markers: List<Marker>): List<Segment> {
    require(durationUs > 0) { "Duration must be positive." }
    val cuts = markers.map { it.positionUs }
        .filter { it > 0 && it < durationUs }
        .distinct()
        .sorted()
    return (listOf(0L) + cuts + durationUs).zipWithNext { start, end -> Segment(start, end) }
}
