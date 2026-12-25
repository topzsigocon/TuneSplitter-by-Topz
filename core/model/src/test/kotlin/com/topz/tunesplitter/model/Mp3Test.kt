package com.topz.tunesplitter.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream

class Mp3Test {
    /** 128 kbps, 44.1 kHz stereo: 417 bytes, about 26.1 ms. */
    private fun frame(fill: Int) = ByteArray(417) { fill.toByte() }.also {
        it[0] = 0xFF.toByte()
        it[1] = 0xFB.toByte()
        it[2] = 0x90.toByte()
        it[3] = 0
    }

    private val audio = (0 until 100).map { frame(it) }.fold(ByteArray(0)) { a, b -> a + b }

    private fun split(data: ByteArray, cuts: List<Long>): Pair<List<ByteArray>, List<Mp3Part>> {
        val outputs = mutableListOf<ByteArrayOutputStream>()
        val parts = mutableListOf<Mp3Part>()
        splitMp3(data.inputStream(), cuts, { ByteArrayOutputStream().also(outputs::add) }, { parts.add(it) })
        return outputs.map { it.toByteArray() } to parts
    }

    @Test
    fun partsJoinBackToTheOriginalFrames() {
        val (outputs, parts) = split(audio, listOf(1_000_000, 2_000_000))
        assertEquals(listOf(39, 38, 23), parts.map { it.frames })
        assertArrayEquals(audio, outputs.reduce { a, b -> a + b })
    }

    @Test
    fun skipsTagsAndDamagedBytes() {
        val id3 = "ID3".toByteArray() + byteArrayOf(4, 0, 0, 0, 0, 0, 5) + ByteArray(5)
        val junk = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 1, 2, 3)
        val (outputs, _) = split(id3 + junk + audio + "TAG".toByteArray() + ByteArray(125), emptyList())
        assertArrayEquals(audio, outputs.single())
    }

    @Test
    fun infoFrameIsValidAndNotCountedAsAudio() {
        val header = Mp3Header.parse(frame(0), 4)!!
        val info = header.infoFrame(100, audio.size.toLong(), false)
        assertEquals(info.size, Mp3Header.parse(info, info.size)!!.length)
        assertEquals(100, split(info + audio, emptyList()).second.single().frames)
    }
}
