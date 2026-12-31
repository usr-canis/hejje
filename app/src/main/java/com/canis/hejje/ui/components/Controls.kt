package com.canis.hejje.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Something to choose, alone or among others: chosen, it is orange and rounder. */
@Composable
fun Pick(
    selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null, trailingIcon: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val round by animateDpAsState(if (selected) 24.dp else 14.dp, label = "round")
    val back by animateColorAsState(if (selected) colors.primaryContainer else colors.surfaceContainerLow, label = "back")
    val ink = if (selected) colors.onPrimaryContainer else colors.onSurface
    Row(
        modifier.clip(RoundedCornerShape(round)).background(back).clickable(role = Role.Checkbox, onClick = onClick)
            .semantics { this.selected = selected }.heightIn(min = 48.dp).padding(start = if (leadingIcon != null) 12.dp else 16.dp, end = if (trailingIcon != null) 10.dp else 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides ink, LocalTextStyle provides MaterialTheme.typography.labelLarge.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)) {
            leadingIcon?.invoke()
            label()
            trailingIcon?.invoke()
        }
    }
}

/** One of a few, joined in a row: the chosen one is dark and turns round. */
@Composable
fun Segments(labels: List<String>, selected: Int, modifier: Modifier = Modifier, icons: List<ImageVector?> = emptyList(), /** Each as wide as the others, over the whole width; not in a row that scrolls. */ fill: Boolean = true, onPick: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        labels.forEachIndexed { i, text ->
            val on = i == selected
            val left by animateDpAsState(if (on || i == 0) 24.dp else 9.dp, label = "left")
            val right by animateDpAsState(if (on || i == labels.lastIndex) 24.dp else 9.dp, label = "right")
            val back by animateColorAsState(if (on) colors.inverseSurface else colors.surfaceContainerHigh, label = "back")
            val ink = if (on) colors.inverseOnSurface else colors.onSurface
            Row(
                (if (fill) Modifier.weight(1f) else Modifier.widthIn(min = 56.dp)).clip(RoundedCornerShape(left, right, right, left)).background(back)
                    .selectable(on, role = Role.RadioButton) { onPick(i) }.heightIn(min = 48.dp).padding(horizontal = if (fill) 6.dp else 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                icons.getOrNull(i)?.let { Icon(it, null, Modifier.padding(end = 6.dp).size(17.dp), tint = ink) }
                Text(text, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
