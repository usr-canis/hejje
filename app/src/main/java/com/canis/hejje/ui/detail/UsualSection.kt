package com.canis.hejje.ui.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.data.SimilarDrives
import com.canis.hejje.domain.DriveTime
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Insights
import com.canis.hejje.domain.Usual
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.InfoTitle
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/** A day as in the page's own date line. */
internal fun Formatter.dayOf(at: Long): String = ZoneId.systemDefault().let { dayLabel(Insights.dayOf(at, it), LocalDate.now(it)) }

private fun Long.wholeMinutes() = (this / 60_000.0).roundToLong() * 60_000

/** How the drive went against the similar ones before it. The more there are, the more it says. */
@Composable
internal fun UsualSection(state: UsualState, f: Formatter, onSimilar: () -> Unit, onSaved: (Long) -> Unit) {
    val u = state.drive
    Column {
        InfoTitle(
            stringResource(when (u?.n) { 1 -> R.string.usual_title_last; 2 -> R.string.usual_title_two; else -> R.string.usual_title }),
            stringResource(R.string.usual_note),
        )
        if (u != null) {
            when {
                u.n == 1 -> LastTime(u, f)
                u.n == 2 -> Figures(u.me, u.others.map { f.dayOf(it.start) to it }, f)
                else -> UsualFigures(u, f)
            }
            LinkRow(stringResource(R.string.usual_all), stringResource(R.string.usual_all_note), Modifier.padding(top = 8.dp), onSimilar)
        }
        if (state.segments.isNotEmpty()) {
            SmallTitle(stringResource(R.string.usual_segments), top = if (u != null) 16 else 0)
            for (s in state.segments) LinkRow(s.segment.name, segmentText(s, f)) { onSaved(s.segment.id) }
        }
    }
}

@Composable
private fun LastTime(u: Usual, f: Formatter) {
    val last = u.others.single()
    Headline(
        when {
            u.aboutSame -> stringResource(R.string.usual_same_last)
            u.diffMs > 0 -> stringResource(R.string.usual_longer_last, f.duration(u.diffMs))
            else -> stringResource(R.string.usual_shorter_last, f.duration(-u.diffMs))
        },
        stringResource(R.string.usual_last_was, f.dayOf(last.start)),
    )
    Figures(u.me, listOf(f.dayOf(last.start) to last), f)
}

@Composable
private fun UsualFigures(u: Usual, f: Formatter) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodyMedium
    val usual = f.duration(u.usualMs)
    val drives = if (u.sameHour) pluralStringResource(R.plurals.usual_drives_around, u.n, u.n, f.time(u.me.start)) else pluralStringResource(R.plurals.usual_drives, u.n, u.n)
    Headline(
        when {
            u.aboutSame -> stringResource(R.string.usual_same)
            u.diffMs > 0 -> stringResource(R.string.usual_longer, f.duration(u.diffMs))
            else -> stringResource(R.string.usual_shorter, f.duration(-u.diffMs))
        },
        stringResource(
            R.string.usual_joined,
            when {
                u.aboutSame -> stringResource(R.string.usual_is, usual)
                u.diffMs > 0 -> stringResource(R.string.usual_more, u.percent, usual)
                else -> stringResource(R.string.usual_less, u.percent, usual)
            },
            drives,
        ),
    )
    if (u.unusual) Text(stringResource(R.string.usual_unusual), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
    u.normal?.let { normal ->
        RangeBar(u, normal)
        Text(
            stringResource(
                R.string.usual_joined, stringResource(R.string.usual_normal, f.duration(normal.first), f.duration(normal.last)),
                stringResource(R.string.usual_faster_than, u.fasterThan, u.n),
            ),
            Modifier.padding(top = 8.dp), style = small, color = muted,
        )
    }
    Figures(u.me, listOf(stringResource(R.string.usual_usual) to DriveTime(0, 0, u.usualMs, u.usualStandingMs, u.usualSpeed)), f)
    // Whole minutes that add up, against the average: only averages of the parts add up to the whole.
    val standing = u.standingDiffMs.wholeMinutes()
    val total = (u.standingDiffMs + u.movingDiffMs).wholeMinutes()
    if (total != 0L) {
        SmallTitle(stringResource(R.string.usual_split, f.duration(abs(total))))
        Text(stringResource(R.string.usual_split_note, f.duration(u.averageMs)), style = small, color = muted)
        val most = max(abs(standing), abs(total - standing))
        Spacer(Modifier.height(8.dp))
        for ((label, ms) in listOf(stringResource(R.string.usual_standing) to standing, stringResource(R.string.usual_moving) to total - standing)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(0.34f), style = small, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.weight(0.4f)) {
                    Box(Modifier.fillMaxWidth((abs(ms).toFloat() / most).coerceAtLeast(0.02f)).height(8.dp).clip(CircleShape).background(muted.copy(alpha = 0.55f)))
                }
                Text(
                    (if (ms > 0) "+" else if (ms < 0) "\u2212" else "") + f.duration(abs(ms)).let { if (ms == 0L) "0 ${f.labels.minutes}" else it },
                    Modifier.weight(0.26f), style = MaterialTheme.typography.titleSmall, textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1,
                )
            }
        }
    }
    u.trend?.let { (now, before) ->
        SmallTitle(stringResource(R.string.usual_lately))
        Text(stringResource(R.string.usual_trend, f.duration(now), f.duration(before)), style = small, color = muted)
    }
}

