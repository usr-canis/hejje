package com.canis.hejje.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.canis.hejje.AppContainer
import com.canis.hejje.R
import com.canis.hejje.data.TripRepository
import com.canis.hejje.data.Undo
import com.canis.hejje.domain.Formatter
import com.canis.hejje.ui.theme.FigureStyle
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.theme.LocalReduceMotion
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer not provided") }
val LocalUndo = staticCompositionLocalOf<UndoHost> { error("UndoHost not provided") }

/** Screen-edge padding used everywhere. */
val ScreenPadding = 20.dp
val CardShape = RoundedCornerShape(22.dp)

/** Shows a snackbar; with an [Undo] it offers to reverse the edit instead of asking beforehand. */
class UndoHost(
    val snackbar: SnackbarHostState,
    private val scope: CoroutineScope,
    private val trips: TripRepository,
    private val undoLabel: String,
) {
    /** Offers [action] for a moment after something was done; [passed] runs when it was not taken. */
    fun offer(message: String, label: String = undoLabel, passed: suspend () -> Unit = {}, action: suspend () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val taken = snackbar.showSnackbar(message, actionLabel = label, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed
            if (taken) action() else passed()
        }
    }

    fun show(message: String, undo: Undo? = null) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message, actionLabel = if (undo != null) undoLabel else null,
                duration = if (undo != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed && undo != null) trips.undo(undo)
        }
    }
}

