package com.canis.hejje.ui.live

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The tiger that stands for the vehicle: how it walks, trots, runs, sits, grooms and sleeps, as numbers.
 * A pose is a row of joint angles and paw places ([POSE] of them); [bones] turns it into the matrices
 * [TigerGl] draws the body with. Its units: 1 is about a shoulder's height, x points ahead, y left, z up.
 * No Android in here, so all of it can be tested.
 */
internal object Tiger {
    // A pose: the spine from the pelvis to the head, eight numbers a leg, the tail and the rest.
    const val RP = 0; const val RR = 1; const val SP = 2; const val SY = 3; const val CP = 4; const val CY = 5
    const val NP = 6; const val NY = 7; const val HP = 8; const val HY = 9; const val HR = 10
    /** The legs: front left, front right, hind left, hind right. Upper, lower, paw, outward, then where the paw is: along, up, its angle, its load. */
    const val LEG = 11; const val U = 0; const val LO = 1; const val PW = 2; const val OUT = 3; const val X = 4; const val Z = 5; const val A = 6; const val W = 7
    const val TS = 43; const val UP = 44
    /** 1: the paws are placed and the legs follow; 0: the leg's angles count. */
    const val IK = 45
    const val TD = 46; const val TU = 47; const val TY = 48; const val ST = 49
    const val POSE = 50
    const val BONES = 17
    private const val T2 = PI * 2

    fun leg(l: Int, k: Int) = LEG + 8 * l + k
    fun smooth(a: Double, b: Double, v: Double): Double { val x = ((v - a) / (b - a)).coerceIn(0.0, 1.0); return x * x * (3 - 2 * x) }
    private fun fract(x: Double) = x - floor(x)
    private fun pose(vararg v: Pair<Int, Double>) = FloatArray(POSE).also { p -> v.forEach { (i, x) -> p[i] = x.toFloat() } }
    private operator fun FloatArray.set(i: Int, v: Double) { this[i] = v.toFloat() }

    // ---- Size ----

    /** Its size (dp to the unit) at the live map's usual zoom, and how many metres a unit stands for. */
    private const val BASE = 26.0
    private const val LONG = 17.4

    /**
     * One rule for every map and zoom: its size on screen, dp to the unit, where the map shows [dpPerM] dp to
     * a metre. It has a fixed size on the ground; far out and close in it eases to a limit, never a dot, never a wall.
     */
    fun size(dpPerM: Double): Double {
        val x = log2(LONG * max(dpPerM, 1e-9) / BASE)
        return BASE * 2.0.pow(if (x > 0) ease(x, 1.2, 1.7) else -ease(-x, .4, .85))
    }

    private fun ease(x: Double, a: Double, b: Double) = if (x <= a) x else a + (b - a) * (1 - exp(-(x - a) / (b - a)))

    // ---- Moving ----

    /** A gait: when each paw lands, how long it stays, stride, lift, hind paws ahead, bob, bend, roll, sway, neck, drop, tail. */
    private class Gait(
        val f: DoubleArray, val d: Double, val s: Double, val l: Double, val h: Double, val b: Double, val x: Double,
        val r: Double, val y: Double, val n: Double, val u: Double, val td: Double, val tu: Double, val ts: Double,
    )

    /** Walk, trot, run. Between two of them the numbers change; two pictures are never mixed. */
    private val gaits = arrayOf(
        Gait(doubleArrayOf(.75, .25, .0, .5), .64, .31, .10, .0, .006, .0, .075, .13, .26, -.05, .80, .95, .5),
        Gait(doubleArrayOf(.5, 1.0, .0, .5), .46, .40, .16, .05, .022, .10, .035, .09, .16, -.05, .70, 1.0, .42),
        Gait(doubleArrayOf(.44, .57, .0, .12), .27, .60, .20, .16, .030, 1.0, .015, .02, .14, -.035, .66, .95, .80),
    )

