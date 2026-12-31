package com.canis.hejje.data

import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.canis.hejje.AppContainer
import com.canis.hejje.HejjeApp
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.domain.MyRoute
import com.canis.hejje.domain.SegmentFinder
import com.canis.hejje.domain.Stretches
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What is worked out for My routes is kept for the next start of the app, and never shown for drives that are others by then. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WaysTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()
    private val c: AppContainer get() = app.container
    private val dir get() = File(app.noBackupFilesDir, "worked-out")
    private val day = 86_400_000L
    private lateinit var ids: List<Long>

    private fun sim(d: Int, far: Boolean = false) = DriveSim(t = DriveSim.T0 + d * day).apply {
        heading = 90.0
        if (far) { heading = 45.0; drive(220, 15f); heading = 135.0; drive(220, 15f) } else drive(310, 15f)
        idle(20 + d)
    }
    private suspend fun add(d: Int, far: Boolean = false) = c.trips.insertTrip("w$d", listOf(sim(d, far).segment()), "", "A", "B", emptyList())

    @Before fun setUp() = runBlocking {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        c.settings.update { it.copy(placeLookup = false, followRoads = false) }
        ids = List(7) { add(it) } + List(3) { add(7 + it, far = true) }
    }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun say(l: List<MyRoute>) = l.map { r -> r.roads.map { x -> listOf(x.drives.map { it.id }, x.usualMs, x.lead, x.patchy) } }
    /** As after the app was cleared from the recent ones: nothing but the files is left. */
    private fun again() = AppStart(Ways(c.trips, File(dir, "ways.bin")), RouteBook(c, File(dir, "roads.json")), SegmentBook(c.trips, File(dir, "segments.json")))
    private class AppStart(val ways: Ways, val routes: RouteBook, val segments: SegmentBook)
    private fun sql(q: String) = c.db.openHelper.writableDatabase.execSQL(q)

    @Test fun waysAreKept_andNoRecordingIsReadAgain() = runBlocking {
        val was = say(c.routes.all())
        assertEquals(listOf(7, 3), c.routes.all().single().roads.map { it.n })
        val trips = c.trips.all()
        // The recordings cannot be read any more, but are the same ones: whoever still knows the ways did not look at them.
        sql("UPDATE segments SET data = x'00'")
        val look = again().ways.now()
        assertTrue(trips.all { look.of(it).course.size > 30 })
        assertTrue(look.unreadable.isEmpty())
        val fresh = Ways(c.trips, File(dir, "none.bin")).now()
        trips.forEach { fresh.of(it) }
        assertEquals("without the file they would have to be read", ids.toSet(), fresh.unreadable)
        assertEquals(was, say(c.routes.all()))
    }

    @Test fun changedTrip_isReadAnew_andOneThatIsGoneLeavesNothing() = runBlocking {
        c.routes.all()
        val size = File(dir, "ways.bin").length()
        val id = ids[2]
        val before = again().ways.now().of(c.trips.trip(id)!!).course.size
        val t = c.trips.trip(id)!!
        assertTrue(c.trips.trim(id, t.startTime + 100_000, t.endTime) != null)
        val after = again().ways.now().of(c.trips.trip(id)!!).course.size
        assertTrue("$before $after", after in 10 until before)
        c.trips.delete(ids[9])
        assertFalse(c.routes.all().any { r -> r.drives.any { it.id == ids[9] } })
        assertTrue("${File(dir, "ways.bin").length()} of $size", File(dir, "ways.bin").length() < size)
    }

    @Test fun damagedFile_isMadeAgain() = runBlocking {
        val was = say(c.routes.all())
        val file = File(dir, "ways.bin")
        val whole = file.readBytes()
        val bad = listOf(
            whole.copyOf(whole.size / 2), ByteArray(0), ByteArray(5) { 1 }, whole.copyOf().also { it[whole.size / 2] = (it[whole.size / 2] + 1).toByte() }, whole.copyOf().also { it[3] = 99 },
        )
        for (b in bad) {
            file.writeBytes(b)
            val start = again()
            val look = start.ways.now()
            assertFalse("not kept", file.exists())
            assertEquals(ids.size, c.trips.all().count { look.of(it).course.size > 30 })
            look.keep(ids.toSet())
            assertEquals(whole.size, file.readBytes().size)
        }
        File(dir, "roads.json").writeText("{\"1 x\":")
        File(dir, "segments.json").writeText("[]")
        assertEquals(was, say(again().routes.all()))
        again().routes.names(c.routes.all().single(), lookUp = false)
        again().segments.found("mine", ids.toSet(), emptyList()) { assertTrue(it.now) }
    }

    @Test fun tripThatCannotBeRead_isLeftOut_andTheOthersAreShown() = runBlocking {
        sql("UPDATE segments SET data = x'00' WHERE tripId = ${ids[1]}")
        val r = c.routes.all().single()
        assertEquals(listOf(6, 3), r.roads.map { it.n })
        assertFalse(r.drives.any { it.id == ids[1] })
        // Its own page may still ask for the route it is on.
        assertEquals(ids[1], c.routes.around(ids[1])!!.roads.first().lead)
    }

    @Test fun nothingIsWorkedOutAgain_untilSomethingChanged() = runBlocking {
        val a = c.routes.all()
        assertTrue(a === c.routes.all())
        c.routes.mark(a.single(), "To work", back = false)
        assertEquals("To work", c.routes.all().single().name)
        c.trips.setNote(ids[0], "x")
        assertEquals(10, c.routes.all().single().drives.size)
        add(20)
        assertEquals(11, c.routes.all().single().drives.size)
    }

    @Test fun segments_areThereAtOnce_andWorkedOutAgainOnlyForOtherDrives() = runBlocking {
        suspend fun seen(b: SegmentBook, of: Set<Long>, saved: List<DoubleArray> = emptyList()) = ArrayList<SegmentBook.Seen>().also { l -> b.found("mine", of, saved) { l += it } }
        fun figures(l: List<SegmentFigures>) = l.map { listOf(it.aLat, it.bLon, it.drives, it.typicalMs, it.bestMs, it.distanceM) }
        val first = seen(again().segments, ids.toSet())
        assertEquals("nothing is said before anything is known", listOf(true), first.map { it.now })
        val direct = SegmentFinder.find(c.trips.tracks())
        assertTrue(direct.isNotEmpty())
        assertEquals(direct.map { listOf(it.aLat, it.bLon, it.summary.passes.size, it.summary.typicalMs, it.summary.fastest.durationMs, it.summary.distanceM) }, figures(first.single().rows))
        // After a start of the app: at once, and that was all.
        val then = seen(again().segments, ids.toSet())
        assertEquals(listOf(true), then.map { it.now }); assertEquals(figures(first.single().rows), figures(then.single().rows))
        // One more drive: what was known, then what is.
        val more = ids.toSet() + add(20)
        val now = seen(again().segments, more)
        assertEquals(listOf(false, true), now.map { it.now })
        assertEquals(figures(first.single().rows), figures(now[0].rows)); assertTrue(now[1].rows[0].drives > now[0].rows[0].drives)
        // Once it is saved it is not among those found, also in what is shown first.
        val p = now[1].rows[0].points
        assertTrue(seen(again().segments, more, listOf(p)).all { s -> s.rows.none { it.near(p) } })
        // The saved one says what its own page says; one that was just made is not shown with nothing.
        val said = ArrayList<SegmentBook.Seen>()
        again().segments.saved("mine", more, listOf(p)) { said += it }
        assertEquals(listOf(true), said.map { it.now })
        assertEquals(Stretches.find(p[0], p[1], p[2], p[3], c.trips.tracks()).size, said[0].rows.single().drives)
        // Another vehicle's drives are another matter.
        val one = ArrayList<SegmentBook.Seen>()
        again().segments.saved("v2", setOf(ids[0]), listOf(p)) { one += it }
        assertEquals(1, one.single().rows.single().drives)
    }

    @Test fun deletingAllData_leavesNoneOfIt() = runBlocking {
        c.routes.all(); c.segments.found("mine", ids.toSet(), emptyList()) {}
        assertTrue(dir.listFiles()!!.isNotEmpty())
        assertTrue(c.deleteAllData())
        assertEquals(emptyList<String>(), dir.listFiles()!!.map { it.name })
        assertTrue(c.routes.all().isEmpty())
    }

    @Test fun whatIsStillBeingRead_whileAllIsDeleted_isNotKept() = runBlocking {
        val look = c.ways.now()
        val all = c.trips.all()
        look.of(all[0])
        c.ways.delete()
        look.of(all[1]); look.ahead(all); look.keep(ids.toSet())
        assertFalse(File(dir, "ways.bin").exists())
        c.segments.found("mine", ids.toSet(), emptyList()) { c.segments.delete() }
        assertFalse(File(dir, "segments.json").exists())
        assertEquals(10, c.routes.all().single().drives.size)
    }

    @Test fun roadNames_areKept_forTheWayTheyWereFoundOn() = runBlocking {
        val r = c.routes.all().single()
        val key = { a: Int, b: Int -> "${r.roads[a].lead} ${r.roads[a].course.mark} ${r.roads[b].lead} ${r.roads[b].course.mark}" }
        val file = File(dir, "roads.json")
        file.writeText("{\"${key(0, 1)}\":\"Low Road\",\"${key(1, 0)}\":\"High Road\"}")
        assertEquals(listOf("Low Road" to true, "High Road" to true), again().routes.names(r, lookUp = false))
        // Another drive stands for the road now: for a moment it is called what the road was called before.
        add(20); add(21)
        val now = c.routes.all().single()
        assertTrue(now.roads[0].lead != r.roads[0].lead)
        assertEquals(listOf("Low Road", "High Road"), again().routes.names(now, lookUp = false, atOnce = true).map { it?.first })
        // The same drive cut to another way is not what the name was found for.
        file.writeText("{\"${r.roads[0].lead} 1 ${r.roads[1].lead} 2\":\"Old Road\"}")
        assertTrue(again().routes.names(r, lookUp = false).none { it?.first == "Old Road" })
    }
}
