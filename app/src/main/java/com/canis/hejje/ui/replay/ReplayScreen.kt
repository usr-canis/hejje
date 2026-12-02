package com.canis.hejje.ui.replay

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.replay.ReplayData
import com.canis.hejje.replay.ReplayJobs
import com.canis.hejje.replay.ReplayJobs.Phase
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.theme.LocalPalette
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Chooses what to replay, then makes the video in the background while the app is open. */
@Composable
fun ReplayScreen(tripId: Long, onBack: () -> Unit) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val jobs = container.replays
    val job by jobs.job.collectAsStateWithLifecycle()
    var trip by remember { mutableStateOf<ReplayData.Trip?>(null) }
    var loading by remember { mutableStateOf(true) }
    var choosing by remember { mutableStateOf(false) }
    LaunchedEffect(tripId) { trip = runCatching { ReplayData.load(context, container, tripId) }.getOrNull(); loading = false }
    val mine = job?.takeIf { it.tripId == tripId }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        HejjeTopBar(stringResource(R.string.replay_title), onBack)
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = ScreenPadding).padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val other = job
            val loaded = trip
            when {
                mine != null && mine.running -> Making(mine, onLeave = onBack, onCancel = { jobs.cancel(); onBack() })
                mine != null && !choosing && mine.phase == Phase.DONE -> Ready(mine, jobs, onAgain = { choosing = true })
                mine != null && !choosing -> Problem(mine.phase, onRetry = { choosing = true })
                other != null && other.running -> Busy(other, onBack)
                loading -> Unit
                loaded == null -> Problem(Phase.EMPTY, onRetry = {})
                else -> Choose(loaded) { from, to -> jobs.clear(); choosing = false; jobs.start(loaded, from, to) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
/** Pick the whole trip or a part of it: two markers on the route, or one of the suggested parts. */
@Composable
private fun ColumnScope.Choose(trip: ReplayData.Trip, onMake: (Double, Double) -> Unit) {
    val f = rememberFormatter(LocalContainer.current.settings.current.miles)
    val minGap = (trip.lengthM * .03).coerceIn(500.0, 2_000.0).coerceAtMost(trip.lengthM)
    var from by remember { mutableDoubleStateOf(0.0) }
    var to by remember { mutableDoubleStateOf(trip.lengthM) }
    val whole = from <= 1 && to >= trip.lengthM - 1
    val count = trip.highlights.count { it.d in from..to }
    Spacer(Modifier.height(8.dp))
    Card(trip.day) {
        RouteChooser(trip, from, to, Modifier.size(260.dp)) { a, b ->
            from = a.coerceIn(0.0, trip.lengthM - minGap); to = b.coerceIn(from + minGap, trip.lengthM)
        }
        Spacer(Modifier.height(14.dp))
        Text(
            if (whole) f.distance(trip.tripDistanceM) else f.distance(to - from),
            style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"), color = Color.White,
        )
        Text(pluralStringResource(R.plurals.replay_highlights, count, count), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .6f))
    }
    Spacer(Modifier.height(14.dp))
    Text(stringResource(R.string.replay_choose_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    Spacer(Modifier.height(10.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        for (s in trip.suggestions) {
            val selected = kotlin.math.abs(s.from - from) < 1 && kotlin.math.abs(s.to - to) < 1
            FilterChip(selected = selected, onClick = { from = s.from; to = s.to }, label = { Text(s.label) })
        }
    }
    Spacer(Modifier.weight(1f))
    Text(stringResource(R.string.replay_length_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    Spacer(Modifier.height(12.dp))
    Button(onClick = { onMake(from, to) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.replay_make)) }
}

/** The route with the chosen part lit, its highlights, and two markers to drag. */
@Composable
private fun RouteChooser(trip: ReplayData.Trip, from: Double, to: Double, modifier: Modifier, onChange: (Double, Double) -> Unit) {
    val accent = LocalPalette.current.accent
    val pts = trip.outline
    val ds = trip.outlineD
    val n = pts.size / 2
    val latest by rememberUpdatedState(Pair(from, to))
    val change by rememberUpdatedState(onChange)
    var dragging by remember { mutableIntStateOf(-1) }
    Canvas(
        modifier.pointerInput(trip.id) {
            val pad = 22.dp.toPx()
            fun at(i: Int, size: Float) = Offset(pad + pts[2 * i] * size, pad + pts[2 * i + 1] * size)
            fun nearest(p: Offset, size: Float) = (0 until n).minBy { (at(it, size) - p).getDistanceSquared() }
            fun indexOf(d: Double) = (0 until n).minBy { kotlin.math.abs(ds[it] - d) }
            detectDragGestures(
                onDragStart = { p ->
                    val s = this.size.width.coerceAtMost(this.size.height) - 2 * pad
                    val (a, b) = latest
                    dragging = if ((at(indexOf(a), s) - p).getDistance() <= (at(indexOf(b), s) - p).getDistance()) 0 else 1
                },
                onDragEnd = { dragging = -1 }, onDragCancel = { dragging = -1 },
            ) { change, _ ->
                val s = this.size.width.coerceAtMost(this.size.height) - 2 * pad
                val d = ds[nearest(change.position, s)].toDouble()
                val (a, b) = latest
                if (dragging == 0) change(d, b) else change(a, d)
            }
        },
    ) {
        if (n < 2) return@Canvas
        val pad = 22.dp.toPx()
        val s = size.minDimension - 2 * pad
        fun at(i: Int) = Offset(pad + pts[2 * i] * s, pad + pts[2 * i + 1] * s)
        fun path(a: Int, b: Int) = Path().apply { moveTo(at(a).x, at(a).y); for (i in a + 1..b) lineTo(at(i).x, at(i).y) }
        val stroke = { w: Float -> Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round) }
        val i0 = (0 until n).minBy { kotlin.math.abs(ds[it] - from) }
        val i1 = (0 until n).minBy { kotlin.math.abs(ds[it] - to) }
        drawPath(path(0, n - 1), Color.White.copy(alpha = .16f), style = stroke(5.dp.toPx()))
        if (i1 > i0) {
            drawPath(path(i0, i1), accent.copy(alpha = .28f), style = stroke(16.dp.toPx()))
            drawPath(path(i0, i1), accent, style = stroke(5.dp.toPx()))
        }
        for (h in trip.highlights) {
            val i = (0 until n).minBy { kotlin.math.abs(ds[it] - h.d) }
            drawCircle(Color.White, radius = 4.dp.toPx(), center = at(i))
        }
        for ((k, i) in listOf(i0, i1).withIndex()) {
            val r = if (dragging == k) 13.dp.toPx() else 10.dp.toPx()
            drawCircle(Color.White, radius = r, center = at(i))
            drawCircle(accent, radius = r - 3.dp.toPx(), center = at(i))
        }
    }
}

@Composable
private fun ColumnScope.Making(job: ReplayJobs.Job, onLeave: () -> Unit, onCancel: () -> Unit) {
    // Progress glides: the page reports a few times a second and the numbers ease between reports.
    val target = if (job.phase == Phase.PREPARING) .01f else job.progress
    val shown by animateFloatAsState(target, tween(900, easing = LinearEasing), label = "progress")
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    Spacer(Modifier.height(8.dp))
    Card(job.title) {
        RouteDrawing(job.outline, shown, Modifier.size(230.dp), dark = true)
        Spacer(Modifier.height(18.dp))
        Text(
            "${(shown * 100).roundToInt()}%",
            style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Light, fontFeatureSettings = "tnum"), color = Color.White,
            modifier = Modifier.semantics { contentDescription = "${(shown * 100).roundToInt()}%" },
        )
        Text(
            stringResource(
                when {
                    job.paused -> R.string.replay_stage_paused
                    job.phase == Phase.PREPARING -> R.string.replay_stage_preparing
                    job.phase == Phase.MAP -> R.string.replay_stage_map
                    job.phase == Phase.VIDEO -> R.string.replay_stage_video
                    else -> R.string.replay_stage_saving
                },
            ),
            style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = .86f),
        )
        Spacer(Modifier.height(2.dp))
        Text(timeLeft(job, now), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .55f))
        Spacer(Modifier.height(20.dp))
        LinearProgressIndicator(
            progress = { shown }, modifier = Modifier.fillMaxWidth(.78f).height(5.dp), color = LocalPalette.current.accent,
            trackColor = Color.White.copy(alpha = .12f), strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
        )
    }
    Spacer(Modifier.weight(1f))
    Text(stringResource(R.string.replay_background_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    Spacer(Modifier.height(14.dp))
    Button(onClick = onLeave, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.replay_keep_using)) }
    TextButton(onClick = onCancel) { Text(stringResource(R.string.replay_cancel)) }
}

/**
 * The small floating window (picture-in-picture) shown while a video is being made and the person
 * has switched to another app: the route drawing itself, the percentage and what is happening.
 */
@Composable
fun ReplayPip(jobs: ReplayJobs) {
    val job by jobs.job.collectAsStateWithLifecycle()
    val j = job
    val target = when {
        j == null -> 0f
        j.phase == Phase.PREPARING -> .01f
        j.running -> j.progress
        else -> 1f
    }
    val shown by animateFloatAsState(target, tween(900, easing = LinearEasing), label = "pip")
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1B2030), Color(0xFF0D0F14)))).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        RouteDrawing(j?.outline, shown, Modifier.weight(1f, fill = false).aspectRatio(1f), dark = true)
        // Done: a drawn check in the same line box as the percentage, so nothing below it moves.
        val done = j?.phase == Phase.DONE
        Box(contentAlignment = Alignment.Center) {
            Text(
                if (done) "100%" else "${(shown * 100).roundToInt()}%",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Light, fontFeatureSettings = "tnum"),
                color = if (done) Color.Transparent else Color.White,
            )
            if (done) Icon(HejjeIcons.Check, null, Modifier.size(28.dp), tint = Color.White)
        }
        Text(
            stringResource(
                when (j?.phase) {
                    Phase.DONE -> R.string.replay_saved
                    Phase.FAILED, Phase.UNSUPPORTED, Phase.EMPTY, null -> R.string.replay_failed_short
                    Phase.PREPARING -> R.string.replay_stage_preparing
                    Phase.MAP -> R.string.replay_stage_map
                    Phase.VIDEO -> R.string.replay_stage_video
                    Phase.SAVING -> R.string.replay_stage_saving
                },
            ),
            style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = .7f), textAlign = TextAlign.Center, maxLines = 2,
        )
    }
}