    /**
     * One paw. Planted, it goes straight back with the road. In the air it follows one curve that leaves and
     * meets the road at the road's own speed, so nothing snaps.
     */
    private fun paw(o: FloatArray, l: Int, at: Double, duty: Double, s: Double, lift: Double) {
        val front = l < 2
        val ph = fract(at)
        val heel = if (front) .05 else .10
        val x: Double; val z: Double; val a: Double; val w: Double
        if (ph < duty) {
            val p = ph / duty
            val e = smooth(.25, 1.0, p).pow(1.2)
            x = s * (1 - 2 * p); z = heel * e; a = .6 * e; w = sin(PI * p).coerceAtLeast(0.0).pow(.7)
        } else {
            val q = (ph - duty) / (1 - duty)
            val v = -2 * s * (1 - duty) / duty
            val q2 = q * q; val q3 = q2 * q
            x = -s * (2 * q3 - 3 * q2 + 1) + v * (q3 - 2 * q2 + q) + s * (3 * q2 - 2 * q3) + v * (q3 - q2)
            val b = sin(PI * q.pow(.85)).coerceAtLeast(0.0).pow(1.25)
            z = heel * (1 - smooth(.0, .45, q)) + lift * b
            a = .6 * (1 - smooth(.15, .9, q)) + (if (front) .8 else .4) * b * (1 - smooth(.35, 1.0, q)) - .10 * sin(PI * smooth(.6, 1.0, q))
            w = -.35 * b
        }
        o[leg(l, X)] = x; o[leg(l, Z)] = z; o[leg(l, A)] = a; o[leg(l, W)] = w
    }

    /** The pose at [ph] strides, in gait [g] (0 walk, 1 trot, 2 run, and between), with steps [short] of their full length. */
    fun gait(ph: Double, g: Double, short: Double = 1.0): FloatArray {
        val i = min(1, floor(g).toInt())
        val k = smooth(.0, 1.0, g - i)
        val a = gaits[i]; val z = gaits[i + 1]
        fun m(n: (Gait) -> Double) = n(a) + (n(z) - n(a)) * k
        val w = sin(ph * T2); val c = cos(ph * T2)
        val fx = m { it.x }
        val f = cos((ph - .02) * T2); val f2 = cos((ph - .10) * T2)
        val y = m { it.y } * short
        val b2 = cos((2 * ph - .08) * T2)
        val o = FloatArray(POSE)
        o[IK] = 1f
        o[UP] = m { it.u } + m { it.b } * b2 + fx * .02 * cos((ph + .62) * T2)
        o[RR] = m { it.r } * w * short
        o[SY] = y * c
        o[CY] = -y * 1.35 * cos((ph - .06) * T2)
        o[NY] = y * .45 * c
        o[HR] = -m { it.r } * .7 * w
        o[RP] = -.24 * fx * f
        o[SP] = .26 * fx * f
        o[CP] = .20 * fx * f2
        o[ST] = -.075 * fx * f
        o[NP] = m { it.n } + (1 - fx) * .035 * b2 - .20 * fx * f2
        o[HP] = -m { it.n } * .8 + .02 * b2 - .02 * fx * f
        o[TS] = m { it.ts }
        o[TD] = m { it.td } + .05 * fx * f2
        o[TU] = m { it.tu }
        val stride = m { it.s } * short
        for (l in 0..3) {
            paw(o, l, ph + a.f[l] + (z.f[l] - a.f[l]) * k, m { it.d }, stride, m { it.l } * (.6 + .4 * short))
            // As filmed: the hind legs push off close together under the body, and open only as they swing
            // forward, to pass outside the front legs. The front paws land near the middle line.
            val side = if (l % 2 == 1) -1 else 1
            val q = o[leg(l, X)] / stride
            o[leg(l, OUT)] = side * (if (l < 2) -.05 - .03 * fx else -.055 + fx * (.215 * smooth(-.25, .95, q) - .02))
            o[leg(l, X)] = o[leg(l, X)] + if (l < 2) .03 + .03 * fx else m { it.h }
        }
        return o
    }

    // ---- Resting ----

    fun stand() = pose(NP to .04, HP to -.02, TS to .6, TD to .95, TU to 1.1)

