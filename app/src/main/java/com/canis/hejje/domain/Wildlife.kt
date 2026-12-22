package com.canis.hejje.domain

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot

/** The animals there is a drawing for; [PAW] stands for any other. */
enum class Animal { ELEPHANT, TIGER, CAT, GAUR, DEER, BEAR, MONKEY, WILD_DOG, BIRD, REPTILE, PAW }

/**
 * What others recorded along the wild parts of a drive, in the months around it. It never says that
 * something was seen on the drive, and never shows where a rare animal was.
 */
object Wildlife {
    /** A record of an animal. [hidden]: its place was blurred on purpose, over the [CELL] it lies in. */
    @Serializable
    class Record(val name: String, val sci: String, val group: Char, val lat: Double, val lon: Double, val hidden: Boolean, val year: Int)

    class Species(val name: String, val sci: String, val animal: Animal, val count: Int)

    /** A wild part of the drive. [lat], [lon] is the middle of it, on the road. */
    class Stretch(val points: List<DriveLight.At>, val km: Double, val kind: LandCover.Kind, val reserve: String?) {
        private val mid = points[points.size / 2]
        val lat get() = mid.lat
        val lon get() = mid.lon
        val time get() = mid.time
        val from get() = points.first().time
        val to get() = points.last().time
    }

    /** What was recorded along [stretch]: [near] the road, and [hidden] somewhere in the area. [mark] is the animal shown on the map; none when nothing was recorded. */
    class Found(val stretch: Stretch, val near: List<Species>, val hidden: List<Species>, val years: IntRange, val mark: Animal?) {
        /** All of it, the marked animal first. */
        val all: List<Species> = (near + hidden).groupBy { it.sci }.map { (_, l) -> Species(l[0].name, l[0].sci, l[0].animal, l.sumOf { it.count }) }.sortedWith(compareBy<Species> { it.animal != mark }.then(ORDER))
    }

    /** The animals of [f] that get a mark on the map: one for each kind of drawing, the place's own first. */
    fun shown(f: Found): List<Animal> = f.all.map { it.animal }.distinct().take(SHOWN)

    /** Tigers live here: a tiger reserve, or a forest where one was recorded. */
    fun tigers(f: Found): Boolean = f.stretch.reserve != null || f.all.any { it.animal == Animal.TIGER }

    private val WILD = setOf(
        LandCover.Kind.EVERGREEN, LandCover.Kind.DECIDUOUS, LandCover.Kind.MIXED, LandCover.Kind.SHRUB, LandCover.Kind.SAVANNA, LandCover.Kind.GRASS, LandCover.Kind.WETLAND,
    )

    fun wild(kind: LandCover.Kind?) = kind in WILD

    /** Points about [STEP_KM] apart along the drive, with how far each stands for. */
    private class Step(val at: DriveLight.At, val km: Double, val key: String?, val kind: LandCover.Kind?)

