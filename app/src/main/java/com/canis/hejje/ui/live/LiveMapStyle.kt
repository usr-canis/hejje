package com.canis.hejje.ui.live

import com.canis.hejje.domain.Sun
import com.canis.hejje.ui.map.MapGround
import com.canis.hejje.ui.map.MapStyle

/** The live map's colours (#RRGGBB): deep forest, and the drive in a tiger's stripes. */
internal class LiveColors(
    val dark: Boolean,
    val background: String, val water: String, val green: String, val building: String, val buildingTop: String,
    val roadMinor: String, val roadMajor: String, val motorway: String, /** Outlines the roads. */ val casing: String, val rail: String,
    val label: String, val labelMinor: String, val halo: String,
    val route: String, val routeCasing: String, val stripes: String, val place: String,
) {
    val land get() = if (dark) MapGround.LIVE_NIGHT else MapGround.LIVE_DAY

    companion object {
        private val DAY = LiveColors(
            dark = false, background = "#E6EAD8", water = "#AECBD0", green = "#B9CFA3", building = "#D9DCC8", buildingTop = "#CDD1BA",
            roadMinor = "#FBFBF3", roadMajor = "#FFFDF0", motorway = "#D9C98F", casing = "#B4BFA0", rail = "#BBC2AC",
            label = "#2B3A27", labelMinor = "#5D6B55", halo = "#F0F3E6", route = "#F07A1A", routeCasing = "#FFFFFF", stripes = "#1B1712", place = "#B4480F",
        )
        private val NIGHT = LiveColors(
            dark = true, background = "#0E1A13", water = "#0C1D24", green = "#14271A", building = "#18251C", buildingTop = "#213126",
            roadMinor = "#24352A", roadMajor = "#3C5342", motorway = "#6E6A3E", casing = "#0A130D", rail = "#203026",
            label = "#DDE6D3", labelMinor = "#93A48E", halo = "#0E1A13", route = "#FF8A1F", routeCasing = "#0A120D", stripes = "#17110A", place = "#FFA552",
        )

        fun of(dark: Boolean) = if (dark) NIGHT else DAY

        /** Whether the sun is down at this place: the map is dark then, whatever the app's theme. */
        fun night(lat: Double, lon: Double, at: Long) = Sun.position(lat, lon, at).first < SUNSET
        /** The sun's height at sunset, degrees. */
        private const val SUNSET = -0.833
    }
}

/**
 * The live map's style JSON. Names are kept few and large: main road names from zoom 14, other
 * streets from 16, areas and towns at their zooms. Two nearly invisible layers let the map be
 * asked which road and area the vehicle is on ([ROAD_QUERY], [AREA_QUERY]); the drive's route and the
 * user's places are GeoJSON sources filled in by [LiveMap].
 */
internal object LiveMapStyle {
    const val ROUTE = "route"
    /** The last stretch of the drive, redrawn as the vehicle moves (the long line is not). */
    const val TIP = "route-tip"
    /** The drive's stripes, each a short line fixed to the road, and the part long behind that is only dashed. */
    const val STRIPES = "stripes"
    const val OLD = "route-old"
    /** How much of the way from one stripe to the next is black. */
    const val STRIPE = 0.36
    /** How strongly roads show through raised buildings. */
    private const val XRAY = 0.35
    const val ROAD_NAME = "road-name"
    const val STREET_NAME = "road-name-minor"
    /** The map itself, as a source. */
    const val MAP = "ofm"
    const val PLACES = "places"
    const val ROAD_QUERY = "road-query"
    const val AREA_QUERY = "area-query"
    const val PLACE_NAME = "place-name"
    private const val EMPTY = """{"type":"FeatureCollection","features":[]}"""
    private const val NAME = """["coalesce",["get","name:latin"],["get","name"]]"""

    /** The names of main roads, or of the smaller ones ([street]), but not of [roads]: they lie under the drive's line, and the page says the one driven. */
    fun namesBut(roads: List<String>, street: Boolean = false): String {
        val kind = """["in",["get","class"],["literal",[${if (street) "\"tertiary\",\"minor\"" else "\"primary\",\"secondary\",\"trunk\",\"motorway\""}]]]"""
        return if (roads.isEmpty()) kind else """["all",$kind,["!",["in",$NAME,["literal",${org.json.JSONArray(roads)}]]]]"""
    }

