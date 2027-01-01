package com.canis.hejje.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.data.SettingsData
import com.canis.hejje.domain.BtDevice
import com.canis.hejje.domain.Garage
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.domain.VehicleKind
import com.canis.hejje.recording.CarBluetooth
import com.canis.hejje.recording.HealthId
import com.canis.hejje.ui.Routes
import com.canis.hejje.ui.components.Chevron
import com.canis.hejje.ui.components.EmptyState
import com.canis.hejje.ui.components.Field
import com.canis.hejje.ui.components.HejjeDialog
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.ListRow
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.PageHead
import com.canis.hejje.ui.components.Pick
import com.canis.hejje.ui.components.RowGroup
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.ShapeMark
import com.canis.hejje.ui.components.TextAction
import com.canis.hejje.ui.components.TonalButton
import com.canis.hejje.ui.components.VehicleBadge
import com.canis.hejje.ui.components.icon
import com.canis.hejje.ui.components.label
import com.canis.hejje.ui.components.labelRes
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.theme.LocalPalette
import kotlinx.coroutines.launch

/** How many trips each vehicle has and how far they went (passenger trips not counted). */
private data class VehicleTotals(val trips: Int, val metres: Double)

@Composable
private fun rememberTotals(): Map<Long, VehicleTotals> {
    val container = LocalContainer.current
    val trips by container.trips.trips.collectAsStateWithLifecycle(emptyList())
    val s by container.settings.data.collectAsStateWithLifecycle()
    return remember(trips, s.vehicles) {
        trips.filter { !it.trip.passenger }.groupBy { s.vehicle(it.trip.vehicleId).id }
            .mapValues { (_, l) -> VehicleTotals(l.size, l.sumOf { it.trip.distanceM }) }
    }
}

/** Settings › Garage: every vehicle, and adding one. */
@Composable
fun GarageScreen(onBack: () -> Unit, onVehicle: (Long) -> Unit) {
    val container = LocalContainer.current
    val s by container.settings.data.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val totals = rememberTotals()
    val f = rememberFormatter(s.miles)
    var adding by rememberSaveable { mutableStateOf(false) }
    val active = s.vehicles.filter { !it.archived }
    val archived = s.vehicles.filter { it.archived }

    Column(Modifier.fillMaxSize()) {
        HejjeTopBar("", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "head") { PageHead(stringResource(R.string.garage), HejjeIcons.Car) }
            item(key = "vehicles") { RowGroup { for (v in active) GarageRow(v, s, totals[v.id], f::distance) { onVehicle(v.id) } } }
            item(key = "add") {
                TonalButton({ haptics.tick(); adding = true }, Modifier.padding(horizontal = ScreenPadding).padding(top = 16.dp).fillMaxWidth()) {
                    Icon(HejjeIcons.Plus, null, Modifier.padding(end = 8.dp).size(20.dp))
                    Text(stringResource(R.string.garage_add))
                }
            }
            if (archived.isNotEmpty()) {
                item(key = "archived") { SectionTitle(stringResource(R.string.garage_archived), Modifier.padding(horizontal = ScreenPadding)) }
                item(key = "old") { RowGroup { for (v in archived) GarageRow(v, s, totals[v.id], f::distance) { onVehicle(v.id) } } }
            }
        }
    }
    if (adding) {
        NewVehicleDialog(
            onDismiss = { adding = false },
            onAdd = { kind, name ->
                adding = false
                val v = Vehicle(Garage.nextId(s.vehicles), name.trim(), kind)
                scope.launch {
                    container.settings.update { it.withVehicle(v) }
                    onVehicle(v.id)
                }
            },
        )
    }
}

@Composable
private fun GarageRow(v: Vehicle, s: SettingsData, totals: VehicleTotals?, distance: (Double) -> String, onClick: () -> Unit) {
    val kind = stringResource(v.kind.labelRes)
    val devices = v.devices.joinToString(", ") { it.name }
    val trips = if (totals == null) stringResource(R.string.vehicle_no_trips)
    else pluralStringResource(R.plurals.vehicle_trips, totals.trips, totals.trips, distance(totals.metres))
    ListRow(v.label(), listOfNotNull(kind, devices.ifBlank { null }).joinToString(" · ") + "\n" + trips, { VehicleBadge(v.kind, size = 56.dp) }, end = { Chevron() }, onClick = onClick)
}

