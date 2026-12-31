package com.canis.hejje.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.data.SettingsData
import com.canis.hejje.obd.FuelType
import com.canis.hejje.obd.ObdAdapter
import com.canis.hejje.obd.ObdTransport
import com.canis.hejje.ui.Routes
import com.canis.hejje.ui.components.Field
import com.canis.hejje.ui.components.HejjeCard
import com.canis.hejje.ui.components.HejjeDialog
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.RowGroup
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.ShapeMark
import com.canis.hejje.ui.components.TextAction
import com.canis.hejje.ui.components.TonalButton
import com.canis.hejje.ui.components.label
import com.canis.hejje.ui.theme.LocalPalette
import kotlinx.coroutines.launch

/**
 * The "Car data (OBD)" part of Settings: one switch while off; the adapters, connecting and the
 * drive card while on. Which adapter each car uses, and its engine, are set on the car in the Garage.
 */
@Composable
fun ObdSettings(s: SettingsData, onOpen: (String) -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    var renaming by remember { mutableStateOf<ObdAdapter?>(null) }
    var removing by remember { mutableStateOf<ObdAdapter?>(null) }
    fun set(change: (SettingsData) -> SettingsData) {
        scope.launch { container.settings.update(change) }
    }

    RowGroup { SwitchRow(stringResource(R.string.obd_use), stringResource(R.string.obd_use_summary), s.obdEnabled) { v ->
        set { it.copy(obdEnabled = v) }
        // Turning it on for the first time: go straight to finding an adapter.
        if (v && s.adapters.isEmpty()) onOpen(Routes.OBD)
    } }
    if (!s.obdEnabled) return
    if (s.adapters.isNotEmpty()) SectionTitle(stringResource(R.string.obd_adapters), Modifier.padding(horizontal = ScreenPadding))

    for (a in s.adapters) {
        val users = s.vehicles.filter { !it.archived && s.adapterFor(it.id)?.id == a.id }.map { it.label(context) }
        AdapterCard(
            a, users,
            onCheck = { onOpen(Routes.obdCheck(a.address)) },
            onRename = { renaming = a },
            onRemove = { removing = a },
        )
    }
    RowGroup(Modifier.padding(top = 16.dp)) { SettingRow(
        stringResource(if (s.adapters.isEmpty()) R.string.obd_add else R.string.obd_add_another),
        stringResource(R.string.obd_add_summary), chevron = true, icon = HejjeIcons.Plus,
    ) { onOpen(Routes.OBD) } }
    if (s.adapters.isNotEmpty()) {
        SectionTitle(stringResource(R.string.obd_while_driving), Modifier.padding(horizontal = ScreenPadding))
        RowGroup {
        SwitchRow(stringResource(R.string.obd_auto), stringResource(R.string.obd_auto_summary), s.obdAuto) { v -> set { it.copy(obdAuto = v) } }
        SwitchRow(stringResource(R.string.engine_voice), stringResource(R.string.engine_voice_summary), s.engineVoice) { v -> set { it.copy(engineVoice = v) } }
        if (s.engineVoice) {
            val none = stringResource(R.string.engine_voice_none)
            val undo = LocalUndo.current
            DisposableEffect(Unit) { onDispose { container.engineVoice.rest() } }
            SettingRow(stringResource(R.string.engine_voice_test), stringResource(R.string.engine_voice_test_summary), icon = HejjeIcons.Speaker) {
                container.engineVoice.test { undo.show(none) }
            }
        }
        }
    }
    RowGroup(Modifier.padding(top = 28.dp)) { SettingRow(stringResource(R.string.garage), stringResource(R.string.obd_cars_note), chevron = true, icon = HejjeIcons.Car) { onOpen(Routes.GARAGE) } }
    Text(
        stringResource(R.string.obd_read_only),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = ScreenPadding).padding(top = 8.dp),
    )

    renaming?.let { a ->
        var name by remember(a.id) { mutableStateOf(a.name) }
        HejjeDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(R.string.obd_rename)) },
            text = { Field(name, { name = it.take(40) }, singleLine = true) },
            confirmButton = {
                TextAction(enabled = name.isNotBlank(), onClick = { container.obd.rename(a.id, name.trim()); renaming = null }) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = { TextAction(onClick = { renaming = null }) { Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant) } },
        )
    }
    removing?.let { a ->
        HejjeDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.obd_remove_title, a.name)) },
            text = { Text(stringResource(R.string.obd_remove_text)) },
            confirmButton = {
                TextAction(onClick = { scope.launch { container.obd.forget(a.id) }; removing = null }) {
                    Text(stringResource(R.string.obd_remove))
                }
            },
            dismissButton = { TextAction(onClick = { removing = null }) { Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant) } },
        )
    }
}

@Composable
private fun AdapterCard(a: ObdAdapter, users: List<String>, onCheck: () -> Unit, onRename: () -> Unit, onRemove: () -> Unit) {
    val palette = LocalPalette.current
    val profile = remember(a.profile) { a.profile() }
    HejjeCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).padding(bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShapeMark(HejjeIcons.Chip, Modifier.padding(end = 12.dp))
            Text(
                a.name, style = MaterialTheme.typography.titleSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Chip(stringResource(if (ObdTransport.of(a.transport) == ObdTransport.BLE) R.string.obd_ble else R.string.obd_classic))
        }
        if (profile != null) {
            Text(
                "${profile.elm} · ${profile.protocolName}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
            )
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(HejjeIcons.Ok, null, Modifier.size(18.dp), tint = palette.accentText)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.obd_checked), style = MaterialTheme.typography.bodyMedium, color = palette.accentText, fontWeight = FontWeight.SemiBold)
                val readings = profile.pids.count { it % 0x20 != 0 }
                Text(" · " + pluralStringResource(R.plurals.obd_readings, readings, readings), style = MaterialTheme.typography.bodyMedium)
            }
            val f = com.canis.hejje.ui.rememberFormatter(false)
            val checked = f.relative(a.checkedAt, System.currentTimeMillis())
            Text(
                stringResource(R.string.obd_last_checked, checked) + (profile.vin?.let { " · VIN …" + it.takeLast(4) } ?: ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            if (users.isEmpty()) stringResource(R.string.obd_used_by_none) else stringResource(R.string.obd_used_by, users.joinToString(", ")),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp),
        )
        FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            TonalButton(onClick = onCheck) { Text(stringResource(R.string.obd_check_again)) }
            TonalButton(onClick = onRename) { Text(stringResource(R.string.obd_rename)) }
            TextAction(onClick = onRemove) { Text(stringResource(R.string.obd_remove)) }
        }
    }
}

/** A small tag ("Classic BT", "Paired"), in the accent's light shade or neutral. */
@Composable
fun Chip(text: String, neutral: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text, style = MaterialTheme.typography.labelSmall,
        color = if (neutral) scheme.onSurfaceVariant else scheme.onPrimaryContainer,
        modifier = Modifier.background(if (neutral) scheme.surfaceVariant else scheme.primaryContainer, RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

fun fuelLabel(f: FuelType) = when (f) {
    FuelType.PETROL -> R.string.obd_fuel_petrol
    FuelType.DIESEL -> R.string.obd_fuel_diesel
    FuelType.CNG -> R.string.obd_fuel_cng
    FuelType.OTHER -> R.string.obd_fuel_other
}


/** "5,500" */
internal fun rpm(value: Int): String = "%,d".format(value)
