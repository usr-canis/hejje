package com.canis.hejje.auto

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import com.canis.hejje.domain.RawPoint
import com.canis.hejje.recording.TraceState
import com.canis.hejje.ui.trips.DarkDash
import com.canis.hejje.ui.trips.DashColors
import com.canis.hejje.ui.trips.LightDash
import com.canis.hejje.ui.trips.compass
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** One frame of the car dashboard canvas. */
internal class CarFrame(
    val turn: Float,
    /** "NE · 40°", or a dash while the direction is unknown (then nothing is written). */
    val heading: String,
    val trace: TraceState,
    val here: RawPoint?,
    val dark: Boolean,
    /** The driving time ("16:45") while recording, else empty. */
    val readout: String = "",
    /** With the OBD adapter on: the engine to draw in place of the compass. */
    val engine: EngineMotion? = null,
    val cylinders: Int = 4,
    /** Over the time, in the engine layout ("DRIVING"). */
    val readoutLabel: String = "",
    /** Under a faded engine while the adapter does not answer. */
    val waiting: String = "",
    /** The combustion chamber panel in place of the engine, with what the car reports now (null while it does not answer). */
    val chamber: ChamberMotion? = null,
    val reading: ChamberReading? = null,
)

/** What a frame drew, for layout tests: each text with its ink bounds, and the solid parts of drawings. */
internal class Drawn(val what: String, val rect: RectF, val text: Boolean, val size: Float = 0f)

/**
 * Draws the car screen's own area, scaled to fill what the host leaves free and centred in it.
 * Without the OBD adapter: the compass with the heading and driving time under it. With it: the
 * engine or the combustion chamber, the heading small in the top corner, and the driving time under it.
 */
