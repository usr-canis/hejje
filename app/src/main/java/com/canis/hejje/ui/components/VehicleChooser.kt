package com.canis.hejje.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.domain.Garage
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.ui.theme.LocalPalette

/**
 * The trip's vehicle in a line about the trip: its icon and name, "· Passenger" when you didn't drive,
 * or a request to choose one. Tap to change; the row is as tall as its touch target.
 */
@Composable
fun VehicleLabel(vehicle: Vehicle, passenger: Boolean, onClick: () -> Unit) {
    Row(Modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(vehicle.tripIcon(passenger), null, Modifier.size(18.dp), tint = LocalPalette.current.accent)
        Spacer(Modifier.width(6.dp))
        Text(
            if (vehicle.unset && !passenger) stringResource(R.string.vehicle_choose_short) else vehicle.tripLabel(passenger),
            style = MaterialTheme.typography.labelLarge, color = LocalPalette.current.accentText,
        )
    }
}

/**
 * Picks which vehicle a trip was in, and whether you were a passenger. Archived vehicles are left
 * out, except the one already chosen. [onDone] gets the vehicle id and the passenger setting.
 */
@Composable
fun VehicleChooser(
    vehicles: List<Vehicle>, selectedId: Long, passenger: Boolean,
    onDone: (Long, Boolean) -> Unit, onDismiss: () -> Unit,
) {
    val palette = LocalPalette.current
    var id by rememberSaveable { mutableLongStateOf(selectedId) }
    var asPassenger by rememberSaveable { mutableStateOf(passenger) }
    HejjeDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vehicle_choose)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Garage.active(vehicles, selectedId).forEach { v ->
                    Row(
                        Modifier.fillMaxWidth().selectable(v.id == id, role = Role.RadioButton) { id = v.id }.heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(v.id == id, null, colors = RadioButtonDefaults.colors(selectedColor = palette.accent))
                        Spacer(Modifier.width(12.dp))
                        VehicleIcon(v.kind, size = 22.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(v.label(), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Row(
                    Modifier.fillMaxWidth().toggleable(asPassenger, role = Role.Switch) { asPassenger = it }.heightIn(min = 52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(HejjeIcons.Passenger, null, Modifier.size(22.dp).padding(start = 0.dp), tint = palette.accent)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.passenger_toggle), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.passenger_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(asPassenger, null, colors = SwitchDefaults.colors(checkedTrackColor = palette.accent, checkedThumbColor = palette.onAccent))
                }
            }
        },
        // A vehicle, or "passenger" (a cab, a bus): not set and not a passenger answers nothing.
        confirmButton = {
            TextAction(onClick = { onDone(id, asPassenger) }, enabled = id != Vehicle.UNSET_ID || asPassenger) {
                Text(stringResource(R.string.action_done), color = if (id != Vehicle.UNSET_ID || asPassenger) palette.accentText else Color.Unspecified)
            }
        },
        dismissButton = { TextAction(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant) } },
    )
}
