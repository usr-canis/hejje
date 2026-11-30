package com.canis.hejje.auto

import android.graphics.Rect
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.PlaceListMapTemplate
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
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/** Receives the Android Auto drawing surface and streams the live driving instruments. */
internal class ClusterScreen(carContext: CarContext) : Screen(carContext), SurfaceCallback {
    private val container = (carContext.applicationContext as HejjeApp).container
    private val renderer = CarClusterRenderer(carContext)
    private var surface: SurfaceContainer? = null
    private var visible: Rect? = null
    private var now = Snapshot()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val speedHistory = CarSpeedHistory()
    private var historyStart: Long? = null

    // What the drawing shows, eased towards the latest values a little every frame.
    private var turn = 0f
    private var turnKnown = false
    private var odometer = 0f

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
                    val live = snapshot.live
                    val start = live?.startedAt
                    if (start != historyStart) {
                        historyStart = start
                        if (start != null) {
                            recordedFixes(start).forEach { fix ->
                                speedHistory.record(start, fix.t, usableSpeed(fix.speed))
                            }
                        }
                    }
                    val fix = live?.last
                    speedHistory.record(start, fix?.t, usableSpeed(fix?.speed))
                    now = snapshot
                    wake.trySend(Unit)
                }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { drawLoop() }
        }
    }

    /** Pick up persisted fixes when Android Auto opens after the recording started. */
    private suspend fun recordedFixes(start: Long): List<RawPointEntity> {
        val raw = container.db.raw()
        val session = raw.sessions().filter { (raw.lastTime(it) ?: Long.MIN_VALUE) >= start }.singleOrNull()
        return session?.let { raw.points(it) }.orEmpty()
    }

    private fun usableSpeed(speed: Float?): Float =
        speed?.takeIf { it.isFinite() && it >= 0f } ?: Float.NaN

    private val f: Formatter get() = carContext.formatter(now.settings.miles)

    override fun onGetTemplate(): Template {
        val empty = ItemList.Builder().build()
        if (carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_7) {
            // The POI host requires a content template even when the app only uses the surface.
            val content = ListTemplate.Builder().setSingleList(empty).build()
            return MapWithContentTemplate.Builder().setContentTemplate(content).build()
        }
        @Suppress("DEPRECATION")
        return PlaceListMapTemplate.Builder()
            .setTitle(carContext.getString(R.string.car_title))
            .setHeaderAction(Action.APP_ICON)
            .setItemList(empty)
            .build()
    }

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

    /** Draws a frame whenever something changes, and keeps drawing (about 30 a second) while the compass or odometer moves. */
    private suspend fun drawLoop() {
        while (true) {
            val moving = step()
            draw()
            when {
                moving -> delay(FRAME_MS)
                now.live != null -> withTimeoutOrNull(1000L) { wake.receive() }
                else -> wake.receive()
            }
        }
    }

    /** Eases the compass and odometer towards the latest values; true while still moving. */
    private fun step(): Boolean {
        val live = now.live
        val heading = now.trace.heading
        if (heading != null) {
            if (!turnKnown) { turn = heading; turnKnown = true }
            val delta = ((heading - turn) % 360f + 540f) % 360f - 180f
            turn = if (abs(delta) < 0.3f) heading else (turn + delta * 0.18f + 360f) % 360f
        } else turnKnown = false
        val km = (floor((live?.distanceM ?: 0.0) / (if (now.settings.miles) 1609.344 else 1000.0) * 10) / 10).toFloat()
        odometer = if (km < odometer) km else ease(odometer, km, 0.002f)
        return (heading != null && turn != heading) || odometer != km
    }

    private fun ease(value: Float, target: Float, snap: Float): Float =
        if (abs(target - value) < snap) target else value + (target - value) * 0.18f

    private fun draw() {
        val sc = surface ?: return
        val s = sc.surface?.takeIf { it.isValid } ?: return
        val area = visible ?: Rect(0, 0, sc.width, sc.height)
        if (area.width() <= 0 || area.height() <= 0) return
        val live = now.live
        val f = f
        val locale = Locale.getDefault()
        val time = System.currentTimeMillis()
        val fix = live?.last?.takeIf { live.hasFix && time - it.t <= 10_000L }
        val speed = fix?.speed?.takeIf { it.isFinite() && it >= 0f }
        val elapsedMs = live?.let { (time - it.startedAt).coerceAtLeast(0L) }
        val frame = CarFrame(
            turn = turn,
            heading = headingLabel(now.trace.heading),
            trace = now.trace,
            here = live?.last,
            odometer = odometer,
            distanceUnit = f.distanceUnit.uppercase(locale),
            elapsed = elapsedMs?.let(::elapsed) ?: "–",
            timeLabel = carContext.getString(R.string.car_time).uppercase(locale),
            tripLabel = carContext.getString(R.string.cluster_trip).uppercase(locale),
            dark = carContext.isDarkMode,
            speed = speed ?: Float.NaN,
            speedText = speed?.let(f::speed) ?: "–",
            speedUnit = f.speedUnit,
            speedLabel = carContext.getString(R.string.detail_speed_over_time).uppercase(locale),
            elevation = fix?.alt?.takeIf { it.isFinite() }?.let(f::height) ?: "–",
            elevationLabel = carContext.getString(R.string.detail_elevation).uppercase(locale),
            elapsedSeconds = (elapsedMs ?: 0L) / 1000f,
            speedSamples = speedHistory.samples(),
            miles = f.miles,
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
