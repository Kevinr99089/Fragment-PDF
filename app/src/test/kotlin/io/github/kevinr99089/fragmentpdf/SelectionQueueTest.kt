package io.github.kevinr99089.fragmentpdf

import io.github.kevinr99089.fragmentpdf.selection.SelectionQueue
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionQueueTest {

    @Test
    fun `shows results while the finger keeps moving`() = checkUpdates(requestsPerMove = 1)

    @Test
    fun `shows results for a selection across pages`() = checkUpdates(requestsPerMove = 3)

    private fun checkUpdates(requestsPerMove: Int) = runBlocking {
        val queue = SelectionQueue()
        val shown = Collections.synchronizedList(mutableListOf<Int>())
        val scope = CoroutineScope(Dispatchers.Default)
        var job: Job? = null
        repeat(MOVES) { move ->
            val previous = job
            job = scope.launch {
                previous?.cancelAndJoin()
                repeat(requestsPerMove) { queue.run { Thread.sleep(20) } }
                shown += move
            }
            delay(5)
        }
        val shownDuringMoves = shown.size
        job?.join()
        assertTrue("Only $shownDuringMoves updates", shownDuringMoves >= 5)
        assertEquals("Results arrived out of order", shown.sorted(), shown.toList())
        assertEquals("The last position is missing", MOVES - 1, shown.last())
    }

    private companion object {
        const val MOVES = 150
    }
}
