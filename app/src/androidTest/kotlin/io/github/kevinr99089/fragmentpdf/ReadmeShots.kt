package io.github.kevinr99089.fragmentpdf

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PointF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.pdf.PdfPoint
import androidx.pdf.view.PdfView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReadmeShots {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: ViewerActivity
    private lateinit var view: PdfView

    @Test fun reading() = open {
        shot("start")
        for (y in listOf(300, 520, 760, 1000)) { scrollTo(y); bars(true); shot("reading-$y") }
        scrollTo(1500); bars(true); shot("reading-1500")
        bars(false); shot("fullscreen-1500")
        scrollTo(1750); bars(false); shot("fullscreen-1750")
    }

    @Test fun selection() = open {
        scrollTo(1350); bars(true)
        val word = screen(1, WORD_X, WORD_Y)
        repeat(4) {
            if (onMain { view.currentSelection == null }) { press(word); SystemClock.sleep(3_000) }
        }
        shot("selection-word")
        val end = onMain { val b = view.currentSelection!!.bounds.last(); PdfPoint(b.pageNum, b.right, b.bottom) }
        val d = context.resources.displayMetrics.density
        val handle = screen(end.pageNum, end.x, end.y).apply { offset(6 * d, 6 * d) }
        drag(handle, screen(1, END_X, END_Y).apply { offset(6 * d, 6 * d) })
        SystemClock.sleep(2_500)
        shot("selection")
        bars(true); shot("selection-bars")
    }

    @Test fun search() = open {
        scrollTo(1350); bars(true)
        onMain { activity.findViewById<View>(R.id.action_search).performClick() }
        SystemClock.sleep(3_000)
        val field = onMain { find(activity.window.decorView) }!!
        onMain { field.setText("trail") }
        SystemClock.sleep(4_000)
        shot("search-keyboard")
        onMain { context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0) }
        SystemClock.sleep(2_500)
        shot("search")
        onMain { view.scrollTo(0, 1350) }
        SystemClock.sleep(2_500)
        shot("search-1350")
    }

    private fun find(v: View): EditText? = when {
        v is EditText && v.isShown -> v
        v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
        else -> null
    }

    private fun open(block: () -> Unit) {
        val intent = Intent(context, ViewerActivity::class.java).setAction(Intent.ACTION_VIEW)
            .setDataAndType(TestPdfProvider.DEMO_URI, PDF_MIME_TYPE)
        ActivityScenario.launch<ViewerActivity>(intent).use { s ->
            s.onActivity { activity = it; view = it.findViewById(androidx.pdf.R.id.pdfView) }
            val end = SystemClock.uptimeMillis() + 30_000
            while (onMain { view.visiblePagesCount == 0 || activity.findViewById<View>(R.id.loading).isShown }) {
                check(SystemClock.uptimeMillis() < end) { "Not loaded" }
                SystemClock.sleep(50)
            }
            SystemClock.sleep(3_000)
            block()
        }
    }

    private fun scrollTo(y: Int) { onMain { view.scrollTo(0, y) }; SystemClock.sleep(3_000) }

    private fun bars(shown: Boolean) {
        repeat(3) {
            if (onMain { activity.findViewById<View>(R.id.top_bar).isShown } != shown) {
                val p = PointF(view.width * .5f, view.height * .5f)
                val t = SystemClock.uptimeMillis()
                touch(MotionEvent.ACTION_DOWN, t, p); SystemClock.sleep(60); touch(MotionEvent.ACTION_UP, t, p)
                SystemClock.sleep(2_000)
            }
        }
    }

    private fun screen(page: Int, x: Float, y: Float) = onMain {
        val at = IntArray(2).also(view::getLocationOnScreen)
        view.pdfToViewPoint(PdfPoint(page, x, y))!!.apply { offset(at[0].toFloat(), at[1].toFloat()) }
    }

    private fun shot(name: String) {
        val image = instrumentation.uiAutomation.takeScreenshot() ?: return
        context.openFileOutput("$name.png", Context.MODE_PRIVATE).use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun press(p: PointF) {
        val t = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, t, p); SystemClock.sleep(900); touch(MotionEvent.ACTION_UP, t, p)
    }

    private fun drag(a: PointF, b: PointF) {
        val t = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, t, a)
        for (i in 1..60) { SystemClock.sleep(25); touch(MotionEvent.ACTION_MOVE, t, PointF(a.x + (b.x - a.x) * i / 60, a.y + (b.y - a.y) * i / 60)) }
        SystemClock.sleep(600); touch(MotionEvent.ACTION_UP, t, b)
    }

    private fun touch(action: Int, start: Long, p: PointF) {
        val e = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, p.x, p.y, 0)
        e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        instrumentation.uiAutomation.injectInputEvent(e, true); e.recycle()
    }

    private fun <T> onMain(block: () -> T): T {
        var r: Result<T>? = null
        instrumentation.runOnMainSync { r = runCatching(block) }
        return r!!.getOrThrow()
    }

    private companion object {
        const val WORD_X = 118f
        const val WORD_Y = 359f
        const val END_X = 197f
        const val END_Y = 381f
    }
}
