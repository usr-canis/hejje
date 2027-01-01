package com.canis.hejje.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class SettingsData(
    val carAddress: String? = null,
    val carName: String? = null,
    val autoRecord: Boolean = true,
    val mergeGapMin: Int = 90,
    val minTripM: Int = 0,
    val miles: Boolean = false,
    /** 0 = best accuracy (1 s charging / 2 s battery), 1 = battery saver (2 s / 5 s). */
    val gpsMode: Int = 0,
    /** 0 = low, 1 = normal, 2 = high. */
    val brakeSensitivity: Int = 1,
    val placeLookup: Boolean = true,
    val tileCacheMb: Int = 200,
    /** 0 = right away, 1 = after 5 minutes, 2 = when the trip can no longer continue, 3 = off. */
    val summaryTiming: Int = 0,
    val widgetLastTrip: Boolean = true,
    /** Offer to turn Location on when a drive starts with it off, and off again afterwards. */
    val locationPrompts: Boolean = true,
    /** 0 = follow system, 1 = light, 2 = dark. */
    val theme: Int = 0,
    val backupUri: String? = null,
    val lastBackup: Long = 0,
    /** The last backup into the folder did not work. */
    val backupFailed: Boolean = false,
    /** Of the last folder backup: trips that could not be read and are not in it, and older copies with more trips that stayed. */
    val backupUnread: Int = 0,
    val backupStayed: Int = 0,
    /** Trips asked where copies should go, and was told no; or a copy was written by hand. It asks only once. */
    val copyAsked: Boolean = false,
    val backupKeep: Int = 4,
    /** The folder backup: [BackupEvery.DAILY], [BackupEvery.WEEKLY], [BackupEvery.MONTHLY] or [BackupEvery.MANUAL]. */
    val backupEvery: Int = BackupEvery.WEEKLY,
    val zonesInApp: Boolean = false,
    /** The engine rests at the end of trip pages and Insights (OBD drives only). */
    val showEngine: Boolean = true,
    val routeBySpeed: Boolean = true,
    /** Look up the weather a trip had, to show it on the trip's map. */
    val mapWeather: Boolean = true,
    /** Trip maps show the land as satellites saw it that season (tiles from NASA). */
    val mapLand: Boolean = true,
    /** Look up the animals recorded along the wild parts of a trip. */
    val mapWildlife: Boolean = true,
    /** Colour trip routes by fuel economy (trips with OBD fuel figures); wins over [routeBySpeed]. */
    val routeByFuel: Boolean = false,
    /** Fuel colours auto-adjust to this car's own driving (a learned scale) instead of [fuelGreen] and [fuelRed]. */
    val fuelLearned: Boolean = false,
    /** Fuel colours: green at this many km per unit of fuel and better, when not auto-adjusting. */
    val fuelGreen: Int = com.canis.hejje.obd.FuelScale.GREEN,
    /** Fuel colours: red at this many km per unit of fuel and worse, when not auto-adjusting. */
    val fuelRed: Int = com.canis.hejje.obd.FuelScale.RED,
    val onboardingDone: Boolean = false,
    val lastAutoStart: Long = 0,
    val lastProblem: String? = null,
    val lastProblemAt: Long = 0,
    val parkedLat: Double? = null,
    val parkedLon: Double? = null,
    val parkedAt: Long = 0,
    /** Ask about food and coffee stops, and say when a liked one is coming up at meal times. */
    /** OBD adapter: off by default; when off nothing about it shows or runs. */
    val obdEnabled: Boolean = false,
    /** Connect to the saved adapter whenever a recording starts. */
    val obdAuto: Boolean = true,
    /** Say aloud what is wrong with the engine while driving. */
    val engineVoice: Boolean = true,
    val obdAddress: String? = null,
    val obdName: String? = null,
    /** "classic" or "ble": how the saved adapter talks. */
    val obdTransport: String? = null,
    /** The checked adapter's [com.canis.hejje.obd.ObdProfile], as JSON. */
    val obdProfile: String? = null,
    val obdCheckedAt: Long = 0,
    /** [com.canis.hejje.obd.FuelType] ordinal. */
    val fuelType: Int = 0,
    /** Engine size, cc: only for fuel estimates on cars without an air flow sensor. */
    val engineCc: Int = 1200,
    /** The engine's cylinders. */
    val cylinders: Int = 4,
    /** The engine's highest RPM (0: not set); readings above it are adapter errors, see [com.canis.hejje.obd.RpmLimit]. */
    val maxRpm: Int = 0,
    /** Raised buildings on the live map. */
    val live3d: Boolean = true,
    /** The vehicle on the live maps is a tiger that walks and runs with it; off: an arrow. */
    val liveTiger: Boolean = false,
    /** Places (ids) not shown on the live map. */
    val liveHiddenPlaces: Set<Long> = emptySet(),
    /** Trip lines follow the roads (and distances are measured along them); off: raw GPS. */
    val followRoads: Boolean = true,
    /** The one-time Insights note that distances now follow the roads: 0 not needed, 1 show, 2 seen. */
    val roadsNote: Int = 0,
    /** Wheel speed correction learned from GPS, and from how many readings. */
    val obdScale: Float = 1f,
    val obdScaleCount: Int = 0,
    /** The garage ([com.canis.hejje.domain.Garage] JSON); null until first edited (then built from the car settings above). */
    val vehiclesJson: String? = null,
    /** The vehicle used last: a manual start uses it. */
    val lastVehicleId: Long = com.canis.hejje.domain.Vehicle.FIRST_ID,
    /** The adapters ([com.canis.hejje.obd.ObdAdapters] JSON); null until first edited (then the one above). */
    val obdAdaptersJson: String? = null,
    /** Per-phone tag automatically added to every new trip saved on this device (not synced via backup). */
    val driverTag: String = "",
) {
    /** Every OBD adapter set up (empty: none). */
    val adapters: List<com.canis.hejje.obd.ObdAdapter> by lazy {
        com.canis.hejje.obd.ObdAdapters.decode(obdAdaptersJson)
            ?: obdAddress?.let { listOf(com.canis.hejje.obd.ObdAdapter(1, it, obdName ?: it, obdTransport, obdProfile, obdCheckedAt)) }
            ?: emptyList()
    }

    fun withAdapters(list: List<com.canis.hejje.obd.ObdAdapter>): SettingsData =
        copy(obdAdaptersJson = com.canis.hejje.obd.ObdAdapters.encode(list))

    /**
     * The adapter used on [vehicleId]'s drives: its own choice, or for a car that has not chosen,
     * the first adapter; null for bicycles, OBD off, a bike with none chosen, or one since removed.
     */
    fun adapterFor(vehicleId: Long?): com.canis.hejje.obd.ObdAdapter? {
        val v = vehicle(vehicleId)
        if (!v.usesObd) return null
        return when {
            v.adapterId != null -> adapters.firstOrNull { it.id == v.adapterId }
            v.kind == com.canis.hejje.domain.VehicleKind.CAR -> adapters.firstOrNull()
            else -> null
        }
    }

    /**
     * [vehicleId]'s engine settings. A car's unset values are the ones set for the whole app
     * before cars had their own; a bike's are typical of a small petrol motorbike.
     */
    fun car(vehicleId: Long?): com.canis.hejje.obd.CarSetup {
        val v = vehicle(vehicleId)
        if (v.kind.twoWheeler) return com.canis.hejje.obd.CarSetup(
            fuel = com.canis.hejje.obd.FuelType.entries.getOrElse(v.fuelType ?: 0) { com.canis.hejje.obd.FuelType.PETROL },
            engineCc = v.engineCc ?: com.canis.hejje.obd.CarSetup.BIKE_CC,
            cylinders = v.cylinders ?: 1,
            maxRpm = v.maxRpm ?: 0,
            fuelLearned = v.fuelLearned ?: true,
            fuelGreen = v.fuelGreen ?: com.canis.hejje.obd.FuelScale.BIKE_GREEN,
            fuelRed = v.fuelRed ?: com.canis.hejje.obd.FuelScale.BIKE_RED,
            speedScale = v.speedScale ?: 1f,
            speedScaleCount = v.speedScaleCount ?: 0,
            twoWheeler = true,
        )
        return com.canis.hejje.obd.CarSetup(
            fuel = com.canis.hejje.obd.FuelType.entries.getOrElse(v.fuelType ?: fuelType) { com.canis.hejje.obd.FuelType.PETROL },
            engineCc = v.engineCc ?: engineCc,
            cylinders = v.cylinders ?: cylinders,
            maxRpm = v.maxRpm ?: maxRpm,
            fuelLearned = v.fuelLearned ?: fuelLearned,
            fuelGreen = v.fuelGreen ?: fuelGreen,
            fuelRed = v.fuelRed ?: fuelRed,
            speedScale = v.speedScale ?: obdScale,
            speedScaleCount = v.speedScaleCount ?: obdScaleCount,
        )
    }

    /** The garage with [id]'s vehicle changed by [change]. */
    fun withVehicle(id: Long, change: (com.canis.hejje.domain.Vehicle) -> com.canis.hejje.domain.Vehicle): SettingsData =
        withVehicle(change(vehicle(id)))

    /** Every vehicle in the garage (never empty). */
    val vehicles: List<com.canis.hejje.domain.Vehicle> by lazy {
        com.canis.hejje.domain.Garage.decode(vehiclesJson)
            ?: com.canis.hejje.domain.Garage.legacy(carAddress, carName, autoRecord, brakeSensitivity)
    }

    fun vehicle(id: Long?): com.canis.hejje.domain.Vehicle = com.canis.hejje.domain.Garage.of(vehicles, id)

    /** The garage with [v] added or replaced. */
    fun withVehicle(v: com.canis.hejje.domain.Vehicle): SettingsData {
        val list = vehicles.toMutableList()
        val i = list.indexOfFirst { it.id == v.id }
        if (i >= 0) list[i] = v else list += v
        return copy(vehiclesJson = com.canis.hejje.domain.Garage.encode(list))
    }

    /** With OBD on, the unit [vehicleId]'s fuel is counted in ("L" or "kg"); null with OBD off (nothing about fuel shows). */
    fun fuelUnit(vehicleId: Long? = lastVehicleId, at: Long = Long.MAX_VALUE): String? = if (obdEnabled) car(vehicleId, at).fuel.unit else null

    /** [vehicleId]'s engine settings with the fuel it ran on [at] that time. */
    fun car(vehicleId: Long?, at: Long): com.canis.hejje.obd.CarSetup {
        val now = car(vehicleId)
        val then = vehicle(vehicleId).fuelBefore.sortedBy { it.until }.firstOrNull { at < it.until } ?: return now
        return now.copy(fuel = com.canis.hejje.obd.FuelType.entries.getOrElse(then.type) { now.fuel })
    }

    /** The garage with [vehicleId] running on [fuel] from [now] on. */
    fun withFuel(vehicleId: Long, fuel: com.canis.hejje.obd.FuelType, now: Long): SettingsData {
        val was = car(vehicleId).fuel
        return if (was == fuel) this else withVehicle(vehicleId) { it.copy(fuelType = fuel.ordinal, fuelBefore = it.fuelBefore + com.canis.hejje.domain.FuelUntil(now, was.ordinal)) }
    }

    val mergeGapMs: Long get() = mergeGapMin * 60_000L
    val brakeThreshold: Float get() = floatArrayOf(3.6f, 3.0f, 2.5f)[brakeSensitivity.coerceIn(0, 2)]
    val accelThreshold: Float get() = floatArrayOf(3.2f, 2.7f, 2.3f)[brakeSensitivity.coerceIn(0, 2)]
}

/** How often the folder backup runs. */
object BackupEvery {
    const val DAILY = 0
    const val WEEKLY = 1
    const val MANUAL = 2
    const val MONTHLY = 3
}
