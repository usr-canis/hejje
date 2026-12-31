package com.canis.hejje.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.canis.hejje.MainActivity
import com.canis.hejje.R
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.StillWatch
import com.canis.hejje.recording.ControlReceiver
import com.canis.hejje.recording.LiveState
import com.canis.hejje.ui.components.label
import com.canis.hejje.ui.formatter

class Notifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    fun createChannels() {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_RECORDING, context.getString(R.string.channel_recording), NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_SUMMARY, context.getString(R.string.channel_summary), NotificationManager.IMPORTANCE_DEFAULT),
        )
        // Updates come from the Play Store now; remove the channel earlier versions created.
        nm.deleteNotificationChannel(CH_UPDATES_OLD)
        nm.createNotificationChannel(
            NotificationChannel(CH_LOCATION, context.getString(R.string.channel_location), NotificationManager.IMPORTANCE_HIGH),
        )
        // Stop reminders and replay videos, until 1.52.
        GONE.forEach(nm::deleteNotificationChannel)
        nm.createNotificationChannel(
            NotificationChannel(CH_STILL, context.getString(R.string.channel_still), NotificationManager.IMPORTANCE_HIGH),
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_BACKUP, context.getString(R.string.channel_backup), NotificationManager.IMPORTANCE_DEFAULT),
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_VEHICLE, context.getString(R.string.channel_vehicle), NotificationManager.IMPORTANCE_DEFAULT),
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_START, context.getString(R.string.channel_start), NotificationManager.IMPORTANCE_HIGH),
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_SAVE, context.getString(R.string.channel_save), NotificationManager.IMPORTANCE_HIGH),
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_MOMENT, context.getString(R.string.channel_moment), NotificationManager.IMPORTANCE_LOW),
        )
        nm.deleteNotificationChannel("navigation") // Android Auto's directions, until 1.41
    }

    fun canPost(): Boolean = manager.areNotificationsEnabled() && (
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )

    private fun open(extra: (Intent.() -> Unit)? = null, requestCode: Int = 0): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        extra?.invoke(intent)
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /**
     * Ongoing notification: the system counts the elapsed time itself, so we only update when the
     * distance or the road changes. On Android 16 and newer it is a Live Update: it stays at the top of the
     * shade and on the lock screen, and shows [chip] (the distance) in the status bar.
     * @param pause what can be done about a pause: true while paused, false when it can be, null: nothing to do (the vehicle tells).
     */
    fun recording(startedAt: Long, title: String, text: String?, finishing: Boolean, chip: String? = null, pause: Boolean? = null): Notification {
        fun control(request: Int, action: String) = PendingIntent.getBroadcast(
            context, request, Intent(context, ControlReceiver::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getBroadcast(
            context, 1, Intent(context, ControlReceiver::class.java).setAction(ControlReceiver.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(context, CH_RECORDING)
            .setSmallIcon(R.drawable.ic_stat_hejje)
            .setColor(ContextCompat.getColor(context, R.color.accent))
            .setContentTitle(if (finishing) context.getString(R.string.notif_saving) else title)
            .setContentIntent(open())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setRequestPromotedOngoing(true)
        if (finishing) b.setShortCriticalText(context.getString(R.string.notif_chip_saving))
        else if (chip != null) b.setShortCriticalText(chip)
        if (!finishing) {
            b.setContentText(text)
                .setWhen(startedAt).setUsesChronometer(pause != true).setShowWhen(pause != true)
                .addAction(0, context.getString(R.string.moment_mark), control(21, ControlReceiver.ACTION_MARK))
            if (pause != null) b.addAction(0, context.getString(if (pause) R.string.action_resume else R.string.action_pause), control(22, if (pause) ControlReceiver.ACTION_RESUME else ControlReceiver.ACTION_PAUSE))
            b.addAction(0, context.getString(R.string.action_stop), stop)
        }
        return b.build()
    }

    /**
     * What the notification says of a drive: how far, and the road being driven, or without one the vehicle. That there
     * is no GPS, or a pause, is said instead, with since when. The time counts by itself beside it.
     */
    fun drive(live: LiveState?, road: String?, vehicle: String?, f: Formatter = context.formatter()): Pair<String, String?> {
        val state = context.getString(if (live?.paused == true) R.string.notif_paused else R.string.drive_recording)
        if (live == null || !live.hasFix) return state to (if (live?.paused == true) context.getString(R.string.notif_since, f.time(live.pausedAt)) else context.getString(R.string.notif_waiting_gps))
        return context.getString(R.string.notif_drive_title, state, f.distance(live.distanceM)) to when {
            live.paused -> context.getString(R.string.notif_since, f.time(live.pausedAt))
            live.gap -> context.getString(R.string.notif_no_gps, f.time(live.lastFixAt))
            else -> road ?: vehicle
        }
    }

    /** One tap kept it; what it was can be said later. Quiet, and gone by itself. */
    fun momentMarked(uuid: String, time: String) {
        val undo = PendingIntent.getBroadcast(
            context, uuid.hashCode(), Intent(context, ControlReceiver::class.java).setAction(ControlReceiver.ACTION_UNMARK).putExtra(ControlReceiver.EXTRA_MOMENT, uuid),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        notify(
            ID_MOMENT,
            NotificationCompat.Builder(context, CH_MOMENT)
                .setSmallIcon(R.drawable.ic_stat_hejje)
                .setColor(ContextCompat.getColor(context, R.color.accent))
                .setContentTitle(context.getString(R.string.moment_marked, time))
                .setContentText(context.getString(R.string.moment_marked_text))
                .addAction(0, context.getString(R.string.action_undo), undo)
                .setAutoCancel(true)
                .setTimeoutAfter(5 * 60_000L)
                .build(),
        )
    }

    /** It could not be written, and is not said to be there. */
    fun momentNotMarked() = notify(
        ID_MOMENT,
        NotificationCompat.Builder(context, CH_MOMENT).setSmallIcon(R.drawable.ic_stat_hejje).setColor(ContextCompat.getColor(context, R.color.accent)).setContentTitle(context.getString(R.string.moment_not_marked)).setAutoCancel(true).build(),
    )

    fun cancelMoment() = manager.cancel(ID_MOMENT)

    /** [fluidity]: the drive has a score worth showing (not as a passenger, not on a bicycle). */
    fun summary(trip: TripEntity, f: Formatter = context.formatter(), fluidity: Boolean = true, about: Boolean = false, fault: String? = null) {
        if (!canPost()) return
        val title = context.getString(R.string.notif_summary_title, f.distance(trip.distanceM), f.duration(trip.driveMs))
        val stops = context.resources.getQuantityString(R.plurals.stop_count, trip.stopCount, trip.stopCount)
        val text = if (fluidity) context.getString(R.string.notif_summary_text, f.speed(trip.avgMovingSpeed), stops, (if (about) "≈ " else "") + trip.smoothness)
        else context.getString(R.string.notif_summary_text_plain, f.speed(trip.avgMovingSpeed), stops)
        val n = NotificationCompat.Builder(context, CH_SUMMARY)
            .setSmallIcon(R.drawable.ic_stat_hejje)
            .setColor(ContextCompat.getColor(context, R.color.accent))
            .setContentTitle(title)
            .setContentText(fault ?: text)
            .apply { if (fault != null) setStyle(NotificationCompat.BigTextStyle().bigText(text + "\n" + fault)) }
            .setContentIntent(open({ putExtra(EXTRA_TRIP_ID, trip.id) }, requestCode = 2))
            .setAutoCancel(true)
            .build()
        notify(ID_SUMMARY, n)
    }

    /**
     * A trip saved without a vehicle (started by hand or by motion, no device answered): which was
     * it? One tap on [choices] (at most two vehicles, the passenger when there is only one); the
     * trip page for anything else. Nothing that depends on the vehicle is shown until then.
     */
    fun vehicleQuestion(trip: TripEntity, choices: List<com.canis.hejje.domain.Vehicle>, f: Formatter = context.formatter()) {
        if (!canPost()) return
        fun answer(vehicleId: Long, passenger: Boolean, code: Int) = PendingIntent.getBroadcast(
            context, ID_VEHICLE + trip.id.toInt() * 4 + code,
            Intent(context, ControlReceiver::class.java).setAction(ControlReceiver.ACTION_SET_VEHICLE)
                .putExtra(ControlReceiver.EXTRA_TRIP, trip.id).putExtra(ControlReceiver.EXTRA_VEHICLE, vehicleId)
                .putExtra(ControlReceiver.EXTRA_PASSENGER, passenger),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val page = open({ putExtra(EXTRA_TRIP_ID, trip.id) }, requestCode = ID_VEHICLE + trip.id.toInt() * 4 + 3)
        val b = NotificationCompat.Builder(context, CH_VEHICLE)
            .setSmallIcon(R.drawable.ic_stat_hejje)
            .setColor(ContextCompat.getColor(context, R.color.accent))
            .setContentTitle(context.getString(R.string.notif_vehicle_title))
            .setContentText(context.getString(R.string.notif_vehicle_text, f.distance(trip.distanceM), f.duration(trip.driveMs), f.time(trip.startTime)))
            .setContentIntent(page)
            .setAutoCancel(true)
        val picks = choices.take(2)
        picks.forEachIndexed { i, v -> b.addAction(0, v.label(context), answer(v.id, false, i)) }
        if (picks.size < 2) b.addAction(0, context.getString(R.string.passenger), answer(com.canis.hejje.domain.Vehicle.UNSET_ID, true, 2))
        b.addAction(0, context.getString(R.string.notif_vehicle_other), page)
        notify(ID_VEHICLE + trip.id.toInt(), b.build())
    }

    fun cancelVehicleQuestion(tripId: Long) = manager.cancel(ID_VEHICLE + tripId.toInt())

    /**
     * Android did not let a drive start by itself (no "Allow all the time", battery limits, a
     * phone maker's restrictions). One tap starts it, from an app screen, where it is allowed.
     */
    fun startRefused() {
        if (!canPost()) return
        val intent = Intent(context, com.canis.hejje.widget.WidgetStartActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(com.canis.hejje.widget.WidgetStartActivity.EXTRA_RETRY, true)
        val tap = PendingIntent.getActivity(context, 8, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        notify(
            ID_START,
            NotificationCompat.Builder(context, CH_START)
                .setSmallIcon(R.drawable.ic_stat_hejje)
                .setColor(ContextCompat.getColor(context, R.color.accent))
                .setContentTitle(context.getString(R.string.notif_start_refused_title))
                .setContentText(context.getString(R.string.notif_start_refused_text))
                .setContentIntent(tap)
                .addAction(0, context.getString(R.string.notif_start_refused_action), tap)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .build(),
        )
    }

    fun cancelStartRefused() = manager.cancel(ID_START)

    /** What is being recorded cannot be written: it would be gone with the app. */
    fun notWritten() = saving(R.string.notif_unwritten_title, R.string.notif_unwritten_text)

    /** The drive that ended could not be saved; it is tried again by itself. */
    fun notSaved() = saving(R.string.notif_unsaved_title, R.string.notif_unsaved_text)

    fun cancelNotSaved() = manager.cancel(ID_SAVE)

    private fun saving(title: Int, text: Int) = notify(
        ID_SAVE,
        NotificationCompat.Builder(context, CH_SAVE)
            .setSmallIcon(R.drawable.ic_stat_hejje)
            .setColor(ContextCompat.getColor(context, R.color.accent))
            .setContentTitle(context.getString(title))
            .setContentText(context.getString(text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(text)))
            .setContentIntent(open(requestCode = 15))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build(),
    )

    /** Location is off as a drive starts: one tap shows Android's "Turn on location?" dialog. */
    /** The drive has not moved for a while and ends in [minutes] unless kept going. */
    fun stillWarning(minutes: Int) {
        val keep = PendingIntent.getBroadcast(
            context, 2, Intent(context, ControlReceiver::class.java).setAction(ControlReceiver.ACTION_KEEP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        notify(
            ID_STILL,
            NotificationCompat.Builder(context, CH_STILL)
                .setSmallIcon(R.drawable.ic_stat_hejje)
                .setColor(ContextCompat.getColor(context, R.color.accent))
                .setContentTitle(context.getString(R.string.notif_still_title))
                .setContentText(context.resources.getQuantityString(R.plurals.notif_still_text, minutes, minutes))
                .setContentIntent(open())
                .addAction(0, context.getString(R.string.action_keep_recording), keep)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setTimeoutAfter(StillWatch.WARN_BEFORE_MS)
                .setAutoCancel(true)
                .build(),
        )
    }

    fun cancelStillWarning() = manager.cancel(ID_STILL)

    /** The GitHub backup stopped and needs the person (a new token, the repository, privacy). */
    fun backupFailed(reason: com.canis.hejje.data.GithubBackup.Reason) {
        val text = when (reason) {
            com.canis.hejje.data.GithubBackup.Reason.BAD_TOKEN -> R.string.notif_backup_token
            com.canis.hejje.data.GithubBackup.Reason.PUBLIC -> R.string.notif_backup_public
            else -> R.string.notif_backup_repo
        }
        val title = when (reason) {
            com.canis.hejje.data.GithubBackup.Reason.BAD_TOKEN -> R.string.github_fail_token
            com.canis.hejje.data.GithubBackup.Reason.PUBLIC -> R.string.github_fail_public
            else -> R.string.github_fail_repo
        }
        notify(
            ID_BACKUP,
            NotificationCompat.Builder(context, CH_BACKUP)
                .setSmallIcon(R.drawable.ic_stat_hejje)
                .setColor(ContextCompat.getColor(context, R.color.accent))
                .setContentTitle(context.getString(R.string.github_push_failed, context.getString(title)))
                .setContentText(context.getString(text))
                .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(text)))
                .setContentIntent(open(requestCode = 9))
                .setAutoCancel(true)
                .build(),
        )
    }

    /** Nothing reached GitHub for a week, for a reason that was thought to pass. */
    fun backupFailing(reason: com.canis.hejje.data.GithubBackup.Reason) {
        val (what, help) = com.canis.hejje.ui.settings.failReason(reason.name)
        val text = context.getString(R.string.notif_backup_week, context.getString(what), context.getString(help))
        notify(
            ID_BACKUP,
            NotificationCompat.Builder(context, CH_BACKUP)
                .setSmallIcon(R.drawable.ic_stat_hejje)
                .setColor(ContextCompat.getColor(context, R.color.accent))
                .setContentTitle(context.getString(R.string.notif_backup_week_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open(requestCode = 9))
                .setAutoCancel(true)
                .build(),
        )
    }

    /** The backup into the chosen folder does not work any more, or lacks [unread] trips: nothing else would say so. */
    fun folderBackupFailed(unread: Int = 0) {
        val text = if (unread > 0) context.resources.getQuantityString(R.plurals.backup_unread, unread, unread) else context.getString(R.string.notif_folder_text)
        notify(
            ID_FOLDER,
            NotificationCompat.Builder(context, CH_BACKUP)
                .setSmallIcon(R.drawable.ic_stat_hejje)
                .setColor(ContextCompat.getColor(context, R.color.accent))
                .setContentTitle(context.getString(if (unread > 0) R.string.notif_folder_unread else R.string.notif_folder_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open(requestCode = 12))
                .setAutoCancel(true)
                .build(),
        )
    }

    /** Another device deleted trips or places; they wait here until the person confirms. */
    fun syncDeletes(count: Int) = sync(ID_SYNC, 10, R.string.notif_sync_title, context.resources.getQuantityString(R.plurals.notif_sync_deletes, count, count))

    /** Many trips were deleted here at once: they stay on GitHub until the person confirms. */
    fun syncDeletesHere(count: Int) = sync(ID_SYNC_OUT, 13, R.string.github_out_title, context.resources.getQuantityString(R.plurals.github_out_text, count, count))

    /** Something was edited on two devices, and the newer one was kept. */
    fun syncMerged(count: Int) = sync(ID_MERGED, 14, R.string.github_merged, context.resources.getQuantityString(R.plurals.notif_sync_kept, count, count))

    private fun sync(id: Int, code: Int, title: Int, text: String) = notify(
        id,
        NotificationCompat.Builder(context, CH_BACKUP)
            .setSmallIcon(R.drawable.ic_stat_hejje)
            .setColor(ContextCompat.getColor(context, R.color.accent))
            .setContentTitle(context.getString(title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open(requestCode = code))
            .setAutoCancel(true)
            .build(),
    )

    /** The drive was saved after standing still; recording carries on if the vehicle moves on. */
    fun watching(): Notification {
        val stop = PendingIntent.getBroadcast(
            context, 1, Intent(context, ControlReceiver::class.java).setAction(ControlReceiver.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, CH_RECORDING)
            .setSmallIcon(R.drawable.ic_stat_hejje)
            .setColor(ContextCompat.getColor(context, R.color.accent))
            .setContentTitle(context.getString(R.string.notif_watch_title))
            .setContentText(context.getString(R.string.notif_watch_text))
            .setContentIntent(open())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, context.getString(R.string.action_done), stop)
            .build()
    }

    fun locationTurnOn() {
        val intent = Intent(context, com.canis.hejje.recording.LocationPromptActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val tap = PendingIntent.getActivity(context, 5, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        notify(
            ID_LOCATION,
            NotificationCompat.Builder(context, CH_LOCATION)
                .setSmallIcon(R.drawable.ic_stat_hejje)
                .setColor(ContextCompat.getColor(context, R.color.accent))
                .setContentTitle(context.getString(R.string.notif_location_on_title))
                .setContentText(context.getString(R.string.notif_location_on_text))
                .setContentIntent(tap)
                .addAction(0, context.getString(R.string.notif_location_on_action), tap)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .build(),
        )
    }

    /** The drive is saved and Location was off before it: offer a shortcut to switch it off again. */
    fun locationTurnOff() {
        val intent = Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val tap = PendingIntent.getActivity(context, 6, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        notify(
            ID_LOCATION,
            NotificationCompat.Builder(context, CH_LOCATION)
                .setSmallIcon(R.drawable.ic_stat_hejje)
                .setColor(ContextCompat.getColor(context, R.color.accent))
                .setContentTitle(context.getString(R.string.notif_location_off_title))
                .setContentText(context.getString(R.string.notif_location_off_text))
                .setContentIntent(tap)
                .addAction(0, context.getString(R.string.notif_location_off_action), tap)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setTimeoutAfter(30 * 60_000L)
                .build(),
        )
    }

    fun cancel(id: Int) = manager.cancel(id)

    fun updateRecording(n: Notification) = notify(ID_RECORDING, n)

    private fun notify(id: Int, n: Notification) {
        try {
            if (canPost()) manager.notify(id, n)
        } catch (_: SecurityException) {
            // Permission was revoked between the check and the call.
        }
    }

    companion object {
        const val CH_RECORDING = "recording"
        const val CH_STILL = "still"
        const val ID_STILL = 8
        const val CH_SUMMARY = "summary"
        private const val CH_UPDATES_OLD = "updates"
        const val CH_LOCATION = "location"
        private val GONE = listOf("food", "food-feedback", "replay")
        const val ID_RECORDING = 1
        const val ID_SUMMARY = 2
        const val ID_LOCATION = 4
        const val ID_BACKUP = 9
        const val ID_SYNC = 10
        const val ID_START = 11
        const val ID_FOLDER = 12
        const val ID_SYNC_OUT = 13
        const val ID_MERGED = 14
        const val ID_SAVE = 15
        const val ID_MOMENT = 16
        private const val ID_VEHICLE = 2_000_000
        const val CH_VEHICLE = "vehicle"
        const val CH_START = "start"
        const val CH_SAVE = "save"
        const val CH_MOMENT = "moment"
        const val CH_BACKUP = "backup"
        const val EXTRA_TRIP_ID = "trip_id"
    }
}
