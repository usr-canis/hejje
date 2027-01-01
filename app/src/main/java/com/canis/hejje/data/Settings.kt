package com.canis.hejje.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.canis.hejje.R
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One for the whole app. */
@Volatile private var opened: DataStore<Preferences>? = null
private val opening = Any()
private val Context.store: DataStore<Preferences> get() = opened ?: synchronized(opening) { opened ?: openSettings(this, preferencesDataStoreFile("settings")).also { opened = it } }

/** A damaged file would close the app at every start, with the trips behind it: it is kept beside, and the settings begin anew. */
internal fun openSettings(context: Context, file: File): DataStore<Preferences> = PreferenceDataStoreFactory.create(
    corruptionHandler = ReplaceFileCorruptionHandler {
        runCatching { file.copyTo(File(file.path + ".damaged"), overwrite = true) }
        preferencesOf(stringPreferencesKey("lastProblem") to context.getString(R.string.problem_settings), longPreferencesKey("lastProblemAt") to System.currentTimeMillis())
    },
) { file }

class SettingsStore(context: Context, scope: CoroutineScope) {
    private val store = context.applicationContext.store

    private object K {
        val carAddress = stringPreferencesKey("carAddress")
        val carName = stringPreferencesKey("carName")
        val autoRecord = booleanPreferencesKey("autoRecord")
        val mergeGapMin = intPreferencesKey("mergeGapMin")
        val minTripM = intPreferencesKey("minTripM")
        val miles = booleanPreferencesKey("miles")
        val gpsMode = intPreferencesKey("gpsMode")
        val brakeSensitivity = intPreferencesKey("brakeSensitivity")
        val placeLookup = booleanPreferencesKey("placeLookup")
        val tileCacheMb = intPreferencesKey("tileCacheMb")
        val summaryTiming = intPreferencesKey("summaryTiming")
        val widgetLastTrip = booleanPreferencesKey("widgetLastTrip")
        val locationPrompts = booleanPreferencesKey("locationPrompts")
        val theme = intPreferencesKey("theme")
        val backupUri = stringPreferencesKey("backupUri")
        val lastBackup = longPreferencesKey("lastBackup")
        val backupFailed = booleanPreferencesKey("backupFailed")
        val backupUnread = intPreferencesKey("backupUnread")
        val backupStayed = intPreferencesKey("backupStayed")
        val copyAsked = booleanPreferencesKey("copyAsked")
        val backupKeep = intPreferencesKey("backupKeep")
        val backupEvery = intPreferencesKey("backupEvery")
        val zonesInApp = booleanPreferencesKey("zonesInApp")
        val showEngine = booleanPreferencesKey("showEngine")
        val routeBySpeed = booleanPreferencesKey("routeBySpeed")
        val mapWeather = booleanPreferencesKey("mapWeather")
        val mapLand = booleanPreferencesKey("mapLand")
        val mapWildlife = booleanPreferencesKey("mapWildlife")
        val routeByFuel = booleanPreferencesKey("routeByFuel")
        val fuelLearned = booleanPreferencesKey("fuelLearned")
        val fuelGreen = intPreferencesKey("fuelGreen")
        val fuelRed = intPreferencesKey("fuelRed")
        val onboardingDone = booleanPreferencesKey("onboardingDone")
        val lastAutoStart = longPreferencesKey("lastAutoStart")
        val lastProblem = stringPreferencesKey("lastProblem")
        val lastProblemAt = longPreferencesKey("lastProblemAt")
        val parkedLat = doublePreferencesKey("parkedLat")
        val parkedLon = doublePreferencesKey("parkedLon")
        val parkedAt = longPreferencesKey("parkedAt")
        val obdEnabled = booleanPreferencesKey("obdEnabled")
        val obdAuto = booleanPreferencesKey("obdAuto")
        val engineVoice = booleanPreferencesKey("engineVoice")
        val obdAddress = stringPreferencesKey("obdAddress")
        val obdName = stringPreferencesKey("obdName")
        val obdTransport = stringPreferencesKey("obdTransport")
        val obdProfile = stringPreferencesKey("obdProfile")
        val obdCheckedAt = longPreferencesKey("obdCheckedAt")
        val fuelType = intPreferencesKey("fuelType")
        val engineCc = intPreferencesKey("engineCc")
        val cylinders = intPreferencesKey("cylinders")
        val maxRpm = intPreferencesKey("maxRpm")
        // Named for the car screen they were first made for; kept, so nobody's choice is lost.
        val live3d = booleanPreferencesKey("car3d")
        val liveTiger = booleanPreferencesKey("liveTiger")
        val liveHiddenPlaces = stringSetPreferencesKey("carHiddenPlaces")
        val followRoads = booleanPreferencesKey("followRoads")
        val roadsNote = intPreferencesKey("roadsNote")
        val obdScale = floatPreferencesKey("obdScale")
        val obdScaleCount = intPreferencesKey("obdScaleCount")
        val vehicles = stringPreferencesKey("vehicles")
        val lastVehicleId = longPreferencesKey("lastVehicleId")
        val obdAdapters = stringPreferencesKey("obdAdapters")
        val driverTag = stringPreferencesKey("driverTag")
    }

