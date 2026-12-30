package android.print

class RecordingWriteCallback : PrintDocumentAdapter.WriteResultCallback() {

    var result: String? = null
        private set

    override fun onWriteFinished(pages: Array<out PageRange>) {
        result = "finished"
    }

    override fun onWriteFailed(error: CharSequence?) {
        result = "failed"
    }

    override fun onWriteCancelled() {
        result = "cancelled"
    }
}
