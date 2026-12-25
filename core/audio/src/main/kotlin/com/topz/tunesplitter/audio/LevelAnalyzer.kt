package com.topz.tunesplitter.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.topz.tunesplitter.model.LevelMeter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException

/** Streams the source through a decoder; only one level per 50 ms stays in memory. */
class LevelAnalyzer(private val context: Context) {

    fun analyze(
        uri: Uri,
        isCancelled: () -> Boolean,
        onProgress: (Float) -> Unit,
    ): FloatArray {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val duration = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            val meter = LevelMeter()
            val report = { timeUs: Long ->
                if (isCancelled()) throw CancellationException()
                if (duration > 0) onProgress((timeUs.toFloat() / duration).coerceIn(0f, 1f))
            }
            if (format.getString(MediaFormat.KEY_MIME) == "audio/raw") {
                readPcm(extractor, format, meter, report)
            } else {
                decode(extractor, format, meter, report)
            }
            return meter.finish()
        } finally {
            extractor.release()
        }
    }

    private fun readPcm(extractor: MediaExtractor, format: MediaFormat, meter: LevelMeter, report: (Long) -> Unit) {
        meter.configure(format.getInteger(MediaFormat.KEY_SAMPLE_RATE), format.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
        val encoding = encodingOf(format)
        val buffer = ByteBuffer.allocateDirect(1 shl 20)
        while (true) {
            buffer.clear()
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            buffer.position(0)
            buffer.limit(size)
            feed(buffer, encoding, meter)
            report(extractor.sampleTime.coerceAtLeast(0))
            extractor.advance()
        }
    }

    private fun decode(extractor: MediaExtractor, format: MediaFormat, meter: LevelMeter, report: (Long) -> Unit) {
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            var configured = false
            var idle = 0
            while (true) {
                report(info.presentationTimeUs)
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(10_000)
                    if (index >= 0) {
                        val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val index = codec.dequeueOutputBuffer(info, 10_000)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val output = codec.outputFormat
                    meter.configure(
                        output.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                        output.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
                    )
                    encoding = encodingOf(output)
                    configured = true
                } else if (index >= 0) {
                    idle = 0
                    if (info.size > 0) {
                        check(configured) { "Decoder did not report its output format." }
                        val buffer = codec.getOutputBuffer(index)!!
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        feed(buffer, encoding, meter)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                } else if (inputDone) {
                    check(++idle < 500) { "Decoder stopped responding." }
                }
            }
        } finally {
            codec.release()
        }
    }

    private fun encodingOf(format: MediaFormat): Int =
        if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
            format.getInteger(MediaFormat.KEY_PCM_ENCODING)
        } else {
            AudioFormat.ENCODING_PCM_16BIT
        }

    private fun feed(buffer: ByteBuffer, encoding: Int, meter: LevelMeter) {
        val data = buffer.slice().order(ByteOrder.LITTLE_ENDIAN)
        when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT ->
                while (data.remaining() >= 2) meter.add(data.short / 32768f)
            AudioFormat.ENCODING_PCM_FLOAT ->
                while (data.remaining() >= 4) meter.add(data.float)
            AudioFormat.ENCODING_PCM_8BIT ->
                while (data.hasRemaining()) meter.add(((data.get().toInt() and 0xFF) - 128) / 128f)
            AudioFormat.ENCODING_PCM_24BIT_PACKED ->
                while (data.remaining() >= 3) {
                    val low = data.get().toInt() and 0xFF
                    val middle = data.get().toInt() and 0xFF
                    val high = data.get().toInt()
                    meter.add(((high shl 16) or (middle shl 8) or low) / 8_388_608f)
                }
            AudioFormat.ENCODING_PCM_32BIT ->
                while (data.remaining() >= 4) meter.add(data.int / 2_147_483_648f)
            else -> error("Unsupported PCM encoding.")
        }
    }
}