    private fun read(p: Preferences): SettingsData {
        val d = SettingsData()
        return SettingsData(
            carAddress = p[K.carAddress], carName = p[K.carName],
            autoRecord = p[K.autoRecord] ?: d.autoRecord,
            mergeGapMin = p[K.mergeGapMin] ?: d.mergeGapMin,
            minTripM = p[K.minTripM] ?: d.minTripM,
            miles = p[K.miles] ?: d.miles,
            gpsMode = p[K.gpsMode] ?: d.gpsMode,
            brakeSensitivity = p[K.brakeSensitivity] ?: d.brakeSensitivity,
            placeLookup = p[K.placeLookup] ?: d.placeLookup,
            tileCacheMb = p[K.tileCacheMb] ?: d.tileCacheMb,
            summaryTiming = p[K.summaryTiming] ?: d.summaryTiming,
            widgetLastTrip = p[K.widgetLastTrip] ?: d.widgetLastTrip,
            locationPrompts = p[K.locationPrompts] ?: d.locationPrompts,
            theme = p[K.theme] ?: d.theme,
            backupUri = p[K.backupUri], lastBackup = p[K.lastBackup] ?: 0, backupFailed = p[K.backupFailed] ?: false,
            backupUnread = p[K.backupUnread] ?: 0, backupStayed = p[K.backupStayed] ?: 0, copyAsked = p[K.copyAsked] ?: false,
            backupKeep = p[K.backupKeep] ?: d.backupKeep, backupEvery = p[K.backupEvery] ?: d.backupEvery,
            zonesInApp = p[K.zonesInApp] ?: d.zonesInApp,
            showEngine = p[K.showEngine] ?: d.showEngine,
            routeBySpeed = p[K.routeBySpeed] ?: d.routeBySpeed,
            mapWeather = p[K.mapWeather] ?: d.mapWeather,
            mapLand = p[K.mapLand] ?: d.mapLand,
            mapWildlife = p[K.mapWildlife] ?: d.mapWildlife,
            routeByFuel = p[K.routeByFuel] ?: d.routeByFuel,
            fuelLearned = p[K.fuelLearned] ?: d.fuelLearned,
            fuelGreen = p[K.fuelGreen] ?: d.fuelGreen,
            fuelRed = p[K.fuelRed] ?: d.fuelRed,
            onboardingDone = p[K.onboardingDone] ?: d.onboardingDone,
            lastAutoStart = p[K.lastAutoStart] ?: 0,
            lastProblem = p[K.lastProblem], lastProblemAt = p[K.lastProblemAt] ?: 0,
            parkedLat = p[K.parkedLat], parkedLon = p[K.parkedLon], parkedAt = p[K.parkedAt] ?: 0,
            
            obdEnabled = p[K.obdEnabled] ?: d.obdEnabled, obdAuto = p[K.obdAuto] ?: d.obdAuto, engineVoice = p[K.engineVoice] ?: d.engineVoice,
            obdAddress = p[K.obdAddress], obdName = p[K.obdName], obdTransport = p[K.obdTransport],
            obdProfile = p[K.obdProfile], obdCheckedAt = p[K.obdCheckedAt] ?: 0,
            fuelType = p[K.fuelType] ?: d.fuelType, engineCc = p[K.engineCc] ?: d.engineCc, cylinders = p[K.cylinders] ?: d.cylinders, maxRpm = p[K.maxRpm] ?: d.maxRpm,
            live3d = p[K.live3d] ?: d.live3d, liveTiger = p[K.liveTiger] ?: d.liveTiger,
            liveHiddenPlaces = p[K.liveHiddenPlaces]?.mapNotNull(String::toLongOrNull)?.toSet() ?: emptySet(),
            followRoads = p[K.followRoads] ?: d.followRoads, roadsNote = p[K.roadsNote] ?: d.roadsNote,
            obdScale = p[K.obdScale] ?: d.obdScale, obdScaleCount = p[K.obdScaleCount] ?: 0,
            vehiclesJson = p[K.vehicles], lastVehicleId = p[K.lastVehicleId] ?: d.lastVehicleId, obdAdaptersJson = p[K.obdAdapters],
            driverTag = p[K.driverTag] ?: "",
        )
    }

