package com.canis.hejje.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.theme.LocalPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A feature that was taken out: what it was called, when it lived, and what it died of. */
internal enum class Grave(@StringRes val title: Int, @StringRes val dates: Int, @StringRes val text: Int) {
    STREAK(R.string.grave_streak, R.string.grave_streak_dates, R.string.grave_streak_text),
    WIDGET(R.string.grave_widget, R.string.grave_widget_dates, R.string.grave_widget_text),
    REPLAY(R.string.grave_replay, R.string.grave_replay_dates, R.string.grave_replay_text),
    STOPS(R.string.grave_stops, R.string.grave_stops_dates, R.string.grave_stops_text),
    STYLES(R.string.grave_styles, R.string.grave_styles_dates, R.string.grave_styles_text),
    LIVE(R.string.grave_live, R.string.grave_live_dates, R.string.grave_live_text),
    AUTO(R.string.grave_auto, R.string.grave_auto_dates, R.string.grave_auto_text),
    TURNS(R.string.grave_turns, R.string.grave_turns_dates, R.string.grave_turns_text),
    ACTIVITY(R.string.grave_activity, R.string.grave_activity_dates, R.string.grave_activity_text),
    RPM(R.string.grave_rpm, R.string.grave_rpm_dates, R.string.grave_rpm_text),
    BUTTON3D(R.string.grave_button3d, R.string.grave_button3d_dates, R.string.grave_button3d_text),
    WAYS(R.string.grave_ways, R.string.grave_ways_dates, R.string.grave_ways_text),
    TREES(R.string.grave_trees, R.string.grave_trees_dates, R.string.grave_trees_text),
    ASK(R.string.grave_ask, R.string.grave_ask_dates, R.string.grave_ask_text),
}

/** Where removed features rest, at the bottom of About. A new one goes first. */
@Composable
internal fun Graveyard() {
    SectionTitle(stringResource(R.string.grave_title))
    Text(stringResource(R.string.grave_text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    // Beside each other only where their words fit.
    val beside = if (LocalConfiguration.current.let { it.screenWidthDp / it.fontScale } < 340) 1 else 2
    Grave.entries.chunked(beside).forEach { pair ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            pair.forEach { Headstone(it, Modifier.weight(1f).fillMaxHeight()) }
            if (pair.size < beside) Spacer(Modifier.weight(1f))
        }
    }
}

/** The stone's own colours, and those of what is left at its foot. */
private class Stone(val face: Color, val side: Color, val cut: Color, val text: Color, val soft: Color, val glow: Float)

private val DAY = Stone(Color(0xFFDFDCD5), Color(0xFFB5B0A6), Color(0xFFC4BFB5), Color(0xFF2B2A27), Color(0xFF55524B), .35f)
private val NIGHT = Stone(Color(0xFF3A3D40), Color(0xFF212325), Color(0xFF54585C), Color(0xFFECEAE6), Color(0xFFBDBAB3), .5f)

/** A shouldered slab on a plinth, with a marigold and a lit lamp (a diya) at its foot. */
@Composable
private fun Headstone(g: Grave, modifier: Modifier) {
    val c = if (LocalPalette.current.isDark) NIGHT else DAY
    Column(
        modifier.semantics(mergeDescendants = true) {}.drawBehind { stone(c) }
            .padding(start = 20.dp, end = 24.dp, top = 32.dp, bottom = FOOT + 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.grave_rip), style = MaterialTheme.typography.labelMedium, color = c.soft)
        Text(stringResource(g.title), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, color = c.text, textAlign = TextAlign.Center)
        Text(stringResource(g.dates), style = MaterialTheme.typography.bodySmall, color = c.soft, textAlign = TextAlign.Center)
        Text(stringResource(g.text), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = c.soft, textAlign = TextAlign.Center)
    }
}

/** From the bottom of the slab to the ground. */
private val FOOT = 24.dp