    private fun hind(p: FloatArray, u: Double, w: Double, out: Double) = p.also {
        for (l in 2..3) { p[leg(l, U)] = u; p[leg(l, LO)] = 1.29; p[leg(l, PW)] = w; p[leg(l, OUT)] = if (l == 2) -out else out }
    }

    private fun fore(p: FloatArray, u: Double, l: Double, w: Double) = p.also {
        for (i in 0..1) { p[leg(i, U)] = u; p[leg(i, LO)] = l; p[leg(i, PW)] = w }
    }

    fun sit() = fore(hind(pose(RP to -.50, NP to .12, HP to .34, HY to -.35, NY to -.15, TS to .7, TD to .35, TU to .1, TY to .55), -.42, -1.02, .18), .48, .0, .0)

    /** Sitting, it licks a paw. */
    fun groom(t: Double): FloatArray {
        val l = sin(t * 5.2)
        return sit().also { o ->
            o[NP] = .50 + .03 * l; o[HP] = .55 + .10 * l; o[HY] = .10; o[NY] = .10; o[HR] = .12
            o[leg(0, U)] = -.85 + .03 * l; o[leg(0, LO)] = -1.15 + .05 * l; o[leg(0, PW)] = 1.15; o[leg(0, OUT)] = .12
        }
    }

    fun look(t: Double) = sit().also { o -> o[HY] = -.35 + .6 * sin(t * .55); o[NY] = -.15 + .32 * sin(t * .55) }
    fun lie() = fore(hind(pose(NP to .05, TS to .4, TD to .7, TU to .2, TY to .5), -.9, -1.05, .15), .9, -2.1, 1.1)
    fun sleep() = fore(
        hind(pose(RR to .12, SY to .50, CY to .48, NY to .50, CP to .12, NP to .88, HP to -.75, HY to .30, HR to -.10, TS to .06, TD to .8, TU to .1, TY to 1.5), -.9, -1.05, .0),
        .8, -2.1, 1.1,
    )

    enum class Act(val moves: Boolean = false) { WALK(true), TROT(true), RUN(true), STAND, SIT, GROOM, LOOK, LIE, SLEEP }

    /** What the tiger does, from the speed (km/h) alone. Poses run into each other. */
    class Mind {
        private var t = 0.0
        private var stride = 0.0
        private var v = 0.0
        private var gaitNow = 0.0
        private var gaitWant = 0
        private var go = 0.0
        private var begun = false
        private var rest = stand()
        /** How long it has been standing, seconds. */
        var still = 0.0; private set
        var pose = stand(); private set
        /** 0 to 1: how far it has turned to be seen from the side, at rest. */
        var turn = 0.0; private set
        /** The tail's own clock. */
        var tail = 0.0; private set
        var breath = 0.0; private set
        var act = Act.WALK; private set

