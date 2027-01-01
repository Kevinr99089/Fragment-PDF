package io.github.kevinr99089.fragmentpdf

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Binder
import android.os.ext.SdkExtensions
import androidx.pdf.PdfDocumentRemote
import androidx.pdf.models.Dimensions
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers

class FakePdfEngine(
    private val pageCount: Int = 3,
    private val status: Int = STATUS_SUCCESS,
    private val rendering: CountDownLatch = CountDownLatch(0),
    private val renderingTimeMs: Long = 0,
    private val drawing: (Int) -> Unit = {},
    private val searching: (Int) -> Unit = {},
    private val measuring: (Int) -> Unit = {},
    private val linking: (Int) -> Unit = {},
    private val background: (Int) -> Int = { Color.WHITE },
) {

    private val remote = Proxy.newProxyInstance(
        PdfDocumentRemote::class.java.classLoader,
        arrayOf(PdfDocumentRemote::class.java),
    ) { _, method, arguments -> answer(method, arguments.orEmpty()) } as PdfDocumentRemote

    private val binder = Binder().apply { attachInterface(remote, PdfDocumentRemote.DESCRIPTOR) }

    fun install(context: Context, sdkExtension: Int = 19) {
        ReflectionHelpers.setStaticField(SdkExtensions::class.java, "S_EXTENSION_INT", sdkExtension)
        val service = ComponentName(context, "androidx.pdf.service.PdfDocumentServiceImpl")
        shadowOf(context.applicationContext as Application)
            .setComponentNameAndServiceForBindService(service, binder)
    }

    private fun answer(method: Method, arguments: Array<out Any?>): Any? = when (method.name) {
        "asBinder" -> binder
        "openPdfDocument" -> status
        "numPages" -> pageCount
        "getPageDimensions" -> Dimensions(PAGE_WIDTH, PAGE_HEIGHT).also { measuring(arguments[0] as Int) }
        "searchPageText" -> emptyList<Any>().also { searching(arguments[0] as Int) }
        "getPageGotoLinks" -> null.also { linking(arguments[0] as Int) }
        "getPageBitmap" -> drawPage(arguments[0] as Int, arguments[1] as Int, arguments[2] as Int)
        "getTileBitmap" -> drawTile(arguments.map { it as? Int ?: 0 })
        else -> when (method.returnType) {
            Int::class.javaPrimitiveType -> 0
            List::class.java -> emptyList<Any>()
            else -> null
        }
    }

    private fun drawPage(page: Int, width: Int, height: Int): Bitmap =
        drawTile(listOf(page, width, height, width, height, 0, 0))

    private fun drawTile(values: List<Int>): Bitmap {
        rendering.await(10, TimeUnit.SECONDS)
        Thread.sleep(renderingTimeMs)
        val (page, width, height, pageWidth) = values
        drawing(page)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(background(page)) }
        val scale = pageWidth.toFloat() / PAGE_WIDTH
        canvas.translate(-values[5].toFloat(), -values[6].toFloat())
        canvas.scale(scale, scale)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 28f }
        canvas.drawText("Page ${page + 1}", 60f, 90f, paint)
        paint.textSize = 14f
        repeat(LINES) { canvas.drawText("Lorem ipsum dolor sit amet, consectetur adipiscing elit.", 60f, 140f + it * 26, paint) }
        return bitmap
    }

    companion object {
        const val STATUS_SUCCESS = 0
        const val STATUS_WRONG_PASSWORD = 1
        const val STATUS_BROKEN = 2
        private const val PAGE_WIDTH = 595
        private const val PAGE_HEIGHT = 842
        private const val LINES = 24
    }
}