/** The four kinds as chips with their icons. */
@Composable
internal fun KindChips(selected: VehicleKind, onSelect: (VehicleKind) -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    androidx.compose.foundation.layout.FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        VehicleKind.entries.forEach { k ->
            Pick(
                selected = k == selected,
                onClick = { onSelect(k) },
                label = { Text(stringResource(k.labelRes)) },
                leadingIcon = { Icon(k.icon, null, Modifier.size(18.dp), tint = palette.accent) }
            )
        }
    }
}

@Composable
private fun NewVehicleDialog(onDismiss: () -> Unit, onAdd: (VehicleKind, String) -> Unit) {
    var kind by rememberSaveable { mutableStateOf(VehicleKind.MOTORBIKE) }
    var name by rememberSaveable { mutableStateOf("") }
    HejjeDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.garage_new_title)) },
        text = {
            Column {
                KindChips(kind, { kind = it })
                Field(
                    name, { name = it.take(40) }, Modifier.fillMaxWidth().padding(top = 12.dp),
                    label = { Text(stringResource(R.string.vehicle_name)) }, singleLine = true,
                )
            }
        },
        confirmButton = { TextAction(onClick = { onAdd(kind, name) }) { Text(stringResource(R.string.action_add)) } },
        dismissButton = { TextAction(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant) } },
    )
}

