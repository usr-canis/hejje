package com.canis.hejje.ui

import androidx.activity.BackEventCompat
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.canis.hejje.AppContainer
import com.canis.hejje.R
import com.canis.hejje.data.toPlace
import com.canis.hejje.domain.NamedPlace
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalGarage
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.UndoHost
import com.canis.hejje.ui.detail.TripDetailScreen
import com.canis.hejje.ui.insights.InsightsScreen
import com.canis.hejje.ui.onboarding.OnboardingScreen
import com.canis.hejje.ui.settings.AboutScreen
import com.canis.hejje.ui.settings.HealthScreen
import com.canis.hejje.ui.settings.ParkedScreen
import com.canis.hejje.ui.settings.SettingsScreen
import com.canis.hejje.ui.settings.ZonesScreen
import com.canis.hejje.ui.stretch.SectionScreen
import com.canis.hejje.ui.stretch.StretchScreen
import com.canis.hejje.ui.theme.HejjeTheme
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.theme.LocalReduceMotion
import com.canis.hejje.ui.theme.Wordmark
import com.canis.hejje.ui.trips.TripsScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map


/** Creates a ViewModel with access to the app's dependencies. */
@Composable
inline fun <reified VM : ViewModel> hejjeViewModel(key: String? = null, crossinline create: (AppContainer) -> VM): VM {
    val container = LocalContainer.current
    return viewModel(key = key, factory = viewModelFactory { initializer { create(container) } })
}

/** Ask Engine's own state, kept with its page ([home]) for the pages opened from it. */
@Composable
private fun analyseViewModel(home: NavBackStackEntry): com.canis.hejje.ui.analyse.AnalyseViewModel {
    val container = LocalContainer.current
    return viewModel(home, factory = viewModelFactory {
        initializer {
            val kind = com.canis.hejje.domain.PeriodKind.valueOf(home.arguments?.getString("kind") ?: "ALL")
            val start = com.canis.hejje.domain.AnalyseView(
                show = listOf(com.canis.hejje.domain.Measure.TRIPS, com.canis.hejje.domain.Measure.DISTANCE, com.canis.hejje.domain.Measure.MOVING).map { com.canis.hejje.domain.Pick(it, com.canis.hejje.domain.Way.TOTAL) },
                time = com.canis.hejje.domain.TimePick.of(kind, home.arguments?.getInt("back") ?: 0),
                // A week shows its days, a year or everything its months.
                split = when (kind) {
                    com.canis.hejje.domain.PeriodKind.WEEK, com.canis.hejje.domain.PeriodKind.MONTH -> com.canis.hejje.domain.Split.DAY
                    else -> com.canis.hejje.domain.Split.MONTH
                },
                only = com.canis.hejje.domain.Only(who = home.arguments?.getString("who") ?: com.canis.hejje.domain.Only.MINE),
            )
            com.canis.hejje.ui.analyse.AnalyseViewModel(container, createSavedStateHandle(), start)
        }
    })
}

/**
 * Opening a screen: Material shared-axis motion (slides in a short way from the right while
 * fading). Switching bottom tabs: a plain fade-through, with no sideways movement.
 */
private object NavMotion {
    private const val DURATION = 300
    private val easing = CubicBezierEasing(0.2f, 0f, 0f, 1f) // Material "emphasized"
    private fun <T> slide() = tween<T>(DURATION, easing = easing)
    private fun shift(full: Int) = full / 10

    val forwardEnter: EnterTransition = slideInHorizontally(slide()) { shift(it) } + fadeIn(tween(210, delayMillis = 90))
    val forwardExit: ExitTransition = slideOutHorizontally(slide()) { -shift(it) } + fadeOut(tween(90))
    val tabEnter: EnterTransition = fadeIn(tween(210, delayMillis = 90))
    val tabExit: ExitTransition = fadeOut(tween(90))
}

/**
 * Going back looks like Android's own back animation between apps' screens, with the values
 * Android itself uses: as the finger moves, the screen shrinks to 90% with rounded corners, over
 * the previous screen waiting 96 dp to the left under a dim scrim; on release the screen slides
 * away and fades while the previous one comes forward (Material "emphasized", 450 ms). The back
 * button and the app's back arrow play the same animation.
 */
