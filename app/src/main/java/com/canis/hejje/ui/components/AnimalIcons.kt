package com.canis.hejje.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import com.canis.hejje.R
import com.canis.hejje.domain.Animal

/** The animals as line drawings, of one family with [HejjeIcons]: for lists as an icon, for the map as a round mark. */
object AnimalIcons {
    private const val HEAD = "M5.500 9.500L4.800 4.500L9 5.800C11 5.200 13 5.200 15 5.800L19.200 4.500L18.500 9.500C20 14.500 16.500 19.800 12 19.800C7.500 19.800 4 14.500 5.500 9.500Z" +
        "M9 11.500V11.510M15 11.500V11.510M10.900 14.200H13.100L12 15.300ZM12 15.300C11.700 16.900 10.200 17 9.500 16.400M12 15.300C12.300 16.900 13.800 17 14.500 16.400"

    private val paths = mapOf(
        Animal.ELEPHANT to "M8.600 6.200C5.800 3.800 2.400 5.600 2.600 9.400C2.800 12.600 5.400 14.800 8 13.800M15.400 6.200C18.200 3.800 21.600 5.600 21.400 9.400C21.200 12.600 18.600 14.800 16 13.800M8.600 6.200C10.400 4.800 13.600 4.800 15.400 6.200M8 13.800C9.600 15 10 16.600 10 18.600C10 21.200 12.800 21.600 14.200 20M16 13.800C14.400 15 14 16 14 17.400M8.300 14.200L7 17.400M15.700 14.200L17 17.400M9.600 10V10.010M14.400 10V10.010",
        // The stripes make the tiger; the other big cats have spots.
        Animal.TIGER to HEAD + "M12 5.500V9M9.200 6L10.100 8.500M14.800 6L13.900 8.500M5 11.500L7.300 12.200M5.100 14.500L7.400 14.300M19 11.500L16.700 12.200M18.900 14.500L16.600 14.300",
        Animal.CAT to HEAD + "M10.300 8.200V8.210M13.700 8.200V8.210M12 6.900V6.910M6.900 13.500V13.510M17.100 13.500V13.510",
        Animal.GAUR to "M7.800 9C8 13 8.600 15 9 17.500C9.300 20 10.400 21 12 21C13.600 21 14.700 20 15 17.500C15.400 15 16 13 16.200 9C14 7.200 10 7.200 7.800 9ZM7.800 9C4.200 10.200 1.800 7.600 3.800 3.200C4.200 6 6 6.800 9.200 7.800M16.200 9C19.800 10.200 22.200 7.600 20.200 3.200C19.800 6 18 6.800 14.800 7.800M7.900 11.200L4.600 12.600M16.100 11.200L19.400 12.600M10 12.500V12.510M14 12.500V12.510M9.200 17.200H14.800",
        Animal.DEER to "M9 10.500C8.600 15 10 20.500 12 20.500C14 20.500 15.400 15 15 10.500C13.600 9.300 10.400 9.300 9 10.500ZM9 10.800L4.800 10.200L8.900 13M15 10.800L19.200 10.200L15.100 13M10 9.600C9.800 7 6.500 7 6.200 3M8.800 6.900C8.900 5.500 9.300 4.500 9.200 3M14 9.600C14.200 7 17.500 7 17.800 3M15.200 6.900C15.100 5.500 14.700 4.500 14.800 3M10.600 13V13.010M13.400 13V13.010M11.200 18H12.800",
        Animal.BEAR to "M6.700 7.200C3.600 7.800 3 3.800 6 3.600C7.800 3.500 8.600 4.700 8.600 5.700C10.600 4.900 13.400 4.900 15.400 5.700C15.400 4.700 16.200 3.500 18 3.600C21 3.800 20.400 7.800 17.300 7.200C20.500 11 20 20 12 20C4 20 3.500 11 6.700 7.200ZM8.600 15.300C8.600 11.700 15.400 11.700 15.400 15.300C15.400 18.300 8.600 18.300 8.600 15.300ZM11 14H13L12 15ZM9 10V10.010M15 10V10.010",
        Animal.MONKEY to "M6 9.500C6 1.800 18 1.800 18 9.500C18 11 17.700 12 17.200 13C18 18 15 20.500 12 20.500C9 20.500 6 18 6.800 13C6.300 12 6 11 6 9.500ZM6 8.500C2.300 7.500 2.300 13.500 6.500 12.500M18 8.500C21.700 7.500 21.700 13.500 17.500 12.500M12 8.800C10.300 6.600 7.800 8.200 8.400 10.800C8.600 12 8.200 12.600 7.600 13.400M12 8.800C13.700 6.600 16.200 8.200 15.600 10.800C15.400 12 15.800 12.600 16.400 13.400M10.200 10.700V10.710M13.800 10.700V10.710M9.600 16.200C11 17.600 13 17.600 14.400 16.200M11.300 13.400V13.410M12.700 13.400V13.410",
        Animal.WILD_DOG to "M6.300 10C5 7 5 4.500 6 2.800C8 3.600 9.300 5 9.900 6.600C11.200 6.200 12.800 6.200 14.100 6.600C14.700 5 16 3.600 18 2.800C19 4.500 19 7 17.700 10C18.200 12.500 17.300 14.200 15 15.500L13.800 19.500C13.200 21 10.800 21 10.200 19.500L9 15.500C6.700 14.200 5.800 12.500 6.300 10ZM9.300 11.300L10 11.700M14.700 11.300L14 11.700M10.900 18H13.100L12 19Z",
        Animal.BIRD to "M3 11.500L6.200 9.800C6.200 6.800 8.200 5 10.500 5C12.800 5 14.500 6.600 14.800 9L21 15.500L15.500 15.300C14.500 17 12.800 17.800 11 17.800C8 17.800 6.200 15 6.200 11.300ZM9.700 8.800V8.810M10 12C11 14.300 13 15.300 15.500 15.300M10.500 17.800V21M12.800 17.500V21M9 21H14.500",
        Animal.REPTILE to "M11 3.500C12.500 2.500 14.500 3.500 14.300 5.500C14.200 6.800 13 7.300 12.800 8.500C15 10.500 14.500 13.500 12.300 15C10 16.700 11 19 13.500 18.700C16 18.400 17.500 19.200 17.800 21C16 20.300 15.500 20.700 13.500 20.700C8.500 21 7 16.500 9.800 14C8.800 12.500 8.800 10 10.500 8.500C10.500 7 9.300 5 11 3.500ZM13.600 9.800L17 8.800L18.200 6.800M9.400 10.300L6.200 9.800L4.800 7.800M13.600 13.900L16.800 14.600L18.300 13.200M9.300 14.500L6.300 15L5.200 17M12.600 5V5.010",
        Animal.PAW to "M12 12C9.300 12 6.800 15.200 6.800 17.400C6.800 20.400 9.600 19.600 12 19.600C14.400 19.600 17.200 20.400 17.200 17.400C17.200 15.200 14.700 12 12 12ZM5.300 9.500C3.900 9.500 3.500 11 4 12.200C4.600 13.600 6.500 13.600 6.900 12.200C7.200 11 6.600 9.500 5.300 9.500ZM9.200 4.500C7.700 4.500 7.300 6.200 7.700 7.600C8.200 9.300 10.300 9.300 10.700 7.600C11 6.200 10.600 4.500 9.200 4.500ZM14.800 4.500C13.400 4.500 13 6.200 13.300 7.600C13.700 9.300 15.800 9.300 16.300 7.600C16.700 6.200 16.300 4.500 14.800 4.500ZM18.700 9.500C17.400 9.500 16.800 11 17.100 12.200C17.500 13.600 19.400 13.600 20 12.200C20.500 11 20.100 9.500 18.700 9.500Z",
    )
    private val icons = HashMap<Animal, ImageVector>()

