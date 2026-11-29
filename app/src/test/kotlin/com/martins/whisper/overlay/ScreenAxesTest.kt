package com.martins.whisper.overlay

import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenAxesTest {
    @Test fun `portrait is identity`() {
        assertEquals(3f, ScreenAxes.x(Surface.ROTATION_0, 3f, 4f), 0f)
        assertEquals(4f, ScreenAxes.y(Surface.ROTATION_0, 3f, 4f), 0f)
    }
    @Test fun `landscape swaps axes`() {
        assertEquals(-4f, ScreenAxes.x(Surface.ROTATION_90, 3f, 4f), 0f)
        assertEquals(3f, ScreenAxes.y(Surface.ROTATION_90, 3f, 4f), 0f)
        assertEquals(4f, ScreenAxes.x(Surface.ROTATION_270, 3f, 4f), 0f)
        assertEquals(-3f, ScreenAxes.y(Surface.ROTATION_270, 3f, 4f), 0f)
    }
    @Test fun `upside down negates`() {
        assertEquals(-3f, ScreenAxes.x(Surface.ROTATION_180, 3f, 4f), 0f)
        assertEquals(-4f, ScreenAxes.y(Surface.ROTATION_180, 3f, 4f), 0f)
    }
}
