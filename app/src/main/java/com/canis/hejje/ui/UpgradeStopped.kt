package com.canis.hejje.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.data.db.SafeDb
import com.canis.hejje.ui.components.Blob
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.MainButton
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.ShapeMark
import com.canis.hejje.ui.theme.HejjeTheme

/** Instead of everything else when the trips could not be made ready for this version. They are as they were. */
@Composable
fun UpgradeStopped(why: SafeDb.Problem) {
    val context = LocalContext.current
    HejjeTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(ScreenPadding), Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                ShapeMark(HejjeIcons.Warning, blob = Blob.TRIANGLE, size = 88.dp, back = MaterialTheme.colorScheme.tertiaryContainer, ink = MaterialTheme.colorScheme.onTertiaryContainer)
                Text(stringResource(if (why == SafeDb.Problem.DAMAGED) R.string.upgrade_damaged_title else R.string.upgrade_title), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(when (why) { SafeDb.Problem.NO_SPACE -> R.string.upgrade_no_space; SafeDb.Problem.NO_COPY -> R.string.upgrade_no_copy; SafeDb.Problem.DIFFERENT -> R.string.upgrade_different; SafeDb.Problem.DAMAGED -> R.string.upgrade_damaged; SafeDb.Problem.NEWER -> R.string.upgrade_newer }), style = MaterialTheme.typography.bodyLarge)
                MainButton({ SafeDb.again(context); restart(context) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.upgrade_again)) }
            }
        }
    }
}

/** Closes Hejje and opens it anew: a database is only ever exchanged before anything has it open. */
fun restart(context: Context) {
    val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.component ?: return
    context.startActivity(Intent.makeRestartActivityTask(open))
    Runtime.getRuntime().exit(0)
}
