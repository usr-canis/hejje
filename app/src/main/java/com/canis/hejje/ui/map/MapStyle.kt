package com.canis.hejje.ui.map

import com.canis.hejje.domain.Season

/**
 * The app's own muted map style, generated in code for light and dark mode so the route always
 * stands out. It is stored in the app (nothing to download), which lets the map show the route
 * on a plain background at once; OpenFreeMap tiles load underneath when the phone is online.
 *
 * Tiles: OpenFreeMap (https://openfreemap.org), OpenMapTiles schema, data (c) OpenStreetMap contributors.
 */
object MapStyle {
    /** The map credit's ⓘ (left, top, right, bottom px): its edge on the page's 20 dp margin, level with the chip at the bottom left. */
    fun creditMargins(context: android.content.Context, frame: MapFrame? = null): IntArray {
        val dp = context.resources.displayMetrics.density
        // With a button in the corner: just left of it, level with its middle.
        if (frame != null) return intArrayOf(0, 0, ((19 + MapButton.value + 12) * dp).toInt(), ((MapEdge.value + 16 + frame.bottom.value + frame.cover.value / 2) * dp).toInt())
        return intArrayOf(0, 0, (19 * dp).toInt(), (20 * dp).toInt())
    }

    /**
     * Where it was night on a drive, for the lights: for each way its areas (rings of lon, lat...).
     * [from] is one level beyond the farthest the map zooms out: the lights are full from there on.
     */
    class Night(val from: Double, val ways: List<List<List<DoubleArray>>>)

    /** The layers that belong to one way ([w] 0 or 1) and are shown only with it. */
    fun wayLayers(w: Int) = listOf("town-light", "road-glow", "road-lit", "street-lit", "road-label", "place-small", "place-town", "place-city").map { "$it-$w" }

    /** An empty layer the pictures of light go under. */
    const val LIGHT_TOP = "light-top"

    /** The shaded hills. */
    const val HILLS = "hills"
    const val DEM = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"

    /** The buildings' shadows: layer, from which height in metres, and how many times as long as a low house's. */
    val SHADOWS = listOf(Triple("shadow", 0, 1.0), Triple("shadow-mid", 14, 2.0), Triple("shadow-high", 28, 3.2))

    private class Colors(
        val background: String, val water: String, val green: String, val building: String,
        val roadMinor: String, val roadMajor: String, val motorway: String, val rail: String,
        val boundary: String, val label: String, val labelMinor: String, val halo: String,
    )

    private val light = Colors(
        background = "#F1EEEA", water = "#D5DDE3", green = "#E3E8DD", building = "#E8E4DF",
        roadMinor = "#FFFFFF", roadMajor = "#FFFFFF", motorway = "#E4DED6", rail = "#D8D3CD",
        boundary = "#C9C3BC", label = "#6F6963", labelMinor = "#9A948E", halo = "#F1EEEA",
    )
    private val dark = Colors(
        background = "#181B1E", water = "#11161B", green = "#1B211E", building = "#1F2326",
        roadMinor = "#262A2E", roadMajor = "#2E3337", motorway = "#383E43", rail = "#2A2E32",
        boundary = "#3A3F44", label = "#8E8984", labelMinor = "#6A6661", halo = "#181B1E",
    )

    /** The country as the eye sees it by day; the light of the drive is laid over it. */
    private val real = Colors(
        background = "#F1EEE6", water = "#A9CBE0", green = "#BFD6AE", building = "#E2DACD",
        roadMinor = "#FFFFFF", roadMajor = "#FFFFFF", motorway = "#F2D79C", rail = "#CFC8BF",
        boundary = "#B9B1A7", label = "#4D4843", labelMinor = "#5F5953", halo = "#F6F2EC",
    )