        /** [dt] seconds on, at [kmh]. [parked]: the drive is over, it lies down and sleeps ([asleep]: it already does). [calm]: little happens. */
        fun step(dt: Double, kmh: Double, parked: Boolean = false, asleep: Boolean = false, calm: Boolean = false) {
            t += dt
            v += (kmh - v) * (1 - exp(-dt / .35))
            val s = v
            still = if (s < 1.5) still + dt else 0.0
            // It keeps a gait until the speed clearly calls for another, then changes within a second.
            if (gaitWant < 2 && s > FASTER[gaitWant]) gaitWant++ else if (gaitWant > 0 && s < SLOWER[gaitWant - 1]) gaitWant--
            val d = gaitWant - gaitNow
            gaitNow += sign(d) * min(abs(d), dt / .75)
            val i = min(1, floor(gaitNow).toInt())
            val hz = pace(i, s) + (pace(i + 1, s) - pace(i, s)) * (gaitNow - i)
            val moving = smooth(.6, 3.0, s)
            stride = fract(stride + hz * dt * smooth(.2, 1.2, s))
            tail += dt * (if (moving > 0) T2 * hz * .5 * moving + 1.7 * (1 - moving) else 1.7)
            val does = when {
                moving > 0 || still < 1.2 -> Act.STAND
                parked -> if (still < 4.2 && !asleep) Act.LIE else Act.SLEEP
                calm -> Act.SIT
                else -> { val c = (still - 1.2) % 26; if (c < 7) Act.SIT else if (c < 17) Act.GROOM else Act.LOOK }
            }
            act = if (moving > .4) Act.entries[Math.round(gaitNow).toInt()] else does
            val q = when (does) { Act.SIT -> sit(); Act.GROOM -> groom(t); Act.LOOK -> look(t); Act.LIE -> lie(); Act.SLEEP -> sleep(); else -> stand() }
            val k = if (parked && asleep && !begun) 1.0 else 1 - exp(-dt / (if (does == Act.SLEEP || does == Act.LIE) .9 else .45))
            begun = true
            go += (moving - go) * (1 - exp(-dt / .22))
            val on = if (go < .004) 0.0 else go
            val step = if (on > 0) gait(stride, gaitNow, .45 + .55 * smooth(1.0, 9.0, s)) else rest
            val p = FloatArray(POSE)
            for (n in 0 until POSE) {
                rest[n] = rest[n] + (q[n] - rest[n]) * k
                p[n] = rest[n] + (step[n] - rest[n]) * on
            }
            pose = p
            val side = if (still > 1.2) 1 else 0
            turn += (side - turn) * (1 - exp(-dt / (if (side == 1) .7 else .28)))
            breath = (if (does == Act.SLEEP) .016 else if (does == Act.STAND || does == Act.LIE) .004 else .009) * sin(t * (if (does == Act.SLEEP) 1.5 else 2.4))
        }

        /** Strides a second. */
        private fun pace(g: Int, s: Double) = when (g) {
            0 -> .72 + min(18.0, s) * .022
            1 -> 1.28 + (s - 14).coerceIn(0.0, 30.0) * .013
            else -> 1.75 + min(1.0, max(0.0, s - 40) / 60) * .6
        }

        private companion object {
            /** Above and below these, km/h, it changes gait. */
            val FASTER = doubleArrayOf(17.0, 46.0)
            val SLOWER = doubleArrayOf(13.0, 38.0)
        }
    }

    // ---- Bones ----

    private val PELVIS = doubleArrayOf(-.55, .0, .8)
    private val SPINE = doubleArrayOf(-.12, .0, .82)
    private val CHEST = doubleArrayOf(.36, .0, .8)
    private val NECK = doubleArrayOf(.62, .0, .86)
    private val HEAD = doubleArrayOf(.88, .0, .96)
    /** Shoulder or hip, elbow or knee, wrist or heel, paw. */
    val LEGS = arrayOf(fore(1), fore(-1), hind(1), hind(-1))
    private fun fore(s: Int) = arrayOf(doubleArrayOf(.46, .12 * s, .70), doubleArrayOf(.36, .135 * s, .42), doubleArrayOf(.44, .13 * s, .13), doubleArrayOf(.52, .13 * s, .07))
    private fun hind(s: Int) = arrayOf(doubleArrayOf(-.56, .10 * s, .72), doubleArrayOf(-.42, .13 * s, .44), doubleArrayOf(-.68, .12 * s, .24), doubleArrayOf(-.58, .12 * s, .07))

    /** Matrices of 3 rows by 4: a after b. */
    private fun mul(a: DoubleArray, b: DoubleArray): DoubleArray {
        val o = DoubleArray(12)
        for (r in 0..2) for (c in 0..3) o[r * 4 + c] = a[r * 4] * b[c] + a[r * 4 + 1] * b[4 + c] + a[r * 4 + 2] * b[8 + c] + if (c == 3) a[r * 4 + 3] else 0.0
        return o
    }

