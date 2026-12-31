package com.canis.hejje.ui.settings

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.BuildConfig
import com.canis.hejje.R
import com.canis.hejje.ui.components.Blob
import com.canis.hejje.ui.components.CardShape
import com.canis.hejje.ui.components.EmptyState
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.LinkRow
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.MainButton
import com.canis.hejje.ui.components.PageHead
import com.canis.hejje.ui.components.RowGroup
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.TextAction
import com.canis.hejje.ui.components.TonalButton
import com.canis.hejje.ui.components.icon
import com.canis.hejje.ui.components.label
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.map.MapMarker
import com.canis.hejje.ui.map.TripMap
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.theme.Wordmark
import kotlinx.coroutines.launch

/** Where the vehicle was when its Bluetooth last disconnected, with a way back to it. */
@Composable
fun ParkedScreen(onBack: () -> Unit) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val s by container.settings.data.collectAsStateWithLifecycle()
    val f = rememberFormatter(s.miles)
    val scope = rememberCoroutineScope()
    val undo = LocalUndo.current
    val haptics = rememberHaptics()
    val lat = s.parkedLat
    val lon = s.parkedLon
    val noMaps = stringResource(R.string.parked_no_maps)
    val label = stringResource(R.string.parked_title)
    val forgotten = stringResource(R.string.parked_forgotten)
    val near = stringResource(R.string.parked_near_place)

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        HejjeTopBar("", onBack)
        if (lat == null || lon == null) {
            PageHead(label, s.vehicle(s.lastVehicleId).kind.icon)
            EmptyState(stringResource(R.string.parked_empty))
            return@Column
        }
        var place by remember { mutableStateOf<String?>(null) }
        // A saved place, else the place name of the drive that ended here; the coordinates only as small print.
        LaunchedEffect(lat, lon) {
            place = runCatching { container.places.name(lat, lon) }.getOrNull()
                ?: runCatching { com.canis.hejje.ui.trips.parkedPlace(container.db.trips().latest(), s)?.let { near.format(it) } }.getOrNull()
        }
        val fixAt = remember(s.parkedAt) { com.canis.hejje.recording.ParkedFix.of(context, s.parkedAt) }
        val vehicle = s.vehicle(s.lastVehicleId).label()
        PageHead(
            place ?: label, s.vehicle(s.lastVehicleId).kind.icon,
            if (fixAt != null) stringResource(R.string.parked_unknown, f.time(fixAt)) else stringResource(R.string.parked_since, vehicle, f.time(s.parkedAt), f.relative(s.parkedAt, System.currentTimeMillis())), blob = Blob.SQUARE,
        )
        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = ScreenPadding).clip(CardShape)) {
            TripMap(
                routes = emptyList(), modifier = Modifier.fillMaxSize(), markers = listOf(MapMarker(lat, lon, 3)), center = lat to lon,
                description = stringResource(R.string.parked_map_description),
            )
        }
        Column(Modifier.padding(horizontal = ScreenPadding).padding(top = 16.dp, bottom = 16.dp)) {
            val within = remember(s.parkedAt) { com.canis.hejje.recording.ParkedFix.accuracy(context, s.parkedAt) }
            Text(
                listOfNotNull(within?.let { stringResource(R.string.parked_within, f.height(it)) }, stringResource(R.string.parked_basement)).joinToString(" ") + "\n" + f.coordinates(lat, lon),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MainButton({ haptics.confirm(); if (!com.canis.hejje.ui.trips.wayBack(context, lat, lon, label)) undo.show(noMaps) }, Modifier.weight(1f)) {
                    Icon(HejjeIcons.Navigate, null, Modifier.padding(end = 8.dp).size(20.dp))
                    Text(stringResource(R.string.parked_back))
                }
                TonalButton(onBack) { Text(stringResource(R.string.action_close)) }
            }
            TextAction(
                onClick = {
                    val at = s.parkedAt
                    container.scope.launch { container.settings.update { it.copy(parkedLat = null, parkedLon = null, parkedAt = 0) } }
                    // A drive that ended meanwhile has its own spot.
                    undo.offer(forgotten) { container.settings.update { if (it.parkedLat == null) it.copy(parkedLat = lat, parkedLon = lon, parkedAt = at) else it } }
                    onBack()
                },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) { Text(stringResource(R.string.parked_forget), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        HejjeTopBar(stringResource(R.string.settings_about), onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = ScreenPadding).padding(bottom = 40.dp).navigationBarsPadding(),
        ) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.ic_mark), null, Modifier.size(96.dp))
                Wordmark(MaterialTheme.typography.displaySmall, LocalPalette.current.accent)
                Text(stringResource(R.string.about_meaning), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    stringResource(R.string.settings_version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
                )
            }
            SectionTitle(stringResource(R.string.about_privacy_title))
            Text(stringResource(R.string.about_privacy), style = MaterialTheme.typography.bodyLarge)
            SectionTitle(stringResource(R.string.about_credits_title))
            Text(stringResource(R.string.about_credits), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.about_licence), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp))
            Text(stringResource(R.string.about_font_credit), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp))
            RowGroup(Modifier.padding(top = 16.dp), inset = 0.dp) {
                listOf(
                    R.string.about_link_osm to "https://www.openstreetmap.org/copyright",
                    R.string.about_link_ofm to "https://openfreemap.org",
                    R.string.about_link_font to "https://brahmi.sourceforge.net",
                    R.string.about_link_source to "https://github.com/${BuildConfig.SOURCE_REPO}",
                    R.string.about_link_privacy to "https://github.com/${BuildConfig.SOURCE_REPO}/blob/HEAD/PRIVACY.md",
                ).forEach { (text, url) ->
                    LinkRow(stringResource(text), inset = 0.dp) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) } }
                }
            }
            Graveyard()
        }
    }
}
