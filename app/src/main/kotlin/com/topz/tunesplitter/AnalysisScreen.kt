package com.topz.tunesplitter

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.topz.tunesplitter.model.formatDuration
import com.topz.tunesplitter.model.segmentsFromMarkers
import com.topz.tunesplitter.model.Marker
import com.topz.tunesplitter.model.MarkerOrigin
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun AnalysisScreen(model: AnalysisViewModel, state: AnalysisState) {
    BackHandler(onBack = model::close)
    val view = LocalView.current
    DisposableEffect(state.finished, state.failed, state.exporting) {
        view.keepScreenOn = state.exporting || (!state.finished && !state.failed)
        onDispose { view.keepScreenOn = false }
    }
    val segments = if (state.finished && state.durationUs > 0) {
        segmentsFromMarkers(state.durationUs, state.boundaries.map { Marker(it.positionUs, MarkerOrigin.DETECTED) })
    } else {
        emptyList()
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) model.export(tree)
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
    // Stays in place while the list scrolls.
    OutlinedButton(onClick = model::close) {
        Text(stringResource(if ((state.finished || state.failed) && !state.exporting) R.string.back else R.string.cancel))
    }
    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(state.name, style = MaterialTheme.typography.titleLarge)
                when {
                    state.failed -> Text(stringResource(R.string.analysis_failed), color = MaterialTheme.colorScheme.error)
                    !state.finished -> {
                        Text(stringResource(R.string.analyzing, (state.progress * 100).toInt()))
                        LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                    }
                    else -> if (!state.exporting) Settings(model, state)
                }
                if (state.finished) {
                    val summary = if (state.boundaries.isEmpty()) {
                        stringResource(R.string.no_boundaries)
                    } else {
                        stringResource(R.string.proposed, segments.size)
                    }
                    Text(summary, style = MaterialTheme.typography.titleMedium)
                    Export(state) { folderPicker.launch(null) }
                    if (state.playbackFailed) {
                        Text(stringResource(R.string.playback_failed), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        itemsIndexed(segments) { index, segment ->
            Column(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.track, index + 1, formatDuration(segment.endUs - segment.startUs)))
                Text(stringResource(R.string.range, formatDuration(segment.startUs), formatDuration(segment.endUs)))
                state.boundaries.getOrNull(index)?.let {
                    Text(stringResource(R.string.silence_after, seconds(it.silenceUs)), style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(
                    enabled = !state.exporting,
                    onClick = {
                        if (state.playing == index) model.stopPlayback()
                        else model.play(index, segment.startUs, segment.endUs)
                    },
                ) {
                    Text(stringResource(if (state.playing == index) R.string.stop else R.string.play))
                }
            }
        }
    }
    }
}

@Composable
private fun Export(state: AnalysisState, onSave: () -> Unit) {
    if (!state.isMp3) {
        Text(stringResource(R.string.mp3_only))
        return
    }
    Button(onClick = onSave, enabled = !state.exporting, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.save_tracks))
    }
    val total = state.boundaries.size + 1
    if (state.exporting) Text(stringResource(R.string.saving, state.exported, total))
    when (state.exportResult) {
        ExportResult.SAVED -> Text(stringResource(R.string.saved, total))
        ExportResult.CANCELLED -> Text(stringResource(R.string.save_cancelled, state.exported))
        ExportResult.FAILED -> Text(
            stringResource(R.string.save_failed, state.exported),
            color = MaterialTheme.colorScheme.error,
        )
        null -> Unit
    }
}

@Composable
private fun Settings(model: AnalysisViewModel, state: AnalysisState) {
    val settings = state.settings
    Column {
        Text(stringResource(R.string.threshold, settings.thresholdDb.roundToInt()))
        Slider(
            value = settings.thresholdDb,
            onValueChange = { model.apply(settings.copy(thresholdDb = it.roundToInt().toFloat())) },
            valueRange = -70f..-20f,
        )
        Text(stringResource(R.string.min_silence, seconds(settings.minSilenceUs)))
        Slider(
            value = settings.minSilenceUs / 1_000_000f,
            onValueChange = { model.apply(settings.copy(minSilenceUs = (it * 10).roundToInt() * 100_000L)) },
            valueRange = 0.3f..5f,
        )
        Text(stringResource(R.string.min_track, (settings.minTrackUs / 1_000_000).toInt()))
        Slider(
            value = settings.minTrackUs / 1_000_000f,
            onValueChange = { model.apply(settings.copy(minTrackUs = it.roundToInt() * 1_000_000L)) },
            valueRange = 5f..180f,
        )
    }
}

private fun seconds(us: Long): String = String.format(Locale.US, "%.1f", us / 1_000_000.0)
