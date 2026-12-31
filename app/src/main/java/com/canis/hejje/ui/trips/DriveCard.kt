package com.canis.hejje.ui.trips

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.canis.hejje.R
import com.canis.hejje.data.SettingsData
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Garage
import com.canis.hejje.domain.Places
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.obd.ObdLive
import com.canis.hejje.recording.LiveState
import com.canis.hejje.ui.LocalPlaces
import com.canis.hejje.ui.components.CardShape
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.MainButton
import com.canis.hejje.ui.components.PulsingDot
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.ShapeMark
import com.canis.hejje.ui.components.icon
import com.canis.hejje.ui.components.label
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.tripIcon
import com.canis.hejje.ui.components.tripLabel
import com.canis.hejje.ui.live.LiveFigures
import com.canis.hejje.ui.live.LiveHead
import com.canis.hejje.ui.live.LivePlaceNames
import com.canis.hejje.ui.live.LivePreview
import com.canis.hejje.ui.live.ParkedPreview
import com.canis.hejje.ui.live.rememberNow
import com.canis.hejje.ui.theme.LocalPalette
import kotlinx.coroutines.delay

/** The colours on the card at the top of the trips, and of a warning. */
internal object Drive {
    val text: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimaryContainer
    val muted: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .8f)
    /** Behind a map that is not drawn yet. */
    val window = Color(0xFF14171A)
    val warn = Color(0xFFFFD98A)
    val warnBack = Color(0xFF4A3300)
}

/** Opens the phone's own maps app at the vehicle; false when there is none. */
internal fun wayBack(context: android.content.Context, lat: Double, lon: Double, label: String): Boolean {
    val uri = String.format(java.util.Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(%s)", lat, lon, lat, lon, android.net.Uri.encode(label)).toUri()
    return runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri)) }.isSuccess
}

/** Parked: where the vehicle is, on its map and in words, and the way back to it. */
@Composable
internal fun IdleCard(settings: SettingsData, parkedPlace: String?, f: Formatter, onParked: () -> Unit, onSetUp: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).padding(bottom = 16.dp)) {
        val lat = settings.parkedLat
        val lon = settings.parkedLon
        if (lat != null && lon != null) {
            // Keeps counting ("2 min ago" → "3 min ago") while the screen is open.
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(Unit) {
                while (true) {
                    delay(30_000)
                    now = System.currentTimeMillis()
                }
            }
            val ago = f.relative(settings.parkedAt, now)
            val mine = Places.placeAt(lat, lon, LocalPlaces.current)?.name
            val context = androidx.compose.ui.platform.LocalContext.current
            val fixAt = remember(settings.parkedAt) { com.canis.hejje.recording.ParkedFix.of(context, settings.parkedAt) }
            val place = mine ?: parkedPlace
            val vehicle = settings.vehicle(settings.lastVehicleId)
            val title = if (place == null) stringResource(R.string.parked_title) else stringResource(if (mine != null) R.string.parked_at else R.string.parked_near, place)
            val since = vehicle.label() + ", " + if (fixAt != null) stringResource(R.string.parked_last_fix, f.time(fixAt)) else ago
            // The tiger sleeps where the vehicle stands. Right after a drive it lies down first.
            key(settings.parkedAt) {
                val justNow = remember { System.currentTimeMillis() - settings.parkedAt in 0..JUST_NOW_MS }
                Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(mapHeight(210, .28f)).clip(CardShape).background(Drive.window)) {
                    ParkedPreview(justNow, Modifier.fillMaxSize().clearAndSetSemantics {})
                    MapCredit(Modifier.align(Alignment.BottomEnd))
                    // Takes the taps, so the list scrolls over it. The row below says the same to a screen reader.
                    Box(Modifier.fillMaxSize().clickable(onClick = onParked).clearAndSetSemantics {})
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(14.dp))
                    .clickable(onClickLabel = stringResource(R.string.parked_open), onClick = onParked)
                    .heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ShapeMark(vehicle.kind.icon, back = Drive.text, ink = MaterialTheme.colorScheme.primaryContainer)
                Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = Drive.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(since, style = MaterialTheme.typography.bodyMedium, color = Drive.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Icon(HejjeIcons.ChevronRight, null, Modifier.size(20.dp), tint = Drive.muted)
            }
            val undo = LocalUndo.current
            val haptics = rememberHaptics()
            val noMaps = stringResource(R.string.parked_no_maps)
            val label = stringResource(R.string.parked_title)
            MainButton({ haptics.confirm(); if (!wayBack(context, lat, lon, label)) undo.show(noMaps) }, Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Icon(HejjeIcons.Navigate, null, Modifier.padding(end = 8.dp).size(20.dp))
                Text(stringResource(R.string.parked_back))
            }
        } else if (settings.autoRecord && Garage.active(settings.vehicles).any { it.autoStart && it.devices.isNotEmpty() }) {
            Text(
                stringResource(R.string.summary_idle_auto),
                style = MaterialTheme.typography.bodyMedium, color = Drive.muted, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
            )
        } else {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onSetUp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.summary_idle_setup), Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.titleSmall, color = Drive.text)
                Icon(HejjeIcons.ChevronRight, null, Modifier.size(20.dp), tint = Drive.muted)
            }
        }
    }
}

