package io.github.kevinr99089.fragmentpdf.selection

import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class SelectionQueue {

    private val current = AtomicReference<Job?>()

    suspend fun <T> run(request: suspend () -> T): T {
        waitForTurn()
        return withContext(NonCancellable) { request() }
    }

    private suspend fun waitForTurn() {
        val context = currentCoroutineContext()
        val job = context[Job]
        while (true) {
            val previous = current.get()
            if (previous === job) return
            withTimeoutOrNull(LONGEST_WAIT_MS) { previous?.join() }
            context.ensureActive()
            if (current.compareAndSet(previous, job)) return
        }
    }

    private companion object {
        const val LONGEST_WAIT_MS = 2_000L
    }
}
