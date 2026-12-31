package io.github.kevinr99089.fragmentpdf.watermark

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.sqrt

/** Repeats a text diagonally over a whole page, readable on light and dark pages alike. */
class Watermark(private val text: String) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(135, 105, 105, 105) }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(70, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }

    fun draw(canvas: Canvas, width: Int, height: Int) {
        if (text.isBlank()) return
        val textSize = sqrt(width.toFloat() * height) * TEXT_SCALE
        fill.textSize = textSize
        outline.textSize = textSize
        outline.strokeWidth = textSize * OUTLINE_SCALE

        val textWidth = fill.measureText(text)
        val columnWidth = textWidth + textSize * COLUMN_GAP
        val rowHeight = textSize * ROW_HEIGHT
        val reach = hypot(width.toFloat(), height.toFloat()) / 2
        val rows = ceil(reach / rowHeight).toInt()
        val columns = ceil(reach / columnWidth).toInt() + 1

        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.rotate(ANGLE)
        for (row in -rows..rows) {
            val shift = if (row % 2 == 0) 0f else columnWidth / 2
            for (column in -columns..columns) {
                val x = column * columnWidth + shift - textWidth / 2
                val y = row * rowHeight + textSize / 3
                canvas.drawText(text, x, y, outline)
                canvas.drawText(text, x, y, fill)
            }
        }
        canvas.restore()
    }

    private companion object {
        const val ANGLE = -45f
        const val TEXT_SCALE = 0.028f
        const val OUTLINE_SCALE = 0.12f
        const val COLUMN_GAP = 3f
        const val ROW_HEIGHT = 4.5f
    }
}
