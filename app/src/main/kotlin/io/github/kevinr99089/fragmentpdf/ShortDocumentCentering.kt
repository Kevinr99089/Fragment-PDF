package io.github.kevinr99089.fragmentpdf

import android.animation.ValueAnimator
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import androidx.pdf.PdfPoint
import androidx.pdf.view.PdfView
import kotlin.math.abs
import kotlin.math.roundToInt

class ShortDocumentCentering(private val view: PdfView) : ViewTreeObserver.OnPreDrawListener {

    private var documentEnd: PdfPoint? = null
    private var bottomPadding = view.paddingBottom
    private var glide: ValueAnimator? = null
    private var glideOffset = 0

    fun setLastPage(index: Int, height: Int) {
        documentEnd = PdfPoint(index, 0f, height.toFloat())
        view.invalidate()
    }

    fun clear() {
        documentEnd = null
        glide?.cancel()
        glideOffset = 0
    }

    override fun onPreDraw(): Boolean {
        val position = view.scrollY
        val target = allowedPosition(position)
        if (view.paddingBottom != bottomPadding) {
            val end = visibleEnd(position)
            bottomPadding = view.paddingBottom
            if (end != null && target >= 0) {
                slideEnd(end, (view.height - bottomPadding).toFloat())
            } else {
                glideFrom(position - target)
            }
        }
        val allowed = target + glideOffset
        if (abs(allowed - position) > 1) view.scrollTo(view.scrollX, allowed)
        return true
    }

    /** Where a long document ends on screen, when its end was in view above the controls. */
    private fun visibleEnd(position: Int): Float? {
        val lastPage = documentEnd ?: return null
        if (position < 0 || view.firstVisiblePage + view.visiblePagesCount <= lastPage.pageNum) return null
        return view.pdfToViewPoint(lastPage)?.y?.takeIf { it <= view.height - bottomPadding + 2 }
    }

    private fun slideEnd(from: Float, to: Float) {
        glide?.cancel()
        glideOffset = 0
        glide = ValueAnimator.ofFloat(from, to).apply {
            duration = GLIDE_MS
            interpolator = GLIDE_INTERPOLATOR
            addUpdateListener {
                val end = documentEnd?.let(view::pdfToViewPoint)?.y ?: return@addUpdateListener
                view.scrollBy(0, (end - it.animatedValue as Float).roundToInt())
            }
            start()
        }
    }

    private fun glideFrom(offset: Int) {
        glide?.cancel()
        glideOffset = offset
        if (offset == 0) return
        glide = ValueAnimator.ofInt(offset, 0).apply {
            duration = GLIDE_MS
            interpolator = GLIDE_INTERPOLATOR
            addUpdateListener {
                glideOffset = it.animatedValue as Int
                view.invalidate()
            }
            start()
        }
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
        const val GLIDE_MS = 300L
        val GLIDE_INTERPOLATOR = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
        val DOCUMENT_START = PdfPoint(0, 0f, 0f)
    }
}
