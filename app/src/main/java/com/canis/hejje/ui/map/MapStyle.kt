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
     * Where it was night on the whole drive, for the lights: its areas (rings of lon, lat...). With
     * [parts] the map can also show a day alone and a night alone. [from] is one level beyond the
     * farthest the map zooms out: the lights are full from there on.
     */
    class Night(val from: Double, val areas: List<List<DoubleArray>>, val parts: Boolean = false)

    /** What the names and lights are drawn for: the whole drive, a day of it, or a night. */
    const val WHOLE = 0
    const val DAY = 1
    const val NIGHT = 2

    /** The layers shown only for [look]. */
    fun looks(look: Int) = listOf("town-light", "road-glow", "road-lit", "street-lit", "road-label", "place-small", "place-town", "place-city").map { "$it-$look" }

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
        background = "#F1EEEA", water = "#B4D0E0", green = "#BFD8AC", building = "#E8E4DF",
        roadMinor = "#FFFFFF", roadMajor = "#FFFFFF", motorway = "#E4DED6", rail = "#D8D3CD",
        boundary = "#C9C3BC", label = "#4D4843", labelMinor = "#6B655E", halo = "#F6F2EC",
    )
    private val dark = Colors(
        background = "#181B1E", water = "#0D2030", green = "#23442A", building = "#2A312D",
        roadMinor = "#3E4845", roadMajor = "#55615C", motorway = "#6C7867", rail = "#2A2E32",
        boundary = "#3A3F44", label = "#C4BFB9", labelMinor = "#A09B95", halo = "#181B1E",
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

    /** Which names a map carries: all of them, only towns and cities (for a small picture), or none. */
    enum class Names { ALL, TOWNS, NONE }

    /** The drawn woods, fields and parks, close up only: from farther off the land itself shows them, and has no straight edges. */
    fun close(most: Double) = """["interpolate",["linear"],["zoom"],10,0,12.5,$most]"""

    /** The heights the hills are shaded from. Half as sharp as they come: a quarter of the download, and hills are soft anyway. */
    const val HEIGHTS = """"dem":{"type":"raster-dem","tiles":["$DEM"],"tileSize":512,"encoding":"terrarium","maxzoom":13,"attribution":"Terrain Tiles: Mapzen, AWS Open Data"}"""

    /** The shaded hills. Unseen until the map has drawn what it is for, or there from the start with [strong]: their heights are not fetched before. */
    fun hills(dark: Boolean, strong: Float? = null) =
        """{"id":"$HILLS","type":"hillshade","source":"dem","layout":{"visibility":"${if (strong == null) "none" else "visible"}"},"paint":{"hillshade-exaggeration":${strong ?: 0},"hillshade-illumination-anchor":"map",""" +
            (if (dark) """"hillshade-shadow-color":"#000000","hillshade-highlight-color":"#6E7A70","hillshade-accent-color":"#05070A"}}"""
            else """"hillshade-shadow-color":"#4A4636","hillshade-highlight-color":"#FFFBEA","hillshade-accent-color":"#5E5844"}}""")

    /** @param withTiles false gives just the plain background (used when tiles are not wanted). */
    fun json(dark: Boolean, withTiles: Boolean = true, night: Night? = null, land: Season.Land? = null, names: Names = Names.ALL, /** Hills from the start, for a picture. */ hills: Float? = null): String {
        val c = if (night != null) real else if (dark) this.dark else light
        val layers = ArrayList<String>()
        fun hex(rgb: Int) = String.format(java.util.Locale.US, "#%06X", rgb)
        layers += """{"id":"background","type":"background","paint":{"background-color":"${land?.let { hex(it.ground) } ?: c.background}"}}"""
        if (withTiles) {
            fun fill(id: String, layer: String, color: String, filter: String? = null, minzoom: Int = 0, opacity: Any = 1.0) {
                layers += """{"id":"$id","type":"fill","source":"ofm","source-layer":"$layer","minzoom":$minzoom""" +
                    (filter?.let { ""","filter":$it""" } ?: "") + ""","paint":{"fill-color":"$color","fill-opacity":$opacity}}"""
            }
            fun line(id: String, layer: String, color: String, filter: String, width: String, minzoom: Int = 0, dash: String? = null) {
                layers += """{"id":"$id","type":"line","source":"ofm","source-layer":"$layer","minzoom":$minzoom,"filter":$filter,""" +
                    """"layout":{"line-cap":"round","line-join":"round"},"paint":{"line-color":"$color","line-width":$width""" +
                    (dash?.let { ""","line-dasharray":$it""" } ?: "") + "}}"
            }
            fun label(id: String, layer: String, filter: String, size: String, color: String, minzoom: Int = 0, maxzoom: Int = 24, line: Boolean = false, look: Int = -1) {
                if (night != null && look < 0) {
                    for (k in if (night.parts) WHOLE..NIGHT else WHOLE..WHOLE) label("$id-$k", layer, filter, size, color, minzoom, maxzoom, line, k)
                    return
                }
                // Light names where it was night, from the zoom where the night shows.
                val inside = if (look == WHOLE) within(night!!.areas) else null
                // In dark mode the day is dimmed too, so names are light everywhere.
                fun pick(atNight: String, day: String) =
                    if (look == NIGHT || night != null && dark) "\"$atNight\"" else if (inside == null) "\"$day\"" else """["step",["zoom"],"$day",${kotlin.math.ceil(night!!.from).toInt()},["case",$inside,"$atNight","$day"]]"""
                layers += """{"id":"$id","type":"symbol","source":"ofm","source-layer":"$layer","minzoom":$minzoom,"maxzoom":$maxzoom,"filter":$filter,""" +
                    """"layout":{"text-field":["coalesce",["get","name:latin"],["get","name"]],"text-font":["$FONT"],"text-size":$size,""" +
                    (if (line) """"symbol-placement":"line",""" else "") + """"text-max-width":8},""" +
                    """"paint":{"text-color":${pick("#E4E0EE", color)},"text-halo-color":${pick("#141A2A", c.halo)},"text-halo-width":1.2}}"""
            }
            fun w(vararg stops: Pair<Int, Double>) =
                """["interpolate",["exponential",1.5],["zoom"],${stops.joinToString(",") { "${it.first},${it.second}" }}]"""

            // On a drive's own map the land is colour alone: woods and fields drawn by hand on the street
            // map end in straight lines where the land itself does not.
            if (night == null) {
                fill("landcover", "landcover", c.green, """["in",["get","class"],["literal",["wood","grass","farmland"]]]""", opacity = close(0.6))
                fill("park", "park", c.green, opacity = close(0.9))
            }
            layers += hills(dark && night == null, hills)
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
                within(night.areas)?.let { layers += lights(WHOLE, it, night.from) { s -> w(*s) } }
                if (night.parts) layers += lights(NIGHT, null, night.from) { s -> w(*s) }
            }
            if (names == Names.ALL) {
                label(
                    "road-label", "transportation_name", """["in",["get","class"],["literal",["primary","secondary","tertiary","trunk","motorway","minor"]]]""",
                    "11", c.labelMinor, minzoom = 14, line = true,
                )
                label("place-small", "place", """["in",["get","class"],["literal",["suburb","neighbourhood","village","hamlet","quarter"]]]""", "11.5", c.labelMinor, minzoom = 11)
            }
            if (names != Names.NONE) {
                label("place-town", "place", """["==",["get","class"],"town"]""", "13", c.label, minzoom = 8)
                label("place-city", "place", """["==",["get","class"],"city"]""", "15", c.label, minzoom = 4, maxzoom = 14)
            }
        }
        val sources = if (withTiles) """"ofm":{"type":"vector","url":"$TILES","attribution":"$ATTRIBUTION"},$HEIGHTS""" else ""
        return """{"version":8,"name":"Hejje ${if (dark) "dark" else "light"}","glyphs":"$GLYPHS","sources":{$sources},"layers":[${layers.joinToString(",")}]}"""
    }

    private fun within(areas: List<List<DoubleArray>>): String? = if (areas.isEmpty()) null else
        areas.joinToString(",", """["within",{"type":"MultiPolygon","coordinates":[""", "]}]") { area ->
            area.joinToString(",", "[", "]") { r ->
                (0 until r.size / 2).joinToString(",", "[", "]") { "[" + num(r[2 * it]) + "," + num(r[2 * it + 1]) + "]" }
            }
        }

    private fun num(v: Double) = String.format(java.util.Locale.US, "%.4f", v)

    /**
     * Towns aglow and roads under street lights, where it was night ([inside]; null: everywhere). Kept low
     * and soft, for eyes in the dark; the small streets only from close up.
     */
    private fun lights(look: Int, inside: String?, from: Double, w: (Array<out Pair<Int, Double>>) -> String): List<String> {
        val here = inside?.let { ",$it" }.orEmpty()
        fun roads(vararg names: String) = """["all",["in",["get","class"],["literal",[${names.joinToString(",") { "\"$it\"" }}]]]$here]"""
        val main = roads("motorway", "primary", "secondary", "tertiary", "trunk")
        fun line(id: String, filter: String, min: Int, paint: String) =
            """{"id":"$id-$look","type":"line","source":"ofm","source-layer":"transportation","minzoom":$min,"filter":$filter,"layout":{"line-cap":"round","line-join":"round"},"paint":{$paint}}"""
        fun size(city: Int, town: Int) = """["match",["get","class"],"city",$city,$town]"""
        // Zoom stops must rise: for a long trip the fade in ends before 7, for a very short one after it.
        fun fade(vararg stops: Pair<Double, Double>): String {
            val at = stops.filter { it.first > from + 1.2 }
            val first = stops.lastOrNull { it.first <= from + 1.2 }?.second ?: stops.first().second
            return """["interpolate",["linear"],["zoom"],${from + 0.1},0,${from + 1.1},$first${at.joinToString("") { ",${it.first},${it.second}" }}]"""
        }
        // From far away a tile's roads are long lines that leave the night somewhere, so only scraps would be lit.
        return listOf(
            """{"id":"town-light-$look","type":"circle","source":"ofm","source-layer":"place","filter":["all",["in",["get","class"],["literal",["city","town"]]]$here],"paint":{""" +
                """"circle-color":"#E8AE6C","circle-blur":1,"circle-radius":["interpolate",["exponential",1.5],["zoom"],6,${size(18, 6)},10,${size(76, 28)},13,${size(240, 110)}],""" +
                """"circle-opacity":${fade(7.0 to 0.24, 10.0 to 0.18, 13.0 to 0.05)}}}""",
            line("road-glow", main, 11, """"line-color":"#DE9A52","line-blur":${w(arrayOf(7 to 1.0, 14 to 5.0, 17 to 12.0))},"line-width":${w(arrayOf(7 to 1.4, 12 to 5.0, 14 to 10.0, 17 to 24.0))},"line-opacity":${fade(11.0 to 0.0, 11.7 to 0.13, 14.0 to 0.18)}"""),
            line("road-lit", main, 11, """"line-color":"#E8BD82","line-width":${w(arrayOf(7 to 0.4, 12 to 1.2, 14 to 2.6, 18 to 12.0))},"line-opacity":${fade(11.0 to 0.0, 11.7 to 0.3, 14.0 to 0.38)}"""),
            line("street-lit", roads("minor"), 14, """"line-color":"#C7A47A","line-width":${w(arrayOf(14 to 1.0, 18 to 7.0))},"line-opacity":${fade(14.0 to 0.0, 14.8 to 0.24)}"""),
        )
    }
}