private class BackMotion(private val shiftPx: Int, private val reduceMotion: Boolean) {
    /** True while the current navigation is a step back (not a tab switch). Read while drawing. */
    var active = false

    private val emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** The screen being closed. A swipe from the left edge shrinks it towards the right, as Android does. */
    private fun closing(origin: TransformOrigin): ExitTransition =
        if (reduceMotion) fadeOut(tween(150))
        else scaleOut(keyframes { durationMillis = TOTAL_MS; SCALE at SHRINK_MS }, targetScale = SCALE, transformOrigin = origin) +
            slideOutHorizontally(keyframes { durationMillis = TOTAL_MS; IntOffset.Zero at SHRINK_MS using emphasized }) { shiftPx } +
            fadeOut(keyframes { durationMillis = TOTAL_MS; 1f at SHRINK_MS; 0f at SHRINK_MS + COMMIT_MS / 5 })

    private val exitCentred = closing(TransformOrigin.Center)
    private val exitFromLeft = closing(TransformOrigin(1f, 0.5f))

    fun exit(swipeEdge: Int? = null): ExitTransition = if (swipeEdge == BackEventCompat.EDGE_LEFT) exitFromLeft else exitCentred

    /** The screen coming back: waits 96 dp to the left, shrinking with the other one, then comes forward. */
    val enter: EnterTransition =
        if (reduceMotion) fadeIn(tween(150))
        else slideInHorizontally(
            keyframes { durationMillis = TOTAL_MS; IntOffset(-shiftPx, 0) at SHRINK_MS using emphasized },
        ) { -shiftPx } + scaleIn(keyframes { durationMillis = TOTAL_MS; SCALE at SHRINK_MS using emphasized }, initialScale = 0.999f)

    companion object {
        /** The part the finger drives (the shrink), then Android's 450 ms finish. */
        const val SHRINK_MS = 180
        const val COMMIT_MS = 450
        const val TOTAL_MS = SHRINK_MS + COMMIT_MS
        const val SHRINK_SHARE = SHRINK_MS.toFloat() / TOTAL_MS
        const val SCALE = 0.9f
        val SHIFT = 96.dp
        val CORNER = 32.dp
        const val SCRIM_LIGHT = 0.2f
        const val SCRIM_DARK = 0.8f
    }
}

private val LocalBackMotion = staticCompositionLocalOf<BackMotion?> { null }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch(): Boolean =
    initialState.destination.route in Routes.TOP && targetState.destination.route in Routes.TOP

/** Places the user named, for trip titles anywhere in the app. */
val LocalPlaces = staticCompositionLocalOf<List<NamedPlace>> { emptyList() }

object Routes {
    const val TRIPS = "trips"
    const val ROUTES = "routes"
    const val INSIGHTS = "insights"
    const val SETTINGS = "settings"
    const val BACKUP = "settings-backup"
    const val PARKED = "parked"
    const val SEARCH = "search"
    const val HEALTH = "health"
    const val DB_HEALTH = "db-health"
    const val ZONES = "zones"
    const val GITHUB = "github"
    const val GARAGE = "garage"
    const val LIVE = "live"
    const val LIVE_MAP = "live-map"
    fun vehicle(id: Long) = "vehicle/$id"
    const val ABOUT = "about"
    const val OBD = "obd"
    fun obdCheck(address: String) = "obd?check=$address"
    /** Adds an adapter, then [vehicleId] uses it. */
    fun obdAdd(vehicleId: Long) = "obd?for=$vehicleId"
    fun trip(id: Long) = "trip/$id"
    fun stretch(fromTrip: Long? = null) = if (fromTrip != null) "stretch?trip=$fromTrip" else "stretch"
    fun section(tripId: Long, from: Long, to: Long) = "section/$tripId/$from/$to"
    fun part(tripId: Long) = "part/$tripId"
    fun segment(id: Long) = "segment/$id"
    fun found(points: DoubleArray, name: String) = "found?pts=${points.joinToString(",")}&name=${android.net.Uri.encode(name)}"
    fun sighting(tripId: Long, id: Long) = "sighting/$tripId?id=$id"
    /** The route a trip is on; [mine]: looked at from that very trip. */
    fun route(tripId: Long, mine: Boolean = false) = "route/$tripId?mine=$mine"
    fun roads(kind: String, back: Int, who: String) = "roads/$kind/$back/$who"
    /** Opens with the time and vehicle chosen in Insights. */
    fun analyse(kind: String, back: Int, who: String) = "analyse?kind=$kind&back=$back&who=$who"
    const val ANALYSE = "analyse?kind={kind}&back={back}&who={who}"
    const val ANALYSE_SPOT = "analyse-spot"
    const val ANALYSE_SAVED = "analyse-saved"
    const val ANALYSE_ANSWER = "analyse-answer?look={look}"
    const val ANALYSE_MAP = "analyse-map"
    val TOP = setOf(TRIPS, ROUTES, INSIGHTS, ANALYSE)
}

