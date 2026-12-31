package org.maplibre.android.style.layers

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.expressions.css
import org.maplibre.android.style.expressions.json

object Property {
    const val VISIBLE = "visible"; const val NONE = "none"
    const val LINE_CAP_ROUND = "round"; const val LINE_CAP_BUTT = "butt"; const val LINE_JOIN_ROUND = "round"
    const val ICON_ANCHOR_LEFT = "left"; const val ICON_ANCHOR_RIGHT = "right"; const val ICON_ANCHOR_CENTER = "center"
    const val ICON_ANCHOR_BOTTOM_LEFT = "bottom-left"; const val ICON_ANCHOR_BOTTOM_RIGHT = "bottom-right"
    const val TEXT_ANCHOR_LEFT = "left"
}

class PropertyValue<T> internal constructor(internal val name: String, internal val value: JsonElement, internal val layout: Boolean)
class TransitionOptions(internal val duration: Long, internal val delay: Long)

object PropertyFactory {
    private fun paint(name: String, v: Any?) = PropertyValue<Any>(name, json(v), false)
    private fun layout(name: String, v: Any?) = PropertyValue<Any>(name, json(v), true)
    private fun colour(name: String, v: Any) = paint(name, if (v is Int) css(v) else v)

    fun visibility(v: String) = layout("visibility", v)
    fun lineCap(v: String) = layout("line-cap", v)
    fun lineJoin(v: String) = layout("line-join", v)
    fun lineSortKey(v: Expression) = layout("line-sort-key", v)
    fun lineColor(v: Any) = colour("line-color", v)
    fun lineWidth(v: Any) = paint("line-width", v)
    fun lineOpacity(v: Any) = paint("line-opacity", v)
    fun lineGradient(v: Expression) = paint("line-gradient", v)
    fun lineDasharray(v: Array<Float>) = paint("line-dasharray", v)
    fun fillColor(v: Any) = colour("fill-color", v)
    fun fillOpacity(v: Any) = paint("fill-opacity", v)
    fun fillTranslate(v: Array<Float>) = paint("fill-translate", v)
    fun circleRadius(v: Float) = paint("circle-radius", v)
    fun circleColor(v: Any) = colour("circle-color", v)
    fun circleOpacity(v: Any) = paint("circle-opacity", v)
    fun circleStrokeColor(v: Any) = colour("circle-stroke-color", v)
    fun circleStrokeWidth(v: Float) = paint("circle-stroke-width", v)
    fun backgroundColor(v: Any) = colour("background-color", v)
    fun rasterOpacity(v: Float) = paint("raster-opacity", v)
    fun rasterFadeDuration(v: Float) = paint("raster-fade-duration", v)
    fun hillshadeExaggeration(v: Float) = paint("hillshade-exaggeration", v)
    fun hillshadeIlluminationDirection(v: Any) = paint("hillshade-illumination-direction", if (v is Array<*>) v.first() else v)
    fun hillshadeShadowColor(v: Array<String>) = paint("hillshade-shadow-color", v.first())
    fun hillshadeHighlightColor(v: Array<String>) = paint("hillshade-highlight-color", v.first())
    fun hillshadeAccentColor(v: String) = paint("hillshade-accent-color", v)
    fun iconImage(v: Any) = layout("icon-image", v)
    fun iconAnchor(v: Any) = layout("icon-anchor", v)
    fun iconOffset(v: Any) = layout("icon-offset", v)
    fun iconAllowOverlap(v: Boolean) = layout("icon-allow-overlap", v)
    fun iconIgnorePlacement(v: Boolean) = layout("icon-ignore-placement", v)
    fun symbolSortKey(v: Expression) = layout("symbol-sort-key", v)
    fun textField(v: Any) = layout("text-field", v)
    fun textFont(v: Array<String>) = layout("text-font", v)
    fun textSize(v: Float) = layout("text-size", v)
    fun textAnchor(v: String) = layout("text-anchor", v)
    fun textOffset(v: Array<Float>) = layout("text-offset", v)
    fun textMaxWidth(v: Float) = layout("text-max-width", v)
    fun textOptional(v: Boolean) = layout("text-optional", v)
    fun textColor(v: Any) = colour("text-color", v)
    fun textHaloColor(v: Any) = colour("text-halo-color", v)
    fun textHaloWidth(v: Float) = paint("text-halo-width", v)
}

