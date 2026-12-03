package com.canis.hejje.auto

/** What the car screen's engine feels, each from a real reading (first match wins, see [EngineMood.decide]). */
internal enum class Mood { NO_ADAPTER, OFF, STARTING, CHECK, HOT, COLD, REV, PUSH, COAST, CRUISE, IDLE, RUNNING }

internal enum class Eyes { OPEN, WIDE, HALF, CLOSED, HAPPY, WORRIED, ANGRY }
internal enum class Mouth { FLAT, SMALL, SMILE, OPEN, GRIT, WAVY }
internal enum class Mark { NONE, CHECK, SWEAT, ZZ }
internal enum class Tint { NONE, HOT, COLD }

/** How the whole engine moves, with one loop's length in seconds. */
internal enum class Move(val period: Float) {
    NONE(1f), BOB(1.2f), SHAKE(.14f), BUZZ(.07f), CATCH(.08f), SQUASH(.5f), SWAY(2.4f), BREATHE(3f), JITTER(.16f)
}

/** The face and motion drawn for a mood (Starting has four steps of its own). */
internal enum class Look(
    val eyes: Eyes, val mouth: Mouth, val move: Move,
    val mark: Mark = Mark.NONE, val tint: Tint = Tint.NONE, val grey: Boolean = false,
) {
    CHECK(Eyes.WORRIED, Mouth.WAVY, Move.JITTER, Mark.CHECK),
    HOT(Eyes.HALF, Mouth.OPEN, Move.BOB, Mark.SWEAT, Tint.HOT),
    COLD(Eyes.HALF, Mouth.SMALL, Move.BREATHE, tint = Tint.COLD),
    REV(Eyes.WIDE, Mouth.OPEN, Move.BUZZ),
    PUSH(Eyes.ANGRY, Mouth.GRIT, Move.SQUASH),
    COAST(Eyes.HAPPY, Mouth.SMILE, Move.SWAY),
    CRUISE(Eyes.OPEN, Mouth.SMILE, Move.BOB),
    IDLE(Eyes.OPEN, Mouth.FLAT, Move.BOB),
    OFF(Eyes.CLOSED, Mouth.FLAT, Move.BREATHE, Mark.ZZ),
    NO_ADAPTER(Eyes.CLOSED, Mouth.FLAT, Move.NONE, grey = true),

    /** Starting: the starter turns (eyes closed, then half open), it catches (wide), it settles. */
    CRANK_START(Eyes.CLOSED, Mouth.SMALL, Move.SHAKE),
    CRANKING(Eyes.HALF, Mouth.SMALL, Move.SHAKE),
    CAUGHT(Eyes.WIDE, Mouth.SMALL, Move.CATCH),
    SETTLING(Eyes.OPEN, Mouth.SMALL, Move.BOB),
    ;

    /** The open and half-open eyes blink now and then. */
    val blinks: Boolean get() = !grey && (eyes == Eyes.OPEN || eyes == Eyes.HALF)

    /** No fuel burns while the starter turns the engine. */
    val cranking: Boolean get() = this == CRANK_START || this == CRANKING
}

/**
 * The readings a mood is chosen from: rpm, throttle 0–100 % from closed to open, load %,
 * coolant °C, speed km/h (NaN unknown), the check-engine lamp, and the engine's highest RPM (0 not set).
 */
internal data class MoodReadings(
    val rpm: Float, val throttle: Float, val load: Float, val coolant: Float, val speed: Float,
    val mil: Boolean = false, val maxRpm: Int = 0,
)

/**
 * Chooses the engine's mood from the readings and keeps it at least [HOLD] seconds, so the face
 * does not flicker. No adapter, Engine off and Starting change at once. Starting follows the real
 * RPM: while it is under [CAUGHT_RPM] the starter is turning; once over, the engine has caught and
 * settles for [SETTLE] seconds before the readings choose again.
 */
internal class EngineMood {
    var mood = Mood.NO_ADAPTER
        private set
    var look = Look.NO_ADAPTER
        private set

    /** When [look] last changed (the motion and blinking start from there). */
    var lookSince = 0f
        private set

    private var since = 0f
    private var crankAt = 0f
    private var caughtAt = Float.NaN

    /** Moves on to [now] seconds with the latest readings (null while the adapter does not answer). */
    fun update(now: Float, r: MoodReadings?) {
        val next = when {
            r == null -> set(Mood.NO_ADAPTER, now).let { Look.NO_ADAPTER }
            r.rpm.isNaN() || r.rpm < RUNNING_RPM -> set(Mood.OFF, now).let { Look.OFF }
            mood == Mood.OFF || mood == Mood.STARTING -> starting(now, r)
            else -> {
                val m = decide(r)
                if (m != mood && (mood == Mood.NO_ADAPTER || now - since >= HOLD)) set(m, now)
                lookOf(mood)
            }
        }
        if (next != look) {
            look = next
            lookSince = now
        }
    }

    private fun starting(now: Float, r: MoodReadings): Look {
        if (mood == Mood.OFF) {
            set(Mood.STARTING, now)
            crankAt = now
            caughtAt = Float.NaN
        }
        if (caughtAt.isNaN() && r.rpm >= CAUGHT_RPM) caughtAt = now
        if (caughtAt.isNaN()) return if (now - crankAt < CLOSED_EYES) Look.CRANK_START else Look.CRANKING
        val t = now - caughtAt
        return when {
            t < WIDE_EYES -> Look.CAUGHT
            t < SETTLE -> Look.SETTLING
            else -> {
                set(decide(r), now)
                lookOf(mood)
            }
        }
    }

    private fun set(m: Mood, now: Float) {
        if (m != mood) {
            mood = m
            since = now
        }
    }

    companion object {
        const val HOLD = 2f
        const val RUNNING_RPM = 50f
        const val CAUGHT_RPM = 500f
        const val CLOSED_EYES = .6f
        const val WIDE_EYES = .8f
        const val SETTLE = 2f

        /** The running mood for one set of readings, first match wins. */
        fun decide(r: MoodReadings): Mood = when {
            r.mil -> Mood.CHECK
            r.coolant > 105f -> Mood.HOT
            r.coolant < 50f -> Mood.COLD
            r.maxRpm > 0 && r.rpm >= .7f * r.maxRpm -> Mood.REV
            r.throttle > 70f || r.load > 85f -> Mood.PUSH
            // Fuel cut: the pedal is up, the engine turns faster than idle, and it does almost no work.
            r.throttle < 2f && r.rpm > 1300f && !(r.load >= 20f) -> Mood.COAST
            r.speed > 5f && !(r.load >= 60f) -> Mood.CRUISE
            !(r.speed > 5f) && r.rpm < 1000f -> Mood.IDLE
            else -> Mood.RUNNING
        }

        fun lookOf(m: Mood): Look = when (m) {
            Mood.NO_ADAPTER -> Look.NO_ADAPTER
            Mood.OFF -> Look.OFF
            Mood.STARTING -> Look.SETTLING
            Mood.CHECK -> Look.CHECK
            Mood.HOT -> Look.HOT
            Mood.COLD -> Look.COLD
            Mood.REV -> Look.REV
            Mood.PUSH -> Look.PUSH
            Mood.COAST -> Look.COAST
            Mood.CRUISE -> Look.CRUISE
            Mood.IDLE, Mood.RUNNING -> Look.IDLE
        }
    }
}
