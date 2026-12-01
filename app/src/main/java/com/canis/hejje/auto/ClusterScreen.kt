package com.canis.hejje.auto

import android.graphics.Rect
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.CarIcon
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.car.app.versioning.CarAppApiLevels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.canis.hejje.HejjeApp
import com.canis.hejje.R
import com.canis.hejje.data.SettingsData
import com.canis.hejje.data.db.RawPointEntity
import com.canis.hejje.domain.Formatter
import com.canis.hejje.recording.LiveState
import com.canis.hejje.recording.TraceState
import com.canis.hejje.ui.formatter
import com.canis.hejje.ui.trips.elapsed
import com.canis.hejje.ui.trips.headingLabel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.floor

/**
 * Receives the Android Auto drawing surface and streams the live driving instruments: the compass
 * is drawn on the surface, and the trip figures (driving time, odometer, speeds, elevation) are
 * tiles in the panel Android Auto draws beside it. The host lays those out and centres them; it
 * shows no large pictures in that panel.
 */
internal class ClusterScreen(carContext: CarContext) : Screen(carContext), SurfaceCallback {
    private val container = (carContext.applicationContext as HejjeApp).container
    private val renderer = CarClusterRenderer(carContext)
    private var surface: SurfaceContainer? = null
    private var visible: Rect? = null
    private var now = Snapshot()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    // What the drawing shows, eased towards the latest values a little every frame.
    private var turn = 0f
    private var turnKnown = false
    private var shownCard: CarCard? = null

    // Top speed of the current drive (m/s), picked up from stored fixes when the car screen opens mid-drive.
    private var topStart: Long? = null
    private var topSpeed = 0f

    private data class Snapshot(
        val live: LiveState? = null,
        val trace: TraceState = TraceState.EMPTY,
        val settings: SettingsData = SettingsData(),
    )

    init {
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(this)
        lifecycleScope.launch {
            combine(container.controller.live, container.controller.trace.state, container.settings.data, ::Snapshot)
                .collect { snapshot ->
                    val start = snapshot.live?.startedAt
                    if (start != topStart) {
                        topStart = start
                        // The smoothed speed stored with each fix; raw GPS only for fixes recorded without it.
                        topSpeed = if (start == null) 0f else recordedFixes(start).maxOfOrNull { usable(it.fSpeed ?: it.speed) } ?: 0f
                    }
                    snapshot.live?.let { carSpeed(it, System.currentTimeMillis()) }?.let { topSpeed = maxOf(topSpeed, it) }
                    now = snapshot
                    wake.trySend(Unit)
                }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { drawLoop() }
        }
    }

    private suspend fun recordedFixes(start: Long): List<RawPointEntity> {
        val raw = container.db.raw()
        val session = raw.sessions().filter { (raw.lastTime(it) ?: Long.MIN_VALUE) >= start }.singleOrNull()
        return session?.let { raw.points(it) }.orEmpty()
    }

    private fun usable(speed: Float?): Float = speed?.takeIf { it.isFinite() && it >= 0f } ?: 0f

    private val f: Formatter get() = carContext.formatter(now.settings.miles)

    override fun onGetTemplate(): Template {
        val card = card(System.currentTimeMillis())
        shownCard = card
        fun tile(icon: CarIcon, value: String, label: String) =
            GridItem.Builder().setImage(icon, GridItem.IMAGE_TYPE_ICON).setTitle(value).setText(label).build()
        val tiles = ItemList.Builder()
            .addItem(tile(CarTileIcons.time, card.elapsed, card.timeLabel))
            .addItem(tile(CarTileIcons.trip, card.trip, card.tripLabel))
            .addItem(tile(CarTileIcons.speed, card.speed, card.speedLabel))
            .addItem(tile(CarTileIcons.average, card.average, card.averageLabel))
            .addItem(tile(CarTileIcons.elevation, card.elevation, card.elevationLabel))
            .addItem(tile(CarTileIcons.top, card.top, card.topLabel))
            .build()
        val status = carContext.getString(if (now.live != null) R.string.recording_now else R.string.car_start_on_phone)
        val content = GridTemplate.Builder()
            .setHeader(Header.Builder().setTitle(status).build())
            .setSingleList(tiles)
            .build()
        return if (carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_7) {
            MapWithContentTemplate.Builder().setContentTemplate(content).build()
        } else {
            content
        }
    }

