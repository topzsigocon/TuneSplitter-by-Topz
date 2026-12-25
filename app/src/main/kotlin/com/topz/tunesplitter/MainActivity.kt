package com.topz.tunesplitter

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {
    private val importModel: ImportViewModel by viewModels()
    private val analysisModel: AnalysisViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TuneSplitterTheme {
                Surface(Modifier.fillMaxSize()) {
                    val analysis = analysisModel.state
                    if (analysis == null) {
                        ImportScreen(importModel, analysisModel::start)
                    } else {
                        AnalysisScreen(analysisModel, analysis)
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) analysisModel.stopPlayback()
    }
}
