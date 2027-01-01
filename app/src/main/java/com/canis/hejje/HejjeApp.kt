package com.canis.hejje

import android.app.Application
import com.canis.hejje.data.db.SafeDb
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class HejjeApp : Application() {
    lateinit var container: AppContainer
        private set

    /** The trips could not be made ready for this version; nothing else is started then, and the first page says so. */
    var stopped: SafeDb.Problem? = null
        private set

    override fun onCreate() {
        super.onCreate()
        stopped = SafeDb.problem(this)
        if (stopped != null) return
        container = AppContainer(this)
        container.notifier.createChannels()
        // If the app was killed or the phone rebooted mid-drive, pick the recording up again.
        container.controller.recover()
        // A vehicle's device that connected while the app was not running.
        container.controller.catchUp()
        // Keep a chip-level BLE auto-connect request open for BLE-only vehicles.
        container.bleWatcher.watch(container.settings.data.map { it.vehicles })
        com.canis.hejje.recording.OldMotionStart.clear(this)
        container.scope.launch { container.log.prune() }
        container.scope.launch { container.upgradeStats() }
        container.scheduleWork()
        // Keeps the home screen widget's drive card current.
        container.scope.launch { com.canis.hejje.widget.HejjeWidget.follow(this@HejjeApp, container.controller.live) }
        // Back up to GitHub after each saved, edited or deleted trip (or daily, weekly), when set up.
        container.github.watch(
            container.scope, container.trips.trips, container.db.roadSegments().observe(),
            others = listOf(
                container.db.zones().observe(),
                container.db.sightings().observe(),
                container.db.savedViews().observe(),
                container.db.moments().observe(),
                container.db.routes().observe(),
                // The vehicles and the other backed-up settings (not the phone's own state).
                container.settings.data.map { container.settings.export(it) },
            ),
        )
        container.github.schedulePeriodic()
    }
}
