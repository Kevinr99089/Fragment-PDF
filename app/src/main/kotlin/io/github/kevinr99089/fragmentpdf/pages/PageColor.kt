@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package io.github.kevinr99089.fragmentpdf.pages

import android.graphics.Bitmap
import android.graphics.Color
import androidx.annotation.ColorInt
import androidx.pdf.view.BLANK_PAINT

/** Paints the pages that are not ready yet in the color of the document instead of white. */
object PageColor {

    private const val SAMPLES_PER_SIDE = 8

    @get:ColorInt
    val current: Int
        get() = BLANK_PAINT.color

    fun reset() {
        BLANK_PAINT.color = Color.BLACK
    }

    fun follow(page: Bitmap) {
        BLANK_PAINT.color = background(page)
    }

    @ColorInt
    fun background(page: Bitmap): Int {
        val right = page.width - 1
        val bottom = page.height - 1
        val colors = (0..SAMPLES_PER_SIDE).flatMap { step ->
            val x = right * step / SAMPLES_PER_SIDE
            val y = bottom * step / SAMPLES_PER_SIDE
            listOf(page.getPixel(x, 0), page.getPixel(x, bottom), page.getPixel(0, y), page.getPixel(right, y))
        }
        return colors.groupingBy { it }.eachCount().maxBy { it.value }.key or 0xFF000000.toInt()
    }
}
