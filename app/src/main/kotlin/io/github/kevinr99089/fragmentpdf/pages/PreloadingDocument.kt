package io.github.kevinr99089.fragmentpdf.pages

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Size
import androidx.pdf.EditablePdfDocument
import androidx.pdf.PdfDocument
import androidx.pdf.PdfDocument.BitmapSource
import androidx.pdf.PdfDocument.PageInfo
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

@SuppressLint("RestrictedApi")
class PreloadingDocument(
    private val document: EditablePdfDocument,
) : EditablePdfDocument by document {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val preloader = PagePreloader(
        pageCount = document.pageCount,
        scope = scope,
        openSource = document::getPageBitmapSource,
        measure = { page -> getPageInfo(page).let { Size(it.width, it.height) } },
    )
    private val measuredPages = ConcurrentHashMap<Int, PageInfo>()

    fun setZoom(zoom: Float) {
        preloader.zoom = zoom
    }

    suspend fun drawPage(page: Int, size: Size): Bitmap = document.getPageBitmapSource(page).use { it.getBitmap(size) }

    override suspend fun getPageInfo(pageNumber: Int): PageInfo =
        getPageInfo(pageNumber, PdfDocument.PAGE_INFO_EXCLUDE_FORM_WIDGETS)

    override suspend fun getPageInfo(pageNumber: Int, pageInfoFlags: Long): PageInfo {
        if (pageInfoFlags != PdfDocument.PAGE_INFO_EXCLUDE_FORM_WIDGETS) {
            return document.getPageInfo(pageNumber, pageInfoFlags)
        }
        return measuredPages[pageNumber]
            ?: document.getPageInfo(pageNumber, pageInfoFlags).also { measuredPages[pageNumber] = it }
    }

    override fun getPageBitmapSource(pageNumber: Int): BitmapSource =
        PreloadingSource(document.getPageBitmapSource(pageNumber))

    override fun close() {
        preloader.close()
        scope.cancel()
        document.close()
    }

    private inner class PreloadingSource(private val source: BitmapSource) : BitmapSource by source {

        init {
            preloader.onSourceOpened(pageNumber)
        }

        override suspend fun getBitmap(scaledPageSizePx: Size, tileRegion: Rect?): Bitmap {
            if (tileRegion != null) return source.getBitmap(scaledPageSizePx, tileRegion)
            val bitmap = preloader.take(pageNumber, scaledPageSizePx) ?: source.getBitmap(scaledPageSizePx)
            PageColor.follow(bitmap)
            preloader.prepareAround(pageNumber, scaledPageSizePx)
            return bitmap
        }

        override fun close() {
            preloader.onSourceClosed(pageNumber)
            source.close()
        }
    }
}
