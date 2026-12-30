package io.github.kevinr99089.fragmentpdf

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ViewerViewModel(application: Application) : AndroidViewModel(application) {

    private val files = DocumentFiles(application.contentResolver)
    private val mutableDocument = MutableStateFlow<DocumentInfo?>(null)
    private val pendingMessages = Channel<Int>(Channel.BUFFERED)

    val document: StateFlow<DocumentInfo?> = mutableDocument.asStateFlow()

    val messages: Flow<Int> = pendingMessages.receiveAsFlow()

    fun describe(uri: Uri) {
        viewModelScope.launch {
            mutableDocument.value = withContext(Dispatchers.IO) { files.describe(uri) }
        }
    }

    fun saveCopy(source: Uri, destination: Uri) {
        viewModelScope.launch {
            val saved = withContext(NonCancellable + Dispatchers.IO) { files.copy(source, destination) }
            pendingMessages.send(if (saved) R.string.message_saved else R.string.error_save)
        }
    }
}
