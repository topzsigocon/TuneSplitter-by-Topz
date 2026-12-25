package com.topz.tunesplitter.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioFileTest {
    private fun detect(vararg parts: ByteArray) =
        detectContainer(parts.fold(ByteArray(0)) { a, b -> a + b }.inputStream())

    private fun text(value: String) = value.toByteArray(Charsets.ISO_8859_1)
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    private val pad = ByteArray(12)

    @Test
    fun detectsEachContainer() {
        assertEquals(AudioContainer.WAV, detect(text("RIFF"), bytes(0, 0, 0, 0), text("WAVE")))
        assertEquals(AudioContainer.FLAC, detect(text("fLaC"), pad))
        assertEquals(AudioContainer.OGG, detect(text("OggS"), pad))
        assertEquals(AudioContainer.M4A, detect(bytes(0, 0, 0, 24), text("ftypM4A "), pad))
        assertEquals(AudioContainer.AAC, detect(bytes(0xFF, 0xF1), pad))
        assertEquals(AudioContainer.MP3, detect(bytes(0xFF, 0xFB), pad))
    }

    @Test
    fun skipsId3Tag() {
        val header = text("ID3") + bytes(4, 0, 0, 0, 0, 0, 20)
        assertEquals(AudioContainer.FLAC, detect(header, ByteArray(20), text("fLaC"), pad))
        assertEquals(AudioContainer.MP3, detect(header, ByteArray(20), bytes(0xFF, 0xFB), pad))
    }

    @Test
    fun rejectsUnknownContent() {
        assertNull(detect(text("hello world, not audio")))
        assertNull(detect(ByteArray(0)))
    }

    @Test
    fun formatsValues() {
        assertEquals("1:02:03.004", formatDuration(3_723_004_000))
        assertEquals("1.5 MB", formatSize(1_572_864))
        assertEquals("AAC", codecName("audio/mp4a-latm"))
    }
}
