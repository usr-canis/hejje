package com.canis.hejje.desktop

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.data.SettingsData
import com.canis.hejje.ui.components.Field
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.ListRow
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.MainButton
import com.canis.hejje.ui.components.PageHead
import com.canis.hejje.ui.components.RowGroup
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.StatRow
import com.canis.hejje.ui.components.StatTile
import com.canis.hejje.ui.components.tileShape
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.settings.ChoiceDialog
import com.canis.hejje.ui.settings.SettingRow
import com.canis.hejje.ui.settings.SwitchRow
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.theme.Wordmark
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** A page of the Android app's Settings: its head, and rows as wide as the page. */
@Composable
private fun Rows(title: String, icon: ImageVector?, onBack: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize()) {
    if (icon == null) HejjeTopBar(title, titleStyle = MaterialTheme.typography.headlineMedium) else HejjeTopBar("", onBack)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        if (icon != null) PageHead(title, icon)
        content()
    }
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier, error: Boolean = false) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun SettingsPage(desk: Desk, state: Desk.State, /** The page open beside the list, marked like the open trip. */ chosen: Page? = null, open: (Page) -> Unit) {
    val container = LocalContainer.current
    val s by container.settings.data.collectAsState()
    val places by loaded(desk.library, state.version) { desk.library.places().size }
    val accent = LocalPalette.current.accent
    fun on(p: Page, i: Int) = if (p == chosen) Modifier.border(2.dp, accent, tileShape(i, 4)) else Modifier
    Rows(stringResource(R.string.tab_settings), null) { RowGroup {
        Box(on(Page.DISPLAY, 0)) { SettingRow(stringResource(R.string.settings_display), "Units, theme, route colours, map", chevron = true, icon = HejjeIcons.Sun) { open(Page.DISPLAY) } }
        Box(on(Page.PLACES, 1)) { SettingRow(stringResource(R.string.settings_zones), if (places == 0) stringResource(R.string.settings_zones_none) else places?.let { "$it saved" }, chevron = true, icon = HejjeIcons.Pin) { open(Page.PLACES) } }
        Box(on(Page.BACKUP, 2)) { SettingRow(stringResource(R.string.settings_backup), syncLine(state, rememberFormatter(s.miles)), chevron = true, icon = HejjeIcons.Cloud) { open(Page.BACKUP) } }
        Box(on(Page.ABOUT, 3)) { SettingRow(stringResource(R.string.settings_about), "What Hejje is, credits, keyboard", chevron = true, icon = HejjeIcons.Info) { open(Page.ABOUT) } }
    } }
}

@Composable
fun DisplayPage(desk: Desk, prefs: Prefs, back: (() -> Unit)?) {
    val container = LocalContainer.current
    val s by container.settings.data.collectAsState()
    var units by remember { mutableStateOf(false) }
    var theme by remember { mutableStateOf(false) }
    fun set(change: (SettingsData) -> SettingsData) { container.scope.launch { container.settings.update(change) } }
    val unitNames = listOf(false to stringResource(R.string.settings_units_km), true to stringResource(R.string.settings_units_mi))
    val themeNames = listOf(0 to "Same as the system", 1 to stringResource(R.string.settings_theme_light), 2 to stringResource(R.string.settings_theme_dark))
    Rows(stringResource(R.string.settings_display), HejjeIcons.Sun, back) {
        RowGroup {
        SettingRow(stringResource(R.string.settings_units), unitNames.first { it.first == s.miles }.second) { units = true }
        SettingRow(stringResource(R.string.settings_theme), themeNames.first { it.first == prefs.theme }.second) { theme = true }
        SwitchRow(stringResource(R.string.settings_route_speed), stringResource(R.string.settings_route_speed_summary), s.routeBySpeed) { on -> set { it.copy(routeBySpeed = on) } }
        SwitchRow(stringResource(R.string.settings_engine), stringResource(R.string.settings_engine_summary), s.showEngine) { on -> set { it.copy(showEngine = on) } }
        SwitchRow(stringResource(R.string.settings_zones_in_app), stringResource(R.string.settings_zones_in_app_summary), s.zonesInApp) { on -> set { it.copy(zonesInApp = on) } }
        }
        SectionTitle(stringResource(R.string.settings_maps), Modifier.padding(horizontal = ScreenPadding))
        RowGroup {
        SwitchRow("Fetch maps", "From OpenFreeMap, whose server sees which area you look at. Off: only what was fetched before, and nothing below.", prefs.tiles) { on -> desk.set { it.copy(tiles = on) } }
        if (prefs.tiles) {
            SwitchRow(stringResource(R.string.settings_map_weather), stringResource(R.string.settings_map_weather_summary), prefs.weather) { on -> desk.set { it.copy(weather = on) } }
            SwitchRow(stringResource(R.string.settings_map_land), stringResource(R.string.settings_map_land_summary), prefs.land) { on -> desk.set { it.copy(land = on) } }
            SwitchRow(stringResource(R.string.settings_map_wildlife), stringResource(R.string.settings_map_wildlife_summary), prefs.wildlife) { on -> desk.set { it.copy(wildlife = on) } }
        }
        }
    }
    if (units) ChoiceDialog(stringResource(R.string.settings_units), unitNames, s.miles, { v -> set { it.copy(miles = v) } }) { units = false }
    if (theme) ChoiceDialog(stringResource(R.string.settings_theme), themeNames, prefs.theme, { v -> desk.set { it.copy(theme = v) } }) { theme = false }
}

