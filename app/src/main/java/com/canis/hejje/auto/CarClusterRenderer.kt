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
    /** "NE · 40°", or a dash while the direction is unknown (then nothing is written). */
    val heading: String,
    val trace: TraceState,
    val here: RawPoint?,
    val dark: Boolean,
    /** Speed in m/s for the coloured ring around the dial; NaN without a recent fix. */
    val speed: Float = Float.NaN,
    /** "47 km/h · 16:45" (speed and driving time) under the heading while recording, else empty. */
    val readout: String = "",
)

/**
 * Draws the compass, with the speed ring around it and the heading, speed and driving time under
 * it, as one block scaled
 * to fill the area the host makes available and centred in it both ways.
 */
internal class CarClusterRenderer(context: Context) {
    private val fonts = createFontFamilyResolver(context)
    private val scope = CanvasDrawScope()
    private var measurer: TextMeasurer? = null
    private var measurerDensity = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    private val ring = RectF()

    // The speed ring's colours depend only on where the dial sits and the theme: built once per change, not per frame.
    private var shader: SweepGradient? = null
    private var shaderX = Float.NaN
    private var shaderY = Float.NaN
    private var shaderDark: Boolean? = null

    private fun speedShader(x: Float, y: Float, dark: Boolean): SweepGradient {
        shader?.takeIf { x == shaderX && y == shaderY && dark == shaderDark }?.let { return it }
        val ramp = (if (dark) DarkPalette else LightPalette).speedRamp
        val colors = (ramp + listOf(ramp.last(), ramp.first(), ramp.first())).map { it.toArgb() }.toIntArray()
        return SweepGradient(x, y, colors, floatArrayOf(0f, .1875f, .375f, .5625f, .75f, .96f, .98f, 1f)).also {
            it.setLocalMatrix(android.graphics.Matrix().apply { setRotate(135f, x, y) })
            shader = it
            shaderX = x
            shaderY = y
            shaderDark = dark
        }
    }

    fun draw(canvas: Canvas, width: Int, height: Int, visible: Rect, density: Float, f: CarFrame) {
        val dash = if (f.dark) DarkDash else LightDash
        val m = measurer?.takeIf { measurerDensity == density }
            ?: TextMeasurer(fonts, Density(density), LayoutDirection.Ltr, cacheSize = 32).also {
                measurer = it
                measurerDensity = density
            }
        val area = RectF(visible)
        val pad = minOf(16f * density, area.width() * .03f, area.height() * .03f)
        area.inset(pad, pad)

        // Heights as fractions of the dial's diameter d: the ring 1 (plus half its stroke on each
        // side), a gap of .07, the heading's capitals .085, a gap of .06, then the readout's
        // digits .085. The block is centred on the area.
        val stroke = .045f
        val headingBase = 1 + stroke + .07f + .085f
        val blockHeight = headingBase + .06f + .085f
        val d = minOf(area.width() * .92f / (1 + stroke), area.height() * .96f / blockHeight)
        val r = d / 2
        val top = area.centerY() - d * blockHeight / 2
        val cc = Offset(area.centerX(), top + d * stroke / 2 + r)

        scope.draw(Density(density), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(canvas), Size(width.toFloat(), height.toFloat())) {
            drawRect(Brush.verticalGradient(listOf(dash.panelTop, dash.panelBottom)))
            compass(dash, cc, r * .88f, f.turn, f.trace, f.here, m)
        }
        ring.set(cc.x - r, cc.y - r, cc.x + r, cc.y + r)
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d * stroke
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = dash.track.toArgb()
        canvas.drawArc(ring, 135f, 270f, false, paint)
        if (f.speed.isFinite() && f.speed > 0f) {
            val fraction = (f.speed * 3.6f / 120f).coerceIn(0f, 1f)
            paint.shader = speedShader(cc.x, cc.y, f.dark)
            canvas.drawArc(ring, 135f, 270f * fraction, false, paint)
        }

        fun line(text: String, color: Int, baseline: Float) {
            paint.reset()
            paint.isAntiAlias = true
            paint.color = color
            paint.textSize = d * .085f / .72f
            paint.letterSpacing = .06f
            paint.typeface = bold
            paint.fontFeatureSettings = "tnum"
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(text, cc.x, baseline, paint)
        }
        if (f.heading.any(Char::isLetterOrDigit)) line(f.heading, dash.text.toArgb(), top + d * headingBase)
        if (f.readout.isNotEmpty()) line(f.readout, dash.accent.toArgb(), top + d * blockHeight)
    }
}
