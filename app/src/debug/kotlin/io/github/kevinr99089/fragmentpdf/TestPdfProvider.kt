package io.github.kevinr99089.fragmentpdf

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File

class TestPdfProvider : ContentProvider() {

    override fun onCreate() = true

    override fun getType(uri: Uri) = "application/pdf"

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf(if (uri == DEMO_URI) "Mountain Journal.pdf" else "Dense.pdf")) }

    @Synchronized
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val cache = requireNotNull(context).cacheDir
        if (uri == BROKEN_URI) {
            val broken = File(cache, "broken.pdf").apply { writeText("This is not a PDF.") }
            return ParcelFileDescriptor.open(broken, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        if (uri == DEMO_URI) {
            val demo = File(cache, "demo.pdf")
            requireNotNull(context).assets.open("demo.pdf").use { input -> demo.outputStream().use(input::copyTo) }
            return ParcelFileDescriptor.open(demo, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        val file = File(cache, "dense.pdf")
        if (!file.exists()) writeDensePdf(file)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    private fun writeDensePdf(file: File) {
        val document = PdfDocument()
        val paint = Paint().apply { textSize = 6f }
        repeat(PAGES) { index ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, index + 1).create())
            for (column in 0 until COLUMNS) {
                for (line in 0 until LINES) {
                    val text = "Brand%03d 1334, 1099, 1195, %04d".format(line, column * LINES + line)
                    page.canvas.drawText(text, 20f + column * 129f, 20f + line * 7f, paint)
                }
            }
            document.finishPage(page)
        }
        file.outputStream().use(document::writeTo)
        document.close()
    }

    companion object {
        val URI: Uri = Uri.parse("content://io.github.kevinr99089.fragmentpdf.test.files/dense.pdf")
        val DEMO_URI: Uri = Uri.parse("content://io.github.kevinr99089.fragmentpdf.test.files/demo.pdf")
        val BROKEN_URI: Uri = Uri.parse("content://io.github.kevinr99089.fragmentpdf.test.files/broken.pdf")
        const val PAGE_WIDTH = 2608
        const val PAGE_HEIGHT = 765
        private const val PAGES = 2
        private const val COLUMNS = 20
        private const val LINES = 105
    }
}
