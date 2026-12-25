package com.topz.tunesplitter

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.topz.tunesplitter.audio.LevelAnalyzer
import com.topz.tunesplitter.model.Boundary
import com.topz.tunesplitter.model.DetectionSettings
import com.topz.tunesplitter.model.WINDOW_US
import com.topz.tunesplitter.model.detectBoundaries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AnalysisState(
    val name: String,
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
    private var levels = FloatArray(0)

    var state by mutableStateOf<AnalysisState?>(null)
        private set

    fun start(uri: Uri, name: String, durationUs: Long?) {
        job?.cancel()
        levels = FloatArray(0)
        val settings = state?.settings ?: DetectionSettings()
        state = AnalysisState(name, settings = settings)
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
                val length = durationUs?.takeIf { it > 0 } ?: (result.size * WINDOW_US)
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
        val boundaries = if (current.finished) {
            detectBoundaries(levels, current.durationUs, settings)
        } else {
            emptyList()
        }
        state = current.copy(settings = settings, boundaries = boundaries)
    }

    fun close() {
        job?.cancel()
        levels = FloatArray(0)
        state = null
    }
}
