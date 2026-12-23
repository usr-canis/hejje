package com.canis.hejje.domain.roads

import com.canis.hejje.domain.Geo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class RoadMatcherTest {
    private val lat0 = 12.92
    private val lon0 = 77.62

    private fun piece(id: Int, xs: DoubleArray, ys: DoubleArray, kind: String = "primary", oneway: Int = 0, level: Int = 0) =
        RoadNet.Piece(id, "$kind|$oneway|$level", kind, oneway, level > 0, xs, ys, level)

    private fun net(vararg p: RoadNet.Piece) = RoadNet(lat0, lon0, p.toList(), emptyList())

    /** A drive through metre points (x, y), one fix per second at [speed] m/s, with GPS noise. */
    private fun drive(net: RoadNet, path: List<Pair<Double, Double>>, speed: Double = 12.0, noise: Double = 4.0, offset: Double = 0.0, seed: Int = 1, acc: Float = Float.NaN): List<MatchPoint> {
        val r = Random(seed)
        val out = ArrayList<MatchPoint>()
        var t = 0.0
        for (k in 0 until path.size - 1) {
            val (ax, ay) = path[k]; val (bx, by) = path[k + 1]
            val len = Math.hypot(bx - ax, by - ay)
            val nx = -(by - ay) / len; val ny = (bx - ax) / len
            var s = 0.0
            while (s < len) {
                val f = s / len
                val x = ax + f * (bx - ax) + nx * offset + r.nextDouble(-noise, noise)
                val y = ay + f * (by - ay) + ny * offset + r.nextDouble(-noise, noise)
                out += MatchPoint(net.lat(y), net.lon(x), t, speed.toFloat(), acc)
                s += speed; t += 1.0
            }
        }
        return out
    }

    private fun distToPiece(net: RoadNet, p: RoadNet.Piece, lat: Double, lon: Double): Double =
        net.near(net.x(lon), net.y(lat), 1000.0).firstOrNull { it.piece.id == p.id }?.d ?: Double.MAX_VALUE

    @Test
    fun straightRoad_snapsOntoIt_andKeepsTheDistance() {
        val road = piece(0, doubleArrayOf(0.0, 2000.0), doubleArrayOf(0.0, 0.0))
        val net = net(road)
        val pts = drive(net, listOf(0.0 to 0.0, 1990.0 to 0.0), noise = 5.0, offset = 4.0)
        val m = RoadMatcher.match(pts, net)
        for (i in 0 until m.size) assertTrue(distToPiece(net, road, m.lat[i], m.lon[i]) < 0.5)
        val (all, onRoad) = m.lengths()
        assertTrue("share ${onRoad / all}", onRoad / all > 0.98)
        assertEquals(1990.0, all, 20.0) // a noisy GPS line would be longer; along the road it is right
    }

    @Test
    fun bend_followsTheRoadsShape() {
        // A quarter circle of radius 150 m, drawn with a vertex every 5 degrees.
        val n = 19
        val xs = DoubleArray(n) { 150 * sin(Math.toRadians(it * 5.0)) }
        val ys = DoubleArray(n) { 150 - 150 * cos(Math.toRadians(it * 5.0)) }
        val road = piece(0, xs, ys)
        val net = net(road)
        // GPS only every ~60 m (a simplified route): the line between fixes would cut the corner.
        val pts = (0 until n step 4).map { MatchPoint(net.lat(ys[it] + 3), net.lon(xs[it] - 2), it.toDouble(), 10f) }
        val m = RoadMatcher.match(pts, net)
        assertTrue("vertices ${m.size}", m.size >= n - 2)
        for (i in 0 until m.size) assertTrue(distToPiece(net, road, m.lat[i], m.lon[i]) < 0.5)
    }

    @Test
    fun dualCarriageway_picksTheSideGoingTheRightWay() {
        // Westbound carriageway north, eastbound south, 14 m apart; the GPS drifts towards the wrong one.
        val west = piece(0, doubleArrayOf(2000.0, 0.0), doubleArrayOf(7.0, 7.0), oneway = 1)
        val east = piece(1, doubleArrayOf(0.0, 2000.0), doubleArrayOf(-7.0, -7.0), oneway = 1)
        val net = net(west, east)
        val pts = drive(net, listOf(0.0 to 2.0, 1900.0 to 2.0), noise = 3.0)
        val m = RoadMatcher.match(pts, net)
        assertTrue(m.pieceOf.count { it == east.id } > m.pieceOf.size * 0.95)
    }

    @Test
    fun offRoad_keepsTheRealPath() {
        val road = piece(0, doubleArrayOf(0.0, 3000.0), doubleArrayOf(0.0, 0.0))
        val net = net(road)
        // Along the road, then 300 m around a car park 80 m north of it, then back on the road.
        val path = listOf(0.0 to 0.0, 1000.0 to 0.0, 1000.0 to 80.0, 1300.0 to 80.0, 1300.0 to 0.0, 2500.0 to 0.0)
        val pts = drive(net, path, speed = 6.0, noise = 2.0)
        val m = RoadMatcher.match(pts, net)
        val parked = (0 until m.size).filter { Geo.distance(m.lat[it], m.lon[it], net.lat(80.0), m.lon[it]) < 10 && net.x(m.lon[it]) in 1050.0..1250.0 }
        assertTrue("car park points kept: ${parked.size}", parked.size > 30)
        assertTrue(parked.none { m.onRoad[it] })
        val (all, onRoad) = m.lengths()
        assertTrue(onRoad / all in 0.7..0.95)
    }

    @Test
    fun oneJump_isSmoothedAway() {
        val road = piece(0, doubleArrayOf(0.0, 2000.0), doubleArrayOf(0.0, 0.0))
        val net = net(road)
        val pts = drive(net, listOf(0.0 to 0.0, 1000.0 to 0.0), noise = 2.0).toMutableList()
        val k = 40
        pts[k] = MatchPoint(net.lat(32.0), pts[k].lon, pts[k].t, pts[k].v) // one fix 32 m off
        val m = RoadMatcher.match(pts, net)
        for (i in 0 until m.size) assertTrue(distToPiece(net, road, m.lat[i], m.lon[i]) < 0.5)
    }

    @Test
    fun realTile_decodesRoads_andMatchesADrive() {
        val bytes = javaClass.getResource("/roads/14-11724-7599.pbf")!!.readBytes()
        val key = TileKey(11724, 7599)
        val net = RoadNet.build(mapOf(key to bytes), TileKey.lat(key.y + 0.5), TileKey.lon(key.x + 0.5), bicycle = false)
        assertTrue("pieces ${net.pieces.size}", net.pieces.size > 500)
        // Drive along the longest main road in the tile.
        val road = net.pieces.filter { it.cls in setOf("primary", "trunk", "secondary") }.maxByOrNull { it.length }!!
        val path = road.x.indices.map { road.x[it] to road.y[it] }
        val pts = drive(net, path, speed = 10.0, noise = 4.0, seed = 3)
        val m = RoadMatcher.match(pts, net)
        val (all, onRoad) = m.lengths()
        assertTrue("on road ${onRoad / all}", onRoad / all > 0.9)
        assertEquals(road.length, all, road.length * 0.06)
        assertTrue(net.nameAt(path[path.size / 2].first, path[path.size / 2].second, road.cls) != null)
    }

    @Test
    fun aFlyoverOverARoad_keepsTheNameSoFar() {
        fun named(name: String, y: Double) = RoadNet.NameLine(name, "primary", doubleArrayOf(0.0, 500.0), doubleArrayOf(y, y))
        val net = RoadNet(12.0, 77.0, emptyList(), listOf(named("Ring Road", 0.0), named("Flyover", 5.0), named("Side Street", 30.0)))
        // GPS wanders between the two while the vehicle stands.
        for (y in listOf(0.0, 2.0, 4.0, 6.0)) for (n in listOf("Ring Road", "Flyover")) assertEquals("$y", n, net.nameAt(200.0, y, null, keep = n))
        assertEquals("Flyover", net.nameAt(200.0, 5.0, null))
        assertEquals("clearly another", "Side Street", net.nameAt(200.0, 29.0, null, keep = "Ring Road"))
    }

    /** Every metre of the line is on one of the roads: nothing cuts across a corner. */
    private fun assertOnRoads(net: RoadNet, m: Matched, what: String = "") {
        for (i in 1 until m.size) {
            val ax = net.x(m.lon[i - 1]); val ay = net.y(m.lat[i - 1]); val bx = net.x(m.lon[i]); val by = net.y(m.lat[i])
            for (k in 0..10) {
                val x = ax + (bx - ax) * k / 10; val y = ay + (by - ay) * k / 10
                assertTrue("$what cut at $x, $y", net.near(x, y, 1.0).isNotEmpty())
            }
        }
    }

    private fun line(vararg v: Double) = DoubleArray(v.size) { v[it] }

    @Test
    fun turningIntoAnotherRoad_goesRoundTheCorner_withoutASpur() {
        // A side road touching the middle of the main one, and a crossing of two roads without a shared vertex.
        val net = net(
            piece(0, line(0.0, 1000.0), line(0.0, 0.0)),
            piece(1, line(500.0, 500.0), line(0.0, 600.0), "minor"),
            piece(2, line(200.0, 900.0), line(400.0, 400.0), "secondary"),
        )
        for (seed in 1..8) {
            val pts = drive(net, listOf(0.0 to 0.0, 500.0 to 0.0, 500.0 to 400.0, 880.0 to 400.0), noise = 5.0, seed = seed)
            val m = RoadMatcher.match(pts, net)
            assertOnRoads(net, m, "seed $seed")
            assertEquals("seed $seed", 1280.0, m.lengths().first, 15.0)
            // Through both corners themselves.
            for ((cx, cy) in listOf(500.0 to 0.0, 500.0 to 400.0)) {
                assertTrue("seed $seed corner $cx, $cy", (0 until m.size).any { Math.hypot(net.x(m.lon[it]) - cx, net.y(m.lat[it]) - cy) < 1 })
            }
        }
    }

    @Test
    fun roundabout_isDrivenRound() {
        // One-way ring, clockwise as in India, 25 m radius, one closed piece; four roads end on it.
        val a = (0..24).map { Math.toRadians(it * 15.0) }
        val net = net(
            piece(0, DoubleArray(25) { 25 * sin(a[it]) }, DoubleArray(25) { 25 * cos(a[it]) }, "secondary", oneway = 1),
            piece(1, line(-400.0, -25.0), line(0.0, 0.0)), piece(2, line(25.0, 400.0), line(0.0, 0.0)),
            piece(3, line(0.0, 0.0), line(25.0, 400.0)), piece(4, line(0.0, 0.0), line(-400.0, -25.0)),
        )
        // From the west, past north and east, out to the south: three quarters round.
        val ring = (-90..180 step 15).map { val r = Math.toRadians(it.toDouble()); 25 * sin(r) to 25 * cos(r) }
        for (seed in 1..8) {
            val pts = drive(net, listOf(-300.0 to 0.0) + ring + listOf(0.0 to -300.0), speed = 7.0, noise = 3.0, seed = seed)
            val m = RoadMatcher.match(pts, net)
            assertOnRoads(net, m, "seed $seed")
            assertEquals("seed $seed", 275 * 2 + 1.5 * Math.PI * 25, m.lengths().first, 20.0)
        }
    }

    /** A flyover (level 1) right over a road, its ramps 12 m beside it, and a street crossing below both. */
    private fun flyover() = net(
        piece(0, line(0.0, 3000.0), line(0.0, 0.0)),
        piece(1, line(400.0, 600.0), line(0.0, 12.0), "primary"),
        piece(2, line(600.0, 2400.0), line(12.0, 12.0), "primary", level = 1),
        piece(3, line(2400.0, 2600.0), line(12.0, 0.0), "primary"),
        piece(4, line(1500.0, 1500.0), line(-600.0, 600.0), "secondary"),
    )

    @Test
    fun underAFlyover_theLineStaysOnTheRoadBelow_andTurnsOffIt() {
        val net = flyover()
        for (seed in 1..8) {
            // Below, the GPS is pushed over to the flyover; then left at the crossing.
            val pts = drive(net, listOf(0.0 to 0.0, 1500.0 to 0.0, 1500.0 to 500.0), noise = 6.0, offset = 5.0, seed = seed, acc = 20f)
            val m = RoadMatcher.match(pts, net)
            assertOnRoads(net, m, "seed $seed")
            // The flyover has no way down there, so it cannot have been driven.
            assertEquals("seed $seed", 0, m.pieceOf.count { it == 2 })
            assertEquals("seed $seed", 2000.0, m.lengths().first, 25.0)
        }
    }

    @Test
    fun aRoadAboveAnother_isReachedOnlyByItsRamp() {
        val net = flyover()
        val over = net.pieces[2]
        assertEquals(setOf(1, 3), net.links(over).map { it.other.id }.toSet())
        assertEquals(setOf(0), net.links(net.pieces[4]).map { it.other.id }.toSet())
    }

    @Test
    fun weakGps_trustsTheRoad_goodGpsLeavesIt() {
        val net = net(piece(0, line(0.0, 3000.0), line(0.0, 0.0)))
        // 400 m pushed 35 m aside: under a metro line it is the GPS, in the open it is a yard beside the road.
        fun run(acc: Float): Matched {
            val out = drive(net, listOf(0.0 to 0.0, 1000.0 to 0.0), acc = 5f) +
                drive(net, listOf(1000.0 to 35.0, 1400.0 to 35.0), acc = acc) + drive(net, listOf(1400.0 to 0.0, 2400.0 to 0.0), acc = 5f)
            return RoadMatcher.match(out.mapIndexed { i, p -> MatchPoint(p.lat, p.lon, i.toDouble(), p.v, p.acc) }, net)
        }
        val weak = run(35f)
        assertOnRoads(net, weak)
        assertTrue(weak.pieceOf.none { it == -1 })
        val good = run(5f)
        assertTrue("off-road ${good.pieceOf.count { it == -1 }}", good.pieceOf.count { it == -1 } > 25)
    }

    @Test
    fun roadsThatDoNotMeet_areNotJoinedByAStraightCut() {
        // Two parallel roads 20 m apart with nothing between them: the drive crosses over open ground.
        val net = net(piece(0, line(0.0, 1000.0), line(0.0, 0.0)), piece(1, line(0.0, 1000.0), line(60.0, 60.0)))
        val m = RoadMatcher.match(drive(net, listOf(0.0 to 0.0, 500.0 to 0.0, 500.0 to 60.0, 950.0 to 60.0), speed = 8.0, noise = 1.0), net)
        for (i in 1 until m.size) if (m.onRoad[i]) assertTrue(kotlin.math.abs(net.y(m.lat[i]) - net.y(m.lat[i - 1])) < 1)
        assertTrue(m.pieceOf.any { it == -1 })
    }

    @Test
    fun gpsLostInAnUnderpass_isDrawnAlongIt() {
        // A bending underpass with 40 s without a fix.
        val net = net(
            piece(0, line(0.0, 500.0), line(0.0, 0.0)), piece(1, line(500.0, 700.0, 700.0), line(0.0, 0.0, 300.0), level = -1),
            piece(2, line(700.0, 700.0), line(300.0, 800.0)),
        )
        val a = drive(net, listOf(0.0 to 0.0, 490.0 to 0.0), noise = 2.0)
        val b = drive(net, listOf(700.0 to 310.0, 700.0 to 780.0), noise = 2.0).map { MatchPoint(it.lat, it.lon, it.t + 80, it.v) }
        val m = RoadMatcher.match(a + b, net)
        assertOnRoads(net, m)
        assertEquals(1480.0, m.lengths().first, 20.0)
    }

    @Test
    fun aRealUTurn_isKept() {
        val net = net(piece(0, line(0.0, 1000.0), line(0.0, 0.0)))
        val m = RoadMatcher.match(drive(net, listOf(0.0 to 0.0, 600.0 to 0.0, 200.0 to 0.0), noise = 3.0), net)
        assertEquals(1000.0, m.lengths().first, 25.0)
    }

    @Test
    fun realTile_routesAcrossJunctions_stayOnTheRoads() {
        val bytes = javaClass.getResource("/roads/14-11724-7599.pbf")!!.readBytes()
        val key = TileKey(11724, 7599)
        val net = RoadNet.build(mapOf(key to bytes), TileKey.lat(key.y + 0.5), TileKey.lon(key.x + 0.5), bicycle = false)
        val r = Random(5)
        var drives = 0; var good = 0.0; var all = 0.0; var off = 0.0
        var tries = 0
        while (drives < 40 && tries++ < 2000) {
            // A way over real streets between two random places, driven with GPS noise.
            val p = net.pieces[r.nextInt(net.pieces.size)]
            if (p.cls == "service" || p.length < 60) continue
            val from = net.near(net.pointAt(p, 30.0).first, net.pointAt(p, 30.0).second, 0.5).first { it.piece.id == p.id }
            val goals = net.near(from.px + r.nextDouble(-900.0, 900.0), from.py + r.nextDouble(-900.0, 900.0), 40.0).filter { it.piece.cls != "service" }.take(1)
            if (goals.isEmpty()) continue
            val way = net.ways(from, goals, 3000.0)[0] ?: continue
            if (way.length < 700 || way.against > 0) continue
            val path = way.legs.flatMap { listOf(net.pointAt(it.piece, it.from)) + net.shape(it.piece, it.from, it.to) + net.pointAt(it.piece, it.to) }
                .fold(ArrayList<Pair<Double, Double>>()) { o, q -> if (o.isEmpty() || Math.hypot(o.last().first - q.first, o.last().second - q.second) > 1) o += q; o }
            val pts = drive(net, path, speed = 9.0, noise = 4.0, seed = tries)
            val m = RoadMatcher.match(pts, net)
            drives++
            all += way.length
            val (len, on) = m.lengths()
            off += len - on
            if (kotlin.math.abs(len - way.length) < way.length * 0.04) good++
        }
        println("real tile: $drives drives, ${good.toInt()} within 4%, off-road ${(100 * off / all).toInt()}%")
        assertEquals(40, drives)
        assertTrue("right length: $good of $drives", good >= 34)
        assertTrue("off-road $off of $all", off < all * 0.03)
    }

    /** A road into a 600 m bending tunnel and on. */
    private fun tunnel() = net(
        piece(0, line(0.0, 500.0), line(0.0, 0.0)), piece(1, line(500.0, 900.0, 900.0), line(0.0, 0.0, 200.0), level = -1),
        piece(2, line(900.0, 900.0), line(200.0, 800.0)),
    )

    @Test
    fun driftInATunnel_isNotDrawn_alsoWithoutKnownAccuracy() {
        val net = tunnel()
        for (acc in listOf(40f, Float.NaN)) {
            val a = drive(net, listOf(0.0 to 0.0, 490.0 to 0.0), noise = 2.0, acc = acc)
            // Inside, the positions wander off 150 m the wrong way.
            val lost = drive(net, listOf(520.0 to -70.0, 700.0 to -150.0, 800.0 to -120.0), noise = 5.0, acc = acc)
            val b = drive(net, listOf(900.0 to 210.0, 900.0 to 780.0), noise = 2.0, acc = acc)
            val m = RoadMatcher.match((a + lost + b).mapIndexed { i, p -> MatchPoint(p.lat, p.lon, i.toDouble(), p.v, p.acc) }, net)
            assertOnRoads(net, m, "accuracy $acc")
            assertEquals("accuracy $acc", 1680.0, m.lengths().first, 25.0)
        }
    }

    @Test
    fun goodGpsAboveATunnel_isTheRealPath() {
        val net = tunnel()
        val pts = drive(net, listOf(0.0 to 0.0, 490.0 to 0.0, 520.0 to -70.0, 700.0 to -150.0, 1000.0 to -100.0, 1000.0 to 210.0, 900.0 to 300.0, 900.0 to 780.0), noise = 2.0, acc = 5f)
        val m = RoadMatcher.match(pts, net)
        assertTrue(m.pieceOf.count { it == -1 } > 30)
    }
}