    /** What the trip card shows at [time]; it changes at most once a second. */
    internal fun card(time: Long): CarCard {
        val live = now.live
        val f = f
        val odometer = live?.let { floor(it.distanceM / if (f.miles) 160.9344 else 100.0).toFloat() / 10f } ?: 0f
        val fix = currentFix(live, time)
        val elevation = fix?.alt?.takeIf { it.isFinite() }?.let(f::height) ?: "–"
        val speed = live?.let { carSpeed(it, time) }?.let(f::speed) ?: "–"
        val top = topSpeed.takeIf { live != null && it > 0f }?.let(f::speed) ?: "–"
        val seconds = live?.let { (time - it.startedAt) / 1000.0 } ?: 0.0
        val average = live?.takeIf { seconds >= 60 && it.distanceM >= 100 }
            ?.let { f.speed((it.distanceM / seconds).toFloat()) } ?: "–"
        return CarCard(
            elapsed = live?.let { elapsed(time - it.startedAt) } ?: "–",
            odometer = odometer,
            distanceUnit = f.distanceUnit,
            elevation = elevation,
            average = average,
            speed = speed,
            top = top,
            timeLabel = carContext.getString(R.string.car_time),
            tripLabel = carContext.getString(R.string.car_trip),
            elevationLabel = carContext.getString(R.string.detail_elevation),
            averageLabel = carContext.getString(R.string.share_avg_speed),
            speedLabel = carContext.getString(R.string.car_speed),
            topLabel = carContext.getString(R.string.stat_max_speed),
        )
    }

    private fun currentFix(live: LiveState?, time: Long) =
        live?.last?.takeIf { live.hasFix && time - it.t <= FIX_FRESH_MS }

    fun onCarConfigurationChanged() {
        wake.trySend(Unit)
    }

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        surface = surfaceContainer
        wake.trySend(Unit)
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        visible = Rect(visibleArea)
        wake.trySend(Unit)
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        surface = null
        visible = null
    }

    /** Updates the trip card and draws while the compass is moving. */
    private suspend fun drawLoop() {
        var lastMetricSecond = Long.MIN_VALUE
        while (true) {
            val time = System.currentTimeMillis()
            if (time / 1000L != lastMetricSecond) {
                lastMetricSecond = time / 1000L
                if (card(time) != shownCard) invalidate()
            }
            val moving = step()
            draw(time)
            when {
                moving -> delay(FRAME_MS)
                now.live != null || shownCard?.elapsed != "–" ->
                    withTimeoutOrNull(1000L) { wake.receive() }
                else -> wake.receive()
            }
        }
    }

    /** Eases the compass towards the latest heading; true while still moving. */
    private fun step(): Boolean {
        val heading = now.trace.heading
        if (heading != null) {
            if (!turnKnown) { turn = heading; turnKnown = true }
            val delta = ((heading - turn) % 360f + 540f) % 360f - 180f
            turn = if (abs(delta) < 0.3f) heading else (turn + delta * 0.18f + 360f) % 360f
        } else turnKnown = false
        return heading != null && turn != heading
    }

    private fun draw(time: Long) {
        val sc = surface ?: return
        val s = sc.surface?.takeIf { it.isValid } ?: return
        val area = visible ?: Rect(0, 0, sc.width, sc.height)
        if (area.width() <= 0 || area.height() <= 0) return
        val live = now.live
        val speed = live?.let { carSpeed(it, time) }
        val frame = CarFrame(
            turn = turn,
            heading = headingLabel(now.trace.heading),
            trace = now.trace,
            here = live?.last,
            dark = carContext.isDarkMode,
            speed = speed ?: Float.NaN,
        )
        val canvas = runCatching { s.lockHardwareCanvas() }.getOrNull() ?: return
        try {
            renderer.draw(canvas, sc.width, sc.height, area, sc.dpi / 160f, frame)
        } finally {
            s.unlockCanvasAndPost(canvas)
        }
    }

    private companion object {
        const val FRAME_MS = 33L
    }
}

private const val FIX_FRESH_MS = 10_000L

/**
 * The speed the phone shows (GPS and motion sensors combined), or null while there is none to
 * trust: no recent fix, or GPS lost for too long to estimate one.
 */
internal fun carSpeed(live: LiveState, time: Long): Float? =
    live.speed.takeIf { live.hasFix && !live.gap && time - live.lastFixAt <= FIX_FRESH_MS && it.isFinite() && it >= 0f }
