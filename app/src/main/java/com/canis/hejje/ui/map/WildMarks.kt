package com.canis.hejje.ui.map

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.PointF
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.canis.hejje.domain.Animal
import com.canis.hejje.domain.Forest
import com.canis.hejje.ui.components.AnimalIcons
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngQuad
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.ImageSource
import kotlin.math.hypot

/**
 * An animal on the map: [mine] when the user saw it. [time] is when the drive went by. Where marks would
 * cover each other the lowest [rank] shows, the rest once zoomed in. [beside]: its place is on the road, so it stands next to it.
 */
data class WildMark(val id: String, val lat: Double, val lon: Double, val animal: Animal, val mine: Boolean, val time: Long, val rank: Int = 0, val beside: Boolean = false)

/** A place where tigers live, drawn in tiger stripes. [time] is when the drive went through. */
class TigerLand(val forest: Forest, val time: Long)

internal object WildLayers {
    fun bitmap(p: Forest.Picture): Bitmap = Bitmap.createBitmap(p.argb, p.width, p.height, Bitmap.Config.ARGB_8888)

    /** Tiger stripes on the land, over its light and under roads' names and the drive. They fade close in, where a single stripe would be a street wide. */
    fun stripes(style: Style, all: List<Pair<Forest.Picture, Bitmap>>) {
        var i = 0
        while (style.getSource("tiger-$i") != null) { style.removeLayer("tiger-$i"); style.removeSource("tiger-$i"); i++ }
        all.forEachIndexed { n, (p, bitmap) ->
            val b = p.box
            style.addSource(ImageSource("tiger-$n", LatLngQuad(LatLng(b.north, b.west), LatLng(b.north, b.east), LatLng(b.south, b.east), LatLng(b.south, b.west)), bitmap))
            style.addLayerBelow(
                RasterLayer("tiger-$n", "tiger-$n").withProperties(
                    PropertyFactory.rasterFadeDuration(0f),
                    PropertyFactory.rasterOpacity(Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(11.5, 1f), Expression.stop(14, 0f))),
                ),
                MapStyle.LIGHT_TOP,
            )
        }
    }

    fun sync(style: Style, marks: List<WildMark>, pin: WildMark?, dark: Boolean, density: Float) {
        draw(style, "wild", marks.filterNot { it.mine }, dark, density, 30f)
        draw(style, "wild-mine", marks.filter { it.mine }, dark, density, 30f)
        draw(style, "pin", listOfNotNull(pin), dark, density, PIN_DP)
    }

    private fun draw(style: Style, id: String, marks: List<WildMark>, dark: Boolean, density: Float, dp: Float) {
        if (marks.isEmpty() && style.getSource(id) == null) return
        fun image(m: WildMark) = "$id-${m.animal}-${m.mine}"
        for (m in marks) if (style.getImage(image(m)) == null) style.addImage(image(m), AnimalIcons.mark(m.animal, m.mine, dark, density, dp))
        val json = buildJsonObject {
            put("type", "FeatureCollection")
            putJsonArray("features") {
                for (m in marks) addJsonObject {
                    put("type", "Feature")
                    putJsonObject("properties") { put("icon", image(m)); put("id", m.id); put("rank", m.rank); put("beside", m.beside) }
                    putJsonObject("geometry") { put("type", "Point"); putJsonArray("coordinates") { add(m.lon); add(m.lat) } }
                }
            }
        }.toString()
        val source = style.getSourceAs<GeoJsonSource>(id)
        if (source != null) source.setGeoJson(json) else style.addSource(GeoJsonSource(id, json))
        style.removeLayer(id)
        style.addLayer(
            SymbolLayer(id, id).withProperties(
                // What others recorded gives way to each other; the user's own always shows.
                PropertyFactory.iconImage(Expression.get("icon")), PropertyFactory.iconAllowOverlap(id != "wild"), PropertyFactory.iconIgnorePlacement(id != "wild"),
                PropertyFactory.symbolSortKey(Expression.get("rank")),
                // Beside the road: on the other side than the marks of the sky.
                PropertyFactory.iconAnchor(Expression.switchCase(Expression.toBool(Expression.get("beside")), Expression.literal(Property.ICON_ANCHOR_RIGHT), Expression.literal(Property.ICON_ANCHOR_CENTER))),
                PropertyFactory.iconOffset(Expression.switchCase(Expression.toBool(Expression.get("beside")), Expression.literal(arrayOf(-10f, 0f)), Expression.literal(arrayOf(0f, 0f)))),
            ),
        )
    }
}

private const val PIN_DP = 44f

/** Lets the finger take hold of [pin] and drag it; every other touch stays the map's own. */
@SuppressLint("ClickableViewAccessibility") // The slider under the map does the same without a drag.
@Composable
internal fun PinDrag(view: MapView, map: MapLibreMap?, density: Float, pin: () -> WildMark?, onMove: (Double, Double) -> Unit) {
    DisposableEffect(view, map) {
        var offX = 0f
        var offY = 0f
        var held = false
        if (map != null) view.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> pin()?.let { p ->
                    val at = map.projection.toScreenLocation(LatLng(p.lat, p.lon))
                    offX = at.x - e.x
                    offY = at.y - e.y
                    held = hypot(offX, offY) <= 32 * density
                }
                MotionEvent.ACTION_MOVE -> if (held) map.projection.fromScreenLocation(PointF(e.x + offX, e.y + offY)).let { onMove(it.latitude, it.longitude) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (held) { held = false; return@setOnTouchListener true }
            }
            held
        }
        onDispose { view.setOnTouchListener(null) }
    }
}
