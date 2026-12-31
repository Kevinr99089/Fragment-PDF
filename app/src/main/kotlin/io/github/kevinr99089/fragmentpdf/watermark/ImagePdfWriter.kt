package io.github.kevinr99089.fragmentpdf.watermark

import android.graphics.Bitmap
import android.util.Size
import java.io.ByteArrayOutputStream
import java.io.OutputStream

/** Writes a PDF made of one JPEG image per page, one page at a time. */
class ImagePdfWriter(private val output: OutputStream) {

    private val offsets = mutableMapOf<Int, Long>()
    private val pages = mutableListOf<Int>()
    private var position = 0L
    private var lastObject = PAGES

    init {
        write("%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n")
    }

    fun addPage(image: Bitmap, pageSize: Size) {
        val jpeg = ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
        val imageObject = ++lastObject
        writeStream(
            imageObject,
            "/Type /XObject /Subtype /Image /Width ${image.width} /Height ${image.height} " +
                "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode",
            jpeg.toByteArray(),
        )
        val contentObject = ++lastObject
        val content = "q ${pageSize.width} 0 0 ${pageSize.height} 0 0 cm /Page Do Q"
        writeStream(contentObject, "", content.toByteArray(Charsets.ISO_8859_1))
        val pageObject = ++lastObject
        writeObject(
            pageObject,
            "<< /Type /Page /Parent $PAGES 0 R /MediaBox [0 0 ${pageSize.width} ${pageSize.height}] " +
                "/Resources << /XObject << /Page $imageObject 0 R >> >> /Contents $contentObject 0 R >>",
        )
        pages += pageObject
    }

    fun finish() {
        val kids = pages.joinToString(" ") { "$it 0 R" }
        writeObject(PAGES, "<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>")
        writeObject(CATALOG, "<< /Type /Catalog /Pages $PAGES 0 R >>")
        val table = position
        write("xref\n0 ${lastObject + 1}\n0000000000 65535 f \n")
        for (number in 1..lastObject) write(offsets.getValue(number).toString().padStart(10, '0') + " 00000 n \n")
        write("trailer\n<< /Size ${lastObject + 1} /Root $CATALOG 0 R >>\nstartxref\n$table\n%%EOF\n")
        output.flush()
    }

    private fun writeObject(number: Int, body: String) {
        offsets[number] = position
        write("$number 0 obj\n$body\nendobj\n")
    }

    private fun writeStream(number: Int, entries: String, content: ByteArray) {
        offsets[number] = position
        write("$number 0 obj\n<< $entries /Length ${content.size} >>\nstream\n")
        write(content)
        write("\nendstream\nendobj\n")
    }

    private fun write(text: String) = write(text.toByteArray(Charsets.ISO_8859_1))

    private fun write(bytes: ByteArray) {
        output.write(bytes)
        position += bytes.size
    }

    private companion object {
        const val CATALOG = 1
        const val PAGES = 2
        const val JPEG_QUALITY = 88
    }
}
