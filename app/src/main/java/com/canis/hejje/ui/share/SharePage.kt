package com.canis.hejje.ui.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import com.canis.hejje.R
import com.canis.hejje.domain.Formatter
import com.canis.hejje.ui.components.CardShape
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.MainButton
import com.canis.hejje.ui.components.RowGroup
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.Segments
import com.canis.hejje.ui.components.TonalButton
import com.canis.hejje.ui.settings.SwitchRow
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Hands a file made here to another app, through the app's own cache. */
internal suspend fun shareFile(context: Context, name: String, type: String, title: String, write: (java.io.OutputStream) -> Unit) {
    val uri = withContext(Dispatchers.IO) {
        val file = File(File(context.cacheDir, "shared").apply { mkdirs() }, name)
        file.outputStream().use(write)
        FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }
    val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(send, title))
}

/**
 * Taking a trip out of the app: as a report, a picture or the bare line, each seen before it goes. The maps are
 * always light; [card] and [report] come with private places cut out. [cut]: some of the drive is.
 */
@Composable
fun SharePage(card: ShareCard.Content?, report: suspend () -> TripReport.Content?, f: Formatter, file: String, cut: Boolean, onGpx: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val undo = LocalUndo.current
    var kind by rememberSaveable { mutableIntStateOf(PICTURE) }
    val shareTitle = stringResource(R.string.action_share)
    val saved = stringResource(R.string.detail_pdf_saved)
    val failed = stringResource(R.string.detail_edit_failed)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        HejjeTopBar(stringResource(R.string.share_trip), onBack)
        Segments(
            listOf(stringResource(R.string.share_pdf), stringResource(R.string.share_picture), stringResource(R.string.share_gpx)), kind,
            Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), icons = listOf(HejjeIcons.Doc, HejjeIcons.Map, HejjeIcons.Path),
        ) { kind = it }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(top = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (kind) {
                PICTURE -> {
                    var bySpeed by rememberSaveable { mutableStateOf(true) }
                    var names by rememberSaveable { mutableStateOf(true) }
                    var map by remember { mutableStateOf<Pair<Boolean, Bitmap?>?>(null) }
                    var picture by remember { mutableStateOf<Bitmap?>(null) }
                    LaunchedEffect(card, names) { if (card != null) { map = null; map = names to ShareCard.map(context, card.pieces, names) } }
                    LaunchedEffect(card, map, bySpeed) {
                        // The drive itself is there at once; the land comes in behind it.
                        if (card != null) picture = withContext(Dispatchers.Default) { ShareCard.render(context, card, map?.second, bySpeed) }
                    }
                    Preview(picture, ShareCard.WIDTH.toFloat() / ShareCard.HEIGHT, map == null, R.string.share_picture_description)
                    if (map != null && map?.second == null) Note(stringResource(R.string.share_no_map))
                    RowGroup {
                        SwitchRow(stringResource(R.string.settings_route_speed), null, bySpeed) { bySpeed = it }
                        SwitchRow(stringResource(R.string.share_names), stringResource(R.string.share_names_note), names) { names = it }
                    }
                    Note(stringResource(if (cut) R.string.share_note_cut else R.string.share_note))
                    val ready = picture
                    MainButton(onClick = { if (ready != null) scope.launch { runCatching { shareFile(context, "$file.png", "image/png", shareTitle) { ready.compress(Bitmap.CompressFormat.PNG, 100, it) } }.onFailure { undo.show(failed) } } }, Wide, enabled = ready != null && map != null) {
                        Icon(HejjeIcons.Share, null, Modifier.padding(end = 8.dp)); Text(stringResource(R.string.share_send_picture))
                    }
                }
                PDF -> {
                    var content by remember { mutableStateOf<TripReport.Content?>(null) }
                    var map by remember { mutableStateOf<Bitmap?>(null) }
                    var asked by remember { mutableStateOf(false) }
                    var page by remember { mutableStateOf<Bitmap?>(null) }
                    var target by remember { mutableStateOf<android.net.Uri?>(null) }
                    LaunchedEffect(Unit) {
                        val c = report() ?: return@LaunchedEffect
                        content = c
                        map = TripReport.map(context, c)
                        asked = true
                    }
                    var graphs by rememberSaveable { mutableStateOf(true) }
                    var roads by rememberSaveable { mutableStateOf(true) }
                    var car by rememberSaveable { mutableStateOf(true) }
                    val parts = TripReport.Parts(graphs, roads, car)
                    LaunchedEffect(content, map, graphs, roads, car) {
                        val c = content ?: return@LaunchedEffect
                        page = withContext(Dispatchers.Default) {
                            createBitmap(TripReport.WIDTH * 2, TripReport.HEIGHT * 2).also { b -> TripReport.draw(context, c, f, map, only = 1, parts = parts) { Canvas(b).apply { scale(2f, 2f) } } }
                        }
                    }
                    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { target = it }
                    // Also when the phone closed the page meanwhile: the file is written once everything is there again.
                    LaunchedEffect(target, asked) {
                        val uri = target?.takeIf { asked } ?: return@LaunchedEffect
                        val c = content ?: return@LaunchedEffect
                        val ok = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { TripReport.write(context, c, f, it, map, parts) } }.isSuccess }
                        target = null
                        undo.show(if (ok) saved else failed)
                    }
                    Preview(page, TripReport.WIDTH.toFloat() / TripReport.HEIGHT, !asked, R.string.share_pdf_description)
                    if (asked && map == null) Note(stringResource(R.string.share_no_map))
                    SectionTitle(stringResource(R.string.share_in_pdf), Modifier.padding(horizontal = ScreenPadding))
                    RowGroup {
                        SwitchRow(stringResource(R.string.share_part_graphs), null, graphs) { graphs = it }
                        if (content?.roads?.isNotEmpty() == true) SwitchRow(stringResource(R.string.road_title), null, roads) { roads = it }
                        if (content?.obd != null) SwitchRow(stringResource(R.string.share_part_car), stringResource(R.string.share_part_car_note), car) { car = it }
                    }
                    Note(stringResource(if (cut) R.string.share_pdf_note_cut else R.string.share_pdf_note))
                    MainButton(onClick = { save.launch("$file.pdf") }, Wide, enabled = asked) { Icon(HejjeIcons.Download, null, Modifier.padding(end = 8.dp)); Text(stringResource(R.string.share_save_pdf)) }
                    TonalButton(onClick = {
                        val c = content
                        if (c != null) scope.launch { runCatching { shareFile(context, "$file.pdf", "application/pdf", shareTitle) { TripReport.write(context, c, f, it, map, parts) } }.onFailure { undo.show(failed) } }
                    }, Wide, enabled = asked) { Icon(HejjeIcons.Share, null, Modifier.padding(end = 8.dp)); Text(stringResource(R.string.share_send_pdf)) }
                }
                else -> {
                    Text(stringResource(R.string.share_gpx_about), Modifier.padding(horizontal = ScreenPadding), style = MaterialTheme.typography.bodyLarge)
                    if (cut) Note(stringResource(R.string.share_gpx_cut))
                    MainButton(onClick = onGpx, Wide) { Icon(HejjeIcons.Download, null, Modifier.padding(end = 8.dp)); Text(stringResource(R.string.share_save_gpx)) }
                }
            }
        }
    }
}

private const val PDF = 0
private const val PICTURE = 1
private val Wide = Modifier.padding(horizontal = ScreenPadding).fillMaxWidth()

@Composable
private fun Note(text: String) = Text(text, Modifier.padding(horizontal = ScreenPadding), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** What will go out, as it will look; [waiting]: its map is still coming. */
@Composable
private fun Preview(picture: Bitmap?, ratio: Float, waiting: Boolean, description: Int) {
    val text = stringResource(description)
    val shape = CardShape
    Box(
        Modifier.padding(horizontal = ScreenPadding).fillMaxWidth().aspectRatio(ratio).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape).semantics { contentDescription = text },
    ) {
        if (picture != null) Image(remember(picture) { picture.asImageBitmap() }, null, Modifier.fillMaxSize())
        if (waiting) Row(
            Modifier.align(Alignment.Center).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CircularProgressIndicator(Modifier.heightIn(max = 18.dp).aspectRatio(1f), strokeWidth = 2.dp)
            Text(stringResource(R.string.share_map_coming), style = MaterialTheme.typography.labelLarge)
        }
    }
}
