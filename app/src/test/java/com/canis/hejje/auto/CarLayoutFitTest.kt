package com.canis.hejje.auto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import androidx.test.core.app.ApplicationProvider
import com.canis.hejje.HejjeApp
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.obd.FuelType
import com.canis.hejje.obd.ObdSample
import com.canis.hejje.recording.LiveTrace
import com.canis.hejje.ui.trips.headingLabel
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random

/**
 * Everything drawn on the car screen fits: across screen shapes and densities, for the compass, the
 * engine and the combustion chamber in each state, no pixel lands outside the area Android Auto
 * leaves free, every text stays inside it, no two texts overlap, and no text covers a solid part
 * of a drawing. Contact sheets go to build/screens/fit-*.png.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CarLayoutFitTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()

    /** A car screen: the surface, the part left free beside the host's panel, and its density. */
    private class Screen(val name: String, val w: Int, val h: Int, val area: Rect, val density: Float, val realistic: Boolean = true)

    private val screens = listOf(
        // Proportions of the photo from the car.
        Screen("photo", 1280, 520, Rect(560, 0, 1280, 520), 1.5f),
        // A wide 1920 × 720 head unit, the panel on the left, a margin all round.
        Screen("wide-720", 1920, 720, Rect(1250, 40, 1880, 700), 1.5f),
        Screen("wide-short", 1920, 480, Rect(760, 0, 1920, 480), 1.5f),
        // Only 180 dp across: too narrow for the chamber's text, so the engine stands in.
        Screen("narrow-tall", 800, 720, Rect(440, 0, 800, 720), 2f, realistic = false),
        Screen("restricted", 1280, 600, Rect(410, 70, 1280, 600), 1.5f),
        Screen("hi-dpi", 2400, 900, Rect(1050, 0, 2400, 900), 2.75f),
        Screen("small-800x480", 800, 480, Rect(500, 0, 800, 480), 1f, realistic = false),
        Screen("tiny", 640, 360, Rect(400, 0, 640, 360), 1f, realistic = false),
    )

    private fun sample(
        rpm: Float = 2100f, maf: Float = 10.3f, load: Float = 35f, status: Int? = 0x02, o2: Float = 0.45f,
        target: Float = Float.NaN, map: Float = Float.NaN, iat: Float = Float.NaN,
    ) = ObdSample(
        0, 0, speed = 50f, rpm = rpm, coolant = 88f, load = load, maf = maf, map = map, iat = iat,
        fuelStatus = status?.toFloat() ?: Float.NaN, o2Pre = o2, lambdaTarget = target,
    )

    /** One state of one panel, ready to draw. */
    private class Case(val name: String, val frame: (heading: Float, trace: LiveTrace, here: com.canis.hejje.domain.RawPoint, dark: Boolean) -> CarFrame)

    private fun engine(rpm: Float, throttle: Float, load: Float, live: Boolean) = EngineMotion().apply {
        repeat(120) { step(1 / 60f, if (live) ObdSample(it * 16L, 0, rpm = rpm, throttle = throttle, load = load, coolant = 88f) else null, 4) }
    }

    private fun chamber(s: ObdSample?) = ChamberMotion(Random(3)).apply {
        val r = s?.let { ChamberReading.of(it, FuelType.PETROL, 1200, 4) }
        repeat(60 * 4) { step(1 / 60f, r) }
    } to s?.let { ChamberReading.of(it, FuelType.PETROL, 1200, 4) }

    private val cases: List<Case> by lazy {
        fun base(heading: Float, trace: LiveTrace, here: com.canis.hejje.domain.RawPoint, dark: Boolean, readout: String = "1:05:12") =
            CarFrame(turn = heading, heading = headingLabel(heading), trace = trace.state.value, here = here, dark = dark, readout = readout)
        val standIn = engine(2100f, 20f, 35f, true)
        fun panel(
            name: String, engine: EngineMotion? = null, chamber: Pair<ChamberMotion, ChamberReading?>? = null,
            cylinders: Int = 4, waiting: String = "Reconnecting to the OBD adapter",
        ) = Case(name) { h, t, p, d ->
            CarFrame(
                turn = h, heading = headingLabel(h), trace = t.state.value, here = p, dark = d, readout = "1:05:12",
                engine = engine ?: standIn.takeIf { chamber != null }, cylinders = cylinders, readoutLabel = "DRIVING", waiting = waiting,
                chamber = chamber?.first, reading = chamber?.second,
            )
        }
        listOf(
            Case("compass") { h, t, p, d -> base(h, t, p, d) },
            Case("compass-not-recording") { h, t, p, d -> base(h, t, p, d, readout = "") },
            panel("engine-4", engine(2100f, 20f, 35f, true)),
            panel("engine-6-hard", engine(4200f, 95f, 95f, true), cylinders = 6),
            panel("engine-3-waiting", engine(0f, 0f, 0f, false), cylinders = 3),
            panel("chamber-cruise", chamber = chamber(sample())),
            panel("chamber-full-load", chamber = chamber(sample(rpm = 4200f, maf = 48f, load = 95f, status = 0x04, o2 = 0.84f))),
            panel("chamber-target", chamber = chamber(sample(rpm = 4200f, maf = 48f, load = 95f, status = 0x04, o2 = 0.84f, target = 0.86f))),
            panel("chamber-fuel-cut", chamber = chamber(sample(rpm = 1800f, maf = 3f, load = 8f, status = 0x04, o2 = 0.05f))),
            panel("chamber-no-status", chamber = chamber(sample(status = null))),
            panel("chamber-no-maf", chamber = chamber(sample(maf = Float.NaN, map = 40f, iat = 30f, load = 92f, status = 0x04, o2 = 0.84f))),
            panel("chamber-waiting", chamber = chamber(null)),
        )
    }

    /** More than dithering apart (the gradient background varies by a shade along a row). */
    private fun differs(p: Int, q: Int) = listOf(16, 8, 0).any { kotlin.math.abs((p shr it and 0xFF) - (q shr it and 0xFF)) > 6 }

    private fun overlap(a: RectF, b: RectF, tol: Float = 0.5f) =
        a.left < b.right - tol && b.left < a.right - tol && a.top < b.bottom - tol && b.top < a.bottom - tol

    @Test fun everyPanel_atEverySize_fitsWithoutOverlap() {
        val trace = LiveTrace()
        val sim = DriveSim(lat = 12.92, lon = 77.67).apply { heading = 315.0 }.drive(60, 8f)
        sim.points.forEach(trace::add)
        val heading = trace.state.value.heading!!
        val renderer = CarClusterRenderer(app)
        val problems = ArrayList<String>()
        var smallestDp = Float.MAX_VALUE
        var smallestWhere = ""
        val dir = File("build/screens").apply { mkdirs() }
        val screenMin = LinkedHashMap<String, Float>()
        val screenMinWhat = HashMap<String, String>()
        for (screen in screens) {
            val sheet = ArrayList<Bitmap>()
            for (case in cases) for (dark in listOf(true, false)) {
                val log = ArrayList<Drawn>()
                renderer.record = log
                val frame = case.frame(heading, trace, sim.points.last(), dark)
                val bitmap = Bitmap.createBitmap(screen.w, screen.h, Bitmap.Config.ARGB_8888)
                renderer.draw(Canvas(bitmap), screen.w, screen.h, screen.area, screen.density, frame)
                renderer.record = null
                val where = "${screen.name}/${case.name}${if (dark) "" else "/day"}"
                // 1. Nothing outside the free area: outside it only the background (gradient and grid) shows.
                val a = screen.area
                val ground = Bitmap.createBitmap(screen.w, screen.h, Bitmap.Config.ARGB_8888).also { renderer.background(Canvas(it), screen.w, screen.h, screen.density, dark) }
                loop@ for (y in 0 until screen.h step 2) {
                    val xs = if (y < a.top || y >= a.bottom) 0 until screen.w else 0 until a.left
                    for (x in xs step 2) if (differs(bitmap.getPixel(x, y), ground.getPixel(x, y))) { problems += "$where: drawn outside the area at $x,$y"; break@loop }
                }
                val texts = log.filter { it.text && it.what.isNotBlank() }
                // The chamber shows wherever its text is readable: on every realistic screen.
                if (screen.realistic && case.name.startsWith("chamber") && log.none { it.what == "cylinder" }) problems += "$where: the engine stood in for the chamber"
                if (case.name.startsWith("chamber") && log.none { it.what == "cylinder" || it.what == "engine" }) problems += "$where: nothing drawn"
                for (t in texts) if (t.size / screen.density < 8f) problems += "$where: \"${t.what}\" is only %.1f dp".format(t.size / screen.density)
                val solids = log.filter { !it.text }
                val free = RectF(a)
                for (t in texts) {
                    if (t.rect.left < free.left - 1 || t.rect.right > free.right + 1 || t.rect.top < free.top - 1 || t.rect.bottom > free.bottom + 1) {
                        problems += "$where: \"${t.what}\" ${t.rect.toShortString()} leaves the area ${free.toShortString()}"
                    }
                    val dp = t.size / screen.density
                    if (screen.realistic && dp < smallestDp) { smallestDp = dp; smallestWhere = "$where \"${t.what}\"" }
                    if (dp < screenMin.getOrDefault(screen.name, Float.MAX_VALUE)) { screenMin[screen.name] = dp; screenMinWhat[screen.name] = "${case.name} \"${t.what}\"" }
                }
                for (s in solids) if (s.rect.left < free.left - 1 || s.rect.right > free.right + 1 || s.rect.top < free.top - 1 || s.rect.bottom > free.bottom + 1) {
                    problems += "$where: ${s.what} ${s.rect.toShortString()} leaves the area"
                }
                for (i in texts.indices) for (j in i + 1 until texts.size) if (overlap(texts[i].rect, texts[j].rect)) {
                    problems += "$where: \"${texts[i].what}\" overlaps \"${texts[j].what}\""
                }
                for (t in texts) for (s in solids) if (overlap(t.rect, s.rect)) problems += "$where: \"${t.what}\" covers the ${s.what}"
                if (dark) sheet += Bitmap.createBitmap(bitmap, a.left, a.top, a.width(), a.height())
            }
            // A contact sheet per screen: each panel's dark version, four across.
            val cw = sheet.first().width
            val ch = sheet.first().height
            val cols = 4
            val out = Bitmap.createBitmap(cols * (cw + 8), ((sheet.size + cols - 1) / cols) * (ch + 8), Bitmap.Config.ARGB_8888)
            val c = Canvas(out).apply { drawColor(android.graphics.Color.WHITE) }
            sheet.forEachIndexed { i, b -> c.drawBitmap(b, (i % cols) * (cw + 8f), (i / cols) * (ch + 8f), null) }
            File(dir, "fit-${screen.name}.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        println("Smallest text on realistic screens: %.1f dp at %s".format(smallestDp, smallestWhere))
        screenMin.forEach { (k, v) -> println("smallest on $k: %.1f dp (%s)".format(v, screenMinWhat[k])) }
        problems.forEach(::println)
        assertTrue("${problems.size} layout problems, first: ${problems.take(8)}", problems.isEmpty())

    }
}
