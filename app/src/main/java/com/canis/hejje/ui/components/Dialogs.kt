package com.canis.hejje.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.canis.hejje.ui.theme.LocalPalette

/** Something small to do, in words alone: in the orange that can be read, or [quiet] for what changes nothing. */
@Composable
fun TextAction(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, quiet: Boolean = false,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding, content: @Composable RowScope.() -> Unit,
) = MaterialTheme.colorScheme.let { c ->
    TextButton(
        onClick, modifier, enabled, contentPadding = contentPadding, content = content,
        colors = ButtonDefaults.textButtonColors(contentColor = if (quiet) c.onSurfaceVariant else LocalPalette.current.accentText, disabledContentColor = c.onSurfaceVariant.copy(alpha = .6f)),
    )
}

/** Every question in a window of its own: the page's colour, so that a field in it is seen, and one size of title. */
@Composable
fun HejjeDialog(
    onDismissRequest: () -> Unit, confirmButton: @Composable () -> Unit, modifier: Modifier = Modifier, dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null, text: (@Composable () -> Unit)? = null,
) = AlertDialog(
    onDismissRequest, confirmButton, modifier, dismissButton,
    title = title?.let { t -> { ProvideTextStyle(MaterialTheme.typography.titleLarge) { t() } } }, text = text,
    containerColor = MaterialTheme.colorScheme.background,
)

/** The name of a sheet from below. It takes the first focus: on older phones the first field would, and the keyboard would come up by itself. */
@Composable
fun SheetTitle(title: String, text: String? = null, inset: Dp = ScreenPadding) {
    Column(Modifier.padding(horizontal = inset).padding(bottom = 8.dp)) {
        Text(title, Modifier.focusTarget().semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        if (text != null) Text(text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun sliderColors(): SliderColors = LocalPalette.current.accent.let {
    SliderDefaults.colors(thumbColor = it, activeTrackColor = it, inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
}

/** How far something is; without [part] only that it goes on. */
@Composable
fun ProgressBar(modifier: Modifier = Modifier, part: (() -> Float)? = null) {
    val accent = LocalPalette.current.accent
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    if (part != null) LinearProgressIndicator(part, modifier.fillMaxWidth(), color = accent, trackColor = track, drawStopIndicator = {})
    else LinearProgressIndicator(modifier.fillMaxWidth(), color = accent, trackColor = track)
}
