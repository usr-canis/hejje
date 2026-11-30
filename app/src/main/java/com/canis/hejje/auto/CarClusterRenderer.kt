package com.canis.hejje.auto

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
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
import com.canis.hejje.domain.RawPoint
import com.canis.hejje.recording.TraceState
import com.canis.hejje.ui.theme.DarkPalette
import com.canis.hejje.ui.theme.LightPalette
import com.canis.hejje.ui.trips.DarkDash
import com.canis.hejje.ui.trips.LightDash
import com.canis.hejje.ui.trips.compass
import com.canis.hejje.ui.trips.drawDrumDigits
import com.canis.hejje.ui.trips.odometerPositions

/** One frame of the car's screen. [turn] and [odometer] are the animated, shown values. */
internal class CarFrame(
    val turn: Float,
    val heading: String,
    val trace: TraceState,
    val here: RawPoint?,
    val odometer: Float,
    val distanceUnit: String,
    /** Driving time as on a stopwatch ("18:42"), or "–" when not recording. */
    val elapsed: String,
    /** The small headings over the time and the odometer ("DRIVING TIME", "TRIP"). */
    val timeLabel: String,
    val tripLabel: String,
    val dark: Boolean,
    val speed: Float = Float.NaN,
    val speedText: String = "–",
    val speedUnit: String = "km/h",
    val speedLabel: String = "SPEED",
    val elevation: String = "–",
    val elevationLabel: String = "ELEVATION",
    val elapsedSeconds: Float = 0f,
    val speedSamples: List<SpeedSample> = emptyList(),
    val miles: Boolean = false,
)

/** Draws the car dashboard inside the area the host makes available. */
internal class CarClusterRenderer(context: Context) {
    private val fonts = createFontFamilyResolver(context)
    private val scope = CanvasDrawScope()
    private val chart = CarSpeedChart()
    private var measurer: TextMeasurer? = null
    private var measurerDensity = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(canvas: Canvas, width: Int, height: Int, visible: Rect, density: Float, f: CarFrame) {
        val dash = if (f.dark) DarkDash else LightDash
        val palette = if (f.dark) DarkPalette else LightPalette
        val m = measurer?.takeIf { measurerDensity == density }
            ?: TextMeasurer(fonts, Density(density), LayoutDirection.Ltr, cacheSize = 32).also {
                measurer = it
                measurerDensity = density
            }
        val area = RectF(visible)
        val pad = minOf(24f * density, area.width() * .035f, area.height() * .045f)
        area.inset(pad, pad)
        val stacked = area.width() < 1.35f * area.height()
        val dialWidth = if (stacked) area.width() else area.width() * .38f
        val dialHeight = if (stacked) area.height() * .48f else area.height()
        val r = minOf(dialWidth * .46f, dialHeight * .40f)
        val unit = minOf(if (stacked) area.width() / 530f else (area.width() - dialWidth) / 680f, area.height() / 440f)
        val cc = Offset(area.left + dialWidth / 2, area.top + dialHeight * .46f)
        scope.draw(Density(density), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(canvas), Size(width.toFloat(), height.toFloat())) {
            drawRect(Brush.verticalGradient(listOf(dash.panelTop, dash.panelBottom)))
            compass(dash, cc, r * .88f, f.turn, f.trace, f.here, m)
        }
        val ring = RectF(cc.x - r, cc.y - r, cc.x + r, cc.y + r)
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * .045f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = dash.track.toArgb()
        canvas.drawArc(ring, 135f, 270f, false, paint)
        if (f.speed.isFinite() && f.speed > 0f) {
            val fraction = (f.speed * 3.6f / 120f).coerceIn(0f, 1f)
            val stops = palette.speedRamp + listOf(palette.speedRamp.last(), palette.speedRamp.first(), palette.speedRamp.first())
            val colors = stops.map { it.toArgb() }.toIntArray()
            val shader = SweepGradient(cc.x, cc.y, colors, floatArrayOf(0f, .1875f, .375f, .5625f, .75f, .96f, .98f, 1f))
            val rotation = android.graphics.Matrix().apply { setRotate(135f, cc.x, cc.y) }
            shader.setLocalMatrix(rotation)
            paint.shader = shader
            canvas.drawArc(ring, 135f, 270f * fraction, false, paint)
        }
        fun text(value: String, x: Float, baseline: Float, size: Float, maxWidth: Float, bold: Boolean, centered: Boolean = false) {
            paint.reset()
            paint.isAntiAlias = true
            paint.color = (if (bold) dash.text else dash.muted).toArgb()
            paint.textSize = size
            if (!bold && !centered) paint.letterSpacing = .10f
            paint.typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
            paint.fontFeatureSettings = "tnum"
            val measured = paint.measureText(value)
            if (measured > maxWidth) paint.textSize *= maxWidth / measured
            paint.textAlign = if (centered) Paint.Align.CENTER else Paint.Align.LEFT
            canvas.drawText(value, x, baseline, paint)
        }
        val dialUnit = r / 200f
        text(f.heading, cc.x, cc.y + r + 28f * dialUnit, 23f * dialUnit, dialWidth, true, centered = true)
        text(f.speedText, cc.x, cc.y + r + 50f * dialUnit, 17f * dialUnit, dialWidth, false, centered = true)
        val right = RectF(if (stacked) area.left else area.left + dialWidth + pad, if (stacked) area.top + dialHeight else area.top + 14f * unit, area.right, area.bottom - 10f * unit)
        val w = right.width()
        val label = right.top + 17f * unit
        val baseline = right.top + 66f * unit
        val odometerX = right.left + .30f * w
        val elevationX = right.left + .78f * w
        text(f.timeLabel, right.left, label, 15f * unit, .27f * w, false)
        text(f.tripLabel, odometerX, label, 15f * unit, .45f * w, false)
        text(f.elevationLabel, elevationX, label, 15f * unit, .22f * w, false)
        text(f.elapsed, right.left, baseline, 43f * unit, .27f * w, true)
        text(f.elevation, elevationX, baseline, 36f * unit, .22f * w, true)
        odometer(canvas, odometerX, right.top + 25f * unit, minOf(64f * unit, .32f * w), f, dash)
        val chartTop = right.top + 106f * unit
        text(f.speedLabel, right.left, chartTop + 14f * unit, 15f * unit, .60f * w, false)
        chart.draw(canvas, RectF(right.left, chartTop, right.right, right.bottom), f, dash, palette, unit)
    }

