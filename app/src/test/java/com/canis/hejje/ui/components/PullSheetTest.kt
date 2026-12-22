package com.canis.hejje.ui.components

import androidx.compose.runtime.mutableStateOf
import com.canis.hejje.ui.components.PullSheet.Stop
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test

class PullSheetTest {
    private val stops = floatArrayOf(500f, 900f, 1500f)

    @Test fun lettingGo_restsAtTheNearestStop() {
        assertEquals(Stop.UP, PullSheet.next(650f, 0f, stops))
        assertEquals(Stop.MIDDLE, PullSheet.next(750f, 100f, stops))
        assertEquals(Stop.DOWN, PullSheet.next(1300f, -100f, stops))
    }

    @Test fun aFlick_goesToTheNextStopItsWay_andNoFurther() {
        assertEquals(Stop.MIDDLE, PullSheet.next(1450f, -3000f, stops))
        assertEquals(Stop.UP, PullSheet.next(890f, -3000f, stops))
        assertEquals(Stop.MIDDLE, PullSheet.next(510f, 3000f, stops))
        assertEquals(Stop.DOWN, PullSheet.next(910f, 3000f, stops))
        assertEquals(Stop.DOWN, PullSheet.next(1500f, 3000f, stops))
    }

    @Test fun aLowScreen_whereStopsMeet_staysInside() {
        val low = floatArrayOf(230f, 230f, 260f)
        assertEquals(Stop.DOWN, PullSheet.next(230f, 3000f, low))
        assertEquals(230f, low[PullSheet.next(260f, -3000f, low).ordinal])
    }

    @Test fun pulling_stopsAtTheEnds_andTellsWhatItUsed() {
        val s = PullSheet(CoroutineScope(Dispatchers.Unconfined), mutableStateOf(Stop.MIDDLE), still = true)
        s.measure(500f, 900f, 1500f)
        assertEquals(900f, s.top)
        assertEquals(-400f, s.drag(-450f))
        assertEquals(1000f, s.drag(5000f))
        s.go(Stop.MIDDLE)
        assertEquals(900f, s.top)
        // Turning the phone keeps the stop, not the pixels.
        s.measure(230f, 300f, 600f)
        assertEquals(300f, s.top)
    }
}
