package io.github.kevinr99089.fragmentpdf.pages

import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.pdf.EditablePdfDocument
import androidx.pdf.PdfDocument
import androidx.pdf.PdfLoader
import androidx.pdf.RenderParams

class PreloadingLoader(private val loader: PdfLoader) : PdfLoader {

    override suspend fun openDocument(uri: Uri, password: String?): PdfDocument =
        loader.openDocument(uri, password).withPreloading()

    override suspend fun openDocument(
        uri: Uri,
        fileDescriptor: ParcelFileDescriptor,
        password: String?,
        renderParams: RenderParams,
    ): PdfDocument = loader.openDocument(uri, fileDescriptor, password, renderParams).withPreloading()

    private fun PdfDocument.withPreloading(): PdfDocument {
        PageColor.reset()
        return if (this is EditablePdfDocument) PreloadingDocument(this) else this
    }
}
