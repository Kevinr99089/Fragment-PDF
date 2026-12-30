package io.github.kevinr99089.fragmentpdf

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintDocumentAdapter.WriteResultCallback
import android.print.RecordingWriteCallback
import androidx.core.content.IntentCompat
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.util.concurrent.InlineExecutorService

@RunWith(RobolectricTestRunner::class)
class DocumentTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val files = DocumentFiles(context.contentResolver)
    private val content = ByteArray(300_000) { (it * 31).toByte() }
    private val source = FakePdfProvider.uri("source.pdf")

    @Before
    fun setUp() {
        Robolectric.setupContentProvider(FakePdfProvider::class.java, FakePdfProvider.AUTHORITY)
        File(context.cacheDir, "source.pdf").writeBytes(content)
    }

    @Test
    fun `reads the name and size given by the provider`() {
        assertEquals(DocumentInfo(FakePdfProvider.FILE_NAME, FakePdfProvider.FILE_SIZE), files.describe(source))
    }

    @Test
    fun `falls back to the address when the provider gives no name`() {
        assertEquals(FakePdfProvider.UNNAMED, files.describe(FakePdfProvider.uri(FakePdfProvider.UNNAMED)).name)
    }

    @Test
    fun `saves an identical copy`() {
        assertTrue(files.copy(source, FakePdfProvider.uri("copy.pdf")))
        assertArrayEquals(content, File(context.cacheDir, "copy.pdf").readBytes())
    }

    @Test
    fun `reports a copy that fails`() {
        assertFalse(files.copy(FakePdfProvider.uri("missing.pdf"), FakePdfProvider.uri("copy.pdf")))
    }

    @Test
    fun `shares the document with read access`() {
        val chooser = DocumentIntents.share(source, "a.pdf")
        val send = target(chooser)
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals(PDF_MIME_TYPE, send.type)
        assertEquals(source, IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java))
        assertReadAccess(send)
        assertReadAccess(chooser)
    }

    @Test
    fun `opens in another app without offering itself`() {
        val chooser = DocumentIntents.openWith(context, source, "a.pdf")
        val view = target(chooser)
        assertEquals(Intent.ACTION_VIEW, view.action)
        assertEquals(source, view.data)
        assertReadAccess(view)
        val excluded = IntentCompat.getParcelableArrayExtra(
            chooser,
            Intent.EXTRA_EXCLUDE_COMPONENTS,
            ComponentName::class.java,
        )
        assertEquals(ComponentName(context, ViewerActivity::class.java), excluded?.single())
    }

    @Test
    fun `sends the untouched document to the printer`() {
        val printed = File(context.cacheDir, "printed.pdf")
        val callback = RecordingWriteCallback()
        print(printed, CancellationSignal(), callback)
        assertEquals("finished", callback.result)
        assertArrayEquals(content, printed.readBytes())
    }

    @Test
    fun `stops printing when cancelled`() {
        val callback = RecordingWriteCallback()
        val signal = CancellationSignal().apply { cancel() }
        print(File(context.cacheDir, "cancelled.pdf"), signal, callback)
        assertEquals("cancelled", callback.result)
    }

    private fun print(target: File, signal: CancellationSignal, callback: WriteResultCallback) {
        val mode = ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_WRITE_ONLY
        PdfPrintAdapter(context.contentResolver, source, "a.pdf", 3, InlineExecutorService())
            .onWrite(arrayOf(PageRange.ALL_PAGES), ParcelFileDescriptor.open(target, mode), signal, callback)
    }

    private fun target(chooser: Intent): Intent =
        requireNotNull(IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java))

    private fun assertReadAccess(intent: Intent) {
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(source, intent.clipData?.getItemAt(0)?.uri)
    }
}