class Haptics(private val view: View) {
    fun tick() {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun confirm() {
        view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
    }
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HejjeTopBar(title: String, onBack: (() -> Unit)? = null, titleStyle: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleLarge, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        // Without a back button the bar starts its title at 16 dp: moved onto the page's edge.
        title = { Text(title, Modifier.padding(start = if (onBack == null) ScreenPadding - 16.dp else 0.dp), style = titleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            if (onBack != null) IconButton(onClick = onBack) { Icon(HejjeIcons.Back, stringResource(R.string.action_back)) }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.background,
        ),
    )
}

@Composable
fun HejjeCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val color = MaterialTheme.colorScheme.surfaceContainerLow
    if (onClick != null) {
        Surface(onClick = onClick, modifier = modifier, shape = CardShape, color = color) {
            Column(Modifier.padding(padding), content = content)
        }
    } else {
        Surface(modifier = modifier, shape = CardShape, color = color) {
            Column(Modifier.padding(padding), content = content)
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, /** Right under the head of its page, which has its own room. */ first: Boolean = false) {
    Text(
        text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground,
        modifier = modifier.padding(top = if (first) 0.dp else 28.dp, bottom = 10.dp).semantics { heading() },
    )
}

/** A gentle pulse that says "recording". Static when the system asks for no animations. */
@Composable
fun PulsingDot(modifier: Modifier = Modifier, size: Dp = 10.dp) {
    val color = LocalPalette.current.accent
    val pulse = if (LocalReduceMotion.current) 0f else {
        val t = rememberInfiniteTransition(label = "pulse")
        t.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "pulse").value
    }
    val description = stringResource(R.string.recording_now)
    Canvas(modifier.size(size * 2.4f).clearAndSetSemantics { contentDescription = description }) {
        val r = size.toPx() / 2
        drawCircle(color.copy(alpha = 0.35f * (1 - pulse)), radius = r * (1f + 1.4f * pulse))
        drawCircle(color, radius = r)
    }
}

/** As wide as the page although its column stands [inset] from the edges: for rows that scroll sideways. */
fun Modifier.toEdges(inset: Dp): Modifier = layout { m, c ->
    val side = inset.roundToPx()
    val p = m.measure(c.copy(minWidth = 0, maxWidth = c.maxWidth + 2 * side))
    layout(c.maxWidth, p.height) { p.place(-side, 0) }
}

/** A smaller title inside a section, above a second graph or list of it. */
@Composable
fun PartTitle(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.padding(top = 20.dp, bottom = 10.dp).semantics { heading() },
    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground,
)

private val WITH_UNIT = Regex("^(.*\\d)( ?)([^\\d\\s]+)$")

/** "120 m" up close, else the usual distance. */
internal fun metres(m: Double, f: Formatter): String =
    if (!f.miles && m < 1_000) "${((m / 10).roundToInt() * 10).coerceAtLeast(10)} m" else f.distance(m)

/** Words that belong together, such as "50 km/h", for a line that may not break inside them. */
fun String.together(): String = replace(' ', '\u00A0').unitWhole()

/** Where there is no room for "50 km/h" on a line it breaks before its unit, never inside it. */
fun String.unitWhole(): String = replace("/", "/\u2060")

/** A figure's number large and its unit small beside it; what follows a slash ("2 h 48 / 12 h 4 min") is a step quieter and stays together
 * (Android breaks no line before a slash unless a zero-width space says it may), and "km/h" is never broken. */
private fun figure(value: String, muted: Color, size: TextUnit): AnnotatedString {
    // A size of its own, not a part of the text's: the desktop would take that part twice.
    val quiet = SpanStyle(fontSize = size * .66f, fontWeight = FontWeight.SemiBold)
    val cut = value.indexOf(" / ").takeIf { it > 0 && value.any { c -> c.isLetter() } } ?: value.length
    return buildAnnotatedString {
        val m = WITH_UNIT.matchEntire(value.take(cut))
        if (m == null) append(value.take(cut)) else { append(m.groupValues[1] + if (cut < value.length && m.groupValues[2].isNotEmpty()) "\u00A0" else m.groupValues[2]); withStyle(quiet) { append(m.groupValues[3].replace("/", "/\u2060")) } }
        if (cut < value.length) withStyle(quiet.copy(color = muted)) { append(" \u200B/\u00A0" + value.substring(cut + 3).replace(' ', '\u00A0')) }
    }
}

/** The colour of a [StatTile]: distance and time stand out in the figures of a trip. */
enum class Tone { PLAIN, DISTANCE, TIME }

/** Label above a value: the building block of every stats grid. */
@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, valueStyle: TextStyle = FigureStyle, tone: Tone = Tone.PLAIN) {
    val colors = MaterialTheme.colorScheme
    val ink = when (tone) { Tone.PLAIN -> colors.onSurface; Tone.DISTANCE -> colors.onPrimaryContainer; Tone.TIME -> colors.onSecondaryContainer }
    Column(
        modifier.fillMaxHeight().clip(TileShape).background(when (tone) { Tone.PLAIN -> colors.surfaceContainerLow; Tone.DISTANCE -> colors.primaryContainer; Tone.TIME -> colors.secondaryContainer }).padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        // A single word is never broken in two, however large the phone's text: it is written a little smaller.
        val size = MaterialTheme.typography.labelMedium.fontSize
        BasicText(
            label, style = MaterialTheme.typography.labelMedium.copy(color = if (tone == Tone.PLAIN) colors.onSurfaceVariant else ink),
            maxLines = if (' ' in label) 2 else 1, autoSize = TextAutoSize.StepBased(minFontSize = size * .6f, maxFontSize = size, stepSize = .5.sp),
        )
        Spacer(Modifier.height(2.dp))
        Text(figure(value, if (tone == Tone.PLAIN) colors.onSurfaceVariant else ink, valueStyle.fontSize), style = valueStyle, color = ink, maxLines = 2)
    }
}

/** Counts up from zero once, the first time it is shown. */
@Composable
fun countUp(target: Float): Float {
    if (LocalReduceMotion.current) return target
    var played by rememberSaveable { mutableStateOf(false) }
    val anim = remember { Animatable(if (played) target else 0f) }
    LaunchedEffect(target) {
        if (played) anim.snapTo(target) else {
            anim.animateTo(target, tween(650, easing = FastOutSlowInEasing))
            played = true
        }
    }
    return anim.value
}

/** Tiny route outline drawn from the stored thumbnail points; no map tiles involved. */
@Composable
fun RouteThumb(thumb: ByteArray, modifier: Modifier = Modifier, color: Color = LocalPalette.current.accent, back: Color = MaterialTheme.colorScheme.surfaceContainer) {
    val background = back
    Canvas(modifier) {
        drawRoundRect(background, cornerRadius = androidx.compose.ui.geometry.CornerRadius(14.dp.toPx()))
        val n = thumb.size / 2
        if (n == 0) return@Canvas
        val pad = size.minDimension * 0.2f
        val w = size.width - 2 * pad
        val h = size.height - 2 * pad
        fun at(i: Int) = Offset(pad + (thumb[i * 2].toInt() and 0xFF) / 255f * w, pad + (thumb[i * 2 + 1].toInt() and 0xFF) / 255f * h)
        if (n == 1) {
            drawCircle(color, 3.dp.toPx(), at(0))
            return@Canvas
        }
        val path = Path().apply {
            val first = at(0)
            moveTo(first.x, first.y)
            for (i in 1 until n) at(i).let { lineTo(it.x, it.y) }
        }
        drawPath(path, color, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(background, 3.2.dp.toPx(), at(0))
        drawCircle(color, 3.2.dp.toPx(), at(0), style = Stroke(1.6.dp.toPx()))
        drawCircle(color, 3.2.dp.toPx(), at(n - 1))
    }
}

/** One simple line illustration (a trail ending in a footprint) with one helpful sentence. */
@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val line = MaterialTheme.colorScheme.outline
    val accent = LocalPalette.current.accent
    Column(
        modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(width = 168.dp, height = 104.dp).clearAndSetSemantics { }) {
            val w = size.width
            val h = size.height
            val trail = Path().apply {
                moveTo(w * 0.08f, h * 0.84f)
                cubicTo(w * 0.34f, h * 0.9f, w * 0.3f, h * 0.38f, w * 0.52f, h * 0.44f)
                cubicTo(w * 0.7f, h * 0.5f, w * 0.62f, h * 0.2f, w * 0.78f, h * 0.24f)
            }
            drawPath(
                trail, line,
                style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 9.dp.toPx()))),
            )
            drawCircle(line, 5.dp.toPx(), Offset(w * 0.08f, h * 0.84f), style = Stroke(2.dp.toPx()))
            // Footprint at the end of the trail.
            val c = Offset(w * 0.86f, h * 0.2f)
            rotate(24f, c) {
                drawOval(accent, topLeft = Offset(c.x - 7.dp.toPx(), c.y - 6.dp.toPx()), size = androidx.compose.ui.geometry.Size(14.dp.toPx(), 22.dp.toPx()))
                val toes = listOf(-7f to 3.1f, -2.2f to 2.7f, 2.4f to 2.4f, 6.4f to 2.1f)
                toes.forEachIndexed { i, (dx, r) ->
                    drawCircle(accent, r.dp.toPx(), Offset(c.x + dx.dp.toPx(), c.y - (10.5f - i * 0.9f).dp.toPx()))
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(16.dp))
            action()
        }
    }
}

