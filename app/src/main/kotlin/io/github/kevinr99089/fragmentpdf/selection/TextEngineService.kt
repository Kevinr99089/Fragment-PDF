package io.github.kevinr99089.fragmentpdf.selection

import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresExtension

@RequiresApi(Build.VERSION_CODES.R)
@RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
class TextEngineService : Service() {

    private val engines = mutableMapOf<String?, TextEngineBinder>()

    override fun onBind(intent: Intent): IBinder = engines.getOrPut(intent.identifier) { TextEngineBinder() }

    override fun onUnbind(intent: Intent): Boolean {
        engines.remove(intent.identifier)?.close()
        return false
    }
}
