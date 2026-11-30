package com.canis.hejje.auto

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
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

/** One frame of the car dashboard canvas. */
internal class CarFrame(
    val turn: Float,
    val heading: String,
    val trace: TraceState,
    val here: RawPoint?,
    val dark: Boolean,
    val speed: Float = Float.NaN,
    val speedText: String = "–",
    val speedUnit: String = "km/h",
    val speedLabel: String = "SPEED",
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
        val dialHeight = if (stacked) area.height() * .55f else area.height()
        val r = minOf(dialWidth * .46f, dialHeight * .40f)
        val unit = minOf(if (stacked) area.width() / 380f else (area.width() - dialWidth) / 680f, area.height() / 440f)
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
        val right = RectF(
            if (stacked) area.left else area.left + dialWidth + pad,
            if (stacked) area.top + dialHeight + 8f * unit else area.top + 14f * unit,
            area.right,
            area.bottom - 10f * unit,
        )
        text(f.speedLabel, right.left, right.top + 14f * unit, 15f * unit, .70f * right.width(), false)
        chart.draw(canvas, right, f, dash, palette, unit)
    }
}
