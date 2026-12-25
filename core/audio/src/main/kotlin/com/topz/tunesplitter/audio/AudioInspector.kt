package com.topz.tunesplitter.audio

import android.content.Context
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.topz.tunesplitter.model.AudioContainer
import com.topz.tunesplitter.model.AudioInfo
import com.topz.tunesplitter.model.ImportError
import com.topz.tunesplitter.model.codecName
import com.topz.tunesplitter.model.detectContainer

data class Inspection(
    val name: String?,
    val sizeBytes: Long?,
    val info: AudioInfo? = null,
    val error: ImportError? = null,
)

/** Reads file properties only. The source is never written. Call off the main thread. */
class AudioInspector(private val context: Context) {

    fun inspect(uri: Uri): Inspection {
        var name: String? = null
        var size: Long? = null
        // Providers and platform parsers can throw many runtime exceptions on bad input.
        return try {
            context.contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    name = if (cursor.isNull(0)) null else cursor.getString(0)
                    size = if (cursor.isNull(1)) null else cursor.getLong(1)
                }
            }
            val stream = context.contentResolver.openInputStream(uri)
                ?: return Inspection(name, size, error = ImportError.UNREADABLE)
            val container = stream.buffered().use { detectContainer(it) }
                ?: return Inspection(name, size, error = ImportError.UNSUPPORTED)
            val info = read(uri, container)
                ?: return Inspection(name, size, error = ImportError.NO_AUDIO_TRACK)
            Inspection(name, size, info)
        } catch (e: Exception) {
            Inspection(name, size, error = ImportError.UNREADABLE)
        }
    }

    private fun read(uri: Uri, container: AudioContainer): AudioInfo? {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val format = (0 until extractor.trackCount)
                .map { extractor.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: return null
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val sampleRate = format.intOrNull(MediaFormat.KEY_SAMPLE_RATE)
            val channels = format.intOrNull(MediaFormat.KEY_CHANNEL_COUNT)
            var duration = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else {
                null
            }
            var bitrate = format.intOrNull(MediaFormat.KEY_BIT_RATE)

            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                if (duration == null) {
                    duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()?.times(1000)
                }
                if (bitrate == null) {
                    bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                        ?.toIntOrNull()
                }
            } finally {
                retriever.release()
            }

            // Some extractors already return PCM (for example FLAC), which needs no decoder.
            val decodable = mime == "audio/raw" || (
                sampleRate != null && channels != null &&
                    MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(
                        MediaFormat.createAudioFormat(mime, sampleRate, channels),
                    ) != null
                )
            val codec = if (container == AudioContainer.FLAC) "FLAC" else codecName(mime)
            return AudioInfo(container, codec, duration, bitrate, sampleRate, channels, decodable)
        } finally {
            extractor.release()
        }
    }

    private fun MediaFormat.intOrNull(key: String): Int? =
        if (containsKey(key)) getInteger(key) else null
}