    const val TILES = "https://tiles.openfreemap.org/planet"
    /**
     * Label glyphs made from Roboto, the phone's system font, shipped with the app (assets/glyphs),
     * so map names match the rest of the app and need no download.
     */
    const val GLYPHS = "asset://glyphs/{fontstack}/{range}.pbf"
    const val FONT = "Roboto-Regular"
    const val FONT_BOLD = "Roboto-Bold"
    const val ATTRIBUTION = "OpenFreeMap © OpenMapTiles Data from OpenStreetMap"

    fun backgroundColor(dark: Boolean): String = (if (dark) this.dark else light).background

    /** @param withTiles false gives just the plain background (used when tiles are not wanted). */
    fun json(dark: Boolean, withTiles: Boolean = true, night: Night? = null, land: Season.Land? = null): String {
        val c = if (night != null) real else if (dark) this.dark else light
        val layers = ArrayList<String>()
        fun hex(rgb: Int) = String.format(java.util.Locale.US, "#%06X", rgb)
        layers += """{"id":"background","type":"background","paint":{"background-color":"${land?.let { hex(it.ground) } ?: c.background}"}}"""
        if (withTiles) {
            fun fill(id: String, layer: String, color: String, filter: String? = null, minzoom: Int = 0, opacity: Double = 1.0) {
                layers += """{"id":"$id","type":"fill","source":"ofm","source-layer":"$layer","minzoom":$minzoom""" +
                    (filter?.let { ""","filter":$it""" } ?: "") + ""","paint":{"fill-color":"$color","fill-opacity":$opacity}}"""
            }
            fun line(id: String, layer: String, color: String, filter: String, width: String, minzoom: Int = 0, dash: String? = null) {
                layers += """{"id":"$id","type":"line","source":"ofm","source-layer":"$layer","minzoom":$minzoom,"filter":$filter,""" +
                    """"layout":{"line-cap":"round","line-join":"round"},"paint":{"line-color":"$color","line-width":$width""" +
                    (dash?.let { ""","line-dasharray":$it""" } ?: "") + "}}"
            }
            fun label(id: String, layer: String, filter: String, size: String, color: String, minzoom: Int = 0, maxzoom: Int = 24, line: Boolean = false, way: Int = -1) {
                if (night != null && way < 0) {
                    night.ways.indices.forEach { label("$id-$it", layer, filter, size, color, minzoom, maxzoom, line, it) }
                    return
                }
                // Light names where it was night, from the zoom where the night shows.
                val inside = if (way < 0) null else within(night!!.ways[way])
                // In dark mode the day is dimmed too, so names are light everywhere.
                fun pick(atNight: String, day: String) =
                    if (night != null && dark) "\"$atNight\"" else if (inside == null) "\"$day\"" else """["step",["zoom"],"$day",${kotlin.math.ceil(night!!.from).toInt()},["case",$inside,"$atNight","$day"]]"""
                layers += """{"id":"$id","type":"symbol","source":"ofm","source-layer":"$layer","minzoom":$minzoom,"maxzoom":$maxzoom,"filter":$filter,""" +
                    """"layout":{"text-field":["coalesce",["get","name:latin"],["get","name"]],"text-font":["$FONT"],"text-size":$size,""" +
                    (if (line) """"symbol-placement":"line",""" else "") + """"text-max-width":8},""" +
                    """"paint":{"text-color":${pick("#E4E0EE", color)},"text-halo-color":${pick("#141A2A", c.halo)},"text-halo-width":1.2}}"""
            }
            fun w(vararg stops: Pair<Int, Double>) =
                """["interpolate",["exponential",1.5],["zoom"],${stops.joinToString(",") { "${it.first},${it.second}" }}]"""

            if (land != null) {
                // The land from above, in the colours of its season.
                fill("town", "landuse", hex(land.town), """["in",["get","class"],["literal",["residential","suburb","neighbourhood","commercial","industrial","retail"]]]""", opacity = 0.8)
                fill("landcover", "landcover", hex(land.grass), """["==",["get","class"],"grass"]""", opacity = 0.9)
                fill("farmland", "landcover", hex(land.farm), """["==",["get","class"],"farmland"]""", opacity = 0.9)
                fill("wood", "landcover", hex(land.wood), """["==",["get","class"],"wood"]""", opacity = 0.9)
            } else if (night != null) {
                fill("landcover", "landcover", "#DDE8CC", """["in",["get","class"],["literal",["grass","farmland"]]]""", opacity = 0.8)
                fill("wood", "landcover", "#C2D8B2", """["==",["get","class"],"wood"]""", opacity = 0.8)
            } else {
                fill("landcover", "landcover", c.green, """["in",["get","class"],["literal",["wood","grass","farmland"]]]""", opacity = 0.6)
            }
            fill("park", "park", land?.let { hex(it.park) } ?: c.green, opacity = if (night != null) 0.55 else 1.0)
            // The hills come in once the drive is on the map: their heights are not fetched before.
            if (land != null) {
                layers += """{"id":"$HILLS","type":"hillshade","source":"dem","layout":{"visibility":"none"},"paint":{"hillshade-exaggeration":0,"hillshade-illumination-anchor":"map",""" +
                    """"hillshade-shadow-color":"#4A4636","hillshade-highlight-color":"#FFFBEA","hillshade-accent-color":"#5E5844"}}"""
            }
            fill("water", "water", c.water)
            line("waterway", "waterway", c.water, """["==",["geometry-type"],"LineString"]""", w(8 to 0.5, 14 to 2.0), minzoom = 8)
            // Shadows fall from the buildings once the sun is known (moved by the map).
            // Taller ones cast a longer one, in steps.
            if (night != null) SHADOWS.forEach { (id, above, _) ->
                fill(id, "building", "#5A4B3A", if (above > 0) """[">=",["coalesce",["get","render_height"],0],$above]""" else null, minzoom = 13, opacity = 0.0)
            }
            fill("building", "building", c.building, minzoom = if (night != null) 13 else 14)
            line("rail", "transportation", c.rail, """["==",["get","class"],"rail"]""", w(10 to 0.5, 16 to 1.5), minzoom = 10, dash = "[3,3]")
            line(
                "road-minor", "transportation", c.roadMinor,
                """["in",["get","class"],["literal",["minor","service","track","path"]]]""", w(12 to 0.5, 14 to 2.0, 18 to 12.0), minzoom = 12,
            )
            line(
                "road-major", "transportation", c.roadMajor,
                """["in",["get","class"],["literal",["primary","secondary","tertiary","trunk"]]]""", w(7 to 0.5, 12 to 2.0, 14 to 4.0, 18 to 18.0), minzoom = 7,
            )
            line("motorway", "transportation", c.motorway, """["==",["get","class"],"motorway"]""", w(5 to 0.6, 12 to 2.5, 14 to 5.0, 18 to 20.0), minzoom = 5)
            line("boundary", "boundary", c.boundary, """["<=",["get","admin_level"],4]""", w(2 to 0.5, 10 to 1.2), dash = "[4,3]")
            if (night != null) {
                layers += """{"id":"$LIGHT_TOP","type":"background","paint":{"background-color":"#000000","background-opacity":0}}"""
                night.ways.forEachIndexed { way, areas -> if (areas.isNotEmpty()) layers += lights(way, within(areas)!!, night.from) { w(*it) } }
            }
            label(
                "road-label", "transportation_name", """["in",["get","class"],["literal",["primary","secondary","tertiary","trunk","motorway","minor"]]]""",
                "11", c.labelMinor, minzoom = 14, line = true,
            )
            label("place-small", "place", """["in",["get","class"],["literal",["suburb","neighbourhood","village","hamlet","quarter"]]]""", "11.5", c.labelMinor, minzoom = 11)
            label("place-town", "place", """["==",["get","class"],"town"]""", "13", c.label, minzoom = 8)
            label("place-city", "place", """["==",["get","class"],"city"]""", "15", c.label, minzoom = 4, maxzoom = 14)
        }
        val sources = if (withTiles) """"ofm":{"type":"vector","url":"$TILES","attribution":"$ATTRIBUTION"}""" +
            // Half as sharp as they come: a quarter of the download, and hills are soft anyway.
            (if (land != null) ""","dem":{"type":"raster-dem","tiles":["$DEM"],"tileSize":512,"encoding":"terrarium","maxzoom":13,"attribution":"Terrain Tiles: Mapzen, AWS Open Data"}""" else "") else ""
        return """{"version":8,"name":"Hejje ${if (dark) "dark" else "light"}","glyphs":"$GLYPHS","sources":{$sources},"layers":[${layers.joinToString(",")}]}"""
    }

