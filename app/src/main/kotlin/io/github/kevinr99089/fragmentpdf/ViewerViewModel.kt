package io.github.kevinr99089.fragmentpdf

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.kevinr99089.fragmentpdf.pages.PreloadingDocument
import io.github.kevinr99089.fragmentpdf.watermark.WatermarkProgress
import io.github.kevinr99089.fragmentpdf.watermark.WatermarkedCopy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

    private val mutableWatermarkProgress = MutableStateFlow<WatermarkProgress?>(null)
    private val finishedWatermarks = Channel<Unit>(Channel.CONFLATED)
    private val createdDocuments = Channel<Uri>(Channel.BUFFERED)
    private var watermarking: Job? = null

    val watermarkProgress: StateFlow<WatermarkProgress?> = mutableWatermarkProgress.asStateFlow()

    val watermarkFinished: Flow<Unit> = finishedWatermarks.receiveAsFlow()

    val newDocuments: Flow<Uri> = createdDocuments.receiveAsFlow()

    fun addWatermark(document: PreloadingDocument, text: String, destination: Uri) {
        if (watermarking?.isActive == true) return
        val total = document.pageCount
        mutableWatermarkProgress.value = WatermarkProgress(0, total)
        watermarking = viewModelScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    files.write(destination) { output ->
                        WatermarkedCopy(document, text).writeTo(output) { done ->
                            mutableWatermarkProgress.value = WatermarkProgress(done, total)
                        }
                    }
                }
                finishedWatermarks.send(Unit)
                if (saved) createdDocuments.send(destination) else pendingMessages.send(R.string.error_save)
            } finally {
                mutableWatermarkProgress.value = null
            }
        }
    }

    fun cancelWatermark() {
        watermarking?.cancel()
    }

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
