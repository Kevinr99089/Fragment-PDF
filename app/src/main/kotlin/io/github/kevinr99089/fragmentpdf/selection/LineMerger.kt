package io.github.kevinr99089.fragmentpdf.selection

import android.graphics.RectF
import android.graphics.pdf.content.PdfPageTextContent
import android.graphics.pdf.models.selection.PageSelection
import android.os.Build
import androidx.annotation.RequiresExtension
import kotlin.math.max
import kotlin.math.min

private const val MIN_SHARED_HEIGHT = 0.5f
private const val MAX_GAP = 0.6f

@RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
fun PageSelection.withMergedLines(): PageSelection =
    PageSelection(page, start, stop, selectedTextContents.map { PdfPageTextContent(it.text, mergeLines(it.bounds)) })

fun mergeLines(areas: List<RectF>): List<RectF> {
    val lines = mutableListOf<RectF>()
    for (area in areas) {
        val line = lines.lastOrNull()
        if (line != null && line.isContinuedBy(area)) line.union(area) else lines += RectF(area)
    }
    return lines
}

private fun RectF.isContinuedBy(next: RectF): Boolean {
    val sharedHeight = min(bottom, next.bottom) - max(top, next.top)
    val gap = max(left, next.left) - min(right, next.right)
    val height = max(height(), next.height())
    return sharedHeight >= min(height(), next.height()) * MIN_SHARED_HEIGHT && gap <= height * MAX_GAP
}
