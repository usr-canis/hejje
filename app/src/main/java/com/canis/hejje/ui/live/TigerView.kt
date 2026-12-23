package com.canis.hejje.ui.live

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PointF
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Choreographer
import android.view.TextureView
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The tiger on a map, in the vehicle's place. [LiveMap] says where it is and how the map lies there
 * ([place]); its steps come from the speed. It keeps its own time, so it lives on while the map stands
 * still: 60 pictures a second on the move, 30 at rest, 12 asleep, none while not [awake]. With [calm]
 * (animations removed) it only stands, or sleeps, and is drawn anew when it is moved.
 */
@SuppressLint("ViewConstructor")
internal class TigerView(context: Context, sizeDp: Int, private val calm: Boolean) : TextureView(context), TextureView.SurfaceTextureListener {
    private val density = resources.displayMetrics.density
    /** The side of its square, px. */
    val side = (sizeDp * density).roundToInt()
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("tiger").apply { start() }
    private val painter = Handler(thread.looper)
    /** The painter's own: only touched on its thread. */
    private var gl: TigerGl? = null
    private val next = AtomicReference<TigerFrame?>(null)
    @Volatile private var ready = false

    private val mind = Tiger.Mind()
    private val clock = Choreographer.FrameCallback(::tick)
    private var last = 0L
    private var ticking = false

    /** The phone cannot draw it: whoever shows it needs something else. */
    var failed = false
        private set
    var onFailed: (() -> Unit)? = null
    /** Asleep: where the top of its head is in its parent, px, for the z's over it. */
    var onHead: ((PointF) -> Unit)? = null
    private var head: PointF? = null
    /** The vehicle's speed, m/s. */
    var speed = 0f
    /** The drive is over: it lies down and sleeps, or already does ([asleep]). */
    var parked = false
    var asleep = false
    /** On a flat picture of a whole drive it is seen from one side only. */
    var overview = false
    var dark = false
        set(value) { if (field != value) { field = value; show() } }
    /** Whether it is looked at. */
    var awake = false
        set(value) { if (field != value) { field = value; if (value) go() else rest() } }

    /** Where it stands and how it is seen; null hides it. */
    private var at: PointF? = null
    private var turned = 0.0
    private var tilt = 0.0
    /** Dp to its unit. */
    var unit = 0.0
        private set

    private val sleeping get() = mind.act == Tiger.Act.SLEEP || calm && parked

    init {
        isOpaque = false
        surfaceTextureListener = this
        visibility = INVISIBLE
    }

    /**
     * Puts it at [p] in its parent, px, facing [heading] (degrees clockwise from the top of the screen), on a
     * map tilted by [mapTilt] degrees that shows [dpPerM] dp to a metre there.
     */
    fun place(p: PointF?, heading: Double, mapTilt: Double, dpPerM: Double) {
        at = p
        visibility = if (p == null || failed) INVISIBLE else VISIBLE
        if (p == null) return
        translationX = p.x - side / 2f; translationY = p.y - side / 2f
        val size = Tiger.size(dpPerM)
        val moved = abs(size - unit) > .05 || abs(heading - turned) > .2 || abs(mapTilt - tilt) > .2
        unit = size; turned = heading; tilt = mapTilt
        // While it moves by itself the next picture takes this in anyway.
        if (moved && !ticking) show()
    }

    private fun go() {
        if (ticking || failed) return
        if (calm) { show(); return }
        ticking = true
        last = 0L
        Choreographer.getInstance().postFrameCallback(clock)
    }

    private fun rest() {
        ticking = false
        Choreographer.getInstance().removeFrameCallback(clock)
    }

    private fun tick(now: Long) {
        if (!ticking) return
        val gap = if (last == 0L) 1.0 / 60 else (now - last) / 1e9
        if (gap >= .012) {
            last = now
            mind.step(gap.coerceAtMost(.1), speed * 3.6, parked, asleep)
            show()
        }
        // At rest the page may sleep between two pictures.
        val moving = mind.act.moves || speed > .15f || !parked && mind.turn in .02..0.98
        val pause = if (moving) 0L else if (mind.act == Tiger.Act.SLEEP && mind.still > 7) 75L else 22L
        if (pause == 0L) Choreographer.getInstance().postFrameCallback(clock) else Choreographer.getInstance().postFrameCallbackDelayed(clock, pause)
    }

    /** Hands the painter a picture of now; one it has not started on is replaced. */
    private fun show() {
        if (!ready || at == null || unit <= 0) return
        val still = if (parked) Tiger.sleep() else Tiger.stand()
        val aside = if (parked || calm) .0 else mind.turn * 1.8
        val f = TigerFrame(
            if (calm) still else mind.pose, mind.tail, if (calm) .0 else mind.breath, sleeping,
            Math.toRadians(turned) + aside, if (overview) OVERHEAD else (Math.toRadians(tilt) + .17).coerceIn(.62, 1.12),
            unit * density, (unit * .075).coerceIn(1.1, 3.0) * density, dark,
        )
        if (next.getAndSet(f) == null) painter.post(::paint)
    }

    private fun paint() {
        val f = next.getAndSet(null) ?: return
        val g = gl ?: return
        try { g.draw(f, side, side); if (f.shut) tellHead(f, g.body) } catch (e: Throwable) { fail(e) }
    }

    /** Its head's place, told when it has moved. */
    private fun tellHead(f: TigerFrame, body: TigerBody) {
        if (onHead == null) return
        val (right, up) = Tiger.crown(Tiger.bones(f.pose, body), f.yaw, f.pitch)
        main.post {
            val p = at ?: return@post
            val now = PointF((p.x + right * f.scale).toFloat(), (p.y - up * f.scale).toFloat())
            if (head?.let { abs(it.x - now.x) + abs(it.y - now.y) < 1.5f } == true) return@post
            head = now
            onHead?.invoke(now)
        }
    }

    private fun fail(e: Throwable) {
        android.util.Log.w("Hejje", "No tiger on this phone", e)
        gl?.release(); gl = null
        ready = false
        main.post { failed = true; rest(); visibility = INVISIBLE; onFailed?.invoke() }
    }

    override fun onSurfaceTextureAvailable(s: SurfaceTexture, width: Int, height: Int) {
        painter.post {
            try {
                gl = TigerGl(body(context), s)
                ready = true
                main.post { show() }
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    /** The painter may still be at it: it lets go of the surface itself. */
    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean {
        ready = false
        next.set(null)
        if (!painter.post { gl?.release(); gl = null; s.release() }) s.release()
        return false
    }

    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(s: SurfaceTexture) = Unit

    /** For good: the page is gone. */
    fun close() {
        awake = false
        onFailed = null; onHead = null
        // After the surface is let go, which may still come.
        main.post { painter.post { gl?.release(); gl = null; thread.quitSafely() } }
    }

    private companion object {
        /** On a flat map it is still seen a little from the side: from straight above it is no tiger. */
        const val OVERHEAD = .92
        @Volatile private var loaded: TigerBody? = null

        /** Read once, and kept: it is the same for every map. */
        fun body(context: Context): TigerBody = loaded ?: synchronized(this) { loaded ?: TigerBody.read(context.assets.open("tiger.bin")).also { loaded = it } }
    }
}
