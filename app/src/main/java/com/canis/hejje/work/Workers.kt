package com.canis.hejje.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.canis.hejje.HejjeApp
import com.canis.hejje.data.SettingsData
import com.canis.hejje.domain.Coverage
import java.util.concurrent.TimeUnit

private val Context.container get() = (applicationContext as HejjeApp).container
private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

/** Looks up missing place names once the phone is online. */
class PlaceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { applicationContext.container.places.fillMissing() }
        runCatching { applicationContext.container.places.fillVia() }
        return Result.success()
    }

    companion object {
        /** Never throws: a failed lookup request must not disturb saving or editing a trip. */
        fun enqueue(context: Context) {
            runCatching {
                WorkManager.getInstance(context).enqueueUniqueWork(
                    "places", ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<PlaceWorker>().setConstraints(online).setInitialDelay(5, TimeUnit.SECONDS).build(),
                )
            }
        }
    }
}

/** Posts the "trip finished" notification at the time chosen in Settings. */
class SummaryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        val delayed = inputData.getBoolean(KEY_DELAYED, false)
        // Another drive is under way: wait for it to end. If it joins this trip, the summary is
        // scheduled afresh for the longer trip (same trip, same job); otherwise this one follows.
        if (delayed && c.controller.isRecording) return Result.retry()
        val trip = c.trips.trip(inputData.getLong(KEY_TRIP, -1)) ?: return Result.success()
        // Still asking which vehicle it was: that question already shows the trip.
        if (trip.vehicleId == com.canis.hejje.domain.Vehicle.UNSET_ID && !trip.passenger) return Result.success()
        // No score when its speed is hardly known, and an estimate when hard events could not be seen on this drive.
        val score = runCatching { c.trips.segments(trip.id).let { if (it.isEmpty()) Coverage.Score.MEASURED else Coverage.of(it, c.trips.raw(trip.id)).fluidity } }.getOrDefault(Coverage.Score.MEASURED)
        val fault = if (!c.settings.current.obdEnabled) null else runCatching {
            com.canis.hejje.data.NewFaults(c.trips).of(trip)?.let { com.canis.hejje.data.NewFaults.text(it, runCatching { c.faultCodes }.getOrNull()) { id, a -> applicationContext.getString(id, *a) } }
        }.getOrNull()
        c.notifier.summary(trip, fluidity = score != Coverage.Score.NOT && c.trips.vehicleOf(trip.vehicleId).hasFluidity(trip.passenger), about = score == Coverage.Score.ABOUT, fault = fault)
        return Result.success()
    }

    companion object {
        private const val KEY_TRIP = "trip"
        private const val KEY_DELAYED = "delayed"
        private const val TAG = "summary"

        fun schedule(context: Context, tripId: Long, s: SettingsData) {
            runCatching { scheduleOrThrow(context, tripId, s) }
        }

        private fun scheduleOrThrow(context: Context, tripId: Long, s: SettingsData) {
            val wm = WorkManager.getInstance(context)
            val delayMin = when (s.summaryTiming) {
                0 -> 0L
                1 -> 5L
                2 -> s.mergeGapMin.toLong() + 1
                else -> {
                    wm.cancelAllWorkByTag(TAG)
                    return
                }
            }
            // One job per trip: a later, separate trip must not replace an earlier trip's summary.
            wm.enqueueUniqueWork(
                "$TAG-$tripId", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SummaryWorker>()
                    .addTag(TAG)
                    .setInputData(workDataOf(KEY_TRIP to tripId, KEY_DELAYED to (delayMin > 0)))
                    .setInitialDelay(delayMin, TimeUnit.MINUTES)
                    .setBackoffCriteria(BackoffPolicy.LINEAR, 5, TimeUnit.MINUTES)
                    .build(),
            )
        }
    }
}

/** The regular backup into the folder chosen in Settings (daily or weekly). */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        val result = c.backup.autoBackup()
        // Writing failed: twice more, some minutes apart. A folder that is gone needs you.
        if (result == com.canis.hejje.data.FolderBackup.FAILED && runAttemptCount < RETRIES) return Result.retry()
        when (result) {
            com.canis.hejje.data.FolderBackup.DONE -> c.settings.current.backupUnread.let { if (it > 0) c.notifier.folderBackupFailed(it) else c.notifier.cancel(com.canis.hejje.notify.Notifier.ID_FOLDER) }
            com.canis.hejje.data.FolderBackup.OFF -> {}
            else -> c.notifier.folderBackupFailed()
        }
        return Result.success()
    }
}

private const val RETRIES = 2

/**
 * Every 15 minutes: a vehicle's device connected without Android telling us (the app was asleep or
 * killed) starts its drive, and a drive that could not be saved is tried again.
 */
class CheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { c.controller.catchUp() }
        c.controller.saveAgain()
        // The Bluetooth check calls back within a few seconds.
        kotlinx.coroutines.delay(5_000)
        return Result.success()
    }
}

object Work {
    fun schedule(context: Context, backupEvery: Int = com.canis.hejje.data.BackupEvery.WEEKLY) {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniquePeriodicWork(
            CHECK, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<CheckWorker>(15, TimeUnit.MINUTES).build(),
        )
        // Updates come from the Play Store: stop the check that earlier (GitHub) versions scheduled.
        wm.cancelUniqueWork("update-check")
        scheduleBackup(context, backupEvery, ExistingPeriodicWorkPolicy.KEEP)
        // Also covers a widget placed before this was added (an update does not re-add it).
        com.canis.hejje.widget.WidgetRefresh.schedule(context)
    }

    /** The folder backup every day, week or month, or none (backing up by hand). [policy] UPDATE: the choice changed. */
    fun scheduleBackup(context: Context, every: Int, policy: ExistingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.UPDATE) = runCatching {
        val wm = WorkManager.getInstance(context)
        if (every == com.canis.hejje.data.BackupEvery.MANUAL) {
            wm.cancelUniqueWork(BACKUP)
            return@runCatching
        }
        val days = when (every) {
            com.canis.hejje.data.BackupEvery.DAILY -> 1L
            com.canis.hejje.data.BackupEvery.MONTHLY -> 30L
            else -> 7L
        }
        wm.enqueueUniquePeriodicWork(
            BACKUP, policy,
            PeriodicWorkRequestBuilder<BackupWorker>(days, TimeUnit.DAYS).setInitialDelay(1, TimeUnit.HOURS).build(),
        )
    }

    private const val BACKUP = "auto-backup"
    private const val CHECK = "check"
}
