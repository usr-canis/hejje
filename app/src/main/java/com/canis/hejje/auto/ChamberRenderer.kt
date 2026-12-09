package com.canis.hejje.auto

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.withClip
import androidx.core.graphics.withRotation
import com.canis.hejje.R
import com.canis.hejje.obd.FuelLoop
import com.canis.hejje.ui.trips.DashColors
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Draws the combustion chamber panel: the cylinder cut open with the intake runner and its
 * injector, the exhaust runner with the first oxygen sensor (its tip coloured by what it reads),
 * and beside it what the car reports: air : fuel and the fuel system's state. Every figure comes
 * from [ChamberReading]; approximate ones carry "≈", estimates a small "est.", and anything the car
 * does not report is left out.
 */
internal class ChamberRenderer(private val context: Context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()
    private val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val ink = android.graphics.Rect()

    /** Set by tests: everything drawn is listed here. */
    var record: MutableList<Drawn>? = null

    private fun put(canvas: Canvas, s: String, x: Float, y: Float) {
        canvas.drawText(s, x, y, paint)
        record?.let { it += Drawn(s, textBounds(paint, s, x, y, ink), true, paint.textSize) }
    }

    /** Records a solid part of the scene, given in drawing units around ([cx], [cy]) at scale [sc]. */
    private fun solid(what: String, cx: Float, cy: Float, sc: Float, l: Float, t: Float, r: Float, b: Float) {
        record?.let { it += Drawn(what, RectF(cx + l * sc, cy + t * sc, cx + r * sc, cy + b * sc), false) }
    }

    private fun fill(color: Int) {
        paint.reset(); paint.isAntiAlias = true; paint.style = Paint.Style.FILL; paint.color = color
    }

    private fun stroke(color: Int, width: Float) {
        paint.reset(); paint.isAntiAlias = true; paint.style = Paint.Style.STROKE; paint.strokeWidth = width
        paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND; paint.color = color
    }

    private fun Canvas.round(l: Float, t: Float, r: Float, b: Float, radius: Float) {
        rect.set(l, t, r, b); drawRoundRect(rect, radius, radius, paint)
    }

    private fun text(color: Int, size: Float, face: Typeface = medium, spacing: Float = 0f) {
        paint.reset(); paint.isAntiAlias = true; paint.color = color; paint.textSize = size
        paint.typeface = face; paint.letterSpacing = spacing; paint.textAlign = Paint.Align.LEFT
        paint.fontFeatureSettings = "tnum"
    }

    private fun label(canvas: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, maxWidth: Float = Float.MAX_VALUE) {
        val t = s.uppercase(Locale.getDefault())
        text(color, size, bold, .14f)
        val w = paint.measureText(t)
        if (w > maxWidth) paint.textSize = size * maxWidth / w
        put(canvas, t, x, y)
    }

    /** "≈ 8.4 mg" or "27.0 mg" + small " est.", by how sure the figure is. Returns the width drawn. */
    private fun figure(canvas: Canvas, value: String, sure: ChamberReading.Sure, x: Float, y: Float, size0: Float, color: Int, sub: Int, maxWidth: Float = Float.MAX_VALUE): Float {
        val main = if (sure == ChamberReading.Sure.APPROX) "≈ $value" else value
        // Shrink the figure and its "est." together until both fit.
        var size = size0
        text(color, size, bold)
        val est0 = if (sure == ChamberReading.Sure.EST) " " + context.getString(R.string.chamber_est) else ""
        val whole = paint.measureText(main) + paint.measureText(est0) * EST
        if (whole > maxWidth) size *= maxWidth / whole
        text(color, size, bold)
        put(canvas, main, x, y)
        var w = paint.measureText(main)
        if (sure == ChamberReading.Sure.EST) {
            text(sub, size * EST)
            val est = " " + context.getString(R.string.chamber_est)
            put(canvas, est, x + w, y)
            w += paint.measureText(est)
        }
        return w
    }

    private fun o2Color(v: Float) = when {
        v > ChamberReading.RICH_V -> RICH
        v < ChamberReading.LEAN_V -> LEAN
        else -> IDEAL
    }

    private fun statusText(r: ChamberReading): String = context.getString(
        when {
            r.fuelCut -> R.string.chamber_status_cut
            r.loop == FuelLoop.CLOSED -> R.string.chamber_status_closed
            r.loop == FuelLoop.CLOSED_FAULT -> R.string.chamber_status_closed_fault
            r.loop == FuelLoop.WARMING -> R.string.chamber_status_warming
            r.loop == FuelLoop.LOAD_OR_DECEL -> R.string.chamber_status_load
            r.loop == FuelLoop.OPEN_FAULT -> R.string.chamber_status_open_fault
            else -> R.string.chamber_status_unknown
        },
    )

    /** Draws into [box] (the area between the heading and the driving time). */
    fun draw(canvas: Canvas, box: RectF, density: Float, m: ChamberMotion, r: ChamberReading?, dark: Boolean, dash: DashColors) {
        val l = layout(box, density)
        canvas.withClip(box) { inside(canvas, box, m, r, dark, dash, l) }
    }

    private fun inside(canvas: Canvas, box: RectF, m: ChamberMotion, r: ChamberReading?, dark: Boolean, dash: DashColors, l: Layout) {
        val textC = dash.text.toArgb()
        val muted = dash.muted.toArgb()
        val faint = if (dark) 0xFF6D7480.toInt() else 0xFF8A919C.toInt()
        val (t, colW, sc, cx, cy, ts) = l
        scene(canvas, cx, cy, sc, m, dark, if (m.live && r != null) r.o2Pre else Float.NaN)

        val live = m.live && r != null
        // Under the scene: fuel per squirt by the injector; under the cylinder, rpm and how much slower.
        val lx = cx + TEXT_L * sc
        val ly = cy - 146f * sc
        // Under the intake runner, from the drawing's left edge to just short of the cylinder wall (x -80).
        val lw = (cx - 86f * sc) - lx
        label(canvas, context.getString(R.string.chamber_injector), lx, ly, 15f * ts, faint, lw)
        if (live) {
            val mg = r!!.mgPerSquirt
            if (r.fuelCut || mg == 0f) {
                text(textC, 17f * ts, bold); put(canvas, fit(context.getString(R.string.chamber_off), lw), lx, ly + 24f * ts)
                text(faint, 13f * ts); put(canvas, fit(context.getString(R.string.chamber_no_squirts), lw), lx, ly + 42f * ts)
            } else if (!mg.isNaN()) {
                figure(canvas, context.getString(R.string.chamber_mg, fmt1(mg)), r.fuelSure, lx, ly + 24f * ts, 17f * ts, textC, muted, lw)
                text(faint, 13f * ts); put(canvas, fit(context.getString(R.string.chamber_per_squirt), lw), lx, ly + 42f * ts)
            }
            text(faint, 14f * ts); paint.textAlign = Paint.Align.CENTER
            put(canvas, fit(context.getString(R.string.chamber_slowed, ((m.rpm / 10f).roundToInt() * 10), ChamberMotion.slowedBy(m.rpm).roundToInt()), 400f * sc), cx, cy + 84f * sc)
        }

        // Right column: air : fuel and the fuel system's state.
        val rx = box.right - colW
        val rw = colW - 6f * t
        // The column's 142 units, centred down the box.
        val top0 = box.top + (box.height() - COL_H * t) / 2f
        val u = t
        label(canvas, context.getString(R.string.chamber_air_fuel), rx, top0 + 36f * u, 15f * u, faint, rw)
        if (!live) return
        r!!
        val (big, small, sub) = when (val ratio = r.ratio()) {
            is ChamberReading.Ratio.Reported -> Triple(fmt1(ratio.afr), " : 1", context.getString(if (ratio.measured) R.string.chamber_sub_measured else R.string.chamber_sub_target))
            is ChamberReading.Ratio.Held -> Triple("≈ " + fmt1(ratio.afr), " : 1", context.getString(R.string.chamber_sub_held))
            is ChamberReading.Ratio.SensorSays -> Triple(context.getString(if (ratio.rich) R.string.chamber_rich else R.string.chamber_lean), "", context.getString(R.string.chamber_sub_sensor))
            ChamberReading.Ratio.FuelCut -> Triple(context.getString(R.string.chamber_fuel_cut), "", context.getString(R.string.chamber_sub_cut))
            ChamberReading.Ratio.Unknown -> Triple(context.getString(R.string.chamber_not_reported), "", context.getString(R.string.chamber_sub_unknown))
        }
        var size = 48f * u
        text(textC, size, bold)
        while (paint.measureText(big + small) > rw && size > 20f * u) { size -= 2f * u; paint.textSize = size }
        text(if (r.fuelCut) LEAN else textC, size, bold)
        put(canvas, big, rx, top0 + 88f * u)
        val bw = paint.measureText(big)
        text(muted, size * .5f); put(canvas, small, rx + bw, top0 + 88f * u)
        text(faint, 13f * u); put(canvas, fit(sub, rw), rx, top0 + 108f * u)
        text(textC, 16f * u, bold); put(canvas, fit(statusText(r), rw), rx, top0 + 132f * u)
    }

    /** Where things go in [box]: the column's text unit and width, the drawing's scale and centre, its text unit. */
    private data class Layout(val t: Float, val colW: Float, val sc: Float, val cx: Float, val cy: Float, val ts: Float)

    private fun layout(box: RectF, density: Float): Layout {
        // Text never smaller than about 9.5 dp where the box allows: the figures get their own unit t
        // (the smallest text is 13 t), and the column takes the width it needs; the drawing fills the rest.
        val u0 = minOf(box.height() / 420f, box.width() / 654f)
        val t = maxOf(u0, 9.5f * density / 13f).coerceAtMost(minOf(box.height() / COL_H, box.width() * .5f / COL_W))
        val colW = COL_W * t
        val sw = box.width() - colW - 10f * t
        // The drawing's reach in its own units: wire to exhaust pipe across, injector top to the rpm note down.
        val sc = minOf(sw / (SCENE_R - SCENE_L), box.height() / (SCENE_B - SCENE_T)).coerceAtLeast(.01f)
        val cx = box.left + (sw - (SCENE_R - SCENE_L) * sc) / 2f - SCENE_L * sc
        val cy = box.top + (box.height() - (SCENE_B - SCENE_T) * sc) / 2f - SCENE_T * sc
        // Text beside the drawing: as large as the room under the intake runner allows.
        val ts = maxOf(sc / .9f, 9.5f * density / 13f).coerceAtMost(2f * sc)
        return Layout(t, colW, sc, cx, cy, ts)
    }

    /**
     * Whether the chamber's smallest text would be at least [MIN_DP] in [box]: the column's 13-unit
     * lines, and the "est." after the widest fuel-per-squirt figure once it has shrunk to fit beside
     * the cylinder. Where not, the car screen shows the engine instead.
     */
    fun fits(box: RectF, density: Float): Boolean {
        val l = layout(box, density)
        val min = MIN_DP * density
        if (13f * l.t < min || 13f * l.ts < min) return false
        val lw = (-86f - TEXT_L) * l.sc
        text(0, 17f * l.ts, bold)
        val whole = paint.measureText("≈ 88.8 mg") + paint.measureText(" " + context.getString(R.string.chamber_est)) * EST
        val shrink = minOf(1f, lw / whole)
        return 17f * l.ts * shrink * EST >= min
    }

    private fun fit(s: String, width: Float): String {
        if (paint.measureText(s) <= width) return s
        var t = s
        while (t.length > 1 && paint.measureText("$t…") > width) t = t.dropLast(1)
        return "$t…"
    }

    private fun fmt1(v: Float) = String.format(Locale.getDefault(), "%.1f", v)

    /** The cut-away in drawing units around ([cx], [cy]) at scale [sc]. */
    private fun scene(canvas: Canvas, cx: Float, cy: Float, sc: Float, m: ChamberMotion, dark: Boolean, o2: Float) {
        if (record != null) {
            solid("intake runner", cx, cy, sc, -204f, -230f, -82f, -170f)
            solid("head", cx, cy, sc, -92f, -230f, 92f, -168f)
            solid("exhaust runner", cx, cy, sc, 82f, -230f, 202f, -170f)
            solid("cylinder", cx, cy, sc, -80f, -168f, 80f, -48f)
            solid("crankcase", cx, cy, sc, -96f, -48f, 96f, 60f)
            solid("spark plug", cx, cy, sc, -9f, -268f, 9f, -224f)
            solid("o2 sensor", cx, cy, sc, O2X - 9f, -252f, O2X + 9f, -200f)
            // The injector's outline, rotated: the box around its corners and its wire.
            val a = ChamberMotion.INJECTOR_ANGLE - PI.toFloat() / 2f
            val xs = ArrayList<Float>()
            val ys = ArrayList<Float>()
            for ((px, py) in listOf(-24f to 2f, 24f to 2f, -24f to -146f, 24f to -146f, -26f to -176f)) {
                val qx = px * 1.05f
                val qy = py * 1.05f
                xs += ChamberMotion.INJECTOR_X + qx * cos(a) - qy * sin(a)
                ys += ChamberMotion.INJECTOR_Y + qx * sin(a) + qy * cos(a)
            }
            solid("injector", cx, cy, sc, xs.min(), ys.min(), xs.max(), ys.max())
        }
        val metal = if (dark) 0xFF5B6370.toInt() else 0xFF8A929E.toInt()
        val inside = if (dark) 0xFF171A1F.toInt() else 0xFF2B3038.toInt()
        val valveC = if (dark) 0xFFC9CED6.toInt() else 0xFFE9ECEF.toInt()
        val a = m.theta * (PI.toFloat() / 180f)
        val r = 24f
        val l = 70f
        val crankY = 8f
        val pistonTop = crankY - (r * cos(a) + sqrt(l * l - (r * sin(a)) * (r * sin(a)))) - 66f
        val valve = if (m.live) m.intakeValve else 0f
        val exValve = if (m.live) m.exhaustValve else 0f
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(sc, sc)

        // Crankcase, bore, head, runners.
        fill(if (dark) 0x0DFFFFFF else 0x0F000000); canvas.round(-96f, -48f, 96f, 60f, 22f)
        fill(metal); canvas.drawRect(-80f, -168f, -66f, -48f, paint); canvas.drawRect(66f, -168f, 80f, -48f, paint)
        fill(inside); canvas.drawRect(-66f, -168f, 66f, -48f, paint)
        fill(metal); canvas.round(-92f, -230f, 92f, -168f, 8f)
        canvas.round(-204f, -230f, -82f, -170f, 10f); canvas.round(82f, -230f, 202f, -170f, 10f)
        fill(inside)
        canvas.drawRect(-204f, -218f, -46f, -182f, paint); canvas.drawRect(46f, -218f, 202f, -182f, paint)
        canvas.drawRect(-56f, -186f, -20f, -166f, paint); canvas.drawRect(20f, -186f, 56f, -166f, paint)
        // Valves.
        for ((vx, o) in listOf(-38f to valve, 38f to exValve)) {
            val vy = -168f + o * 16f
            stroke(valveC, 4f); canvas.drawLine(vx, -246f, vx, vy, paint)
            stroke(valveC, 5f); canvas.drawLine(vx - 17f, vy, vx + 17f, vy, paint)
        }
        // Spark plug.
        fill(0xFFE9ECEF.toInt()); canvas.round(-5f, -258f, 5f, -224f, 2f)
        fill(if (dark) 0xFF3D434D.toInt() else 0xFF6B7480.toInt()); canvas.round(-9f, -268f, 9f, -256f, 3f)

        // Intake runner: air streaks and petrol.
        canvas.save()
        path.reset(); path.addRect(-204f, -218f, -32f, -182f, Path.Direction.CW); path.addRect(-56f, -186f, -20f, -166f, Path.Direction.CW)
        canvas.clipPath(path)
        stroke(AIR, 2.4f)
        for (p in m.air) canvas.drawLine(p.x - 9f, p.y, p.x, p.y, paint)
        fill(FUEL)
        for (p in m.fuel) canvas.drawCircle(p.x, p.y, p.r, paint)
        canvas.restore()
        // Exhaust runner: burnt gas (grey), or plain air (blue) when nothing burnt.
        canvas.save()
        canvas.clipRect(20f, -218f, 202f, -182f)
        for (g in m.gas) {
            stroke(if (!g.fuel) AIR else if (dark) 0x8CC8CCD4.toInt() else 0x997E868E.toInt(), 2.4f)
            canvas.drawLine(g.x - 10f, g.y, g.x, g.y, paint)
        }
        canvas.restore()
        // The oxygen sensor in the exhaust runner.
        fill(if (dark) 0xFF8B94A1.toInt() else 0xFF6B7480.toInt()); canvas.round(O2X - 9f, -252f, O2X + 9f, -226f, 3f)
        fill(valveC); canvas.round(O2X - 4f, -226f, O2X + 4f, -210f, 2f)
        // Its tip shows what it reads: rich, switching around ideal, or lean.
        if (!o2.isNaN()) { fill(o2Color(o2)); canvas.drawCircle(O2X, -206f, 6f, paint) }

        // The charge, and the burn.
        canvas.save()
        canvas.clipRect(-66f, -168f, 66f, maxOf(-164f, pistonTop))
        for (p in m.charge) {
            fill(if (p.fuel) FUEL else AIR)
            canvas.drawCircle(p.x, minOf(p.y, pistonTop - 4f), if (p.fuel) 3.8f else 3f, paint)
        }
        if (m.live && m.flash > 0f) {
            // One colour always: the flame's colour is not measured. It grows with the fuel burnt.
            val f = m.flash
            val size = (.6f + m.flashMg / 20f).coerceIn(.6f, 1.6f)
            paint.reset()
            paint.shader = RadialGradient(
                0f, -168f, (40f + 110f * (1f - f)) * size,
                intArrayOf(alpha(0xFFECBE, .95f * f), alpha(0xFFAA50, .7f * f), alpha(0xFF7828, 0f)), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(-66f, -168f, 66f, 22f, paint)
        }
        canvas.restore()

        // Piston, rod, crank.
        fill(if (dark) 0xFFD6DBE2.toInt() else 0xFFC3C9D1.toInt()); canvas.round(-62f, pistonTop, 62f, pistonTop + 72f, 4f)
        stroke(0x4D000000, 2f)
        for (o in listOf(8f, 15f)) canvas.drawLine(-62f, pistonTop + o, 62f, pistonTop + o, paint)
        val cpx = r * sin(a)
        val cpy = crankY - r * cos(a)
        stroke(if (dark) 0xFFA9B1BC.toInt() else 0xFF7D8693.toInt(), 12f); canvas.drawLine(0f, pistonTop + 66f, cpx, cpy, paint)
        fill(if (dark) 0xFF8B94A1.toInt() else 0xFF6B7480.toInt()); canvas.drawCircle(0f, crankY, 14f, paint); canvas.drawCircle(cpx, cpy, 9f, paint)

        // The injector, on top of the intake runner, aimed at the valve.
        val open = m.open && m.live
        val nx = ChamberMotion.INJECTOR_X
        val ny = ChamberMotion.INJECTOR_Y
        val ang = ChamberMotion.INJECTOR_ANGLE
        if (open) {
            canvas.withRotation(Math.toDegrees(ang.toDouble()).toFloat(), nx, ny) {
                paint.reset(); paint.isAntiAlias = true
                paint.shader = LinearGradient(nx, 0f, nx + 70f, 0f, alpha(0xFF963C, .55f), alpha(0xFF963C, 0f), Shader.TileMode.CLAMP)
                path.reset(); path.moveTo(nx, ny - 3f); path.lineTo(nx + 70f, ny - 18f); path.lineTo(nx + 70f, ny + 18f); path.lineTo(nx, ny + 3f); path.close()
                drawPath(path, paint)
            }
        }
        canvas.save(); canvas.translate(nx, ny); canvas.rotate(Math.toDegrees((ang - PI / 2).toDouble()).toFloat()); canvas.scale(1.05f, 1.05f)
        if (open) {
            fill(alpha(0xFF8C28, .35f)); canvas.drawCircle(0f, -40f, 46f, paint)
        }
        fill(if (dark) 0xFFB8BFC9.toInt() else 0xFF8A929E.toInt()); canvas.round(-7f, -22f, 7f, 2f, 3f)
        fill(if (dark) 0xFF4A515C.toInt() else 0xFF59606B.toInt()); canvas.round(-20f, -70f, 20f, -20f, 8f)
        fill(0xFFE8722B.toInt()); canvas.round(-21f, -32f, 21f, -25f, 3f)
        fill(if (dark) 0xFF2C3038.toInt() else 0xFF3A3F47.toInt()); canvas.round(-24f, -118f, 24f, -68f, 10f)
        fill(if (dark) 0xFF6B7480.toInt() else 0xFF8A929E.toInt()); canvas.round(-24f, -104f, 24f, -98f, 3f); canvas.round(-24f, -86f, 24f, -80f, 3f)
        fill(0x1FFFFFFF); canvas.round(-18f, -114f, -11f, -72f, 3f)
        fill(if (dark) 0xFF454B55.toInt() else 0xFF59606B.toInt()); canvas.round(-16f, -146f, 16f, -116f, 6f)
        fill(if (open) 0xFFFF8A3D.toInt() else if (dark) 0xFF2C3038.toInt() else 0xFF7D8693.toInt()); canvas.drawCircle(0f, -131f, 6f, paint)
        stroke(if (dark) 0xFF59606B.toInt() else 0xFF6B7480.toInt(), 5f)
        path.reset(); path.moveTo(0f, -146f); path.quadTo(0f, -170f, -26f, -176f); canvas.drawPath(path, paint)
        canvas.restore()
        canvas.restore()
    }

    companion object {
        /** The smallest text the chamber draws, dp. */
        const val MIN_DP = 8f
        /** "est." is this much of its figure's size. */
        private const val EST = .8f
        /** The figures column, in text units: width and height. */
        const val COL_W = 230f
        const val COL_H = 142f
        /** The drawing's reach in drawing units. */
        const val SCENE_L = -242f
        const val SCENE_R = 206f
        const val SCENE_T = -342f
        /** Where the injector's text starts, under the intake runner (nothing else is drawn there). */
        const val TEXT_L = -238f
        const val SCENE_B = 100f
        const val O2X = 132f
        val AIR = 0xCC6EAAFF.toInt()
        val FUEL = 0xF2FF8C28.toInt()
        val RICH = 0xFFF0883E.toInt()
        val IDEAL = 0xFF3FBF8F.toInt()
        val LEAN = 0xFF5AA2F0.toInt()

        fun alpha(rgb: Int, a: Float): Int = ((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or (rgb and 0xFFFFFF)
    }
}
