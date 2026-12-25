package com.topz.tunesplitter.model

import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream

private val RATES = intArrayOf(44100, 48000, 32000)
private val KBPS_V1 = intArrayOf(32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
private val KBPS_V2 = intArrayOf(8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)

/** A parsed MPEG Layer III frame header. */
class Mp3Header private constructor(private val b1: Int, private val b2: Int, private val b3: Int) {
    private val version = (b1 shr 3) and 3
    private val mpeg1 = version == 3
    val bitrateKbps = (if (mpeg1) KBPS_V1 else KBPS_V2)[(b2 shr 4) - 1]
    val sampleRate = RATES[(b2 shr 2) and 3] / when (version) { 3 -> 1; 2 -> 2; else -> 4 }
    val samples = if (mpeg1) 1152 else 576
    val length = samples / 8 * bitrateKbps * 1000 / sampleRate + ((b2 shr 1) and 1)
    private val mono = (b3 shr 6) == 3
    val sideInfo = if (mpeg1) (if (mono) 17 else 32) else (if (mono) 9 else 17)
    val hasCrc = b1 and 1 == 0

    fun sameStream(other: Mp3Header) = version == other.version && sampleRate == other.sampleRate

    /** A silent frame carrying the frame and byte counts, so players show the right length. */
    fun infoFrame(frames: Int, audioBytes: Long, variable: Boolean): ByteArray {
        val table = if (mpeg1) KBPS_V1 else KBPS_V2
        val needed = 4 + sideInfo + 16
        val index = table.indices.first { samples / 8 * table[it] * 1000 / sampleRate >= needed }
        val frame = ByteArray(samples / 8 * table[index] * 1000 / sampleRate)
        frame[0] = 0xFF.toByte()
        frame[1] = (b1 or 1).toByte()
        frame[2] = (((index + 1) shl 4) or (b2 and 0x0C)).toByte()
        frame[3] = b3.toByte()
        var at = 4 + sideInfo
        (if (variable) "Xing" else "Info").forEach { frame[at++] = it.code.toByte() }
        fun put(value: Long) {
            for (shift in 24 downTo 0 step 8) frame[at++] = (value shr shift).toByte()
        }
        put(3)
        put(frames.toLong())
        put(audioBytes + frame.size)
        return frame
    }

    companion object {
        fun parse(data: ByteArray, size: Int): Mp3Header? {
            if (size < 4) return null
            val b0 = data[0].toInt() and 0xFF
            val b1 = data[1].toInt() and 0xFF
            val b2 = data[2].toInt() and 0xFF
            if (b0 != 0xFF || b1 and 0xE0 != 0xE0) return null
            if ((b1 shr 3) and 3 == 1 || (b1 shr 1) and 3 != 1) return null
            if (b2 shr 4 == 0 || b2 shr 4 == 15 || (b2 shr 2) and 3 == 3) return null
            return Mp3Header(b1, b2, data[3].toInt() and 0xFF)
        }
    }
}

/** Reads whole frames one at a time, skipping tags, info frames and damaged bytes. */
class Mp3Reader(source: InputStream) {
    private val input = BufferedInputStream(source, 1 shl 16)
    private var previous: Mp3Header? = null
    private var synced = false
    private var first = true
    private val head = ByteArray(4)

    init {
        input.mark(10)
        val tag = ByteArray(10)
        if (readInto(tag, 0, 10) == 10 && String(tag, 0, 3, Charsets.ISO_8859_1) == "ID3") {
            val size = (6..9).fold(0L) { total, i -> (total shl 7) or (tag[i].toLong() and 0x7F) }
            var left = size + if (tag[5].toInt() and 0x10 != 0) 10 else 0
            while (left > 0) {
                val skipped = input.skip(left)
                if (skipped > 0) left -= skipped else if (input.read() < 0) break else left--
            }
        } else {
            input.reset()
        }
    }

    fun next(): Pair<Mp3Header, ByteArray>? {
        while (true) {
            input.mark(8192)
            val read = readInto(head, 0, 4)
            if (read < 4) return null
            val header = Mp3Header.parse(head, read)
            if (header != null && previous?.let(header::sameStream) != false) {
                val frame = head.copyOf(header.length)
                if (readInto(frame, 4, header.length - 4) == header.length - 4 && (synced || followedBy(header))) {
                    synced = true
                    previous = header
                    val isInfo = first && isInfoFrame(header, frame)
                    first = false
                    if (isInfo) continue
                    return header to frame
                }
            }
            synced = false
            input.reset()
            if (input.read() < 0) return null
        }
    }

    /** After lost sync, a header is trusted only if another one follows it (or the file ends). */
    private fun followedBy(header: Mp3Header): Boolean {
        input.mark(4)
        val following = ByteArray(4)
        val read = readInto(following, 0, 4)
        input.reset()
        return read < 4 || Mp3Header.parse(following, read)?.sameStream(header) == true
    }

    private fun isInfoFrame(header: Mp3Header, frame: ByteArray): Boolean {
        fun tagAt(at: Int) = if (frame.size >= at + 4) String(frame, at, 4, Charsets.ISO_8859_1) else ""
        val xing = tagAt(4 + header.sideInfo + if (header.hasCrc) 2 else 0)
        return xing == "Xing" || xing == "Info" || tagAt(36) == "VBRI"
    }

    private fun readInto(buffer: ByteArray, offset: Int, count: Int): Int {
        var filled = 0
        while (filled < count) {
            val read = input.read(buffer, offset + filled, count - filled)
            if (read <= 0) break
            filled += read
        }
        return filled
    }
}

data class Mp3Part(val index: Int, val header: Mp3Header, val frames: Int, val bytes: Long, val variable: Boolean)

/**
 * Copies frames into consecutive parts without re-encoding. [open] returns the stream for a part;
 * [done] is called after that stream is closed. Returns the number of parts written.
 */
fun splitMp3(
    source: InputStream,
    cutsUs: List<Long>,
    open: (Int) -> OutputStream,
    done: (Mp3Part) -> Unit,
    checkCancelled: () -> Unit = {},
): Int {
    val reader = Mp3Reader(source)
    var frame = reader.next()
    var samplesSoFar = 0L
    var index = 0
    while (frame != null) {
        val header = frame.first
        var frames = 0
        var bytes = 0L
        var variable = false
        open(index).use { output ->
            while (true) {
                val current = frame ?: break
                val timeUs = samplesSoFar * 1_000_000 / current.first.sampleRate
                if (frames > 0 && index < cutsUs.size && timeUs >= cutsUs[index]) break
                if (frames % 256 == 0) checkCancelled()
                output.write(current.second)
                if (current.first.bitrateKbps != header.bitrateKbps) variable = true
                frames++
                bytes += current.second.size
                samplesSoFar += current.first.samples
                frame = reader.next()
            }
        }
        done(Mp3Part(index, header, frames, bytes, variable))
        index++
    }
    return index
}
