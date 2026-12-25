package com.topz.tunesplitter.audio

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.topz.tunesplitter.model.Mp3Part
import com.topz.tunesplitter.model.Mp3Reader
import com.topz.tunesplitter.model.splitMp3
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.CancellationException

/** Splits an MP3 into a new folder. The source is only read; nothing is overwritten. */
class Mp3Exporter(private val context: Context) {

    fun export(
        source: Uri,
        tree: Uri,
        folderName: String,
        cutsUs: List<Long>,
        isCancelled: () -> Boolean,
        onTrack: (Int) -> Unit,
    ): Int {
        val resolver = context.contentResolver
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        // The provider gives a new name if this folder already exists.
        val folder = DocumentsContract.createDocument(
            resolver, root, DocumentsContract.Document.MIME_TYPE_DIR, folderName,
        ) ?: throw IOException("The folder could not be created.")
        val temp = File.createTempFile("track", ".mp3", context.cacheDir)
        val checkCancelled = { if (isCancelled()) throw CancellationException() }
        try {
            val input = resolver.openInputStream(source) ?: throw IOException("The source could not be opened.")
            val written = input.use { stream ->
                splitMp3(
                    stream,
                    cutsUs,
                    open = { temp.outputStream().buffered() },
                    done = { part ->
                        checkCancelled()
                        save(folder, String.format(Locale.US, "Track %02d.mp3", part.index + 1), part, temp)
                        onTrack(part.index + 1)
                    },
                    checkCancelled = checkCancelled,
                )
            }
            if (written != cutsUs.size + 1) throw IOException("The file ended before the last boundary.")
            return written
        } finally {
            temp.delete()
        }
    }

    private fun save(folder: Uri, name: String, part: Mp3Part, temp: File) {
        val resolver = context.contentResolver
        val target = DocumentsContract.createDocument(resolver, folder, "audio/mpeg", name)
            ?: throw IOException("A track file could not be created.")
        var verified = false
        try {
            (resolver.openOutputStream(target) ?: throw IOException("A track file could not be written."))
                .use { output ->
                    output.write(part.header.infoFrame(part.frames, part.bytes, part.variable))
                    temp.inputStream().use { it.copyTo(output) }
                }
            // Read the result back and count its frames before accepting it.
            val frames = resolver.openInputStream(target)?.use { stream ->
                val reader = Mp3Reader(stream)
                var count = 0
                while (reader.next() != null) count++
                count
            }
            if (frames != part.frames) throw IOException("A track file failed verification.")
            verified = true
        } finally {
            if (!verified) DocumentsContract.deleteDocument(resolver, target)
        }
    }
}