@Composable
internal fun Headline(text: String, note: String) {
    Text(text, style = MaterialTheme.typography.titleLarge)
    Text(note, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SmallTitle(text: String, top: Int = 24) =
    Text(text, Modifier.padding(top = top.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall)

/** This drive beside one or two others: total time, standing still, average speed. */
@Composable
private fun Figures(me: DriveTime, others: List<Pair<String, DriveTime>>, f: Formatter) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    @Composable fun line(label: String, cells: List<String>, head: Boolean = false) =
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1.1f), style = MaterialTheme.typography.bodyMedium, color = muted)
            cells.forEachIndexed { i, c ->
                Text(
                    c, Modifier.weight(1f).padding(start = 8.dp), maxLines = 2,
                    style = if (head) MaterialTheme.typography.labelMedium else if (i == 0) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                    color = if (head) muted else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    Column(Modifier.padding(top = 16.dp)) {
        val all = listOf(me) + others.map { it.second }
        line("", listOf(stringResource(R.string.usual_this)) + others.map { it.first }, head = true)
        line(stringResource(R.string.usual_total), all.map { f.duration(it.totalMs) })
        line(stringResource(R.string.usual_standing), all.map { f.duration(it.standingMs) })
        line(stringResource(R.string.usual_speed), all.map { f.speed(it.speed) })
    }
}

/** The normal range as a band, the usual as a line in it, and this drive as a dot. */
@Composable
private fun RangeBar(u: Usual, normal: LongRange) {
    val scheme = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().padding(top = 16.dp).height(20.dp).clearAndSetSemantics {}) {
        val low = min(normal.first, u.me.totalMs)
        val high = max(normal.last, u.me.totalMs)
        val room = max((high - low) * 0.35f, 30_000f)
        fun x(ms: Long) = size.width * ((ms - low) + room) / ((high - low) + 2 * room)
        val y = size.height / 2
        val h = 8.dp.toPx()
        val round = CornerRadius(h / 2)
        drawRoundRect(scheme.outlineVariant, Offset(0f, y - h / 2), Size(size.width, h), round)
        drawRoundRect(scheme.onSurfaceVariant.copy(alpha = 0.55f), Offset(x(normal.first), y - h / 2), Size(max(x(normal.last) - x(normal.first), h), h), round)
        drawLine(scheme.onSurface, Offset(x(u.usualMs), y - 8.dp.toPx()), Offset(x(u.usualMs), y + 8.dp.toPx()), 2.dp.toPx())
        drawCircle(scheme.background, 9.dp.toPx(), Offset(x(u.me.totalMs), y))
        drawCircle(scheme.onSurface, 7.dp.toPx(), Offset(x(u.me.totalMs), y))
    }
}

/** A line that opens another page; its arrow ends on the page's edge. */
@Composable
internal fun LinkRow(title: String, note: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Icon(HejjeIcons.ChevronRight, null, Modifier.offset(x = 7.dp).size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The time through a saved segment, and against the times before it. */
@Composable
private fun segmentText(s: SimilarDrives.OnTheWay, f: Formatter): String {
    val u = s.usual
    val diff = f.exact(abs(u.diffMs))
    return stringResource(
        R.string.usual_joined, f.exact(u.me.totalMs),
        when {
            u.n == 1 -> stringResource(R.string.usual_segment_last, f.exact(u.others[0].totalMs))
            u.n == 2 -> stringResource(R.string.usual_segment_two, f.exact(u.others[0].totalMs), f.exact(u.others[1].totalMs))
            u.aboutSame -> stringResource(R.string.usual_same)
            u.diffMs > 0 -> stringResource(R.string.usual_longer, diff)
            else -> stringResource(R.string.usual_shorter, diff)
        } + if (u.unusual) ". " + stringResource(R.string.usual_unusual) else "",
    )
}
