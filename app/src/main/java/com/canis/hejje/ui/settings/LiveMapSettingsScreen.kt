package com.canis.hejje.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.data.SettingsData
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.PageHead
import com.canis.hejje.ui.components.RowGroup
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import kotlinx.coroutines.launch

/** Settings › Display › Live map: 3D buildings, and which places show on it. */
@Composable
fun LiveMapSettingsScreen(onBack: () -> Unit) {
    val container = LocalContainer.current
    val s by container.settings.data.collectAsStateWithLifecycle()
    val zones by container.db.zones().observe().collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    fun set(change: (SettingsData) -> SettingsData) { scope.launch { container.settings.update(change) } }

    Column(Modifier.fillMaxSize()) {
        HejjeTopBar("", onBack = onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                PageHead(stringResource(R.string.live_map_title), HejjeIcons.Navigate)
                SectionTitle(stringResource(R.string.live_map_view), Modifier.padding(horizontal = ScreenPadding), first = true)
                RowGroup {
                SwitchRow(stringResource(R.string.live_map_3d), stringResource(R.string.live_map_3d_summary), s.live3d) { v -> set { it.copy(live3d = v) } }
                SwitchRow(stringResource(R.string.live_map_tiger), stringResource(R.string.live_map_tiger_summary), s.liveTiger) { v -> set { it.copy(liveTiger = v) } }
                }
                SectionTitle(stringResource(R.string.live_map_places), Modifier.padding(horizontal = ScreenPadding))
                if (zones.isEmpty()) {
                    Text(
                        stringResource(R.string.live_map_places_none), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp),
                    )
                }
            }
            item { RowGroup { for (z in zones) {
                SwitchRow(z.name, null, z.id !in s.liveHiddenPlaces) { show ->
                    set { it.copy(liveHiddenPlaces = if (show) it.liveHiddenPlaces - z.id else it.liveHiddenPlaces + z.id) }
                }
            } } }
        }
    }
}