/** The dark card the progress and the finished replay sit on, in the video's own colours. */
@Composable
private fun Card(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF1B2030), Color(0xFF0D0F14))))
            .padding(vertical = 26.dp, horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (title.isNotEmpty()) {
            Text(title.uppercase(), style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 2.sp), color = Color.White.copy(alpha = .6f), maxLines = 1)
            Spacer(Modifier.height(6.dp))
        }
        content()
    }
}

@Composable
private fun timeLeft(job: ReplayJobs.Job, now: Long): String {
    // Filming is most of the work; estimate from its pace once it has run a little.
    val filmed = ((job.progress - .2f) / .8f).coerceIn(0f, 1f)
    if (job.phase != Phase.VIDEO || job.videoStartedAt == 0L || filmed < .06f) return stringResource(R.string.replay_left_soon)
    val leftSec = ((now - job.videoStartedAt) / 1000f) / filmed * (1 - filmed)
    return if (leftSec < 60) stringResource(R.string.replay_left_less) else stringResource(R.string.replay_left_min, (leftSec / 60f).roundToInt().coerceAtLeast(1))
}

@Composable
private fun ColumnScope.Ready(job: ReplayJobs.Job, jobs: ReplayJobs, onAgain: () -> Unit) {
    val context = LocalContext.current
    Spacer(Modifier.height(8.dp))
    Card(job.title) {
        RouteDrawing(job.outline, 1f, Modifier.size(230.dp), dark = true)
        Spacer(Modifier.height(18.dp))
        Text(stringResource(R.string.replay_ready), style = MaterialTheme.typography.headlineSmall, color = Color.White)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(if (job.saved != null) R.string.replay_saved else R.string.replay_done), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .6f))
    }
    Spacer(Modifier.weight(1f))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = { watch(context, job.saved ?: cacheUri(context, jobs)) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.replay_watch)) }
        OutlinedButton(onClick = { share(context, job.saved ?: cacheUri(context, jobs)) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.replay_share)) }
    }
    TextButton(onClick = onAgain) { Text(stringResource(R.string.replay_again)) }
}

