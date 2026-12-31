package com.canis.hejje.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.data.BackupFrequency
import com.canis.hejje.data.GithubBackup
import com.canis.hejje.data.GithubError
import com.canis.hejje.data.Kept
import com.canis.hejje.data.NotWhole
import com.canis.hejje.data.PullFrequency
import com.canis.hejje.data.UnsafeError
import com.canis.hejje.domain.TripJoin
import com.canis.hejje.ui.components.Field
import com.canis.hejje.ui.components.HejjeCard
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.ListRow
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.MainButton
import com.canis.hejje.ui.components.PageHead
import com.canis.hejje.ui.components.RowGroup
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.TonalButton
import com.canis.hejje.ui.rememberFormatter
import java.io.IOException
import kotlinx.coroutines.launch

/**
 * The backup to a private GitHub repository, in git's words: push, pull, sync and the commits made.
 * Once connected, the repository, the token (kept encrypted on the phone, never shown again) and
 * Wi-Fi only fold into one row.
 */
@Composable
fun GithubBackupScreen(onBack: () -> Unit) {
    val container = LocalContainer.current
    val github = container.github
    val config by github.config.collectAsStateWithLifecycle()
    val status by github.status.collectAsStateWithLifecycle()
    val pending by github.pending.collectAsStateWithLifecycle()
    val toPush by remember { github.toPush }.collectAsStateWithLifecycle(0)
    val settings by container.settings.data.collectAsStateWithLifecycle()
    val f = rememberFormatter(settings.miles)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var repo by rememberSaveable { mutableStateOf(config.repo) }
    var token by remember { mutableStateOf("") }
    var wifiOnly by rememberSaveable { mutableStateOf(config.wifiOnly) }
    var open by rememberSaveable { mutableStateOf(!config.on) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var pickFrequency by remember { mutableStateOf(false) }
    var pickPull by remember { mutableStateOf(false) }
    val synced by remember { github.sync?.state ?: kotlinx.coroutines.flow.MutableStateFlow(com.canis.hejje.data.PhoneSync.State()) }.collectAsStateWithLifecycle()
    var ready by remember { mutableStateOf(0) }
    val reasons = mapOf(
        GithubBackup.Reason.BAD_TOKEN to stringResource(R.string.github_bad_token),
        GithubBackup.Reason.NOT_FOUND to stringResource(R.string.github_not_found),
        GithubBackup.Reason.NO_WRITE to stringResource(R.string.github_no_write),
        GithubBackup.Reason.PUBLIC to stringResource(R.string.github_public),
        GithubBackup.Reason.BAD_REPO to stringResource(R.string.github_bad_repo),
        GithubBackup.Reason.NETWORK to stringResource(R.string.github_network),
        GithubBackup.Reason.NO_VAULT to stringResource(R.string.github_no_vault),
    )
    val frequencies = listOf(BackupFrequency.AFTER_TRIP, BackupFrequency.DAILY, BackupFrequency.WEEKLY, BackupFrequency.MONTHLY, BackupFrequency.MANUAL)
        .map { it to stringResource(frequencyLabel(it)) }
    val pulls = listOf(PullFrequency.DAILY, PullFrequency.WEEKLY, PullFrequency.MONTHLY, PullFrequency.OFF).map { it to stringResource(pullLabel(it)) }
    val res = LocalResources.current
    val okText = stringResource(R.string.github_connected, repo)
    val upToDate = stringResource(R.string.github_up_to_date)
    val restoredText = stringResource(R.string.github_restored)
    val merged = stringResource(R.string.github_merged)
    val nothingNew = stringResource(R.string.github_restore_nothing)
    val notWhole = stringResource(R.string.github_restore_failed)
    LaunchedEffect(config.on) { if (config.on) github.look() }

    fun run(failed: Int, work: suspend () -> GithubBackup.Synced) {
        busy = true
        result = null
        scope.launch {
            result = try {
                val s = work()
                if (s.left > 0) github.scheduleNext(both = s.leftToPull > 0)
                val sent = s.added + s.changed + s.removed
                listOfNotNull(
                    if (s.pulled > 0) res.getQuantityString(R.plurals.github_pulled, s.pulled, s.pulled) else null,
                    if (s.pushed > 0) res.getQuantityString(R.plurals.github_pushed, s.pushed, s.pushed) else null,
                    if (s.merged > 0) "$merged." else null,
                ).joinToString(" ").ifEmpty { if (sent == 0 && s.left == 0) "$upToDate." else null }
            } catch (e: IOException) {
                val code = failReason(if ((e as? UnsafeError)?.reason == GithubBackup.Reason.PAUSED) GithubBackup.Reason.PAUSED.name else github.status.value.message)
                res.getString(failed, res.getString(code.first)) + ". " + res.getString(code.second)
            }
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        HejjeTopBar("", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
                .padding(horizontal = ScreenPadding).padding(bottom = 32.dp),
        ) {
            PageHead(stringResource(R.string.github_title), HejjeIcons.Cloud, if (config.on) config.repo else null, inset = 0.dp)
            if (open || !config.on) {
                Text(stringResource(R.string.github_intro), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
                HejjeCard(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    Text(stringResource(R.string.github_steps), style = MaterialTheme.typography.bodyMedium)
                }
            }
            SectionTitle(stringResource(R.string.github_where))
            if (config.on && !open) {
                val expired = !status.ok && status.message == GithubBackup.Reason.BAD_TOKEN.name
                RowGroup(inset = 0.dp) { SettingRow(
                    config.repo, stringResource(if (expired) R.string.github_row_token else if (config.wifiOnly) R.string.github_row_wifi else R.string.github_row),
                    chevron = true, inset = 0.dp, icon = HejjeIcons.Lock,
                ) { open = true } }
            } else {
                Field(
                    repo, { repo = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.github_repo)) }, placeholder = { Text("you/hejje-backup") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                Field(
                    token, { token = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
                    label = { Text(stringResource(R.string.github_token)) },
                    placeholder = { Text(if (config.hasToken) stringResource(R.string.github_token_saved) else "github_pat_…") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                RowGroup(Modifier.padding(vertical = 16.dp), inset = 0.dp) { SwitchRow(stringResource(R.string.github_wifi_only), null, wifiOnly) { wifiOnly = it } }
                MainButton(
                    enabled = !busy && repo.isNotBlank() && (token.isNotBlank() || config.hasToken),
                    onClick = {
                        val failed = github.save(repo, wifiOnly, token.ifBlank { null })
                        token = ""
                        repo = github.normalize(repo)
                        if (failed != null) { result = reasons[failed]; return@MainButton }
                        busy = true
                        scope.launch {
                            val check = github.test()
                            result = when (check) {
                                is GithubBackup.Check.Ok -> okText.also { github.schedule(0); open = false }
                                is GithubBackup.Check.Failed -> reasons[check.reason]
                            }
                            busy = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.github_save)) }
                if (!config.on) {
                    if (busy) CircularProgressIndicator(Modifier.padding(top = 16.dp).align(Alignment.CenterHorizontally))
                    result?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 16.dp)) }
                }
            }

            if (config.on) {
                SectionTitle(stringResource(R.string.github_backup))
                val left = status.message.takeIf { it.startsWith(GithubBackup.Reason.PARTIAL.name + ":") }?.substringAfter(':')?.toIntOrNull()
                val asked = pending.count > 0 || pending.out > 0
                val failure = if (status.ok) null else failReason(status.message)
                val counts = listOfNotNull(
                    if (toPush > 0) pluralStringResource(R.plurals.github_to_push, toPush, toPush) else null,
                    if (status.toPull > 0) pluralStringResource(R.plurals.github_to_pull, status.toPull, status.toPull) else null,
                ).joinToString(" · ")
                val now = System.currentTimeMillis()
                fun at(t: Long) = if (java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).toLocalDate() == java.time.LocalDate.now()) f.time(t) else f.relative(t, now)
                Text(
                    when {
                        busy -> stringResource(R.string.github_syncing)
                        failure != null -> stringResource(R.string.github_push_failed, stringResource(failure.first))
                        asked -> stringResource(R.string.github_waiting)
                        left != null && status.trips > 0 -> stringResource(R.string.github_part, (status.trips - toPush).coerceAtLeast(0), status.trips)
                        counts.isNotEmpty() -> counts
                        status.at == 0L -> stringResource(R.string.github_never)
                        else -> stringResource(R.string.github_up_to_date)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = if (failure != null && !busy) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                val below = when {
                    failure != null -> listOfNotNull(
                        if (toPush > 0) pluralStringResource(R.plurals.github_safe_here, toPush, toPush) else null, stringResource(failure.second),
                    ).joinToString(" ")
                    left != null -> ((left + GithubBackup.MAX_PER_RUN - 1) / GithubBackup.MAX_PER_RUN).let { pluralStringResource(R.plurals.github_part_left, it, it) }
                    else -> listOfNotNull(
                        if (status.pushed > 0) stringResource(R.string.github_last_push, at(status.pushed)) else null,
                        if (status.pulled > 0) stringResource(R.string.github_last_pull, at(status.pulled)) else null,
                        if (synced.verified > 0) stringResource(R.string.github_verified, at(synced.verified)) else null,
                    ).joinToString(" · ")
                }
                if (below.isNotEmpty()) Text(below, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (left != null && status.trips > 0) {
                    LinearProgressIndicator(
                        progress = { (status.trips - toPush).coerceAtLeast(0) / status.trips.toFloat() }, Modifier.fillMaxWidth().padding(top = 16.dp), drawStopIndicator = {},
                    )
                }
                val told = listOfNotNull(
                    result, if (synced.twins > 0) pluralStringResource(R.plurals.github_twins, synced.twins, synced.twins) else null, if (synced.unreadable > 0) pluralStringResource(R.plurals.github_unreadable, synced.unreadable, synced.unreadable) else null, if (status.damaged > 0) pluralStringResource(R.plurals.github_damaged, status.damaged, status.damaged) else null,
                )
                if (told.isNotEmpty() || status.kept.isNotEmpty()) {
                    HejjeCard(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                        told.forEachIndexed { i, text -> Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = if (i == 0) 0.dp else 8.dp)) }
                        if (status.kept.isNotEmpty()) {
                            Text(merged, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = if (told.isEmpty()) 0.dp else 8.dp))
                            status.kept.take(5).forEach { Text(keptText(it), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) }
                            TonalButton(onClick = { github.seenKept() }, modifier = Modifier.padding(top = 16.dp)) { Text(stringResource(R.string.github_got_it)) }
                        }
                    }
                }
                if (pending.count > 0) {
                    val names = (pending.trips.values + pending.zones.values + pending.roads.values + pending.sightings.values + pending.views.values + pending.moments.values).filter { it.isNotBlank() }
                    Question(
                        stringResource(R.string.github_pending_title), pluralStringResource(R.plurals.github_pending_text, pending.count, pending.count),
                        names.take(3).joinToString(" · ") + if (names.size > 3) " …" else "", !busy,
                        stringResource(R.string.github_pending_delete), { busy = true; scope.launch { github.confirmDeletes(); busy = false } },
                        stringResource(R.string.github_pending_keep), { busy = true; scope.launch { github.keepDeleted(); busy = false } },
                    )
                }
                if (pending.out > 0) {
                    Question(
                        stringResource(R.string.github_out_title), pluralStringResource(R.plurals.github_out_text, pending.out, pending.out), "", !busy,
                        stringResource(R.string.github_out_delete), { github.deleteThere() },
                        stringResource(R.string.github_out_back), { busy = true; scope.launch { github.bringBack(); busy = false } },
                    )
                }
                MainButton(enabled = !busy, onClick = { run(R.string.github_sync_failed) { github.syncBoth() } }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    Text(stringResource(R.string.github_sync_now))
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Action(stringResource(R.string.github_push), stringResource(R.string.github_push_what), !busy) { run(R.string.github_push_failed) { github.sync() } }
                    Action(stringResource(R.string.github_pull), stringResource(R.string.github_pull_what), !busy) { run(R.string.github_pull_failed) { github.pull() } }
                }
                Small(stringResource(R.string.github_sync_what), Modifier.padding(top = 8.dp))

                SectionTitle(stringResource(R.string.github_auto))
                RowGroup(inset = 0.dp) {
                    SettingRow(stringResource(R.string.github_push), stringResource(frequencyLabel(config.frequency)), inset = 0.dp, icon = HejjeIcons.Upload) { pickFrequency = true }
                    SettingRow(stringResource(R.string.github_pull), stringResource(pullLabel(config.pull)), inset = 0.dp, icon = HejjeIcons.Download) { pickPull = true }
                }

                SectionTitle(stringResource(R.string.github_history))
                RowGroup(inset = 0.dp) {
                    for (c in status.history) {
                        val time = f.relative(c.at, now)
                        ListRow(c.message, if (c.here) stringResource(R.string.github_history_here, time) else if (c.device.isEmpty()) time else "$time · ${c.device}", inset = 0.dp)
                    }
                    SettingRow(stringResource(R.string.github_history_all), chevron = true, inset = 0.dp) {
                        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, "https://github.com/${config.repo}/commits".toUri())) }
                    }
                }
                TonalButton(enabled = !busy, modifier = Modifier.padding(top = 16.dp), onClick = {
                    busy = true
                    scope.launch {
                        result = try {
                            if (github.sync != null) {
                                ready = github.restoreApart()
                                if (ready == 0 && !github.sync.restoreWaits) nothingNew else null
                            } else github.restore().let { r -> String.format(restoredText, r.added, r.duplicates) }
                        } catch (e: GithubError) {
                            reasons[if (e.code == 401) GithubBackup.Reason.BAD_TOKEN else GithubBackup.Reason.NOT_FOUND]
                        } catch (e: UnsafeError) {
                            failReason(e.reason.name).let { res.getString(it.first).replaceFirstChar(Char::uppercase) + ". " + res.getString(it.second) }
                        } catch (_: NotWhole) {
                            notWhole
                        } catch (_: IOException) {
                            reasons[GithubBackup.Reason.NETWORK]
                        }
                        busy = false
                    }
                }) { Text(stringResource(R.string.github_restore)) }
                // Places and the like may come back alone. What waits is said also when this page is opened again.
                val waits = remember(busy) { github.sync?.restoreWaits == true }
                if (!waits && !busy && remember(busy) { github.sync?.restoreDropped == true }) {
                    Text(stringResource(R.string.github_restore_dropped), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 16.dp))
                }
                if (ready > 0 || waits) {
                    Text(if (ready > 0) pluralStringResource(R.plurals.github_restore_ready, ready, ready) else stringResource(R.string.github_restore_ready_other), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 16.dp))
                    MainButton({ com.canis.hejje.ui.restart(context) }, Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.github_restore_open)) }
                }
                TextButton(
                    onClick = { github.turnOff(); repo = ""; result = null; open = true }, modifier = Modifier.padding(top = 8.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                ) { Text(stringResource(R.string.github_off)) }
            }
            if (pickFrequency) {
                ChoiceDialog(
                    stringResource(R.string.github_push), frequencies, config.frequency,
                    onSelect = { github.setFrequency(it) }, onDismiss = { pickFrequency = false },
                )
            }
            if (pickPull) {
                ChoiceDialog(
                    stringResource(R.string.github_pull), pulls, config.pull,
                    onSelect = { github.setPull(it) }, onDismiss = { pickPull = false },
                )
            }
        }
    }
}

