package com.canis.hejje.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.canis.hejje.ui.theme.LocalReduceMotion
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A page pulled up and down over what is behind it, resting at one of three heights. The page itself
 * is a scrolling list: pulling moves the sheet first and scrolls the list once the sheet is all the way up.
 */
class PullSheet internal constructor(private val scope: CoroutineScope, saved: MutableState<Stop>, private val still: Boolean) {
    enum class Stop { UP, MIDDLE, DOWN }

    /** Where the sheet rests, or is on its way to. */
    var rest by saved
        private set

    /** The sheet's top edge now, px from the top. */
    var top by mutableFloatStateOf(0f)
        private set

    private var stops = floatArrayOf(0f, 0f, 0f)
    private var job: Job? = null

    /** What of the page was touched last, px below its edge, and how the map is brought to view over it. */
    internal var touched = 0f
    internal var reveal: (Float) -> Unit = {}

    /**
     * With the page all the way up the map is a strip: its edge comes down over what is above the graph or place
     * touched, which stays where it is, under the finger.
     */
    fun showMap() = reveal(touched)

    /** The top edge at [stop], px. */
    fun at(stop: Stop) = stops[stop.ordinal]

    fun measure(up: Float, middle: Float, down: Float) {
        val now = floatArrayOf(up, middle, down)
        if (now.contentEquals(stops)) return
        job?.cancel()
        stops = now
        top = at(rest)
    }

    fun go(stop: Stop, velocity: Float = 0f) {
        rest = stop
        job?.cancel()
        if (still) { top = at(stop); return }
        job = scope.launch {
            animate(top, at(stop), velocity, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) { v, _ -> top = v.coerceIn(stops[0], stops[2]) }
        }
    }

    /**
     * From all the way up, brings the edge down to show what is behind, while what was touched [at] px below the
     * edge stays where it is on the screen: [scroll] moves the page along (it returns how far it could). The edge
     * stops [keep] px above it. Only when that is higher than [least] does the page come down with it, and never
     * so far that what was touched goes below [most].
     */
    fun uncover(at: Float, keep: Float, least: Float, most: Float, scroll: (Float) -> Float) {
        if (rest != Stop.UP) return
        val from = at(Stop.UP)
        val hold = (from + at - keep).coerceAtLeast(from)
        val to = maxOf(hold, least).coerceAtMost(at(Stop.MIDDLE))
        val room = (most - (from + at)).coerceAtLeast(0f)
        rest = Stop.MIDDLE
        job?.cancel()
        var held = 0f
        var sunk = 0f
        fun move(edge: Float) {
            val by = edge - top
            if (by <= 0f) return
            // As far as the page can be held, it is; the rest it comes along.
            val used = scroll(minOf(by, hold - from - held))
            held += used
            val sinks = (by - used).coerceAtMost(room - sunk)
            sunk += sinks
            top += used + sinks
        }
        if (still) { move(to); return }
        job = scope.launch { animate(top, to, 0f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) { v, _ -> move(v) } }
    }

    /** The next of the three heights, for a tap on its handle: from half way up to the page alone, then the map alone, and back. */
    fun step() = go(when (rest) { Stop.MIDDLE -> Stop.UP; Stop.UP -> Stop.DOWN; Stop.DOWN -> Stop.MIDDLE })

    /** Moves with the finger; returns how much of [by] was used. */
    internal fun drag(by: Float): Float {
        job?.cancel()
        val before = top
        top = (before + by).coerceIn(stops[0], stops[2])
        return top - before
    }

    internal val scroll = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource) =
            if (source == NestedScrollSource.UserInput && available.y < 0) Offset(0f, drag(available.y)) else Offset.Zero

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
            if (source == NestedScrollSource.UserInput && available.y > 0) Offset(0f, drag(available.y)) else Offset.Zero

        // Let go while the sheet is off its top: it goes on to a stop, and the list stays where it is.
        override suspend fun onPreFling(available: Velocity): Velocity {
            if (top <= stops[0] + 0.5f) {
                if (rest != Stop.UP) go(Stop.UP)
                return Velocity.Zero
            }
            go(next(top, available.y, stops), available.y)
            return available
        }
    }

    internal companion object {
        /** Slower than this (px/s) counts as letting go, not as a flick. */
        const val FLICK = 700f

        /** The stop to come to rest at: the next one in the direction of a flick, else the nearest. */
        fun next(top: Float, velocity: Float, stops: FloatArray): Stop {
            val i = when {
                velocity <= -FLICK -> stops.indices.lastOrNull { stops[it] < top - 1 } ?: 0
                velocity >= FLICK -> stops.indices.firstOrNull { stops[it] > top + 1 } ?: stops.lastIndex
                else -> stops.indices.minBy { abs(stops[it] - top) }
            }
            return Stop.entries[i]
        }
    }
}

@Composable
fun rememberPullSheet(): PullSheet {
    val saved = rememberSaveable { mutableStateOf(PullSheet.Stop.MIDDLE) }
    val scope = rememberCoroutineScope()
    val still = LocalReduceMotion.current
    return remember(still) { PullSheet(scope, saved, still) }
}

/**
 * Down, only the page's first item ([headPx] tall) is to be read: what comes after it fades out, or its
 * cut-off top would show under it, behind the navigation bar.
 */
fun Modifier.onlyHeadWhenDown(sheet: PullSheet, headPx: Int, page: Color): Modifier = drawWithContent {
    drawContent()
    val hidden = 1f - (sheet.at(PullSheet.Stop.DOWN) - sheet.top) / 48.dp.toPx()
    if (headPx > 0 && hidden > 0f) drawRect(page, Offset(0f, headPx.toFloat()), Size(size.width, size.height - headPx), hidden.coerceAtMost(1f))
}
