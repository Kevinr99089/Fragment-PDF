package io.github.kevinr99089.fragmentpdf

import android.view.ViewTreeObserver
import androidx.pdf.PdfPoint
import androidx.pdf.view.PdfView
import kotlin.math.abs
import kotlin.math.roundToInt

class ShortDocumentCentering(private val view: PdfView) : ViewTreeObserver.OnPreDrawListener {

    private var documentEnd: PdfPoint? = null

    fun setLastPage(index: Int, height: Int) {
        documentEnd = PdfPoint(index, 0f, height.toFloat())
        view.invalidate()
    }

    fun clear() {
        documentEnd = null
    }

    override fun onPreDraw(): Boolean {
        val position = view.scrollY
        val allowed = allowedPosition(position)
        if (abs(allowed - position) > 1) view.scrollTo(view.scrollX, allowed)
        return true
    }

    private fun allowedPosition(position: Int): Int {
        val lastPage = documentEnd ?: return position
        if (view.firstVisiblePage + view.visiblePagesCount <= lastPage.pageNum) return position
        val end = view.pdfToViewPoint(lastPage) ?: return position
        val start = view.pdfToViewPoint(DOCUMENT_START) ?: return position
        val available = view.height - view.paddingTop - view.paddingBottom
        val freeSpace = available - (end.y - start.y)
        return if (freeSpace > 0) -(freeSpace / 2).roundToInt() else maxOf(position, 0)
    }

    private companion object {
        val DOCUMENT_START = PdfPoint(0, 0f, 0f)
    }
}
