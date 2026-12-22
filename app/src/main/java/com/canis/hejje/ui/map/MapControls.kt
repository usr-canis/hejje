package com.canis.hejje.ui.map

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.domain.DriveLight
import com.canis.hejje.domain.Formatter
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.theme.LocalReduceMotion
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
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

/** Light status bar icons over a dark map and dark ones over a bright map; [dark] null leaves them as the theme has them. */
@Composable
internal fun StatusIcons(dark: Boolean?) {
    val window = androidx.activity.compose.LocalActivity.current?.window ?: return
    if (dark == null) return
    androidx.compose.runtime.DisposableEffect(window) {
        val bars = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        val before = bars.isAppearanceLightStatusBars
        onDispose { bars.isAppearanceLightStatusBars = before }
    }
    androidx.compose.runtime.SideEffect { androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !dark }
}

/** What a part of a drive is called: "Night 1 · 01:00–06:19". */
@Composable
private fun partName(parts: List<DriveLight.Part>, part: Int, f: Formatter): String {
    val p = parts.getOrNull(part - 1) ?: return stringResource(R.string.part_whole)
    return stringResource(if (p.day) R.string.part_day else R.string.part_night, p.number, f.time(p.from), f.time(p.to))
}

/**
 * Steps through the days and nights of a drive: 0 is the whole drive, then each part in turn. One can
 * tap anywhere on it or slide along it.
 */
@Composable
internal fun PartSlider(parts: List<DriveLight.Part>, part: Int, f: Formatter, modifier: Modifier = Modifier, onPart: (Int) -> Unit) {
    val palette = LocalPalette.current
    val scheme = MaterialTheme.colorScheme
    val now by rememberUpdatedState(part)
    val pick by rememberUpdatedState(onPart)
    val day = if (palette.isDark) Color(0xFFD9AE55) else Color(0xFFE0AC3F)
    val night = if (palette.isDark) Color(0xFF7D82C4) else Color(0xFF4A4E86)
    val name = partName(parts, part, f)
    val what = stringResource(R.string.part_slider)
    Surface(modifier.fillMaxWidth().height(MapButton), shape = CircleShape, color = scheme.surfaceContainerLow.copy(alpha = 0.94f), shadowElevation = 1.dp) {
        Column(
            Modifier.fillMaxSize()
                .semantics(mergeDescendants = true) {
                    contentDescription = what
                    stateDescription = name
                    progressBarRangeInfo = ProgressBarRangeInfo(part.toFloat(), 0f..parts.size.toFloat(), parts.size - 1)
                    setProgress { v -> v.roundToInt().coerceIn(0, parts.size).let { it != now && run { pick(it); true } } }
                }
                .pointerInput(parts) {
                    val edge = 16.dp.toPx()
                    fun at(x: Float) = ((x - edge) / (size.width - 2 * edge) * (parts.size + 1)).toInt().coerceIn(0, parts.size)
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        if (at(down.position.x) != now) pick(at(down.position.x))
                        drag(down.id) { it.consume(); if (at(it.position.x) != now) pick(at(it.position.x)) }
                    }
                }
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                name, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium, color = scheme.onSurface,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.fillMaxWidth().height(12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                for (i in 0..parts.size) {
                    val on = i == part
                    val fill = when {
                        i == 0 -> Brush.horizontalGradient(0f to night, 0.5f to night, 0.5f to day, 1f to day)
                        parts[i - 1].day -> SolidColor(day)
                        else -> SolidColor(night)
                    }
                    Box(
                        if (on) Modifier.weight(1f).height(12.dp).border(1.5.dp, scheme.onSurface, CircleShape).padding(3.dp).clip(CircleShape).background(fill)
                        else Modifier.weight(1f).height(5.dp).clip(CircleShape).background(fill),
                    )
                }
            }
        }
    }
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
