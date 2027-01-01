package com.canis.hejje.ui.settings

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.BuildConfig
import com.canis.hejje.R
import com.canis.hejje.data.BackupManager
import com.canis.hejje.data.SettingsData
import com.canis.hejje.domain.Formatter
import com.canis.hejje.ui.Routes
import com.canis.hejje.ui.components.Blob
import com.canis.hejje.ui.components.CardShape
import com.canis.hejje.ui.components.HejjeDialog
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.ListRow
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.PageHead
import com.canis.hejje.ui.components.ProgressBar
import com.canis.hejje.ui.components.RowGroup
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.Segments
import com.canis.hejje.ui.components.ShapeMark
import com.canis.hejje.ui.components.TextAction
import com.canis.hejje.ui.components.metres
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.map.MapEngine
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.widget.HejjeWidget
import kotlinx.coroutines.launch

/** The folder backup's choices, in [com.canis.hejje.data.BackupEvery] order. */
/** The folder backup's choices, in the order shown. */
private val backupEveryLabels = listOf(
    com.canis.hejje.data.BackupEvery.DAILY to R.string.backup_daily,
    com.canis.hejje.data.BackupEvery.WEEKLY to R.string.backup_weekly,
    com.canis.hejje.data.BackupEvery.MONTHLY to R.string.backup_monthly,
    com.canis.hejje.data.BackupEvery.MANUAL to R.string.backup_manual_folder,
)

private fun backupEveryLabel(v: Int) = backupEveryLabels.firstOrNull { it.first == v }?.second ?: R.string.backup_weekly

private enum class Picker { MERGE_GAP, MIN_TRIP, GPS, UNITS, CACHE, SUMMARY, KEEP, BACKUP_EVERY }