    /** A turn about [c]: [p] nose down, [y] to the left, [r] roll. */
    private fun turn(c: DoubleArray, p: Double = .0, y: Double = .0, r: Double = .0): DoubleArray {
        val cp = cos(p); val sp = sin(p); val cy = cos(y); val sy = sin(y); val cr = cos(r); val sr = sin(r)
        val m = doubleArrayOf(cy * cp, cy * sp * sr - sy * cr, cy * sp * cr + sy * sr, sy * cp, sy * sp * sr + cy * cr, sy * sp * cr - cy * sr, -sp, cp * sr, cp * cr)
        val o = DoubleArray(12)
        for (i in 0..2) {
            o[i * 4] = m[i * 3]; o[i * 4 + 1] = m[i * 3 + 1]; o[i * 4 + 2] = m[i * 3 + 2]
            o[i * 4 + 3] = c[i] - m[i * 3] * c[0] - m[i * 3 + 1] * c[1] - m[i * 3 + 2] * c[2]
        }
        return o
    }

    fun apply(m: DoubleArray, x: Double, y: Double, z: Double) = DoubleArray(3) { m[it * 4] * x + m[it * 4 + 1] * y + m[it * 4 + 2] * z + m[it * 4 + 3] }
    private fun wrap(a: Double) = atan2(sin(a), cos(a))

    /** The [BONES] matrices of pose [q]: pelvis, spine, chest, neck, head, then upper leg, lower leg and paw of each leg. It rests on the ground by [body]'s lowest point. */
    fun bones(q: FloatArray, body: TigerBody): Array<DoubleArray> {
        fun g(k: Int) = q[k].toDouble()
        val m = Array(BONES) { NONE }
        m[0] = turn(PELVIS, g(RP), .0, g(RR))
        m[1] = mul(m[0], turn(SPINE, g(SP), g(SY)))
        m[2] = mul(m[1], turn(CHEST, g(CP), g(CY)))
        for (r in 0..2) { m[1][r * 4 + 3] += m[1][r * 4] * g(ST) * .4; m[2][r * 4 + 3] += m[2][r * 4] * g(ST) }
        m[3] = mul(m[2], turn(NECK, g(NP), g(NY)))
        m[4] = mul(m[3], turn(HEAD, g(HP), g(HY), g(HR)))
        val ik = g(IK)
        for (l in 0..3) {
            val front = l < 2
            val c = LEGS[l]
            val from = m[if (front) 2 else 0]
            var hx = c[0][0]; var hz = c[0][2]
            var u = g(leg(l, U)); var lo = g(leg(l, LO)); var pw = g(leg(l, PW))
            if (ik > .001) {
                // Two bones reach for the paw's place; where it is too far they stretch out softly.
                hx += (if (front) .34 else .10) * g(leg(l, X)) * ik
                hz += (if (front) .02 else .0) * g(leg(l, W)) * ik
                val ax = c[2][0] + g(leg(l, X)) - from[3]
                val az = c[2][2] + g(leg(l, Z)) - g(UP) - from[11]
                val tx = from[0] * ax + from[8] * az - hx
                val tz = from[2] * ax + from[10] * az - hz
                val v1x = c[1][0] - c[0][0]; val v1z = c[1][2] - c[0][2]
                val v2x = c[2][0] - c[1][0]; val v2z = c[2][2] - c[1][2]
                val a = hypot(v1x, v1z); val b = hypot(v2x, v2z)
                val far = (a + b) * .998
                val soft = .045
                val d0 = hypot(tx, tz)
                val d = if (d0 > far - soft) far - soft * exp(-(d0 - far + soft) / soft) else max(abs(a - b) + .06, d0)
                val th = atan2(tz, tx)
                val al = acos(((a * a + d * d - b * b) / (2 * a * d)).coerceIn(-1.0, 1.0))
                val t1 = if (front) th - al else th + al
                val t2 = atan2(d * sin(th) - a * sin(t1), d * cos(th) - a * cos(t1))
                val up = wrap(atan2(v1z, v1x) - t1)
                val low = wrap(atan2(v2z, v2x) - t2)
                val lean = atan2(-from[8], from[10])
                u += (up - u) * ik
                lo += (wrap(low - up) - lo) * ik
                pw += (wrap(g(leg(l, A)) - lean - low) - pw) * ik
            }
            val upper = turn(c[0], u, .0, g(leg(l, OUT)))
            upper[3] += hx - c[0][0]; upper[11] += hz - c[0][2]
            val n = 5 + 3 * l
            m[n] = mul(from, upper)
            m[n + 1] = mul(m[n], turn(c[1], lo))
            m[n + 2] = mul(m[n + 1], turn(c[2], pw))
        }
        val lift = g(UP) - (if (ik < 1) body.lowest(m) * (1 - ik) else .0)
        for (b in m) b[11] += lift
        return m
    }

