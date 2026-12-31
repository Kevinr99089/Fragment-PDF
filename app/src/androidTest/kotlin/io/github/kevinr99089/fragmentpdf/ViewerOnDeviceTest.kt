package io.github.kevinr99089.fragmentpdf

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PointF
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.pdf.EditablePdfDocument
import androidx.pdf.PdfDocument
import androidx.pdf.PdfPoint
import androidx.pdf.SandboxedPdfLoader
import androidx.pdf.content.PageSelection
import androidx.pdf.content.PdfPageTextContent
import androidx.pdf.selection.Selection
import androidx.pdf.view.PdfView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kevinr99089.fragmentpdf.selection.SmoothSelectionLoader
import io.github.kevinr99089.fragmentpdf.watermark.WatermarkSheet
import io.github.kevinr99089.fragmentpdf.watermark.WatermarkedCopy
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.measureTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ViewerOnDeviceTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun selectsTheSameTextAsTheLibraryButFaster() = runBlocking {
        val original = SandboxedPdfLoader(context, Dispatchers.IO).openDocument(TestPdfProvider.URI)
        val smooth = SmoothSelectionLoader(context, SandboxedPdfLoader(context, Dispatchers.IO))
            .openDocument(TestPdfProvider.URI)
        assertTrue(original is EditablePdfDocument)
        smooth.select(1)
        delay(3_000)

        val expected = (1..STEPS).map { original.select(it) }
        val actual = (1..STEPS).map { smooth.select(it) }
        assertEquals(expected, actual)

        val originalTime = measureTimeMillis { repeat(STEPS) { original.select(it + 1) } } / STEPS
        val smoothTime = measureTimeMillis { repeat(STEPS) { smooth.select(it + 1) } } / STEPS
        val originalUpdates = original.countUpdatesWhileMoving()
        val smoothUpdates = smooth.countUpdatesWhileMoving()
        val areas = smooth.selectArea(PointF(80f, 660f))?.selectedContents.orEmpty()
        report("areas to draw: ${areas.sumOf { it.bounds.size }}")
        report("one selection: library $originalTime ms, smooth $smoothTime ms")
        report("updates during a 2 s drag: library $originalUpdates, smooth $smoothUpdates")
        original.close()
        smooth.close()
        assertTrue("$smoothTime ms instead of $originalTime ms", smoothTime < originalTime)
        assertTrue("$smoothUpdates updates instead of $originalUpdates", smoothUpdates > originalUpdates)
        assertTrue("Only $smoothUpdates updates", smoothUpdates > 20)
    }

    @Test
    fun selectionFollowsTheFinger() {
        val intent = Intent(context, ViewerActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setDataAndType(TestPdfProvider.URI, PDF_MIME_TYPE)
        ActivityScenario.launch<ViewerActivity>(intent).use { scenario ->
            lateinit var view: PdfView
            val updates = AtomicInteger()
            scenario.onActivity {
                view = it.findViewById(androidx.pdf.R.id.pdfView)
                view.addOnSelectionChangedListener(object : PdfView.OnSelectionChangedListener {
                    override fun onSelectionChanged(newSelection: Selection?) {
                        updates.incrementAndGet()
                    }
                })
            }
            waitUntil("document") { onMain { view.visiblePagesCount > 0 && view.height > 0 } }
            lateinit var activity: ViewerActivity
            scenario.onActivity { activity = it }
            waitUntil("end of loading") { onMain { !activity.findViewById<View>(R.id.loading).isShown } }
            SystemClock.sleep(2_000)
            takeScreenshot("start.png")
            assertCentered(view, "at startup")
            val origin = IntArray(2).also { location -> onMain { view.getLocationOnScreen(location) } }
            val word = onMain { requireNotNull(view.pdfToViewPoint(PdfPoint(0, 300f, 200f))) }
            word.offset(origin[0].toFloat(), origin[1].toFloat())
            waitUntil("first selection") {
                press(word)
                SystemClock.sleep(3_000)
                onMain { view.currentSelection != null }
            }
            SystemClock.sleep(3_000)

            val end = onMain {
                val bounds = requireNotNull(view.currentSelection).bounds.last()
                requireNotNull(view.pdfToViewPoint(PdfPoint(bounds.pageNum, bounds.right, bounds.bottom)))
            }
            val density = context.resources.displayMetrics.density
            val handle = PointF(end.x + origin[0] + 6 * density, end.y + origin[1] + 6 * density)
            val target = PointF(handle.x + 60 * density, handle.y + 60 * density)
            val before = updates.get()
            val frames = countFrames { drag(handle, target) }
            val duringDrag = updates.get() - before
            report("frames during the drag: $frames")
            SystemClock.sleep(1_000)
            val length = onMain { requireNotNull(view.currentSelection).bounds.size }
            report("on screen: $duringDrag updates during a 2 s drag, $length areas selected")
            takeScreenshot("selection.png")
            onMain { view.clearCurrentSelection() }
            report("frames while redrawing with glass: ${redraw(view)}")
            val glass = listOf(R.id.top_bar, R.id.navigation_bar, R.id.toolbar_glass, R.id.search_glass)
                .map { activity.findViewById<GlassLayout>(it) }
            onMain { glass.forEach { it.source = null } }
            report("frames while redrawing without glass: ${redraw(view)}")
            onMain { glass.forEach { it.source = activity.findViewById(R.id.glass_source) } }
            val middle = PointF(view.width / 2f, view.height * 0.35f)
            drag(middle, PointF(middle.x, middle.y + 150 * density))
            SystemClock.sleep(1_000)
            assertCentered(view, "after pulling the page down")
            assertTrue("Only $length areas", length > 3)
            assertTrue("Only $duringDrag updates for $frames frames", duringDrag >= minOf(5, frames / 3))
        }
    }

    @Test
    fun neverFlashesWhiteBetweenDarkPages() {
        val intent = Intent(context, ViewerActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setDataAndType(TestPdfProvider.DARK_URI, PDF_MIME_TYPE)
        ActivityScenario.launch<ViewerActivity>(intent).use { scenario ->
            lateinit var activity: ViewerActivity
            scenario.onActivity { activity = it }
            val view = activity.findViewById<PdfView>(androidx.pdf.R.id.pdfView)
            waitUntil("dark document") {
                onMain { view.visiblePagesCount > 0 && !activity.findViewById<View>(R.id.loading).isShown }
            }
            var flashes = 0
            repeat(250) {
                val frame = onMain {
                    view.scrollBy(0, 30)
                    Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { bitmap ->
                        view.draw(Canvas(bitmap).apply { translate(-view.scrollX.toFloat(), -view.scrollY.toFloat()) })
                    }
                }
                if ((0 until frame.height).any { y -> frame.getPixel(3, y) == Color.WHITE }) flashes++
                SystemClock.sleep(16)
            }
            report("white flashes: $flashes, pages reached: ${onMain { view.firstVisiblePage + view.visiblePagesCount }}")
            assertEquals(0, flashes)
        }
    }

    @Test
    fun pageHandleCanBeDraggedFromTheEdge() {
        val intent = Intent(context, ViewerActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setDataAndType(TestPdfProvider.DARK_URI, PDF_MIME_TYPE)
        ActivityScenario.launch<ViewerActivity>(intent).use { scenario ->
            lateinit var activity: ViewerActivity
            scenario.onActivity { activity = it }
            val view = activity.findViewById<PdfView>(androidx.pdf.R.id.pdfView)
            val handle = activity.findViewById<View>(R.id.page_handle)
            waitUntil("dark document") {
                onMain { view.visiblePagesCount > 0 && !activity.findViewById<View>(R.id.loading).isShown }
            }
            showControls(view)
            waitUntil("page handle") { onMain { handle.isShown && handle.alpha == 1f } }
            val width = onMain { activity.window.decorView.width }
            val start = onMain { handle.y + handle.height / 2 }
            val before = onMain { view.scrollY }
            val downTime = SystemClock.uptimeMillis()
            val finger = PointF(width - 14f, start)
            touch(MotionEvent.ACTION_DOWN, downTime, finger)
            val gaps = (1..60).map { step ->
                if (step <= 10) finger.offset(-20f, 2f) else finger.offset(0f, 14f)
                touch(MotionEvent.ACTION_MOVE, downTime, finger)
                SystemClock.sleep(16)
                onMain { finger.y - (handle.y + handle.height / 2) }.toInt()
            }
            SystemClock.sleep(200)
            takeScreenshot("handle.png")
            val reached = onMain { view.scrollY }
            val settled = onMain { finger.y - (handle.y + handle.height / 2) }.toInt()
            val screen = onMain { activity.window.decorView.height }
            touch(MotionEvent.ACTION_MOVE, downTime, PointF(finger.x, screen - 5f))
            SystemClock.sleep(800)
            takeScreenshot("handle-bottom.png")
            val bottom = onMain { screen - handle.y - handle.height }
            val lastPage = onMain { view.firstVisiblePage + view.visiblePagesCount }
            touch(MotionEvent.ACTION_MOVE, downTime, PointF(finger.x, 5f))
            SystemClock.sleep(800)
            takeScreenshot("handle-top.png")
            report("handle at the end: $bottom px from the bottom, page $lastPage; at the start: ${onMain { handle.y }} px from the top, position ${onMain { view.scrollY }}")
            touch(MotionEvent.ACTION_UP, downTime, PointF(finger.x, 5f))
            SystemClock.sleep(500)
            report("page handle: scrolled from $before to $reached, distance to the finger while moving ${gaps.max()} px, then $settled px")
            assertEquals("Closed by the back gesture", Lifecycle.State.RESUMED, scenario.state)
            assertTrue("$before then $reached", reached > before + 1_000)
            assertTrue("$settled px away", settled in -2..2)
            onMain { view.fastScrollVisibility = PdfView.FastScrollVisibility.AUTO_HIDE }
            waitUntil("hidden handle") { onMain { !handle.isShown } }

            showControls(view)
            waitUntil("hidden handle again") { onMain { !handle.isShown } }
            val swipe = SystemClock.uptimeMillis()
            touch(MotionEvent.ACTION_DOWN, swipe, PointF(width - 14f, start))
            for (step in 1..15) {
                touch(MotionEvent.ACTION_MOVE, swipe, PointF(width - 14f - step * 20, start + step * 2))
                SystemClock.sleep(16)
            }
            touch(MotionEvent.ACTION_UP, swipe, PointF(width - 314f, start + 30))
            SystemClock.sleep(1_500)
            report("the same swipe without the handle: ${scenario.state}")
        }
    }

    /** Android only offers the back gesture at once when its bars are on screen. */
    private fun showControls(view: PdfView) {
        onMain { view.scrollBy(0, 300) }
        SystemClock.sleep(1_500)
        if (!areBarsVisible(view)) {
            val start = SystemClock.uptimeMillis()
            val page = onMain { PointF(view.width / 2f, view.height / 2f) }
            touch(MotionEvent.ACTION_DOWN, start, page)
            SystemClock.sleep(50)
            touch(MotionEvent.ACTION_UP, start, page)
        }
        waitUntil("bars") { areBarsVisible(view) }
        SystemClock.sleep(1_000)
    }

    private fun areBarsVisible(view: View): Boolean = onMain {
        requireNotNull(ViewCompat.getRootWindowInsets(view)).isVisible(WindowInsetsCompat.Type.navigationBars())
    }

    @Test
    fun keyboardOnlyLiftsTheSearchBar() = openKeyboard { activity, navigationBarTops, pages ->
        val screen = onMain { activity.window.decorView.height }
        val navigationBar = activity.findViewById<View>(R.id.navigation_bar)
        val searchBar = activity.findViewById<View>(R.id.search_bar)
        val keyboardTop = screen - onMain { activity.keyboardHeight() }
        takeScreenshot("keyboard.png")
        report("keyboard top: $keyboardTop, search bar bottom: ${bottomOf(searchBar)}")
        report("navigation glass: highest ${navigationBarTops.min()}, expected ${screen - navigationBar.height}")
        report("page positions while the keyboard opens: ${pages.zipWithNext().filter { it.first != it.second }.map { it.second }}")
        val margin = activity.resources.getDimensionPixelSize(R.dimen.search_bar_margin)
        assertEquals(keyboardTop - margin, bottomOf(searchBar))
        assertEquals(screen - navigationBar.height, navigationBarTops.min())
        assertEquals(screen, bottomOf(navigationBar))
    }

    @Test
    fun searchBarMovesWithTheKeyboard() {
        instrumentation.uiAutomation.executeShellCommand("settings put global animator_duration_scale 1").close()
        SystemClock.sleep(1_000)
        try {
            openKeyboard { activity, _, _ ->
                val field = activity.findViewById<View>(androidx.pdf.R.id.searchQueryBox)
                val searchBar = activity.findViewById<View>(R.id.search_bar)
                val closing = trackBottom(searchBar) {
                    onMain { WindowCompat.getInsetsController(activity.window, field).hide(WindowInsetsCompat.Type.ime()) }
                }
                val opening = trackBottom(searchBar) { tap(field) }
                report("search bar while the keyboard closes: $closing")
                report("search bar while the keyboard opens: $opening")
                assertTrue("Only ${closing.size} and ${opening.size} positions", closing.size > 1 && opening.size > 1)
                assertEquals("Jumped up while closing", closing.sorted(), closing)
                assertEquals("Dropped while opening", opening.sortedDescending(), opening)
            }
        } finally {
            instrumentation.uiAutomation.executeShellCommand("settings put global animator_duration_scale 0").close()
        }
    }

    private fun trackBottom(content: View, action: () -> Unit): List<Int> {
        val positions = mutableListOf<Int>()
        val listener = ViewTreeObserver.OnDrawListener {
            val bottom = IntArray(2).also(content::getLocationOnScreen)[1] + content.height
            if (positions.lastOrNull() != bottom) positions += bottom
        }
        onMain { content.viewTreeObserver.addOnDrawListener(listener) }
        action()
        SystemClock.sleep(2_500)
        onMain { content.viewTreeObserver.removeOnDrawListener(listener) }
        return positions
    }

    @Test
    fun addsAWatermarkToEveryPage() {
        instrumentation.uiAutomation.executeShellCommand("settings put global animator_duration_scale 1").close()
        val intent = Intent(context, ViewerActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setDataAndType(TestPdfProvider.DARK_URI, PDF_MIME_TYPE)
        try {
            ActivityScenario.launch<ViewerActivity>(intent).use { scenario ->
                lateinit var activity: ViewerActivity
                scenario.onActivity { activity = it }
                waitUntil("document") {
                    onMain { !activity.findViewById<View>(R.id.loading).isShown && activity.findViewById<View>(R.id.action_watermark).isShown }
                }
                onMain { activity.findViewById<View>(R.id.action_watermark).performClick() }
                waitUntil("sheet") { onMain { activity.watermarkSheet?.view?.isShown == true } }
                SystemClock.sleep(2_000)
                takeScreenshot("watermark.png")
                val sheet = requireNotNull(onMain { activity.watermarkSheet?.view })
                val field = sheet.findViewById<TextView>(R.id.watermark_text)
                val save = sheet.findViewById<View>(R.id.action_save_watermark)
                val opening = trackBottom(save) { tap(field) }
                onMain { field.text = "Location immobilière" }
                waitUntil("preview") { onMain { save.isEnabled } }
                SystemClock.sleep(1_000)
                takeScreenshot("watermark-keyboard.png")
                val keyboardTop = onMain { activity.window.decorView.height - sheet.keyboardHeight() }
                report("watermark: keyboard top $keyboardTop, button bottom ${bottomOf(save)}, opening $opening")
                assertTrue("Hidden by the keyboard", keyboardTop < activity.window.decorView.height && bottomOf(save) <= keyboardTop)
                assertEquals("Dropped while opening", opening.sortedDescending(), opening)

                val copy = File(context.cacheDir, "watermarked.pdf")
                val document = requireNotNull(onMain { activity.openDocument })
                val start = SystemClock.uptimeMillis()
                runBlocking(Dispatchers.IO) {
                    copy.outputStream().use { WatermarkedCopy(document, "Location immobilière").writeTo(it) {} }
                }
                report("watermark: ${document.pageCount} pages in ${SystemClock.uptimeMillis() - start} ms, ${copy.length() / 1024} KB")
                PdfRenderer(ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                    assertEquals(document.pageCount, renderer.pageCount)
                    renderer.openPage(renderer.pageCount - 1).use { page ->
                        assertEquals(595 to 842, page.width to page.height)
                        val image = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                        page.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        context.openFileOutput("watermarked.png", Context.MODE_PRIVATE).use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    }
                }
            }
        } finally {
            instrumentation.uiAutomation.executeShellCommand("settings put global animator_duration_scale 0").close()
        }
    }

    private val ViewerActivity.watermarkSheet: Fragment?
        get() = supportFragmentManager.findFragmentByTag(WatermarkSheet.TAG)

    private fun View.keyboardHeight(): Int =
        requireNotNull(ViewCompat.getRootWindowInsets(this)).getInsets(WindowInsetsCompat.Type.ime()).bottom

    private fun openKeyboard(check: (ViewerActivity, List<Int>, List<Int>) -> Unit) {
        val intent = Intent(context, ViewerActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setDataAndType(TestPdfProvider.URI, PDF_MIME_TYPE)
        ActivityScenario.launch<ViewerActivity>(intent).use { scenario ->
            lateinit var activity: ViewerActivity
            scenario.onActivity { activity = it }
            waitUntil("document") {
                onMain { !activity.findViewById<View>(R.id.loading).isShown && activity.findViewById<View>(R.id.search_glass).isShown }
            }
            SystemClock.sleep(1_000)
            val navigationBar = activity.findViewById<View>(R.id.navigation_bar)
            onMain { activity.findViewById<View>(R.id.action_search).performClick() }
            waitUntil("first keyboard") { onMain { activity.keyboardHeight() > 0 } }
            val field = activity.findViewById<View>(androidx.pdf.R.id.searchQueryBox)
            onMain {
                WindowCompat.getInsetsController(activity.window, field).hide(WindowInsetsCompat.Type.ime())
            }
            waitUntil("closed keyboard") { onMain { activity.keyboardHeight() == 0 } }
            SystemClock.sleep(1_500)
            takeScreenshot("search.png")
            tap(field)
            val tops = mutableListOf<Int>()
            val pages = mutableListOf<Int>()
            val view = activity.findViewById<PdfView>(androidx.pdf.R.id.pdfView)
            val end = SystemClock.uptimeMillis() + 5_000
            while (SystemClock.uptimeMillis() < end) {
                pages += onMain { view.scrollY }
                tops += onMain { IntArray(2).also(navigationBar::getLocationOnScreen)[1] }
                SystemClock.sleep(8)
            }
            waitUntil("keyboard") { onMain { activity.keyboardHeight() > 0 } }
            check(activity, tops, pages)
        }
    }

    private fun bottomOf(view: View): Int = onMain { IntArray(2).also(view::getLocationOnScreen)[1] + view.height }

    private fun ViewerActivity.keyboardHeight(): Int =
        requireNotNull(ViewCompat.getRootWindowInsets(window.decorView)).getInsets(WindowInsetsCompat.Type.ime()).bottom

    @Test
    fun explainsThatAnInvalidFileCannotBeOpened() {
        val intent = Intent(context, ViewerActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setDataAndType(TestPdfProvider.BROKEN_URI, PDF_MIME_TYPE)
        ActivityScenario.launch<ViewerActivity>(intent).use { scenario ->
            lateinit var message: TextView
            scenario.onActivity { message = it.findViewById(androidx.pdf.viewer.fragment.R.id.errorTextView) }
            waitUntil("error message") { onMain { message.isShown } }
            SystemClock.sleep(1_000)
            takeScreenshot("invalid.png")
            report("invalid file: ${onMain { message.text }}")
        }
    }

    private fun redraw(view: View): Int = countFrames {
        val end = SystemClock.uptimeMillis() + 2_000
        while (SystemClock.uptimeMillis() < end) {
            onMain { view.invalidate() }
            SystemClock.sleep(8)
        }
    }

    private fun countFrames(action: () -> Unit): Int {
        val frames = AtomicInteger()
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(time: Long) {
                frames.incrementAndGet()
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
        onMain { Choreographer.getInstance().postFrameCallback(callback) }
        action()
        val count = frames.get()
        onMain { Choreographer.getInstance().removeFrameCallback(callback) }
        return count
    }

    private fun assertCentered(view: PdfView, moment: String) {
        val (above, below) = onMain {
            val start = requireNotNull(view.pdfToViewPoint(PdfPoint(0, 0f, 0f)))
            val end = requireNotNull(view.pdfToViewPoint(PdfPoint(1, 0f, TestPdfProvider.PAGE_HEIGHT.toFloat())))
            start.y - view.paddingTop to view.height - view.paddingBottom - end.y
        }
        report("$moment: $above px above, $below px below")
        assertTrue("$above px above $moment", above > 0)
        assertEquals(moment, above, below, 3f)
    }

    private fun takeScreenshot(name: String) {
        val image = instrumentation.uiAutomation.takeScreenshot() ?: return
        context.openFileOutput(name, Context.MODE_PRIVATE).use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private suspend fun PdfDocument.select(step: Int): List<String> {
        val contents = selectArea(PointF(80f, 60f + step * 60f))?.selectedContents.orEmpty()
        return contents.filterIsInstance<PdfPageTextContent>().map { it.text }
    }

    private suspend fun PdfDocument.selectArea(end: PointF): PageSelection? = coroutineScope {
        async { getSelectionBounds(0, PointF(60f, 40f), end) }.await()
    }

    private suspend fun PdfDocument.countUpdatesWhileMoving(): Int {
        val updates = AtomicInteger()
        val scope = CoroutineScope(Dispatchers.Default)
        var job: Job? = null
        repeat(250) { move ->
            val previous = job
            job = scope.launch {
                previous?.cancelAndJoin()
                getSelectionBounds(0, PointF(60f, 40f), PointF(80f, 60f + move * 2.5f)) ?: return@launch
                updates.incrementAndGet()
            }
            delay(8)
        }
        val duringDrag = updates.get()
        job?.join()
        return duringDrag
    }

    private fun tap(view: View) {
        val location = IntArray(2).also { onMain { view.getLocationOnScreen(it) } }
        val point = PointF(location[0] + view.width / 2f, location[1] + view.height / 2f)
        val start = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, start, point)
        SystemClock.sleep(50)
        touch(MotionEvent.ACTION_UP, start, point)
    }

    private fun press(point: PointF) {
        val start = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, start, point)
        SystemClock.sleep(900)
        touch(MotionEvent.ACTION_UP, start, point)
    }

    private fun drag(from: PointF, to: PointF) {
        val start = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, start, from)
        while (true) {
            val progress = (SystemClock.uptimeMillis() - start) / 2_000f
            if (progress >= 1f) break
            touch(
                MotionEvent.ACTION_MOVE,
                start,
                PointF(from.x + (to.x - from.x) * progress, from.y + (to.y - from.y) * progress),
            )
            SystemClock.sleep(8)
        }
        touch(MotionEvent.ACTION_UP, start, to)
    }

    private fun touch(action: Int, start: Long, point: PointF) {
        val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, point.x, point.y, 0)
        event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        instrumentation.uiAutomation.injectInputEvent(event, false)
        event.recycle()
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return requireNotNull(result).getOrThrow()
    }

    private fun waitUntil(expectation: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 20_000
        while (!condition()) {
            check(SystemClock.uptimeMillis() < deadline) { "Timed out waiting for: $expectation" }
            SystemClock.sleep(50)
        }
    }

    private fun report(message: String) {
        Log.i("FragmentPdfTest", message)
    }

    private companion object {
        const val STEPS = 10
    }
}
