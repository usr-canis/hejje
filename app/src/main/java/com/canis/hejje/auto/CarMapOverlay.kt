package com.canis.hejje.auto

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import androidx.core.graphics.toColorInt
import androidx.core.graphics.withRotation
import kotlin.math.abs

/** What the overlay shows over the car map; every text is ready to draw. */
internal data class OverlayState(
    val colors: SkinColors,
    /** The speed's number ("42"), or null while there is no speed to trust. */
    val speed: String? = null,
    val speedUnit: String = "km/h",
    /** "12.4 km · 24 min" while recording, or what is happening instead. */
    val line: String = "",
    /** An engine warning (check-engine lamp, overheating): the box gets an orange edge. */
    val warn: Boolean = false,
    val road: String? = null,
    val area: String? = null,
    /** False when the position is old: the arrow turns grey. */
    val puckFresh: Boolean = true,
    val attribution: String = "© OpenStreetMap",
    /** "▲ 912 m", the elevation. */
    val alt: String? = null,
)

/**
 * Drawn on top of the car map: the vehicle's arrow and one dock along the bottom, centred under it.
 * The dock has fixed zones that never move, whatever they show:
 *
 *     speed │ road            │     distance · time
 *           │ area            │           elevation
 *
 * Where the car leaves little width (its own turn card is beside the map), the drive goes on a row
 * of its own below. The map credit sits in the corner under the dock. Everything stays inside the
 * area the car leaves free ([visible]).
 */
internal class CarMapOverlay(context: Context) : View(context) {
    var state: OverlayState? = null
        set(value) { if (field != value) { field = value; invalidate() } }
    /** Where the vehicle is on screen, and which way it points (degrees clockwise from screen up); set every frame. */
    private var puck: PointF? = null
    private var puckAngle = 0f

    fun setPuck(at: PointF?, angle: Float) {
        val was = puck
        // Following, the arrow stays put on screen: nothing to redraw.
        val same = if (was == null || at == null) was == at else abs(was.x - at.x) < .25f && abs(was.y - at.y) < .25f
        if (same && abs(angle - puckAngle) < .2f) return
        puck = at; puckAngle = angle
        invalidate()
    }

    var visible: Rect? = null
        set(value) { field = value; invalidate() }
    /** Density of the car screen (dpi / 160). */
    var density = context.resources.displayMetrics.density

