package com.canis.hejje.ui.stretch

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class SegmentPageTest {
    @Test fun aTouchOnAFlag_takesItsEnd_andElsewhereMovesTheMap() {
        val a = Offset(100f, 400f)
        val b = Offset(300f, 200f)
        assertEquals(0, grabbed(Offset(110f, 385f), a, b, 1f))
        assertEquals(1, grabbed(Offset(300f, 200f), a, b, 1f))
        assertEquals(-1, grabbed(Offset(200f, 300f), a, b, 1f))
        // Close together: the nearer one.
        assertEquals(1, grabbed(Offset(135f, 390f), a, Offset(125f, 400f), 1f))
    }

    @Test fun driveTimes_useTheWholeChart_butCloseOnesAreNotBlownUp() {
        val wide = timeScale(listOf(1_670_000, 2_000_000, 2_765_000))
        assertEquals(0f, wide(1_670_000), 0.001f)
        assertEquals(1f, wide(2_765_000), 0.001f)
        val close = timeScale(listOf(120_000, 126_000))
        assertEquals(0.45f, close(120_000), 0.001f)
        assertEquals(0.55f, close(126_000), 0.001f)
        assertEquals(0.5f, timeScale(listOf(90_000))(90_000), 0.001f)
    }
}
