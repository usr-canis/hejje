package com.canis.hejje.ui.analyse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.domain.SqlText
import com.canis.hejje.ui.components.Chevron
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.PageHead
import com.canis.hejje.ui.components.RowGroup
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.rowTile

/** Queries to start from. Every one of them runs in the tests. */
internal val EXAMPLES = listOf(
    R.string.query_example_longest to "select id, started, from_place, to_place,\n  km, total_min\nfrom trips\norder by km desc\nlimit 10",
    R.string.query_example_economy to "select month, sum(km) as km,\n  case when count(distinct fuel_unit) <= 1\n    then sum(obd_km) / sum(obd_fuel_l) end as kmpl\nfrom trips\nwhere passenger = 0\ngroup by month\norder by month",
    R.string.analyse_ready_places to "select to_place, count(*) as trips,\n  sum(km) as total_km\nfrom trips\nwhere passenger = 0\ngroup by to_place\norder by trips desc",
    R.string.analyse_ready_traffic to "select weekday, count(*) as trips,\n  10 * sum(moving_min) / sum(km) as moving_min_per_10_km,\n  10 * sum(standing_min) / sum(km) as standing_min_per_10_km,\n  sum(km) / sum(moving_min) * 60 as avg_kmh\nfrom trips\nwhere passenger = 0 and day_no < 5\ngroup by day_no\norder by day_no",
    R.string.query_example_hour to "select hour, count(*) as trips,\n  sum(km) / sum(moving_min) * 60 as avg_kmh\nfrom trips\nwhere passenger = 0\ngroup by hour\norder by hour",
    R.string.analyse_ready_engine to "select week, count(*) as trips,\n  avg(peak_coolant_c) as avg_peak_coolant_c,\n  avg(warmup_min) as avg_warmup_min,\n  avg(start_volts) as avg_start_volts\nfrom trips\nwhere passenger = 0\ngroup by week\norder by week",
    R.string.query_example_stand to "select place, sum(minutes) as minutes,\n  count(*) as stops\nfrom stops\ngroup by place\norder by minutes desc\nlimit 10",
    R.string.query_example_brakes to "select trip_id, at, g, lat, lon\nfrom hard_events\nwhere kind = 'brake'\norder by g desc\nlimit 20",
    R.string.query_example_warm to "select cast(coolant_c / 10 as int) * 10 as coolant_from_c,\n  sum(rpm_moving * rpm_sec) / sum(rpm_sec) as avg_rpm,\n  sum(rpm_sec) / 60 as minutes\nfrom readings\nwhere coolant_c is not null and rpm_sec > 0\ngroup by 1\norder by 1",
)

/** The queries kept at hand, and some to start from. A tap puts one into the field. */
@Composable
fun PinnedScreen(vm: AnalyseViewModel, onBack: () -> Unit) {
    val pins by vm.pinned.collectAsStateWithLifecycle()
    val github by LocalContainer.current.github.config.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    val undo = LocalUndo.current
    var naming by rememberSaveable { mutableStateOf<String?>(null) }
    val unpinned = stringResource(R.string.ask_unpinned)
    val newer = stringResource(R.string.analyse_newer)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize()) {
        HejjeTopBar("", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 48.dp)) {
            item(key = "head") { PageHead(stringResource(R.string.ask_pinned), HejjeIcons.Pushpin, inset = 0.dp) }
            item(key = "pinned") {
                if (pins.isEmpty()) Text(stringResource(R.string.ask_pinned_none), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge, color = muted)
                else Column {
                    Entries(pins) { p ->
                        Entry(p.e.name, p.sql ?: newer, onClick = { if (p.sql != null) { haptics.tick(); vm.place(p.sql, p.e.uuid); onBack() } else undo.show(newer) }, onRename = { naming = p.e.uuid }.takeIf { p.sql != null }) {
                            haptics.confirm()
                            vm.unpin(p.e)
                            undo.offer(unpinned) { vm.putBack(p.e) }
                        }
                    }
                    Text(stringResource(if (github.on) R.string.analyse_backed_up else R.string.analyse_kept_here), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall, color = muted)
                }
            }
            item(key = "examples") {
                Column {
                    SectionTitle(stringResource(R.string.query_examples))
                    Entries(EXAMPLES) { (name, q) -> Entry(stringResource(name), q, { haptics.tick(); vm.place(q); onBack() }) }
                }
            }
        }
    }
    pins.firstOrNull { it.e.uuid == naming }?.e?.let { e ->
        NameSheet(stringResource(R.string.obd_rename), e.name, false, { naming = null }) { name, _ -> haptics.confirm(); vm.rename(e, name); naming = null }
    }
}

@Composable
private fun <T> Entries(list: List<T>, entry: @Composable (T) -> Unit) = RowGroup(inset = 0.dp) { for (x in list) entry(x) }

@Composable
private fun Entry(name: String?, sql: String, onClick: () -> Unit, onRename: (() -> Unit)? = null, onDelete: (() -> Unit)? = null) {
    var menu by remember { mutableStateOf(false) }
    val colours = sqlColours()
    Row(Modifier.rowTile(0.dp).clickable(role = Role.Button, onClick = onClick).heightIn(min = 72.dp).padding(start = 16.dp, end = if (onDelete == null) 16.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 12.dp).padding(end = 8.dp)) {
            if (name != null) Text(name, Modifier.padding(bottom = 2.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // On one line, without its comments, which would swallow the rest.
            val line = remember(sql) { SqlText.parts(sql).let { p -> sql.filterIndexed { i, c -> p[i] != SqlText.Part.COMMENT || c == '\n' } }.replace(Regex("\\s+"), " ").trim() }
            Text(remember(line, colours) { colours.of(line) }, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (onDelete == null) Chevron()
        else Box {
            IconButton(onClick = { menu = true }) { Icon(HejjeIcons.More, stringResource(R.string.analyse_more_of, name.orEmpty())) }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                if (onRename != null) DropdownMenuItem(text = { Text(stringResource(R.string.obd_rename)) }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text(stringResource(R.string.ask_unpin)) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}