    /** Set by tests: the dock and its texts as drawn. */
    var record: MutableList<Drawn>? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawOn(canvas, width, height)
    }

    /** Draws everything on [canvas] of [w] × [h] (tests call this directly). */
    fun drawOn(canvas: Canvas, w: Int, h: Int) {
        val s = state ?: return
        val area = RectF(visible ?: Rect(0, 0, w, h))
        if (area.width() <= 0f || area.height() <= 0f) return
        val d = density
        val ink = if (s.colors.dark) Color.WHITE else INK
        val muted = if (s.colors.dark) 0xFFD3D8DE.toInt() else 0xFF454D56.toInt()
        val card = if (s.colors.dark) 0xFF1B2027.toInt() else Color.WHITE
        puck?.let { puck(canvas, it, s, d) }

        val box = dock(area, d)
        val wide = isWide(area, d)
        val k = box.height() / (if (wide) ROW_H else ROW_H + LINE_H)
        val pad = PAD * k
        val round = 16f * k
        shadow(canvas, box, round, d)
        fill.style = Paint.Style.FILL; fill.color = card
        canvas.drawRoundRect(box, round, round, fill)
        if (s.warn) {
            fill.style = Paint.Style.STROKE; fill.strokeWidth = 2.5f * d; fill.color = WARN
            canvas.drawRoundRect(box, round, round, fill)
        }
        record?.let { it += Drawn("dock", RectF(box), false) }
        val cy = box.top + ROW_H * k / 2f
        // Two lines, on the same baselines in every zone; one line alone sits in the middle.
        val first = cy - 6f * k
        val second = cy + 19f * k
        val alone = cy + ROAD * k * .36f

        fun put(t: String, x: Float, y: Float, room: Float, size: Float, strong: Boolean, right: Boolean = false): Float {
            if (t.isEmpty() || room <= 0f) return 0f
            text.typeface = if (strong) bold else Typeface.DEFAULT
            text.textSize = size * k; text.color = if (strong) ink else muted
            val shown = TextUtils.ellipsize(t, text, room, TextUtils.TruncateAt.END).toString()
            val w = text.measureText(shown)
            val at = if (right) x - w else x
            canvas.drawText(shown, at, y, text)
            record?.let { it += Drawn(shown, textBounds(text, shown, at, y), true, size * k) }
            return w
        }
        fun rule(x0: Float, y0: Float, x1: Float, y1: Float) {
            fill.style = Paint.Style.STROKE; fill.strokeWidth = d; fill.color = if (s.colors.dark) 0x33FFFFFF else 0x26000000
            canvas.drawLine(x0, y0, x1, y1, fill)
        }

        // Speed.
        val speedEnd = box.left + SPEED_W * k
        val speedY = cy + SPEED * k * .36f
        val speedW = put(s.speed ?: "–", box.left + pad, speedY, speedEnd - box.left - pad, SPEED, true)
        put(s.speedUnit, box.left + pad + speedW + 5f * k, speedY, speedEnd - box.left - pad - speedW - 5f * k, LINE, false)
        rule(speedEnd, box.top + pad, speedEnd, box.top + ROW_H * k - pad)

        // The drive.
        val more = s.alt.orEmpty()
        val driveStart = if (wide) box.right - DRIVE_W * k else box.right
        if (wide) {
            rule(driveStart, box.top + pad, driveStart, box.bottom - pad)
            val room = DRIVE_W * k - pad * 2
            put(s.line, box.right - pad, if (more.isEmpty()) alone else first, room, LINE, false, right = true)
            put(more, box.right - pad, second, room, LINE, false, right = true)
        } else {
            val top = box.top + ROW_H * k
            rule(box.left + pad, top, box.right - pad, top)
            val y = top + LINE_H * k / 2f + LINE * k * .36f
            val w = put(more, box.right - pad, y, box.width() / 2f - pad, LINE, false, right = true)
            put(s.line, box.left + pad, y, box.width() - pad * 3 - w, LINE, false)
        }

        // The road and the area.
        val x = speedEnd + pad
        val room = driveStart - pad - x
        val road = s.road
        val place = s.area
        if (road != null && place != null) {
            put(road, x, first, room, ROAD, true)
            put(place, x, second, room, LINE, false)
        } else {
            put(road ?: place.orEmpty(), x, alone, room, ROAD, true)
        }

        // Map credit, small in the corner under the dock.
        text.typeface = Typeface.DEFAULT; text.textSize = 10f * d; text.color = muted
        text.setShadowLayer(2f * d, 0f, 0f, if (s.colors.dark) Color.BLACK else Color.WHITE)
        canvas.drawText(s.attribution, box.right - text.measureText(s.attribution), area.bottom - 6f * d, text)
        text.clearShadowLayer()
    }

    /** The vehicle: an arrow in a soft halo, grey when the position is old. */
    private fun puck(canvas: Canvas, p: PointF, s: OverlayState, d: Float) {
        val r = 13f * d
        fill.style = Paint.Style.FILL
        fill.color = if (s.colors.dark) 0x40FFFFFF else 0x30000000
        canvas.drawCircle(p.x, p.y, r * 1.9f, fill)
        canvas.withRotation(puckAngle, p.x, p.y) {
            path.reset()
            path.moveTo(p.x, p.y - r * 1.25f)
            path.lineTo(p.x + r, p.y + r)
            path.lineTo(p.x, p.y + r * .45f)
            path.lineTo(p.x - r, p.y + r)
            path.close()
            fill.color = if (s.puckFresh) s.colors.route.toColorInt() else 0xFF8D96A3.toInt()
            drawPath(path, fill)
            fill.style = Paint.Style.STROKE; fill.strokeWidth = 2.5f * d; fill.strokeJoin = Paint.Join.ROUND
            fill.color = Color.WHITE
            drawPath(path, fill)
        }
        record?.let { it += Drawn("puck", RectF(p.x - r, p.y - r, p.x + r, p.y + r), false) }
    }

    private fun shadow(canvas: Canvas, r: RectF, radius: Float, d: Float) {
        fill.style = Paint.Style.FILL
        fill.color = 0x26000000
        canvas.drawRoundRect(r.left, r.top + 2f * d, r.right, r.bottom + 3f * d, radius, radius, fill)
    }

    companion object {
        private const val INK = 0xFF1E2226.toInt()
        private const val WARN = 0xFFE8772E.toInt()
        // All in dp.
        private const val MARGIN = 16f
        /** Under the dock, for the map credit. */
        private const val CREDIT_H = 20f
        private const val PAD = 16f
        private const val ROW_H = 76f
        private const val LINE_H = 40f
        private const val SPEED_W = 148f
        private const val DRIVE_W = 204f
        private const val MAX_W = 680f
        /** From this width the drive fits beside the road. */
        private const val WIDE_W = 540f
        private const val NARROW_MAX_W = 480f
        private const val MIN_W = 300f
        private const val SPEED = 42f
        private const val ROAD = 20f
        private const val LINE = 17f

        private fun isWide(area: RectF, d: Float) = area.width() / d - MARGIN * 2 >= WIDE_W

        /** Where the dock is in the free [area]: always centred at its bottom, its size set by the area alone. */
        fun dock(area: RectF, d: Float): RectF {
            val wide = isWide(area, d)
            val room = area.width() / d - MARGIN * 2
            val h = if (wide) ROW_H else ROW_H + LINE_H
            val fit = minOf(1f, room / MIN_W, (area.height() / d - CREDIT_H - MARGIN) / h).coerceAtLeast(.1f)
            val w = minOf(room, if (wide) MAX_W else NARROW_MAX_W)
            val bottom = area.bottom - CREDIT_H * d
            return RectF(area.centerX() - w * d / 2f, bottom - h * fit * d, area.centerX() + w * d / 2f, bottom)
        }
    }
}

/** What was drawn where (tests check that it fits). */
internal class Drawn(val what: String, val rect: RectF, val text: Boolean, val size: Float = 0f)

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
