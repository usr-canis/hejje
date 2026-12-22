package com.canis.hejje.ui.trips

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.domain.Formatter
import com.canis.hejje.ui.components.ScreenPadding
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** A month with trips. [index] is where its newest day's heading is among the days and trips of the list. */
class TripMonth(val month: YearMonth, val distanceM: Double, val index: Int)

/** The months of [groups] (newest day first), each day taking one row for its heading and one per trip. */
fun tripMonths(groups: List<DayGroup>): List<TripMonth> {
    val out = ArrayList<TripMonth>()
    var row = 0
    for (g in groups) {
        val m = YearMonth.from(g.day)
        val last = out.lastOrNull()
        if (last?.month == m) out[out.size - 1] = TripMonth(m, last.distanceM + g.distanceM, last.index) else out += TripMonth(m, g.distanceM, row)
        row += 1 + g.trips.size
    }
    return out
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MonthSheet(months: List<TripMonth>, f: Formatter, onDismiss: () -> Unit, onMonth: (TripMonth) -> Unit) {
    val name = DateTimeFormatter.ofPattern("LLLL yyyy", LocalConfiguration.current.locales[0])
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Text(
            stringResource(R.string.trips_months), style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = ScreenPadding).padding(bottom = 8.dp).semantics { heading() },
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(months, key = { it.month.toString() }) { m ->
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { onMonth(m) }.heightIn(min = 56.dp).padding(horizontal = ScreenPadding),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(m.month.format(name), style = MaterialTheme.typography.bodyLarge)
                    Text(f.distance(m.distanceM), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