/** A tile among others: hardly round, for the group's own corners are. */
val TileShape = RoundedCornerShape(6.dp)

/**
 * Tiles side by side, as one group with the rows above and below it: the [first] row has round corners
 * on top, the [last] one at the bottom.
 */
@Composable
fun StatRow(modifier: Modifier = Modifier, first: Boolean = true, last: Boolean = true, /** Above the first row where it does not follow a title, which has its own. */ gap: Dp = 0.dp, content: @Composable RowScope.() -> Unit) {
    val top = if (first) 22.dp else 6.dp
    val bottom = if (last) 22.dp else 6.dp
    Row(
        modifier.fillMaxWidth().padding(top = if (first) gap else 3.dp).height(IntrinsicSize.Min).clip(RoundedCornerShape(top, top, bottom, bottom)),
        horizontalArrangement = Arrangement.spacedBy(3.dp), content = content,
    )
}

/** Labels with their figures, two in a row, as one group. */
@Composable
fun StatGrid(tiles: List<Pair<String, String>>, modifier: Modifier = Modifier, gap: Dp = 0.dp) = Column(modifier) {
    val rows = tiles.chunked(2)
    rows.forEachIndexed { i, row ->
        StatRow(first = i == 0, last = i == rows.lastIndex, gap = gap) { row.forEach { (label, value) -> StatTile(label, value, Modifier.weight(1f)) } }
    }
}

/** Whether the rows below stand in a [RowGroup], which gives them their edges. */
val LocalRowGroup = staticCompositionLocalOf { false }

/** Rows that belong together: tiles close to each other, rounded as one. */
@Composable
fun RowGroup(modifier: Modifier = Modifier, inset: Dp = ScreenPadding, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalRowGroup provides true) {
        Column(modifier.padding(horizontal = inset).fillMaxWidth().clip(CardShape), verticalArrangement = Arrangement.spacedBy(3.dp)) { content() }
    }

/** The ground of one row: a tile of a [RowGroup], or one on its own, [inset] from the page's edge. */
@Composable
fun Modifier.rowTile(inset: Dp = ScreenPadding, back: Color = MaterialTheme.colorScheme.surfaceContainerLow): Modifier {
    val grouped = LocalRowGroup.current
    return (if (grouped) this else padding(horizontal = inset, vertical = 4.dp)).fillMaxWidth()
        .clip(if (grouped) TileShape else CardShape).background(back)
}

/** A row that opens something: a mark, its name with a line below, and what stands at its end. */
@Composable
fun LinkRow(title: String, summary: String? = null, icon: ImageVector? = null, end: String? = null, chevron: Boolean = true, inset: Dp = ScreenPadding, blob: Blob = Blob.SQUARE, onClick: () -> Unit) = ListRow(
    title, summary, icon?.let { { ShapeMark(it, blob = blob) } }, inset, onClick = onClick, end = {
        if (end != null) Text(end, style = MaterialTheme.typography.labelMedium, color = LocalPalette.current.accentText)
        if (chevron) Chevron()
    },
)
