package io.github.kevinr99089.fragmentpdf.watermark

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Size
import io.github.kevinr99089.fragmentpdf.pages.PreloadingDocument
import java.io.OutputStream
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Turns every page into an image that includes the watermark, so that it cannot simply be taken off. */
class WatermarkedCopy(private val document: PreloadingDocument, text: String) {

    private val watermark = Watermark(text)

    suspend fun writeTo(output: OutputStream, onPageAdded: (Int) -> Unit) {
        val writer = ImagePdfWriter(output)
        repeat(document.pageCount) { page ->
            currentCoroutineContext().ensureActive()
            val pageSize = document.getPageInfo(page).let { Size(it.width, it.height) }
            writer.addPage(drawPage(page, imageSize(pageSize)), pageSize)
            onPageAdded(page + 1)
        }
        writer.finish()
    }

    private suspend fun drawPage(page: Int, size: Size): Bitmap {
        val original = document.drawPage(page, size)
        val image = if (original.isMutable) original else original.copy(Bitmap.Config.ARGB_8888, true)
        watermark.draw(Canvas(image), image.width, image.height)
        return image
    }

    companion object {
        private const val RESOLUTION = 200f / 72f
        private const val MAX_PIXELS = 9_000_000f

        fun imageSize(page: Size): Size {
            val scale = min(RESOLUTION, sqrt(MAX_PIXELS / (page.width.toFloat() * page.height)))
            return Size((page.width * scale).roundToInt().coerceAtLeast(1), (page.height * scale).roundToInt().coerceAtLeast(1))
        }
    }
}
