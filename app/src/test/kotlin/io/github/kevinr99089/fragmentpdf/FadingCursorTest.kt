package io.github.kevinr99089.fragmentpdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FadingCursorTest {

    @Test
    fun `fades in and out around the system blink`() {
        assertEquals(0f, FadingCursor.opacity(0), 0.01f)
        assertEquals(1f, FadingCursor.opacity(250), 0.01f)
        assertEquals(0f, FadingCursor.opacity(500), 0.01f)
    }

    @Test
    fun `never changes abruptly`() {
        for (time in 0L..500L step 16) {
            assertTrue(FadingCursor.opacity(time + 16) - FadingCursor.opacity(time) in -0.15f..0.15f)
        }
    }

    @Test
    fun `stays hidden once the system has hidden it`() {
        assertEquals(0f, FadingCursor.opacity(900), 0.01f)
    }
}
