package com.topz.tunesplitter

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.topz.tunesplitter.audio.AudioInspector
import com.topz.tunesplitter.audio.Inspection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A null inspection means the file is still being read. */
data class ImportItem(val uri: Uri, val inspection: Inspection? = null)

class ImportViewModel(application: Application, private val saved: SavedStateHandle) :
    AndroidViewModel(application) {

    private val inspector = AudioInspector(application)

    var items by mutableStateOf(emptyList<ImportItem>())
        private set

    init {
        add(saved.get<ArrayList<String>>(KEY).orEmpty().map(Uri::parse))
    }

    fun add(uris: List<Uri>) {
        val fresh = uris.distinct().filter { uri -> items.none { it.uri == uri } }
        if (fresh.isEmpty()) return
        fresh.forEach(::keepAccess)
        items = items + fresh.map { ImportItem(it) }
        save()
        viewModelScope.launch {
            for (uri in fresh) {
                val result = withContext(Dispatchers.IO) { inspector.inspect(uri) }
                items = items.map { if (it.uri == uri) it.copy(inspection = result) else it }
            }
        }
    }

    fun remove(uri: Uri) {
        try {
            getApplication<Application>().contentResolver
                .releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            // No persisted permission was held for this file.
        }
        items = items.filterNot { it.uri == uri }
        save()
    }

    private fun keepAccess(uri: Uri) {
        try {
            getApplication<Application>().contentResolver
                .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            // The provider grants temporary access only.
        }
    }

    private fun save() {
        saved[KEY] = ArrayList(items.map { it.uri.toString() })
    }

    private companion object {
        const val KEY = "uris"
    }
}