@Composable
fun SettingsScreen(onBack: () -> Unit, open: Int = -1, onOpen: (String) -> Unit) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val s by container.settings.data.collectAsStateWithLifecycle()
    val zones by container.db.zones().observe().collectAsStateWithLifecycle(emptyList())
    val f = rememberFormatter(s.miles)
    val scope = rememberCoroutineScope()
    val undo = LocalUndo.current
    val haptics = rememberHaptics()
    var picker by remember { mutableStateOf<Picker?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    fun set(change: (SettingsData) -> SettingsData) {
        scope.launch { container.settings.update(change) }
    }
    // Fuel colours set by hand: green and red as whole numbers in the reader's units ("25 km/L", "59 mpg").

    // Reading, writing and deleting go on when you leave this page: half a restore helps nobody.
    fun work(block: suspend () -> Unit) { container.scope.launch(kotlinx.coroutines.Dispatchers.Main) { block() } }

    val msgExported = stringResource(R.string.settings_exported)
    val msgFailed = stringResource(R.string.settings_file_failed)
    val msgCacheCleared = stringResource(R.string.settings_cache_cleared)
    val msgDeleted = stringResource(R.string.settings_all_deleted)
    val msgBusy = stringResource(R.string.settings_delete_busy)
    val importResult = stringResource(R.string.settings_import_result)

    val res = androidx.compose.ui.platform.LocalResources.current
    /** What a backup lacks, and why old copies are still there; null when there is nothing to say. */
    fun lacks(unread: Int, stayed: Int = 0): String? = when {
        unread > 0 -> res.getQuantityString(R.plurals.backup_unread, unread, unread)
        stayed > 0 -> res.getString(R.string.backup_stayed)
        else -> null
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) work { undo.show(runCatching { container.backup.export(uri) }.getOrNull()?.also { container.settings.update { s -> s.copy(copyAsked = true) } }?.let { listOfNotNull(msgExported, lacks(it.unread)).joinToString(". ") } ?: msgFailed) }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work {
            val r = runCatching { container.backup.import(uri) }.getOrNull()
            if (r != null) {
                com.canis.hejje.work.PlaceWorker.enqueue(context)
                com.canis.hejje.work.RoadWorker.enqueue(context)
                com.canis.hejje.work.ExtrasWorker.enqueue(context)
                com.canis.hejje.work.Work.scheduleBackup(context, container.settings.current.backupEvery)
                HejjeWidget.refresh(context)
            }
            undo.show(if (r == null) msgFailed else String.format(importResult, r.added, r.duplicates, r.failed))
        }
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            work {
                container.settings.update { it.copy(backupUri = uri.toString()) }
                container.backup.autoBackup()
                container.settings.current.let { lacks(it.backupUnread, it.backupStayed) }?.let { undo.show(it) }
            }
        }
    }

    // Six groups on the first page, each opening its own page: fewer choices at a time (Hick's law).
    var group by rememberSaveable { mutableIntStateOf(open) }
    // Opened at one of its pages, back leaves it again.
    fun leave() { if (group < 0 || group == open) onBack() else group = -1 }
    BackHandler(group >= 0) { leave() }
    val groups = listOf(
        R.string.settings_recording to R.string.settings_recording_summary,
        R.string.obd_section to R.string.settings_obd_summary,
        R.string.settings_display to R.string.settings_display_summary,
        R.string.settings_privacy to R.string.settings_privacy_summary,
        R.string.settings_notifications to R.string.settings_notifications_summary,
        R.string.settings_backup to R.string.settings_backup_summary,
        R.string.settings_maps to R.string.settings_maps_summary,
    )
    val icons = listOf(HejjeIcons.Record, HejjeIcons.Chip, HejjeIcons.Sun, HejjeIcons.Lock, HejjeIcons.Bell, HejjeIcons.Cloud, HejjeIcons.Map)

    Column(Modifier.fillMaxSize()) {
        HejjeTopBar("", onBack = { leave() })
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "head-$group") {
                if (group < 0) {
                    Text(
                        stringResource(R.string.tab_settings), Modifier.padding(horizontal = ScreenPadding).padding(bottom = 16.dp).semantics { heading() },
                        style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onBackground,
                    )
                    ThemePick(s.theme) { v -> haptics.tick(); set { it.copy(theme = v) } }
                } else PageHead(
                    stringResource(groups[group].first), icons[group],
                    when (group) { BACKUP_GROUP -> stringResource(R.string.backup_real_copy); else -> null },
                )
            }
            if (group < 0) item {
                var editingDriverTag by remember { mutableStateOf(false) }
                val currentTag = s.driverTag.trim()
                if (editingDriverTag) {
                    var draft by remember(s.driverTag) { mutableStateOf(s.driverTag) }
                    AlertDialog(
                        onDismissRequest = { editingDriverTag = false },
                        title = { Text(stringResource(R.string.settings_driver_tag)) },
                        text = {
                            OutlinedTextField(
                                value = draft,
                                onValueChange = { draft = it },
                                label = { Text(stringResource(R.string.settings_driver_tag_hint)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val cleaned = draft.trim()
                                scope.launch { container.settings.update { it.copy(driverTag = cleaned) } }
                                editingDriverTag = false
                            }) { Text(stringResource(R.string.action_save)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { editingDriverTag = false }) { Text(stringResource(R.string.action_cancel)) }
                        },
                    )
                }
                @Composable
                fun open(i: Int) = SettingRow(stringResource(groups[i].first), stringResource(groups[i].second), chevron = true, icon = icons[i]) { group = i }
                Header(R.string.settings_drives)
                RowGroup {
                    SettingRow(stringResource(R.string.garage), stringResource(R.string.garage_summary), chevron = true, icon = HejjeIcons.Car) { onOpen(Routes.GARAGE) }
                    SettingRow(
                        stringResource(R.string.settings_driver_tag),
                        if (currentTag.isEmpty()) stringResource(R.string.settings_driver_tag_off)
                        else stringResource(R.string.settings_driver_tag_on, currentTag),
                        chevron = true,
                    ) { editingDriverTag = true }
                    open(0); open(1)
                }
                Header(R.string.settings_phone)
                RowGroup { open(2); open(6); open(4) }
                Header(R.string.settings_your_data)
                RowGroup {
                open(3); open(5)
                SettingRow(stringResource(R.string.settings_about), stringResource(R.string.settings_version, BuildConfig.VERSION_NAME), chevron = true, icon = HejjeIcons.Info) { onOpen(Routes.ABOUT) }
                }
            }
            if (group == 0) item { RowGroup {
                SwitchRow(stringResource(R.string.settings_auto_record), stringResource(R.string.settings_auto_record_summary), s.autoRecord) { v -> set { it.copy(autoRecord = v) } }
                SwitchRow(stringResource(R.string.settings_location_prompts), stringResource(R.string.settings_location_prompts_summary), s.locationPrompts) { v -> set { it.copy(locationPrompts = v) } }
                SettingRow(stringResource(R.string.settings_merge_gap), mergeGapLabel(s.mergeGapMin)) { picker = Picker.MERGE_GAP }
                SettingRow(
                    stringResource(R.string.settings_min_trip),
                    if (s.minTripM == 0) stringResource(R.string.settings_min_trip_none) else metres(s.minTripM.toDouble(), f),
                ) { picker = Picker.MIN_TRIP }
                SettingRow(stringResource(R.string.settings_gps), stringResource(if (s.gpsMode == 0) R.string.settings_gps_best else R.string.settings_gps_saver)) { picker = Picker.GPS }
                SettingRow(stringResource(R.string.settings_health), stringResource(R.string.settings_health_summary), chevron = true, icon = HejjeIcons.Heart) { onOpen(Routes.HEALTH) }
            } }
            if (group == 1) item { ObdSettings(s, onOpen) }
            if (group == 2) item {
                ThemePick(s.theme) { v -> haptics.tick(); set { it.copy(theme = v) } }
                RowGroup(Modifier.padding(top = 16.dp)) {
                SettingRow(stringResource(R.string.settings_units), stringResource(if (s.miles) R.string.settings_units_mi else R.string.settings_units_km)) { picker = Picker.UNITS }
                SwitchRow(stringResource(R.string.settings_route_speed), stringResource(R.string.settings_route_speed_summary), s.routeBySpeed) { v -> set { it.copy(routeBySpeed = v) } }
                SwitchRow(stringResource(R.string.settings_engine), stringResource(R.string.settings_engine_summary), s.showEngine) { v -> set { it.copy(showEngine = v) } }
                }
            }
            if (group == 6) item { RowGroup {
                SwitchRow(stringResource(R.string.settings_map_weather), stringResource(R.string.settings_map_weather_summary), s.mapWeather) { v -> set { it.copy(mapWeather = v) }; com.canis.hejje.work.ExtrasWorker.enqueue(context) }
                SwitchRow(stringResource(R.string.settings_map_land), stringResource(R.string.settings_map_land_summary), s.mapLand) { v -> set { it.copy(mapLand = v) }; com.canis.hejje.work.ExtrasWorker.enqueue(context) }
                SwitchRow(stringResource(R.string.settings_map_wildlife), stringResource(R.string.settings_map_wildlife_summary), s.mapWildlife) { v -> set { it.copy(mapWildlife = v) }; com.canis.hejje.work.ExtrasWorker.enqueue(context) }
                SwitchRow(stringResource(R.string.settings_follow_roads), stringResource(R.string.settings_follow_roads_summary), s.followRoads) { v ->
                    set { it.copy(followRoads = v) }
                    com.canis.hejje.work.RoadWorker.enqueue(context, delaySec = 2)
                }
                SettingRow(stringResource(R.string.live_map_title), stringResource(R.string.live_map_row_summary), chevron = true, icon = HejjeIcons.Navigate) { onOpen(Routes.LIVE_MAP) }
                SettingRow(stringResource(R.string.settings_cache), stringResource(R.string.settings_cache_value, s.tileCacheMb)) { picker = Picker.CACHE }
                SettingRow(stringResource(R.string.settings_cache_clear)) { MapEngine.clearCache(context); container.scope.launch(kotlinx.coroutines.Dispatchers.IO) { container.landTiles.clear() }; undo.show(msgCacheCleared) }
            } }
            if (group == 3) item { RowGroup {
                SettingRow(
                    stringResource(R.string.settings_zones),
                    if (zones.isEmpty()) stringResource(R.string.settings_zones_none) else pluralStringResource(R.plurals.zone_count, zones.size, zones.size),
                    chevron = true, icon = HejjeIcons.Pin) { onOpen(Routes.ZONES) }
                SwitchRow(stringResource(R.string.settings_zones_in_app), stringResource(R.string.settings_zones_in_app_summary), s.zonesInApp) { v -> set { it.copy(zonesInApp = v) } }
                SwitchRow(stringResource(R.string.settings_place_lookup), stringResource(R.string.settings_place_lookup_summary), s.placeLookup) { v ->
                    set { it.copy(placeLookup = v) }
                    if (v) com.canis.hejje.work.PlaceWorker.enqueue(context)
                }
            } }
            if (group == 4) item {
                RowGroup { SettingRow(stringResource(R.string.settings_summary), stringResource(summaryLabels[s.summaryTiming.coerceIn(0, 3)]), icon = HejjeIcons.Bell) { picker = Picker.SUMMARY } }
                HomeScreenRows()
            }
            if (group == BACKUP_GROUP) item {
                BackupState(s, f)
                Header(R.string.backup_where)
                RowGroup {
                SettingRow(stringResource(R.string.settings_export), stringResource(R.string.settings_export_summary), icon = HejjeIcons.Upload) { export.launch(BackupManager.backupName()) }
                SettingRow(stringResource(R.string.settings_import), stringResource(R.string.settings_import_summary), icon = HejjeIcons.Download) { import.launch(arrayOf("*/*")) }
                val folderName = s.backupUri?.let { runCatching { DocumentFile.fromTreeUri(context, it.toUri())?.name }.getOrNull() }
                SettingRow(
                    stringResource(R.string.settings_auto_backup),
                    when {
                        s.backupUri == null -> stringResource(R.string.settings_auto_backup_off)
                        s.backupFailed -> stringResource(R.string.settings_auto_backup_failed, folderName ?: "")
                        s.lastBackup == 0L -> stringResource(R.string.settings_auto_backup_on, folderName ?: "")
                        else -> stringResource(R.string.settings_auto_backup_last, folderName ?: "", f.relative(s.lastBackup, System.currentTimeMillis())) + (lacks(s.backupUnread, s.backupStayed)?.let { ". $it" } ?: "")
                    }, icon = HejjeIcons.Layers) { folder.launch(null) }
                val gh by container.github.config.collectAsStateWithLifecycle()
                val ghStatus by container.github.status.collectAsStateWithLifecycle()
                SettingRow(
                    stringResource(R.string.settings_github),
                    when {
                        !gh.on -> stringResource(R.string.settings_github_off)
                        ghStatus.at == 0L -> stringResource(R.string.settings_github_ready, gh.repo)
                        !ghStatus.ok -> stringResource(R.string.settings_github_failed, gh.repo)
                        else -> stringResource(R.string.settings_github_on, gh.repo, f.relative(ghStatus.at, System.currentTimeMillis()))
                    },
                    chevron = true, icon = HejjeIcons.Cloud) { onOpen(Routes.GITHUB) }
                if (s.backupUri != null) {
                    SettingRow(stringResource(R.string.backup_how_often), stringResource(backupEveryLabel(s.backupEvery))) { picker = Picker.BACKUP_EVERY }
                    val done = stringResource(R.string.settings_backup_done)
                    val failed = stringResource(R.string.settings_backup_failed)
                    SettingRow(stringResource(R.string.settings_backup_now), icon = HejjeIcons.Check) {
                        work {
                            val ok = container.backup.autoBackup() == com.canis.hejje.data.FolderBackup.DONE
                            undo.show(if (ok) listOfNotNull(done, container.settings.current.let { lacks(it.backupUnread, it.backupStayed) }).joinToString(" ") else failed)
                        }
                    }
                    SettingRow(stringResource(R.string.settings_backup_keep), pluralStringResource(R.plurals.backup_count, s.backupKeep, s.backupKeep)) { picker = Picker.KEEP }
                    SettingRow(stringResource(R.string.settings_auto_backup_stop)) { set { it.copy(backupUri = null) } }
                }
                }
                TripDetailsProgress()
                Header(R.string.backup_check)
                RowGroup { SettingRow(stringResource(R.string.db_title), stringResource(R.string.db_summary), chevron = true, icon = HejjeIcons.Heart) { onOpen(Routes.DB_HEALTH) } }
                Header(R.string.settings_data)
                RowGroup {
                SettingRow(stringResource(R.string.settings_delete_all), stringResource(R.string.settings_delete_all_summary), icon = HejjeIcons.Trash) { confirmDelete = true }
                }
            }
        }
    }

    when (picker) {
        Picker.MERGE_GAP -> ChoiceDialog(
            stringResource(R.string.settings_merge_gap), listOf(0, 15, 30, 60, 90, 120, 180, 240).map { it to mergeGapLabel(it) }, s.mergeGapMin,
            { v -> set { it.copy(mergeGapMin = v) } }, { picker = null },
        )
        Picker.MIN_TRIP -> ChoiceDialog(
            stringResource(R.string.settings_min_trip),
            listOf(0, 100, 250, 500, 1000, 2000).map { it to if (it == 0) stringResource(R.string.settings_min_trip_none) else metres(it.toDouble(), f) },
            s.minTripM, { v -> set { it.copy(minTripM = v) } }, { picker = null },
        )
        Picker.GPS -> ChoiceDialog(
            stringResource(R.string.settings_gps),
            listOf(0 to stringResource(R.string.settings_gps_best_long), 1 to stringResource(R.string.settings_gps_saver_long)),
            s.gpsMode, { v -> set { it.copy(gpsMode = v) } }, { picker = null },
        )
        Picker.UNITS -> ChoiceDialog(
            stringResource(R.string.settings_units),
            listOf(false to stringResource(R.string.settings_units_km), true to stringResource(R.string.settings_units_mi)),
            s.miles, { v -> set { it.copy(miles = v) }; HejjeWidget.refresh(context) }, { picker = null },
        )
        Picker.CACHE -> ChoiceDialog(
            stringResource(R.string.settings_cache), listOf(50, 100, 200, 500, 1000).map { it to stringResource(R.string.settings_cache_value, it) },
            s.tileCacheMb, { v -> set { it.copy(tileCacheMb = v) }; MapEngine.setCacheSize(context, v) }, { picker = null },
        )
        Picker.SUMMARY -> ChoiceDialog(
            stringResource(R.string.settings_summary), summaryLabels.mapIndexed { i, l -> i to stringResource(l) },
            s.summaryTiming, { v -> set { it.copy(summaryTiming = v) } }, { picker = null },
        )
        Picker.BACKUP_EVERY -> ChoiceDialog(
            stringResource(R.string.backup_how_often), backupEveryLabels.map { (v, l) -> v to stringResource(l) }, s.backupEvery,
            { v ->
                set { it.copy(backupEvery = v) }
                com.canis.hejje.work.Work.scheduleBackup(context, v)
            },
            { picker = null },
        )
        Picker.KEEP -> ChoiceDialog(
            stringResource(R.string.settings_backup_keep), listOf(2, 4, 8, 12).map { it to pluralStringResource(R.plurals.backup_count, it, it) },
            s.backupKeep, { v -> set { it.copy(backupKeep = v) } }, { picker = null },
        )
        null -> Unit
    }

    if (confirmDelete) {
        // The one place with a confirmation: wiping everything cannot be undone.
        HejjeDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.settings_delete_all)) },
            text = {
                val github by container.github.config.collectAsStateWithLifecycle()
                Text(stringResource(R.string.settings_delete_all_confirm) + if (github.on) "\n\n" + stringResource(R.string.settings_delete_all_github) else "")
            },
            confirmButton = {
                TextAction(onClick = {
                    confirmDelete = false
                    haptics.confirm()
                    work {
                        val done = container.deleteAllData()
                        if (done) MapEngine.clearCache(context)
                        undo.show(if (done) msgDeleted else msgBusy)
                    }
                }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextAction(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant) } },
        )
    }
}

