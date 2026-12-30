package io.github.kevinr99089.fragmentpdf.selection

import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.graphics.pdf.models.selection.PageSelection
import android.graphics.pdf.models.selection.SelectionBoundary
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresExtension

interface TextPage : AutoCloseable {
    fun select(start: SelectionBoundary, stop: SelectionBoundary): PageSelection?
}

interface TextDocument : AutoCloseable {
    fun openPage(index: Int): TextPage
}

@RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
fun openTextDocument(file: ParcelFileDescriptor, password: String?): TextDocument {
    val options = LoadParams.Builder().setPassword(password).build()
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        CurrentTextDocument(PdfRenderer(file, options))
    } else {
        LegacyTextDocument(PdfRendererPreV(file, options))
    }
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private class CurrentTextDocument(private val renderer: PdfRenderer) : TextDocument {
    override fun openPage(index: Int) = object : TextPage {
        private val page = renderer.openPage(index)
        override fun select(start: SelectionBoundary, stop: SelectionBoundary) = page.selectContent(start, stop)
        override fun close() = page.close()
    }

    override fun close() = renderer.close()
}

@RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
private class LegacyTextDocument(private val renderer: PdfRendererPreV) : TextDocument {
    override fun openPage(index: Int) = object : TextPage {
        private val page = renderer.openPage(index)
        override fun select(start: SelectionBoundary, stop: SelectionBoundary) = page.selectContent(start, stop)
        override fun close() = page.close()
    }

    override fun close() = renderer.close()
}
