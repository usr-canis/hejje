package com.canis.hejje.desktop

import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import com.canis.hejje.AppContainer
import com.canis.hejje.R
import com.canis.hejje.data.toPlace
import com.canis.hejje.domain.AnalyseView
import com.canis.hejje.domain.Measure
import com.canis.hejje.domain.Only
import com.canis.hejje.domain.PeriodKind
import com.canis.hejje.domain.Pick
import com.canis.hejje.domain.Split
import com.canis.hejje.domain.TimePick
import com.canis.hejje.domain.Way
import com.canis.hejje.ui.LocalFocusRest
import com.canis.hejje.ui.LocalPlaces
import com.canis.hejje.ui.analyse.AnalyseViewModel
import com.canis.hejje.ui.analyse.AnswerScreen
import com.canis.hejje.ui.analyse.AskScreen
import com.canis.hejje.ui.analyse.Look
import com.canis.hejje.ui.analyse.PinnedScreen
import com.canis.hejje.ui.analyse.ResultMapScreen
import com.canis.hejje.ui.analyse.SpotScreen
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalGarage
import com.canis.hejje.ui.components.LocalPageBesideMap
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.UndoHost
import com.canis.hejje.ui.detail.SightingScreen
import com.canis.hejje.ui.insights.InsightsScreen
import com.canis.hejje.ui.insights.RoadsScreen
import com.canis.hejje.ui.routes.RouteScreen
import com.canis.hejje.ui.routes.RoutesScreen
import com.canis.hejje.ui.settings.ZonesScreen
import com.canis.hejje.ui.stretch.SectionScreen
import com.canis.hejje.ui.stretch.StretchScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre

/** The tabs of the Android app; the others open from Settings, as there. */
enum class Page { TRIPS, ROUTES, INSIGHTS, ASK, SETTINGS, DISPLAY, PLACES, BACKUP, ABOUT;
    val tab get() = if (ordinal < SETTINGS.ordinal) this else SETTINGS
}

val LocalKeys = staticCompositionLocalOf { Keys() }

/** Ctrl+1 to 5 the tabs, Ctrl+F search, Ctrl+R sync, Page Up and Down the trip before and after, Ctrl with plus and minus the map, Escape back. */
class Keys {
    var page: (Page) -> Unit = {}
    var search: () -> Unit = {}
    var sync: () -> Unit = {}
    var step: (Int) -> Boolean = { false }
    var zoom: (Double) -> Unit = {}
    /** What Escape does; the last one goes first. */
    val back = ArrayList<() -> Unit>()

    fun on(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown) return false
        if (e.isCtrlPressed) when (e.key) {
            Key.One -> page(Page.TRIPS); Key.Two -> page(Page.ROUTES); Key.Three -> page(Page.INSIGHTS); Key.Four -> page(Page.ASK); Key.Five, Key.Comma -> page(Page.SETTINGS)
            Key.F -> search(); Key.R -> sync()
            Key.Plus, Key.Equals, Key.NumPadAdd -> zoom(1.0); Key.Minus, Key.NumPadSubtract -> zoom(-1.0)
            else -> return false
        } else return when (e.key) { Key.PageDown -> step(1); Key.PageUp -> step(-1); else -> false }
        return true
    }

    /** Escape, when no dialog or menu wanted it. */
    fun after(e: KeyEvent): Boolean = e.type == KeyEventType.KeyDown && e.key == Key.Escape && back.lastOrNull()?.let { it(); true } == true
}

/** Reads off the main thread, again whenever [keys] change. Null: not read yet. */
@Composable
fun <T> loaded(vararg keys: Any?, read: () -> T): State<T?> = produceState<T?>(null, *keys) { value = withContext(Dispatchers.IO) { runCatching(read).getOrNull() } }

/** The list of trips, and of the settings. */
private val PANE = 380.dp
/** From here the window is laid out for a desktop; below, as on the phone. */
private val WIDE = 880.dp
/** A chat and a page of settings are read, and lines of text should not be longer. */
private val READ = 760.dp

