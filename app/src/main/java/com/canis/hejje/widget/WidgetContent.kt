package com.canis.hejje.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.color.ColorProvider as DayNight
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.canis.hejje.MainActivity
import com.canis.hejje.R

/** What the widgets show, already in words (worked out outside their composition). */
data class WidgetData(
    /** This week's distance, "46.4 km", and its trips and time. */
    val week: String,
    val line: String,
    val live: WidgetLive?,
    val spot: WidgetSpot? = null,
)

/** Where the car is, [place] null when nobody knows its name, and since when. */
data class WidgetSpot(val place: String?, val since: String)

/** A drive being recorded: how far it went and for how long, and whether it is paused. */
data class WidgetLive(val distance: String, val time: String, val paused: Boolean = false)

// The same values as the widget colours in res (day, night).
private fun both(day: Long, night: Long = day): ColorProvider = DayNight(day = Color(day), night = Color(night))
private val onAccent = both(0xFF1D0902)
private val driveText = both(0xFFEFEAE6)
private val onWeek = both(0xFF431800, 0xFFFFE5D8)
private val onParked = both(0xFF003030, 0xFFC7EDED)

private fun parkedPage(context: Context) = actionStartActivity(
    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(MainActivity.EXTRA_OPEN_PARKED, true),
)

/** "61.8 km this week" and under it "5 trips · 3 h 28 min on the road", as large as its place allows. */
@Composable
fun WeekContent(d: WidgetData) {
    val context = LocalContext.current
    val size = LocalSize.current
    val figure = minOf(size.height.value * .42f, size.width.value * .16f).coerceIn(28f, 56f)
    val line = (figure * .36f).coerceIn(13f, 18f)
    Column(
        GlanceModifier.fillMaxSize().background(ImageProvider(R.drawable.widget_week)).cornerRadius(28.dp)
            .clickable(actionStartActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(d.week, style = TextStyle(color = onWeek, fontSize = figure.sp, fontWeight = FontWeight.Bold), maxLines = 1)
            Text(context.getString(R.string.widget_this_week), GlanceModifier.padding(start = 6.dp, bottom = (figure * .14f).dp), style = TextStyle(color = onWeek, fontSize = line.sp, fontWeight = FontWeight.Medium), maxLines = 1)
        }
        Text(d.line, style = TextStyle(color = onWeek, fontSize = 14.sp), maxLines = 2)
    }
}

/** The orange sun starts a drive; while one is recorded it is dark, tells how far it went, and stops it. */
@Composable
fun DriveContent(d: WidgetData) {
    val context = LocalContext.current
    val live = d.live
    val label = context.getString(if (live == null) R.string.start_drive else R.string.stop_drive)
    val color = if (live == null) onAccent else driveText
    val action = if (live == null) actionStartActivity(Intent(context, WidgetStartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) else actionRunCallback<StopDriveAction>()
    Shape(if (live == null) R.drawable.widget_sun else R.drawable.widget_sun_dark, action, label) { k ->
        if (live == null) {
            Image(ImageProvider(R.drawable.ic_widget_record), null, GlanceModifier.size((30 * k).dp), colorFilter = ColorFilter.tint(color))
        } else {
            Text(live.distance, style = TextStyle(color = color, fontSize = (22 * k).sp, fontWeight = FontWeight.Bold), maxLines = 1)
            Text(if (live.paused) context.getString(R.string.drive_paused) else live.time, style = TextStyle(color = color, fontSize = (13 * k).sp), maxLines = 1)
            Image(ImageProvider(R.drawable.ic_widget_stop), null, GlanceModifier.padding(top = 6.dp).size((26 * k).dp), colorFilter = ColorFilter.tint(color))
        }
        Text(label, GlanceModifier.padding(top = 4.dp), style = TextStyle(color = color, fontSize = ((if (live == null) 18 else 14) * k).sp, fontWeight = FontWeight.Bold), maxLines = 1)
    }
}

/** "MG Road" and under it "Parked 2 h ago"; a tap opens the way back to it. */
@Composable
fun ParkedContent(d: WidgetData) {
    val context = LocalContext.current
    val spot = d.spot
    val none = context.getString(R.string.widget_parked_none)
    Shape(R.drawable.widget_clover, parkedPage(context), if (spot == null) none else listOfNotNull(spot.place, spot.since).joinToString(", ")) { k ->
        Image(ImageProvider(R.drawable.ic_widget_car), null, GlanceModifier.size((30 * k).dp), colorFilter = ColorFilter.tint(onParked))
        if (spot?.place != null) Text(spot.place, GlanceModifier.padding(top = 2.dp), style = TextStyle(color = onParked, fontSize = (17 * k).sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center), maxLines = 2)
        Text(spot?.since ?: none, style = TextStyle(color = onParked, fontSize = (13 * k).sp, textAlign = TextAlign.Center), maxLines = 2)
    }
}

/** One of Hejje's shapes with a few words in it; whole, and its words as large, as the room the launcher gives. */
@Composable
private fun Shape(back: Int, action: Action, says: String, content: @Composable (Float) -> Unit) {
    val size = LocalSize.current
    val side = minOf(size.width, size.height)
    Box(GlanceModifier.fillMaxSize().clickable(action).semantics { contentDescription = says }, contentAlignment = Alignment.Center) {
        Image(ImageProvider(back), null, GlanceModifier.fillMaxSize(), contentScale = ContentScale.Fit)
        Column(GlanceModifier.width(side * .68f), horizontalAlignment = Alignment.CenterHorizontally) { content((side.value / 160f).coerceIn(.7f, 1.2f)) }
    }
}
