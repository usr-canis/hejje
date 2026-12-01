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
)

/**
 * Draws the compass, with the speed ring around it and the heading under it, as one block scaled
 * to fill the area the host makes available and centred in it both ways.
 */
internal class CarClusterRenderer(context: Context) {
    private val fonts = createFontFamilyResolver(context)
    private val scope = CanvasDrawScope()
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
        val pad = minOf(16f * density, area.width() * .03f, area.height() * .03f)
        area.inset(pad, pad)

        // Heights as fractions of the dial's diameter d: the ring 1 (plus half its stroke on each
        // side), a gap of .07, then the heading's capitals .085. The block is centred on the area.
        val stroke = .045f
        val blockHeight = 1 + stroke + .07f + .085f
        val d = minOf(area.width() * .92f / (1 + stroke), area.height() * .96f / blockHeight)
        val r = d / 2
        val top = area.centerY() - d * blockHeight / 2
        val cc = Offset(area.centerX(), top + d * stroke / 2 + r)

        scope.draw(Density(density), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(canvas), Size(width.toFloat(), height.toFloat())) {
            drawRect(Brush.verticalGradient(listOf(dash.panelTop, dash.panelBottom)))
            compass(dash, cc, r * .88f, f.turn, f.trace, f.here, m)
        }
        val ring = RectF(cc.x - r, cc.y - r, cc.x + r, cc.y + r)
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d * stroke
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

        if (f.heading.any(Char::isLetterOrDigit)) {
            paint.reset()
            paint.isAntiAlias = true
            paint.color = dash.text.toArgb()
            paint.textSize = d * .085f / .72f
            paint.letterSpacing = .06f
            paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            paint.fontFeatureSettings = "tnum"
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(f.heading, cc.x, top + d * blockHeight, paint)
        }
    }
}
