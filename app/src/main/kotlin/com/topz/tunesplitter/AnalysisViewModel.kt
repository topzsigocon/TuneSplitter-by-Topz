package com.topz.tunesplitter

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.topz.tunesplitter.audio.LevelAnalyzer
import com.topz.tunesplitter.audio.Mp3Exporter
import com.topz.tunesplitter.model.Boundary
import com.topz.tunesplitter.model.CutEditor
import com.topz.tunesplitter.model.DetectionSettings
import com.topz.tunesplitter.model.WINDOW_US
import com.topz.tunesplitter.model.detectBoundaries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ExportResult { SAVED, CANCELLED, FAILED }

data class AnalysisState(
    val uri: Uri,
    val name: String,
    val isMp3: Boolean,
    val playing: Int? = null,
    val playbackFailed: Boolean = false,
    val exporting: Boolean = false,
    val exported: Int = 0,
    val exportResult: ExportResult? = null,
    val positionUs: Long = 0,
    val manual: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val progress: Float = 0f,
    val finished: Boolean = false,
    val failed: Boolean = false,
    val durationUs: Long = 0,
    val settings: DetectionSettings = DetectionSettings(),
    val boundaries: List<Boundary> = emptyList(),
)

class AnalysisViewModel(application: Application) : AndroidViewModel(application) {
    private val analyzer = LevelAnalyzer(application)
    private var job: Job? = null
    private var exportJob: Job? = null
    private val exporter = Mp3Exporter(application)
    private var player: PreviewPlayer? = null
    private var levels = FloatArray(0)
    private var editor: CutEditor? = null
    private var ticker: Job? = null

    /** Finished work stays available while the app is running, so Back does not lose edits. */
    private class Session(val levels: FloatArray, val editor: CutEditor, val state: AnalysisState)
    private val sessions = mutableMapOf<Uri, Session>()

    var state by mutableStateOf<AnalysisState?>(null)
        private set

    fun play(index: Int, startUs: Long, endUs: Long) {
        val current = state ?: return
        val preview = player ?: PreviewPlayer(
            getApplication(),
            onStopped = { state = state?.copy(playing = null) },
            onError = { state = state?.copy(playing = null, playbackFailed = true) },
        ).also { player = it }
        preview.play(current.uri, startUs, endUs)
        state = state?.copy(playing = index, playbackFailed = false, positionUs = startUs)
        ticker?.cancel()
        ticker = viewModelScope.launch {
            while (state?.playing != null) {
                delay(200)
                if (state?.playing != null) state = state?.copy(positionUs = preview.positionUs)
            }
        }
    }

    fun seek(positionUs: Long) {
        player?.seek(positionUs)
        state = state?.copy(positionUs = positionUs)
    }

    fun cutHere() {
        val position = player?.positionUs ?: return
        edit { add(position) }
    }

    fun moveCut(index: Int, deltaUs: Long) {
        edit { move(index, deltaUs) }
    }

    fun removeCut(index: Int) {
        edit { remove(index) }
    }

    fun undo() {
        edit { undo() }
    }

    fun redo() {
        edit { redo() }
    }

    fun resetCuts() {
        val current = state ?: return
        val automatic = detectBoundaries(levels, current.durationUs, current.settings)
        edit { reset(automatic) }
    }

    private fun edit(change: CutEditor.() -> Unit) {
        val target = editor ?: return
        if (state?.exporting != false) return
        stopPlayback()
        target.change()
        publish(target)
    }

    private fun publish(source: CutEditor) {
        state = state?.copy(
            boundaries = source.cuts,
            manual = source.manual,
            canUndo = source.canUndo,
            canRedo = source.canRedo,
            exportResult = null,
        )
    }

    fun stopPlayback() {
        ticker?.cancel()
        player?.stop()
        state = state?.copy(playing = null)
    }

    fun export(tree: Uri) {
        val current = state ?: return
        if (!current.finished || !current.isMp3 || current.exporting) return
        stopPlayback()
        val cuts = current.boundaries.map { it.positionUs }
        val folder = current.name.substringBeforeLast('.')
            .replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60).trim() + " - split"
        state = state?.copy(exporting = true, exported = 0, exportResult = null)
        exportJob = viewModelScope.launch {
            var result = ExportResult.FAILED
            try {
                withContext(Dispatchers.IO) {
                    exporter.export(current.uri, tree, folder, cuts, { !isActive }) { count ->
                        ensureActive()
                        state = state?.copy(exported = count)
                    }
                }
                result = ExportResult.SAVED
            } catch (e: kotlinx.coroutines.CancellationException) {
                result = ExportResult.CANCELLED
                throw e
            } catch (e: Exception) {
                result = ExportResult.FAILED
            } finally {
                state = state?.copy(exporting = false, exportResult = result)
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
    }

    override fun onCleared() {
        player?.release()
        player = null
    }

    fun start(uri: Uri, name: String, isMp3: Boolean) {
        job?.cancel()
        levels = FloatArray(0)
        editor = null
        sessions[uri]?.let { session ->
            levels = session.levels
            editor = session.editor
            state = session.state
            return
        }
        val settings = state?.settings ?: DetectionSettings()
        state = AnalysisState(uri, name, isMp3, settings = settings)
        job = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    var shown = 0
                    analyzer.analyze(uri, { !isActive }) { progress ->
                        val percent = (progress * 100).toInt()
                        if (percent > shown) {
                            shown = percent
                            ensureActive()
                            state = state?.copy(progress = progress)
                        }
                    }
                }
                levels = result
                // The decoded length is more reliable than tag or bitrate estimates.
                val length = result.size * WINDOW_US
                state = state?.copy(finished = true, durationUs = length)
                state?.let { apply(it.settings) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                state = state?.copy(failed = true)
            }
        }
    }

    /** Re-runs detection on the stored levels; the audio is not decoded again. */
    fun apply(settings: DetectionSettings) {
        val current = state ?: return
        if (current.exporting) return
        state = current.copy(settings = settings)
        if (!current.finished) return
        val automatic = detectBoundaries(levels, current.durationUs, settings)
        val target = editor ?: CutEditor(current.durationUs, automatic).also { editor = it }
        if (target.manual) return
        stopPlayback()
        target.detected(automatic)
        publish(target)
    }

    fun close() {
        val current = state ?: return
        if (current.exporting) {
            cancelExport()
            return
        }
        stopPlayback()
        job?.cancel()
        editor?.let { sessions[current.uri] = Session(levels, it, state ?: current) }
        levels = FloatArray(0)
        editor = null
        state = null
    }
}
