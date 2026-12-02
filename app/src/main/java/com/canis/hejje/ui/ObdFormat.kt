package com.canis.hejje.ui

import java.util.Locale
import kotlin.math.roundToInt

/** How OBD figures read on screen; shared by the phone and the car screens. */
object ObdFormat {
    /** Distance per unit of fuel: "15.8 km/L", "37.2 mpg", "22.0 km/kg". */
    fun economy(kmPerUnit: Float, unit: String, miles: Boolean): String = when {
        kmPerUnit.isNaN() || kmPerUnit <= 0f -> "–"
        miles && unit == "L" -> String.format(Locale.getDefault(), "%.1f mpg", kmPerUnit * 2.352146f)
        miles -> String.format(Locale.getDefault(), "%.1f mi/%s", kmPerUnit / 1.609344f, unit)
        else -> String.format(Locale.getDefault(), "%.1f km/%s", kmPerUnit, unit)
    }

    /** "≈ 1.8 L" (or kg). */
    fun fuel(amount: Float, unit: String): String =
        if (amount < 0.1f) String.format(Locale.getDefault(), "≈ %.2f %s", amount, unit)
        else if (amount < 10f) String.format(Locale.getDefault(), "≈ %.1f %s", amount, unit) else String.format(Locale.getDefault(), "≈ %d %s", amount.roundToInt(), unit)

    /** Fuel used so far on the car screen: "0.42 L", "3.8 L", "–" when unknown. */
    fun used(amount: Float, unit: String): String = when {
        amount.isNaN() -> "–"
        amount < 1f -> String.format(Locale.getDefault(), "%.2f %s", amount, unit)
        else -> String.format(Locale.getDefault(), "%.1f %s", amount, unit)
    }

    fun flow(perHour: Float, unit: String): String = if (perHour.isNaN()) "–" else String.format(Locale.getDefault(), "%.1f %s/h", perHour, unit)

    fun rpm(rpm: Float): String = if (rpm.isNaN()) "–" else String.format(Locale.getDefault(), "%,d rpm", rpm.roundToInt())

    fun temp(c: Float): String = if (c.isNaN()) "–" else "${c.roundToInt()} °C"

    fun volts(v: Float): String = if (v.isNaN()) "–" else String.format(Locale.getDefault(), "%.1f V", v)
}