/** As the phone, light or dark: at hand where Settings opens. */
@Composable
private fun ThemePick(theme: Int, onPick: (Int) -> Unit) = Segments(
    themeLabels.map { stringResource(it) }, theme.coerceIn(0, 2), Modifier.fillMaxWidth().padding(horizontal = ScreenPadding),
    icons = listOf(HejjeIcons.Phone, HejjeIcons.Sun, HejjeIcons.Moon), onPick = onPick,
)

/** How things stand with the copies, before anything can be changed: when the last ones were made, and what is in none of them. */
@Composable
private fun BackupState(s: SettingsData, f: Formatter) {
    val container = LocalContainer.current
    val gh by container.github.config.collectAsStateWithLifecycle()
    val status by container.github.status.collectAsStateWithLifecycle()
    val trips by container.trips.trips.collectAsStateWithLifecycle(emptyList())
    val now = System.currentTimeMillis()
    val folder = s.lastBackup.takeIf { s.backupUri != null && it > 0 }
    val github = status.at.takeIf { gh.on && it > 0 && status.ok }
    val last = listOfNotNull(folder, github).maxOrNull()
    val failed = s.backupUri != null && s.backupFailed || gh.on && !status.ok
    val since = if (last == null) 0 else trips.count { it.trip.endTime > last }
    val c = MaterialTheme.colorScheme
    val good = last != null && !failed && since == 0
    val ink = if (good) c.onPrimaryContainer else c.onSurface
    Row(
        Modifier.padding(horizontal = ScreenPadding).fillMaxWidth().clip(CardShape).background(if (good) c.primaryContainer else c.surfaceContainerHigh).padding(16.dp)
            .semantics(mergeDescendants = true) {},
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        ShapeMark(if (good) HejjeIcons.Check else if (last == null && !failed) HejjeIcons.Cloud else HejjeIcons.Warning, blob = Blob.SUN, size = 56.dp, back = if (good) c.primary else c.surfaceContainerHighest, ink = if (good) c.onPrimary else c.onSurface)
        Column(Modifier.weight(1f)) {
            Text(
                when { failed -> stringResource(R.string.backup_state_failed); last == null -> stringResource(R.string.backup_state_none); else -> stringResource(R.string.backup_state_last, f.relative(last, now)) },
                style = MaterialTheme.typography.titleMedium, color = ink,
            )
            val lines = listOfNotNull(
                if (last == null && !failed) stringResource(R.string.backup_state_none_note) else null,
                folder?.let { stringResource(R.string.backup_state_folder, f.relative(it, now)) }, github?.let { stringResource(R.string.backup_state_github, f.relative(it, now)) },
                if (since > 0) pluralStringResource(R.plurals.backup_state_since, since, since) else null,
            )
            for (l in lines) Text(l, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, color = ink)
        }
    }
}

