package com.canis.hejje.ui.detail

import com.canis.hejje.domain.Formatter
import org.junit.Assert.assertEquals
import org.junit.Test

class TimeTextTest {
    private fun text(drive: Int, parked: Int) = timeText(drive * 60_000L, parked * 60_000L, Formatter())

    @Test fun timeAndParked_fitOnOneLine_andNeverLoseWhatTheyAre() {
        assertEquals("26 min", text(26, 0))
        assertEquals("26 / 25 min", text(26, 25))
        assertEquals("2 h 48 / 12 h 4", text(168, 724))
        assertEquals("2 h 48 / 25 min", text(168, 25))
        assertEquals("48 min / 12 h 4", text(48, 724))
        assertEquals("26 min / 40 s", timeText(26 * 60_000L, 40_000, Formatter()))
    }
}
