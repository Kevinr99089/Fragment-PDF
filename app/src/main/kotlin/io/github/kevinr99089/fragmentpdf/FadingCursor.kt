package io.github.kevinr99089.fragmentpdf

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import androidx.annotation.ColorInt
import androidx.annotation.Px
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min

class FadingCursor(
    private val field: View,
    @param:ColorInt color: Int,
    @field:Px private val thickness: Int,
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private var shownAt = 0L
    private var drawnAt = 0L

    override fun draw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (now - drawnAt > HIDDEN_AFTER_MS) shownAt = now
        drawnAt = now
        paint.alpha = (opacity(now - shownAt) * 255).toInt()
        val radius = bounds.width() / 2f
        canvas.drawRoundRect(
            bounds.left.toFloat(),
            bounds.top.toFloat(),
            bounds.right.toFloat(),
            bounds.bottom.toFloat(),
            radius,
            radius,
            paint,
        )
        field.postInvalidateOnAnimation()
    }

    override fun onBoundsChange(bounds: Rect) {
        val now = SystemClock.uptimeMillis()
        shownAt = now - FADE_MS
        drawnAt = now
    }

    override fun getIntrinsicWidth() = thickness

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        private const val SYSTEM_BLINK_MS = 500L
        private const val FADE_MS = 200L
        private const val HIDDEN_AFTER_MS = 150L

        fun opacity(elapsedMs: Long): Float {
            val untilHidden = SYSTEM_BLINK_MS - elapsedMs
            val progress = (min(elapsedMs, untilHidden).toFloat() / FADE_MS).coerceIn(0f, 1f)
            return (1f - cos(progress * PI.toFloat())) / 2f
        }
    }
}
