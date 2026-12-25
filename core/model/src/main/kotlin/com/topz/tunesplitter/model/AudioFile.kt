package com.topz.tunesplitter.model

import java.io.InputStream
import java.util.Locale

enum class AudioContainer { MP3, WAV, FLAC, M4A, AAC, OGG }

enum class ImportError { UNREADABLE, UNSUPPORTED, NO_AUDIO_TRACK }

data class AudioInfo(
    val container: AudioContainer,
    val codec: String,
    val durationUs: Long?,
    val bitrate: Int?,
    val sampleRate: Int?,
    val channels: Int?,
    val decoderAvailable: Boolean,
)

/** Identifies the container from file content, not from the file name. */
fun detectContainer(input: InputStream): AudioContainer? {
    var head = input.readUpTo(12)
    var hadId3 = false
    if (head.size >= 10 && head.startsWith("ID3")) {
        hadId3 = true
        val size = (6..9).fold(0) { total, i -> (total shl 7) or (head[i].toInt() and 0x7F) }
        val footer = if (head[5].toInt() and 0x10 != 0) 10 else 0
        // 12 bytes are already consumed; the tag ends at 10 + size + footer.
        val remaining = size + footer - 2
        if (remaining < 0 || !input.skipFully(remaining.toLong())) return AudioContainer.MP3
        head = input.readUpTo(12)
    }
    return when {
        head.size >= 12 && head.startsWith("RIFF") && head.startsWith("WAVE", 8) -> AudioContainer.WAV
        head.startsWith("fLaC") -> AudioContainer.FLAC
        head.startsWith("OggS") -> AudioContainer.OGG
        head.startsWith("ftyp", 4) -> AudioContainer.M4A
        head.size >= 2 && head[0] == 0xFF.toByte() && head[1].toInt() and 0xF6 == 0xF0 -> AudioContainer.AAC
        head.size >= 2 && head[0] == 0xFF.toByte() && head[1].toInt() and 0xE0 == 0xE0 &&
            head[1].toInt() and 0x06 != 0 -> AudioContainer.MP3
        hadId3 -> AudioContainer.MP3 // padding between the tag and the first frame
        else -> null
    }
}

private fun InputStream.readUpTo(count: Int): ByteArray {
    val buffer = ByteArray(count)
    var filled = 0
    while (filled < count) {
        val read = read(buffer, filled, count - filled)
        if (read <= 0) break
        filled += read
    }
    return buffer.copyOf(filled)
}

private fun InputStream.skipFully(count: Long): Boolean {
    var left = count
    while (left > 0) {
        val skipped = skip(left)
        if (skipped > 0) {
            left -= skipped
        } else {
            if (read() < 0) return false
            left--
        }
    }
    return true
}

private fun ByteArray.startsWith(text: String, offset: Int = 0): Boolean =
    size >= offset + text.length && text.indices.all { this[offset + it] == text[it].code.toByte() }

fun codecName(mime: String): String = when (mime) {
    "audio/mpeg" -> "MP3"
    "audio/mp4a-latm" -> "AAC"
    "audio/flac" -> "FLAC"
    "audio/vorbis" -> "Vorbis"
    "audio/opus" -> "Opus"
    "audio/raw" -> "PCM"
    "audio/alac" -> "ALAC"
    else -> mime.substringAfter('/')
}

fun formatDuration(us: Long): String {
    val ms = us / 1000
    return String.format(
        Locale.US, "%d:%02d:%02d.%03d",
        ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000,
    )
}

fun formatSize(bytes: Long): String =
    if (bytes < 1024 * 1024) String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
