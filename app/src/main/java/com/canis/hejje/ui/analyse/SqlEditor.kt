package com.canis.hejje.ui.analyse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.domain.SqlHelp
import com.canis.hejje.domain.SqlText
import com.canis.hejje.ui.theme.LocalPalette

/** SQL's own words, functions and values each in their colour; comments step back. The text itself stays as typed. */
data class SqlColours(val word: Color, val function: Color, val value: Color, val comment: Color, val wrong: Color) {
    fun of(sql: String, bad: String? = null): AnnotatedString {
        val parts = SqlText.parts(sql)
        return AnnotatedString.Builder(sql).apply {
            var i = 0
            while (i < sql.length) {
                val p = parts[i]
                var j = i + 1
                if (p == SqlText.Part.CODE) {
                    val c = sql[i]
                    if (c.isLetterOrDigit() || c == '_') {
                        // A number may have a point in it, a name not.
                        while (j < sql.length && parts[j] == p && (sql[j].isLetterOrDigit() || sql[j] == '_' || c.isDigit() && sql[j] == '.')) j++
                        val w = sql.substring(i, j).lowercase()
                        when {
                            c.isDigit() -> addStyle(SpanStyle(color = value), i, j)
                            w in SqlHelp.WORDS -> addStyle(SpanStyle(color = word, fontWeight = FontWeight.Medium), i, j)
                            sql.drop(j).trimStart().startsWith('(') && w in SqlHelp.FUNCTIONS -> addStyle(SpanStyle(color = function), i, j)
                        }
                        if (bad != null && w == bad.substringAfterLast('.').lowercase()) addStyle(SpanStyle(color = wrong, textDecoration = TextDecoration.Underline), i, j)
                    }
                } else {
                    while (j < sql.length && parts[j] == p) j++
                    if (p == SqlText.Part.TEXT) addStyle(SpanStyle(color = value), i, j)
                    if (p == SqlText.Part.COMMENT) addStyle(SpanStyle(color = comment, fontStyle = FontStyle.Italic), i, j)
                }
                i = j
            }
        }.toAnnotatedString()
    }
}

@Composable
fun sqlColours(): SqlColours {
    val palette = LocalPalette.current
    val colors = MaterialTheme.colorScheme
    return SqlColours(palette.accentText, palette.brake, if (palette.isDark) Color(0xFFD493EC) else Color(0xFF8E3AA6), colors.onSurfaceVariant, colors.error)
}

private class Coloured(val colours: SqlColours, val bad: String?) : VisualTransformation {
    override fun filter(text: AnnotatedString) = TransformedText(colours.of(text.text, bad), OffsetMapping.Identity)
    override fun equals(other: Any?) = other is Coloured && other.colours == colours && other.bad == bad
    override fun hashCode() = colours.hashCode() * 31 + bad.hashCode()
}

@Composable
fun monoStyle(): TextStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)

/** The query with its line numbers. Lines are never broken: a long one is scrolled, so each keeps its number. */
@Composable
fun SqlEditor(value: TextFieldValue, onChange: (TextFieldValue) -> Unit, bad: String?, onFocus: (Boolean) -> Unit, modifier: Modifier = Modifier, min: androidx.compose.ui.unit.Dp = 72.dp, max: androidx.compose.ui.unit.Dp = 320.dp, focus: androidx.compose.ui.focus.FocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }) {
    val mono = monoStyle()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val colours = sqlColours()
    val shown = remember(colours, bad) { Coloured(colours, bad) }
    val lines = remember(value.text) { value.text.count { it == '\n' } + 1 }
    val label = stringResource(R.string.query_field)
    val across = rememberScrollState()
    var writing by remember { mutableStateOf(false) }
    // Done writing: long lines are read from their beginning.
    LaunchedEffect(writing) { if (!writing) across.animateScrollTo(0) }
    Row(modifier.fillMaxWidth().heightIn(min = min, max = max).verticalScroll(rememberScrollState())) {
        Text((1..lines).joinToString("\n"), Modifier.padding(end = 12.dp).clearAndSetSemantics {}, style = mono, color = muted.copy(alpha = 0.7f), textAlign = TextAlign.End)
        BoxWithConstraints(Modifier.weight(1f)) {
            val wide = maxWidth
            Box(Modifier.horizontalScroll(across)) {
                BasicTextField(
                    value, onChange, Modifier.focusRequester(focus).widthIn(min = wide).heightIn(min = min).onFocusChanged { writing = it.isFocused; onFocus(it.isFocused) }.semantics { contentDescription = label },
                    textStyle = mono.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(LocalPalette.current.accent), visualTransformation = shown,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
                    decorationBox = { inner -> Box { if (value.text.isEmpty()) Text(stringResource(R.string.query_hint), style = mono, color = muted); inner() } },
                )
            }
        }
    }
}

private val SIGNS = listOf("(", ")", ",", ".", "'", "=", "<", ">", "*", "/", "-", "+", "_", "%")

/** Over the keyboard: what could come next, and the signs a phone's keyboard hides. */
@Composable
fun SqlKeys(offers: List<SqlHelp.Offer>, onOffer: (SqlHelp.Offer) -> Unit, onSign: (String) -> Unit) {
    val mono = monoStyle()
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (offers.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                offers.forEach { o ->
                    Box(
                        // The field keeps the focus, so the keyboard stays.
                        Modifier.focusProperties { canFocus = false }.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { onOffer(o) }.heightIn(min = 48.dp).padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(o.text, style = mono, color = LocalPalette.current.accentText, maxLines = 1) }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
                    SIGNS.forEach { s ->
                        Box(Modifier.focusProperties { canFocus = false }.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { onSign(s) }.size(44.dp, 48.dp), contentAlignment = Alignment.Center) {
                            Text(s, style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace))
                        }
                    }
                }
            }
        }
    }
}
