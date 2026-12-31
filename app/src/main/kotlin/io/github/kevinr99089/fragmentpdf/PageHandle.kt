@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package io.github.kevinr99089.fragmentpdf

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ShapeDrawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.TextView
import androidx.core.graphics.createBitmap
import androidx.core.view.ViewCompat
import androidx.core.view.isInvisible
import androidx.pdf.view.PdfView
import androidx.pdf.view.fastscroll.FastScrollCalculator
import androidx.pdf.view.fastscroll.FastScroller
import kotlin.math.ceil

/**
 * Shows the current page along the edge of the screen, and goes through the document when dragged.
 *
 * The library keeps computing the position and the visibility, but no longer draws anything itself.
 */
@SuppressLint("RestrictedApi", "ClickableViewAccessibility")
class PageHandle(
    private val pages: PdfView,
    private val handle: View,
    private val host: Host,
) : ViewTreeObserver.OnPreDrawListener, View.OnTouchListener {

    interface Host {
        val isLoading: Boolean
        fun onHandleDragged(isDragged: Boolean)
    }

    private var room = 0f..0f
    private var roomWhileReading = 0f..0f

    private val glass = handle.findViewById<View>(R.id.page_handle_glass)
    private val label = handle.findViewById<TextView>(R.id.page_label)
    private val margin = handle.resources.getDimensionPixelSize(R.dimen.page_handle_margin)
    private val height = handle.resources.getDimensionPixelSize(R.dimen.page_handle_height)
    private val calculator = FastScrollCalculator(pages.context)
    private val nowhere = Canvas(createBitmap(1, 1))
    private var measuredPageCount = 0
    private var grip: Grip? = null
    private var fingerPosition: Float? = null

    /** The document may turn out longer than expected while it is being read: the handle catches up smoothly. */
    private var drift = 0f
    private var catchUp: ValueAnimator? = null

    init {
        pages.fastScrollVerticalThumbDrawable = emptyDrawable()
        pages.fastScrollPageIndicatorBackgroundDrawable = emptyDrawable()
        pages.fastScrollVerticalThumbMarginEnd = margin
        pages.fastScrollPageIndicatorMarginEnd = margin
        handle.setOnTouchListener(this)
        handle.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            keepBackGestureAway(right - left, bottom - top)
        }
    }

    /** The handle stays between the bars when they are there, and goes from end to end when they are not. */
    fun setRoom(current: IntRange, whileReading: IntRange) {
        roomWhileReading = whileReading.forHandle()
        val newRoom = current.forHandle()
        if (newRoom == room) return
        room = newRoom
        if (handle.isInvisible || grip != null) return
        pages.fastScroller?.let { catchUpFrom(handle.translationY - it.position()) }
    }

    override fun onPreDraw(): Boolean {
        val scroller = pages.fastScroller
        val isScrollable = scroller != null && scroller.update()
        val isShown = isScrollable && (grip != null || !host.isLoading)
        if (isShown) {
            showPage(scroller.fastScrollDrawer.currentPageIndicatorLabel)
            handle.alpha = if (grip != null) 1f else scroller.fastScrollDrawer.alpha / 255f
            val position = fingerPosition ?: (scroller.position() + drift)
            if (handle.translationY != position) {
                handle.translationY = position
                glass.invalidate()
            }
        }
        if (handle.isInvisible == isShown) handle.isInvisible = !isShown
        return true
    }

    override fun onTouch(view: View, event: MotionEvent): Boolean {
        val scroller = pages.fastScroller ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                catchUp?.cancel()
                drift = 0f
                val position = handle.translationY
                fingerPosition = position
                grip = Grip(event.rawY, position, scroller.fraction(), roomWhileReading.including(position))
                pages.stopFling(event)
                pages.touchThumb(event, MotionEvent.ACTION_DOWN, scroller.fastScrollY + 1f)
                host.onHandleDragged(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val grip = grip ?: return true
                val position = grip.positionAt(event.rawY)
                if (position == fingerPosition) return true
                fingerPosition = position
                pages.touchThumb(event, MotionEvent.ACTION_MOVE, scroller.range().positionAt(grip.fractionAt(position)))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pages.touchThumb(event, MotionEvent.ACTION_UP, scroller.fastScrollY.toFloat())
                grip = null
                fingerPosition = null
                host.onHandleDragged(false)
                catchUpFrom(handle.translationY - scroller.position())
                scroller.show { pages.postInvalidate() }
            }
        }
        return true
    }

    /** Lets the library compute where the handle belongs, and tells whether there is one to show. */
    private fun FastScroller.update(): Boolean {
        if (grip != null) fastScrollDrawer.alpha = 255
        fastScrollDrawer.thumbBounds.setEmpty()
        pages.drawFastScroller(nowhere)
        return !fastScrollDrawer.thumbBounds.isEmpty
    }

    private fun FastScroller.fraction() = range().fractionAt(fastScrollY.toFloat())

    private fun FastScroller.position() = room.positionAt(fraction())

    private fun catchUpFrom(distance: Float) {
        catchUp?.cancel()
        drift = distance
        catchUp = ValueAnimator.ofFloat(distance, 0f).apply {
            duration = CATCH_UP_MS
            addUpdateListener {
                drift = it.animatedValue as Float
                pages.invalidate()
            }
            start()
        }
    }

    private fun showPage(text: String) {
        val pageCount = pages.pdfDocument?.pageCount ?: return
        if (pageCount != measuredPageCount) {
            measuredPageCount = pageCount
            label.minWidth = ceil(label.paint.measureText("$pageCount / $pageCount")).toInt()
        }
        if (label.text.toString() != text) label.text = text
    }

    /** A finger on the page stops it, but the library ignores the handle when it does so. */
    private fun PdfView.stopFling(source: MotionEvent) {
        touch(source, MotionEvent.ACTION_DOWN, 0f, 0f)
        touch(source, MotionEvent.ACTION_CANCEL, 0f, 0f)
    }

    private fun PdfView.touchThumb(source: MotionEvent, action: Int, position: Float) =
        touch(source, action, width - margin - 0.5f, paddingTop + position)

    private fun PdfView.touch(source: MotionEvent, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(source.downTime, source.eventTime, action, x, y, 0)
        dispatchTouchEvent(event)
        event.recycle()
    }

    private fun FastScroller.range(): ClosedFloatingPointRange<Float> {
        val area = pages.height - pages.paddingTop - pages.paddingBottom
        val thumb = fastScrollDrawer.thumbHeightPx
        val first = calculator.constrainScrollPosition(0f, area, thumb)
        return first.toFloat()..calculator.constrainScrollPosition(area.toFloat(), area, thumb).toFloat()
    }

    private fun IntRange.forHandle() = first.toFloat()..maxOf(first, last - height).toFloat()

    private fun keepBackGestureAway(width: Int, height: Int) {
        ViewCompat.setSystemGestureExclusionRects(handle, listOf(Rect(0, 0, width, height)))
    }

    private fun emptyDrawable() = ShapeDrawable().apply {
        intrinsicWidth = 1
        intrinsicHeight = height
        paint.color = Color.TRANSPARENT
    }

    /** Reaches both ends of the document at both ends of the screen, wherever the handle was picked up. */
    private class Grip(
        private val finger: Float,
        private val position: Float,
        private val fraction: Float,
        private val room: ClosedFloatingPointRange<Float>,
    ) {
        fun positionAt(finger: Float) = (position + finger - this.finger).coerceIn(room)

        fun fractionAt(position: Float) =
            if (position < this.position) {
                fraction * (room.start..this.position).fractionAt(position)
            } else {
                (fraction..1f).positionAt((this.position..room.endInclusive).fractionAt(position))
            }
    }

    private companion object {
        const val CATCH_UP_MS = 200L

        fun ClosedFloatingPointRange<Float>.positionAt(fraction: Float) = start + (endInclusive - start) * fraction

        fun ClosedFloatingPointRange<Float>.fractionAt(position: Float) =
            if (endInclusive > start) ((position - start) / (endInclusive - start)).coerceIn(0f, 1f) else 0f

        fun ClosedFloatingPointRange<Float>.including(position: Float) =
            minOf(start, position)..maxOf(endInclusive, position)
    }
}
