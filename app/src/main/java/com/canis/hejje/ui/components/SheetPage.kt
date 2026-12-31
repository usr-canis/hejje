package com.canis.hejje.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.ui.map.MapButton
import com.canis.hejje.ui.map.MapCentre
import com.canis.hejje.ui.map.MapEdge
import com.canis.hejje.ui.map.MapFrame
import com.canis.hejje.ui.map.MapSizeButton
import com.canis.hejje.ui.map.OverlayButton
import com.canis.hejje.ui.map.RecentreButton
import com.canis.hejje.ui.map.mapFrame
import com.canis.hejje.ui.theme.LocalPalette
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** What a page over a map is made of: see [SheetPage]. */
class SheetParts(
    val sheet: PullSheet, val list: LazyListState, val onBack: (() -> Unit)?, val centre: MapCentre, val map: @Composable BoxScope.(MapFrame) -> Unit,
    val middle: @Composable () -> Unit, val end: @Composable () -> Unit, val head: @Composable ColumnScope.() -> Unit, val content: LazyListScope.() -> Unit,
)

/** Puts the page beside its map instead, in a desktop window with room for both. Never set on a phone. */
val LocalPageBesideMap = staticCompositionLocalOf<(@Composable (SheetParts) -> Unit)?> { null }

/**
 * The three heights every page over a map rests at, a trip's as well as a route's or a segment's: up, with a strip of the
 * map behind the buttons; half way; and down, with only its head, [headPx] tall, to be seen. Returns the first, px.
 */
@Composable
fun PullSheet.heights(height: Float, headPx: Int): Float {
    val strip = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 72.dp
    val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return with(LocalDensity.current) {
        val low = height - (if (headPx > 0) headPx.toFloat() else 96.dp.toPx()) - navigation.toPx()
        remember(height, low, strip) { strip.toPx().coerceAtMost(low).also { measure(it, (height * 0.55f).coerceIn(it, low), low) } }
    }
}

/** How much of the map a sheet covers for what the map shows: all the way up it only slides over it, and the map stays as it was. */
@Composable
fun PullSheet.cover(height: Float): Dp = with(LocalDensity.current) { (height - at(if (rest == PullSheet.Stop.UP) PullSheet.Stop.MIDDLE else rest)).toDp() }

/** The page itself, [height] px of screen with its map: what of it was touched last is what stays in place when [PullSheet.showMap] brings the map to view. */
@Composable
fun Modifier.touchedOn(sheet: PullSheet, list: LazyListState, height: Float): Modifier {
    val below = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 96.dp
    val density = LocalDensity.current
    SideEffect { sheet.reveal = { at -> with(density) { sheet.uncover(at, keep = 190.dp.toPx(), least = height * 0.36f, most = height - below.toPx(), list::dispatchRawDelta) } } }
    return pointerInput(sheet) { awaitEachGesture { sheet.touched = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position.y } }
}

/** Whether there is room on the map for its buttons above the sheet's edge, when the sheet is [up] px from the top at most. */
@Composable
fun PullSheet.roomForButtons(up: Float): Boolean = with(LocalDensity.current) { 96.dp.toPx() }.let { room -> remember(this, up, room) { derivedStateOf { top > up + room } } }.value

/**
 * A page as a sheet over its map, as on the trip page: it rests up, in the middle, or down with only
 * [head] showing. The map keeps its size and slides half as far, so its middle stays in view.
 * [middle] and [end] sit in the top row, beside the back button.
 */
@Composable
fun SheetPage(
    sheet: PullSheet,
    list: LazyListState,
    /** Null: there is nothing to go back to, and no button for it. */
    onBack: (() -> Unit)?,
    centre: MapCentre,
    map: @Composable BoxScope.(MapFrame) -> Unit,
    middle: @Composable () -> Unit = {},
    end: @Composable () -> Unit = {},
    /** What pulling it up shows, for a screen reader. */
    more: Int = R.string.sheet_more_segment,
    /** Whether back leaves at once, also while the map fills the screen (else it brings the sheet back first). */
    backLeaves: Boolean = false,
    head: @Composable ColumnScope.() -> Unit,
    content: LazyListScope.() -> Unit,
) {
    LocalPageBesideMap.current?.let { it(SheetParts(sheet, list, onBack, centre, map, middle, end, head, content)); return }
    val density = LocalDensity.current
    val colors = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val full = sheet.rest == PullSheet.Stop.DOWN
    BackHandler(full && !backLeaves) { sheet.go(PullSheet.Stop.MIDDLE) }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().background(LocalPalette.current.mapBackground)) {
        val height = constraints.maxHeight.toFloat()
        val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        var headPx by rememberSaveable { mutableIntStateOf(0) }
        val up = sheet.heights(height, headPx)
        val frame = mapFrame(full = false, topButtons = true, cover = sheet.cover(height))
        // Read by a screen reader, the list scrolls without a finger: the sheet comes up with it.
        LaunchedEffect(list) {
            snapshotFlow { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0 }
                .collect { if (it && sheet.rest != PullSheet.Stop.UP) sheet.go(PullSheet.Stop.UP) }
        }
        Box(Modifier.fillMaxSize().offset { IntOffset(0, (-(height - sheet.top) / 2).roundToInt()) }) { map(frame) }
        if (sheet.roomForButtons(up)) Box(Modifier.fillMaxSize().offset { IntOffset(0, (sheet.top - height).roundToInt()) }) {
            RecentreButton(centre, Modifier.align(Alignment.BottomEnd).padding(end = ScreenPadding, bottom = MapEdge + MapButton + 8.dp))
            MapSizeButton(full, Modifier.align(Alignment.BottomEnd).padding(end = ScreenPadding, bottom = MapEdge)) {
                haptics.tick()
                scope.launch {
                    if (!full) list.scrollToItem(0)
                    sheet.go(if (full) PullSheet.Stop.MIDDLE else PullSheet.Stop.DOWN)
                }
            }
        }
        Surface(
            Modifier.fillMaxWidth().height(with(density) { (height - up).toDp() }).offset { IntOffset(0, sheet.top.roundToInt()) }.nestedScroll(sheet.scroll).touchedOn(sheet, list, height),
            shape = SheetShape, color = colors.background, shadowElevation = 4.dp,
        ) {
            LazyColumn(
                Modifier.fillMaxSize().onlyHeadWhenDown(sheet, headPx, colors.background), list,
                contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 32.dp + navigation),
            ) {
                item(key = "head") {
                    Column(Modifier.fillMaxWidth().onSizeChanged { headPx = it.height }) {
                        val pull = stringResource(if (sheet.rest == PullSheet.Stop.UP) R.string.sheet_less else more)
                        Box(
                            Modifier.align(Alignment.CenterHorizontally).size(96.dp, 28.dp)
                                .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClickLabel = pull) {
                                    sheet.step()
                                }.semantics { contentDescription = pull },
                            contentAlignment = Alignment.TopCenter,
                        ) { Box(Modifier.padding(top = 12.dp).size(44.dp, 5.dp).clip(CircleShape).background(colors.onSurfaceVariant.copy(alpha = .55f))) }
                        head()
                    }
                }
                content()
            }
        }
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = ScreenPadding, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) OverlayButton(HejjeIcons.Back, stringResource(R.string.action_back)) { if (full && !backLeaves) sheet.go(PullSheet.Stop.MIDDLE) else onBack() }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { middle() }
            // At least as wide as the back button, also when empty, so the middle stays in the middle.
            Box(Modifier.sizeIn(minWidth = MapButton, minHeight = MapButton)) { end() }
        }
    }
}
