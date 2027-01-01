@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package io.github.kevinr99089.fragmentpdf.pages

import android.annotation.SuppressLint
import android.view.ViewTreeObserver
import androidx.pdf.PdfDocument
import androidx.pdf.view.PageManager
import androidx.pdf.view.PdfView
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Keeps zoomed pages sharp while a finger holds them or the page handle.
 *
 * The library only draws the details once the finger has left the page, and forgets to do so after the handle was used.
 * It needs no help before the first touch: drawing a page that is still being laid out would only slow down the opening.
 */
@SuppressLint("RestrictedApi")
class PageSharpener(private val pages: PdfView) :
    ViewTreeObserver.OnPreDrawListener, PdfView.OnGestureStateChangedListener {

    private var seen = Position(0, 0, 0f)
    private var sharpZoom = 0f
    private var isWatching = false
    private var touchedDocument: PdfDocument? = null

    override fun onPreDraw(): Boolean {
        if (position() != seen) watch()
        return true
    }

    override fun onGestureStateChanged(newState: Int) {
        touchedDocument = pages.pdfDocument
        if (newState == PdfView.GESTURE_STATE_IDLE) watch()
    }

    private fun watch() {
        if (isWatching || !isTouched()) return
        isWatching = true
        pages.postDelayed(::check, INTERVAL_MS)
    }

    private fun check() {
        isWatching = false
        if (!pages.isAttachedToWindow || !isTouched()) return
        val previous = seen
        val current = position().also { seen = it }
        val isSlow = current.distanceTo(previous) <= pages.height * SLOW_DISTANCE
        val isReady = current.zoom == previous.zoom && isSlow && !isTrembling(current.zoom)
        val isSharpened = isReady && sharpen(current.zoom)
        if (current != previous || isReady && !isSharpened) watch()
    }

    /** Two fingers never hold a page perfectly still: starting over for so little would make it flicker. */
    private fun isTrembling(zoom: Float) =
        !isIdle() && zoom != sharpZoom && abs(zoom - sharpZoom) < sharpZoom * TREMBLING

    private fun sharpen(zoom: Float): Boolean {
        val layout = pages.pageLayoutManager ?: return true
        val manager = pageManager.get(pages) as PageManager? ?: return true
        sharpZoom = zoom
        manager.updatePageVisibilities(layout.visiblePageAreas, zoom, isIdle(), layout.layingOutPages)
        return !layout.layingOutPages
    }

    private fun isTouched() = touchedDocument != null && touchedDocument === pages.pdfDocument

    private fun isIdle() = pages.gestureState == PdfView.GESTURE_STATE_IDLE

    private fun position() = Position(pages.scrollX, pages.scrollY, pages.zoom)

    private data class Position(val x: Int, val y: Int, val zoom: Float) {
        fun distanceTo(other: Position) = hypot((x - other.x).toFloat(), (y - other.y).toFloat())
    }

    private companion object {
        const val INTERVAL_MS = 80L
        const val SLOW_DISTANCE = 0.1f
        const val TREMBLING = 0.02f

        val pageManager = PdfView::class.java.getDeclaredField("pageManager").apply { isAccessible = true }
    }
}
