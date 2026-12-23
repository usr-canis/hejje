package com.canis.hejje.ui.trips

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.canis.hejje.R
import com.canis.hejje.data.SettingsData
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Garage
import com.canis.hejje.domain.Places
import com.canis.hejje.domain.Totals
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.ui.live.LiveFigures
import com.canis.hejje.ui.live.LiveHead
import com.canis.hejje.ui.live.LivePlaceNames
import com.canis.hejje.ui.live.LivePreview
import com.canis.hejje.ui.live.ParkedPreview
import com.canis.hejje.ui.live.rememberNow
import com.canis.hejje.obd.ObdLive
import com.canis.hejje.recording.LiveState
import com.canis.hejje.ui.LocalPlaces
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.PulsingDot
import com.canis.hejje.ui.components.label
import com.canis.hejje.ui.components.tripIcon
import com.canis.hejje.ui.components.tripLabel
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.theme.Wordmark
import kotlinx.coroutines.delay

/** The drive card is dark in both themes: less glare in the car, and easy to read at night. */
internal object Drive {
    val panel = Color(0xFF16191B)
    val edge = Color.White.copy(alpha = 0.07f)
    val text = Color(0xFFECE9E6)
    val muted = Color(0xFFA8A39E)
    val window = Color(0xFF24282B)
    val accent = Color(0xFFFF7A33)
    val good = Color(0xFF6CCB8F)
    val goodBack = Color(0xFF16301F)
    val warn = Color(0xFFFFD98A)
    val warnBack = Color(0xFF4A3300)
}

