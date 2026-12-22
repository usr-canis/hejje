package com.canis.hejje.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.ui.components.SectionTitle

/** A feature that was taken out: what it was called, when it lived, and what it died of. */
internal enum class Grave(@StringRes val title: Int, @StringRes val dates: Int, @StringRes val text: Int) {
    AUTO(R.string.grave_auto, R.string.grave_auto_dates, R.string.grave_auto_text),
    TURNS(R.string.grave_turns, R.string.grave_turns_dates, R.string.grave_turns_text),
    ACTIVITY(R.string.grave_activity, R.string.grave_activity_dates, R.string.grave_activity_text),
    RPM(R.string.grave_rpm, R.string.grave_rpm_dates, R.string.grave_rpm_text),
    BUTTON3D(R.string.grave_button3d, R.string.grave_button3d_dates, R.string.grave_button3d_text),
    WAYS(R.string.grave_ways, R.string.grave_ways_dates, R.string.grave_ways_text),
    TREES(R.string.grave_trees, R.string.grave_trees_dates, R.string.grave_trees_text),
    ASK(R.string.grave_ask, R.string.grave_ask_dates, R.string.grave_ask_text),
}

/** Where removed features rest, at the bottom of About. A new one goes first. */
@Composable
internal fun Graveyard() {
    SectionTitle(stringResource(R.string.grave_title))
    Text(stringResource(R.string.grave_text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Grave.entries.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            pair.forEach { Headstone(it, Modifier.weight(1f).fillMaxHeight()) }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun Headstone(g: Grave, modifier: Modifier) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier.clip(RoundedCornerShape(topStart = 64.dp, topEnd = 64.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).semantics(mergeDescendants = true) {}
            .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.grave_rip), style = MaterialTheme.typography.labelMedium, color = muted)
        Text(stringResource(g.title), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
        Text(stringResource(g.dates), style = MaterialTheme.typography.bodySmall, color = muted, textAlign = TextAlign.Center)
        Text(stringResource(g.text), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = muted, textAlign = TextAlign.Center)
    }
}