private fun DrawScope.stone(c: Stone) {
    val d = 1.dp.toPx()
    val w = size.width
    val foot = size.height - FOOT.toPx()
    // The slab, set in from the plinth, with its thickness to the right.
    translate(left = 4 * d) { drawPath(slab(8 * d, 0f, w - 12 * d, foot, 20 * d, d), c.side) }
    drawPath(slab(8 * d, 0f, w - 12 * d, foot, 20 * d, d), c.face)
    drawPath(slab(14 * d, 6 * d, w - 18 * d, foot - 8 * d, 20 * d, d), c.cut, style = Stroke(1.5f * d))
    // The plinth.
    val h = 14 * d
    drawRoundRect(c.side, Offset(0f, foot + 3 * d), Size(w, h), CornerRadius(3 * d))
    drawRoundRect(c.face, Offset(0f, foot), Size(w, h), CornerRadius(3 * d))
    drawLine(c.cut, Offset(3 * d, foot + h - d), Offset(w - 3 * d, foot + h - d), d)
    marigold(Offset(24 * d, size.height - 10 * d), d)
    lamp(Offset(w - 26 * d, size.height - 9 * d), d, c.glow)
}

/** A round top between two square shoulders. */
private fun slab(left: Float, top: Float, right: Float, bottom: Float, shoulder: Float, d: Float) = Path().apply {
    val notch = 12 * d
    moveTo(left, bottom)
    lineTo(left, top + shoulder + notch)
    quadraticTo(left + notch, top + shoulder + notch, left + notch, top + shoulder)
    cubicTo(left + notch * 2.5f, top - shoulder * .3f, right - notch * 2.5f, top - shoulder * .3f, right - notch, top + shoulder)
    quadraticTo(right - notch, top + shoulder + notch, right, top + shoulder + notch)
    lineTo(right, bottom)
    close()
}

private fun DrawScope.marigold(at: Offset, d: Float) {
    val leaf = Color(0xFF5B8A3C)
    drawLine(leaf, at, at + Offset(20 * d, 5 * d), 2 * d, StrokeCap.Round)
    rotate(-24f, at + Offset(13 * d, 3 * d)) { drawOval(leaf, at + Offset(11 * d, -2 * d), Size(10 * d, 4.5f * d)) }
    // Three rings of petals, lighter towards the middle.
    for ((ring, color) in listOf(Color(0xFFD9640F), Color(0xFFF28A1C), Color(0xFFFFB53A)).withIndex()) {
        val n = 10 - ring * 2
        val out = (6.5f - ring * 2.3f) * d
        for (i in 0 until n) {
            val a = 2 * PI * i / n + ring * .3
            drawCircle(color, (2.9f - ring * .3f) * d, at + Offset((cos(a) * out).toFloat(), (sin(a) * out).toFloat()))
        }
    }
    drawCircle(Color(0xFFFFCF6B), 1.8f * d, at)
}

/** A small clay lamp; [at] is the middle of its rim. */
private fun DrawScope.lamp(at: Offset, d: Float, glow: Float) {
    val fire = at + Offset(0f, -8 * d)
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFB347).copy(alpha = glow), Color.Transparent), fire, 24 * d), 24 * d, fire)
    fun flame(h: Float, half: Float) = Path().apply {
        moveTo(at.x, at.y - h)
        cubicTo(at.x + half * .4f, at.y - h * .65f, at.x + half * 1.3f, at.y - h * .1f, at.x, at.y)
        cubicTo(at.x - half * 1.3f, at.y - h * .1f, at.x - half * .4f, at.y - h * .65f, at.x, at.y - h)
        close()
    }
    drawPath(flame(17 * d, 5 * d), Color(0xFFF58A1F))
    drawPath(flame(10 * d, 3 * d), Color(0xFFFFE59A))
    val bowl = Path().apply {
        moveTo(at.x - 12 * d, at.y - 1.5f * d)
        cubicTo(at.x - 9 * d, at.y + 9 * d, at.x + 9 * d, at.y + 9 * d, at.x + 12 * d, at.y - 1.5f * d)
        close()
    }
    drawPath(bowl, Color(0xFFA5532B))
    drawOval(Color(0xFFC97545), at + Offset(-12 * d, -3.5f * d), Size(24 * d, 4.5f * d))
    drawOval(Color(0xFF6E3218), at + Offset(-8.5f * d, -2.5f * d), Size(17 * d, 2.6f * d))
    drawCircle(Color(0xFFFFE59A), 1.6f * d, at + Offset(0f, -2 * d))
}