/** What failed, and what happens next. */
internal fun failReason(code: String): Pair<Int, Int> = when (runCatching { GithubBackup.Reason.valueOf(code) }.getOrNull()) {
    GithubBackup.Reason.BAD_TOKEN -> R.string.github_fail_token to R.string.github_help_token
    GithubBackup.Reason.PUBLIC -> R.string.github_fail_public to R.string.github_help_public
    GithubBackup.Reason.NOT_FOUND, GithubBackup.Reason.NO_WRITE, GithubBackup.Reason.BAD_REPO -> R.string.github_fail_repo to R.string.github_help_repo
    GithubBackup.Reason.RATE_LIMIT -> R.string.github_fail_limit to R.string.github_help_limit
    GithubBackup.Reason.NO_COPY -> R.string.github_fail_copy to R.string.github_help_copy
    GithubBackup.Reason.LIST -> R.string.github_fail_list to R.string.github_help_list
    GithubBackup.Reason.NEWER -> R.string.github_fail_newer to R.string.github_help_newer
    GithubBackup.Reason.NO_SPACE -> R.string.github_fail_space to R.string.github_help_space
    GithubBackup.Reason.PAUSED -> R.string.github_fail_paused to R.string.github_help_paused
    GithubBackup.Reason.BROKEN -> R.string.github_fail_broken to R.string.github_help_broken
    else -> R.string.github_fail_network to R.string.github_help_network
}