open class Layer(val id: String, private val type: String, private val source: String?) {
    /** The style it is on; until then its properties are gathered. */
    internal var style: Style? = null
    private val gathered = LinkedHashMap<String, PropertyValue<*>>()
    protected var filter: Expression? = null

    fun setProperties(vararg values: PropertyValue<*>) { for (v in values) style?.property(id, v.name, v.value) ?: gathered.put(v.name, v) }
    protected fun transition(name: String, t: TransitionOptions) = setProperties(PropertyValue<Any>("$name-transition", buildJsonObject { put("duration", t.duration); put("delay", t.delay) }, false))

    internal fun json() = buildJsonObject {
        put("id", id); put("type", type)
        source?.let { put("source", it) }
        filter?.let { put("filter", it.json) }
        for ((part, all) in gathered.values.groupBy { if (it.layout) "layout" else "paint" }) put(part, JsonObject(all.associate { it.name to it.value }))
    }

    internal companion object {
        /** A layer the style itself has. */
        fun of(o: JsonObject): Layer {
            val id = (o["id"] as JsonPrimitive).content
            return when ((o["type"] as JsonPrimitive).content) {
                "background" -> BackgroundLayer(id); "fill" -> FillLayer(id, ""); "line" -> LineLayer(id, ""); "symbol" -> SymbolLayer(id, ""); "circle" -> CircleLayer(id, "")
                "raster" -> RasterLayer(id, ""); "hillshade" -> HillshadeLayer(id, ""); else -> Layer(id, "", null)
            }
        }
    }
}

class BackgroundLayer(id: String) : Layer(id, "background", null) {
    var backgroundColorTransition = TransitionOptions(300, 0); set(value) { field = value; transition("background-color", value) }
}
class FillLayer(id: String, source: String) : Layer(id, "fill", source) {
    fun withProperties(vararg v: PropertyValue<*>) = apply { setProperties(*v) }
    var fillColorTransition = TransitionOptions(300, 0); set(value) { field = value; transition("fill-color", value) }
    var fillOpacityTransition = TransitionOptions(300, 0); set(value) { field = value; transition("fill-opacity", value) }
}
class LineLayer(id: String, source: String) : Layer(id, "line", source) {
    fun withProperties(vararg v: PropertyValue<*>) = apply { setProperties(*v) }
    var lineColorTransition = TransitionOptions(300, 0); set(value) { field = value; transition("line-color", value) }
    var lineOpacityTransition = TransitionOptions(300, 0); set(value) { field = value; transition("line-opacity", value) }
}
class CircleLayer(id: String, source: String) : Layer(id, "circle", source) {
    var circleOpacityTransition = TransitionOptions(300, 0); set(value) { field = value; transition("circle-opacity", value) }
    fun withProperties(vararg v: PropertyValue<*>) = apply { setProperties(*v) }
    fun withFilter(f: Expression) = apply { filter = f }
}
class SymbolLayer(id: String, source: String) : Layer(id, "symbol", source) {
    var textColorTransition = TransitionOptions(300, 0); set(value) { field = value; transition("text-color", value) }
    var textHaloColorTransition = TransitionOptions(300, 0); set(value) { field = value; transition("text-halo-color", value) }
    fun withProperties(vararg v: PropertyValue<*>) = apply { setProperties(*v) }
    fun withFilter(f: Expression) = apply { filter = f }
}
class RasterLayer(id: String, source: String) : Layer(id, "raster", source) {
    fun withProperties(vararg v: PropertyValue<*>) = apply { setProperties(*v) }
    var rasterOpacityTransition = TransitionOptions(300, 0); set(value) { field = value; transition("raster-opacity", value) }
}
class HillshadeLayer(id: String, source: String) : Layer(id, "hillshade", source) {
    var hillshadeExaggerationTransition = TransitionOptions(300, 0); set(value) { field = value; transition("hillshade-exaggeration", value) }
    var hillshadeShadowColorTransition = TransitionOptions(300, 0); set(value) { field = value; transition("hillshade-shadow-color", value) }
    var hillshadeHighlightColorTransition = TransitionOptions(300, 0); set(value) { field = value; transition("hillshade-highlight-color", value) }
    var hillshadeAccentColorTransition = TransitionOptions(300, 0); set(value) { field = value; transition("hillshade-accent-color", value) }
}