    fun json(c: LiveColors, buildings3d: Boolean): String {
        val layers = ArrayList<String>()
        fun w(vararg stops: Pair<Int, Double>) =
            """["interpolate",["exponential",1.5],["zoom"],${stops.joinToString(",") { "${it.first},${it.second}" }}]"""
        fun fill(id: String, layer: String, color: String, filter: String? = null, minzoom: Int = 0, opacity: Any = 1.0) {
            layers += """{"id":"$id","type":"fill","source":"ofm","source-layer":"$layer","minzoom":$minzoom""" +
                (filter?.let { ""","filter":$it""" } ?: "") + ""","paint":{"fill-color":"$color","fill-opacity":$opacity}}"""
        }
        fun line(id: String, layer: String, color: String, filter: String, width: String, minzoom: Int = 0, dash: String? = null, blur: Double = 0.0, opacity: Double = 1.0) {
            layers += """{"id":"$id","type":"line","source":"ofm","source-layer":"$layer","minzoom":$minzoom,"filter":$filter,""" +
                """"layout":{"line-cap":"round","line-join":"round"},"paint":{"line-color":"$color","line-width":$width,"line-opacity":$opacity""" +
                (if (blur > 0) ""","line-blur":$blur""" else "") + (dash?.let { ""","line-dasharray":$it""" } ?: "") + "}}"
        }
        fun label(id: String, layer: String, filter: String, size: String, color: String, minzoom: Number, maxzoom: Number = 24, line: Boolean = false, bold: Boolean = false) {
            layers += """{"id":"$id","type":"symbol","source":"ofm","source-layer":"$layer","minzoom":$minzoom,"maxzoom":$maxzoom,"filter":$filter,""" +
                """"layout":{"text-field":$NAME,"text-font":["${if (bold) MapStyle.FONT_BOLD else MapStyle.FONT}"],"text-size":$size,""" +
                (if (line) """"symbol-placement":"line","text-padding":40,""" else """"text-padding":8,""") + """"text-max-width":9},""" +
                """"paint":{"text-color":"$color","text-halo-color":"${c.halo}","text-halo-width":1.8}}"""
        }
        val minor = """["in",["get","class"],["literal",["minor","service"]]]"""
        val major = """["in",["get","class"],["literal",["primary","secondary","tertiary","trunk"]]]"""
        val motorway = """["==",["get","class"],"motorway"]"""
        val minorW = w(12 to 0.6, 14 to 2.5, 18 to 14.0)
        val majorW = w(7 to 0.6, 12 to 2.5, 14 to 5.0, 18 to 22.0)
        val motorwayW = w(5 to 0.8, 12 to 3.0, 14 to 6.0, 18 to 24.0)

        layers += """{"id":"background","type":"background","paint":{"background-color":"${c.background}"}}"""
        fill("landcover", "landcover", c.green, """["in",["get","class"],["literal",["wood","grass","farmland"]]]""", opacity = MapStyle.close(0.6))
        fill("park", "park", c.green, opacity = MapStyle.close(0.9))
        layers += MapStyle.hills(c.dark)
        fill("water", "water", c.water)
        line("waterway", "waterway", c.water, """["==",["geometry-type"],"LineString"]""", w(8 to 0.5, 14 to 2.0), minzoom = 8)
        if (!buildings3d) fill("building", "building", c.building, minzoom = 15)
        line("rail", "transportation", c.rail, """["==",["get","class"],"rail"]""", w(10 to 0.5, 16 to 1.5), minzoom = 10, dash = "[3,3]")
        line("road-minor-casing", "transportation", c.casing, minor, w(12 to 1.0, 14 to 3.5, 18 to 16.0), minzoom = 13)
        line("road-major-casing", "transportation", c.casing, major, w(7 to 1.0, 12 to 3.5, 14 to 6.5, 18 to 24.0), minzoom = 9)
        line("motorway-casing", "transportation", c.casing, motorway, w(5 to 1.2, 12 to 4.0, 14 to 7.5, 18 to 26.0), minzoom = 7)
        line("road-minor", "transportation", c.roadMinor, minor, minorW, minzoom = 12)
        line("road-major", "transportation", c.roadMajor, major, majorW, minzoom = 7)
        line("motorway", "transportation", c.motorway, motorway, motorwayW, minzoom = 5)
        // Asked which road the vehicle is on: drawn so faintly it can't be seen.
        line(ROAD_QUERY, "transportation_name", c.background, """["has","name"]""", w(10 to 6.0, 18 to 30.0), minzoom = 10, opacity = 0.01)
        layers += """{"id":"$AREA_QUERY","type":"circle","source":"ofm","source-layer":"place",""" +
            """"filter":["in",["get","class"],["literal",["suburb","neighbourhood","quarter","village","hamlet","town","city"]]],""" +
            """"paint":{"circle-radius":2,"circle-color":"${c.background}","circle-opacity":0.01}}"""

        if (buildings3d) {
            // Raised buildings over the roads, and the roads faintly through them.
            layers += """{"id":"building","type":"fill-extrusion","source":"ofm","source-layer":"building","minzoom":14,""" +
                """"paint":{"fill-extrusion-color":"${c.buildingTop}","fill-extrusion-opacity":0.7,""" +
                """"fill-extrusion-height":["coalesce",["get","render_height"],8],"fill-extrusion-base":["coalesce",["get","render_min_height"],0]}}"""
            line("road-major-xray", "transportation", c.roadMajor, major, majorW, minzoom = 15, opacity = XRAY)
            line("motorway-xray", "transportation", c.motorway, motorway, motorwayW, minzoom = 15, opacity = XRAY)
        }
        // The drive so far, over everything but names: a building never hides it.
        val routeW = w(10 to 4.0, 14 to 7.0, 16 to 10.0, 18 to 15.0)
        val casingW = w(10 to 6.5, 14 to 11.0, 16 to 15.0, 18 to 21.0)
        fun drive(id: String, source: String, color: String, width: String, cap: String, dash: String = "") {
            layers += """{"id":"$id","type":"line","source":"$source","layout":{"line-cap":"$cap","line-join":"round"},""" +
                """"paint":{"line-color":"$color","line-width":$width$dash}}"""
        }
        drive("route-casing", ROUTE, c.routeCasing, casingW, "round")
        drive("tip-casing", TIP, c.routeCasing, casingW, "round")
        drive("route", ROUTE, c.route, routeW, "round")
        drive("tip", TIP, c.route, routeW, "round")
        drive("old-stripes", OLD, c.stripes, routeW, "butt", ""","line-dasharray":[0.38,0.68]""")
        drive("stripes", STRIPES, c.stripes, routeW, "butt")

        // Few names, large: main roads from zoom 14, side streets only when close in.
        label(STREET_NAME, "transportation_name", namesBut(emptyList(), street = true), "14", c.labelMinor, minzoom = 16.5, line = true)
        label(ROAD_NAME, "transportation_name", namesBut(emptyList()),
            w(14 to 14.0, 18 to 18.0), c.label, minzoom = 14, line = true, bold = true)
        label("area-name", "place", """["in",["get","class"],["literal",["suburb","quarter","village"]]]""", "15", c.labelMinor, minzoom = 12, maxzoom = 16.5)
        label("town-name", "place", """["==",["get","class"],"town"]""", "16", c.label, minzoom = 9, maxzoom = 15, bold = true)
        label("city-name", "place", """["==",["get","class"],"city"]""", "18", c.label, minzoom = 4, maxzoom = 13, bold = true)

        // The user's places, always shown with their full names.
        layers += """{"id":"place-dot","type":"circle","source":"$PLACES","paint":{"circle-radius":8,"circle-color":"${c.place}",""" +
            """"circle-stroke-color":"${c.halo}","circle-stroke-width":2.5}}"""
        layers += """{"id":"$PLACE_NAME","type":"symbol","source":"$PLACES","layout":{"text-field":["get","name"],"text-font":["${MapStyle.FONT_BOLD}"],""" +
            """"text-size":17,"text-max-width":16,"text-anchor":"top","text-offset":[0,0.9],"text-allow-overlap":true,"text-ignore-placement":true},""" +
            """"paint":{"text-color":"${c.label}","text-halo-color":"${c.halo}","text-halo-width":2}}"""

        val sources = """"ofm":{"type":"vector","url":"${MapStyle.TILES}","attribution":"${MapStyle.ATTRIBUTION}"},${MapStyle.HEIGHTS},""" +
            listOf(ROUTE, TIP, OLD, STRIPES, PLACES).joinToString(",") { """"$it":{"type":"geojson","data":$EMPTY}""" }
        return """{"version":8,"name":"Hejje live","glyphs":"${MapStyle.GLYPHS}","sources":{$sources},"layers":[${layers.joinToString(",")}]}"""
    }
}
