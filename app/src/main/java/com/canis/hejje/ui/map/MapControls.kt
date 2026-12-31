package com.canis.hejje.ui.map

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.domain.DriveLight
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.TripDays
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.Segments
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.together
import com.canis.hejje.ui.theme.LocalReduceMotion
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Height of the round buttons on a map, and the space between them and the map's edges. */
internal val MapButton = 48.dp
internal val MapEdge = 12.dp

/**
 * Where a map with controls on it sits: [full] when it fills the screen, and how much of its top
 * and bottom the controls and the system bars cover. [cover] is the height of a sheet pulled over the
 * map: the map then sits half of it higher, so its middle is the middle of what one can see.
 */
data class MapFrame(val full: Boolean, val top: Dp, val bottom: Dp, val cover: Dp = 0.dp)

/** @param topButtons whether buttons float over the map's top edge also when it is small. */
@Composable
internal fun mapFrame(full: Boolean, topButtons: Boolean, cover: Dp = 0.dp): MapFrame {
    val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return MapFrame(full, if (full || topButtons) status + 6.dp + MapButton else 0.dp, if (full) nav else 0.dp, cover)
}

/** A round button on the map. */
@Composable
internal fun OverlayButton(icon: ImageVector, description: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(modifier, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f), shadowElevation = 1.dp) {
        IconButton(onClick = onClick) { Icon(icon, description, tint = MaterialTheme.colorScheme.onSurface) }
    }
}

/** Opens the map full screen and shrinks it back: always the same button in the same corner. */
@Composable
internal fun MapSizeButton(full: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = OverlayButton(
    if (full) HejjeIcons.Shrink else HejjeIcons.Expand, stringResource(if (full) R.string.map_shrink else R.string.map_full), modifier, onClick,
)

/** What a map and its recentre button share: whether the map was [moved] by hand, and the wish to undo that. */
@Stable
class MapCentre {
    var moved by mutableStateOf(false)
    var asked by mutableIntStateOf(0)
        private set

    fun recentre() { moved = false; asked++ }
}

/** Brings the map back to the whole of what it shows. It is there only once the map was moved. */
@Composable
internal fun RecentreButton(centre: MapCentre, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    AnimatedVisibility(centre.moved, modifier, enter = fadeIn(), exit = fadeOut()) {
        OverlayButton(HejjeIcons.Recentre, stringResource(R.string.map_recentre)) { haptics.tick(); centre.recentre() }
    }
}

/** What a part of a drive is called: "Night 1", or "At night" when it was night all along. */
@Composable
internal fun partName(scene: DriveLight.Scene, part: Int): String {
    if (part == 0) return stringResource(R.string.part_whole)
    val p = scene.parts.getOrNull(part - 1) ?: return stringResource(if (scene.allDay) R.string.part_by_day else R.string.part_by_night)
    return stringResource(if (p.day) R.string.part_day else R.string.part_night, p.number)
}

/** What the map shows of the drive, in a sentence: a part, with its times. Null for the whole drive. */
@Composable
internal fun partText(scene: DriveLight.Scene, part: Int, f: Formatter, segments: List<Segment> = emptyList()): String? {
    if (part == 0) return null
    val p = scene.parts.getOrNull(part - 1) ?: return stringResource(R.string.part_shown_light)
    // On a trip over several days the day is said too, and in one sentence how far it went then.
    val from = scene.parts.first().from
    val to = scene.parts.last().to
    val driven = remember(segments, p) { TripDays.between(segments, p.from, p.to) }
    val name = partName(scene, part)
    val shown = if (driven == null) stringResource(R.string.part_shown_plain, name, f.timeIn(p.from, from, to), f.timeIn(p.to, from, to))
    else stringResource(R.string.part_shown, name, f.timeIn(p.from, from, to), f.timeIn(p.to, from, to), f.distance(driven.first).together(), f.duration(driven.second).together())
    return shown + " " + stringResource(R.string.part_light)
}

/** The whole drive, then each of its days and nights. A drive that had only one of them has that one to look at. */
@Composable
internal fun PartPicker(scene: DriveLight.Scene, part: Int, modifier: Modifier = Modifier, onPart: (Int) -> Unit) {
    val n = scene.parts.size.coerceAtLeast(1)
    val few = n <= 2
    Segments(
        (0..n).map { partName(scene, it) }, part.coerceIn(0, n), if (few) modifier.fillMaxWidth() else modifier.horizontalScroll(rememberScrollState()),
        icons = (0..n).map { if (it == 0) null else if (scene.parts.getOrNull(it - 1)?.day ?: scene.allDay) HejjeIcons.Sun else HejjeIcons.Moon }, fill = few, onPick = onPart,
    )
}

/** The sky over the middle of the map: [strength] 0 to 1 grows as one zooms in. */
internal class SkyNow(val at: DriveLight.Sample, val strength: Float)

/** Rain, mist and a low sun over the map, once zoomed in to a part of the drive. */
@Composable
internal fun SkyOverlay(sky: SkyNow?, modifier: Modifier = Modifier) {
    val s = sky?.takeIf { it.strength > 0.02f } ?: return
    val raining = s.at.rain >= 0.5
    val still = LocalReduceMotion.current
    var clock by remember { mutableLongStateOf(0L) }
    if (raining && !still) LaunchedEffect(Unit) { while (true) withFrameMillis { clock = it } }
    Canvas(modifier.fillMaxSize()) {
        val a = s.at
        val open = (1 - (a.cloud / 100).pow(2) * 0.75).toFloat()
        val low = if (a.sunEl > -2 && a.sunEl < 16) (1 - abs(a.sunEl - 4) / 13).toFloat() * open * s.strength else 0f
        if (low > 0.02f) {
            // From the side of the map where the sun stood.
            val az = Math.toRadians(a.sunAz)
            val from = Offset(center.x + (sin(az) * size.width / 2).toFloat(), center.y - (cos(az) * size.height / 2).toFloat())
            val to = Offset(2 * center.x - from.x, 2 * center.y - from.y)
            drawRect(Brush.linearGradient(0f to Color(0xFFFFBE60).copy(alpha = 0.42f * low), 0.7f to Color(0x00FFAA5A), start = from, end = to))
        }
        val mist = ((2.2 - a.visKm) / 1.7).coerceIn(0.0, 1.0).toFloat() * s.strength * (if (a.sunEl < -6) 0.2f else if (a.sunEl < 0) 0.34f else 0.45f)
        if (mist > 0.02f) {
            val c = Color(0xFFE6E8EC)
            drawRect(Brush.verticalGradient(listOf(c.copy(alpha = mist), c.copy(alpha = mist * 0.55f), c.copy(alpha = mist * 0.9f))))
        }
        if (raining) {
            val n = (70 * min(1.0, a.rain / 4)).toInt().coerceAtLeast(18)
            val colour = (if (a.dark) Color(0xFFB9CBE6) else Color.White).copy(alpha = 0.6f * s.strength)
            val len = 16.dp.toPx()
            for (i in 0 until n) {
                // Fixed places from the drop's number, so nothing is stored per drop.
                val x = ((i * 0.6180340f) % 1f) * (size.width + len)
                val speed = 0.9f + (i % 7) * 0.09f
                val y = ((i * 0.3819660f * 1.7f + clock % 100_000L / 1000f * speed) % 1f) * (size.height + 2 * len) - len
                drawLine(colour, Offset(x, y), Offset(x - len * 0.22f, y + len), 1.3.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}
