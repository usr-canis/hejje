package com.canis.hejje.ui.analyse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.domain.SqlText
import com.canis.hejje.ui.components.Field
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SheetTitle
import com.canis.hejje.ui.theme.LocalPalette

/** Every table and column a query can read: what it holds, its unit and what it is joined by. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchemaSheet(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val mono = monoStyle()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = LocalPalette.current.accentText
    var find by rememberSaveable { mutableStateOf("") }
    val list = LocalResources.current.getStringArray(R.array.query_columns)
    val words = remember(list) { list.associate { it.substringBefore('=') to it.substringAfter('=') } }
    val f = find.trim().lowercase()
    fun about(table: String, column: String) = words["$table.$column"] ?: words[column].orEmpty()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxHeight()) {
            SheetTitle(stringResource(R.string.query_schema), stringResource(R.string.query_schema_text))
            Field(
                find, { find = it }, Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), singleLine = true, placeholder = { Text(stringResource(R.string.query_schema_find)) },
                leadingIcon = { Icon(HejjeIcons.Search, null) },
            )
            LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                var any = false
                SqlText.TABLES.forEach { table ->
                    val whole = f.isEmpty() || f in table.name
                    val columns = if (whole) table.columns else table.columns.filter { f in it || f in about(table.name, it).lowercase() }
                    if (columns.isEmpty()) return@forEach
                    any = true
                    item(key = table.name) {
                        Column(Modifier.fillMaxWidth().clickable { onPick(table.name) }.padding(horizontal = ScreenPadding).padding(top = 28.dp, bottom = 8.dp)) {
                            Text(table.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace), color = accent)
                            Text(words[table.name].orEmpty(), style = MaterialTheme.typography.bodyMedium, color = muted)
                            if ("trip_id" in table.columns) Text("${table.name}.trip_id = trips.id", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = muted)
                        }
                    }
                    items(columns, key = { table.name + "." + it }) { c ->
                        HorizontalDivider(Modifier.padding(start = ScreenPadding), color = MaterialTheme.colorScheme.outlineVariant)
                        Row(Modifier.fillMaxWidth().clickable { onPick(c) }.heightIn(min = 48.dp).padding(horizontal = ScreenPadding, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(0.46f).padding(end = 12.dp)) {
                                Text(c, style = mono)
                                Text(stringResource(if (c in SqlText.WORDY) R.string.query_type_text else R.string.query_type_number) + SqlText.unit(c)?.let { "  ·  $it" }.orEmpty(), style = MaterialTheme.typography.bodySmall, color = muted)
                            }
                            Text(about(table.name, c), Modifier.weight(0.54f), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if (!any) item(key = "none") { Text(stringResource(R.string.query_schema_none), Modifier.padding(ScreenPadding), style = MaterialTheme.typography.bodyLarge, color = muted) }
            }
        }
    }
}