internal class CarClusterRenderer(context: Context) {
    private val chamberRenderer = ChamberRenderer(context)
    private val fonts = createFontFamilyResolver(context)
    private val scope = CanvasDrawScope()
    private var measurer: TextMeasurer? = null
    private var measurerDensity = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    private val ring = RectF()
    private val rect = RectF()
    private val path = Path()
    private val gray = Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }); alpha = 84 }
    private val ink = Rect()
    /** The engine while the adapter does not answer: grey and faded. */
    private val greyLayer = Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }); alpha = 150 }

    /** Set by tests: everything drawn is listed here. */
    var record: MutableList<Drawn>? = null
        set(value) { field = value; chamberRenderer.record = value }

    private fun drawText(canvas: Canvas, s: String, x: Float, y: Float) {
        canvas.drawText(s, x, y, paint)
        record?.let { it += Drawn(s, textBounds(paint, s, x, y, ink), true, paint.textSize) }
    }

    fun draw(canvas: Canvas, width: Int, height: Int, visible: Rect, density: Float, f: CarFrame) {
        val dash = if (f.dark) DarkDash else LightDash
        val area = RectF(visible)
        val pad = minOf(16f * density, area.width() * .03f, area.height() * .03f)
        area.inset(pad, pad)
        if (f.engine != null || f.chamber != null) {
            background(canvas, width, height, density, f.dark)
            panelLayout(canvas, area, density, f, dash)
        } else {
            compassLayout(canvas, width, height, area, density, f, dash)
        }
    }

    private fun compassLayout(canvas: Canvas, width: Int, height: Int, area: RectF, density: Float, f: CarFrame, dash: DashColors) {
        val m = measurer?.takeIf { measurerDensity == density }
            ?: TextMeasurer(fonts, Density(density), LayoutDirection.Ltr, cacheSize = 32).also {
                measurer = it
                measurerDensity = density
            }
        // Heights as fractions of the dial's diameter d: the ring 1 (plus half its stroke on each
        // side), a gap of .07, the heading's capitals .085, then (with the time under it) a gap of
        // .06 and the time's digits .085. The block is centred on the area.
        val stroke = .045f
        val headingBase = 1 + stroke + .07f + .085f
        val readout = f.readout.takeIf { it.isNotEmpty() }
        val blockHeight = if (readout != null) headingBase + .06f + .085f else headingBase
        val d = minOf(area.width() * .92f / (1 + stroke), area.height() * .96f / blockHeight).coerceAtLeast(1f)
        val r = d / 2
        val top = area.centerY() - d * blockHeight / 2
        val cc = Offset(area.centerX(), top + d * stroke / 2 + r)

        background(canvas, width, height, density, f.dark)
        scope.draw(Density(density), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(canvas), Size(width.toFloat(), height.toFloat())) {
            compass(dash, cc, r * .88f, f.turn, f.trace, f.here, m)
        }
        ring.set(cc.x - r, cc.y - r, cc.x + r, cc.y + r)
        record?.let { it += Drawn("compass", RectF(ring).apply { inset(-d * stroke / 2, -d * stroke / 2) }, false) }
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d * stroke
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = dash.track.toArgb()
        canvas.drawArc(ring, 135f, 270f, false, paint)

        // Both lines share one size: the dial's, made smaller only if the wider one would not fit.
        val heading = f.heading.takeIf { it.any(Char::isLetterOrDigit) }
        var size = d * .085f / .72f
        text(0, size, Paint.Align.CENTER)
        val widest = listOfNotNull(heading, readout).maxOfOrNull(paint::measureText) ?: 0f
        if (widest > area.width()) size *= area.width() / widest
        heading?.let { text(dash.text.toArgb(), size, Paint.Align.CENTER); drawText(canvas, it, cc.x, top + d * headingBase) }
        readout?.let { text(dash.accent.toArgb(), size, Paint.Align.CENTER); drawText(canvas, it, cc.x, top + d * blockHeight) }
    }

    private var gridKey = ""
    private var minor = FloatArray(0)
    private var major = FloatArray(0)

    /**
     * The whole surface's background, the host's tiles included, so the screen reads as one: the
     * panel gradient and a faint blueprint grid, a line every 24 dp and a stronger one every fourth.
     */
    internal fun background(canvas: Canvas, width: Int, height: Int, density: Float, dark: Boolean) {
        val dash = if (dark) DarkDash else LightDash
        paint.reset()
        paint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), dash.panelTop.toArgb(), dash.panelBottom.toArgb(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        val key = "$width $height $density"
        if (key != gridKey) {
            gridKey = key
            val step = 24f * density
            val mi = ArrayList<Float>()
            val ma = ArrayList<Float>()
            var i = 0
            var x = 0f
            while (x <= width) { (if (i % 4 == 0) ma else mi).addAll(listOf(x, 0f, x, height.toFloat())); x += step; i++ }
            i = 0
            var y = 0f
            while (y <= height) { (if (i % 4 == 0) ma else mi).addAll(listOf(0f, y, width.toFloat(), y)); y += step; i++ }
            minor = mi.toFloatArray()
            major = ma.toFloatArray()
        }
        paint.reset()
        paint.color = if (dark) 0xFFFFFFFF.toInt() else 0xFF1D2330.toInt()
        paint.strokeWidth = maxOf(1f, density * .75f)
        paint.alpha = if (dark) 12 else 14
        canvas.drawLines(minor, paint)
        paint.alpha = if (dark) 24 else 26
        canvas.drawLines(major, paint)
    }

    private fun text(color: Int, size: Float, align: Paint.Align, spacing: Float = .06f) {
        paint.reset()
        paint.isAntiAlias = true
        paint.color = color
        paint.textSize = size
        paint.letterSpacing = spacing
        paint.typeface = bold
        paint.fontFeatureSettings = "tnum"
        paint.textAlign = align
    }

    /** Text size that fits [s] in [width], starting from [size]. */
    private fun fit(s: String, size: Float, width: Float): Float {
        paint.textSize = size
        val w = paint.measureText(s)
        return if (w > width && w > 0f) size * width / w else size
    }

    /**
     * Where 1.18.3's bottom row (the driving time under its label) began. The engine is sized
     * against the space that layout left it, so it grows by a known step whatever the screen.
     */
    private fun legacyStripTop(area: RectF, density: Float, f: CarFrame): Float {
        if (f.readout.isEmpty()) return area.bottom
        val full = (area.height() * .1f).coerceAtMost(46f * density)
        val timeSize = full * .95f
        val labelSize = (full * .34f).coerceAtLeast(9f * density)
        val labelBase = area.bottom - timeSize * .08f - timeSize * .95f
        return if (f.readoutLabel.isEmpty()) labelBase else labelBase - labelSize * 1.6f
    }

    /** The driving time with a small clock before it, right-aligned at [right] on [base]. */
    private fun clockTime(canvas: Canvas, right: Float, base: Float, size: Float, time: String, dash: DashColors) {
        val color = dash.accent.toArgb()
        text(color, size, Paint.Align.RIGHT, .02f)
        drawText(canvas, time, right, base)
        val w = paint.measureText(time)
        val r = size * .4f
        val cx = right - w - size * .3f - r
        val cy = base - size * .37f
        edge(size * .1f, color)
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawCircle(cx, cy, r, paint)
        canvas.drawLine(cx, cy, cx, cy - r * .58f, paint)
        canvas.drawLine(cx, cy, cx + r * .45f, cy, paint)
        record?.let { it += Drawn("clock", RectF(cx - r, cy - r, cx + r, cy + r), false) }
    }

    private fun panelLayout(canvas: Canvas, area: RectF, density: Float, f: CarFrame, dash: DashColors) {
        val h = area.height()
        // The top-right corner: the heading, and under it a clock and the driving time, the same size.
        val headingSize = (h * .05f).coerceIn(11f * density, 20f * density)
        val line = headingSize * 1.45f
        var lines = 0
        if (f.heading.any(Char::isLetterOrDigit)) {
            text(dash.muted.toArgb(), headingSize, Paint.Align.RIGHT, .02f)
            drawText(canvas, f.heading, area.right, area.top + headingSize)
            lines++
        }
        if (f.readout.isNotEmpty()) {
            clockTime(canvas, area.right, area.top + headingSize + lines * line, headingSize, f.readout, dash)
            lines++
        }
        // The panel fills the rest, under the corner's lines.
        val top = area.top + headingSize * .15f + maxOf(lines, 1) * line
        val bottom = area.bottom
        val waitingSize = (h * .045f).coerceIn(10f * density, 18f * density)
        val chamber = f.chamber
        val live = chamber != null && chamber.live && f.reading != null
        val box = RectF(area.left, top, area.right, if (live || f.waiting.isEmpty()) bottom else bottom - waitingSize * 2f)
        // Where the chamber's text would be too small to read, the engine stands in (when given).
        if (chamber != null && (f.engine == null || chamberRenderer.fits(RectF(area.left, top, area.right, bottom), density))) {
            if (!live) canvas.saveLayer(null, gray) else canvas.save()
            chamberRenderer.draw(canvas, box, density, chamber, f.reading, f.dark, dash)
            canvas.restore()
            if (!live && f.waiting.isNotEmpty()) waitingText(canvas, area, bottom, waitingSize, f, dash)
            return
        }
        val e = f.engine ?: return
        // The whole engine drawing (intake to the puffs' first stretch) inside, centred.
        val engineBottom = if (!e.live && f.waiting.isNotEmpty()) bottom - waitingSize * 2f else bottom
        val n = f.cylinders.coerceIn(EngineMotion.MIN_CYLINDERS, EngineMotion.MAX_CYLINDERS)
        // Sized against the 1.18 engine in the space 1.18.3 gave it (GROW times as tall), as long as it fits; centred on the block.
        val room = engineBottom - top
        val oldRoom = legacyStripTop(area, density, f) - (bottom - engineBottom) - (area.top + headingSize * 1.6f)
        val before = minOf(area.width() * .96f / OLD_W, oldRoom / OLD_H)
        val sc = minOf(before * OLD_H * GROW / (Y1 - Y0), area.width() * .96f / (X1 - X0), room / (Y1 - Y0)).coerceAtLeast(0.01f)
        val ox = area.centerX() - (X0 + X1) / 2f * sc
        val oy = (top + engineBottom) / 2f - (Y0 + Y1) / 2f * sc
        record?.let { it += Drawn("engine", RectF(ox + 56f * sc, oy + 73f * sc, ox + 824f * sc, oy + 630f * sc), false) }
        // Puffs drift right: keep everything inside the area the host left free.
        canvas.withClip(area) { engine(canvas, ox, oy, sc, n, e, f.dark) }
        if (!e.live && f.waiting.isNotEmpty()) waitingText(canvas, area, bottom, waitingSize, f, dash)
    }

    private fun waitingText(canvas: Canvas, area: RectF, bottom: Float, size: Float, f: CarFrame, dash: DashColors) {
        text(dash.muted.toArgb(), size, Paint.Align.CENTER, .01f)
        paint.typeface = Typeface.DEFAULT
        paint.textSize = fit(f.waiting, size, area.width())
        drawText(canvas, f.waiting, area.centerX(), bottom - size * .4f)
    }

    private fun fill(color: Int) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.color = color
    }

    /** A thin dark edge, as drawn round every part. */
    private fun edge(width: Float, color: Int = LINE) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.strokeJoin = Paint.Join.MITER
        paint.color = color
    }

    /** A filled part with its edge; [radius] rounds the corners. */
    private fun Canvas.part(l: Float, t: Float, r: Float, b: Float, color: Int, line: Float = 1.5f, radius: Float = 0f) {
        rect.set(l, t, r, b)
        fill(color)
        drawRoundRect(rect, radius, radius, paint)
        edge(line)
        drawRoundRect(rect, radius, radius, paint)
    }

    private fun Canvas.shape(color: Int, line: Float = 1f) {
        fill(color)
        drawPath(path, paint)
        edge(line)
        drawPath(path, paint)
    }

    private fun poly(vararg xy: Float, close: Boolean = true) {
        path.reset()
        path.moveTo(xy[0], xy[1])
        var i = 2
        while (i < xy.size) { path.lineTo(xy[i], xy[i + 1]); i += 2 }
        if (close) path.close()
    }

    /** A line of [width] in [color] along [path] (square or butt ends, sharp corners). */
    private fun Canvas.line(color: Int, width: Float, cap: Paint.Cap = Paint.Cap.BUTT) {
        edge(width, color)
        paint.strokeCap = cap
        drawPath(path, paint)
    }

    /**
     * The engine from the side, in drawing units (x 32–850, y 66–640), centred on the block at x 441:
     * air box, intake pipe and throttle body (its flap follows the pedal) into the intake manifold
     * on top; the cylinder head with one square per cylinder, lit in firing order; copper exhaust
     * pipes across the top of the block, down the side, through a slim converter to the tail pipe;
     * the cream block with the face; the oil pan. The engine moves with its mood; the mark in the
     * top-right corner and the puffs stay put.
     */
    private fun engine(canvas: Canvas, ox: Float, oy: Float, sc: Float, n: Int, e: EngineMotion, dark: Boolean) {
        val look = e.mood.look
        val t = e.clock - e.mood.lookSince
        if (look.grey) canvas.saveLayer(null, greyLayer) else canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(sc, sc)

        canvas.save()
        move(canvas, look.move, t)
        // Oil pan with its ribs, and the rail under the block.
        poly(255f, 586f, 628f, 586f, 600f, 628f, 283f, 628f)
        canvas.shape(HEAD_GREY, 4f)
        fill(STRIP)
        for (x in floatArrayOf(302f, 371f, 441f, 511f, 580f)) { rect.set(x - 4.5f, 594f, x + 4.5f, 618f); canvas.drawRoundRect(rect, 4.5f, 4.5f, paint) }
        canvas.part(245f, 568f, 638f, 586f, METAL, 4f, 6f)
        // The block, tinted by the mood.
        val block = when (look.tint) { Tint.HOT -> HOT_BLOCK; Tint.COLD -> COLD_BLOCK; Tint.NONE -> CREAM }
        canvas.part(270f, 318f, 612f, 570f, block, 4f, 18f)

        // Exhaust: a pipe from each cylinder into one across the block, down the side, converter, tail pipe.
        val xs = cylinderXs(n)
        path.reset()
        val x0 = xs[0]
        path.moveTo(x0, 330f); path.lineTo(x0, 345f); path.quadTo(x0, 362f, x0 + 18f, 362f); path.lineTo(650f, 362f)
        path.quadTo(690f, 362f, 690f, 402f); path.lineTo(690f, 482f); path.quadTo(690f, 522f, 716f, 522f)
        for (k in 1 until xs.size) { path.moveTo(xs[k], 330f); path.lineTo(xs[k], 362f) }
        pipe(canvas)
        rect.set(712f, 503f, 786f, 541f)
        fill(COPPER_DARK); canvas.drawRoundRect(rect, 8f, 8f, paint)
        edge(4.5f, COPPER_EDGE); canvas.drawRoundRect(rect, 8f, 8f, paint)
        edge(3f, COPPER_EDGE); paint.alpha = 140
        canvas.drawLine(737f, 504f, 737f, 540f, paint); canvas.drawLine(761f, 504f, 761f, 540f, paint)
        path.reset(); path.moveTo(786f, 522f); path.lineTo(812f, 522f)
        pipe(canvas)
        rect.set(810f, 510f, 822f, 534f)
        fill(COPPER); canvas.drawRoundRect(rect, 4f, 4f, paint)
        edge(4.5f, COPPER_EDGE); canvas.drawRoundRect(rect, 4f, 4f, paint)

        // Cylinder head with a square per cylinder (lit while that cylinder burns), exhaust ports under it.
        canvas.part(245f, 245f, 638f, 328f, HEAD_GREY, 4f, 8f)
        val lw = if (n >= 6) 28f else if (n == 5) 29f else 30f
        val pw = if (n >= 6) 34f else if (n == 5) 35f else 38f
        val rw = if (n >= 6) 20f else 22f
        for ((i, x) in xs.withIndex()) {
            val lit = !look.grey && e.lit(i, n)
            canvas.part(x - lw / 2f, 268f, x + lw / 2f, 266f + lw, if (lit) LIT else METAL, 3.5f, 5f)
            record?.let { if (lit) it += Drawn("lit $i", RectF(x - lw / 2f, 268f, x + lw / 2f, 266f + lw), false) }
        }
        for (x in xs) canvas.part(x - pw / 2f, 318f, x + pw / 2f, 333f, METAL, 3.5f, 4f)
        canvas.part(262f, 230f, 622f, 256f, STRIP, 4f, 8f)

        // Intake: runners, manifold, elbow, throttle body with its flap, pipe, air box.
        for (x in xs) canvas.part(x - rw / 2f, 200f, x + rw / 2f, 234f, METAL, 3.5f)
        canvas.part(270f, 155f, 612f, 205f, METAL, 4f, 10f)
        path.reset()
        path.moveTo(258f, 110f); path.lineTo(286f, 110f); path.quadTo(318f, 110f, 318f, 142f); path.lineTo(318f, 158f)
        path.lineTo(282f, 158f); path.lineTo(282f, 146f); path.lineTo(258f, 146f); path.close()
        canvas.shape(METAL, 4f)
        canvas.part(168f, 110f, 208f, 146f, METAL, 4f)
        canvas.part(198f, 96f, 262f, 160f, METAL, 4f, 10f)
        fill(DISC); canvas.drawCircle(230f, 128f, 22f, paint)
        edge(4f); canvas.drawCircle(230f, 128f, 22f, paint)
        val flap = Math.toRadians((90f - (if (e.turnsPerSecond > 0f) e.throttle else 0f) * .9f).toDouble()).toFloat()
        edge(7f, CREAM)
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(230f + 18f * sin(flap), 128f - 18f * cos(flap), 230f - 18f * sin(flap), 128f + 18f * cos(flap), paint)
        canvas.part(58f, 75f, 172f, 180f, AIR_BOX, 4f, 10f)
        fill(METAL)
        for (x in floatArrayOf(82f, 109f, 136f)) { rect.set(x - 5f, 98f, x + 5f, 158f); canvas.drawRoundRect(rect, 2f, 2f, paint) }

        // The face: eyes (blinking now and then) and mouth.
        canvas.save()
        if (look.blinks) {
            val p = EngineMotion.mod(t, BLINK) / BLINK
            val s = when {
                p < .94f -> 1f
                p < .97f -> 1f - .9f * (p - .94f) / .03f
                else -> .1f + .9f * (p - .97f) / .03f
            }
            canvas.scale(1f, s, FACE_X, if (look.eyes == Eyes.HALF) EYE_Y + 11f else EYE_Y)
        }
        eye(canvas, FACE_X - 67f, look.eyes, -1)
        eye(canvas, FACE_X + 67f, look.eyes, 1)
        canvas.restore()
        mouth(canvas, look.mouth)
        canvas.restore()

        mark(canvas, look.mark, t)

        // Exhaust puffs: grey, white vapour while the engine is cold.
        for (p in e.puffs) {
            val a = (1f - p.life / EngineMotion.PUFF_LIFE).coerceIn(0f, 1f)
            if (p.cold) {
                fill(0xFFFFFFFF.toInt()); paint.alpha = (.9f * a * 255).toInt()
                canvas.drawCircle(p.x, p.y, p.r, paint)
                edge(2f, 0xFFB9C1CB.toInt()); paint.alpha = (.9f * a * 255).toInt()
                canvas.drawCircle(p.x, p.y, p.r, paint)
            } else {
                fill(if (dark) 0xFFCDD2DA.toInt() else 0xFF969CA4.toInt()); paint.alpha = (.5f * a * 255).toInt()
                canvas.drawCircle(p.x, p.y, p.r, paint)
            }
        }
        canvas.restore()
    }

    /** The copper pipe along [path]: a dark edge, then the copper. */
    private fun pipe(canvas: Canvas) {
        edge(27f, COPPER_EDGE); paint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(path, paint)
        edge(18f, COPPER); paint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(path, paint)
    }

    /** Where each cylinder's square, ports and pipes sit, centred on the block. */
    private fun cylinderXs(n: Int): FloatArray {
        val span = minOf(260f, 170f + n * 15f)
        return FloatArray(n) { i -> if (n > 1) FACE_X - span / 2f + i * span / (n - 1) else FACE_X }
    }

    /** The mood's sign in the top-right corner (only six moods have one). */
    private fun mark(canvas: Canvas, mark: Mark, t: Float) {
        val pulse = (.675f + .325f * cos(2f * PI.toFloat() * EngineMotion.mod(t, 1.6f) / 1.6f)).coerceIn(0f, 1f)
        when (mark) {
            Mark.NONE -> Unit
            Mark.CHECK -> {
                canvas.part(694f, 194f, 750f, 250f, ORANGE, 3.5f, 10f)
                fill(0xFFFFFFFF.toInt())
                rect.set(717f, 204f, 727f, 230f); canvas.drawRoundRect(rect, 2f, 2f, paint)
                rect.set(717f, 234f, 727f, 243f); canvas.drawRoundRect(rect, 2f, 2f, paint)
            }
            Mark.HEAT -> {
                edge(6f, HEAT); paint.strokeCap = Paint.Cap.ROUND; paint.alpha = (pulse * 255).toInt()
                for (x in floatArrayOf(700f, 724f, 748f)) {
                    path.reset(); path.moveTo(x, 252f)
                    path.rQuadTo(11f, -11f, 0f, -22f); path.rQuadTo(-11f, -11f, 0f, -22f); path.rQuadTo(11f, -11f, 0f, -22f)
                    canvas.drawPath(path, paint)
                }
            }
            Mark.FROST -> {
                edge(6f, FROST); paint.strokeCap = Paint.Cap.ROUND; paint.alpha = (pulse * 255).toInt()
                val r = 24f
                canvas.drawLine(722f, 222f - r, 722f, 222f + r, paint)
                canvas.drawLine(722f - r * .87f, 222f - r / 2f, 722f + r * .87f, 222f + r / 2f, paint)
                canvas.drawLine(722f - r * .87f, 222f + r / 2f, 722f + r * .87f, 222f - r / 2f, paint)
            }
            Mark.ZZ -> {
                val p = EngineMotion.mod(t, ZZ) / ZZ
                val rise = 1f - (1f - p) * (1f - p)
                val a = if (p < .4f) p / .4f else (1f - p) / .6f
                paint.reset()
                paint.isAntiAlias = true
                paint.typeface = bold
                paint.color = SIGN
                paint.alpha = (a * 255).toInt().coerceIn(0, 255)
                canvas.withTranslation(15f * rise, 10f - 30f * rise) {
                    paint.textSize = 40f
                    drawText("z", 690f, 250f, paint)
                    paint.textSize = 27f
                    drawText("z", 724f, 214f, paint)
                }
            }
            Mark.DOTS -> {
                edge(4f, SIGN)
                rect.set(676f, 200f, 772f, 248f); canvas.drawRoundRect(rect, 24f, 24f, paint)
                // The dots appear one by one, then start again.
                val shown = (EngineMotion.mod(t, 2.4f) / .6f).toInt()
                fill(SIGN)
                for ((k, x) in floatArrayOf(702f, 724f, 746f).withIndex()) if (k < shown) canvas.drawCircle(x, 224f, 6f, paint)
            }
            Mark.UNPLUGGED -> {
                fill(SIGN)
                for (b in arrayOf(
                    floatArrayOf(668f, 204f, 698f, 234f, 6f), floatArrayOf(652f, 211f, 668f, 217f, 2f), floatArrayOf(652f, 222f, 668f, 228f, 2f),
                    floatArrayOf(734f, 204f, 764f, 234f, 6f), floatArrayOf(764f, 216f, 780f, 222f, 2f),
                )) { rect.set(b[0], b[1], b[2], b[3]); canvas.drawRoundRect(rect, b[4], b[4], paint) }
                edge(6f, SIGN); paint.strokeCap = Paint.Cap.ROUND
                canvas.drawLine(708f, 246f, 724f, 192f, paint)
            }
        }
    }

    /** The whole engine's motion for its mood, [t] seconds into it, around the oil pan's bottom centre. */
    private fun move(canvas: Canvas, m: Move, t: Float) {
        if (m == Move.NONE) return
        val p = if (m == Move.LURCH) (t / m.period).coerceIn(0f, 1f) else EngineMotion.mod(t, m.period) / m.period
        val w = (1f - cos(2f * PI.toFloat() * p)) / 2f // 0, 1 half way, 0
        val s = sin(2f * PI.toFloat() * p)
        var dx = 0f; var dy = 0f; var sx = 1f; var sy = 1f; var rot = 0f
        when (m) {
            Move.BOB -> { dy = -6f * w; sx = 1f - .008f * w; sy = 1f + .008f * w }
            Move.SHAKE -> { dx = -3f * s; dy = if (s > 0f) -2f * s else 0f }
            Move.BUZZ, Move.CATCH -> { dx = 1.6f * w; dy = -1.2f * w }
            Move.SQUASH -> { sx = 1f + .02f * w; sy = 1f - .035f * w }
            Move.FLOAT -> { dy = -5f * w; rot = -.8f * cos(2f * PI.toFloat() * p) }
            Move.BREATHE -> { sx = 1f + .006f * w; sy = 1f - .01f * w }
            Move.JITTER -> dx = when {
                p < .2f -> -4f * p / .2f
                p < .4f -> -4f + 8f * (p - .2f) / .2f
                p < .6f -> 4f - 6f * (p - .4f) / .2f
                else -> -2f + 2f * (p - .6f) / .4f
            }
            Move.LUG -> { dy = 4f * w; sx = 1f + .01f * w; sy = 1f - .02f * w }
            Move.STRAIN -> { sx = 1f + .015f * w; sy = 1f - .03f * w; dx = 1.6f * s }
            Move.SHIVER -> dx = 2f * s
            // Hard braking: a dip forward and a little bounce, once.
            Move.LURCH -> {
                val k = when {
                    p < .22f -> sin(PI.toFloat() * p / .22f)
                    p < .5f -> -.25f * sin(PI.toFloat() * (p - .22f) / .28f)
                    else -> 0f
                }
                dy = 9f * k; sx = 1f + .015f * k; sy = 1f - .04f * k
            }
            Move.NONE -> Unit
        }
        canvas.translate(PIVOT_X + dx, PIVOT_Y + dy)
        canvas.rotate(rot)
        canvas.scale(sx, sy)
        canvas.translate(-PIVOT_X, -PIVOT_Y)
    }

    private fun eye(canvas: Canvas, cx: Float, shape: Eyes, side: Int) {
        val w = 36f
        val h = 44f
        val x = cx - w / 2f
        val y = EYE_Y - h / 2f
        fun box(l: Float, t: Float, r: Float, b: Float, radius: Float) { rect.set(l, t, r, b); fill(FACE); canvas.drawRoundRect(rect, radius, radius, paint) }
        fun stroke(vararg xy: Float) { poly(*xy, close = false); edge(9f, FACE); paint.strokeCap = Paint.Cap.SQUARE; canvas.drawPath(path, paint) }
        when (shape) {
            Eyes.OPEN -> box(x, y, x + w, y + h, 3f)
            Eyes.WIDE -> {
                box(x - 5f, y - 5f, x + w + 5f, y + h + 5f, 4f)
                fill(CREAM); canvas.drawRect(cx - 5f, EYE_Y - 9f, cx + 5f, EYE_Y + 1f, paint)
            }
            Eyes.HALF -> box(x, EYE_Y, x + w, y + h, 3f)
            Eyes.CLOSED -> box(x - 2f, EYE_Y + 4f, x + w + 2f, EYE_Y + 11f, 2f)
            Eyes.HAPPY -> stroke(x, EYE_Y + 10f, cx, EYE_Y - 8f, x + w, EYE_Y + 10f)
            Eyes.CONTENT -> stroke(x, EYE_Y - 2f, x + 8f, EYE_Y + 10f, x + w - 8f, EYE_Y + 10f, x + w, EYE_Y - 2f)
            Eyes.SQUEEZE -> if (side < 0) stroke(x + 3f, y + 8f, x + w - 3f, EYE_Y, x + 3f, y + h - 8f)
            else stroke(x + w - 3f, y + 8f, x + 3f, EYE_Y, x + w - 3f, y + h - 8f)
            Eyes.WORRIED -> {
                if (side < 0) poly(x, y + 14f, x + w, y, x + w, y + h, x, y + h) else poly(x, y, x + w, y + 14f, x + w, y + h, x, y + h)
                fill(FACE); canvas.drawPath(path, paint)
            }
            Eyes.DETERMINED -> {
                if (side < 0) poly(x, y, x + w, y + 16f, x + w, y + h, x, y + h) else poly(x, y + 16f, x + w, y, x + w, y + h, x, y + h)
                fill(FACE); canvas.drawPath(path, paint)
            }
        }
    }

    private fun mouth(canvas: Canvas, shape: Mouth) {
        val cx = FACE_X
        val y = MOUTH_Y
        fun box(l: Float, t: Float, r: Float, b: Float, radius: Float) { rect.set(l, t, r, b); fill(FACE); canvas.drawRoundRect(rect, radius, radius, paint) }
        fun stroke(width: Float, vararg xy: Float) { poly(*xy, close = false); edge(width, FACE); paint.strokeCap = Paint.Cap.SQUARE; canvas.drawPath(path, paint) }
        when (shape) {
            Mouth.FLAT -> box(cx - 26f, y - 4f, cx + 26f, y + 6f, 2f)
            Mouth.SMALL -> box(cx - 11f, y - 4f, cx + 11f, y + 5f, 2f)
            Mouth.SMILE -> stroke(9f, cx - 40f, y - 10f, cx - 40f, y + 6f, cx + 40f, y + 6f, cx + 40f, y - 10f)
            Mouth.SOFT -> stroke(7f, cx - 24f, y - 6f, cx - 24f, y + 5f, cx + 24f, y + 5f, cx + 24f, y - 6f)
            Mouth.BIG -> {
                path.reset()
                path.moveTo(cx - 34f, y - 10f); path.lineTo(cx + 34f, y - 10f); path.lineTo(cx + 34f, y + 8f)
                path.quadTo(cx + 34f, y + 22f, cx + 20f, y + 22f); path.lineTo(cx - 20f, y + 22f)
                path.quadTo(cx - 34f, y + 22f, cx - 34f, y + 8f); path.close()
                fill(FACE); canvas.drawPath(path, paint)
                path.reset(); path.moveTo(cx - 14f, y + 18f); path.quadTo(cx, y + 6f, cx + 14f, y + 18f); path.close()
                fill(TONGUE); canvas.drawPath(path, paint)
            }
            Mouth.GRIN -> {
                box(cx - 32f, y - 11f, cx + 32f, y + 13f, 4f)
                fill(CREAM); canvas.drawRect(cx - 26f, y - 6f, cx + 26f, y + 2f, paint)
            }
            Mouth.GRIT -> {
                box(cx - 32f, y - 10f, cx + 32f, y + 12f, 3f)
                edge(2.4f, CREAM)
                for (d in floatArrayOf(-16f, 0f, 16f)) canvas.drawLine(cx + d, y - 10f, cx + d, y + 12f, paint)
                canvas.drawLine(cx - 32f, y + 1f, cx + 32f, y + 1f, paint)
            }
            Mouth.O -> { rect.set(cx - 15f, y - 16f, cx + 15f, y + 20f); fill(FACE); canvas.drawOval(rect, paint) }
            Mouth.ROUND -> { edge(7f, FACE); canvas.drawCircle(cx, y + 2f, 10f, paint) }
            Mouth.WAVY -> stroke(7f, cx - 30f, y + 5f, cx - 15f, y - 6f, cx, y + 5f, cx + 15f, y - 6f, cx + 30f, y + 5f)
            Mouth.CHATTER -> stroke(6f, cx - 20f, y + 3f, cx - 12f, y - 5f, cx - 4f, y + 3f, cx + 4f, y - 5f, cx + 12f, y + 3f, cx + 20f, y - 5f)
            Mouth.TONGUE -> {
                box(cx - 22f, y - 10f, cx + 22f, y + 12f, 4f)
                rect.set(cx - 12f, y + 3f, cx + 12f, y + 21f)
                fill(TONGUE_PINK); canvas.drawRoundRect(rect, 9f, 9f, paint)
                edge(2.5f); canvas.drawRoundRect(rect, 9f, 9f, paint)
            }
        }
    }

    private companion object {
        /** The engine drawing's extent in its own units, centred on the block (x 441). */
        const val X0 = 32f
        const val X1 = 850f
        const val Y0 = 66f
        const val Y1 = 640f
        /** The 1.18 engine's drawing (units), which the new one is sized against. */
        const val OLD_W = 380f
        const val OLD_H = 176f
        /** The engine is drawn this much taller than the 1.18 one in 1.18.3's space, when it fits: 5% (1.18.3), then 10% more (1.18.4). */
        const val GROW = 1.05f * 1.10f
        const val PIVOT_X = 441f
        const val PIVOT_Y = 628f
        const val FACE_X = 441f
        const val EYE_Y = 462f
        const val MOUTH_Y = 524f
        const val BLINK = 3.5f
        const val ZZ = 2.4f
        const val LINE = 0xFF2B3139.toInt()
        const val CREAM = 0xFFE8DFCC.toInt()
        const val HOT_BLOCK = 0xFFF0C4B2.toInt()
        const val COLD_BLOCK = 0xFFCDDFEE.toInt()
        const val FACE = 0xFF262C34.toInt()
        const val METAL = 0xFFA3ABB4.toInt()
        const val HEAD_GREY = 0xFF67727E.toInt()
        const val STRIP = 0xFF46505B.toInt()
        const val AIR_BOX = 0xFF434C57.toInt()
        const val DISC = 0xFF3E4651.toInt()
        const val LIT = 0xFFE8B84A.toInt()
        const val COPPER = 0xFFC48A55.toInt()
        const val COPPER_DARK = 0xFF8F5634.toInt()
        const val COPPER_EDGE = 0xFF5A4232.toInt()
        const val ORANGE = 0xFFE8772E.toInt()
        const val HEAT = 0xFFE8713A.toInt()
        const val FROST = 0xFF7FB2E0.toInt()
        const val SIGN = 0xFF8D96A3.toInt()
        const val TONGUE = 0xFFD9785E.toInt()
        const val TONGUE_PINK = 0xFFE07F86.toInt()
    }
}

/** Ink bounds of [s] drawn at ([x], [y]) with [paint]: width by advance, height by the glyphs. */
internal fun textBounds(paint: Paint, s: String, x: Float, y: Float, tmp: Rect = Rect()): RectF {
    val w = paint.measureText(s)
    val left = when (paint.textAlign) {
        Paint.Align.CENTER -> x - w / 2f
        Paint.Align.RIGHT -> x - w
        else -> x
    }
    paint.getTextBounds(s, 0, s.length, tmp)
    return RectF(left, y + tmp.top, left + w, y + tmp.bottom)
}