/** What opens over a page, or beside it. */
sealed interface Over {
    data class Trip(val id: String) : Over
    data class Roads(val kind: PeriodKind, val back: Int, val who: String) : Over
    /** The route a trip is on; [mine]: looked at from that very trip. */
    data class Route(val trip: Long, val mine: Boolean = false) : Over
    data class Sighting(val trip: Long, val id: Long) : Over
    /** Picking a segment: on one drive ([part]), a kept one, or one that was found, with the name to suggest. */
    data class Stretch(val trip: Long? = null, val part: Boolean = false, val saved: Long? = null, val points: List<Double>? = null, val name: String? = null) : Over
    data class Section(val trip: Long, val from: Long, val to: Long) : Over
    data object Pinned : Over
    data object Spot : Over
    data object Map : Over
    data class Answer(val look: String) : Over
}

/** How Ask Engine begins: with the time and vehicle chosen in Insights. */
private fun start(kind: PeriodKind, back: Int, who: String) = AnalyseView(
    show = listOf(Measure.TRIPS, Measure.DISTANCE, Measure.MOVING).map { Pick(it, Way.TOTAL) }, time = TimePick.of(kind, back),
    split = if (kind == PeriodKind.WEEK || kind == PeriodKind.MONTH) Split.DAY else Split.MONTH, only = Only(who = who),
)

/**
 * Hejje on a desktop: the phone's own pages, figures, graphs and maps, laid out for a large window. Trips are a list
 * beside the open one, Insights fills the width, Ask Engine has its answers' pages next to the chat. In a narrow
 * window it is the phone's app: one page at a time, the tabs at the bottom.
 */