/**
 * @param openTripId a trip to open straight away (from the summary notification)
 */
@Composable
fun HejjeRoot(container: AppContainer, openTripId: Long?, onTripOpened: () -> Unit) {
    val settings by container.settings.data.collectAsStateWithLifecycle()
    HejjeTheme(settings.theme) {
        CompositionLocalProvider(LocalContainer provides container) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box {
                    if (settings.onboardingDone) MainScaffold(container, openTripId, onTripOpened) else OnboardingScreen()
                    BrandSplash()
                }
            }
        }
    }
}

/** The wordmark with the icon, shown for a moment as the system splash hands over, then faded out. */
@Composable
private fun BrandSplash() {
    var shown by rememberSaveable { mutableStateOf(false) }
    var visible by remember { mutableStateOf(!shown) }
    val reduce = LocalReduceMotion.current
    LaunchedEffect(Unit) {
        if (!shown) {
            delay(if (reduce) 250 else 650)
            visible = false
            shown = true
        }
    }
    AnimatedVisibility(visible, enter = fadeIn(tween(0)), exit = fadeOut(tween(260))) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
            // Same drawable and size as the system splash, so the icon does not move.
            Image(painterResource(R.drawable.ic_splash), null, Modifier.size(288.dp))
            Wordmark(
                MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onBackground), LocalPalette.current.accent,
                Modifier.offset(y = 84.dp),
            )
        }
    }
}

/**
 * Every screen's base. During a back step it also draws Android's back look: rounded corners on
 * the screen being closed, and the dim scrim over the screen coming back.
 */
@Composable
private fun AnimatedContentScope.ScreenBackground(content: @Composable () -> Unit) {
    val back = LocalBackMotion.current
    val progress by transition.animateFloat(
        transitionSpec = { tween(BackMotion.TOTAL_MS, easing = LinearEasing) }, label = "back",
    ) { if (it == EnterExitState.Visible) 0f else 1f }
    val scrim = if (LocalPalette.current.isDark) BackMotion.SCRIM_DARK else BackMotion.SCRIM_LIGHT
    val corner = with(LocalDensity.current) { BackMotion.CORNER.toPx() }
    val t = transition
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                val closing = back?.active == true && t.targetState == EnterExitState.PostExit
                val r = if (closing) corner * (progress / BackMotion.SHRINK_SHARE).coerceIn(0f, 1f) else 0f
                clip = r > 0f
                shape = RoundedCornerShape(r)
            }
            .drawWithContent {
                drawContent()
                val entering = back?.active == true && t.targetState == EnterExitState.Visible && t.currentState == EnterExitState.PreEnter
                if (entering) {
                    val done = 1f - progress
                    val alpha = if (done <= BackMotion.SHRINK_SHARE) scrim else scrim * (1f - (done - BackMotion.SHRINK_SHARE) / (1f - BackMotion.SHRINK_SHARE))
                    // Like Android's scrim, it also covers the space around this (slightly shrunk) screen.
                    if (alpha > 0f) {
                        drawRect(
                            Color.Black.copy(alpha = alpha.coerceIn(0f, 1f)),
                            topLeft = Offset(-size.width, -size.height), size = Size(size.width * 3, size.height * 3),
                        )
                    }
                }
            }
            .background(MaterialTheme.colorScheme.background),
    ) { content() }
}

/**
 * A drive being recorded brings its live map up: when it starts, and when the app is opened during it.
 * Only from the tabs or a trip, never out of something being set up or edited; gone back to the trips,
 * it stays closed until the app is opened anew. [elsewhere]: the app was opened to show something else.
 */
