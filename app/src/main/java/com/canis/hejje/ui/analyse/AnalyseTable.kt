package com.canis.hejje.ui.analyse

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.canis.hejje.ui.components.ScreenPadding

/** Column widths that fit what is in them, so that every row lines up without laying out all of them. */
@Composable
fun columnWidths(columns: List<List<String>>, style: TextStyle, most: Dp): List<Dp> {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    return remember(columns, style, density) {
        columns.map { c ->
            // The widest is among the longest few.
            val px = c.distinct().sortedByDescending { it.length }.take(6).maxOfOrNull { measurer.measure(it.take(200), style, maxLines = 1).size.width } ?: 0
            with(density) { px.toDp() + 1.dp }.coerceAtMost(most)
        }
    }
}

/** A row of a table whose first column stays while the others scroll, all rows together. */
@Composable
fun TableRow(cells: List<String>, widths: List<Dp>, right: List<Boolean>, scroll: ScrollState, style: TextStyle, color: Color = Color.Unspecified, dim: List<Boolean>? = null, onClick: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Row(
            Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 48.dp).padding(start = ScreenPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(cells[0], Modifier.width(widths[0]).padding(vertical = 8.dp), style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = if (right[0]) TextAlign.End else TextAlign.Start)
            Box(Modifier.weight(1f).horizontalScroll(scroll), contentAlignment = Alignment.CenterEnd) {
                Row(Modifier.padding(end = ScreenPadding)) {
                    for (i in 1 until cells.size) Text(
                        cells[i], Modifier.padding(start = 20.dp).width(widths[i]), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (dim?.get(i) == true) MaterialTheme.colorScheme.onSurfaceVariant else color, textAlign = if (right[i]) TextAlign.End else TextAlign.Start,
                    )
                }
            }
        }
        HorizontalDivider(Modifier.padding(start = ScreenPadding), color = MaterialTheme.colorScheme.outlineVariant)
    }
}