/** One vehicle: its type, name, Bluetooth devices, and how its drives start and end. */
@Composable
fun VehicleScreen(id: Long, onBack: () -> Unit, onOpen: (String) -> Unit = {}) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val s by container.settings.data.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val totals = rememberTotals()
    val v = s.vehicles.firstOrNull { it.id == id }
    if (v == null) {
        Column(Modifier.fillMaxSize()) { HejjeTopBar(stringResource(R.string.garage), onBack) }
        return
    }
    val resume = rememberResumeTick()
    var refresh by remember { mutableIntStateOf(0) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var stillPicker by rememberSaveable { mutableStateOf(false) }
    var mergePicker by rememberSaveable { mutableStateOf(false) }
    var sensitivityPicker by rememberSaveable { mutableStateOf(false) }
    val fix = rememberFixer(onCar = {}) { refresh++ }
    val link = rememberCarLinker { refresh++ }
    val undo = LocalUndo.current
    val deleted = stringResource(R.string.vehicle_deleted)
    val removed = stringResource(R.string.vehicle_bt_removed)
    // It goes on when you leave this page: trips may have to be worked out again.
    fun save(change: (Vehicle) -> Vehicle) = container.scope.launch { container.changeVehicle(id, change) }
    val canDelete = totals[id] == null && s.vehicles.count { !it.archived } > 1 && v.id != Vehicle.FIRST_ID

    Column(Modifier.fillMaxSize()) {
        HejjeTopBar("", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "head") { PageHead(v.label(), v.kind.icon, stringResource(v.kind.labelRes)) }
            item(key = "type") {
                Column(Modifier.padding(horizontal = ScreenPadding)) {
                    SectionTitle(stringResource(R.string.vehicle_type), first = true)
                    KindChips(v.kind, { k -> haptics.tick(); save { it.copy(kind = k) } }, Modifier.padding(bottom = 16.dp))
                }
                RowGroup { SettingRow(stringResource(R.string.vehicle_name), v.label()) { renaming = true } }
            }
            item(key = "bt") {
                SectionTitle(stringResource(R.string.vehicle_bluetooth), Modifier.padding(horizontal = ScreenPadding))
                Text(
                    stringResource(if (v.devices.isEmpty()) R.string.vehicle_bt_none else R.string.vehicle_bt_intro),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = ScreenPadding).padding(bottom = 12.dp),
                )
            }
            item(key = "devices") { RowGroup {
            for (d in v.devices) {
                val linked = remember(resume, refresh, d.address) { CarBluetooth.isLinked(context, d.address) }
                val others = s.vehicles.filter { it.id != id && !it.archived && it.hasDevice(d.address) }.map { it.label(context) }
                val canLink = CarBluetooth.supportsLink(context)
                val notes = listOfNotNull(
                    if (canLink) stringResource(if (linked) R.string.vehicle_bt_linked else R.string.vehicle_bt_link) else null,
                    if (others.isNotEmpty()) stringResource(R.string.vehicle_bt_shared, others.joinToString(", ")) else null,
                )
                ListRow(d.name, notes.joinToString(" · "), { ShapeMark(HejjeIcons.Bluetooth) }, onClick = if (canLink && !linked) ({ link(d.address) }) else null, end = {
                    IconButton(onClick = {
                        haptics.tick()
                        save { it.copy(devices = it.devices.filterNot { x -> x.address.equals(d.address, true) }) }
                        val app = context.applicationContext
                        undo.offer(
                            removed.format(d.name),
                            // Unlinked only once it stays removed, and only when no other vehicle still listens for it.
                            passed = { if (container.settings.current.vehicles.none { !it.archived && it.hasDevice(d.address) }) CarBluetooth.unlink(app, d.address) },
                        ) { container.settings.update { it.withVehicle(it.vehicle(id).let { x -> if (x.hasDevice(d.address)) x else x.copy(devices = x.devices + d) }) } }
                    }) { Icon(HejjeIcons.Close, stringResource(R.string.vehicle_bt_remove, d.name), Modifier.size(20.dp)) }
                })
            }
            SettingRow(stringResource(R.string.vehicle_bt_add), icon = HejjeIcons.Plus) {
                if (CarBluetooth.hasPermission(context)) picking = true else fix(HealthId.BLUETOOTH_PERMISSION)
            }
            } }
            item(key = "rules") {
                SectionTitle(stringResource(R.string.vehicle_start_end), Modifier.padding(horizontal = ScreenPadding))
                RowGroup {
                if (v.devices.isNotEmpty()) {
                    SwitchRow(
                        stringResource(R.string.vehicle_start_bt),
                        if (!s.autoRecord) stringResource(R.string.vehicle_start_bt_off) else null,
                        v.autoStart,
                    ) { on -> save { it.copy(autoStart = on) } }
                    SwitchRow(stringResource(R.string.vehicle_end_bt), null, v.endOnDisconnect) { on -> save { it.copy(endOnDisconnect = on) } }
                }
                SettingRow(stringResource(R.string.vehicle_end_still), stillLabel(v.stillMin)) { stillPicker = true }
                }
                Text(
                    stringResource(R.string.vehicle_end_still_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = ScreenPadding).padding(top = 8.dp),
                )
                val mergeText = when (val m = v.mergeGapMin) {
                    null -> stringResource(R.string.vehicle_merge_gap_default, s.mergeGapMin)
                    0 -> stringResource(R.string.vehicle_merge_gap_off)
                    else -> stringResource(R.string.vehicle_merge_gap_min, m)
                }
                SettingRow(stringResource(R.string.vehicle_merge_gap), mergeText) { mergePicker = true }
                Text(
                    stringResource(R.string.vehicle_merge_gap_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = ScreenPadding),
                )
            }
            item(key = "style") {
                SectionTitle(stringResource(R.string.detail_style), Modifier.padding(horizontal = ScreenPadding))
                RowGroup { SettingRow(stringResource(R.string.settings_sensitivity), stringResource(sensitivityLabels[v.sensitivity.coerceIn(0, 2)])) { sensitivityPicker = true } }
            }
            if (v.kind.motorised && s.obdEnabled) item(key = "engine") {
                val f = com.canis.hejje.ui.rememberFormatter(s.miles)
                CarEngineSection(v, s, s.miles, f.distanceUnit, onAddAdapter = { onOpen(Routes.obdAdd(v.id)) })
            }
            item(key = "archive") {
                Spacer(Modifier.size(28.dp))
                RowGroup {
                if (v.archived) {
                    SettingRow(stringResource(R.string.vehicle_unarchive)) { save { it.copy(archived = false) } }
                } else if (s.vehicles.count { !it.archived } > 1) {
                    SettingRow(stringResource(R.string.vehicle_archive), stringResource(R.string.vehicle_archive_summary)) {
                        save { it.copy(archived = true) }
                        onBack()
                    }
                }
                if (canDelete) {
                    SettingRow(stringResource(R.string.vehicle_delete)) {
                        val was = v
                        scope.launch {
                            container.settings.update { st -> st.copy(vehiclesJson = Garage.encode(st.vehicles.filter { it.id != id })) }
                            undo.offer(deleted) { container.settings.update { st -> if (st.vehicles.any { it.id == was.id }) st else st.copy(vehiclesJson = Garage.encode(st.vehicles + was)) } }
                            onBack()
                        }
                    }
                }
                }
            }
        }
    }

    if (renaming) {
        var name by rememberSaveable { mutableStateOf(v.name) }
        HejjeDialog(
            onDismissRequest = { renaming = false },
            title = { Text(stringResource(R.string.vehicle_name)) },
            text = { Field(name, { name = it.take(40) }, singleLine = true, placeholder = { Text(v.copy(name = "").label()) }) },
            confirmButton = {
                TextAction(onClick = { renaming = false; save { it.copy(name = name.trim()) } }) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = { TextAction(onClick = { renaming = false }) { Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant) } },
        )
    }
    if (picking) {
        val paired = remember(resume, refresh) { CarBluetooth.paired(context) }
        HejjeDialog(
            onDismissRequest = { picking = false },
            title = { Text(stringResource(R.string.vehicle_bt_pick)) },
            text = {
                if (paired.isEmpty()) {
                    EmptyState(stringResource(R.string.car_none_paired))
                } else {
                    LazyColumn {
                        items(paired, key = { it.address }) { d ->
                            val chosen = v.hasDevice(d.address)
                            Row(
                                Modifier.fillMaxWidth().selectable(chosen, role = Role.Checkbox) {
                                    haptics.confirm()
                                    save {
                                        if (it.hasDevice(d.address)) it.copy(devices = it.devices.filterNot { x -> x.address.equals(d.address, true) })
                                        else it.copy(devices = it.devices + BtDevice(d.address, d.name))
                                    }
                                }.heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                androidx.compose.material3.Checkbox(chosen, null, colors = androidx.compose.material3.CheckboxDefaults.colors(checkedColor = LocalPalette.current.accent, checkmarkColor = LocalPalette.current.onAccent))
                                Spacer(Modifier.width(12.dp))
                                Text(d.name, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextAction(onClick = { picking = false; refresh++ }) { Text(stringResource(R.string.action_done)) } },
        )
    }
    if (stillPicker) {
        ChoiceDialog(
            stringResource(R.string.vehicle_end_still),
            Vehicle.STILL_CHOICES.map { it to stillLabel(it) },
            v.stillMin,
            { m -> stillPicker = false; save { it.copy(stillMin = m) } },
            { stillPicker = false },
        )
    }
    if (mergePicker) {
        val defaultLabel = stringResource(R.string.vehicle_merge_gap_default, s.mergeGapMin)
        val offLabel = stringResource(R.string.vehicle_merge_gap_off)
        val choices = listOf<Pair<Int?, String>>(null to defaultLabel) +
            Vehicle.MERGE_CHOICES.map { m -> m to if (m == 0) offLabel else stringResource(R.string.vehicle_merge_gap_min, m) }
        ChoiceDialog(
            stringResource(R.string.vehicle_merge_gap),
            choices,
            v.mergeGapMin,
            { m -> mergePicker = false; save { it.copy(mergeGapMin = m) } },
            { mergePicker = false },
        )
    }
    if (sensitivityPicker) {
        ChoiceDialog(
            stringResource(R.string.settings_sensitivity),
            (0..2).map { it to stringResource(sensitivityLabels[it]) },
            v.sensitivity,
            { x -> sensitivityPicker = false; save { it.copy(sensitivity = x) } },
            { sensitivityPicker = false },
        )
    }
}

@Composable
private fun stillLabel(minutes: Int): String =
    if (minutes == 0) stringResource(R.string.vehicle_end_still_never) else stringResource(R.string.vehicle_end_still_value, minutes)
