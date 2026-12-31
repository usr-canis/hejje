package com.canis.hejje.ui.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import com.canis.hejje.R
import com.canis.hejje.domain.Route
import com.canis.hejje.ui.theme.LightPalette
import com.canis.hejje.ui.theme.drawWordmark
import com.canis.hejje.ui.theme.wordmarkWidth
import java.io.File

/**
 * The picture shared of a trip: the drive on a light map, whatever the phone's theme, with its distance, date and
 * key figures below. The caller passes a route that already has hidden places cut out; no place is named but
 * the towns of the map.
 */
object ShareCard {
    const val WIDTH = 1080
    const val HEIGHT = 1350
    /** The map's part of it, in the map engine's own points, and how many pixels one is. */
    private const val RATIO = 3f
    private const val MAP_W = 360
    private const val MAP_H = 296
    private const val PAD = 56f

    class Stat(val label: String, val value: String)

    class Content(val pieces: List<Route>, val date: String, val distance: String, val unit: String, val stats: List<Stat>)

    fun frame(pieces: List<Route>): PaperFrame? = PaperFrame.around(pieces, MAP_W, MAP_H, 40)

    suspend fun map(context: Context, pieces: List<Route>, names: Boolean): Bitmap? =
        frame(pieces)?.let { PaperMap.load(context, it, RATIO, if (names) com.canis.hejje.ui.map.MapStyle.Names.TOWNS else com.canis.hejje.ui.map.MapStyle.Names.NONE) }

    fun render(context: Context, content: Content, map: Bitmap?, bySpeed: Boolean): Bitmap {
        val bitmap = createBitmap(WIDTH, HEIGHT)
        val c = Canvas(bitmap)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(PAPER)
        val box = RectF(0f, 0f, WIDTH.toFloat(), MAP_H * RATIO)
        val frame = frame(content.pieces)
        if (frame != null) PaperMap.draw(context, c, box, frame, map, content.pieces, bySpeed)
        else { p.color = LightPalette.mapBackground.toArgb(); c.drawRect(box, p) }
        if (bySpeed && frame != null) speedKey(context, c)

        // The distance, large, with the wordmark across from it.
        val top = box.bottom
        p.color = PaperMap.INK
        p.typeface = PaperFonts.display(context)
        p.textSize = 148f
        p.letterSpacing = -0.04f
        c.drawText(content.distance, PAD - 4f, top + 150f, p)
        val after = PAD + p.measureText(content.distance) + 12f
        p.letterSpacing = 0f
        p.typeface = PaperFonts.semibold(context)
        p.textSize = 52f
        c.drawText(content.unit, after, top + 150f, p)
        p.typeface = PaperFonts.wordmark(context)
        p.textSize = 84f
        p.color = LightPalette.accentText.toArgb()
        val name = context.getString(R.string.brand_name)
        c.drawWordmark(context, name, WIDTH - PAD - wordmarkWidth(p, name), top + 108f, p, LightPalette.accent.toArgb())
        p.typeface = PaperFonts.regular(context)
        p.textSize = 34f
        p.color = QUIET
        c.drawText(content.date, PAD, top + 214f, p)

        val shown = content.stats.take(4)
        val cell = (WIDTH - 2 * PAD) / shown.size.coerceAtLeast(1)
        shown.forEachIndexed { i, stat ->
            val x = PAD + i * cell
            p.typeface = PaperFonts.medium(context)
            p.textSize = 29f
            p.color = QUIET
            c.drawText(ellipsize(stat.label, p, cell - 16f), x, top + 308f, p)
            p.typeface = PaperFonts.display(context)
            p.color = PaperMap.INK
            p.textSize = 44f
            // "12 h 48 min" beside three others: smaller before it is cut.
            while (p.measureText(stat.value) > cell - 20f && p.textSize > 30f) p.textSize -= 2f
            c.drawText(ellipsize(stat.value, p, cell - 12f), x, top + 364f, p)
        }
        return bitmap
    }

    /** Slow to fast: what the route's colours mean. At the foot of the map, below everything the frame lets the drive reach. */
    private fun speedKey(context: Context, c: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.typeface = PaperFonts.medium(context)
        p.textSize = 28f
        val slow = context.getString(R.string.share_slow)
        val fast = context.getString(R.string.share_fast)
        val bar = 150f
        val y = MAP_H * RATIO - 40f
        val from = 48f + p.measureText(slow) + 18f
        p.color = 0xF2FFFFFF.toInt()
        c.drawRoundRect(RectF(20f, y - 40f, from + bar + 18f + p.measureText(fast) + 28f, y + 20f), 30f, 30f, p)
        p.color = PaperMap.INK
        c.drawText(slow, 48f, y, p)
        c.drawText(fast, from + bar + 18f, y, p)
        p.shader = LinearGradient(from, 0f, from + bar, 0f, LightPalette.speedRamp.map { it.toArgb() }.toIntArray(), null, Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(from, y - 16f, from + bar, y - 4f), 6f, 6f, p)
    }

    private const val PAPER = 0xFFFFFFFF.toInt()
    private const val QUIET = 0xFF574E43.toInt()

    private fun ellipsize(text: String, paint: Paint, width: Float): String {
        if (paint.measureText(text) <= width) return text
        var end = text.length
        while (end > 1 && paint.measureText(text, 0, end) + paint.measureText("…") > width) end--
        return text.substring(0, end).trimEnd() + "…"
    }

    /** Saves the image in the app's private cache and opens the Android share sheet. */
    fun share(context: Context, bitmap: Bitmap, chooserTitle: String) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, "hejje-trip.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(null, uri)
        context.startActivity(Intent.createChooser(send, chooserTitle))
    }
}
