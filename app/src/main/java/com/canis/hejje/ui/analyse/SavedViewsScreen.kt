package com.canis.hejje.ui.analyse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import com.canis.hejje.data.db.SavedViewEntity
import com.canis.hejje.domain.AnalyseView
import com.canis.hejje.domain.Measure
import com.canis.hejje.domain.Only
import com.canis.hejje.domain.Pick
import com.canis.hejje.domain.SavedView
import com.canis.hejje.domain.Split
import com.canis.hejje.domain.Way
import com.canis.hejje.ui.components.HejjeCard
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.rememberHaptics
import java.time.LocalDate

/** To start from: each a view like any other. */
internal val READY = listOf(
    R.string.analyse_ready_traffic to AnalyseView(listOf(Pick(Measure.MOVING, Way.AVERAGE), Pick(Measure.STANDING, Way.AVERAGE), Pick(Measure.AVERAGE_SPEED, Way.AVERAGE)), split = Split.WEEKDAY, only = Only(days = listOf(1, 2, 3, 4, 5))),
    R.string.analyse_ready_places to AnalyseView(listOf(Pick(Measure.TRIPS, Way.TOTAL), Pick(Measure.DISTANCE, Way.TOTAL)), split = Split.PLACE),
    R.string.analyse_ready_engine to AnalyseView(listOf(Pick(Measure.COOLANT, Way.AVERAGE), Pick(Measure.WARM_UP, Way.AVERAGE), Pick(Measure.BATTERY, Way.AVERAGE)), split = Split.WEEK),
)

@Composable
fun SavedViewsScreen(vm: AnalyseViewModel, onBack: () -> Unit, onView: () -> Unit, onQuery: () -> Unit) {
    val saved by vm.saved.collectAsStateWithLifecycle()
    val container = LocalContainer.current
    val settings by container.settings.data.collectAsStateWithLifecycle()
    val github by container.github.config.collectAsStateWithLifecycle()
    val t = rememberAnalyseText(settings.miles)
    val haptics = rememberHaptics()
    val undo = LocalUndo.current
    val today = LocalDate.now()
    var naming by rememberSaveable { mutableStateOf<String?>(null) }
    val deleted = stringResource(R.string.analyse_deleted)
    val newer = stringResource(R.string.analyse_newer)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize()) {
        HejjeTopBar(stringResource(R.string.analyse_saved), onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 48.dp)) {
            item(key = "saved") {
                if (saved.isEmpty()) Text(stringResource(R.string.analyse_saved_none), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge, color = muted)
                else HejjeCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    saved.forEachIndexed { i, e ->
                        val view = remember(e) { if (e.kind == SavedView.VIEW) SavedView.decode(e.body) else null }
                        val known = view != null || e.kind == SavedView.QUERY
                        if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        Entry(
                            e.name, view?.let { t.about(it, today) } ?: if (known) e.body.replace(Regex("\\s+"), " ").trim() else newer, code = e.kind == SavedView.QUERY,
                            onClick = { haptics.tick(); if (known && vm.open(e)) { if (view != null) onView() else onQuery() } else undo.show(newer) },
                            onRename = { naming = e.uuid }.takeIf { known },
                        ) {
                            haptics.confirm()
                            vm.delete(e)
                            undo.offer(deleted) { vm.putBack(e) }
                        }
                    }
                }
            }
            item(key = "ready") {
                Column {
                    SectionTitle(stringResource(R.string.analyse_ready))
                    HejjeCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                        READY.forEachIndexed { i, (name, v) ->
                            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                            Entry(stringResource(name), t.about(v, today), code = false, onClick = { haptics.tick(); vm.openReady(v); onView() }, onRename = null, onDelete = null)
                        }
                    }
                    Text(
                        stringResource(if (github.on) R.string.analyse_backed_up else R.string.analyse_kept_here), Modifier.padding(top = 16.dp),
                        style = MaterialTheme.typography.bodySmall, color = muted,
                    )
                }
            }
        }
    }
    saved.firstOrNull { it.uuid == naming }?.let { e: SavedViewEntity ->
        NameSheet(stringResource(R.string.obd_rename), e.name, false, { naming = null }) { name, _ -> haptics.confirm(); vm.rename(e, name); naming = null }
    }
}

@Composable
private fun Entry(name: String, about: String, code: Boolean, onClick: () -> Unit, onRename: (() -> Unit)?, onDelete: (() -> Unit)?) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(start = 16.dp, end = if (onDelete == null) 16.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 12.dp).padding(end = 8.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                about, style = if (code) MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        if (onDelete == null) Icon(HejjeIcons.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        else Box {
            IconButton(onClick = { menu = true }) { Icon(HejjeIcons.More, stringResource(R.string.analyse_more_of, name)) }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                if (onRename != null) DropdownMenuItem(text = { Text(stringResource(R.string.obd_rename)) }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text(stringResource(R.string.action_delete)) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}
