package com.canis.hejje.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.data.DbHealth
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Insights
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.ListRow
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.PageHead
import com.canis.hejje.ui.components.RowGroup
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.TonalButton
import com.canis.hejje.ui.detail.Headline
import com.canis.hejje.ui.rememberFormatter
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/** How the copies outside this device stand, as far as Hejje knows without asking them. */
class Copies(
    val github: Boolean, /** When GitHub was last seen to have everything; 0: never. */ val verified: Long, val waiting: Int,
    val folder: Boolean, val folderAt: Long, val folderFailed: Boolean,
) {
    val attention: Int get() = listOf(github && (verified == 0L || waiting > 0), folder && folderFailed).count { it }
}

/** Reads all trips when it is opened, and says what it found: also what is not known. */
@Composable
fun DbHealthScreen(onBack: () -> Unit) {
    val container = LocalContainer.current
    val s by container.settings.data.collectAsStateWithLifecycle()
    val github by container.github.config.collectAsStateWithLifecycle()
    val sync by remember { container.github.sync?.state ?: MutableStateFlow(com.canis.hejje.data.PhoneSync.State()) }.collectAsStateWithLifecycle()
    var turn by remember { mutableIntStateOf(0) }
    var report by remember { mutableStateOf<DbHealth.Report?>(null) }
    var at by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val driving = remember(turn) { container.controller.isRecording }
    LaunchedEffect(turn) {
        report = null
        if (github.on) withContext(Dispatchers.IO) { runCatching { container.github.sync?.refresh() } }
        if (!driving) report = container.dbHealth.check { i, n -> at = i to n }
    }
    val copies = Copies(github.on, sync.verified, sync.waiting, s.backupUri != null, s.lastBackup, s.backupFailed)
    DbHealthPage(report, copies, rememberFormatter(s.miles), driving, at, onBack) { turn++ }
}

@Composable
internal fun DbHealthPage(r: DbHealth.Report?, c: Copies, f: Formatter, driving: Boolean, at: Pair<Int, Int>?, onBack: () -> Unit, onAgain: () -> Unit) {
    val now = System.currentTimeMillis()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize()) {
        HejjeTopBar("", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 32.dp)) {
            if (r == null) {
                item {
                    PageHead(stringResource(R.string.db_title), HejjeIcons.Heart, inset = 0.dp)
                    if (driving) Text(stringResource(R.string.db_driving), style = MaterialTheme.typography.bodyLarge)
                    else Headline(stringResource(R.string.db_checking), at?.let { stringResource(R.string.db_checking_trip, it.first + 1, it.second) }.orEmpty())
                }
                if (driving) item { Again(onAgain) }
                return@LazyColumn
            }
            item {
                val n = r.attention + c.attention
                PageHead(stringResource(R.string.db_title), HejjeIcons.Heart, inset = 0.dp)
                StateCard(
                    n == 0, if (n == 0) stringResource(R.string.db_fine) else pluralStringResource(R.plurals.db_attention, n, n),
                    stringResource(R.string.db_checked, f.relative(r.at, now), ((r.tookMs + 999) / 1000).toInt()),
                )
            }
            item {
                SectionTitle(stringResource(R.string.db_here))
                RowGroup(inset = 0.dp) {
                Line(r.damage == null, R.string.db_file, stringResource(if (r.damage == null) R.string.db_file_ok else R.string.db_file_bad))
                val trips = r.trips ?: 0
                val fine = trips - r.badTrips.size
                Line(
                    if (r.trips == 0) null else r.trips != null && r.badTrips.isEmpty(), R.string.db_trips,
                    when {
                        r.trips == null -> stringResource(R.string.db_unknown)
                        r.trips == 0 -> stringResource(R.string.db_trips_none)
                        r.badTrips.isEmpty() -> stringResource(R.string.db_trips_ok, fine, trips)
                        else -> stringResource(R.string.db_trips_bad, fine, trips, names(r.badTrips, f)) +
                            r.badTrips.count { it.onGithub }.let { if (it > 0) " " + stringResource(R.string.db_trips_github, it) else "" }
                    },
                )
                if (trips > 0) Line(
                    if (r.badRecordings.isNotEmpty()) false else if (r.withRecording > 0) true else null, R.string.db_recordings,
                    listOfNotNull(
                        stringResource(R.string.db_recordings_bad, names(r.badRecordings, f)).takeIf { r.badRecordings.isNotEmpty() },
                        stringResource(R.string.db_recordings_ok, r.withRecording).takeIf { r.withRecording > 0 },
                        stringResource(R.string.db_recordings_without, r.withoutRecording).takeIf { r.withoutRecording > 0 },
                    ).joinToString(". "),
                )
                Line(r.loose == 0, R.string.db_links, when (r.loose) { null -> stringResource(R.string.db_unknown); 0 -> stringResource(R.string.db_links_ok); else -> stringResource(R.string.db_links_bad, r.loose) })
                Line(if (r.upgradedAt != null) true else null, R.string.db_upgrade, r.upgradedAt?.let { stringResource(R.string.db_upgrade_ok, f.relative(it, now)) } ?: stringResource(R.string.db_upgrade_none))
                }
            }
            item {
                SectionTitle(stringResource(R.string.db_copies))
                RowGroup(inset = 0.dp) {
                if (!c.github && !c.folder && (r.trips ?: 0) > 0) Line(null, R.string.db_alone, stringResource(R.string.db_alone_note))
                Line(
                    if (!c.github) null else c.verified > 0 && c.waiting == 0, R.string.db_github,
                    when {
                        !c.github -> stringResource(R.string.db_off)
                        c.verified == 0L -> stringResource(R.string.db_github_never)
                        c.waiting > 0 -> pluralStringResource(R.plurals.db_github_waiting, c.waiting, c.waiting, f.relative(c.verified, now))
                        else -> stringResource(R.string.db_github_ok, f.relative(c.verified, now))
                    },
                )
                // Never a tick: nobody has looked into the file since it was written.
                Line(
                    if (c.folder && c.folderFailed) false else null, R.string.db_folder,
                    when {
                        !c.folder -> stringResource(R.string.db_off)
                        c.folderFailed -> stringResource(R.string.db_folder_failed)
                        c.folderAt == 0L -> stringResource(R.string.db_folder_never)
                        else -> stringResource(R.string.db_folder_ok, f.relative(c.folderAt, now))
                    },
                )
                }
            }
            item {
                SectionTitle(stringResource(R.string.db_not_checked))
                Text(stringResource(R.string.db_not_checked_note), style = MaterialTheme.typography.bodyMedium, color = muted)
                Again(onAgain)
            }
        }
    }
}

@Composable
private fun Again(onAgain: () -> Unit) = TonalButton(onClick = onAgain, modifier = Modifier.padding(top = 16.dp).fillMaxWidth()) { Text(stringResource(R.string.db_again)) }

/** The first few by their day and time, for one to find them. */
@Composable
private fun names(bad: List<DbHealth.Bad>, f: Formatter): String {
    val zone = ZoneId.systemDefault()
    val shown = bad.sortedByDescending { it.start }.take(3).joinToString("; ") { f.dayLabel(Insights.dayOf(it.start, zone), LocalDate.now(zone)) + ", " + f.time(it.start) }
    return if (bad.size > 3) shown + " " + stringResource(R.string.wild_and_more, bad.size - 3) else shown
}

/** [ok] null: neither good nor bad, only so. */
@Composable
private fun Line(ok: Boolean?, title: Int, text: String) = ListRow(stringResource(title), text, { StateMark(ok) }, inset = 0.dp)