@Composable
fun App(desk: Desk, work: CoroutineScope, keys: Keys, first: Page = Page.TRIPS, firstTrip: String? = null, firstOver: List<Over> = emptyList()) {
    val state by desk.state.collectAsState()
    val prefs by desk.prefs.collectAsState()
    val container = remember { AppContainer(desk, work) }
    val zones by remember { container.db.zones().observe() }.collectAsState(emptyList())
    val settings by container.settings.data.collectAsState()
    val scope = rememberCoroutineScope()
    val undoLabel = stringResource(R.string.action_undo)
    val undo = remember { UndoHost(SnackbarHostState(), scope, container.trips, undoLabel) }
    var page by remember { mutableStateOf(first) }
    var trip by remember { mutableStateOf(firstTrip) }
    // What is open over each tab; every tab keeps its own.
    val over = remember { Page.entries.associateWith { p -> mutableStateListOf<Over>().apply { if (p == first.tab) addAll(firstOver) } } }
    val open = over.getValue(page.tab)
    val memory = remember { TripsMemory() }
    val full = remember { FullMap() }
    val rest = remember { FocusRequester() }
    var searches by remember { mutableIntStateOf(0) }
    val places = remember(zones) { zones.map { it.toPlace() } }
    // The chat ends when its page is left, as on the phone.
    var ask by remember { mutableStateOf<AnalyseViewModel?>(null) }
    fun go(to: Page) { if (to != Page.ASK) { ask = null; over.getValue(Page.ASK).clear() }; full.on = false; page = to }
    if (page == Page.ASK && ask == null) ask = remember { AnalyseViewModel(container, SavedStateHandle(), start(PeriodKind.ALL, 0, Only.MINE)) }
    keys.page = ::go
    keys.search = { go(Page.TRIPS); over.getValue(Page.TRIPS).clear(); searches++ }
    keys.sync = { work.launch { desk.sync() } }
    val density = LocalDensity.current.density
    remember(density) { Resources.displayMetrics.density = density }
    remember(prefs.tiles) { MapLibre.online = prefs.tiles }
    LaunchedEffect(prefs.repo) { while (prefs.repo.isNotEmpty()) { desk.sync(); delay(EVERY) } }
    CompositionLocalProvider(
        LocalContainer provides container, LocalUndo provides undo, LocalKeys provides keys, LocalPlaces provides places, LocalGarage provides settings.vehicles,
        LocalFullMap provides full, LocalFocusRest provides rest,
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            BoxWithConstraints {
                Box(Modifier.focusRequester(rest).focusable())
                val wide = maxWidth >= WIDE
                val kept = rememberSaveableStateHolder()
                fun show(o: Over) { open += o }
                fun back() { full.on = false; open.removeLastOrNull() }
                val toTrip: (Long) -> Unit = { n -> desk.library.idOf(n)?.let { show(Over.Trip(it)) } }
                val pane: @Composable () -> Unit = {
                    BackHandler(page.tab != page && !wide) { page = page.tab }
                    // Each page is where it was left.
                    kept.SaveableStateProvider(page) {
                        val up = if (wide) null else ({ page = Page.SETTINGS })
                        when (page) {
                            Page.TRIPS -> TripsList(memory, desk, state, keys, searches, trip.takeIf { wide }, onSync = { go(Page.BACKUP) }) { trip = it; open.clear(); full.on = false }
                            Page.ROUTES -> RoutesScreen({ show(Over.Route(it)) }, { show(Over.Stretch()) }, { show(Over.Stretch(saved = it)) }) { at, name -> show(Over.Stretch(points = at.toList(), name = name)) }
                            Page.INSIGHTS -> InsightsScreen(
                                onTrip = toTrip,
                                onRoads = { k, b, w -> show(Over.Roads(k, b, w)) }, onAnalyse = { k, b, w -> ask = AnalyseViewModel(container, SavedStateHandle(), start(k, b, w)); page = Page.ASK },
                                beside = if (wide) ({ BesideEachOther(it) }) else null,
                            )
                            Page.ASK -> ask?.let { vm ->
                                AskScreen(vm, onBack = if (wide) null else ({ go(Page.INSIGHTS) }), toTrip = toTrip, toSpot = { show(Over.Spot) }, toPinned = { if (open.lastOrNull() != Over.Pinned) show(Over.Pinned) }, toMap = { show(Over.Map) }, toAll = { show(Over.Answer(it)) })
                            }
                            Page.SETTINGS -> SettingsPage(desk, state) { page = it }
                            Page.DISPLAY -> DisplayPage(desk, prefs, up)
                            Page.ABOUT -> AboutPage(up)
                            Page.PLACES -> ZonesScreen(up)
                            Page.BACKUP -> BackupPage(desk, state, prefs, work, up)
                        }
                    }
                }
                val opened: @Composable (Over, (() -> Unit)?) -> Unit = { o, up ->
                    val leave = up ?: {}
                    when (o) {
                        is Over.Trip -> TripView(desk, state, o.id, up, ::show) { if (page == Page.TRIPS && open.isEmpty()) trip = it else show(Over.Trip(it)) }
                        is Over.Roads -> RoadsScreen(o.kind, o.back, o.who, onBack = leave, onTrip = toTrip)
                        is Over.Route -> RouteScreen(o.trip, o.mine, onBack = leave, onTrip = toTrip)
                        is Over.Sighting -> SightingScreen(o.trip, o.id, onBack = leave)
                        is Over.Stretch -> StretchScreen(o.trip, leave, { t, a, b -> show(Over.Section(t, a, b)) }, o.part, o.saved, o.points?.toDoubleArray(), o.name)
                        is Over.Section -> SectionScreen(o.trip, o.from, o.to, onBack = leave, onTrip = toTrip)
                        Over.Pinned -> ask?.let { PinnedScreen(it, leave) }
                        Over.Spot -> ask?.let { SpotScreen(it, leave) }
                        Over.Map -> ask?.let { ResultMapScreen(it, leave, toTrip) }
                        is Over.Answer -> ask?.let { vm -> AnswerScreen(vm, Look.entries.firstOrNull { it.name == o.look }, leave, toTrip) { show(Over.Map) } }
                    }
                }
                // Beside the list there is always a trip: the newest, until another is chosen.
                LaunchedEffect(wide, trip == null, state.version) {
                    if (wide && trip == null) trip = withContext(Dispatchers.IO) { desk.library.trips(Filter(twins = false), 1).firstOrNull()?.id }
                }
                val top = open.lastOrNull()
                val line = MaterialTheme.colorScheme.outlineVariant
                // Every page on its own: going back finds the one before as it was left.
                val shown: @Composable (Over, (() -> Unit)?) -> Unit = { o, up -> key(open.size, o) { kept.SaveableStateProvider("${page.tab} ${open.size} $o") { if (up != null) BackHandler(!full.on, up); opened(o, up) } } }
                if (wide) CompositionLocalProvider(LocalPageBesideMap provides { p -> BesideMap(p, if (top == null || top is Over.Trip) GRAPHS else emptyList()) }) {
                    Row {
                        if (!full.on) Rail(page, ::go)
                        when (page.tab) {
                            Page.TRIPS -> {
                                if (!full.on) { Box(Modifier.width(PANE).fillMaxHeight()) { pane() }; VerticalDivider(color = line) }
                                Box(Modifier.weight(1f).fillMaxHeight()) {
                                    val o = top ?: trip?.let { Over.Trip(it) }
                                    if (o != null) shown(o, if (top != null) ::back else null)
                                    else if (state.busy != null) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                                }
                            }
                            Page.ASK -> {
                                if (!full.on) Box(Modifier.weight(1f).fillMaxHeight(), Alignment.TopCenter) { Box(Modifier.widthIn(max = READ)) { pane() } }
                                if (top != null) { if (!full.on) VerticalDivider(color = line); Box(Modifier.weight(1.2f).fillMaxHeight()) { shown(top, ::back) } }
                            }
                            Page.SETTINGS -> {
                                Box(Modifier.width(PANE).fillMaxHeight()) { kept.SaveableStateProvider("settings") { SettingsPage(desk, state, if (page == Page.SETTINGS) Page.DISPLAY else page) { page = it } } }
                                VerticalDivider(color = line)
                                Box(Modifier.weight(1f).fillMaxHeight(), Alignment.TopCenter) {
                                    Box(Modifier.widthIn(max = READ)) { if (page == Page.SETTINGS) DisplayPage(desk, prefs, null) else pane() }
                                }
                            }
                            Page.ROUTES -> Box(Modifier.weight(1f).fillMaxHeight(), Alignment.TopCenter) { if (top != null) shown(top, ::back) else Box(Modifier.widthIn(max = READ)) { pane() } }
                            else -> Box(Modifier.weight(1f).fillMaxHeight()) { if (top != null) shown(top, ::back) else pane() }
                        }
                    }
                } else {
                    Column { Box(Modifier.weight(1f)) { pane() }; if (page != Page.ASK) Bar(page, ::go) }
                    // Over the page, which stays as it was left.
                    val o = top ?: trip?.takeIf { page == Page.TRIPS }?.let { Over.Trip(it) }
                    if (o != null) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { shown(o) { if (top != null) back() else trip = null } }
                }
                SnackbarHost(undo.snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = if (wide) 8.dp else 88.dp))
            }
        }
    }
}

