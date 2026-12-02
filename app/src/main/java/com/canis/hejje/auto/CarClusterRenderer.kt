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
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import com.canis.hejje.domain.RawPoint
import com.canis.hejje.recording.TraceState
import com.canis.hejje.ui.trips.DarkDash
import com.canis.hejje.ui.trips.DashColors
import com.canis.hejje.ui.trips.LightDash
import com.canis.hejje.ui.trips.compass
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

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
        // The engine's whole drawing (pulley to tail pipe, haze to mounts) inside.
        val engineBottom = if (!e.live && f.waiting.isNotEmpty()) bottom - waitingSize * 2f else bottom
        val n = f.cylinders.coerceIn(EngineMotion.MIN_CYLINDERS, EngineMotion.MAX_CYLINDERS)
        val half = EngineMotion.halfWidth(n)
        val wide = EngineMotion.halfWidth(maxOf(n, 4)) * 2f + LEFT + RIGHT
        val sc = minOf(area.width() * .94f / wide, (engineBottom - top) / (TOP + BOTTOM)).coerceAtLeast(0.05f)
        val cx = area.centerX() - ((RIGHT - LEFT) / 2f) * sc
        val cy = (top + engineBottom) / 2f + ((TOP - BOTTOM) / 2f) * sc
        record?.let { it += Drawn("engine", RectF(cx - (half + LEFT) * sc, cy - TOP * sc, cx + (half + RIGHT) * sc, cy + BOTTOM * sc), false) }
        // Puffs drift right: keep everything inside the area the host left free.
        canvas.withClip(area) { engine(canvas, cx, cy, sc, n, half, e, f.dark) }
        if (!e.live && f.waiting.isNotEmpty()) waitingText(canvas, area, bottom, waitingSize, f, dash)
    }

    private fun waitingText(canvas: Canvas, area: RectF, bottom: Float, size: Float, f: CarFrame, dash: DashColors) {
        text(dash.muted.toArgb(), size, Paint.Align.CENTER, .01f)
        paint.typeface = Typeface.DEFAULT
        paint.textSize = fit(f.waiting, size, area.width())
        drawText(canvas, f.waiting, area.centerX(), bottom - size * .4f)
    }

    private class Colors(
        val body: Int, val bodyDark: Int, val cavity: Int, val bore: Int, val piston: Int, val pistonDark: Int,
        val rod: Int, val crank: Int, val head: Int, val cover: Int, val coverDark: Int, val plug: Int, val boot: Int,
        val pulley: Int, val spoke: Int, val belt: Int, val rubber: Int, val mountBase: Int, val shadow: Int, val pipe: Int, val pipeEnd: Int,
    )

    private fun colors(coolant: Float, dark: Boolean): Colors {
        val cold = if (coolant.isNaN()) 0f else ((60f - coolant) / 25f).coerceIn(0f, 1f)
        val hot = if (coolant.isNaN()) 0f else ((coolant - 102f) / 10f).coerceIn(0f, 1f)
        val base = if (dark) 0xFF646D7A.toInt() else 0xFF7D8693.toInt()
        val baseDark = if (dark) 0xFF3E444E.toInt() else 0xFF5A626E.toInt()
        val body = if (cold > 0f) ColorUtils.blendARGB(base, 0xFF5A7FA6.toInt(), cold * .8f) else ColorUtils.blendARGB(base, 0xFFB2443A.toInt(), hot * .75f)
        val bodyDark = if (cold > 0f) ColorUtils.blendARGB(baseDark, 0xFF34506F.toInt(), cold * .8f) else ColorUtils.blendARGB(baseDark, 0xFF6E2620.toInt(), hot * .75f)
        return Colors(
            body = body, bodyDark = bodyDark,
            cavity = if (dark) 0xFF16181C.toInt() else 0xFF2A2E35.toInt(), bore = if (dark) 0xFF1D2026.toInt() else 0xFF323741.toInt(),
            piston = 0xFFD6DBE2.toInt(), pistonDark = 0xFF9DA5B0.toInt(), rod = 0xFFA9B1BC.toInt(), crank = 0xFF8B94A1.toInt(),
            head = if (dark) 0xFF545C68.toInt() else 0xFF6B7480.toInt(), cover = 0xFFE8722B.toInt(), coverDark = 0xFFB84F14.toInt(),
            plug = 0xFFE9ECEF.toInt(), boot = if (dark) 0xFF59606B.toInt() else 0xFF3A3F47.toInt(),
            pulley = 0xFF3A3F47.toInt(), spoke = if (dark) 0xFF8B94A1.toInt() else 0xFFC4CAD2.toInt(), belt = 0xFF121417.toInt(),
            rubber = 0xFF1B1D21.toInt(), mountBase = if (dark) 0xFF3A3F47.toInt() else 0xFF9AA1AB.toInt(),
            shadow = if (dark) 0x73000000 else 0x2E000000, pipe = if (dark) 0xFF7A6F66.toInt() else 0xFF8C7F75.toInt(),
            pipeEnd = if (dark) 0xFF2A2522.toInt() else 0xFF5D534C.toInt(),
        )
    }

    private fun fill(color: Int) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.color = color
    }

    private fun stroke(color: Int, width: Float) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = color
    }

    private fun Canvas.round(l: Float, t: Float, r: Float, b: Float, radius: Float) {
        rect.set(l, t, r, b)
        drawRoundRect(rect, radius, radius, paint)
    }

    /**
     * The engine in drawing units: 64 per cylinder, the crank axis at 0, pistons above it, the
     * valve cover's top at -138, mounts down to 80. Drawn as a side cut-away so every piston shows.
     */
    private fun engine(canvas: Canvas, cx: Float, cy: Float, sc: Float, n: Int, half: Float, e: EngineMotion, dark: Boolean) {
        val c = colors(if (e.live) e.coolant else Float.NaN, dark)
        val faded = !e.live
        if (faded) canvas.saveLayer(null, gray) else canvas.save()
        val r = 15f
        val l = 50f
        val firing = EngineMotion.firing(n)
        fun xi(i: Int) = -half + 20f + 32f + i * 64f

        // The mounts' brackets and the shadow stay put; everything else shakes.
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(sc, sc)
        fill(c.shadow)
        rect.set(-half - 26f, 76f, half + 26f, 92f)
        canvas.drawOval(rect, paint)
        fill(c.mountBase)
        for (mx in floatArrayOf(-half + 34f, half - 34f)) canvas.round(mx - 18f, 68f, mx + 18f, 80f, 3f)
        // Exhaust puffs drift from the tail pipe.
        for (p in e.puffs) {
            val a = ((1f - p.life / EngineMotion.PUFF_LIFE) * .5f).coerceIn(0f, 1f)
            val rgb = if (p.heavy) (if (dark) 0x787C84 else 0x5A5E64) else (if (dark) 0xCDD2DA else 0x969CA4)
            fill(((a * 255).toInt() shl 24) or rgb)
            canvas.drawCircle(p.x, p.y, p.r, paint)
        }
        canvas.restore()

        val t = e.clock
        val dx = e.shake * (.6f * sin(t * 2f * PI.toFloat() * 13f) + .4f * sin(t * 2f * PI.toFloat() * 21f + 1.3f))
        val dy = e.shake * .7f * sin(t * 2f * PI.toFloat() * 17f + .4f)
        val rot = e.shake * .086f * sin(t * 2f * PI.toFloat() * 9f)
        canvas.save()
        canvas.translate(cx + dx * sc, cy + dy * sc)
        canvas.rotate(rot)
        canvas.scale(sc, sc)

        fill(c.rubber)
        for (mx in floatArrayOf(-half + 34f, half - 34f)) canvas.round(mx - 11f, 56f, mx + 11f, 69f, 3f)

        // Exhaust manifold, behind the block.
        stroke(c.pipe, 13f)
        path.reset()
        path.moveTo(half - 12f, -100f)
        path.cubicTo(half + 28f, -100f, half + 44f, -78f, half + 44f, -40f)
        path.lineTo(half + 44f, 18f)
        path.quadTo(half + 44f, 34f, half + 62f, 34f)
        path.lineTo(half + 80f, 34f)
        canvas.drawPath(path, paint)
        fill(c.pipeEnd)
        rect.set(half + 78.5f, 27f, half + 85.5f, 41f)
        canvas.drawOval(rect, paint)

        // Alternator and the belt, its links running with the crank.
        val fx = -half - 26f
        val ax = -half - 20f
        val ay = -76f
        fill(c.head)
        canvas.round(ax - 17f, ay - 16f, ax + 13f, ay + 16f, 9f)
        stroke(c.belt, 4.5f)
        paint.strokeCap = Paint.Cap.BUTT
        paint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(7f, 5f), EngineMotion.mod(e.theta * .35f, 12f))
        canvas.drawLine(fx - 22f, 0f, ax - 11f, ay, paint)
        canvas.drawLine(fx + 22f, 0f, ax + 11f, ay, paint)

        // Block, crankcase and oil pan.
        fill(c.body)
        paint.shader = LinearGradient(0f, -92f, 0f, 40f, c.body, c.bodyDark, Shader.TileMode.CLAMP)
        canvas.round(-half, -92f, half, 8f, 10f)
        path.reset()
        path.moveTo(-half, 0f); path.lineTo(half, 0f); path.lineTo(half - 14f, 42f); path.lineTo(-half + 14f, 42f); path.close()
        canvas.drawPath(path, paint)
        fill(c.bodyDark)
        canvas.round(-half + 14f, 38f, half - 14f, 59f, 8f)
        fill(0x14FFFFFF)
        canvas.round(-half + 4f, -88f, half - 4f, -82f, 3f)

        // Cut-away: the crank chamber and the bores.
        fill(c.cavity)
        canvas.round(-half + 12f, -26f, half - 12f, 24f, 10f)
        fill(c.bore)
        for (i in 0 until n) canvas.round(xi(i) - 24f, -90f, xi(i) + 24f, -14f, 4f)
        stroke(c.crank, 6f)
        canvas.drawLine(-half + 14f, 0f, half - 14f, 0f, paint)

        val flashes = FloatArray(n)
        for (i in 0 until n) {
            val x = xi(i)
            val a = (e.theta - EngineMotion.mod(firing[i], 360f)) * (PI.toFloat() / 180f)
            val sa = sin(a)
            val ca = cos(a)
            val pin = -(r * ca + sqrt(l * l - (r * sa) * (r * sa)))
            val cpx = x + r * sa
            val cpy = -r * ca
            val fl = e.flash(i, n)
            flashes[i] = fl
            if (fl > .01f) {
                // Burning mixture above the piston: bright at the top, orange lower down.
                val bottom = pin - 16f
                paint.reset()
                paint.shader = LinearGradient(0f, -90f, 0f, bottom, (((.95f * fl) * 255).toInt() shl 24) or 0xFFD68C,
                    (((.55f * fl) * 255).toInt() shl 24) or 0xF06E28, Shader.TileMode.CLAMP)
                canvas.drawRect(x - 24f, -90f, x + 24f, bottom, paint)
            }
            // Counterweight opposite the crank pin, the throw, the rod, the piston.
            val opposite = Math.toDegrees(atan2(-ca, sa).toDouble()).toFloat() + 180f
            fill(c.crank)
            rect.set(x - 15f, -15f, x + 15f, 15f)
            canvas.drawArc(rect, opposite - 60f, 120f, true, paint)
            stroke(c.crank, 9f)
            canvas.drawLine(x, 0f, cpx, cpy, paint)
            stroke(c.rod, 7f)
            canvas.drawLine(cpx, cpy, x, pin, paint)
            fill(c.rod)
            canvas.drawCircle(cpx, cpy, 6f, paint)
            paint.shader = LinearGradient(x - 22f, 0f, x + 22f, 0f, intArrayOf(c.pistonDark, c.piston, c.pistonDark), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
            canvas.round(x - 22f, pin - 16f, x + 22f, pin + 12f, 3f)
            stroke(0x59000000, 1.5f)
            canvas.drawLine(x - 22f, pin - 11f, x + 22f, pin - 11f, paint)
            canvas.drawLine(x - 22f, pin - 7f, x + 22f, pin - 7f, paint)
            fill(c.crank)
            canvas.drawCircle(x, pin, 3.2f, paint)
            fill(c.bodyDark)
            canvas.drawCircle(x, 0f, 4f, paint)
        }

        // Head, valve cover, spark plugs.
        fill(c.head)
        canvas.round(-half - 4f, -112f, half + 4f, -89f, 4f)
        fill(c.cover)
        paint.shader = LinearGradient(0f, -138f, 0f, -110f, c.cover, c.coverDark, Shader.TileMode.CLAMP)
        canvas.round(-half + 4f, -138f, half - 4f, -110f, 11f)
        stroke(0x38FFFFFF, 2f)
        var rib = -half + 22f
        while (rib < half - 16f) { canvas.drawLine(rib, -131f, rib, -117f, paint); rib += 12f }
        for (i in 0 until n) {
            val x = xi(i)
            fill(c.boot)
            canvas.round(x - 6f, -152f, x + 6f, -134f, 3f)
            fill(c.plug)
            canvas.round(x - 3f, -158f, x + 3f, -151f, 2f)
            val fl = flashes[i]
            if (fl > .05f) {
                fill(((fl * .7f * 255).toInt() shl 24) or 0xFFE6AA)
                canvas.drawCircle(x, -158f, 7f + 6f * fl, paint)
            }
        }

        // Crank pulley and alternator pulley, turning.
        fun pulley(px: Float, py: Float, radius: Float, spin: Float) {
            fill(c.pulley)
            canvas.drawCircle(px, py, radius, paint)
            stroke(c.spoke, 2.5f)
            for (j in 0 until 3) {
                val s = spin + j * 2f * PI.toFloat() / 3f
                canvas.drawLine(px, py, px + cos(s) * radius * .75f, py + sin(s) * radius * .75f, paint)
            }
            fill(c.spoke)
            canvas.drawCircle(px, py, radius * .22f, paint)
        }
        val spin = e.theta * (PI.toFloat() / 180f)
        pulley(fx, 0f, 22f, spin)
        pulley(ax, ay, 11f, spin * 2.3f)

        // Heat haze over an overheating engine.
        if (e.live && !e.coolant.isNaN() && e.coolant > 104f) {
            stroke(0x59FF8C6E, 2.5f)
            for (j in -1..1) {
                val x0 = j * half * .5f
                val rise = EngineMotion.mod(t * 22f + j * 13f, 30f)
                path.reset()
                var y = 0f
                while (y <= 34f) {
                    val px = x0 + sin((y + t * 40f) / 6f) * 4f
                    val py = -170f - y - rise
                    if (y == 0f) path.moveTo(px, py) else path.lineTo(px, py)
                    y += 2f
                }
                canvas.drawPath(path, paint)
            }
        }
        canvas.restore()
        canvas.restore()
    }

    private companion object {
        /** The drawing's reach beyond the block: pulley on the left, tail pipe and puffs on the right, haze above, mounts below. */
        const val LEFT = 50f
        const val RIGHT = 110f
        const val TOP = 180f
        const val BOTTOM = 92f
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
