package com.topz.tunesplitter

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.topz.tunesplitter.model.AudioContainer
import com.topz.tunesplitter.model.ImportError
import com.topz.tunesplitter.model.formatDuration
import com.topz.tunesplitter.model.formatSize

@Composable
fun ImportScreen(model: ImportViewModel, onAnalyze: (Uri, String, Boolean) -> Unit) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        model.add(it)
    }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.title), style = MaterialTheme.typography.headlineSmall)
        Button(
            onClick = { picker.launch(arrayOf("audio/*", "application/ogg")) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.import_audio))
        }
        if (model.items.isEmpty()) Text(stringResource(R.string.empty_list))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(model.items, key = { it.uri.toString() }) { item ->
                AudioCard(item, onAnalyze, onRemove = { model.remove(item.uri) })
            }
        }
    }
}

@Composable
private fun AudioCard(item: ImportItem, onAnalyze: (Uri, String, Boolean) -> Unit, onRemove: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            val result = item.inspection
            if (result == null) {
                Text(stringResource(R.string.reading))
            } else {
                val unknown = stringResource(R.string.unknown)
                Text(result.name ?: unknown, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.size, result.sizeBytes?.let(::formatSize) ?: unknown))
                result.info?.let { info ->
                    Text(stringResource(R.string.format, info.container.name, info.codec))
                    Text(stringResource(R.string.duration, info.durationUs?.let(::formatDuration) ?: unknown))
                    Text(stringResource(R.string.bitrate, info.bitrate?.let { "${it / 1000} kbps" } ?: unknown))
                    Text(stringResource(R.string.sample_rate, info.sampleRate?.let { "$it Hz" } ?: unknown))
                    Text(stringResource(R.string.channels, info.channels?.toString() ?: unknown))
                    if (!info.decoderAvailable) {
                        Text(stringResource(R.string.no_decoder), color = MaterialTheme.colorScheme.error)
                    }
                }
                val info = result.info
                if (info != null && info.decoderAvailable) {
                    Button(onClick = { onAnalyze(item.uri, result.name ?: unknown, info.container == AudioContainer.MP3) }) {
                        Text(stringResource(R.string.find_boundaries))
                    }
                }
                result.error?.let { error ->
                    val message = when (error) {
                        ImportError.UNREADABLE -> R.string.error_unreadable
                        ImportError.UNSUPPORTED -> R.string.error_unsupported
                        ImportError.NO_AUDIO_TRACK -> R.string.error_no_audio
                    }
                    Text(stringResource(message), color = MaterialTheme.colorScheme.error)
                }
            }
            TextButton(onClick = onRemove) { Text(stringResource(R.string.remove)) }
        }
    }
}