    private fun write(p: androidx.datastore.preferences.core.MutablePreferences, s: SettingsData) {
        fun <T> set(key: Preferences.Key<T>, value: T?) { if (value == null) p.remove(key) else p[key] = value }
        set(K.carAddress, s.carAddress); set(K.carName, s.carName); set(K.autoRecord, s.autoRecord)
        set(K.mergeGapMin, s.mergeGapMin); set(K.minTripM, s.minTripM); set(K.miles, s.miles)
        set(K.gpsMode, s.gpsMode); set(K.brakeSensitivity, s.brakeSensitivity); set(K.placeLookup, s.placeLookup)
        set(K.tileCacheMb, s.tileCacheMb); set(K.summaryTiming, s.summaryTiming); set(K.widgetLastTrip, s.widgetLastTrip)
        set(K.locationPrompts, s.locationPrompts)
        set(K.theme, s.theme); set(K.backupUri, s.backupUri); set(K.lastBackup, s.lastBackup); set(K.backupFailed, s.backupFailed); set(K.backupUnread, s.backupUnread); set(K.backupStayed, s.backupStayed); set(K.copyAsked, s.copyAsked); set(K.backupKeep, s.backupKeep); set(K.backupEvery, s.backupEvery)
        set(K.zonesInApp, s.zonesInApp)
        set(K.showEngine, s.showEngine)
        set(K.mapWeather, s.mapWeather)
        set(K.mapLand, s.mapLand)
        set(K.mapWildlife, s.mapWildlife)
        set(K.routeBySpeed, s.routeBySpeed); set(K.routeByFuel, s.routeByFuel); set(K.fuelLearned, s.fuelLearned); set(K.fuelGreen, s.fuelGreen); set(K.fuelRed, s.fuelRed); set(K.onboardingDone, s.onboardingDone); set(K.lastAutoStart, s.lastAutoStart)
        set(K.lastProblem, s.lastProblem); set(K.lastProblemAt, s.lastProblemAt)
        set(K.parkedLat, s.parkedLat); set(K.parkedLon, s.parkedLon); set(K.parkedAt, s.parkedAt)
        set(K.obdEnabled, s.obdEnabled); set(K.obdAuto, s.obdAuto); set(K.engineVoice, s.engineVoice); set(K.obdAddress, s.obdAddress); set(K.obdName, s.obdName)
        set(K.obdTransport, s.obdTransport); set(K.obdProfile, s.obdProfile); set(K.obdCheckedAt, s.obdCheckedAt)
        set(K.fuelType, s.fuelType); set(K.engineCc, s.engineCc); set(K.cylinders, s.cylinders); set(K.maxRpm, s.maxRpm); set(K.obdScale, s.obdScale); set(K.obdScaleCount, s.obdScaleCount)
        set(K.live3d, s.live3d); set(K.liveTiger, s.liveTiger)
        set(K.liveHiddenPlaces, s.liveHiddenPlaces.takeIf { it.isNotEmpty() }?.map(Long::toString)?.toSet())
        set(K.followRoads, s.followRoads); set(K.roadsNote, s.roadsNote)
        set(K.vehicles, s.vehiclesJson); set(K.lastVehicleId, s.lastVehicleId); set(K.obdAdapters, s.obdAdaptersJson)
        set(K.driverTag, s.driverTag.ifBlank { null })
    }

    /** Always holds the latest settings; loaded once up front so background receivers can read it at once. */
    private val state = MutableStateFlow(runBlocking { read(store.data.first()) })

    init {
        scope.launch { store.data.map(::read).collect { state.value = it } }
    }

    /** Always holds the latest settings, including a change made a moment ago by [update]. */
    val data: StateFlow<SettingsData> = state.asStateFlow()

    val current: SettingsData get() = data.value

    private val one = Mutex()

    suspend fun update(change: (SettingsData) -> SettingsData) {
        // Publish the saved result right away, so code that reads settings next sees the change. One after the other:
        // the later of two changes must not be hidden by the earlier.
        one.withLock { state.value = read(store.edit { p -> write(p, change(read(p))) }) }
    }