    private fun within(areas: List<List<DoubleArray>>): String? = if (areas.isEmpty()) null else
        areas.joinToString(",", """["within",{"type":"MultiPolygon","coordinates":[""", "]}]") { area ->
            area.joinToString(",", "[", "]") { r ->
                (0 until r.size / 2).joinToString(",", "[", "]") { "[" + num(r[2 * it]) + "," + num(r[2 * it + 1]) + "]" }
            }
        }

    private fun num(v: Double) = String.format(java.util.Locale.US, "%.4f", v)

    /** Towns aglow and roads under street lights, only where it was night. */
    private fun lights(way: Int, inside: String, from: Double, w: (Array<out Pair<Int, Double>>) -> String): List<String> {
        fun roads(vararg names: String) = """["all",["in",["get","class"],["literal",[${names.joinToString(",") { "\"$it\"" }}]]],$inside]"""
        val main = roads("motorway", "primary", "secondary", "tertiary", "trunk")
        fun line(id: String, filter: String, min: Int, paint: String) =
            """{"id":"$id-$way","type":"line","source":"ofm","source-layer":"transportation","minzoom":$min,"filter":$filter,"layout":{"line-cap":"round","line-join":"round"},"paint":{$paint}}"""
        fun size(city: Int, town: Int) = """["match",["get","class"],"city",$city,$town]"""
        // Zoom stops must rise: for a long trip the fade in ends before 7, for a very short one after it.
        fun fade(vararg stops: Pair<Double, Double>): String {
            val at = stops.filter { it.first > from + 1.2 }
            val first = stops.lastOrNull { it.first <= from + 1.2 }?.second ?: stops.first().second
            return """["interpolate",["linear"],["zoom"],${from + 0.1},0,${from + 1.1},$first${at.joinToString("") { ",${it.first},${it.second}" }}]"""
        }
        // From far away a tile's roads are long lines that leave the night somewhere, so only scraps would be lit.
        return listOf(
            """{"id":"town-light-$way","type":"circle","source":"ofm","source-layer":"place","filter":["all",["in",["get","class"],["literal",["city","town"]]],$inside],"paint":{""" +
                """"circle-color":"#FFB65C","circle-blur":1,"circle-radius":["interpolate",["exponential",1.5],["zoom"],6,${size(20, 7)},10,${size(90, 34)},13,${size(320, 140)}],""" +
                """"circle-opacity":${fade(7.0 to 0.36, 10.0 to 0.28, 13.0 to 0.08)}}}""",
            line("road-glow", main, 11, """"line-color":"#FFA63D","line-blur":${w(arrayOf(7 to 1.5, 14 to 9.0, 17 to 24.0))},"line-width":${w(arrayOf(7 to 2.0, 12 to 8.0, 14 to 18.0, 17 to 46.0))},"line-opacity":${fade(11.0 to 0.0, 11.7 to 0.3, 14.0 to 0.42)}"""),
            line("road-lit", main, 11, """"line-color":"#FFD596","line-width":${w(arrayOf(7 to 0.4, 12 to 1.3, 14 to 3.0, 18 to 14.0))},"line-opacity":${fade(11.0 to 0.0, 11.7 to 0.5, 14.0 to 0.62)}"""),
            line("street-lit", roads("minor"), 12, """"line-color":"#E9B878","line-width":${w(arrayOf(12 to 0.4, 14 to 1.3, 18 to 9.0))},"line-opacity":${fade(12.0 to 0.4)}"""),
        )
    }
}
