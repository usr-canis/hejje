package com.canis.hejje.auto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.car.app.model.CarIcon
import androidx.core.graphics.drawable.IconCompat

/** The small line icons over the trip tiles, drawn in Hejje's orange so they read on any panel. */
internal object CarTileIcons {
    private const val SIZE = 96
    private const val ORANGE = 0xFFFF7A33.toInt()

    val time: CarIcon by lazy { icon(::clock) }
    val trip: CarIcon by lazy { icon(::road) }
    val elevation: CarIcon by lazy { icon(::mountain) }
    val speed: CarIcon by lazy { icon(::gauge) }
    val average: CarIcon by lazy { icon(::average) }
    val top: CarIcon by lazy { icon(::peak) }

    private fun icon(draw: (Canvas, Paint) -> Unit): CarIcon {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ORANGE
            style = Paint.Style.STROKE
            strokeWidth = SIZE * .085f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        draw(Canvas(bitmap), paint)
        return CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build()
    }

    private fun clock(c: Canvas, p: Paint) {
        val m = SIZE / 2f
        c.drawCircle(m, m, SIZE * .38f, p)
        c.drawLine(m, m, m, SIZE * .26f, p)
        c.drawLine(m, m, SIZE * .68f, SIZE * .6f, p)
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

    /** An arrow up to a bar: the highest speed reached. */
    private fun peak(c: Canvas, p: Paint) {
        c.drawLine(SIZE * .18f, SIZE * .14f, SIZE * .82f, SIZE * .14f, p)
        c.drawLine(SIZE * .5f, SIZE * .86f, SIZE * .5f, SIZE * .32f, p)
        c.drawLine(SIZE * .28f, SIZE * .52f, SIZE * .5f, SIZE * .3f, p)
        c.drawLine(SIZE * .72f, SIZE * .52f, SIZE * .5f, SIZE * .3f, p)
    }

    private fun gauge(c: Canvas, p: Paint) {
        val m = SIZE / 2f
        val r = SIZE * .38f
        c.drawArc(RectF(m - r, m - r + SIZE * .08f, m + r, m + r + SIZE * .08f), 150f, 240f, false, p)
        c.drawLine(m, m + SIZE * .08f, SIZE * .7f, SIZE * .34f, p)
    }
}
