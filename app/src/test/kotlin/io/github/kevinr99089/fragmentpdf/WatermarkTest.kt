package io.github.kevinr99089.fragmentpdf

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.util.Size
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.isVisible
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.bottomsheet.BottomSheetDialog
import io.github.kevinr99089.fragmentpdf.watermark.ImagePdfWriter
import io.github.kevinr99089.fragmentpdf.watermark.Watermark
import io.github.kevinr99089.fragmentpdf.watermark.WatermarkSheet
import io.github.kevinr99089.fragmentpdf.watermark.WatermarkedCopy
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class WatermarkTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val destination = File(context.cacheDir, "copy.pdf")

    @Before
    fun setUp() {
        Robolectric.setupContentProvider(FakePdfProvider::class.java, FakePdfProvider.AUTHORITY)
        File(context.cacheDir, "source.pdf").writeText("%PDF-1.4")
    }

    @Test
    fun `covers the four corners and the middle of light and dark pages`() {
        for (background in listOf(Color.WHITE, Color.BLACK)) {
            for ((width, height) in listOf(600 to 850, 850 to 600, 2600 to 760, 300 to 300)) {
                val page = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(background) }
                Watermark("Location").draw(Canvas(page), width, height)
                for (column in 0..2) for (row in 0..2) {
                    val zone = Bitmap.createBitmap(page, column * width / 3, row * height / 3, width / 3, height / 3)
                    assertTrue("$width x $height: $column, $row", zone.differsFrom(background))
                }
            }
        }
    }

    @Test
    fun `leaves the page untouched without text`() {
        val page = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        Watermark("  ").draw(Canvas(page), 100, 100)
        assertFalse(page.differsFrom(Color.WHITE))
    }

    @Test
    fun `writes a PDF whose table points to every object`() {
        val output = ByteArrayOutputStream()
        val image = Bitmap.createBitmap(20, 30, Bitmap.Config.ARGB_8888)
        ImagePdfWriter(output).apply {
            repeat(3) { addPage(image, Size(595, 842)) }
            finish()
        }
        val pdf = output.toByteArray().toString(Charsets.ISO_8859_1)
        val table = pdf.substringAfterLast("startxref\n").substringBefore('\n').toInt()
        assertTrue(pdf.startsWith("xref\n0 12\n", table))
        val offsets = pdf.substring(table).lines().drop(3).takeWhile { it.endsWith(" n ") }.map { it.take(10).toInt() }
        assertEquals(11, offsets.size)
        offsets.forEachIndexed { index, offset -> assertTrue(pdf.startsWith("${index + 1} 0 obj", offset)) }
    }

    @Test
    fun `keeps images sharp without using too much memory`() {
        assertEquals(Size(1653, 2339), WatermarkedCopy.imageSize(Size(595, 842)))
        val poster = WatermarkedCopy.imageSize(Size(5000, 5000))
        assertEquals(9_000_000f, poster.width.toFloat() * poster.height, 10_000f)
    }

    @Test
    fun `names the copy after its watermark`() {
        assertEquals("CNI - Location immobilière.pdf", WatermarkSheet.watermarkedFileName("CNI", "Location immobilière"))
        assertEquals("CNI - 31 12 2026.pdf", WatermarkSheet.watermarkedFileName("CNI", "31/12/2026"))
        assertEquals("Test.pdf", WatermarkSheet.watermarkedFileName("", "Test"))
    }

    @Test
    fun `creates the copy, shows the progress and opens the result`() {
        val secondPage = CountDownLatch(1)
        var isCopying = false
        FakePdfEngine(pageCount = 3, drawing = { page -> if (isCopying && page == 1) secondPage.await(10, TimeUnit.SECONDS) })
            .install(context)
        launch { activity ->
            val sheet = openSheet(activity)
            assertTrue((sheet.requireDialog() as BottomSheetDialog).edgeToEdgeEnabled)
            val save = sheet.requireView().findViewById<View>(R.id.action_save_watermark)
            assertFalse(save.isEnabled)
            sheet.requireView().findViewById<EditText>(R.id.watermark_text).setText("Location immobilière")
            waitUntil("preview") { save.isEnabled }
            assertNotNull(sheet.requireView().findViewById<ImageView>(R.id.preview).drawable.toBitmap())

            isCopying = true
            save.performClick()
            val request = shadowOf(activity).nextStartedActivityForResult
            shadowOf(activity).clearNextStartedActivities()
            assertEquals("Facture janvier - Location immobilière.pdf", request.intent.getStringExtra(Intent.EXTRA_TITLE))
            shadowOf(activity).receiveResult(request.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(destination)))
            val count = sheet.requireView().findViewById<TextView>(R.id.progress_count)
            waitUntil("first page") { count.isShown && count.text == "1 / 3" }
            secondPage.countDown()
            waitUntil("end") { shadowOf(activity).peekNextStartedActivity()?.data == Uri.fromFile(destination) }
            assertFalse(sheet.isAdded && sheet.dialog?.isShowing == true)
            assertTrue(destination.readBytes().toString(Charsets.ISO_8859_1).trimEnd().endsWith("%%EOF"))
        }
    }

    @Test
    fun `stops the copy when the sheet is closed`() {
        val secondPage = CountDownLatch(1)
        var isCopying = false
        FakePdfEngine(pageCount = 3, drawing = { page -> if (isCopying && page == 1) secondPage.await(10, TimeUnit.SECONDS) })
            .install(context)
        launch { activity ->
            val sheet = openSheet(activity)
            sheet.requireView().findViewById<EditText>(R.id.watermark_text).setText("Test")
            val save = sheet.requireView().findViewById<View>(R.id.action_save_watermark)
            waitUntil("preview") { save.isEnabled }
            isCopying = true
            save.performClick()
            val request = shadowOf(activity).nextStartedActivityForResult
            shadowOf(activity).clearNextStartedActivities()
            shadowOf(activity).receiveResult(request.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(destination)))
            waitUntil("copy in progress") { sheet.requireView().findViewById<View>(R.id.progress).isVisible }
            requireNotNull(sheet.dialog).cancel()
            secondPage.countDown()
            ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
            Thread.sleep(300)
            ShadowLooper.idleMainLooper()
            assertEquals(null, shadowOf(activity).peekNextStartedActivity())
            assertFalse(destination.exists() && destination.readText(Charsets.ISO_8859_1).contains("%%EOF"))
        }
    }

    private fun openSheet(activity: ViewerActivity): WatermarkSheet {
        waitUntil("document") { activity.findViewById<View>(R.id.action_watermark).isVisible }
        activity.findViewById<View>(R.id.action_watermark).performClick()
        waitUntil("sheet") { activity.supportFragmentManager.findFragmentByTag(WatermarkSheet.TAG)?.view != null }
        return activity.supportFragmentManager.findFragmentByTag(WatermarkSheet.TAG) as WatermarkSheet
    }

    private fun launch(block: (ViewerActivity) -> Unit) {
        val intent = Intent(context, ViewerActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setDataAndType(FakePdfProvider.uri("source.pdf"), PDF_MIME_TYPE)
        ActivityScenario.launch<ViewerActivity>(intent).use { it.onActivity(block) }
    }

    private fun waitUntil(expectation: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Timed out waiting for: $expectation" }
            Thread.sleep(10)
            ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
        }
    }

    private fun Bitmap.differsFrom(color: Int): Boolean =
        IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }.any { it != color }
}