@Composable
private fun Header(text: Int) {
    SectionTitle(stringResource(text), Modifier.padding(horizontal = ScreenPadding))
}

@Composable
private fun mergeGapLabel(minutes: Int): String = when {
    minutes == 0 -> stringResource(R.string.settings_merge_gap_off)
    minutes < 60 -> pluralStringResource(R.plurals.minute_count, minutes, minutes)
    minutes % 60 == 0 -> pluralStringResource(R.plurals.hour_count, minutes / 60, minutes / 60)
    else -> stringResource(R.string.settings_hours_minutes, minutes / 60, minutes % 60)
}

/** Where Backup is among the groups. */
internal const val BACKUP_GROUP = 5

internal val sensitivityLabels = listOf(R.string.settings_sensitivity_low, R.string.settings_sensitivity_normal, R.string.settings_sensitivity_high)
private val themeLabels = listOf(R.string.settings_theme_system, R.string.settings_theme_light, R.string.settings_theme_dark)
private val summaryLabels = listOf(R.string.settings_summary_now, R.string.settings_summary_5, R.string.settings_summary_final, R.string.settings_summary_off)

/** How many trips have what belongs to them, see [com.canis.hejje.domain.Extras]. */
@Composable
private fun TripDetailsProgress() {
    val container = LocalContainer.current
    val s by container.settings.data.collectAsStateWithLifecycle()
    val kinds = remember(s.followRoads, s.mapLand, s.mapWildlife, s.mapWeather) { com.canis.hejje.data.ExtrasMaker(container).kinds() }
    val p by remember(kinds) { container.extras.progress(kinds) }.collectAsStateWithLifecycle(null)
    TripDetailsRow(p ?: return)
}

