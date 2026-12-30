package io.github.kevinr99089.fragmentpdf.selection

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import androidx.pdf.EditablePdfDocument
import androidx.pdf.PdfDocument
import androidx.pdf.PdfLoader
import androidx.pdf.RenderParams

class SmoothSelectionLoader(context: Context, private val loader: PdfLoader) : PdfLoader {

    private val context = context.applicationContext

    override suspend fun openDocument(uri: Uri, password: String?): PdfDocument =
        loader.openDocument(uri, password).withSmoothSelection(uri, password)

    override suspend fun openDocument(
        uri: Uri,
        fileDescriptor: ParcelFileDescriptor,
        password: String?,
        renderParams: RenderParams,
    ): PdfDocument = loader.openDocument(uri, fileDescriptor, password, renderParams)

    private fun PdfDocument.withSmoothSelection(uri: Uri, password: String?): PdfDocument {
        val canSelectText = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13
        if (!canSelectText || this !is EditablePdfDocument) return this
        return SmoothSelectionDocument(this, TextEngineClient(context, uri, password))
    }
}
