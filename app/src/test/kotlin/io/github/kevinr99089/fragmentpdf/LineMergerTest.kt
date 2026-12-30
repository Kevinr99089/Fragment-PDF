package io.github.kevinr99089.fragmentpdf

import android.graphics.RectF
import io.github.kevinr99089.fragmentpdf.selection.mergeLines
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LineMergerTest {

    @Test
    fun `merges the letters of a line`() {
        val letters = List(20) { RectF(it * 5f, 10f, it * 5f + 4f, 18f) }
        assertEquals(listOf(RectF(0f, 10f, 99f, 18f)), mergeLines(letters))
    }

    @Test
    fun `keeps lines and columns apart`() {
        val firstLine = RectF(0f, 0f, 40f, 8f)
        val secondLine = RectF(0f, 10f, 40f, 18f)
        val otherColumn = RectF(90f, 10f, 130f, 18f)
        val areas = listOf(firstLine, secondLine, otherColumn)
        assertEquals(areas, mergeLines(areas))
    }

    @Test
    fun `accepts letters of different heights`() {
        val letters = listOf(RectF(0f, 2f, 4f, 10f), RectF(4f, 5f, 8f, 10f), RectF(8f, 5f, 12f, 12f))
        assertEquals(listOf(RectF(0f, 2f, 12f, 12f)), mergeLines(letters))
    }
}