    /** Portable settings for the backup file (nothing tied to this phone's folders or state). */
    fun export(s: SettingsData): Map<String, String> = mapOf(
        "autoRecord" to s.autoRecord.toString(), "mergeGapMin" to s.mergeGapMin.toString(),
        "minTripM" to s.minTripM.toString(), "miles" to s.miles.toString(), "gpsMode" to s.gpsMode.toString(),
        "brakeSensitivity" to s.brakeSensitivity.toString(), "placeLookup" to s.placeLookup.toString(),
        "tileCacheMb" to s.tileCacheMb.toString(), "summaryTiming" to s.summaryTiming.toString(),
        "widgetLastTrip" to s.widgetLastTrip.toString(), "theme" to s.theme.toString(),
        "locationPrompts" to s.locationPrompts.toString(),
        "zonesInApp" to s.zonesInApp.toString(),
        "showEngine" to s.showEngine.toString(),
        "mapWeather" to s.mapWeather.toString(),
        "mapLand" to s.mapLand.toString(),
        "mapWildlife" to s.mapWildlife.toString(),
        "routeBySpeed" to s.routeBySpeed.toString(), "routeByFuel" to s.routeByFuel.toString(), "fuelLearned" to s.fuelLearned.toString(),
        "fuelGreen" to s.fuelGreen.toString(), "fuelRed" to s.fuelRed.toString(), "backupKeep" to s.backupKeep.toString(),
        "backupEvery" to s.backupEvery.toString(),
        "followRoads" to s.followRoads.toString(), "live3d" to s.live3d.toString(), "liveTiger" to s.liveTiger.toString(),
        "obdEnabled" to s.obdEnabled.toString(), "obdAuto" to s.obdAuto.toString(), "engineVoice" to s.engineVoice.toString(),
        "vehicles" to com.canis.hejje.domain.Garage.encode(s.vehicles),
        "obdAdapters" to com.canis.hejje.obd.ObdAdapters.encode(s.adapters),
    )

    /**
     * The settings of a backup file. The vehicles here stay as they are, and those that are not here come in; the other
     * settings only when [all]: a phone with trips has its own.
     */
    suspend fun restore(m: Map<String, String>, all: Boolean) {
        val garage = com.canis.hejje.domain.Garage.decode(m["vehicles"])?.let { from ->
            val here = current.vehicles.filter { it != com.canis.hejje.domain.Vehicle.DEFAULT || from.none { v -> v.id == it.id } }
            here + from.filter { v -> here.none { it.id == v.id } }
        }
        val rest = if (all) m else m.filterKeys { it == "obdAdapters" }
        import(rest - "vehicles" + listOfNotNull(garage?.let { "vehicles" to com.canis.hejje.domain.Garage.encode(it) }))
    }

    suspend fun import(m: Map<String, String>) = update { s ->
        fun b(k: String, d: Boolean) = m[k]?.toBooleanStrictOrNull() ?: d
        fun i(k: String, d: Int) = m[k]?.toIntOrNull() ?: d
        s.copy(
            autoRecord = b("autoRecord", s.autoRecord), mergeGapMin = i("mergeGapMin", s.mergeGapMin),
            minTripM = i("minTripM", s.minTripM), miles = b("miles", s.miles), gpsMode = i("gpsMode", s.gpsMode),
            brakeSensitivity = i("brakeSensitivity", s.brakeSensitivity), placeLookup = b("placeLookup", s.placeLookup),
            tileCacheMb = i("tileCacheMb", s.tileCacheMb), summaryTiming = i("summaryTiming", s.summaryTiming),
            widgetLastTrip = b("widgetLastTrip", s.widgetLastTrip), theme = i("theme", s.theme),
            locationPrompts = b("locationPrompts", s.locationPrompts),
            zonesInApp = b("zonesInApp", s.zonesInApp),
            showEngine = b("showEngine", s.showEngine),
            mapWeather = b("mapWeather", s.mapWeather),
            mapLand = b("mapLand", s.mapLand),
            mapWildlife = b("mapWildlife", s.mapWildlife),
            routeBySpeed = b("routeBySpeed", s.routeBySpeed), routeByFuel = b("routeByFuel", s.routeByFuel), fuelLearned = b("fuelLearned", s.fuelLearned),
            fuelGreen = i("fuelGreen", s.fuelGreen), fuelRed = i("fuelRed", s.fuelRed), backupKeep = i("backupKeep", s.backupKeep),
            backupEvery = i("backupEvery", s.backupEvery),
            followRoads = b("followRoads", s.followRoads), live3d = b("live3d", s.live3d), liveTiger = b("liveTiger", s.liveTiger),
            obdEnabled = b("obdEnabled", s.obdEnabled), obdAuto = b("obdAuto", s.obdAuto), engineVoice = b("engineVoice", s.engineVoice),
            vehiclesJson = m["vehicles"]?.takeIf { com.canis.hejje.domain.Garage.decode(it) != null } ?: s.vehiclesJson,
            // The adapters the restored cars point to (kept when this phone already has some).
            obdAdaptersJson = m["obdAdapters"]?.takeIf { s.adapters.isEmpty() && com.canis.hejje.obd.ObdAdapters.decode(it) != null } ?: s.obdAdaptersJson,
        )
    }

    suspend fun reset() {
        one.withLock { state.value = read(store.edit { it.clear() }) }
    }
}
