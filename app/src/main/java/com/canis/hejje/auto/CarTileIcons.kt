package com.canis.hejje.auto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.car.app.model.CarIcon
import androidx.core.graphics.drawable.IconCompat

/**
 * The small line icons over the trip tiles, drawn in Hejje's orange so they read on any panel.
 * The tiles are medium sized, which gives each icon a bigger box than the small default; each
 * icon fills only [GLYPH] of its picture, so it shows at about the size it had in a small tile.
 */
internal object CarTileIcons {
    private const val SIZE = 96
    private const val ORANGE = 0xFFFF7A33.toInt()

    /** Share of the picture the icon fills: the small box over the medium one (estimated). */
    const val GLYPH = .8f

    val trip: CarIcon by lazy { icon(::road) }
    val elevation: CarIcon by lazy { icon(::mountain) }
    val average: CarIcon by lazy { icon(::average) }
    val top: CarIcon by lazy { icon(::peak) }
    val fuel: CarIcon by lazy { icon(::pump) }
    val coolant: CarIcon by lazy { icon(::thermometer) }
    val idle: CarIcon by lazy { icon(::stopwatch) }
    val fuelUsed: CarIcon by lazy { icon(::drop) }

    private fun icon(draw: (Canvas, Paint) -> Unit): CarIcon {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ORANGE
            style = Paint.Style.STROKE
            strokeWidth = SIZE * .085f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val canvas = Canvas(bitmap)
        canvas.scale(GLYPH, GLYPH, SIZE / 2f, SIZE / 2f)
        draw(canvas, paint)
        return CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build()
    }

    private fun road(c: Canvas, p: Paint) {
        c.drawLine(SIZE * .34f, SIZE * .12f, SIZE * .16f, SIZE * .88f, p)
        c.drawLine(SIZE * .66f, SIZE * .12f, SIZE * .84f, SIZE * .88f, p)
        val dashes = Paint(p).apply { pathEffect = DashPathEffect(floatArrayOf(SIZE * .1f, SIZE * .12f), 0f) }
        c.drawLine(SIZE * .5f, SIZE * .14f, SIZE * .5f, SIZE * .86f, dashes)
    }

    private fun mountain(c: Canvas, p: Paint) {
        val path = Path().apply {
            moveTo(SIZE * .08f, SIZE * .82f)
            lineTo(SIZE * .4f, SIZE * .22f)
            lineTo(SIZE * .58f, SIZE * .54f)
            lineTo(SIZE * .7f, SIZE * .38f)
            lineTo(SIZE * .92f, SIZE * .82f)
            close()
        }
        c.drawPath(path, p)
    }

    /** A gauge with its needle upright and a bar under it: the steady, average pace. */
    private fun average(c: Canvas, p: Paint) {
        val m = SIZE / 2f
        val r = SIZE * .38f
        c.drawArc(RectF(m - r, m - r + SIZE * .02f, m + r, m + r + SIZE * .02f), 180f, 180f, false, p)
        c.drawLine(m, m + SIZE * .02f, m, SIZE * .28f, p)
        c.drawLine(SIZE * .18f, SIZE * .78f, SIZE * .82f, SIZE * .78f, p)
    }

    /** A fuel pump with its hose. */
    private fun pump(c: Canvas, p: Paint) {
        c.drawRoundRect(RectF(SIZE * .16f, SIZE * .14f, SIZE * .56f, SIZE * .86f), SIZE * .06f, SIZE * .06f, p)
        c.drawLine(SIZE * .16f, SIZE * .4f, SIZE * .56f, SIZE * .4f, p)
        val hose = Path().apply {
            moveTo(SIZE * .56f, SIZE * .3f)
            lineTo(SIZE * .72f, SIZE * .42f)
            lineTo(SIZE * .72f, SIZE * .7f)
            quadTo(SIZE * .72f, SIZE * .8f, SIZE * .8f, SIZE * .8f)
            quadTo(SIZE * .88f, SIZE * .8f, SIZE * .88f, SIZE * .7f)
            lineTo(SIZE * .88f, SIZE * .34f)
            lineTo(SIZE * .78f, SIZE * .24f)
        }
        c.drawPath(hose, p)
    }

    /** A thermometer over waves: engine coolant temperature. */
    private fun thermometer(c: Canvas, p: Paint) {
        c.drawLine(SIZE * .5f, SIZE * .12f, SIZE * .5f, SIZE * .5f, p)
        c.drawCircle(SIZE * .5f, SIZE * .6f, SIZE * .1f, p)
        c.drawLine(SIZE * .5f, SIZE * .22f, SIZE * .64f, SIZE * .22f, p)
        c.drawLine(SIZE * .5f, SIZE * .36f, SIZE * .64f, SIZE * .36f, p)
        val wave = Path().apply {
            moveTo(SIZE * .12f, SIZE * .86f)
            quadTo(SIZE * .22f, SIZE * .78f, SIZE * .31f, SIZE * .86f)
            quadTo(SIZE * .4f, SIZE * .94f, SIZE * .5f, SIZE * .86f)
            quadTo(SIZE * .6f, SIZE * .78f, SIZE * .69f, SIZE * .86f)
            quadTo(SIZE * .78f, SIZE * .94f, SIZE * .88f, SIZE * .86f)
        }
        c.drawPath(wave, p)
    }

    /** An arrow up to a bar: the highest speed reached. */
    private fun peak(c: Canvas, p: Paint) {
        c.drawLine(SIZE * .18f, SIZE * .14f, SIZE * .82f, SIZE * .14f, p)
        c.drawLine(SIZE * .5f, SIZE * .86f, SIZE * .5f, SIZE * .32f, p)
        c.drawLine(SIZE * .28f, SIZE * .52f, SIZE * .5f, SIZE * .3f, p)
        c.drawLine(SIZE * .72f, SIZE * .52f, SIZE * .5f, SIZE * .3f, p)
    }

    /** A stopwatch: time spent idling. */
    private fun stopwatch(c: Canvas, p: Paint) {
        val m = SIZE / 2f
        c.drawCircle(m, SIZE * .56f, SIZE * .33f, p)
        c.drawLine(m, SIZE * .56f, m, SIZE * .36f, p)
        c.drawLine(m, SIZE * .56f, SIZE * .64f, SIZE * .64f, p)
        c.drawLine(SIZE * .38f, SIZE * .1f, SIZE * .62f, SIZE * .1f, p)
        c.drawLine(m, SIZE * .1f, m, SIZE * .22f, p)
    }

    /** A drop: fuel used. */
    private fun drop(c: Canvas, p: Paint) {
        val path = Path().apply {
            moveTo(SIZE * .5f, SIZE * .1f)
            cubicTo(SIZE * .5f, SIZE * .1f, SIZE * .22f, SIZE * .46f, SIZE * .22f, SIZE * .62f)
            cubicTo(SIZE * .22f, SIZE * .8f, SIZE * .36f, SIZE * .9f, SIZE * .5f, SIZE * .9f)
            cubicTo(SIZE * .64f, SIZE * .9f, SIZE * .78f, SIZE * .8f, SIZE * .78f, SIZE * .62f)
            cubicTo(SIZE * .78f, SIZE * .46f, SIZE * .5f, SIZE * .1f, SIZE * .5f, SIZE * .1f)
            close()
        }
        c.drawPath(path, p)
    }
}
