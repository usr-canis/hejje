package com.canis.hejje.ui.analyse

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.engine.Lane
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.engine.face
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.theme.LocalReduceMotion

/** Whether the engine may be seen at all (Settings › Display › The engine). */
@Composable
fun engineShown(): Boolean {
    val s by LocalContainer.current.settings.data.collectAsStateWithLifecycle()
    return s.showEngine
}

/** The engine with the face of [mood]; asleep for null. The drawings are 371 by 262. */
@Composable
fun EngineFace(mood: Lane?, width: Dp, modifier: Modifier = Modifier) =
    Image(painterResource(face(mood, LocalPalette.current.isDark)), null, modifier.size(width, width * (262f / 371f)))

/** What the engine says of an answer: only what is in it, in few words. */
@Composable
fun EngineSays(mood: Lane, text: String, small: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Says(mood, text, small, Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
private fun Says(mood: Lane, text: String, small: String, modifier: Modifier) {
    Row(modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        if (engineShown()) EngineFace(mood, 64.dp)
        Surface(
            shape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.weight(1f, fill = false),
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(text, style = MaterialTheme.typography.bodyLarge)
                if (small.isNotEmpty()) Text(small, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** While a query runs: the engine asks the database. The first visit unpacks every trip once, and says how far it is. */
@Composable
fun Thinking(all: AnalyseState, modifier: Modifier = Modifier) {
    val first = all.of > 0 && all.done < all.of
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally) {
        if (engineShown()) Talk()
        Text(stringResource(if (first) R.string.analyse_reading else R.string.query_running), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (first) {
            Text(stringResource(R.string.analyse_reading_of, all.done, all.of), Modifier.padding(top = 4.dp, bottom = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinearProgressIndicator({ all.done.toFloat() / all.of }, Modifier.fillMaxWidth())
        } else if (!engineShown()) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
    }
}

/** The question goes over in dots, the answer comes back in blocks. Still when the phone asks for no animations. */
@Composable
private fun Talk() {
    val still = LocalReduceMotion.current
    val turning = if (still) null else rememberInfiniteTransition(label = "talk")
    val way = turning?.animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "way") ?: remember { mutableFloatStateOf(0.2f) }
    val shake = turning?.animateFloat(0f, 1f, infiniteRepeatable(tween(160), RepeatMode.Reverse), label = "shake") ?: remember { mutableFloatStateOf(0f) }
    val dot = LocalPalette.current.accent
    val block = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically) {
        EngineFace(Lane.CRUISING, 132.dp, Modifier.graphicsLayer { translationY = -1.5.dp.toPx() * shake.value })
        Canvas(Modifier.padding(horizontal = 4.dp).size(72.dp, 28.dp)) {
            val s = 8.dp.toPx()
            fun seen(p: Float) = minOf(p / 0.15f, (1 - p) / 0.15f, 1f).coerceIn(0f, 1f)
            for (i in 0..2) { val p = (way.value + i / 3f) % 1f; drawCircle(dot.copy(alpha = seen(p)), s / 2, Offset(s / 2 + (size.width - s) * p, s)) }
            for (i in 0..1) { val p = (way.value + i / 2f) % 1f; drawRoundRect(block.copy(alpha = seen(p)), Offset((size.width - s) * (1 - p), size.height - s), Size(s, s), CornerRadius(2.dp.toPx())) }
        }
        Image(painterResource(R.drawable.ic_database), null, Modifier.size(70.dp, 77.dp))
    }
}