    fun icon(animal: Animal): ImageVector = icons.getOrPut(animal) {
        ImageVector.Builder(animal.name, 24.dp, 24.dp, 24f, 24f).addPath(
            addPathNodes(paths.getValue(animal)), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.6f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        ).build()
    }

    fun label(animal: Animal): Int = when (animal) {
        Animal.ELEPHANT -> R.string.animal_elephant
        Animal.TIGER -> R.string.animal_tiger
        Animal.CAT -> R.string.animal_cat
        Animal.GAUR -> R.string.animal_gaur
        Animal.DEER -> R.string.animal_deer
        Animal.BEAR -> R.string.animal_bear
        Animal.MONKEY -> R.string.animal_monkey
        Animal.WILD_DOG -> R.string.animal_wild_dog
        Animal.BIRD -> R.string.animal_bird
        Animal.REPTILE -> R.string.animal_reptile
        Animal.PAW -> R.string.animal_other
    }

    /** The round mark for the map: outlined for what others recorded, filled ([mine]) for what the user saw. */
    fun mark(animal: Animal, mine: Boolean, dark: Boolean, density: Float, dp: Float = 30f): Bitmap {
        val px = (dp * density).toInt()
        val bmp = createBitmap(px, px)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val ink = if (animal == Animal.TIGER) 0xFFB9500A.toInt() else 0xFF3F6B3C.toInt()
        val paper = if (dark) 0xFFD3CFC8.toInt() else 0xFFFFFFFF.toInt()
        val r = px / 2f
        p.color = if (mine) ink else paper
        c.drawCircle(r, r, r - density, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.2f * density
        p.color = if (mine) paper else ink
        c.drawCircle(r, r, r - density, p)
        val s = px * 0.66f / 24
        c.translate(r - 12 * s, r - 12 * s)
        c.scale(s, s)
        p.strokeWidth = 1.8f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        c.drawPath(PathParser.createPathFromPathData(paths.getValue(animal)), p)
        return bmp
    }
}
