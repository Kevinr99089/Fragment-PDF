package io.github.kevinr99089.fragmentpdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.util.Size
import androidx.pdf.PdfDocument.BitmapSource
import io.github.kevinr99089.fragmentpdf.pages.PageColor
import io.github.kevinr99089.fragmentpdf.pages.PagePreloader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PagePreloaderTest {

    private val drawn = mutableListOf<Pair<Int, Size>>()
    private val closed = mutableListOf<Int>()
    private val sizes = mutableMapOf<Int, Size>()
    private val preloader = PagePreloader(
        pageCount = 7,
        scope = CoroutineScope(Job() + Dispatchers.Unconfined),
        openSource = ::Source,
        measure = { sizes[it] ?: PAGE },
    )

    @Test
    fun `draws the closest pages first`() {
        preloader.onSourceOpened(3)
        preloader.prepareAround(3, PAGE)
        assertEquals(listOf(4, 2, 5, 1), drawn.map { it.first })
    }

    @Test
    fun `stays inside the document`() {
        preloader.onSourceOpened(0)
        preloader.prepareAround(0, PAGE)
        assertEquals(listOf(1, 2), drawn.map { it.first })
    }

    @Test
    fun `gives a prepared page only once and does not draw it again while it is shown`() = runBlocking {
        preloader.onSourceOpened(3)
        preloader.prepareAround(3, PAGE)
        preloader.onSourceOpened(4)
        assertNotNull(preloader.take(4, PAGE))
        assertNull(preloader.take(4, PAGE))
        preloader.prepareAround(4, PAGE)
        assertEquals(listOf(4, 2, 5, 1, 6), drawn.map { it.first })
    }

    @Test
    fun `forgets pages that are far away`() = runBlocking {
        preloader.onSourceOpened(1)
        preloader.prepareAround(1, PAGE)
        preloader.prepareAround(6, PAGE)
        assertNull(preloader.take(2, PAGE))
        assertEquals(setOf(0, 2, 3), closed.toSet())
    }

    @Test
    fun `follows the zoom when pages have different sizes`() {
        sizes[4] = Size(50, 60)
        preloader.zoom = 2f
        preloader.onSourceOpened(3)
        preloader.prepareAround(3, Size(200, 400))
        assertEquals(Size(100, 120), drawn.first { it.first == 4 }.second)
    }

    @Test
    fun `ignores a page prepared at another size`() = runBlocking {
        preloader.onSourceOpened(3)
        preloader.prepareAround(3, PAGE)
        assertNull(preloader.take(4, Size(300, 600)))
    }

    @Test
    fun `finds the background of a page`() {
        val page = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888)
        page.eraseColor(NIGHT)
        for (x in 20..80) for (y in 0..150) page.setPixel(x, y, Color.WHITE)
        assertEquals(NIGHT, PageColor.background(page))
    }

    private inner class Source(override val pageNumber: Int) : BitmapSource {
        override suspend fun getBitmap(scaledPageSizePx: Size, tileRegion: Rect?): Bitmap {
            drawn += pageNumber to scaledPageSizePx
            return Bitmap.createBitmap(scaledPageSizePx.width, scaledPageSizePx.height, Bitmap.Config.ARGB_8888)
        }

        override fun close() {
            closed += pageNumber
        }
    }

    private companion object {
        val PAGE = Size(100, 200)
        val NIGHT = Color.rgb(12, 12, 20)
    }
}