    /** The top of its head on screen, from where it stands: right and up, in its units, seen as [yaw] and [pitch] say. */
    fun crown(m: Array<DoubleArray>, yaw: Double, pitch: Double): Pair<Double, Double> {
        val p = apply(m[4], .92, .0, 1.12)
        return p[0] * sin(yaw) - p[1] * cos(yaw) to (p[0] * cos(yaw) + p[1] * sin(yaw)) * cos(pitch) + p[2] * sin(pitch)
    }

    private val NONE = DoubleArray(12)

    // ---- Tail ----

    private const val RINGS = 20
    private const val SIDES = 8
    /** Floats of [tail]: a place, a direction, and how far round and along. */
    const val TAIL = (RINGS - 1) * (SIDES + 1) * 2 * 8 + (RINGS - 2) * 2 * 8

    /** Its own tail, swinging, as one strip of triangles: from the rump of [root], never below the road. */
    fun tail(q: FloatArray, root: DoubleArray, t: Double): FloatArray {
        fun g(k: Int) = q[k].toDouble()
        val long = 1.12
        val ds = long / (RINGS - 1)
        val at = Array(RINGS) { NONE }
        val wide = DoubleArray(RINGS)
        var x = -.80; var y = .0; var z = .80
        for (i in 0 until RINGS) {
            val k = i / (RINGS - 1.0)
            at[i] = apply(root, x, y, z).also { it[2] = max(.06, it[2]) }
            wide[i] = .043 * (1 + .75 * exp(-k * 9)) * sqrt(max(.0, 1 - max(.0, (k - .9) / .1).pow(2)))
            val down = g(TD) * smooth(-.1, .35, k) + .9 * g(RP) * g(IK) - g(TU) * 1.25 * smooth(.45, 1.0, k)
            val aside = g(TY) * 1.5 * k + g(TS) * (.20 + 1.15 * k) * sin(t - k * 4.6)
            x -= ds * cos(down) * cos(aside); y += ds * cos(down) * sin(aside); z -= ds * sin(down)
        }
        val out = FloatArray(TAIL)
        var n = 0
        fun vertex(i: Int, k: Int) {
            val p = at[i]; val a = at[min(i + 1, RINGS - 1)]; val b = at[max(i - 1, 0)]
            var tx = a[0] - b[0]; var ty = a[1] - b[1]; var tz = a[2] - b[2]
            val l = sqrt(tx * tx + ty * ty + tz * tz).let { if (it == .0) 1.0 else it }
            tx /= l; ty /= l; tz /= l
            val sl = hypot(tx, ty).let { if (it == .0) 1.0 else it }
            val sx = -ty / sl; val sy = tx / sl
            var ux = -tz * sy; var uy = tz * sx; var uz = tx * sy - ty * sx
            if (uz < 0) { ux = -ux; uy = -uy; uz = -uz }
            val c = cos(k * T2 / SIDES); val s = sin(k * T2 / SIDES)
            val nx = sx * c + ux * s; val ny = sy * c + uy * s; val nz = uz * s
            for (v in doubleArrayOf(p[0] + nx * wide[i], p[1] + ny * wide[i], p[2] + nz * wide[i], nx, ny, nz, i / (RINGS - 1.0) * long * 6.2, i / (RINGS - 1.0))) out[n++] = v.toFloat()
        }
        for (i in 0 until RINGS - 1) for (k in 0..SIDES) {
            if (k == 0 && i > 0) vertex(i, k)
            vertex(i, k); vertex(i + 1, k)
            if (k == SIDES && i < RINGS - 2) vertex(i + 1, k)
        }
        return out
    }
}