    /** The trip odometer with its left edge at [left]. */
    private fun odometer(canvas: Canvas, left: Float, top: Float, height: Float, f: CarFrame, dash: com.canis.hejje.ui.trips.DashColors) {
        val whole = if (f.odometer >= 999f) 4 else 3
        val positions = odometerPositions(f.odometer, whole)
        val inner = height * 0.18f
        val drumH = height - inner * 2
        val drumW = drumH * 0.66f
        val gap = drumH * 0.08f
        val dotW = drumH * 0.22f
        paint.reset()
        paint.isAntiAlias = true
        paint.textSize = drumH * 0.3f
        paint.letterSpacing = 0.1f
        val unitW = paint.measureText(f.distanceUnit) + gap * 2
        val width = inner * 2 + whole * (drumW + gap) + dotW + drumW + unitW
        val window = RectF(left, top, left + width, top + height)
        val corner = height * 0.22f
        paint.color = dash.window.toArgb()
        canvas.drawRoundRect(window, corner, corner, paint)
        var x = window.left + inner
        val y = window.top + inner
        fun drum(position: Float, tenths: Boolean) {
            val d = RectF(x, y, x + drumW, y + drumH)
            val radius = drumW * 0.18f
            paint.shader = if (tenths) null else LinearGradient(
                d.left, 0f, d.right, 0f, intArrayOf(dash.drumDark.toArgb(), dash.drumLight.toArgb(), dash.drumDark.toArgb()), null, Shader.TileMode.CLAMP,
            )
            paint.color = dash.accent.toArgb()
            canvas.drawRoundRect(d, radius, radius, paint)
            paint.shader = LinearGradient(
                0f, d.top, 0f, d.bottom, intArrayOf(dash.drumShade.toArgb(), 0, dash.drumShine.toArgb(), 0, dash.drumShade.toArgb()),
                floatArrayOf(0f, 0.3f, 0.5f, 0.7f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(d, radius, radius, paint)
            paint.shader = null
            paint.color = if (tenths) android.graphics.Color.WHITE else dash.text.toArgb()
            paint.textAlign = Paint.Align.CENTER
            paint.letterSpacing = 0f
            paint.textSize = drumH * 0.62f
            paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            paint.fontFeatureSettings = "tnum"
            canvas.drawDrumDigits(d, position, paint, paint.textSize * 0.36f)
            x += drumW + gap
        }
        for (i in whole downTo 1) drum(positions[i], tenths = false)
        paint.color = dash.text.copy(alpha = 0.7f).toArgb()
        canvas.drawCircle(x + dotW / 2 - gap / 2, y + drumH - drumH * 0.12f, drumH * 0.05f, paint)
        x += dotW
        drum(positions[0], tenths = true)
        paint.color = dash.muted.toArgb()
        paint.textAlign = Paint.Align.LEFT
        paint.textSize = drumH * 0.3f
        paint.letterSpacing = 0.1f
        paint.typeface = Typeface.DEFAULT
        canvas.drawText(f.distanceUnit, x + gap, y + drumH - drumH * 0.08f, paint)
    }

}
