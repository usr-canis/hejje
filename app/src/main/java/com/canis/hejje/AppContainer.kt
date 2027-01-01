package com.canis.hejje

import android.app.Application
import androidx.core.content.edit
import com.canis.hejje.data.BackupManager
import com.canis.hejje.data.DriveLog
import com.canis.hejje.data.PlaceRepository
import com.canis.hejje.data.RawBuffer
import com.canis.hejje.data.SettingsStore
import com.canis.hejje.data.TripRepository
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.notify.Notifier
import com.canis.hejje.recording.LocationPrompt
import com.canis.hejje.recording.RecordingController
import com.canis.hejje.recording.TripFinalizer
import com.canis.hejje.ui.components.label
import com.canis.hejje.work.Work
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.Cache
import okhttp3.OkHttpClient

/** Hand-wired dependencies; one instance for the whole app. */
class AppContainer(val app: Application) {
    companion object {
        private const val KEY_STATS_VERSION = "statsVersion"
        const val STATS_VERSION = 7
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsStore(app, scope)
    val db = HejjeDb.create(app)
    val trips = TripRepository(db, { id, at -> settings.current.car(id, at) }) { settings.current.vehicles }
    /** Chip-level BLE auto-connect watcher for BLE-only vehicles (e.g. scooters without Classic BT audio). */
    val bleWatcher by lazy { com.canis.hejje.recording.BleAutoConnectWatcher(app, controller, scope) }
    /** The lines of all drives, for the map of every road driven. */
    val roadLines by lazy { com.canis.hejje.ui.insights.RoadLines(this) }
    val notifier = Notifier(app)

    /** Identifies the app to map-tile and place-name servers, as their usage policies ask. */
    val userAgent = "Hejje/${BuildConfig.VERSION_NAME} (Android; +https://github.com/${BuildConfig.SOURCE_REPO})"

    val http: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build()) }
        .cache(Cache(File(app.cacheDir, "http"), 5L * 1024 * 1024))
        .build()

    /** Road map tiles for putting trips on the roads. */
    val roadTiles = com.canis.hejje.data.RoadTiles(http.newBuilder().cache(null).build(), File(app.filesDir, "road-tiles"))

    /** What the land looked like around a trip; the phone may clear it. */
    val landTiles = com.canis.hejje.data.LandTiles(http.newBuilder().cache(null).build(), File(app.cacheDir, "land"))

    /** Animals others recorded, kept once looked up; and the tiger reserves' borders. */
    val wildlife = com.canis.hejje.data.WildlifeRecords(http.newBuilder().cache(null).build(), File(app.filesDir, "wildlife"))
    val reserves by lazy { com.canis.hejje.domain.Reserves.load { app.assets.open(com.canis.hejje.domain.Reserves.FILE).bufferedReader().use { it.readText() } } }

    /** The landscapes of the world, and what the fault codes mean: both come with the app. */
    val landscapes by lazy { com.canis.hejje.domain.Reserves.landscapes { asset(com.canis.hejje.domain.Reserves.LANDSCAPES) } }
    val faultCodes by lazy { com.canis.hejje.domain.FaultCodes.load { asset(com.canis.hejje.domain.FaultCodes.FILE) } }
    private fun asset(name: String) = app.assets.open(name).bufferedReader().use { it.readText() }

    /** What is kept with each trip beyond its recording. */
    val extras = com.canis.hejje.data.ExtrasStore(db)

    /** Reads everything once and tells what it found. A trip counts as whole on GitHub when its drive was sent there. */
    val dbHealth by lazy {
        com.canis.hejje.data.DbHealth(db, trips, { com.canis.hejje.data.db.SafeDb.upgradedAt(app) }) { uuid -> github.config.value.on && github.sync?.onGithub(uuid) == true }
    }

    /** Looks up now what still waits for the trip that is being looked at. */
    suspend fun lookUp(tripId: Long) {
        if (extras.due(com.canis.hejje.data.ExtrasMaker(this).kinds()).any { it.tripId == tripId }) com.canis.hejje.work.ExtrasWorker.now(app, tripId)
    }

    /** Where the weather was kept before trips kept their own (until 1.51). */
    private val weatherDir = File(app.cacheDir, "weather")

    /** What was worked out about the drives for My routes. */
    private val workedOut = File(app.noBackupFilesDir, "worked-out")
    val ways = com.canis.hejje.data.Ways(trips, File(workedOut, "ways.bin"))
    val similar = com.canis.hejje.data.SimilarDrives(trips, ways)
    val routes = com.canis.hejje.data.RouteBook(this, File(workedOut, "roads.json"))
    val segments = com.canis.hejje.data.SegmentBook(trips, File(workedOut, "segments.json"))
    val places = PlaceRepository(db.places(), http, trips, settings, java.io.File(app.filesDir, "via-names.json")) {
        db.zones().all().filter { it.hide }.map { com.canis.hejje.domain.Zone(it.lat, it.lon, it.radiusM) }
    }
    val backup = BackupManager(app, db, trips, settings)
    /** The trips unpacked into plain tables, for Ask Engine and its queries. */
    val analyse by lazy {
        com.canis.hejje.data.AnalyseDb(app, db, trips, { settings.current }, { it.label(app) })
    }
    val github by lazy {
        com.canis.hejje.data.GithubBackup(
            app, http, backup, notifier = notifier,
            sync = com.canis.hejje.data.PhoneSync(app, db, trips, settings, backup, goOn = { !controller.isRecording && !controller.finishing.value }),
        )
    }
    val moments = com.canis.hejje.data.MomentStore(db)
    private val buffer = RawBuffer(File(app.filesDir, "raw"), db.raw())
    val log = DriveLog(db.log(), scope)
    private val finalizer = TripFinalizer(app, db.raw(), trips, settings, log, db.zones(), db.obd())
    val controller = RecordingController(
        app, settings, buffer, db.raw(), finalizer, scope,
        clock = com.canis.hejje.recording.DriveClock.app::now, locationPrompt = LocationPrompt(app, notifier, log), log = log,
        driveClock = com.canis.hejje.recording.DriveClock.app,
    )
    /** The OBD adapter; idle unless turned on in Settings. */
    val obd = com.canis.hejje.obd.ObdManager(app, settings, db.obd(), controller, scope, log)
    val engineVoice by lazy { com.canis.hejje.obd.EngineSpeaker(app, settings, controller, obd.live, scope, { faultCodes }) }
    init { engineVoice.watch() }
    init { finalizer.saved = { moments.fill(it) } }
    /** Recalculates every trip once when the way stats are computed has changed (Fluidity in 1.2.0, route shape in 1.4.0), or was wrong for some (6: trips restored from GitHub counted as a car's). */
    suspend fun upgradeStats() {
        val prefs = app.getSharedPreferences("app", android.content.Context.MODE_PRIVATE)
        if (prefs.getInt(KEY_STATS_VERSION, 1) >= STATS_VERSION) return
        runCatching { trips.recomputeAll() }.onSuccess {
            prefs.edit { putInt(KEY_STATS_VERSION, STATS_VERSION) }
            com.canis.hejje.widget.HejjeWidget.refresh(app)
        }
    }

    /** Changes a vehicle of the garage. What counts as slow or as hard braking depends on its kind and sensitivity: its trips are worked out again. */
    suspend fun changeVehicle(id: Long, change: (com.canis.hejje.domain.Vehicle) -> com.canis.hejje.domain.Vehicle) {
        val before = settings.current.vehicle(id)
        settings.update { it.withVehicle(change(it.vehicle(id))) }
        val now = settings.current.vehicle(id)
        if (now.kind == before.kind && now.sensitivity == before.sensitivity) return
        trips.recomputeAll(vehicle = id)
        com.canis.hejje.widget.HejjeWidget.refresh(app)
    }

    /**
     * Says which vehicle a trip was in, or that you were a passenger; its stats are worked out
     * again. A trip that had no vehicle and is the latest one is where that vehicle is parked now.
     */
    suspend fun assignVehicle(tripId: Long, vehicleId: Long, passenger: Boolean): com.canis.hejje.data.Undo? {
        val before = trips.trip(tripId) ?: return null
        val undo = trips.setVehicle(tripId, vehicleId, passenger)
        notifier.cancelVehicleQuestion(tripId)
        if (before.vehicleId == com.canis.hejje.domain.Vehicle.UNSET_ID && !passenger && vehicleId != com.canis.hejje.domain.Vehicle.UNSET_ID &&
            trips.latest()?.id == tripId
        ) {
            settings.update { it.copy(parkedLat = before.endLat, parkedLon = before.endLon, parkedAt = before.endTime, lastVehicleId = vehicleId) }
        }
        com.canis.hejje.widget.HejjeWidget.refresh(app)
        return undo
    }

    /**
     * Deletes every trip and all that belongs to them, with what was downloaded for the places they
     * went. The garage and the settings stay. False, and nothing is deleted, while a drive is recorded or saved.
     */
    suspend fun deleteAllData(): Boolean {
        if (controller.isRecording || controller.finishing.value) return false
        trips.deleteEverything()
        places.clearVia()
        settings.update { it.copy(parkedLat = null, parkedLon = null, parkedAt = 0) }
        routes.delete()
        ways.delete()
        segments.delete()
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            wildlife.clear()
            landTiles.clear()
            roadTiles.clear()
            weatherDir.deleteRecursively()
            github.deleteCopy()
            analyse.delete()
            File(app.filesDir, com.canis.hejje.data.BackupManager.DAMAGED).deleteRecursively()
            File(app.cacheDir, "shared").deleteRecursively()
            runCatching { http.cache?.evictAll() }
            app.getSharedPreferences("search", android.content.Context.MODE_PRIVATE).edit { clear() }
        }
        com.canis.hejje.widget.HejjeWidget.refresh(app)
        return true
    }

    fun scheduleWork() {
        runCatching { Work.schedule(app, settings.current.backupEvery) }
        // New and edited trips are put on the roads; older ones too, once.
        // What belongs to them is worked out after that.
        trips.afterEdit = { com.canis.hejje.work.RoadWorker.enqueue(app) }
        com.canis.hejje.work.RoadWorker.enqueue(app, delaySec = 30)
        // What belongs to a trip is looked up when the app starts, and whenever one comes in, from wherever.
        scope.launch {
            trips.trips.map { l -> l.map { it.trip.id } }.distinctUntilChanged().collectLatest {
                kotlinx.coroutines.delay(3_000)
                com.canis.hejje.work.ExtrasWorker.enqueue(app)
            }
        }
    }
}
