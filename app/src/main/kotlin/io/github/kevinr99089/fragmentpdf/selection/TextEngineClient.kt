package io.github.kevinr99089.fragmentpdf.selection

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.pdf.models.selection.PageSelection
import android.graphics.pdf.models.selection.SelectionBoundary
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.RemoteException
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresExtension
import java.util.UUID
import java.util.concurrent.Executors

@RequiresApi(Build.VERSION_CODES.R)
@RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
class TextEngineClient(
    private val context: Context,
    private val uri: Uri,
    private val password: String?,
) : AutoCloseable {

    private enum class State { IDLE, STARTING, READY, FAILED }

    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var state = State.IDLE

    @Volatile
    private var engine: IBinder? = null

    val isReady: Boolean
        get() = state == State.READY

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) = openDocument(service)

        override fun onServiceDisconnected(name: ComponentName) = stop()

        override fun onNullBinding(name: ComponentName) = stop()
    }

    @Synchronized
    fun start() {
        if (state != State.IDLE) return
        state = State.STARTING
        val intent = Intent(context, TextEngineService::class.java).setIdentifier(UUID.randomUUID().toString())
        val isBound = runCatching { context.bindService(intent, Context.BIND_AUTO_CREATE, executor, connection) }
        if (isBound.getOrDefault(false) != true) stop()
    }

    @Throws(RemoteException::class)
    fun select(page: Int, start: SelectionBoundary, stop: SelectionBoundary): PageSelection? =
        try {
            TextEngineBinder.select(engine ?: throw RemoteException("The text engine is not ready"), page, start, stop)
        } catch (error: RemoteException) {
            stop()
            throw error
        }

    override fun close() = stop()

    private fun openDocument(service: IBinder) {
        try {
            context.contentResolver.openFileDescriptor(uri, "r").use { file ->
                TextEngineBinder.open(service, requireNotNull(file), password)
            }
            markReady(service)
        } catch (_: Exception) {
            stop()
        }
    }

    @Synchronized
    private fun markReady(service: IBinder) {
        if (state != State.STARTING) return
        engine = service
        state = State.READY
    }

    @Synchronized
    private fun stop() {
        if (state == State.FAILED) return
        val wasStarted = state != State.IDLE
        state = State.FAILED
        engine = null
        if (wasStarted) runCatching { context.unbindService(connection) }
        executor.shutdown()
    }
}
