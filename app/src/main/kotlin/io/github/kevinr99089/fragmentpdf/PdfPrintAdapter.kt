package io.github.kevinr99089.fragmentpdf

import android.content.ContentResolver
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class PdfPrintAdapter(
    private val resolver: ContentResolver,
    private val uri: Uri,
    private val fileName: String,
    private val pageCount: Int,
    private val executor: ExecutorService = Executors.newSingleThreadExecutor(),
) : PrintDocumentAdapter() {

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal,
        callback: LayoutResultCallback,
        extras: Bundle?,
    ) {
        if (cancellationSignal.isCanceled) {
            callback.onLayoutCancelled()
            return
        }
        val info = PrintDocumentInfo.Builder(fileName)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(pageCount)
            .build()
        callback.onLayoutFinished(info, oldAttributes != newAttributes)
    }

    override fun onWrite(
        pages: Array<out PageRange>,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal,
        callback: WriteResultCallback,
    ) {
        executor.execute {
            try {
                val completed = writeDocument(destination, cancellationSignal)
                if (completed) callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) else callback.onWriteCancelled()
            } catch (error: IOException) {
                callback.onWriteFailed(error.localizedMessage)
            } catch (error: SecurityException) {
                callback.onWriteFailed(error.localizedMessage)
            }
        }
    }

    override fun onFinish() {
        executor.shutdown()
    }

    private fun writeDocument(destination: ParcelFileDescriptor, signal: CancellationSignal): Boolean {
        val input = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
        return input.use {
            ParcelFileDescriptor.AutoCloseOutputStream(destination).use { output ->
                copyUnlessCancelled(input, output, signal)
            }
        }
    }

    private fun copyUnlessCancelled(input: InputStream, output: OutputStream, signal: CancellationSignal): Boolean {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (!signal.isCanceled) {
            val count = input.read(buffer)
            if (count < 0) return true
            output.write(buffer, 0, count)
        }
        return false
    }
}