    /**
     * The wild parts of a drive: forest, scrub, grassland and wetland by [kind], and [reserves] whatever
     * grows there. Never towns or fields. At most [MOST], the longest, in the order they were driven.
     */
    fun stretches(pieces: List<List<DriveLight.At>>, reserves: List<Reserve>, kind: (Double, Double) -> LandCover.Kind?): List<Stretch> {
        val steps = ArrayList<Step>()
        var before: DriveLight.At? = null
        for (p in pieces) {
            var since = 0.0
            // What lies between two recorded pieces is not known.
            if (p.isNotEmpty()) before?.let { b -> steps += Step(p[0], Geo.distance(b.lat, b.lon, p[0].lat, p[0].lon) / 1000, null, null) }
            before = p.lastOrNull() ?: before
            for (i in p.indices) {
                if (i > 0) since += Geo.distance(p[i - 1].lat, p[i - 1].lon, p[i].lat, p[i].lon) / 1000
                if (i > 0 && since < STEP_KM && i < p.size - 1) continue
                val r = Reserves.at(p[i].lat, p[i].lon, reserves)?.name
                val k = kind(p[i].lat, p[i].lon)
                steps += Step(p[i], since, r ?: if (k in WILD) "" else null, k)
                since = 0.0
            }
        }
        class Run(val key: String, val steps: MutableList<Step>) { val km get() = this.steps.sumOf { it.km } }
        val runs = ArrayList<Run>()
        var gap = 0.0
        for (s in steps) {
            if (s.key == null) { gap += s.km; continue }
            val last = runs.lastOrNull()
            if (last != null && last.key == s.key && gap <= GAP_KM) last.steps += s else runs += Run(s.key, mutableListOf(s))
            gap = 0.0
        }
        val out = ArrayList<Stretch>()
        fun land(r: Run) = r.steps.mapNotNull { it.kind }.filter { it in WILD }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: LandCover.Kind.MIXED
        // A reserve is one place, however often the road leaves it.
        for ((name, parts) in runs.filter { it.key != "" }.groupBy { it.key }) {
            val km = parts.sumOf { it.km }
            if (km >= MIN_RESERVE_KM) parts.maxBy { it.km }.let { out += Stretch(it.steps.map { s -> s.at }, km, land(it), name) }
        }
        for (r in runs.filter { it.key == "" && it.km >= MIN_KM }.sortedByDescending { it.km }) {
            if (out.count { it.reserve == null } >= MOST) break
            // The way back through the same forest is not another one.
            val again = r.steps.count { s -> out.any { o -> o.points.any { Geo.distance(it.lat, it.lon, s.at.lat, s.at.lon) < AGAIN_M } } }
            if (again <= r.steps.size * 0.6) out += Stretch(r.steps.map { it.at }, r.km, land(r), null)
        }
        return out.sortedWith(compareBy({ it.reserve == null }, { -it.km })).take(MOST).sortedBy { it.from }
    }

    /** What [records] say about each of [stretches]; those with nothing are left out, except a reserve: that alone is worth knowing. */
    fun found(stretches: List<Stretch>, records: List<Record>): List<Found> {
        val used = HashSet<Animal>()
        return stretches.mapNotNull { s ->
            val cells = s.points.map { cell(it.lat, it.lon) }.toSet()
            val near = ArrayList<Record>()
            val hidden = ArrayList<Record>()
            for (r in records) {
                if (r.hidden) { if (cell(r.lat, r.lon) in cells) hidden += r }
                else if (s.points.any { away(it.lat, it.lon, r.lat, r.lon) <= NEAR_KM }) near += r
            }
            if (near.isEmpty() && hidden.isEmpty()) return@mapNotNull s.reserve?.let { Found(s, emptyList(), emptyList(), IntRange.EMPTY, null) }
            val a = species(near)
            val b = species(hidden)
            val years = (near + hidden).map { it.year }.filter { it > 0 }
            val all = (a + b).groupBy { it.sci }.values.map { l -> Species(l[0].name, l[0].sci, l[0].animal, l.sumOf { it.count }) }
                .sortedWith(compareBy<Species> { it.animal != Animal.TIGER }.then(ORDER))
            // The tiger wherever there is one; else an animal no other place has yet.
            val mark = (all.first().takeIf { it.animal == Animal.TIGER } ?: all.firstOrNull { it.animal !in used } ?: all.first()).animal
            used += mark
            Found(s, a, b, if (years.isEmpty()) IntRange.EMPTY else years.min()..years.max(), mark)
        }
    }

    /** Mammals first, then reptiles, then birds, of which there are always the most; each by how often recorded. */
    private val ORDER = compareBy<Species>({ when (it.animal) { Animal.BIRD -> 2; Animal.REPTILE -> 1; else -> 0 } }, { -it.count }, { it.name })

    private fun species(records: List<Record>) = records.groupBy { it.sci }
        .map { (sci, l) -> Species(NAMES[sci] ?: l.firstOrNull { it.name != sci }?.name ?: sci, sci, animal(sci, l[0].group), l.size) }.sortedWith(ORDER)

    fun animal(sci: String, group: Char): Animal =
        if (sci == "Panthera tigris") Animal.TIGER else GENERA[sci.substringBefore(' ')] ?: when (group) { 'A' -> Animal.BIRD; 'R' -> Animal.REPTILE; else -> Animal.PAW }

    /** Animals kept by people are not wildlife. */
    fun domestic(sci: String) = sci in KEPT