@Composable
fun AboutPage(back: (() -> Unit)?) = Rows(stringResource(R.string.settings_about), HejjeIcons.Info, back) {
    Column(Modifier.padding(horizontal = ScreenPadding)) {
        Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Wordmark(MaterialTheme.typography.displaySmall, LocalPalette.current.accent)
            Note(stringResource(R.string.about_meaning))
        }
        SectionTitle("Keyboard")
        Text("Ctrl+1, 2, 3, 4, 5: Trips, My routes, Insights, Ask Engine, Settings\nCtrl+F: search\nCtrl+R: sync\nPage Down, Page Up: the next trip, the one before\nCtrl+plus, Ctrl+minus: the map closer, farther\nEscape: back", style = MaterialTheme.typography.bodyLarge)
        SectionTitle("On the phone only")
        Text("Recording and the live map, the parked car, car and adapter settings, trimming, splitting, joining and deleting trips, sharing pictures and PDFs.", style = MaterialTheme.typography.bodyLarge)
        SectionTitle(stringResource(R.string.about_credits_title))
        Text(stringResource(R.string.about_credits), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.about_licence), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.about_font_credit), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun BackupPage(desk: Desk, state: Desk.State, prefs: Prefs, work: CoroutineScope, back: (() -> Unit)?) {
    val lib = desk.library
    val undo = LocalUndo.current
    val s by LocalContainer.current.settings.data.collectAsState()
    val f = rememberFormatter(s.miles)
    val read by loaded(lib, state.version) { lib.devices() to lib.deleted().size }
    var repo by remember(prefs.repo) { mutableStateOf(prefs.repo) }
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    Rows(stringResource(R.string.settings_backup), HejjeIcons.Cloud, back) {
        Column(Modifier.padding(horizontal = ScreenPadding), Arrangement.spacedBy(8.dp)) {
            if (state.connected) {
                StatRow {
                    StatTile("Last checked on GitHub", if (state.verified > 0) f.relative(state.verified, System.currentTimeMillis()) else "Never", Modifier.weight(1f), MaterialTheme.typography.titleMedium)
                    StatTile("Edits to send", "%,d".format(state.waiting), Modifier.weight(1f), MaterialTheme.typography.titleMedium)
                    StatTile("Trips to come", "%,d".format(state.left), Modifier.weight(1f), MaterialTheme.typography.titleMedium)
                }
                MainButton({ work.launch { desk.sync() } }, Modifier.fillMaxWidth(), enabled = state.busy == null) { Text(state.busy?.let { "$it…" } ?: stringResource(R.string.github_sync_now)) }
            } else Note("The private repository your phones back up to. Make a fine-grained token for that one repository, with read and write access to Contents and nothing else.")
            state.error?.let { Note(it, error = !state.offline) }
            SectionTitle(stringResource(R.string.github_where))
            Field(repo, { repo = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.github_repo)) }, singleLine = true)
            Field(
                token, { token = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.github_token)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                supportingText = { Text(if (state.connected) stringResource(R.string.github_token_saved) else "Kept in this computer's keyring") },
            )
            MainButton(
                { busy = true; val t = token; work.launch { if (desk.connect(repo, t)) { token = ""; desk.sync() }; busy = false } }, Modifier.fillMaxWidth(),
                enabled = !busy && repo.isNotBlank() && (token.isNotBlank() || state.connected && repo != prefs.repo),
            ) { Text(if (busy) "Checking…" else stringResource(R.string.github_save)) }
        }
        if (state.connected) {
            RowGroup(Modifier.padding(top = 28.dp)) {
            SettingRow("Restore from GitHub", "Makes the library here anew from the repository", enabled = state.busy == null) { asking = true }
            SettingRow(stringResource(R.string.github_off), "The trips here stay") { work.launch { desk.disconnect() } }
            }
        }
        val gone = read?.second ?: 0
        RowGroup(Modifier.padding(top = 28.dp)) {
        SettingRow("Export as a table", "All trips as a CSV file, for a spreadsheet") {
            val d = FileDialog(null as Frame?, "Save trips", FileDialog.SAVE).apply { file = "hejje-trips.csv"; isVisible = true }
            d.file?.let { name -> work.launch(Dispatchers.IO) { undo.show(runCatching { "%,d trips written to $name".format(desk.export(Filter(), File(d.directory, name))) }.getOrElse { "Could not write $name" }) } }
        }
        if (gone > 0) SettingRow("Bring back $gone deleted ${if (gone == 1) "trip" else "trips"}", "Deleted on a phone and hidden here. This brings them back everywhere.") {
            work.launch(Dispatchers.IO) { lib.deleted().forEach(lib::bringBack); desk.changed() }
        }
        }
        val devices = read?.first.orEmpty()
        if (devices.isNotEmpty()) Column(Modifier.padding(horizontal = ScreenPadding)) {
            SectionTitle("Devices")
            RowGroup(inset = 0.dp) { for (d in devices) ListRow(
                d.name + if (d.here) " (this one)" else "", inset = 0.dp,
                summary = if (d.trips == 0) "No trips of its own" else (if (d.trips == 1) "1 trip" else "%,d trips".format(d.trips)) + if (d.lastTrip > 0) " · last on ${f.dayLabel(dayOf(d.lastTrip), java.time.LocalDate.now())}" else "",
            ) }
        }
    }
    if (asking) Ask("Restore from GitHub?", stringResource(R.string.github_restore), true, { asking = false }, { work.launch { desk.restore() } }) {
        Text("The library is made anew from the repository and checked. Only then does it take the place of the one here, which is kept beside it.")
    }
}