/**
 * Driving, on the trips page: the drive so far on its map, with the speed, the road and the place, the
 * distance and the time under it. How well it is recorded shows as circles; the engine's readings are
 * kept for the trip's own page, and speak up here only as a warning.
 */
@Composable
internal fun DriveCard(
    live: LiveState, f: Formatter, obd: ObdLive?,
    vehicle: Vehicle = Vehicle.DEFAULT, onVehicle: () -> Unit = {}, onMap: () -> Unit = {},
) {
    val place = remember { LivePlaceNames() }
    val open by rememberUpdatedState(onMap)
    Column(
        // A tap anywhere opens the map. Plain taps only: a clickable would make one thing of all its
        // parts for a screen reader, which has the map below.
        Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { open() } }
            .padding(horizontal = ScreenPadding).padding(bottom = 16.dp),
    ) {
        // Beside large letters there is no room for both: the circles go under the vehicle.
        val large = LocalDensity.current.fontScale >= 1.3f
        val bad = if (LocalPalette.current.isDark) MaterialTheme.colorScheme.error else Color(0xFFA31B14)
        Row(verticalAlignment = Alignment.CenterVertically) {
            PulsingDot(size = 7.dp)
            // "Recording · Pulsar": tap to change the vehicle, or to say you're a passenger.
            val head = MaterialTheme.typography.labelLarge
            val name = if (vehicle.unset && !live.passenger) stringResource(R.string.vehicle_choose_short) else vehicle.tripLabel(live.passenger)
            Row(
                Modifier.weight(1f).padding(start = 2.dp, end = 8.dp).clip(RoundedCornerShape(8.dp))
                    .clickable(onClickLabel = stringResource(R.string.vehicle_choose), onClick = onVehicle)
                    .heightIn(min = 48.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // With the adapter's circles there is room for the vehicle only: the dot says that it records.
                if (obd == null) {
                    Text(stringResource(if (live.paused) R.string.drive_paused else if (live.hasFix) R.string.drive_recording else R.string.notif_waiting_gps), style = head, color = Drive.text, maxLines = 1)
                    Text("  ·  ", style = head, color = Drive.muted, maxLines = 1)
                }
                Icon(vehicle.tripIcon(live.passenger), null, Modifier.size(16.dp), tint = Drive.text)
                Spacer(Modifier.width(5.dp))
                Text(name, Modifier.weight(1f, fill = false), style = head, color = Drive.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!large) Signals(live, obd, rememberNow(), Drive.text, bad)
        }
        if (large) Signals(live, obd, rememberNow(), Drive.text, bad, Modifier.padding(bottom = 8.dp))
        // The drive so far on its map. It opens the live page and takes no fingers itself, so the list scrolls.
        val label = stringResource(R.string.live_open)
        Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(mapHeight(260, .3f) - 52.dp * driveWarnings(obd, live.unwritten).size.coerceAtMost(2)).clip(CardShape).background(Drive.window)) {
            LivePreview(Modifier.fillMaxSize().clearAndSetSemantics {}, place)
            MapCredit(Modifier.align(Alignment.BottomEnd))
            Box(Modifier.fillMaxSize().clickable(role = Role.Button, onClick = onMap).semantics { contentDescription = label })
        }
        Spacer(Modifier.height(8.dp))
        LiveHead(live, obd, place.road, place.area, f, Drive.text, Drive.muted, told = obd == null)
        LiveFigures(live, f, Drive.text, Drive.muted)
        WarningLine(obd, live.unwritten, Modifier.padding(top = 16.dp))
        DriveButtons(live, Modifier.padding(top = 16.dp))
    }
}

/** The card's map is [most] dp high, less on a short screen: the button under it stays in sight. */
@Composable
private fun mapHeight(most: Int, share: Float) = minOf(most.toFloat(), LocalConfiguration.current.screenHeightDp * share).dp

/** Who drew the map, in the corner of a card's small one. */
@Composable
private fun MapCredit(modifier: Modifier) {
    Text(
        stringResource(R.string.live_credit), modifier.padding(8.dp).clip(RoundedCornerShape(4.dp)).background(Drive.window.copy(alpha = 0.6f)).padding(horizontal = 4.dp),
        style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp), color = Color(0xFFECE9E6), maxLines = 1,
    )
}

/** A drive that ended this short a while ago: the tiger has yet to lie down. */
private const val JUST_NOW_MS = 10_000L
