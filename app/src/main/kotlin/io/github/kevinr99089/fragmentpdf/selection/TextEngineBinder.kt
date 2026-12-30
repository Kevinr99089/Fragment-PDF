package io.github.kevinr99089.fragmentpdf.selection

import android.graphics.pdf.models.selection.PageSelection
import android.graphics.pdf.models.selection.SelectionBoundary
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import androidx.annotation.RequiresExtension

@RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
class TextEngineBinder(
    private val openDocument: (ParcelFileDescriptor, String?) -> TextDocument = ::openTextDocument,
) : Binder() {

    private var document: TextDocument? = null
    private val pages = object : LinkedHashMap<Int, TextPage>(PAGES_KEPT_OPEN, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, TextPage>): Boolean {
            val isFull = size > PAGES_KEPT_OPEN
            if (isFull) eldest.value.close()
            return isFull
        }
    }

    @Synchronized
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code != OPEN && code != SELECT) return super.onTransact(code, data, reply, flags)
        val answer = runCatching { if (code == OPEN) open(data) else select(data) }
        reply?.writeInt(if (answer.isSuccess) SUCCESS else FAILURE)
        if (code == SELECT) reply?.writeTypedObject(answer.getOrNull(), 0)
        return true
    }

    @Synchronized
    fun close() {
        pages.values.forEach { runCatching(it::close) }
        pages.clear()
        document?.let { runCatching(it::close) }
        document = null
    }

    private fun open(data: Parcel): PageSelection? {
        val file = requireNotNull(data.readTypedObject(ParcelFileDescriptor.CREATOR))
        document = openDocument(file, data.readString())
        return null
    }

    private fun select(data: Parcel): PageSelection? {
        val index = data.readInt()
        val start = requireNotNull(data.readTypedObject(SelectionBoundary.CREATOR))
        val stop = requireNotNull(data.readTypedObject(SelectionBoundary.CREATOR))
        val page = pages.getOrPut(index) { checkNotNull(document).openPage(index) }
        return page.select(start, stop)?.withMergedLines()
    }

    companion object {
        private const val OPEN = IBinder.FIRST_CALL_TRANSACTION
        private const val SELECT = IBinder.FIRST_CALL_TRANSACTION + 1
        private const val SUCCESS = 1
        private const val FAILURE = 0
        private const val PAGES_KEPT_OPEN = 3

        @Throws(RemoteException::class)
        fun open(engine: IBinder, file: ParcelFileDescriptor, password: String?) {
            engine.call(OPEN, { writeTypedObject(file, 0); writeString(password) }) { }
        }

        @Throws(RemoteException::class)
        fun select(engine: IBinder, page: Int, start: SelectionBoundary, stop: SelectionBoundary): PageSelection? =
            engine.call(
                code = SELECT,
                write = { writeInt(page); writeTypedObject(start, 0); writeTypedObject(stop, 0) },
                read = { readTypedObject(PageSelection.CREATOR) },
            )

        private fun <T> IBinder.call(code: Int, write: Parcel.() -> Unit, read: Parcel.() -> T): T {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.write()
                transact(code, data, reply, 0)
                if (reply.readInt() != SUCCESS) throw RemoteException("The text engine failed")
                return reply.read()
            } finally {
                data.recycle()
                reply.recycle()
            }
        }
    }
}
