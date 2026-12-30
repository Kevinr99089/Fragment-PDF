package io.github.kevinr99089.fragmentpdf

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.FileNotFoundException
import java.io.IOException

const val PDF_MIME_TYPE = "application/pdf"

data class DocumentInfo(val name: String?, val size: Long?)

class DocumentFiles(private val resolver: ContentResolver) {

    fun describe(uri: Uri): DocumentInfo {
        val info = queryInfo(uri)
        return DocumentInfo(info?.name ?: uri.lastPathSegment?.substringAfterLast('/'), info?.size)
    }

    fun copy(source: Uri, destination: Uri): Boolean =
        try {
            val input = resolver.openInputStream(source) ?: throw FileNotFoundException(source.toString())
            input.use {
                val output = resolver.openOutputStream(destination, "wt")
                    ?: throw FileNotFoundException(destination.toString())
                output.use { input.copyTo(it) }
            }
            true
        } catch (_: IOException) {
            discard(destination)
            false
        } catch (_: SecurityException) {
            discard(destination)
            false
        }

    private fun queryInfo(uri: Uri): DocumentInfo? =
        try {
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) readInfo(cursor) else null
            }
        } catch (_: RuntimeException) {
            null
        }

    private fun readInfo(cursor: Cursor): DocumentInfo {
        val nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
        return DocumentInfo(
            name = if (nameColumn >= 0) cursor.getString(nameColumn)?.takeIf(String::isNotBlank) else null,
            size = if (sizeColumn >= 0) cursor.getLong(sizeColumn).takeIf { it > 0 } else null,
        )
    }

    private fun discard(uri: Uri) {
        runCatching { DocumentsContract.deleteDocument(resolver, uri) }
    }
}
