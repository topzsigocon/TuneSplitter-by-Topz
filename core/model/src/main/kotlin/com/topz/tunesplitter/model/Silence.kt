package com.topz.tunesplitter.model

import kotlin.math.log10

const val WINDOW_US = 50_000L
const val SILENT_DB = -120f

/** Turns interleaved samples (-1..1) into one RMS level in dBFS per 50 ms window. */
class LevelMeter {
    private var levels = FloatArray(1024)
    private var count = 0
    private var sum = 0.0
    private var samples = 0
    private var samplesPerWindow = 0

    fun configure(sampleRate: Int, channels: Int) {
        require(sampleRate > 0 && channels > 0) { "Invalid audio format." }
        samplesPerWindow = (sampleRate * WINDOW_US / 1_000_000).toInt() * channels
    }

    fun add(sample: Float) {
        check(samplesPerWindow > 0) { "configure() must be called first." }
        sum += sample.toDouble() * sample
        if (++samples >= samplesPerWindow) flush()
    }

    fun finish(): FloatArray {
        if (samples > 0) flush()
        return levels.copyOf(count)
    }

    private fun flush() {
        if (count == levels.size) levels = levels.copyOf(count * 2)
        val meanSquare = sum / samples
        levels[count++] = if (meanSquare <= 1e-12) SILENT_DB else (10 * log10(meanSquare)).toFloat()
        sum = 0.0
        samples = 0
    }
}

data class DetectionSettings(
    val thresholdDb: Float = -40f,
    val minSilenceUs: Long = 1_500_000,
    val minTrackUs: Long = 30_000_000,
)

/** A proposed cut in the middle of a silent stretch. */
data class Boundary(val positionUs: Long, val silenceUs: Long)

fun detectBoundaries(levels: FloatArray, durationUs: Long, settings: DetectionSettings): List<Boundary> {
    val found = mutableListOf<Boundary>()
    var runStart = -1
    var previousCut = 0L
    for (i in levels.indices) {
        if (levels[i] < settings.thresholdDb) {
            if (runStart < 0) runStart = i
            continue
        }
        // A run is used only when sound resumes, so trailing silence never cuts.
        if (runStart > 0) {
            val start = runStart * WINDOW_US
            val end = i * WINDOW_US
            val middle = (start + end) / 2
            if (end - start >= settings.minSilenceUs &&
                middle - previousCut >= settings.minTrackUs &&
                durationUs - middle >= settings.minTrackUs
            ) {
                found += Boundary(middle, end - start)
                previousCut = middle
            }
        }
        runStart = -1
    }
    return found
}
