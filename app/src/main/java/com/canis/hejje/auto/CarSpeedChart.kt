package com.canis.hejje.auto

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import com.canis.hejje.ui.theme.Palette
import com.canis.hejje.ui.trips.DashColors
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

internal data class SpeedSample(val seconds: Float, val metresPerSecond: Float)

/** Keeps the whole drive in view, thinning older samples on long drives. */
internal class CarSpeedHistory {
    private val samples = ArrayList<SpeedSample>()
    private var driveStart: Long? = null
    private var lastFix = Long.MIN_VALUE

    fun record(start: Long?, fix: Long?, speed: Float) {
        if (driveStart != start) {
            samples.clear()
            driveStart = start
            lastFix = Long.MIN_VALUE
        }
        if (start == null || fix == null || fix < start || fix <= lastFix) return
        if (lastFix != Long.MIN_VALUE && fix - lastFix > 10_000L) {
            samples += SpeedSample((lastFix - start) / 1000f, Float.NaN)
        }
        lastFix = fix
        samples += SpeedSample((fix - start) / 1000f, speed)
        if (samples.size < 2048) return
        val reduced = samples.chunked(4).flatMap { group ->
            val valid = group.filter { it.metresPerSecond.isFinite() }
            val low = valid.minByOrNull { it.metresPerSecond }
            val high = valid.maxByOrNull { it.metresPerSecond }
            (listOfNotNull(low, high, group.firstOrNull { it.metresPerSecond.isNaN() }) +
                group.filter { it === samples.first() || it === samples.last() })
                .distinct().sortedBy { it.seconds }
        }
        samples.clear()
        samples.addAll(reduced)
    }

    fun samples(): List<SpeedSample> = samples
}

internal class CarSpeedChart {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Path()

    fun draw(canvas: Canvas, area: RectF, frame: CarFrame, dash: DashColors, palette: Palette, unit: Float) {
        val samples = frame.speedSamples
        val seconds = maxOf(frame.elapsedSeconds, samples.lastOrNull()?.seconds ?: 0f)
        val timeStep = timeTick(seconds)
        val timeMax = maxOf(seconds, timeStep)
        val factor = if (frame.miles) 2.236936f else 3.6f
        val peak = samples.maxOfOrNull { if (it.metresPerSecond.isFinite()) it.metresPerSecond * factor else 0f } ?: 0f
        val speedStep = tick(maxOf(peak, 10f) / 5f)
        val speedMax = ceil(maxOf(peak, 10f) / speedStep) * speedStep
        paint.textSize = 14f * unit
        paint.color = dash.muted.toArgb()
        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText(frame.speedUnit, area.right, area.top + paint.textSize, paint)
        val axisWidth = paint.measureText(speedMax.roundToInt().toString()) + 12f * unit
        val x0 = area.left
        val x1 = area.right - axisWidth
        val y0 = area.top + 35f * unit
        val y1 = area.bottom - 24f * unit
        if (x1 <= x0 || y1 <= y0) return
        fun x(time: Float) = x0 + (x1 - x0) * time / timeMax
        fun y(speed: Float) = y1 - (y1 - y0) * speed / speedMax
        val grid = dash.track.toArgb()
        for (i in 0..(speedMax / speedStep).roundToInt()) {
            val speed = i * speedStep
            val lineY = y(speed)
            paint.color = grid
            canvas.drawLine(x0, lineY, x1, lineY, paint)
            paint.color = dash.muted.toArgb()
            canvas.drawText(speed.roundToInt().toString(), area.right, lineY + 5f * unit, paint)
        }
        for (i in 0..floor(timeMax / timeStep).toInt()) {
            val secondsAtTick = i * timeStep
            val lineX = x(secondsAtTick)
            paint.color = grid
            canvas.drawLine(lineX, y0, lineX, y1, paint)
            paint.color = dash.muted.toArgb()
            paint.textAlign = if (i == 0) Paint.Align.LEFT else Paint.Align.CENTER
            val label = timeLabel(secondsAtTick)
            if (lineX + paint.measureText(label) / 2 <= area.right) {
                canvas.drawText(label, lineX, area.bottom, paint)
            }
        }
        canvas.save()
        canvas.clipRect(x0, y0, x1, y1)
        fill.rewind()
        var lastX: Float? = null
        for (sample in samples) {
            val before = lastX
            if (!sample.metresPerSecond.isFinite()) {
                if (before != null) {
                    fill.lineTo(before, y1)
                    fill.close()
                }
                lastX = null
                continue
            }
            val at = x(sample.seconds)
            if (before == null) fill.moveTo(at, y1)
            fill.lineTo(at, y(sample.metresPerSecond * factor))
            lastX = at
        }
        lastX?.let {
            fill.lineTo(it, y1)
            fill.close()
        }
        paint.shader = LinearGradient(x0, y0, x0, y1, dash.accent.copy(alpha = .20f).toArgb(), 0, Shader.TileMode.CLAMP)
        canvas.drawPath(fill, paint)
        paint.shader = null
        paint.strokeWidth = 2.5f * unit
        paint.strokeCap = Paint.Cap.ROUND
        var previous: SpeedSample? = null
        for (sample in samples) {
            val before = previous
            if (before != null && before.metresPerSecond.isFinite() && sample.metresPerSecond.isFinite()) {
                paint.color = palette.speedColor((before.metresPerSecond + sample.metresPerSecond) / 2).toArgb()
                canvas.drawLine(x(before.seconds), y(before.metresPerSecond * factor), x(sample.seconds), y(sample.metresPerSecond * factor), paint)
            }
            previous = sample
        }
        canvas.restore()
        paint.strokeWidth = 0f
    }

    private fun tick(target: Float): Float {
        val magnitude = 10f.pow(floor(log10(target)))
        return listOf(1f, 2f, 3f, 5f, 10f).first { it * magnitude >= target } * magnitude
    }

    private fun timeTick(seconds: Float): Float {
        val target = seconds / 6
        return listOf(5f, 10f, 15f, 30f, 60f, 120f, 180f, 300f, 600f, 900f, 1800f, 3600f)
            .firstOrNull { it >= target } ?: ceil(target / 3600f) * 3600f
    }

    private fun timeLabel(seconds: Float): String {
        val whole = seconds.roundToInt()
        return when {
            whole == 0 -> "0"
            whole < 60 -> "${whole}s"
            whole < 3600 && whole % 60 == 0 -> "${whole / 60}m"
            whole < 3600 -> "${whole / 60}m ${whole % 60}s"
            whole % 3600 == 0 -> "${whole / 3600}h"
            else -> "${whole / 3600}h ${whole % 3600 / 60}m"
        }
    }
}
