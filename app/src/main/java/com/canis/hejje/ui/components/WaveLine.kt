package com.canis.hejje.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.domain.DriveWave
import com.canis.hejje.domain.DriveWave.Kind
import com.canis.hejje.ui.theme.LocalPalette
import kotlin.math.min
import kotlin.math.sin

/** The drive from left to right: waves where it moved, flat where it stood still, dots where it was parked. */
@Composable
fun WaveLine(parts: List<DriveWave.Part>, said: String, modifier: Modifier = Modifier) {
    val accent = LocalPalette.current.accent
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier.fillMaxWidth().height(28.dp).semantics { contentDescription = said }) {
        val widths = DriveWave.widths(parts, size.width, 34.dp.toPx(), 7.dp.toPx())
        var x = 0f
        parts.forEachIndexed { i, p -> piece(p.kind, x, x + widths[i], accent, quiet); x += widths[i] }
    }
}

/** What the line's looks mean; only those that are on it. */
@Composable
fun WaveLegend(parts: List<DriveWave.Part>, modifier: Modifier = Modifier) {
    val accent = LocalPalette.current.accent
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    FlowRow(modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (kind in Kind.entries) if (parts.any { it.kind == kind }) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Canvas(Modifier.size(24.dp, 16.dp)) { piece(kind, 0f, size.width, accent, quiet, small = true) }
            Text(stringResource(waveLabel(kind)), style = MaterialTheme.typography.bodySmall, color = quiet)
        }
    }
}

fun waveLabel(kind: Kind): Int = when (kind) {
    Kind.MOVING -> R.string.stat_moving
    Kind.STANDING -> R.string.stat_idle
    Kind.PARKED -> R.string.wave_parked
    Kind.NO_GPS -> R.string.stat_no_gps
    Kind.UNRECORDED -> R.string.stat_unrecorded
}

/** The same line on paper: from [x] on, [width] wide, around [y]. */
fun drawWave(canvas: android.graphics.Canvas, parts: List<DriveWave.Part>, x: Float, y: Float, width: Float, accent: Color, quiet: Color) {
    val widths = DriveWave.widths(parts, width, 26f, 6f)
    var at = x
    parts.forEachIndexed { i, p -> waveMark(canvas, p.kind, at, at + widths[i], y, accent, quiet, small = false); at += widths[i] }
}

/** One part of it, or its mark in the list of what they mean. */
fun waveMark(canvas: android.graphics.Canvas, kind: Kind, from: Float, to: Float, y: Float, accent: Color, quiet: Color, small: Boolean = true) =
    CanvasDrawScope().draw(Density(.8f), LayoutDirection.Ltr, Canvas(canvas), Size(to, 2 * y)) { piece(kind, from, to, accent, quiet, small) }

private fun DrawScope.piece(kind: Kind, from: Float, to: Float, accent: Color, quiet: Color, small: Boolean = false) {
    val d = 1.dp.toPx()
    val wide = (if (small) 3f else 4f) * d
    // Room for the round ends, so that two parts beside each other do not touch.
    val a = from + wide / 2 + d
    val b = maxOf(a + .1f, to - wide / 2 - d)
    val y = size.height / 2
    fun flat(color: Color, dash: FloatArray? = null) = drawLine(color, Offset(a, y), Offset(b, y), wide, StrokeCap.Round, dash?.let { PathEffect.dashPathEffect(it) })
    when (kind) {
        Kind.MOVING -> {
            val high = (if (small) 3.5f else 6f) * d
            val path = Path().apply {
                moveTo(a, y)
                var x = a
                while (x < b) {
                    x = min(b, x + d)
                    lineTo(x, y - high * sin((x - a) / d * (if (small) .55f else .36f)) * minOf(1f, (x - a) / (5 * d), (b - x) / (5 * d)))
                }
            }
            drawPath(path, accent, style = Stroke(wide, cap = StrokeCap.Round))
        }
        Kind.STANDING -> flat(quiet.copy(alpha = .6f))
        Kind.PARKED -> flat(quiet, floatArrayOf(.1f * d, 9 * d))
        Kind.NO_GPS -> flat(accent.copy(alpha = .45f), floatArrayOf(5 * d, 8 * d))
        Kind.UNRECORDED -> flat(quiet.copy(alpha = .5f), floatArrayOf(5 * d, 8 * d))
    }
}