@Composable
private fun ColumnScope.Busy(other: ReplayJobs.Job, onLeave: () -> Unit) {
    Spacer(Modifier.weight(1f))
    RouteDrawing(other.outline, other.progress, Modifier.size(200.dp), dark = false)
    Spacer(Modifier.height(24.dp))
    Text(stringResource(R.string.replay_other), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    Spacer(Modifier.weight(1f))
    Button(onClick = onLeave, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.replay_keep_using)) }
}

@Composable
private fun ColumnScope.Problem(phase: Phase, onRetry: () -> Unit) {
    Spacer(Modifier.weight(1f))
    Text(
        stringResource(
            when (phase) {
                Phase.EMPTY -> R.string.replay_empty
                Phase.UNSUPPORTED -> R.string.replay_unsupported
                else -> R.string.replay_failed
            },
        ),
        style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(16.dp))
    if (phase != Phase.EMPTY && phase != Phase.UNSUPPORTED) Button(onClick = onRetry) { Text(stringResource(R.string.replay_retry)) }
    Spacer(Modifier.weight(1f))
}

/** The trip's shape, drawn in step with the progress, with a soft glowing head. */
@Composable
private fun RouteDrawing(outline: FloatArray?, fraction: Float, modifier: Modifier, dark: Boolean) {
    val accent = LocalPalette.current.accent
    val faint = if (dark) Color.White.copy(alpha = .14f) else MaterialTheme.colorScheme.onSurface.copy(alpha = .12f)
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(.6f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
    Canvas(modifier) {
        val pts = outline ?: return@Canvas
        if (pts.size < 4) return@Canvas
        val pad = 18.dp.toPx()
        val s = size.minDimension - 2 * pad
        val full = Path().apply {
            moveTo(pad + pts[0] * s, pad + pts[1] * s)
            for (i in 1 until pts.size / 2) lineTo(pad + pts[2 * i] * s, pad + pts[2 * i + 1] * s)
        }
        val stroke = { w: Float -> Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round) }
        drawPath(full, faint, style = stroke(5.dp.toPx()))
        val measure = PathMeasure().apply { setPath(full, false) }
        val done = Path()
        val upTo = measure.length * fraction.coerceIn(0f, 1f)
        if (upTo > 0f) measure.getSegment(0f, upTo, done, true)
        drawPath(done, accent.copy(alpha = if (dark) .28f else .22f), style = stroke(16.dp.toPx()))
        drawPath(done, accent, style = stroke(5.dp.toPx()))
        val head: Offset = measure.getPosition(upTo.coerceAtLeast(.01f))
        drawCircle(accent.copy(alpha = .25f * pulse), radius = 18.dp.toPx() * pulse, center = head)
        drawCircle(accent, radius = 7.dp.toPx(), center = head)
        drawCircle(Color.White, radius = 3.dp.toPx(), center = head)
    }
}

private fun cacheUri(context: Context, jobs: ReplayJobs): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", jobs.file)

private fun watch(context: Context, uri: Uri) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
}

private fun share(context: Context, uri: Uri) {
    val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = android.content.ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(send, context.getString(R.string.replay_share)))
}