@Composable
private fun keptText(k: Kept): String {
    val name = k.name.ifBlank { stringResource(R.string.github_a_trip) }
    val part = when (k.part) {
        TripJoin.Part.DRIVE -> R.string.github_part_drive
        TripJoin.Part.NOTE -> R.string.github_part_note
        TripJoin.Part.VEHICLE -> R.string.github_part_vehicle
        null -> null
    }
    return stringResource(
        if (k.mine) R.string.github_kept_mine else R.string.github_kept_theirs,
        if (part == null) name else stringResource(R.string.github_kept_trip, name, stringResource(part)),
    )
}

@Composable
private fun Small(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** A button with one line below it that says what it does. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.Action(title: String, what: String, enabled: Boolean, onClick: () -> Unit) {
    Column(Modifier.weight(1f)) {
        TonalButton(onClick, Modifier.fillMaxWidth(), enabled = enabled) { Text(title) }
        Small(what, Modifier.padding(top = 4.dp))
    }
}

/** Something only the person can decide: about deleting, so in plain words. */
@Composable
private fun Question(title: String, text: String, names: String, enabled: Boolean, yes: String, onYes: () -> Unit, no: String, onNo: () -> Unit) {
    Column(Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(20.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
        if (names.isNotBlank()) Small(names, Modifier.padding(top = 4.dp))
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MainButton(onYes, enabled = enabled) { Text(yes) }
            TonalButton(onNo, enabled = enabled) { Text(no) }
        }
    }
}

private fun frequencyLabel(f: BackupFrequency) = when (f) {
    BackupFrequency.AFTER_TRIP -> R.string.backup_after_trip
    BackupFrequency.DAILY -> R.string.backup_daily
    BackupFrequency.WEEKLY -> R.string.backup_weekly
    BackupFrequency.MONTHLY -> R.string.backup_monthly
    BackupFrequency.MANUAL -> R.string.backup_manual
}

private fun pullLabel(f: PullFrequency) = when (f) {
    PullFrequency.DAILY -> R.string.backup_daily
    PullFrequency.WEEKLY -> R.string.backup_weekly
    PullFrequency.MONTHLY -> R.string.backup_monthly
    PullFrequency.OFF -> R.string.backup_manual
}