@Composable
internal fun TripDetailsRow(p: com.canis.hejje.data.db.ExtraProgress) {
    if (p.trips == 0) return
    Header(R.string.extras_title)
    val done = p.trips - p.waiting
    val unread = if (p.unreadable > 0) " " + pluralStringResource(R.plurals.extras_unreadable, p.unreadable, p.unreadable) else ""
    RowGroup { ListRow(
        if (p.waiting == 0) stringResource(R.string.extras_all, p.trips) else stringResource(R.string.extras_done, done, p.trips), stringResource(R.string.extras_note) + unread,
        { ShapeMark(if (p.waiting == 0) HejjeIcons.Check else HejjeIcons.Download) },
        below = if (p.waiting > 0) ({
            ProgressBar(Modifier.padding(vertical = 8.dp)) { done / p.trips.toFloat() }
        }) else null,
    ) }
}

/** What Hejje can put on the home screen and in quick settings; only what this phone lets an app offer. */
@Composable
private fun HomeScreenRows() {
    val context = LocalContext.current
    var choosing by remember { mutableStateOf(false) }
    val widgets = remember { com.canis.hejje.widget.Widgets.canAdd(context) }
    val tile = android.os.Build.VERSION.SDK_INT >= 33
    if (!widgets && !tile) return
    Header(R.string.settings_home)
    RowGroup {
        if (widgets) SettingRow(stringResource(R.string.widget_add), stringResource(R.string.widget_add_summary), chevron = true, icon = HejjeIcons.Layers) { choosing = true }
        if (tile) SettingRow(stringResource(R.string.tile_add), stringResource(R.string.tile_add_summary), icon = HejjeIcons.Record) { com.canis.hejje.widget.Widgets.addTile(context) }
    }
    if (choosing) HejjeDialog(
        onDismissRequest = { choosing = false }, title = { Text(stringResource(R.string.widget_add)) },
        text = {
            RowGroup(inset = 0.dp) {
                for (w in com.canis.hejje.widget.Widgets.ALL) ListRow(stringResource(w.label), inset = 0.dp, onClick = { choosing = false; com.canis.hejje.widget.Widgets.add(context, w) })
            }
        },
        confirmButton = {}, dismissButton = { TextAction(onClick = { choosing = false }) { Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant) } },
    )
}
