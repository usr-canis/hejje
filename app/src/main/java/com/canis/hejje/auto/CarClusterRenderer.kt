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
import androidx.compose.ui.graphics.Brush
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
            paint.reset()
            paint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), dash.panelTop.toArgb(), dash.panelBottom.toArgb(), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            paint.shader = null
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

        scope.draw(Density(density), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(canvas), Size(width.toFloat(), height.toFloat())) {
            drawRect(Brush.verticalGradient(listOf(dash.panelTop, dash.panelBottom)))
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

    /** The bottom row: the driving time with its label over it, shrunk to fit the width. Returns the row's top. */
    private fun strip(canvas: Canvas, area: RectF, density: Float, f: CarFrame, dash: DashColors): Float {
        if (f.readout.isEmpty()) return area.bottom
        val h = area.height()
        var timeSize = (h * .1f).coerceAtMost(46f * density)
        var labelSize = (timeSize * .34f).coerceAtLeast(9f * density)
        text(0, timeSize, Paint.Align.CENTER, .03f)
        timeSize = fit(f.readout, timeSize, area.width())
        if (f.readoutLabel.isNotEmpty()) {
            text(0, labelSize, Paint.Align.CENTER, .16f)
            labelSize = fit(f.readoutLabel, labelSize, area.width())
        }
        val base = area.bottom - timeSize * .08f
        val labelBase = base - timeSize * .95f
        text(dash.accent.toArgb(), timeSize, Paint.Align.CENTER, .03f)
        drawText(canvas, f.readout, area.centerX(), base)
        if (f.readoutLabel.isEmpty()) return labelBase
        text(dash.muted.toArgb(), labelSize, Paint.Align.CENTER, .16f)
        drawText(canvas, f.readoutLabel, area.centerX(), labelBase)
        return labelBase - labelSize * 1.6f
    }

    private fun panelLayout(canvas: Canvas, area: RectF, density: Float, f: CarFrame, dash: DashColors) {
        val h = area.height()
        // The heading, small, in the top corner.
        val headingSize = (h * .05f).coerceIn(11f * density, 20f * density)
        if (f.heading.any(Char::isLetterOrDigit)) {
            text(dash.muted.toArgb(), headingSize, Paint.Align.RIGHT, .02f)
            drawText(canvas, f.heading, area.right, area.top + headingSize)
        }
        // The bottom row, then the panel fills the space between.
        val stripTop = strip(canvas, area, density, f, dash)
        val top = area.top + headingSize * 1.6f
        val bottom = stripTop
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
        val sc = minOf(area.width() * .96f / (X1 - X0), (engineBottom - top) / (Y1 - Y0)).coerceAtLeast(0.05f)
        val ox = area.centerX() - (X0 + X1) / 2f * sc
        val oy = (top + engineBottom) / 2f - (Y0 + Y1) / 2f * sc
        record?.let { it += Drawn("engine", RectF(ox + 14f * sc, oy + 4f * sc, ox + 356f * sc, oy + 168f * sc), false) }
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
     * The engine from the side, in drawing units (x 10–390, y 0–176): intake and throttle body on
     * the left, the block with the face, a valve cover with one square per cylinder, the pulleys
     * seen edge-on at the front, and one exhaust pipe through the catalytic converter and muffler.
     * The whole engine moves with its mood; the puffs drift on their own.
     */
    private fun engine(canvas: Canvas, ox: Float, oy: Float, sc: Float, n: Int, e: EngineMotion, dark: Boolean) {
        val look = e.mood.look
        val g = look.grey
        val t = e.clock - e.mood.lookSince
        if (g) canvas.saveLayerAlpha(null, 191) else canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(sc, sc)

        canvas.save()
        move(canvas, look.move, t)
        val pipe = if (g) 0xFFB3B6BB.toInt() else 0xFF8F99A8.toInt()
        val copper = if (g) 0xFFA3A6AB.toInt() else 0xFFC07A45.toInt()
        // Intake and the throttle body, its flap opening with the pedal.
        canvas.part(20f, 34f, 66f, 50f, pipe)
        canvas.part(14f, 30f, 22f, 54f, pipe)
        canvas.part(31f, 29f, 49f, 55f, pipe, radius = 3f)
        fill(if (g) 0xFFD6D8DC.toInt() else 0xFF5B6371.toInt())
        canvas.drawCircle(40f, 42f, 7.5f, paint)
        edge(1f)
        canvas.drawCircle(40f, 42f, 7.5f, paint)
        val flap = Math.toRadians((90f - (if (e.turnsPerSecond > 0f) e.throttle else 0f) * .8f).toDouble()).toFloat()
        edge(2.2f, if (g) 0xFF9DA1A8.toInt() else 0xFFE3E7EC.toInt())
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(40f + 6.5f * sin(flap), 42f - 6.5f * cos(flap), 40f - 6.5f * sin(flap), 42f + 6.5f * cos(flap), paint)

        // Exhaust: one pipe from the head, down, along through the converter and muffler.
        path.reset()
        path.moveTo(196f, 42f); path.lineTo(204f, 42f); path.quadTo(214f, 42f, 214f, 52f); path.lineTo(214f, 130f)
        path.quadTo(214f, 140f, 224f, 140f); path.lineTo(356f, 140f)
        canvas.line(LINE, 10.5f)
        canvas.line(copper, 7.5f)
        path.reset()
        path.moveTo(186f, 32f); path.lineTo(194f, 32f); path.quadTo(198f, 32f, 199f, 37f); path.lineTo(199f, 47f)
        path.quadTo(198f, 52f, 194f, 52f); path.lineTo(186f, 52f); path.close()
        canvas.shape(copper, 1.5f)
        canvas.part(232f, 132f, 260f, 148f, if (g) 0xFF80848A.toInt() else 0xFF7A4524.toInt(), radius = 3f)
        canvas.part(274f, 132f, 332f, 148f, copper, radius = 3f)
        edge(1f, 0x803B4352.toInt())
        for (x in floatArrayOf(241f, 251f, 293f, 313f)) canvas.drawLine(x, 132f, x, 148f, paint)

        // Oil pan, block (tinted by the mood), head and valve cover with a square per cylinder.
        poly(72f, 154f, 178f, 154f, 172f, 168f, 78f, 168f)
        canvas.shape(if (g) 0xFFB3B6BB.toInt() else 0xFF8F99A8.toInt(), 1.5f)
        val block = when {
            g -> 0xFFC4C7CC.toInt()
            look.tint == Tint.HOT -> 0xFFF2C6B4.toInt()
            look.tint == Tint.COLD -> 0xFFCDDCEB.toInt()
            else -> CREAM
        }
        canvas.part(68f, 52f, 182f, 156f, block)
        canvas.part(64f, 32f, 186f, 54f, if (g) 0xFF9DA1A8.toInt() else 0xFF7D8796.toInt())
        canvas.part(72f, 16f, 178f, 34f, if (g) 0xFFB9BCC1.toInt() else 0xFF5F6877.toInt(), radius = 2f)
        val gap = (106f - n * SQUARE) / (n + 1)
        for (i in 0 until n) {
            val x = 72f + gap + i * (SQUARE + gap)
            val lit = !g && e.lit(i, n)
            canvas.part(x, 20f, x + SQUARE, 30f, if (g) 0xFFD6D8DC.toInt() else if (lit) 0xFFFFCF5A.toInt() else 0xFFE3E7EC.toInt(), line = 1f)
            record?.let { if (lit) it += Drawn("lit $i", RectF(x, 20f, x + SQUARE, 30f), false) }
        }

        // Pulleys seen edge-on: alternator high, crank low, one belt. A mark on each rim slides as it turns.
        val pulley = if (g) 0xFFC9CCD1.toInt() else 0xFFA7B0BD.toInt()
        canvas.part(61f, 66f, 67f, 144f, if (g) 0xFF9DA1A8.toInt() else 0xFF4A515E.toInt(), line = 1f)
        canvas.part(58f, 58f, 68f, 76f, pulley, line = 1.2f, radius = 1.5f)
        canvas.part(58f, 126f, 68f, 154f, pulley, line = 1.2f, radius = 1.5f)
        fun rimMark(cy: Float, h: Float, degrees: Float) {
            val a = Math.toRadians(degrees.toDouble())
            fill(LINE)
            if (cos(a) <= 0) paint.alpha = 64
            val y = cy + (h / 2f - 2f) * sin(a).toFloat() - 1f
            canvas.drawRect(59.5f, y, 66.5f, y + 2f, paint)
        }
        rimMark(140f, 28f, e.theta)
        rimMark(67f, 18f, e.theta * 2.5f)

        // The face: eyes (blinking now and then), mouth, and the mood's mark.
        val face = if (g) 0xFF8D9198.toInt() else 0xFF2B303A.toInt()
        canvas.save()
        if (look.blinks) {
            val p = EngineMotion.mod(t, BLINK) / BLINK
            val s = when {
                p < .94f -> 1f
                p < .97f -> 1f - .9f * (p - .94f) / .03f
                else -> .1f + .9f * (p - .97f) / .03f
            }
            canvas.scale(1f, s, 125f, if (look.eyes == Eyes.HALF) 96f else 90f)
        }
        eye(canvas, 101f, 90f, look.eyes, -1, face)
        eye(canvas, 149f, 90f, look.eyes, 1, face)
        canvas.restore()
        mouth(canvas, look.mouth, face)
        when (look.mark) {
            Mark.SWEAT -> {
                path.reset()
                path.moveTo(80f, 64f); path.lineTo(86f, 74f)
                rect.set(74f, 68f, 86f, 80f)
                path.arcTo(rect, 0f, 180f)
                path.close()
                canvas.shape(0xFF6FB3E8.toInt())
            }
            Mark.CHECK -> {
                canvas.part(196f, 4f, 218f, 26f, ORANGE)
                fill(0xFFFFFFFF.toInt())
                canvas.drawRect(205f, 8f, 209f, 19f, paint)
                canvas.drawRect(205f, 21f, 209f, 25f, paint)
            }
            else -> Unit
        }
        canvas.restore()

        // Asleep: two z's rising and fading.
        if (look.mark == Mark.ZZ) {
            val p = EngineMotion.mod(t, ZZ) / ZZ
            val rise = 1f - (1f - p) * (1f - p)
            val a = if (p < .4f) p / .4f else (1f - p) / .6f
            paint.reset()
            paint.isAntiAlias = true
            paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            paint.color = 0xFF8D9198.toInt()
            paint.alpha = (a * 255).toInt().coerceIn(0, 255)
            canvas.withTranslation(6f * rise, 4f - 12f * rise) {
                paint.textSize = 16f
                drawText("z", 196f, 24f, paint)
                paint.textSize = 11f
                drawText("z", 208f, 14f, paint)
            }
        }

        // Exhaust puffs: light grey, white vapour while the engine is cold.
        for (p in e.puffs) {
            val a = (1f - p.life / EngineMotion.PUFF_LIFE).coerceIn(0f, 1f)
            if (p.cold) {
                fill(0xFFFFFFFF.toInt()); paint.alpha = (.9f * a * 255).toInt()
                canvas.drawCircle(p.x, p.y, p.r, paint)
                edge(.8f, 0xFFB9C1CB.toInt()); paint.alpha = (.9f * a * 255).toInt()
                canvas.drawCircle(p.x, p.y, p.r, paint)
            } else {
                fill(if (dark) 0xFFCDD2DA.toInt() else 0xFF969CA4.toInt()); paint.alpha = (.5f * a * 255).toInt()
                canvas.drawCircle(p.x, p.y, p.r, paint)
            }
        }
        canvas.restore()
    }

    /** The whole engine's motion for its mood, [t] seconds into it, around the oil pan's bottom centre. */
    private fun move(canvas: Canvas, m: Move, t: Float) {
        if (m == Move.NONE) return
        val p = EngineMotion.mod(t, m.period) / m.period
        val w = (1f - cos(2f * PI.toFloat() * p)) / 2f // 0, 1 half way, 0
        val s = sin(2f * PI.toFloat() * p)
        var dx = 0f; var dy = 0f; var sx = 1f; var sy = 1f; var rot = 0f
        when (m) {
            Move.BOB -> { dy = -4f * w; sx = 1f - .02f * w; sy = 1f + .02f * w }
            Move.SHAKE -> { dx = -1.5f * s; dy = if (s > 0f) -s else 0f; rot = -s }
            Move.BUZZ, Move.CATCH -> { dx = .6f * w; dy = -.4f * w }
            Move.SQUASH -> { sx = 1f + .04f * w; sy = 1f - .06f * w }
            Move.SWAY -> rot = -2f * cos(2f * PI.toFloat() * p)
            Move.BREATHE -> { sx = 1f + .01f * w; sy = 1f - .015f * w }
            Move.JITTER -> dx = when {
                p < .2f -> -2f * p / .2f
                p < .4f -> -2f + 4f * (p - .2f) / .2f
                p < .6f -> 2f - 3f * (p - .4f) / .2f
                else -> -1f + (p - .6f) / .4f
            }
            Move.NONE -> Unit
        }
        canvas.translate(PIVOT_X + dx, PIVOT_Y + dy)
        canvas.rotate(rot)
        canvas.scale(sx, sy)
        canvas.translate(-PIVOT_X, -PIVOT_Y)
    }

    private fun eye(canvas: Canvas, cx: Float, cy: Float, shape: Eyes, side: Int, color: Int) {
        val s = 24f
        val x = cx - s / 2f
        val y = cy - s / 2f
        when (shape) {
            Eyes.OPEN -> canvas.part(x, y, x + s, y + s, color, line = 1f)
            Eyes.WIDE -> {
                canvas.part(x - 3f, y - 3f, x + s + 3f, y + s + 3f, color, line = 1f)
                fill(CREAM)
                canvas.drawRect(cx - 3f, cy - 3f, cx + 3f, cy + 3f, paint)
            }
            Eyes.HALF -> canvas.part(x, cy, x + s, cy + s / 2f, color, line = 1f)
            Eyes.CLOSED -> canvas.part(x, cy - 2f, x + s, cy + 2f, color, line = 1f)
            Eyes.HAPPY -> {
                poly(x, cy + 5f, cx, cy - 5f, x + s, cy + 5f, close = false)
                canvas.line(color, 5f, Paint.Cap.SQUARE)
            }
            Eyes.WORRIED -> {
                if (side < 0) poly(x, y + 7f, x + s, y, x + s, y + s, x, y + s) else poly(x, y, x + s, y + 7f, x + s, y + s, x, y + s)
                canvas.shape(color)
            }
            Eyes.ANGRY -> {
                if (side < 0) poly(x, y, x + s, y + 8f, x + s, y + s, x, y + s) else poly(x, y + 8f, x + s, y, x + s, y + s, x, y + s)
                canvas.shape(color)
            }
        }
    }

    private fun mouth(canvas: Canvas, shape: Mouth, color: Int) {
        val cx = 125f
        val y = 128f
        when (shape) {
            Mouth.FLAT -> canvas.part(cx - 17f, y - 2f, cx + 17f, y + 4f, color, line = 1f)
            Mouth.SMALL -> canvas.part(cx - 6f, y - 2f, cx + 6f, y + 3f, color, line = 1f)
            Mouth.SMILE -> {
                poly(cx - 14f, y - 4f, cx - 14f, y + 3f, cx + 14f, y + 3f, cx + 14f, y - 4f, close = false)
                canvas.line(color, 5f, Paint.Cap.SQUARE)
            }
            Mouth.OPEN -> {
                canvas.part(cx - 8f, y - 5f, cx + 8f, y + 7f, color, line = 1f)
                fill(CREAM)
                canvas.drawRect(cx - 5f, y - 2f, cx + 5f, y + 4f, paint)
            }
            Mouth.GRIT -> {
                canvas.part(cx - 14f, y - 4f, cx + 14f, y + 5f, color, line = 1f)
                edge(1.2f, CREAM)
                for (d in floatArrayOf(-7f, 0f, 7f)) canvas.drawLine(cx + d, y - 4f, cx + d, y + 5f, paint)
                edge(1f, CREAM)
                canvas.drawLine(cx - 14f, y + .5f, cx + 14f, y + .5f, paint)
            }
            Mouth.WAVY -> {
                poly(cx - 14f, y + 2f, cx - 7f, y - 3f, cx, y + 2f, cx + 7f, y - 3f, cx + 14f, y + 2f, close = false)
                canvas.line(color, 4f)
            }
        }
    }

    private companion object {
        /** The engine drawing's extent in its own units, puffs' first stretch included. */
        const val X0 = 10f
        const val X1 = 390f
        const val Y0 = 0f
        const val Y1 = 176f
        const val PIVOT_X = 125f
        const val PIVOT_Y = 168f
        const val SQUARE = 11f
        const val BLINK = 3.5f
        const val ZZ = 2.4f
        const val LINE = 0xFF3B4352.toInt()
        const val CREAM = 0xFFF1E8D4.toInt()
        const val ORANGE = 0xFFE8772E.toInt()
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
