package io.github.kevinr99089.fragmentpdf

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri

object DocumentIntents {

    fun share(uri: Uri, fileName: String): Intent {
        val send = Intent(Intent.ACTION_SEND)
            .setType(PDF_MIME_TYPE)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, fileName)
            .grantRead(uri, fileName)
        return Intent.createChooser(send, null)
    }

    fun openWith(context: Context, uri: Uri, fileName: String): Intent {
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, PDF_MIME_TYPE)
            .grantRead(uri, fileName)
        return Intent.createChooser(view, null)
            .putExtra(
                Intent.EXTRA_EXCLUDE_COMPONENTS,
                arrayOf(ComponentName(context, ViewerActivity::class.java)),
            )
    }

    fun openHere(context: Context, uri: Uri): Intent = Intent(context, ViewerActivity::class.java)
        .setAction(Intent.ACTION_VIEW)
        .setDataAndType(uri, PDF_MIME_TYPE)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    private fun Intent.grantRead(uri: Uri, label: String): Intent = apply {
        clipData = ClipData.newRawUri(label, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
