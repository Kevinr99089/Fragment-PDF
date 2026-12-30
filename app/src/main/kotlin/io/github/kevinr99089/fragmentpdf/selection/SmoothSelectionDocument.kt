package io.github.kevinr99089.fragmentpdf.selection

import android.annotation.SuppressLint
import android.graphics.Point
import android.graphics.PointF
import android.os.Build
import android.os.RemoteException
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresExtension
import androidx.pdf.EditablePdfDocument
import androidx.pdf.content.PageSelection
import androidx.pdf.content.SelectionBoundary
import androidx.pdf.utils.toAndroidClass
import androidx.pdf.utils.toContentClass

@SuppressLint("RestrictedApi")
@RequiresApi(Build.VERSION_CODES.R)
@RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
class SmoothSelectionDocument(
    private val document: EditablePdfDocument,
    private val engine: TextEngineClient,
) : EditablePdfDocument by document {

    private val queue = SelectionQueue()

    override suspend fun getSelectionBounds(pageNumber: Int, start: PointF, stop: PointF): PageSelection? =
        getSelectionBounds(pageNumber, start.toBoundary(), stop.toBoundary())

    override suspend fun getSelectionBounds(
        pageNumber: Int,
        start: SelectionBoundary,
        stop: SelectionBoundary,
    ): PageSelection? = select(pageNumber, start, stop) { document.getSelectionBounds(pageNumber, start, stop) }

    override suspend fun getSelectAllSelectionBounds(pageNumber: Int): PageSelection? =
        select(pageNumber, SelectionBoundary(index = 0), SelectionBoundary(index = Int.MAX_VALUE)) {
            document.getSelectAllSelectionBounds(pageNumber)
        }

    override fun close() {
        engine.close()
        document.close()
    }

    private suspend fun select(
        page: Int,
        start: SelectionBoundary,
        stop: SelectionBoundary,
        fallback: suspend () -> PageSelection?,
    ): PageSelection? = queue.run {
        if (!engine.isReady) {
            engine.start()
            return@run fallback()
        }
        try {
            engine.select(page, start.toAndroidClass(), stop.toAndroidClass())?.toContentClass()
        } catch (_: RemoteException) {
            fallback()
        }
    }

    private fun PointF.toBoundary() = SelectionBoundary(point = Point(x.toInt(), y.toInt()))
}
