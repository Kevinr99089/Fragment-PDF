package io.github.kevinr99089.fragmentpdf

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import androidx.core.content.IntentCompat
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.marginBottom
import androidx.lifecycle.Lifecycle
import androidx.pdf.PdfPoint
import androidx.pdf.view.PdfView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.loadingindicator.LoadingIndicator
import java.io.File
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ThreeButtonPhone

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ViewerActivityTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val source = FakePdfProvider.uri("source.pdf")

    @Before
    fun setUp() {
        ThreeButtonPhone.apply()
        setAnimationScale(0f)
        Robolectric.setupContentProvider(FakePdfProvider::class.java, FakePdfProvider.AUTHORITY)
        File(context.cacheDir, "source.pdf").writeText("%PDF-1.4")
        FakePdfEngine().install(context)
    }

    @Test
    fun `shows the document and its name`() = launch { activity ->
        waitForDocument(activity)
        waitUntil("name") { activity.fileName.text == FakePdfProvider.FILE_NAME }
        assertTrue(activity.action(R.id.search_glass).isVisible)
        assertEquals(View.GONE, activity.errorMessage.visibility)
    }

    @Test
    fun `covers the blank page until the first page is drawn`() {
        val rendering = CountDownLatch(1)
        FakePdfEngine(rendering = rendering).install(context)
        launch { activity ->
            waitForDocument(activity)
            repeat(20) {
                activity.drawOnce()
                ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
            }
            assertTrue(activity.loading.isVisible)
            assertEquals(1f, activity.loading.alpha)
            val renderedAt = SystemClock.uptimeMillis()
            rendering.countDown()
            waitUntil("first page") {
                activity.drawOnce()
                !activity.loading.isVisible
            }
            assertTrue(SystemClock.uptimeMillis() - renderedAt < 5_000)
        }
    }

    @Test
    fun `loading shape moves with the accent color of the system palette`() {
        setAnimationScale(1f)
        val rendering = CountDownLatch(1)
        FakePdfEngine(rendering = rendering).install(context)
        launch { activity ->
            activity.loadingIndicator.isVisible = false
            activity.loadingIndicator.isVisible = true
            val before = activity.loadingShape()
            ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
            val after = activity.loadingShape()
            rendering.countDown()
            val color = activity.getColor(android.R.color.system_primary_dark)
            assertTrue(color in before.pixels())
            assertFalse(before.sameAs(after))
        }
    }

    @Test
    fun `shows a still shape instead of an arrow when animations are off`() {
        val rendering = CountDownLatch(1)
        FakePdfEngine(rendering = rendering).install(context)
        launch { activity ->
            val shape = activity.loadingShape()
            rendering.countDown()
            assertEquals(activity.getColor(android.R.color.system_primary_dark), shape.getPixel(shape.width / 2, shape.height / 2))
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    fun `scrolls before every page has been measured`() {
        val lastPages = CountDownLatch(1)
        val measured = CopyOnWriteArrayList<Int>()
        val engine = FakePdfEngine(
            pageCount = 24,
            measuring = { page ->
                measured += page
                if (page in 3..22) lastPages.await(10, TimeUnit.SECONDS)
            },
        )
        engine.install(context)
        launch { activity ->
            waitForDocument(activity)
            waitUntil("first page") {
                activity.drawOnce()
                !activity.loading.isVisible
            }
            val view = activity.findViewById<PdfView>(androidx.pdf.R.id.pdfView)
            repeat(10) {
                view.scrollBy(0, 40)
                view.viewTreeObserver.dispatchOnPreDraw()
            }
            val position = view.scrollY
            lastPages.countDown()
            assertEquals(400, position)
            assertFalse("Measured $measured", 23 in measured)
        }
    }

    @Test
    fun `never flashes white while scrolling through dark pages`() {
        FakePdfEngine(pageCount = 7, renderingTimeMs = 200, background = ::nightColor).install(context)
        launch { activity ->
            waitForDocument(activity)
            waitUntil("first page") {
                activity.drawOnce()
                !activity.loading.isVisible
            }
            val view = activity.findViewById<PdfView>(androidx.pdf.R.id.pdfView)
            var late = 0
            repeat(150) {
                view.scrollBy(0, 12)
                val frame = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(frame).apply { translate(-view.scrollX.toFloat(), -view.scrollY.toFloat()) })
                for (y in 0 until frame.height) assertNotEquals("$it: $y", Color.WHITE, frame.getPixel(2, y))
                val page = view.firstVisiblePage + view.visiblePagesCount - 1
                val top = requireNotNull(view.pdfToViewPoint(PdfPoint(page, 0f, 0f))).y.toInt() + 4
                if (top in 0 until frame.height && frame.getPixel(2, top) != nightColor(page)) late++
                Thread.sleep(16)
                ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS)
            }
            assertTrue("$late late frames", late <= 8)
        }
    }

    @Test
    fun `extends the glass under the system bars`() = launch { activity ->
        waitForDocument(activity)
        val bars = requireNotNull(ViewCompat.getRootWindowInsets(activity.window.decorView))
            .getInsets(WindowInsetsCompat.Type.systemBars())
        assertTrue(bars.top > 0 && bars.bottom > 0)
        assertEquals(bars.top, activity.topBar.paddingTop)
        assertEquals(bars.bottom, activity.navigationBar.height)
        assertEquals(bars.bottom, activity.actions.marginBottom)
    }

    @Test
    fun `last page ends exactly at the navigation bar`() = launch { activity ->
        waitForDocument(activity)
        waitUntil("first page") {
            activity.drawOnce()
            !activity.loading.isVisible
        }
        val navigationBarHeight = activity.navigationBar.height.toFloat()
        assertTrue(navigationBarHeight > 0)
        for (zoom in listOf(activity.pdfView.zoom, activity.pdfView.zoom * 3)) {
            activity.pdfView.zoom = zoom
            activity.dragToTheEnd()
            val end = requireNotNull(activity.pdfView.pdfToViewPoint(PdfPoint(pageNum = 2, x = 0f, y = 842f)))
            assertEquals(activity.pdfView.height - navigationBarHeight, end.y, 1f)
        }
    }

    @Test
    fun `single page stays centered between the bars`() {
        FakePdfEngine(pageCount = 1).install(context)
        launch { activity ->
            waitForDocument(activity)
            activity.pdfView.zoom = 0.2f
            for (direction in listOf(-1, 1)) {
                activity.drag(direction)
                activity.drawFrame()
                val start = requireNotNull(activity.pdfView.pdfToViewPoint(PdfPoint(pageNum = 0, x = 0f, y = 0f)))
                val end = requireNotNull(activity.pdfView.pdfToViewPoint(PdfPoint(pageNum = 0, x = 0f, y = 842f)))
                val spaceAbove = start.y - activity.topBar.height
                val spaceBelow = activity.pdfView.height - activity.navigationBar.height - end.y
                assertTrue("$spaceAbove px above the page", spaceAbove > 0)
                assertEquals(spaceAbove, spaceBelow, 2f)
            }
        }
    }

    @Test
    fun `closes when there is nothing to open`() {
        ActivityScenario.launch<ViewerActivity>(Intent(context, ViewerActivity::class.java)).use {
            assertEquals(Lifecycle.State.DESTROYED, it.state)
        }
    }

    @Test
    fun `reports a broken document without offering search or print`() {
        FakePdfEngine(status = FakePdfEngine.STATUS_BROKEN).install(context)
        launch { activity ->
            waitUntil("error") { activity.errorMessage.visibility == View.VISIBLE }
            waitUntil("end of loading") { !activity.loading.isVisible }
            assertFalse(activity.action(R.id.search_glass).isVisible)
            assertFalse(activity.action(R.id.action_print).isVisible)
            assertTrue(activity.action(R.id.action_share).isVisible)
        }
    }

    @Test
    fun `hides search on phones that cannot do it`() {
        FakePdfEngine().install(context, sdkExtension = 0)
        launch { activity ->
            waitForDocument(activity)
            assertFalse(activity.action(R.id.search_glass).isVisible)
        }
    }

    @Test
    fun `asks for the password and refuses to print a protected document`() {
        FakePdfEngine(status = FakePdfEngine.STATUS_WRONG_PASSWORD).install(context)
        launch { activity ->
            waitUntil("password prompt") { activity.reader.isPasswordProtected }
            waitUntil("end of loading") { !activity.loading.isVisible }
            activity.action(R.id.action_print).performClick()
            waitUntil("message") { activity.message?.text == activity.getString(R.string.error_print_protected) }
        }
    }

    @Test
    fun `shares the open document`() = launch { activity ->
        activity.action(R.id.action_share).performClick()
        val chooser = shadowOf(activity).nextStartedActivity
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertEquals(source, IntentCompat.getParcelableExtra(send!!, Intent.EXTRA_STREAM, Uri::class.java))
    }

    @Test
    fun `suggests the original name when saving a copy`() = launch { activity ->
        waitUntil("name") { activity.fileName.text == FakePdfProvider.FILE_NAME }
        activity.action(R.id.action_save_copy).performClick()
        val request = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, request.action)
        assertEquals(PDF_MIME_TYPE, request.type)
        assertEquals(FakePdfProvider.FILE_NAME, request.getStringExtra(Intent.EXTRA_TITLE))
    }

    @Test
    fun `back closes the search first and the document next`() = launch { activity ->
        waitForDocument(activity)
        activity.action(R.id.action_search).performClick()
        assertTrue(activity.reader.isTextSearchActive)
        waitUntil("hidden actions") { activity.actions.isBelowScreen() }
        activity.onBackPressedDispatcher.onBackPressed()
        assertFalse(activity.reader.isTextSearchActive)
        assertFalse(activity.isFinishing)
        activity.onBackPressedDispatcher.onBackPressed()
        assertTrue(activity.isFinishing)
    }

    @Test
    fun `search keeps the navigation bar and restores the controls when closed`() = launch { activity ->
        waitForDocument(activity)
        activity.onImmersiveModeRequested(immersive = true)
        waitUntil("full screen") { !activity.isSystemBarVisible(WindowInsetsCompat.Type.navigationBars()) }
        activity.action(R.id.action_search).performClick()
        waitUntil("navigation bar alone") {
            activity.isSystemBarVisible(WindowInsetsCompat.Type.navigationBars()) &&
                !activity.isSystemBarVisible(WindowInsetsCompat.Type.statusBars())
        }
        activity.onImmersiveModeRequested(immersive = false)
        waitUntil("hidden actions") { activity.actions.isBelowScreen() }
        activity.reader.isTextSearchActive = false
        waitUntil("visible controls") { activity.topBar.translationY == 0f && activity.actions.translationY == 0f }
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    fun `shows that a search is in progress until the last page`() {
        val lastPage = CountDownLatch(1)
        FakePdfEngine(searching = { page -> if (page == 2) lastPage.await(10, TimeUnit.SECONDS) }).install(context)
        launch { activity ->
            waitForDocument(activity)
            activity.action(R.id.action_search).performClick()
            val progress = activity.findViewById<View>(R.id.search_progress)
            assertFalse(progress.isVisible)
            val queryBox = activity.findViewById<EditText>(androidx.pdf.R.id.searchQueryBox)
            queryBox.setText("lorem")
            ShadowLooper.idleMainLooper()
            assertTrue("Not shown while typing", progress.isShown)
            val count = activity.findViewById<TextView>(androidx.pdf.R.id.matchStatusTextView)
            waitUntil("first count") { count.isShown }
            assertTrue(progress.isShown && progress.left >= count.right)
            assertEquals("0 / 0", count.text.toString())
            lastPage.countDown()
            waitUntil("end of the search") { !progress.isVisible }
            assertTrue(count.isShown)
            queryBox.setText("lore")
            ShadowLooper.idleMainLooper()
            assertTrue("Not shown for the next letters", progress.isShown)
            waitUntil("end of the second search") { !progress.isVisible }
            queryBox.setText("")
            ShadowLooper.idleMainLooper()
            assertFalse(progress.isVisible)
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    fun `keeps a short document centered above the keyboard`() {
        FakePdfEngine(pageCount = 1).install(context)
        launch { activity ->
            waitForDocument(activity)
            waitUntil("first page") {
                activity.drawOnce()
                !activity.loading.isVisible
            }
            val view = activity.pdfView
            activity.settle()
            assertEquals(view.freeSpaceAbove(), view.freeSpaceBelow(), 3f)
            activity.action(R.id.action_search).performClick()
            activity.settle()
            val restingSpace = view.paddingBottom
            activity.showKeyboard(height = 120)
            activity.settle()
            assertTrue(view.paddingBottom >= restingSpace)
            assertEquals(view.freeSpaceAbove(), view.freeSpaceBelow(), 3f)
            assertEquals(0f, activity.navigationBar.translationY)
            activity.showKeyboard(height = 0)
            activity.settle()
            assertEquals(restingSpace, view.paddingBottom)
            assertEquals(view.freeSpaceAbove(), view.freeSpaceBelow(), 3f)
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    fun `lifts the search bar with every kind of keyboard`() {
        FakePdfEngine(pageCount = 1).install(context)
        launch { activity ->
            waitForDocument(activity)
            activity.action(R.id.action_search).performClick()
            activity.settle()
            val searchBar = activity.searchBar
            val navigationBarHeight = activity.navigationBar.height
            assertEquals(56 * activity.resources.displayMetrics.density, searchBar.height.toFloat(), 1f)
            assertTrue(searchBar.bottom < activity.navigationBar.top)

            activity.showKeyboard(height = 500)
            assertEquals("Without animation", navigationBarHeight - 500f, searchBar.translationY)
            activity.showKeyboard(height = 700)
            assertEquals("Taller, with emojis", navigationBarHeight - 700f, searchBar.translationY)
            activity.showKeyboard(height = 0)
            assertEquals("Floating or closed", 0f, searchBar.translationY)

            val keyboard = WindowInsetsCompat.Type.ime()
            val animation = WindowInsetsAnimationCompat(keyboard, null, 300)
            fun move(height: Int) = activity.keyboardFollower.onProgress(
                WindowInsetsCompat.Builder().setInsets(keyboard, Insets.of(0, 0, 0, height)).build(),
                listOf(animation),
            )
            activity.keyboardFollower.onPrepare(animation)
            activity.showKeyboard(height = 500)
            assertEquals("Slow to start", 0f, searchBar.translationY)
            move(navigationBarHeight / 2)
            assertEquals("Still under the navigation bar", 0f, searchBar.translationY)
            move(300)
            assertEquals(navigationBarHeight - 300f, searchBar.translationY)
            ShadowLooper.idleMainLooper(600, TimeUnit.MILLISECONDS)
            assertEquals("Never says it has stopped", navigationBarHeight - 500f, searchBar.translationY)
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    fun `keeps the end of the document above the search bar`() = launch { activity ->
        waitForDocument(activity)
        waitUntil("first page") {
            activity.drawOnce()
            !activity.loading.isVisible
        }
        activity.dragToTheEnd()
        activity.settle()
        val view = activity.pdfView
        fun end() = requireNotNull(view.pdfToViewPoint(PdfPoint(pageNum = 2, x = 0f, y = 842f))).y
        assertEquals(activity.navigationBar.top.toFloat(), end(), 3f)
        activity.action(R.id.action_search).performClick()
        activity.settle()
        assertTrue("${end()} is below ${activity.searchBar.top}", end() < activity.searchBar.top)
        activity.showKeyboard(height = 500)
        activity.settle()
        assertTrue(end() < activity.searchBar.top + activity.searchBar.translationY)
        activity.showKeyboard(height = 0)
        activity.reader.isTextSearchActive = false
        waitUntil("closed search") { !activity.searchBar.isVisible }
        activity.settle()
        assertEquals(activity.navigationBar.top.toFloat(), end(), 3f)
    }

    @Test
    fun `keeps the search after a rotation`() {
        ActivityScenario.launch<ViewerActivity>(viewIntent()).use { scenario ->
            scenario.onActivity {
                waitForDocument(it)
                it.action(R.id.action_search).performClick()
                it.settle()
                it.findViewById<EditText>(androidx.pdf.R.id.searchQueryBox).setText("lorem")
                it.settle()
            }
            scenario.recreate()
            scenario.onActivity {
                waitForDocument(it)
                waitUntil("search bar") { it.searchBar.isShown && it.searchBar.height > 0 }
                assertEquals("lorem", it.findViewById<EditText>(androidx.pdf.R.id.searchQueryBox).text.toString())
            }
        }
    }

    @Test
    fun `survives a keyboard that is still moving after closing`() {
        lateinit var activity: ViewerActivity
        ActivityScenario.launch<ViewerActivity>(viewIntent()).use { scenario ->
            scenario.onActivity {
                activity = it
                waitForDocument(it)
                it.action(R.id.action_search).performClick()
                it.settle()
            }
        }
        assertTrue(activity.isDestroyed)
        activity.moveKeyboard(height = 200)
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
    }

    @Test
    fun `asks Android not to move the window with the keyboard`() {
        val info = context.packageManager.getActivityInfo(ComponentName(context, ViewerActivity::class.java), 0)
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE, info.softInputMode)
    }

    @Test
    fun `hides the controls while reading and brings it back`() = launch { activity ->
        waitForDocument(activity)
        activity.onImmersiveModeRequested(immersive = true)
        waitUntil("hidden controls") {
            activity.topBar.translationY == -activity.topBar.height.toFloat() &&
                activity.actions.isBelowScreen()
        }
        assertFalse(activity.isSystemBarVisible(WindowInsetsCompat.Type.navigationBars()))
        assertFalse(activity.isSystemBarVisible(WindowInsetsCompat.Type.statusBars()))
        activity.onImmersiveModeRequested(immersive = false)
        waitUntil("visible controls") { activity.topBar.translationY == 0f && activity.actions.translationY == 0f }
        assertTrue(activity.isSystemBarVisible(WindowInsetsCompat.Type.navigationBars()))
        assertTrue(activity.isSystemBarVisible(WindowInsetsCompat.Type.statusBars()))
    }

    @Test
    fun `keeps the document after a rotation`() {
        ActivityScenario.launch<ViewerActivity>(viewIntent()).use { scenario ->
            scenario.onActivity(::waitForDocument)
            scenario.recreate()
            scenario.onActivity { activity ->
                waitForDocument(activity)
                assertEquals(source, activity.reader.documentUri)
            }
        }
    }

    @Test
    fun `page handle appears while scrolling and leaves afterwards`() {
        FakePdfEngine(pageCount = 120).install(context)
        launch { activity ->
            waitForFirstPage(activity)
            waitUntil("quiet start") {
                activity.drawFrame()
                !activity.pageHandle.isVisible
            }
            activity.pdfView.scrollBy(0, 4_000)
            activity.drawFrame()
            assertTrue(activity.pageHandle.isVisible)
            assertTrue("${activity.pageLabel.text}", activity.pageLabel.text.matches(Regex("""\d+(-\d+)? / 120""")))
            waitUntil("hidden handle") {
                activity.drawFrame()
                !activity.pageHandle.isVisible
            }
        }
    }

    @Test
    fun `page handle goes through the whole document under the finger`() {
        FakePdfEngine(pageCount = 40).install(context)
        launch { activity ->
            waitForFirstPage(activity)
            val view = activity.pdfView
            view.scrollBy(0, 10)
            ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS)
            activity.drawFrame()
            val handle = activity.pageHandle
            val start = SystemClock.uptimeMillis()
            val grab = handle.translationY + handle.height * 0.75f
            val before = view.scrollY
            activity.touchHandle(MotionEvent.ACTION_DOWN, start, grab)
            assertEquals(before, view.scrollY)
            for (distance in 20..160 step 20) {
                activity.touchHandle(MotionEvent.ACTION_MOVE, start, grab + distance)
                assertEquals(grab + distance, handle.translationY + handle.height * 0.75f, 2f)
            }
            waitUntil("measured pages") {
                activity.touchHandle(MotionEvent.ACTION_MOVE, start, view.height * 2f)
                view.firstVisiblePage + view.visiblePagesCount == 40
            }
            ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS)
            activity.drawFrame()
            assertTrue(handle.isVisible)
            assertEquals(1f, handle.alpha)
            val reach = activity.resources.getDimension(R.dimen.page_handle_reach)
            assertTrue(handle.translationY + handle.height >= view.height - reach)
            activity.touchHandle(MotionEvent.ACTION_MOVE, start, -100f)
            assertTrue("${handle.translationY}", handle.translationY <= reach)
            assertEquals(0, view.scrollY)
            assertFalse("Bars came back under the finger", activity.topBar.translationY == 0f)
            activity.touchHandle(MotionEvent.ACTION_UP, start, -100f)
            assertEquals(0, view.firstVisiblePage)
            waitUntil("handle below the bar") {
                activity.drawFrame()
                handle.translationY >= activity.topBar.bottom
            }
            waitUntil("hidden handle") {
                activity.drawFrame()
                !handle.isVisible
            }
            val position = view.scrollY
            activity.drag(direction = -1)
            assertNotEquals("The page no longer follows the finger", position, view.scrollY)
        }
    }

    @Test
    fun `page handle follows the whole height of the screen while reading`() {
        FakePdfEngine(pageCount = 40).install(context)
        launch { activity ->
            waitForFirstPage(activity)
            val view = activity.pdfView
            waitUntil("end of the document") {
                view.scrollBy(0, 5_000)
                activity.drawFrame()
                view.firstVisiblePage + view.visiblePagesCount == 40
            }
            ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS)
            activity.drawFrame()
            val reach = activity.resources.getDimension(R.dimen.page_handle_reach)
            val end = activity.pageHandle.translationY + activity.pageHandle.height
            assertTrue("$end of ${view.height}", end >= view.height - reach - 2)
            view.scrollTo(0, 60)
            activity.drawFrame()
            ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS)
            activity.drawFrame()
            assertTrue("${activity.pageHandle.translationY}", activity.pageHandle.translationY <= reach + 2)
        }
    }

    @Test
    fun `the page number is only written on the page handle`() {
        FakePdfEngine(pageCount = 7, background = ::nightColor).install(context)
        launch { activity ->
            waitForFirstPage(activity)
            val view = activity.pdfView
            view.scrollBy(0, 300)
            waitUntil("dark pages") {
                activity.drawOnce()
                activity.drawnPages().all { Color.red(it) < 60 }
            }
            view.scrollBy(0, 5)
            activity.drawFrame()
            assertTrue(activity.pageHandle.isVisible)
            assertTrue(activity.drawnPages().all { Color.red(it) < 60 })
        }
    }

    private fun ViewerActivity.drawnPages(): Set<Int> {
        val pages = findViewById<View>(R.id.reader)
        val image = Bitmap.createBitmap(pages.width, pages.height, Bitmap.Config.ARGB_8888)
        pages.draw(Canvas(image))
        return image.pixels()
    }

    @Test
    fun `keeps the back gesture away from the page handle`() = launch { activity ->
        waitForFirstPage(activity)
        val handle = activity.pageHandle
        val area = handle.systemGestureExclusionRects.single()
        assertEquals(activity.window.decorView.width, handle.left + area.right)
        assertEquals(handle.height, area.height())
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    fun `sharpens a zoomed page while the handle is held still`() = launchZoomed { activity, _ ->
        val release = activity.pullHandle()
        activity.waitUntilSharp()
        assertEquals(PdfView.GESTURE_STATE_INTERACTING, activity.pdfView.gestureState)
        release()
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    fun `sharpens a zoomed page after the handle is released`() = launchZoomed { activity, _ ->
        activity.pullHandle()()
        activity.waitUntilSharp()
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    fun `sharpens the page reached with the handle and finds its links`() = launchZoomed { activity, linkedPages ->
        activity.pdfView.scrollBy(0, 1)
        activity.drawFrame()
        val start = SystemClock.uptimeMillis()
        val grab = activity.pageHandle.translationY + activity.pageHandle.height / 2f
        activity.touchHandle(MotionEvent.ACTION_DOWN, start, grab)
        for (distance in 40..600 step 40) activity.touchHandle(MotionEvent.ACTION_MOVE, start, grab + distance)
        activity.touchHandle(MotionEvent.ACTION_UP, start, grab + 600)
        assertTrue(activity.pdfView.firstVisiblePage > 2)
        waitUntil("links") {
            activity.drawFrame()
            activity.pdfView.firstVisiblePage in linkedPages
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    fun `sharpens a zoomed page while a finger holds it`() = launchZoomed { activity, _ ->
        val start = SystemClock.uptimeMillis()
        activity.touch(MotionEvent.ACTION_DOWN, start, 0.9f)
        for (step in 1..16) {
            activity.touch(MotionEvent.ACTION_MOVE, start, 0.9f - step * 0.05f)
            activity.drawFrame()
        }
        assertFalse(activity.pdfView.arePagesFullyRendered())
        activity.waitUntilSharp()
        assertEquals(PdfView.GESTURE_STATE_INTERACTING, activity.pdfView.gestureState)
        activity.touch(MotionEvent.ACTION_UP, start, 0.1f)
    }

    private fun launchZoomed(block: (ViewerActivity, MutableList<Int>) -> Unit) {
        val linkedPages = CopyOnWriteArrayList<Int>()
        FakePdfEngine(pageCount = 12, linking = { linkedPages += it }).install(context)
        launch { activity ->
            waitForFirstPage(activity)
            activity.pdfView.zoom = 6f
            activity.waitUntilSharp()
            block(activity, linkedPages)
        }
    }

    /** Stays within a page: the library draws the details by itself when another one appears. */
    private fun ViewerActivity.pullHandle(): () -> Unit {
        val page = pdfView.firstVisiblePage
        pdfView.scrollBy(0, 1)
        drawFrame()
        val start = SystemClock.uptimeMillis()
        val grab = pageHandle.translationY + pageHandle.height / 2f
        touchHandle(MotionEvent.ACTION_DOWN, start, grab)
        for (distance in 5..25 step 5) touchHandle(MotionEvent.ACTION_MOVE, start, grab + distance)
        assertEquals(page, pdfView.firstVisiblePage)
        assertEquals(1, pdfView.visiblePagesCount)
        assertFalse(pdfView.arePagesFullyRendered())
        return { touchHandle(MotionEvent.ACTION_UP, start, grab + 25) }
    }

    private fun ViewerActivity.waitUntilSharp() = waitUntil("sharp page") {
        drawFrame()
        pdfView.arePagesFullyRendered()
    }

    private fun waitForFirstPage(activity: ViewerActivity) {
        waitForDocument(activity)
        waitUntil("first page") {
            activity.drawOnce()
            !activity.loading.isVisible
        }
    }

    private fun ViewerActivity.touchHandle(action: Int, start: Long, position: Float) {
        ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS)
        val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, pageHandle.left + 20f, position, 0)
        event.offsetLocation(-pageHandle.x, -pageHandle.y)
        pageHandle.dispatchTouchEvent(event)
        event.recycle()
        drawFrame()
    }

    private val ViewerActivity.pageLabel: TextView
        get() = findViewById(R.id.page_label)

    private fun launch(block: (ViewerActivity) -> Unit) {
        ActivityScenario.launch<ViewerActivity>(viewIntent()).use { it.onActivity(block) }
    }

    private fun setAnimationScale(scale: Float) {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
    }

    private fun viewIntent() = Intent(context, ViewerActivity::class.java)
        .setAction(Intent.ACTION_VIEW)
        .setDataAndType(source, PDF_MIME_TYPE)

    private fun waitForDocument(activity: ViewerActivity) =
        waitUntil("document") { activity.action(R.id.action_print).isVisible }

    private fun waitUntil(expectation: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Timed out waiting for: $expectation" }
            Thread.sleep(10)
            ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
        }
    }

    private fun ViewerActivity.dragToTheEnd() = repeat(30) { drag(direction = -1) }

    private fun ViewerActivity.drag(direction: Int) {
        val start = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, start, 0.5f - direction * 0.25f)
        for (step in 1..10) touch(MotionEvent.ACTION_MOVE, start, 0.5f + direction * (step * 0.05f - 0.25f))
        touch(MotionEvent.ACTION_UP, start, 0.5f + direction * 0.25f)
        ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS)
    }

    private fun ViewerActivity.touch(action: Int, start: Long, position: Float) {
        ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS)
        val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, 100f, pdfView.height * position, 0)
        pdfView.dispatchTouchEvent(event)
        event.recycle()
    }

    private val ViewerActivity.pdfView: PdfView
        get() = findViewById(androidx.pdf.R.id.pdfView)

    private fun ViewerActivity.isSystemBarVisible(type: Int): Boolean =
        requireNotNull(ViewCompat.getRootWindowInsets(window.decorView)).isVisible(type)

    private fun ViewerActivity.drawFrame() {
        pdfView.viewTreeObserver.dispatchOnPreDraw()
    }

    private fun ViewerActivity.drawOnce() {
        val view = window.decorView
        view.draw(Canvas(Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)))
    }

    private fun ViewerActivity.loadingShape(): Bitmap {
        val view = loadingIndicator
        return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }

    private fun ViewerActivity.showKeyboard(height: Int) {
        val current = requireNotNull(ViewCompat.getRootWindowInsets(window.decorView))
        val insets = WindowInsetsCompat.Builder(current)
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, height))
            .setVisible(WindowInsetsCompat.Type.ime(), height > 0)
            .build()
        ViewCompat.dispatchApplyWindowInsets(findViewById(R.id.root), insets)
        ShadowLooper.idleMainLooper(1, TimeUnit.MILLISECONDS)
    }

    private fun ViewerActivity.moveKeyboard(height: Int) {
        val keyboard = WindowInsetsCompat.Type.ime()
        val insets = WindowInsetsCompat.Builder().setInsets(keyboard, Insets.of(0, 0, 0, height)).build()
        val animation = WindowInsetsAnimationCompat(keyboard, null, 300)
        with(keyboardFollower) {
            onPrepare(animation)
            onProgress(insets, listOf(animation))
            onEnd(animation)
        }
    }

    private fun ViewerActivity.settle() = repeat(60) {
        ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS)
        drawFrame()
    }

    private fun PdfView.freeSpaceAbove() = requireNotNull(pdfToViewPoint(PdfPoint(0, 0f, 0f))).y - paddingTop

    private fun PdfView.freeSpaceBelow() =
        height - paddingBottom - requireNotNull(pdfToViewPoint(PdfPoint(pageCount() - 1, 0f, 842f))).y

    private fun PdfView.pageCount() = requireNotNull(pdfDocument).pageCount

    private fun nightColor(page: Int) = Color.rgb(10 + page * 5, 10, 20)

    private fun Bitmap.pixels(): Set<Int> =
        IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }.toSet()

    private val ViewerActivity.loadingIndicator: LoadingIndicator
        get() = findViewById(R.id.loading_indicator)

    private val ViewerActivity.loading: View
        get() = findViewById(R.id.loading)

    private fun View.isBelowScreen() = translationY == (height + marginBottom).toFloat()

    private val ViewerActivity.navigationBar: View
        get() = findViewById(R.id.navigation_bar)

    private val ViewerActivity.searchBar: View
        get() = findViewById(R.id.search_bar)

    private val ViewerActivity.topBar: View
        get() = findViewById(R.id.top_bar)

    private val ViewerActivity.actions: View
        get() = findViewById(R.id.actions)

    private val ViewerActivity.fileName: TextView
        get() = findViewById(R.id.file_name)

    private val ViewerActivity.message: TextView?
        get() = findViewById(com.google.android.material.R.id.snackbar_text)

    private val ViewerActivity.errorMessage: TextView
        get() = findViewById(androidx.pdf.viewer.fragment.R.id.errorTextView)

    private val ViewerActivity.reader: ReaderFragment
        get() = supportFragmentManager.findFragmentById(R.id.reader) as ReaderFragment

    private fun ViewerActivity.action(id: Int): View = findViewById(id)
}
