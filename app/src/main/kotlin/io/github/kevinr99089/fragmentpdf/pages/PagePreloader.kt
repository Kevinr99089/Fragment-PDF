package io.github.kevinr99089.fragmentpdf.pages

import android.graphics.Bitmap
import android.util.Size
import androidx.pdf.PdfDocument.BitmapSource
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Draws the pages around the one being read, so that they are ready before they reach the screen. */
class PagePreloader(
    private val pageCount: Int,
    private val scope: CoroutineScope,
    private val openSource: (Int) -> BitmapSource,
    private val measure: suspend (Int) -> Size,
) {

    @Volatile
    var zoom = 0f

    private class Preparation(val size: Size, val source: BitmapSource, val bitmap: Deferred<Bitmap?>)

    private val prepared = HashMap<Int, Preparation>()
    private val shown = HashMap<Int, Int>()
    private val dimensions = ConcurrentHashMap<Int, Size>()
    private var preparing: Job? = null

    fun onSourceOpened(page: Int) = synchronized(this) {
        shown[page] = (shown[page] ?: 0) + 1
    }

    fun onSourceClosed(page: Int) = synchronized(this) {
        val remaining = (shown[page] ?: 1) - 1
        if (remaining > 0) shown[page] = remaining else shown.remove(page)
    }

    suspend fun take(page: Int, size: Size): Bitmap? {
        val preparation = synchronized(this) { prepared[page] } ?: return null
        val bitmap = if (preparation.size == size) preparation.bitmap.await() else null
        synchronized(this) { if (prepared[page] === preparation) prepared.remove(page) }
        if (bitmap == null) preparation.bitmap.cancel()
        return bitmap
    }

    fun prepareAround(page: Int, size: Size) = synchronized(this) {
        discard { abs(it - page) > RADIUS }
        preparing?.cancel()
        preparing = scope.launch {
            for (distance in 1..RADIUS) {
                prepare(page + distance, page, size)
                prepare(page - distance, page, size)
            }
        }
    }

    fun close() = synchronized(this) { discard { true } }

    private suspend fun prepare(page: Int, neighbor: Int, neighborSize: Size) {
        if (page !in 0 until pageCount || !isMissing(page)) return
        val size = sizeOf(page, neighbor, neighborSize) ?: return
        currentCoroutineContext().ensureActive()
        val preparation = synchronized(this) {
            if (!isMissing(page)) return
            val source = openSource(page)
            Preparation(size, source, scope.async { draw(source, size) }).also { prepared[page] = it }
        }
        preparation.bitmap.await()
    }

    private suspend fun draw(source: BitmapSource, size: Size): Bitmap? = try {
        source.getBitmap(size)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private suspend fun sizeOf(page: Int, neighbor: Int, neighborSize: Size): Size? {
        val zoom = zoom
        val own = dimensionsOf(page) ?: return null
        val reference = dimensionsOf(neighbor) ?: return null
        return when {
            own == reference -> neighborSize
            reference.scaledBy(zoom) == neighborSize -> own.scaledBy(zoom)
            else -> null
        }
    }

    private suspend fun dimensionsOf(page: Int): Size? = dimensions[page] ?: try {
        measure(page).also { dimensions[page] = it }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private fun isMissing(page: Int) = synchronized(this) { page !in shown && page !in prepared }

    private fun discard(isUseless: (Int) -> Boolean) {
        val pages = prepared.keys.filter(isUseless)
        for (page in pages) {
            val preparation = prepared.remove(page) ?: continue
            preparation.bitmap.cancel()
            if (page !in shown) preparation.source.close()
        }
    }

    private fun Size.scaledBy(zoom: Float) = Size((width * zoom).roundToInt(), (height * zoom).roundToInt())

    companion object {
        const val RADIUS = 2
    }
}