private const val EVERY = 15 * 60_000L

private val TABS = listOf(
    Triple(Page.TRIPS, HejjeIcons.Trips, R.string.tab_trips), Triple(Page.ROUTES, HejjeIcons.Path, R.string.routes_title), Triple(Page.INSIGHTS, HejjeIcons.Insights, R.string.tab_insights), Triple(Page.ASK, HejjeIcons.Ask, R.string.tab_ask), Triple(Page.SETTINGS, HejjeIcons.Settings, R.string.tab_settings),
)

/** The phone's tabs, at its bottom. */
@Composable
private fun Bar(page: Page, go: (Page) -> Unit) = Box {
    val c = MaterialTheme.colorScheme
    NavigationBar(containerColor = c.background, tonalElevation = 0.dp) {
        for ((target, icon, label) in TABS) NavigationBarItem(
            selected = page.tab == target, onClick = { go(target) }, icon = { Icon(icon, null) }, label = { Text(stringResource(label)) },
            colors = NavigationBarItemDefaults.colors(c.onPrimaryContainer, c.onSurface, c.primaryContainer, c.onSurfaceVariant, c.onSurfaceVariant),
        )
    }
    HorizontalDivider(color = c.outlineVariant)
}

/** The same tabs at the side of a wide window. */
@Composable
private fun Rail(page: Page, go: (Page) -> Unit) = Row {
    val c = MaterialTheme.colorScheme
    NavigationRail(containerColor = c.background) {
        Spacer(Modifier.height(56.dp))
        for ((target, icon, label) in TABS) NavigationRailItem(
            selected = page.tab == target, onClick = { go(target) }, icon = { Icon(icon, null) }, label = { Text(stringResource(label)) },
            colors = NavigationRailItemDefaults.colors(c.onPrimaryContainer, c.onSurface, c.primaryContainer, c.onSurfaceVariant, c.onSurfaceVariant),
        )
    }
    VerticalDivider(color = c.outlineVariant)
}
