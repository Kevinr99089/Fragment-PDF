package io.github.kevinr99089.fragmentpdf

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Color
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
    ): Cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf("Dense.pdf")) }

    @Synchronized
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val cache = requireNotNull(context).cacheDir
        if (uri == BROKEN_URI) {
            val broken = File(cache, "broken.pdf").apply { writeText("This is not a PDF.") }
            return ParcelFileDescriptor.open(broken, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        if (uri == DARK_URI) {
            val dark = File(cache, "dark.pdf").also(::writeDarkPdf)
            return ParcelFileDescriptor.open(dark, ParcelFileDescriptor.MODE_READ_ONLY)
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

    private fun writeDarkPdf(file: File) {
        val document = PdfDocument()
        val paint = Paint().apply {
            color = Color.LTGRAY
            textSize = 14f
        }
        repeat(DARK_PAGES) { index ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
            page.canvas.drawColor(DARK_COLOR)
            repeat(50) { line -> page.canvas.drawText("Page ${index + 1}, line $line", 60f, 60f + line * 15f, paint) }
            document.finishPage(page)
        }
        file.outputStream().use(document::writeTo)
        document.close()
    }

    companion object {
        val URI: Uri = Uri.parse("content://io.github.kevinr99089.fragmentpdf.test.files/dense.pdf")
        val BROKEN_URI: Uri = Uri.parse("content://io.github.kevinr99089.fragmentpdf.test.files/broken.pdf")
        val DARK_URI: Uri = Uri.parse("content://io.github.kevinr99089.fragmentpdf.test.files/dark.pdf")
        val DARK_COLOR = Color.rgb(16, 16, 24)
        private const val DARK_PAGES = 7
        const val PAGE_WIDTH = 2608
        const val PAGE_HEIGHT = 765
        private const val PAGES = 2
        private const val COLUMNS = 20
        private const val LINES = 105
    }
}
