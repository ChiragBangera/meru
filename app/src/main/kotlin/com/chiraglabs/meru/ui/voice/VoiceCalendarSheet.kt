package com.chiraglabs.meru.ui.voice

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.ui.calendar.QuietButton
import com.chiraglabs.meru.ui.calendar.SheetTitle
import com.chiraglabs.meru.ui.calendar.SheetWords
import com.chiraglabs.meru.ui.components.AppPanel
import com.chiraglabs.meru.ui.components.Hairline
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.voice.VoiceCalendar

/**
 * Letting voice find, add and change events: what that means, then Android's permission if it's
 * missing. Returns the call that opens it. [onAnswer]: true once voice may; false for "Not now".
 */
@Composable
fun rememberVoiceCalendar(onAnswer: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val answer by rememberUpdatedState(onAnswer)
    var open by rememberSaveable { mutableStateOf(false) }
    var askedAt by remember { mutableLongStateOf(0L) }
    fun done(on: Boolean) {
        VoiceCalendar.set(context, on)
        open = false
        answer(on)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        when {
            VoiceCalendar.permitted(context) -> done(true)
            // Refused before, Android answers at once without asking: only its own page for Meru can turn it on.
            SystemClock.elapsedRealtime() - askedAt < 400 -> context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
            )
        }
    }
    if (open) VoiceCalendarSheet(
        onTurnOn = {
            if (VoiceCalendar.permitted(context)) done(true) else {
                // What voice was allowed before is settled first, or the answer now would look like that yes.
                VoiceCalendar.settle(context)
                askedAt = SystemClock.elapsedRealtime()
                ask.launch(VoiceCalendar.permissions)
            }
        },
        onNotNow = { done(false) },
        onDismiss = { open = false },
    )
    return { open = true }
}

@Composable
private fun VoiceCalendarSheet(onTurnOn: () -> Unit, onNotNow: () -> Unit, onDismiss: () -> Unit) {
    MeruSheet(onDismissRequest = onDismiss) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 10.dp)) {
            SheetTitle("Let voice use your calendar?", Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp))
            SheetWords("Ask about your events, add or change them by talking, and plan around them.", Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 14.dp))
            AppPanel(Modifier.padding(horizontal = 4.dp)) {
                Point(Icons.Outlined.Visibility, "What it sees", "Only the calendars you show in Meru. “Busy” ones stay “Busy”.")
                Hairline()
                Point(Icons.AutoMirrored.Outlined.Send, "What is sent", "When you ask, the names, times and places it finds go to Google’s Gemini, with your own key. For planning, only when you’re busy. Nothing before you ask.")
                Hairline()
                Point(Icons.Outlined.Edit, "What it can change", "The name, time, place and reminder. You can undo it. It can’t delete your events.")
            }
        }
        PrimaryButton("Turn on", onTurnOn, Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp))
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { QuietButton("Not now", onNotNow) }
    }
}

@Composable
private fun Point(icon: ImageVector, title: String, words: String) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 14.dp, vertical = 12.dp)) {
        Icon(icon, null, Modifier.padding(top = 1.dp).size(18.dp), tint = scheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.ExtraBold))
            Text(words, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp), color = scheme.onSurfaceVariant)
        }
    }
}
