package com.canis.hejje.auto

import com.canis.hejje.obd.FuelLoop
import com.canis.hejje.obd.FuelType
import com.canis.hejje.obd.ObdFuel
import com.canis.hejje.obd.ObdProfile
import com.canis.hejje.obd.ObdSample
import com.canis.hejje.obd.Pid

/**
 * What the combustion chamber may show from one adapter reading, and how sure each figure is.
 * Nothing here is invented: a figure the car does not report is either worked out from ones it
 * does (and marked approximate or estimated) or left out.
 */
internal data class ChamberReading(
    val rpm: Float,
    /** Air into the engine, g/s. [airMeasured] is false when worked out from manifold pressure. */
    val airGs: Float,
    val airMeasured: Boolean,
    /** Fuel into the engine, g/s (0 during fuel cut, NaN unknown), and how it was found. */
    val fuelGs: Float,
    val fuelSure: Sure,
    /** The fuel system's state (PID 03), null if the car does not report it. */
    val loop: FuelLoop?,
    val fuelCut: Boolean,
    /** λ (actual ÷ ideal air-fuel ratio) and where it came from. */
    val lambda: Float,
    val lambdaSource: LambdaSource,
    /** Oxygen sensor volts before the catalyst; NaN when not reported. */
    val o2Pre: Float,
    /** Ideal air-fuel ratio of the fuel (14.7 petrol, 17.2 CNG). */
    val stoich: Float,
    val cylinders: Int,
) {
    enum class Sure {
        /** From the car's own fuel rate, or from air flow and a reported λ. */
        EXACT,
        /** From air flow while the engine holds the ideal mixture (closed loop): within a few %. */
        APPROX,
        /** Assumes the ideal mixture, or air worked out from manifold pressure. */
        EST,
    }

    enum class LambdaSource { MEASURED, TARGET, NONE }

    /** What the ratio line says. */
    sealed interface Ratio {
        /** A number the car reports (measured by a wide-range sensor, or the engine's target). */
        data class Reported(val afr: Float, val measured: Boolean) : Ratio
        /** Closed loop: the engine holds the ideal ratio using the oxygen sensor. */
        data class Held(val afr: Float) : Ratio
        /** Open loop with a basic sensor: it says rich or lean, not by how much. */
        data class SensorSays(val rich: Boolean) : Ratio
        data object FuelCut : Ratio
        data object Unknown : Ratio
    }

    val squirtsPerSecond: Float get() = if (rpm.isNaN()) 0f else rpm / 120f * cylinders

    /** Fuel per squirt, mg; 0 during fuel cut, NaN unknown. */
    val mgPerSquirt: Float
        get() = when {
            fuelCut -> 0f
            fuelGs.isNaN() || squirtsPerSecond <= 0f -> Float.NaN
            else -> fuelGs * 1000f / squirtsPerSecond
        }

    /** Gas leaving, g/s: whatever goes in comes out. */
    val exhaustGs: Float get() = if (airGs.isNaN()) Float.NaN else airGs + (if (fuelGs.isNaN()) 0f else fuelGs)

    /** Gas through one cylinder per cycle, g. */
    val gPerCycle: Float get() = if (squirtsPerSecond <= 0f || exhaustGs.isNaN()) 0f else exhaustGs / squirtsPerSecond

    fun ratio(): Ratio = when {
        fuelCut -> Ratio.FuelCut
        lambdaSource != LambdaSource.NONE -> Ratio.Reported(lambda * stoich, lambdaSource == LambdaSource.MEASURED)
        loop == FuelLoop.CLOSED || loop == FuelLoop.CLOSED_FAULT -> Ratio.Held(stoich)
        !o2Pre.isNaN() && o2Pre > RICH_V -> Ratio.SensorSays(rich = true)
        !o2Pre.isNaN() && o2Pre < LEAN_V -> Ratio.SensorSays(rich = false)
        else -> Ratio.Unknown
    }

    companion object {
        const val RICH_V = 0.6f
        const val LEAN_V = 0.3f
        private const val DECEL_LOAD = 30f
        private const val CUT_RPM = 1000f

        /** The car reports enough for the chamber: air, an oxygen sensor and the fuel system status; not diesel. */
        fun supported(profile: ObdProfile?, fuel: FuelType): Boolean =
            profile != null && fuel != FuelType.DIESEL &&
                (profile.has(Pid.MAF) || (profile.has(Pid.MAP) && profile.has(Pid.IAT))) &&
                (profile.has(Pid.O2_PRE) || profile.has(Pid.LAMBDA)) && profile.has(Pid.FUEL_STATUS)

        fun of(s: ObdSample, fuel: FuelType, engineCc: Int, cylinders: Int): ChamberReading {
            val air = ObdFuel.airGs(s, engineCc)
            val airMeasured = !s.maf.isNaN()
            val loop = if (s.fuelStatus.isNaN()) null else com.canis.hejje.obd.Pid.fuelLoop(s.fuelStatus.toInt())
            val (lambda, source) = when {
                !s.lambda.isNaN() && s.lambda > 0f -> s.lambda to LambdaSource.MEASURED
                !s.lambdaTarget.isNaN() && s.lambdaTarget > 0f -> s.lambdaTarget to LambdaSource.TARGET
                else -> Float.NaN to LambdaSource.NONE
            }
            val reportedRate = !s.fuelRate.isNaN() && fuel != FuelType.CNG
            // Fuel cut: the status says open loop for load or deceleration, and the engine is not loaded
            // (or the oxygen sensor reads lean); or the car's own fuel rate reads zero at speed.
            val decelerating = when {
                !s.load.isNaN() -> s.load < DECEL_LOAD
                !s.o2Pre.isNaN() -> s.o2Pre < 0.2f
                else -> false
            }
            val cut = !s.rpm.isNaN() && s.rpm > CUT_RPM &&
                ((loop == FuelLoop.LOAD_OR_DECEL && decelerating) || (reportedRate && s.fuelRate < 0.05f))
            val stoich = fuel.afr
            val (fuelGs, sure) = when {
                cut -> 0f to Sure.EXACT
                reportedRate -> s.fuelRate * fuel.gramsPerUnit / 3600f to Sure.EXACT
                air.isNaN() -> Float.NaN to Sure.EST
                source != LambdaSource.NONE -> air / (stoich * lambda) to (if (airMeasured) Sure.EXACT else Sure.EST)
                loop == FuelLoop.CLOSED || loop == FuelLoop.CLOSED_FAULT -> air / stoich to (if (airMeasured) Sure.APPROX else Sure.EST)
                else -> air / stoich to Sure.EST
            }
            return ChamberReading(
                rpm = s.rpm, airGs = air, airMeasured = airMeasured, fuelGs = fuelGs, fuelSure = sure,
                loop = loop, fuelCut = cut, lambda = lambda, lambdaSource = source,
                o2Pre = s.o2Pre, stoich = stoich, cylinders = cylinders,
            )
        }
    }
}
