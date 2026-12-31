package com.canis.hejje.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import com.canis.hejje.R
import com.canis.hejje.domain.Moments

/** What a moment was, as a line drawing of one family with [HejjeIcons]: in lists as an icon, on the map as a square mark. */
object MomentIcons {
    private const val OWN = "own"
    private val paths = mapOf(
        Moments.FOOD to "M7 3V21M4.500 3V8C4.500 9.600 5.600 10.500 7 10.500C8.400 10.500 9.500 9.600 9.500 8V3M17 21V3C15 4 14.500 7 14.500 11H17",
        Moments.COFFEE to "M5 10H16V15C16 18 14 20 10.500 20C7 20 5 18 5 15ZM16 11.500H17.500C19 11.500 19.800 12.500 19.800 13.500C19.800 14.800 18.800 15.600 17.500 15.600H16M8.500 4C8 5 9 5.800 8.500 7M12 4C11.500 5 12.500 5.800 12 7",
        Moments.FUEL to "M5 20V6.500C5 5 6 4 7.500 4H12C13.500 4 14.500 5 14.500 6.500V20M3.500 20H16M7.500 7.500H12V11H7.500ZM14.500 13H16C17 13 17.500 13.500 17.500 14.500V16.500C17.500 18.500 20.500 18.500 20.500 16.500V9L17.800 6.300",
        Moments.VIEW to "M3 19L9 9L13 15.500L15.500 12L21 19ZM15.200 6.500C15.200 4.100 18.800 4.100 18.800 6.500C18.800 8.900 15.200 8.900 15.200 6.500Z",
        Moments.CAR to "M19.500 7.500A4.700 4.700 0 0 1 13.300 12L7.300 18.500A1.700 1.700 0 0 1 4.900 16.100L11.500 10.200A4.700 4.700 0 0 1 16 4.500L13.800 7L14.300 9.700L17 10.200Z",
        Moments.BLOCKED to "M4 9H20V14.500H4ZM7 14.500V20M17 14.500V20M7 9V6M17 9V6M9 9L7 14.500M14 9L12 14.500M19 9L17 14.500",
        Moments.UNSAID to "M9 9C9 5 15 5 15 9C15 11.500 12 11.500 12 14.500M12 17.900V18",
        OWN to "M12 4L14.400 9L19.800 9.600L15.800 13.300L16.900 18.600L12 15.900L7.100 18.600L8.200 13.300L4.200 9.600L9.600 9Z",
    )
    private val icons = paths.mapValues { (name, path) ->
        ImageVector.Builder("moment-$name", 24.dp, 24.dp, 24f, 24f)
            .addPath(addPathNodes(path), stroke = SolidColor(Color.Black), strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()
    }

    /** One picture for every word of the user's own. */
    fun key(kind: String) = if (kind in paths) kind else OWN

    fun of(kind: String): ImageVector = icons.getValue(key(kind))

    fun mark(kind: String, dark: Boolean, density: Float, dp: Float = 30f): Bitmap {
        val px = (dp * density).toInt()
        val bmp = createBitmap(px, px)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val round = 9 * density
        p.color = if (dark) 0xFF1D0902.toInt() else 0xFFFFFFFF.toInt()
        c.drawRoundRect(0f, 0f, px.toFloat(), px.toFloat(), round, round, p)
        p.color = if (dark) 0xFFFC7F41.toInt() else 0xFF9B3500.toInt()
        val edge = 1.5f * density
        c.drawRoundRect(edge, edge, px - edge, px - edge, round - edge, round - edge, p)
        val s = px * 0.62f / 24
        c.translate(px / 2f - 12 * s, px / 2f - 12 * s)
        c.scale(s, s)
        p.style = Paint.Style.STROKE
        p.color = if (dark) 0xFF1D0902.toInt() else 0xFFFFFFFF.toInt()
        p.strokeWidth = 2f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        c.drawPath(PathParser.createPathFromPathData(paths.getValue(key(kind))), p)
        return bmp
    }

    @StringRes
    private fun word(kind: String): Int? = when (kind) {
        Moments.FOOD -> R.string.moment_food
        Moments.COFFEE -> R.string.moment_coffee
        Moments.FUEL -> R.string.moment_fuel
        Moments.VIEW -> R.string.moment_view
        Moments.CAR -> R.string.moment_car
        Moments.BLOCKED -> R.string.moment_blocked
        Moments.UNSAID -> R.string.moment
        else -> null
    }

    /** What it is called: the app's word for its own kinds, else the user's. */
    @Composable
    fun label(kind: String): String = word(kind)?.let { stringResource(it) } ?: kind
    fun label(res: android.content.res.Resources, kind: String): String = word(kind)?.let(res::getString) ?: kind
}

/** The shape of each kind; words of the user's own share one. */
private fun blob(kind: String) = when (kind) {
    Moments.FOOD -> Blob.CLOVER; Moments.COFFEE -> Blob.SCALLOP; Moments.FUEL -> Blob.GEM; Moments.VIEW -> Blob.SUN
    Moments.CAR -> Blob.TRIANGLE; Moments.BLOCKED -> Blob.OCTAGON; Moments.UNSAID -> Blob.DIAMOND; else -> Blob.FLOWER
}

/** The picture of a moment in its kind's shape: sand, or orange while nobody has said what it was. */
@Composable
fun MomentMark(kind: String, size: Dp = 44.dp, chosen: Boolean = kind.isEmpty()) = MaterialTheme.colorScheme.let { c ->
    ShapeMark(MomentIcons.of(kind), blob = blob(kind), size = size, back = if (chosen) c.primary else c.tertiaryContainer, ink = if (chosen) c.onPrimary else c.onTertiaryContainer)
}