    private fun genera(animal: Animal, vararg names: String) = names.map { it to animal }
    private val GENERA: Map<String, Animal> = listOf(
        genera(Animal.ELEPHANT, "Elephas", "Loxodonta"),
        genera(Animal.CAT, "Panthera", "Prionailurus", "Felis", "Neofelis", "Pardofelis", "Catopuma", "Caracal", "Lynx", "Puma", "Acinonyx"),
        genera(Animal.GAUR, "Bos", "Bison", "Bubalus", "Syncerus"),
        genera(
            Animal.DEER, "Axis", "Rusa", "Muntiacus", "Moschiola", "Rucervus", "Cervus", "Capreolus", "Dama", "Odocoileus", "Alces", "Rangifer",
            "Antilope", "Gazella", "Tetracerus", "Boselaphus",
        ),
        genera(Animal.BEAR, "Melursus", "Ursus", "Helarctos"),
        genera(Animal.MONKEY, "Macaca", "Semnopithecus", "Trachypithecus", "Loris", "Hoolock", "Papio", "Chlorocebus"),
        genera(Animal.WILD_DOG, "Cuon", "Canis", "Vulpes", "Lycaon"),
    ).flatten().toMap()

    private val NAMES = mapOf(
        "Axis axis" to "Spotted deer", "Rusa unicolor" to "Sambar", "Elephas maximus" to "Asian elephant", "Cuon alpinus" to "Wild dog (dhole)",
        "Panthera tigris" to "Tiger", "Panthera pardus" to "Leopard", "Sus scrofa" to "Wild boar", "Melursus ursinus" to "Sloth bear", "Bos gaurus" to "Gaur",
        "Macaca radiata" to "Bonnet macaque", "Muntiacus muntjak" to "Barking deer", "Muntiacus vaginalis" to "Barking deer", "Ratufa indica" to "Indian giant squirrel",
        "Funambulus palmarum" to "Palm squirrel", "Lepus nigricollis" to "Indian hare", "Moschiola indica" to "Mouse deer", "Canis aureus" to "Golden jackal",
        "Antilope cervicapra" to "Blackbuck", "Boselaphus tragocamelus" to "Nilgai",
    )
    private val KEPT = setOf(
        "Canis familiaris", "Canis lupus familiaris", "Felis catus", "Bubalus bubalis", "Bos taurus", "Bos indicus", "Homo sapiens", "Capra hircus", "Ovis aries", "Equus caballus",
        "Equus asinus", "Gallus domesticus", "Columba livia",
    )

    /** Rare animals' places are blurred over squares of this many degrees; requests are for whole squares too, about 22 km across. */
    const val CELL = 0.2

    data class Cell(val row: Int, val col: Int) {
        val south get() = row * CELL
        val west get() = col * CELL
        val north get() = (row + 1) * CELL
        val east get() = (col + 1) * CELL
    }

    fun cell(lat: Double, lon: Double) = Cell(floor(lat / CELL + 1e-9).toInt(), floor(lon / CELL + 1e-9).toInt())

    /** The squares to ask about for [s]: those it passes, and those within reach of the road. */
    fun cells(s: Stretch): Set<Cell> {
        val d = NEAR_KM / 111
        return s.points.flatMapTo(LinkedHashSet()) { p -> listOf(cell(p.lat, p.lon), cell(p.lat - d, p.lon - d), cell(p.lat - d, p.lon + d), cell(p.lat + d, p.lon - d), cell(p.lat + d, p.lon + d)) }
    }

    fun month(time: Long): Int = Instant.ofEpochMilli(time).atZone(ZoneOffset.UTC).monthValue

    /** [month] and the ones either side of it. */
    fun months(month: Int) = listOf((month + 10) % 12 + 1, month, month % 12 + 1)

    private fun away(lat: Double, lon: Double, lat2: Double, lon2: Double) = hypot((lat2 - lat) * 110.57, (lon2 - lon) * 111.32 * cos(Math.toRadians(lat)))

    const val NEAR_KM = 2.0
    private const val SHOWN = 5
    private const val STEP_KM = 0.25
    private const val GAP_KM = 3.0
    private const val MIN_KM = 2.0
    private const val MIN_RESERVE_KM = 0.5
    private const val AGAIN_M = 1_000.0
    private const val MOST = 6
}