@Composable
private fun OpenLiveMap(container: AppContainer, nav: NavHostController, elsewhere: Boolean) {
    val owner = LocalLifecycleOwner.current
    val activity = LocalActivity.current
    var seen by rememberSaveable { mutableLongStateOf(0L) }
    var away by rememberSaveable { mutableStateOf(true) }
    var other by remember { mutableStateOf(elsewhere) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP && activity?.isChangingConfigurations != true) away = true }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(owner) {
        nav.currentBackStackEntryFlow.first()
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            container.controller.live.map { it?.startedAt ?: 0L }.distinctUntilChanged().collect { drive ->
                val route = nav.currentDestination?.route
                if (drive != 0L && (away || drive != seen) && !other && (route in Routes.TOP || route == "trip/{id}")) {
                    nav.navigate(Routes.LIVE) { popUpTo(Routes.TRIPS); launchSingleTop = true }
                }
                seen = drive; away = false; other = false
            }
        }
    }
}

/**
 * A place for the focus outside every page. A page that goes while it holds the focus hands it, on older phones, to the
 * first field of the next page, and the keyboard opens by itself: such a page gives the focus here before it goes.
 */
val LocalFocusRest = staticCompositionLocalOf<FocusRequester?> { null }

@Composable
private fun MainScaffold(container: AppContainer, openTripId: Long?, onTripOpened: () -> Unit) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val undoLabel = stringResource(R.string.action_undo)
    val undoHost = remember(undoLabel) { UndoHost(snackbar, scope, container.trips, undoLabel) }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    // Only "recording or not" matters here; the live distance would otherwise recompose the whole app every second.
    val recordingFlow = remember { container.controller.live.map { it != null }.distinctUntilChanged() }
    val recording by recordingFlow.collectAsStateWithLifecycle(initialValue = false)

    LaunchedEffect(openTripId) {
        if (openTripId == com.canis.hejje.MainActivity.OPEN_PARKED) {
            nav.navigate(Routes.PARKED) { launchSingleTop = true }
            onTripOpened()
        } else if (openTripId != null) {
            nav.navigate(Routes.trip(openTripId)) { launchSingleTop = true }
            onTripOpened()
        }
    }

    OpenLiveMap(container, nav, openTripId != null)

    val placesFlow = remember { container.db.zones().observe().map { list -> list.map { it.toPlace() } } }
    val places by placesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val garage by remember { container.settings.data.map { it.vehicles }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = container.settings.current.vehicles)
    val focusRest = remember { FocusRequester() }
    val density = LocalDensity.current
    // Ask Engine begins with the time and vehicle chosen in Insights.
    var chosen by rememberSaveable { mutableStateOf(Routes.analyse("ALL", 0, com.canis.hejje.domain.Only.MINE)) }
    // While something is typed the keyboard has the bottom of the screen.
    val typing = WindowInsets.ime.getBottom(density) > 0
    val reduceMotion = LocalReduceMotion.current
    val back = remember(density, reduceMotion) { BackMotion(with(density) { BackMotion.SHIFT.roundToPx() }, reduceMotion) }
    CompositionLocalProvider(LocalUndo provides undoHost, LocalPlaces provides places, LocalBackMotion provides back, LocalGarage provides garage, LocalFocusRest provides focusRest) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            // Without the bottom bar the snackbar would sit under the gesture area.
            snackbarHost = { SnackbarHost(snackbar, if (route == null || route in Routes.TOP) Modifier else Modifier.navigationBarsPadding()) },
            bottomBar = {
                AnimatedVisibility((route == null || route in Routes.TOP) && !typing, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    BottomBar(nav, route, recording) { chosen }
                }
            },
        ) { padding ->
            val below = padding.calculateBottomPadding()
            // A page above the bar keeps its height while the bar comes and goes: a list would lose its place otherwise.
            var bar by remember { mutableStateOf(0.dp) }
            if (route in Routes.TOP && !typing && below > bar) SideEffect { bar = below }
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.focusRequester(focusRest).focusTarget())
                NavHost(
                    nav, startDestination = Routes.TRIPS,
                    enterTransition = { back.active = false; if (isTabSwitch()) NavMotion.tabEnter else NavMotion.forwardEnter },
                    exitTransition = { back.active = false; if (isTabSwitch()) NavMotion.tabExit else NavMotion.forwardExit },
                    popEnterTransition = { back.active = !isTabSwitch(); if (isTabSwitch()) NavMotion.tabEnter else back.enter },
                    popExitTransition = { back.active = !isTabSwitch(); if (isTabSwitch()) NavMotion.tabExit else back.exit() },
                    // The back swipe (predictive back) follows the finger with the same animation.
                    predictivePopEnterTransition = { back.active = !isTabSwitch(); if (isTabSwitch()) NavMotion.tabEnter else back.enter },
                    predictivePopExitTransition = { edge -> back.active = !isTabSwitch(); if (isTabSwitch()) NavMotion.tabExit else back.exit(edge) },
                ) {
                    fun page(path: String, arguments: List<androidx.navigation.NamedNavArgument> = emptyList(), content: @Composable androidx.compose.animation.AnimatedContentScope.(NavBackStackEntry) -> Unit) = composable(path, arguments) { at ->
                        val under = if (path !in Routes.TOP || (typing && route == path)) below else maxOf(bar, below)
                        Box(Modifier.fillMaxSize().padding(bottom = under).consumeWindowInsets(PaddingValues(bottom = under))) { this@composable.content(at) }
                    }
                    page(Routes.TRIPS) {
                        ScreenBackground { TripsScreen(onTrip = { nav.navigate(Routes.trip(it)) }, onParked = { nav.navigate(Routes.PARKED) }, onSearch = { nav.navigate(Routes.SEARCH) }, onSettings = { nav.navigate(Routes.SETTINGS) }, onSetUp = { nav.navigate(Routes.GARAGE) }, onBackup = { nav.navigate(Routes.BACKUP) }, onLive = { nav.navigate(Routes.LIVE) { launchSingleTop = true } }) }
                    }
                    page(Routes.ROUTES) {
                        ScreenBackground { com.canis.hejje.ui.routes.RoutesScreen(onRoute = { nav.navigate(Routes.route(it)) }, onNewSegment = { nav.navigate(Routes.stretch()) }, onSegment = { nav.navigate(Routes.segment(it)) }, onFound = { pts, name -> nav.navigate(Routes.found(pts, name)) }) }
                    }
                    page(Routes.INSIGHTS) {
                        ScreenBackground { InsightsScreen(onChoice = { k, b, w -> chosen = Routes.analyse(k.name, b, w) }, onTrip = { nav.navigate(Routes.trip(it)) }, onRoads = { kind, back, who -> nav.navigate(Routes.roads(kind.name, back, who)) }, onLogbook = { kind, back, who -> nav.navigate("logbook/${kind.name}/$back/$who") }) }
                    }
                    page(Routes.BACKUP) { ScreenBackground { SettingsScreen(onBack = { nav.popBackStack() }, open = com.canis.hejje.ui.settings.BACKUP_GROUP, onOpen = { nav.navigate(it) }) } }
                    page(Routes.SETTINGS) { ScreenBackground { SettingsScreen(onBack = { nav.popBackStack() }, onOpen = { nav.navigate(it) }) } }
                    page("trip/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { back ->
                        val id = back.arguments?.getLong("id") ?: -1L
                        ScreenBackground {
                            TripDetailScreen(
                                id, onBack = { nav.popBackStack() },
                                onSegment = { nav.navigate(Routes.part(id)) },
                                onSimilar = { nav.navigate(Routes.route(id, true)) }, onSaved = { nav.navigate(Routes.segment(it)) },
                                onSighting = { nav.navigate(Routes.sighting(id, it)) },
                            )
                        }
                    }
                    page(
                        "sighting/{trip}?id={id}",
                        arguments = listOf(navArgument("trip") { type = NavType.LongType }, navArgument("id") { type = NavType.LongType; defaultValue = 0L }),
                    ) { back ->
                        ScreenBackground {
                            com.canis.hejje.ui.detail.SightingScreen(back.arguments?.getLong("trip") ?: -1L, back.arguments?.getLong("id") ?: 0L, onBack = { nav.popBackStack() })
                        }
                    }
                    page("logbook/{kind}/{back}/{who}", arguments = listOf(navArgument("back") { type = NavType.IntType })) { at ->
                        ScreenBackground {
                            com.canis.hejje.ui.insights.LogbookScreen(
                                com.canis.hejje.domain.PeriodKind.valueOf(at.arguments?.getString("kind") ?: "MONTH"), at.arguments?.getInt("back") ?: 0,
                                at.arguments?.getString("who") ?: com.canis.hejje.ui.insights.WHO_MINE, onBack = { nav.popBackStack() }, onTrip = { nav.navigate(Routes.trip(it)) },
                            )
                        }
                    }
                    page("roads/{kind}/{back}/{who}", arguments = listOf(navArgument("back") { type = NavType.IntType })) { at ->
                        ScreenBackground {
                            com.canis.hejje.ui.insights.RoadsScreen(
                                com.canis.hejje.domain.PeriodKind.valueOf(at.arguments?.getString("kind") ?: "ALL"), at.arguments?.getInt("back") ?: 0,
                                at.arguments?.getString("who") ?: com.canis.hejje.ui.insights.WHO_MINE, onBack = { nav.popBackStack() }, onTrip = { nav.navigate(Routes.trip(it)) },
                            )
                        }
                    }
                    page(
                        Routes.ANALYSE,
                        arguments = listOf(
                            navArgument("kind") { type = NavType.StringType; defaultValue = "ALL" }, navArgument("back") { type = NavType.IntType; defaultValue = 0 },
                            navArgument("who") { type = NavType.StringType; defaultValue = com.canis.hejje.domain.Only.MINE },
                        ),
                    ) { at ->
                        ScreenBackground {
                            com.canis.hejje.ui.analyse.AskScreen(
                                analyseViewModel(at), onBack = null, toTrip = { nav.navigate(Routes.trip(it)) }, toSpot = { nav.navigate(Routes.ANALYSE_SPOT) },
                                toPinned = { nav.navigate(Routes.ANALYSE_SAVED) }, toMap = { nav.navigate(Routes.ANALYSE_MAP) },
                                toAll = { nav.navigate("analyse-answer?look=$it") },
                            )
                        }
                    }
                    // The pages of Ask Engine share its chat.
                    page(Routes.ANALYSE_SPOT) { at ->
                        val home = remember(at) { nav.getBackStackEntry(Routes.ANALYSE) }
                        ScreenBackground { com.canis.hejje.ui.analyse.SpotScreen(analyseViewModel(home), onBack = { nav.popBackStack() }) }
                    }
                    page(Routes.ANALYSE_SAVED) { at ->
                        val home = remember(at) { nav.getBackStackEntry(Routes.ANALYSE) }
                        ScreenBackground { com.canis.hejje.ui.analyse.PinnedScreen(analyseViewModel(home), onBack = { nav.popBackStack() }) }
                    }
                    page(Routes.ANALYSE_ANSWER, arguments = listOf(navArgument("look") { type = NavType.StringType; defaultValue = "" })) { at ->
                        val home = remember(at) { nav.getBackStackEntry(Routes.ANALYSE) }
                        val look = com.canis.hejje.ui.analyse.Look.entries.firstOrNull { it.name == at.arguments?.getString("look") }
                        ScreenBackground {
                            com.canis.hejje.ui.analyse.AnswerScreen(analyseViewModel(home), look, onBack = { nav.popBackStack() }, onTrip = { nav.navigate(Routes.trip(it)) }, onMap = { nav.navigate(Routes.ANALYSE_MAP) })
                        }
                    }
                    page(Routes.ANALYSE_MAP) { at ->
                        val home = remember(at) { nav.getBackStackEntry(Routes.ANALYSE) }
                        ScreenBackground { com.canis.hejje.ui.analyse.ResultMapScreen(analyseViewModel(home), onBack = { nav.popBackStack() }, onTrip = { nav.navigate(Routes.trip(it)) }) }
                    }
                    page("route/{id}?mine={mine}", arguments = listOf(navArgument("id") { type = NavType.LongType }, navArgument("mine") { type = NavType.BoolType; defaultValue = false })) { back ->
                        val id = back.arguments?.getLong("id") ?: -1L
                        ScreenBackground { com.canis.hejje.ui.routes.RouteScreen(id, back.arguments?.getBoolean("mine") == true, onBack = { nav.popBackStack() }, onTrip = { nav.navigate(Routes.trip(it)) }) }
                    }
                    page(
                        "stretch?trip={trip}",
                        arguments = listOf(navArgument("trip") { type = NavType.LongType; defaultValue = -1L }),
                    ) { back ->
                        val from = back.arguments?.getLong("trip")?.takeIf { it > 0 }
                        ScreenBackground {
                            StretchScreen(from, onBack = { nav.popBackStack() }, onSection = { id, a, b -> nav.navigate(Routes.section(id, a, b)) })
                        }
                    }
                    page(
                        "found?pts={pts}&name={name}",
                        arguments = listOf(navArgument("pts") { type = NavType.StringType; defaultValue = "" }, navArgument("name") { type = NavType.StringType; defaultValue = "" }),
                    ) { back ->
                        val pts = back.arguments?.getString("pts").orEmpty().split(",").mapNotNull { it.toDoubleOrNull() }.toDoubleArray()
                        ScreenBackground {
                            StretchScreen(
                                null, onBack = { nav.popBackStack() }, preset = pts.takeIf { it.size == 4 },
                                suggestedName = back.arguments?.getString("name")?.takeIf { it.isNotBlank() },
                                onSection = { id, a, b -> nav.navigate(Routes.section(id, a, b)) },
                            )
                        }
                    }
                    page("segment/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { back ->
                        ScreenBackground {
                            StretchScreen(
                                null, onBack = { nav.popBackStack() }, savedId = back.arguments?.getLong("id"),
                                onSection = { id, a, b -> nav.navigate(Routes.section(id, a, b)) },
                            )
                        }
                    }
                    page("part/{trip}", arguments = listOf(navArgument("trip") { type = NavType.LongType })) { back ->
                        val trip = back.arguments?.getLong("trip") ?: -1L
                        ScreenBackground {
                            StretchScreen(
                                trip, onBack = { nav.popBackStack() }, partOfTrip = true,
                                onSection = { id, a, b -> nav.navigate(Routes.section(id, a, b)) },
                            )
                        }
                    }
                    page(
                        "section/{trip}/{from}/{to}",
                        arguments = listOf(
                            navArgument("trip") { type = NavType.LongType },
                            navArgument("from") { type = NavType.LongType },
                            navArgument("to") { type = NavType.LongType },
                        ),
                    ) { back ->
                        val args = back.arguments
                        ScreenBackground {
                            SectionScreen(
                                args?.getLong("trip") ?: -1L, args?.getLong("from") ?: 0L, args?.getLong("to") ?: 0L,
                                onBack = { nav.popBackStack() }, onTrip = { nav.navigate(Routes.trip(it)) },
                            )
                        }
                    }
                    page(Routes.SEARCH) { ScreenBackground { com.canis.hejje.ui.search.SearchScreen(onBack = { nav.popBackStack() }, onTrip = { nav.navigate(Routes.trip(it)) }) } }
                    page(Routes.PARKED) { ScreenBackground { ParkedScreen(onBack = { nav.popBackStack() }) } }
                    page(Routes.DB_HEALTH) { ScreenBackground { com.canis.hejje.ui.settings.DbHealthScreen(onBack = { nav.popBackStack() }) } }
                    page(Routes.HEALTH) { ScreenBackground { HealthScreen(onBack = { nav.popBackStack() }, onCar = { nav.navigate(Routes.GARAGE) }, onTrip = { nav.navigate(Routes.trip(it)) }) } }
                    page(Routes.ZONES) { ScreenBackground { ZonesScreen(onBack = { nav.popBackStack() }) } }
                    page(Routes.LIVE) { ScreenBackground { com.canis.hejje.ui.live.LiveScreen(onBack = { nav.popBackStack(Routes.LIVE, inclusive = true) }) } }
                    page(Routes.LIVE_MAP) { ScreenBackground { com.canis.hejje.ui.settings.LiveMapSettingsScreen(onBack = { nav.popBackStack() }) } }
                    page(Routes.GITHUB) { ScreenBackground { com.canis.hejje.ui.settings.GithubBackupScreen(onBack = { nav.popBackStack() }) } }
                    page(Routes.GARAGE) {
                        ScreenBackground { com.canis.hejje.ui.settings.GarageScreen(onBack = { nav.popBackStack() }, onVehicle = { nav.navigate(Routes.vehicle(it)) }) }
                    }
                    page("vehicle/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { back ->
                        ScreenBackground {
                            com.canis.hejje.ui.settings.VehicleScreen(back.arguments?.getLong("id") ?: 1L, onBack = { nav.popBackStack() }, onOpen = { nav.navigate(it) })
                        }
                    }
                    page(
                        "obd?check={check}&for={for}",
                        arguments = listOf(
                            navArgument("check") { type = NavType.StringType; nullable = true; defaultValue = null },
                            navArgument("for") { type = NavType.LongType; defaultValue = -1L },
                        ),
                    ) { back ->
                        ScreenBackground {
                            com.canis.hejje.ui.settings.ObdSetupScreen(
                                back.arguments?.getString("check"), back.arguments?.getLong("for")?.takeIf { it > 0 },
                                onBack = { nav.popBackStack() },
                            )
                        }
                    }
                    page(Routes.ABOUT) { ScreenBackground { AboutScreen(onBack = { nav.popBackStack() }) } }
                }
            }
        }
    }
}