/** Parked: this week's distance in words and one figure, where the car is, and a labelled Start. */
@Composable
internal fun IdleCard(week: Totals, settings: SettingsData, parkedPlace: String?, f: Formatter, onParked: () -> Unit, onStart: () -> Unit, onSetUp: () -> Unit) {
    val dash = Dash
    val palette = LocalPalette.current
    val locale = LocalConfiguration.current.locales[0]
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.this_week).uppercase(locale),
                style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp),
                color = palette.accentText, maxLines = 1, modifier = Modifier.weight(1f),
            )
            Wordmark(TextStyle(fontSize = 22.sp, color = dash.text), dash.accent, Modifier.semantics { heading() })
        }
        Text(
            buildAnnotatedString {
                append(f.distanceValue(week.distanceM))
                withStyle(SpanStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium)) { append(" " + f.distanceUnit) }
            },
            style = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum", letterSpacing = (-0.5).sp),
            color = dash.text, maxLines = 1, modifier = Modifier.padding(top = 2.dp),
        )
        Text(
            if (week.trips == 0) stringResource(R.string.week_none)
            else stringResource(R.string.week_line, pluralStringResource(R.plurals.trip_count, week.trips, week.trips), f.duration(week.movingMs)),
            style = TextStyle(fontSize = 13.sp), color = dash.muted,
        )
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
            val text = when {
                mine != null -> stringResource(R.string.parked_at, mine, ago)
                parkedPlace != null -> stringResource(R.string.parked_near, parkedPlace, ago)
                else -> stringResource(R.string.parked_only, ago)
            }
            // The tiger sleeps where the vehicle stands. Right after a drive it lies down first.
            key(settings.parkedAt) {
                val justNow = remember { System.currentTimeMillis() - settings.parkedAt in 0..JUST_NOW_MS }
                Box(Modifier.fillMaxWidth().padding(top = 16.dp).height(mapHeight(176, .24f)).clip(RoundedCornerShape(16.dp)).background(dash.window)) {
                    ParkedPreview(justNow, Modifier.fillMaxSize().clearAndSetSemantics {})
                    MapCredit(Modifier.align(Alignment.BottomEnd))
                    // Takes the taps, so the list scrolls over it. The row below says the same to a screen reader.
                    Box(Modifier.fillMaxSize().clickable(onClick = onParked).clearAndSetSemantics {})
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp))
                    .clickable(onClickLabel = stringResource(R.string.parked_open), onClick = onParked)
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Indicator("P", lit = true)
                Text(text, Modifier.weight(1f).padding(start = 10.dp, end = 6.dp), style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium), color = dash.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(HejjeIcons.ChevronRight, null, Modifier.size(18.dp), tint = dash.muted)
            }
        } else if (settings.autoRecord && Garage.active(settings.vehicles).any { it.autoStart && it.devices.isNotEmpty() }) {
            Text(
                stringResource(R.string.summary_idle_auto),
                style = TextStyle(fontSize = 13.sp), color = dash.muted, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
            )
        } else {
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onSetUp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.summary_idle_setup), Modifier.weight(1f).padding(end = 6.dp), style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium), color = dash.text)
                Icon(HejjeIcons.ChevronRight, null, Modifier.size(18.dp), tint = dash.muted)
            }
        }
        Button(onClick = onStart, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp)) {
            Icon(HejjeIcons.Record, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.start_drive), style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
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
    live: LiveState, f: Formatter, onStop: () -> Unit, obd: ObdLive?,
    vehicle: Vehicle = Vehicle.DEFAULT, onVehicle: () -> Unit = {}, onMap: () -> Unit = {},
) {
    val place = remember { LivePlaceNames() }
    val open by rememberUpdatedState(onMap)
    Column(
        // A tap anywhere opens the map. Plain taps only: a clickable would make one thing of all its
        // parts for a screen reader, which has the map below.
        Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { open() } }
            .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PulsingDot(size = 7.dp)
            // "Recording · Pulsar": tap to change the vehicle, or to say you're a passenger.
            val head = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium)
            val name = if (vehicle.unset && !live.passenger) stringResource(R.string.vehicle_choose_short) else vehicle.tripLabel(live.passenger)
            Row(
                Modifier.weight(1f).padding(start = 2.dp, end = 8.dp).clip(RoundedCornerShape(8.dp))
                    .clickable(onClickLabel = stringResource(R.string.vehicle_choose), onClick = onVehicle)
                    .heightIn(min = 44.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // With the adapter's circles there is room for the vehicle only: the dot says that it records.
                if (obd == null) {
                    Text(stringResource(if (live.hasFix) R.string.drive_recording else R.string.notif_waiting_gps), style = head, color = Drive.text, maxLines = 1)
                    Text("  ·  ", style = head, color = Drive.muted, maxLines = 1)
                }
                Icon(vehicle.tripIcon(live.passenger), null, Modifier.size(16.dp), tint = Drive.accent)
                Spacer(Modifier.width(5.dp))
                Text(name, Modifier.weight(1f, fill = false), style = head, color = Drive.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Signals(live, obd, rememberNow(), Drive.text, Drive.warn)
        }
        // The drive so far on its map. It opens the live page and takes no fingers itself, so the list scrolls.
        val label = stringResource(R.string.live_open)
        Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(mapHeight(300, .34f) - if (driveWarning(obd) != null) 52.dp else 0.dp).clip(RoundedCornerShape(16.dp)).background(Drive.window)) {
            LivePreview(Modifier.fillMaxSize().clearAndSetSemantics {}, place)
            MapCredit(Modifier.align(Alignment.BottomEnd))
            Box(Modifier.fillMaxSize().clickable(role = Role.Button, onClick = onMap).semantics { contentDescription = label })
        }
        Spacer(Modifier.height(8.dp))
        LiveHead(live, obd, place.road, place.area, f, Drive.text, Drive.muted, Drive.text.copy(alpha = 0.16f))
        LiveFigures(live, f, Drive.text, Drive.muted)
        WarningLine(obd, Modifier.padding(top = 16.dp))
        OutlinedButton(
            onClick = onStop, modifier = Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 48.dp),
            border = BorderStroke(1.5.dp, Drive.text), colors = ButtonDefaults.outlinedButtonColors(contentColor = Drive.text),
        ) {
            Icon(HejjeIcons.Stop, null, Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.stop_drive), style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
        }
    }
}

/** The card's map is [most] dp high, less on a short screen: the button under it stays in sight. */
@Composable
private fun mapHeight(most: Int, share: Float) = minOf(most.toFloat(), LocalConfiguration.current.screenHeightDp * share).dp

/** Who drew the map, in the corner of a card's small one. */
@Composable
private fun MapCredit(modifier: Modifier) {
    Text(
        stringResource(R.string.live_credit), modifier.padding(8.dp).clip(RoundedCornerShape(4.dp)).background(Drive.panel.copy(alpha = 0.6f)).padding(horizontal = 4.dp),
        style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp), color = Drive.text, maxLines = 1,
    )
}

/** A drive that ended this short a while ago: the tiger has yet to lie down. */
private const val JUST_NOW_MS = 10_000L