/** The four pages, the chosen one with its name, and beside them Start; while a drive is recorded, the way to its map. */
@Composable
private fun BottomBar(nav: NavHostController, route: String?, recording: Boolean, ask: () -> String) {
    val items = listOf(
        Triple(Routes.TRIPS, HejjeIcons.Trips, R.string.tab_trips),
        Triple(Routes.ROUTES, HejjeIcons.Path, R.string.routes_title),
        Triple(Routes.INSIGHTS, HejjeIcons.Insights, R.string.tab_insights),
        Triple(Routes.ANALYSE, HejjeIcons.Ask, R.string.tab_ask),
    )
    val colors = MaterialTheme.colorScheme
    val start = com.canis.hejje.ui.trips.rememberStart()
    // Where there is little room Start keeps its mark and gives its word up, so that every page's place stays wide enough for a finger.
    val narrow = androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp / it.fontScale.coerceAtLeast(1f) } < 390
    Row(
        Modifier.fillMaxWidth().background(colors.background).navigationBarsPadding().padding(horizontal = ScreenPadding, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).height(64.dp).clip(CircleShape).background(colors.surfaceContainerHigh).padding(6.dp).selectableGroup(),
        ) {
            items.forEach { (target, icon, label) ->
                val on = route == target
                val share by animateFloatAsState(if (on) 2.2f else 1f, label = "share")
                val back by animateColorAsState(if (on) colors.inverseSurface else Color.Transparent, label = "back")
                val ink = if (on) colors.inverseOnSurface else colors.onSurface
                val name = stringResource(label)
                Row(
                    Modifier.weight(share).fillMaxHeight().clip(CircleShape).background(back)
                        .selectable(on, role = Role.Tab) {
                            if (!on) nav.navigate(if (target == Routes.ANALYSE) ask() else target) {
                                // The chat ends when its page is left; the other pages stay where they were.
                                popUpTo(Routes.TRIPS) { saveState = route != Routes.ANALYSE }
                                launchSingleTop = true
                                restoreState = target != Routes.ANALYSE
                            }
                        }.then(if (on) Modifier else Modifier.semantics { contentDescription = name }),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, null, Modifier.size(24.dp), tint = ink)
                    if (on) MaterialTheme.typography.labelLarge.let { t ->
                        BasicText(
                            name, Modifier.padding(start = 8.dp, end = 4.dp), style = t.copy(color = ink), maxLines = 1, softWrap = false,
                            autoSize = TextAutoSize.StepBased(minFontSize = t.fontSize * .5f, maxFontSize = t.fontSize, stepSize = .5.sp),
                        )
                    }
                }
            }
        }
        val said = stringResource(if (recording) R.string.live_open else R.string.start_drive)
        Surface(
            { if (recording) nav.navigate(Routes.LIVE) { launchSingleTop = true } else start() }, Modifier.height(64.dp).semantics { contentDescription = said },
            shape = RoundedCornerShape(20.dp), color = colors.primary, contentColor = colors.onPrimary,
        ) {
            Row(Modifier.padding(horizontal = if (narrow) 21.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (recording) HejjeIcons.Map else HejjeIcons.Record, null, Modifier.size(22.dp))
                if (!narrow) Text(stringResource(if (recording) R.string.drive_short else R.string.start_short), Modifier.padding(start = 8.dp).clearAndSetSemantics {}, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            }
        }
    }
}
