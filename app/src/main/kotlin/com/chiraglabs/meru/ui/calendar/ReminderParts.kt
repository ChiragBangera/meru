package com.chiraglabs.meru.ui.calendar

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.Lead
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.data.leadLine
import com.chiraglabs.meru.notifications.NotifChannels
import com.chiraglabs.meru.notifications.NotifKind
import com.chiraglabs.meru.notifications.NotifPrefs
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.components.PrimaryButton
import java.time.ZoneId
import kotlinx.coroutines.launch

/** The usual reminder for new things with a time; null until the person has answered. */
@Composable
fun rememberUsualReminder(): Int? {
    val context = LocalContext.current
    val usual by remember { (context.applicationContext as MeruApp).settings.remindBefore }.collectAsStateWithLifecycle(null)
    return usual
}

/**
 * "Remind me": when it really rings and who rings it. The button steps through the choices,
 * the row opens them as a list. [asked] is what was chosen; what shows is what can still happen.
 */
@Composable
internal fun RemindRow(asked: Int, start: Long, is24: Boolean, by: String, divider: Boolean, now: Long = System.currentTimeMillis(), line: String? = null, onStep: (Int) -> Unit, onOpen: () -> Unit) {
    val words = Lead.words(Lead.fit(asked, start, now))
    PartRow(
        "Remind me", line ?: leadLine(asked, start, now, is24, by), divider, onClick = onOpen, clickLabel = "Pick from a list",
        lead = { BellIcon() }, wraps = true,
    ) { ValueButton(words, "$words. Tap to change", CalIcons.Cycle) { onStep(Lead.step(asked, start, now)) } }
}

@Composable
internal fun BellIcon() = Icon(CalIcons.Bell, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))

/** Whether a reminder of Meru's own would be heard, and the call that turns on whatever is in the way: Meru's switches, then Android's. */
@Composable
internal fun rememberMayRing(): Pair<Boolean, () -> Unit> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { NotifPrefs(context) }
    val master by prefs.master.collectAsStateWithLifecycle(true)
    val kinds by prefs.all.collectAsStateWithLifecycle(emptyMap())
    fun allowedNow() = NotifChannels.allowedBySystem(context, NotifKind.TASK_DUE)
    var android by remember { mutableStateOf(allowedNow()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { android = allowedNow() }
    fun settings() = context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    // Refused before, Android doesn't ask again: only its own page can turn them on.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes -> android = allowedNow(); if (!yes) settings() }
    val ours = master && kinds[NotifKind.TASK_DUE] != false
    return (android && ours) to {
        if (!ours) scope.launch { prefs.setMaster(true); prefs.set(NotifKind.TASK_DUE, true) }
        if (!android) {
            val blocked = !NotificationManagerCompat.from(context).areNotificationsEnabled()
            if (blocked && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else settings()
        }
    }
}

/** The same choices as a list, each with its time. [what] is "Prepare slides, 5 pm". */
@Composable
internal fun ReminderSheet(what: String, asked: Int, start: Long, is24: Boolean, onDone: (lead: Int, usual: Boolean) -> Unit, onDismiss: () -> Unit) {
    val now = remember { System.currentTimeMillis() }
    var lead by rememberSaveable { mutableStateOf(Lead.fit(asked, start, now)) }
    var usual by rememberSaveable { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    MeruSheet(onDismissRequest = onDismiss) {
        SheetBody(buttons = { PrimaryButton("Done", { onDone(lead, usual) }) }) {
            SheetTitle("Remind me", Modifier.padding(top = 14.dp))
            SheetWords(what, Modifier.padding(top = 4.dp, bottom = 14.dp))
            // One of another size, set in Google or by voice, keeps its place in the list.
            val choices = (Lead.steps + asked).filter { it != Lead.NONE }.distinct().sortedDescending() + Lead.NONE
            Card(Modifier.selectableGroup()) {
                choices.forEachIndexed { i, choice ->
                    val at = Lead.at(choice, start)?.let { clockWords(CalendarModel.minuteOf(it, it, zone), is24) }.orEmpty()
                    val passed = choice != Lead.NONE && Lead.fit(choice, start, now) != choice
                    RadioRow(Lead.words(choice), if (passed) "$at has passed" else at, choice == lead, divider = i > 0, enabled = !passed) { lead = choice }
                }
            }
            Card(Modifier.padding(top = 10.dp, bottom = 2.dp)) {
                PartRow("Use for everything new", "Things already saved don’t change", divider = false, onClick = { usual = !usual }) {
                    MeruSwitch(usual, { usual = it }, Modifier.padding(end = 6.dp).semantics { contentDescription = "Use for everything new" })
                }
            }
        }
    }
}

/** Asked once, before the first new thing with a time is saved. [onDismiss] goes back without saving it. */
@Composable
internal fun FirstReminderSheet(onAnswer: (Int) -> Unit, onLater: () -> Unit, onDismiss: () -> Unit) {
    var lead by rememberSaveable { mutableStateOf(Lead.SUGGESTED) }
    MeruSheet(onDismissRequest = onDismiss) {
        SheetBody(buttons = {
            PrimaryButton(remindMe(lead), { onAnswer(lead) })
            QuietButton("Ask me later", onLater)
        }) {
            SheetTitle("Remind you before things start?", Modifier.padding(top = 14.dp))
            SheetWords("Meru uses your answer for new tasks and events with a time. You can change it on each one, or in Settings.", Modifier.padding(top = 4.dp, bottom = 14.dp))
            LeadList(lead) { lead = it }
            Spacer(Modifier.height(2.dp))
        }
    }
}

/** Settings › Calendar › Remind me. */
@Composable
internal fun UsualReminderSheet(now: Int?, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    var lead by rememberSaveable { mutableStateOf(now ?: Lead.SUGGESTED) }
    MeruSheet(onDismissRequest = onDismiss) {
        SheetBody(buttons = { PrimaryButton(remindMe(lead), { onPick(lead) }) }) {
            SheetTitle("Remind me", Modifier.padding(top = 14.dp))
            SheetWords("For new tasks and events with a time. You can change it on each one.", Modifier.padding(top = 4.dp, bottom = 14.dp))
            LeadList(lead) { lead = it }
            Spacer(Modifier.height(2.dp))
        }
    }
}

@Composable
private fun LeadList(lead: Int, onPick: (Int) -> Unit) = Card(Modifier.selectableGroup()) {
    ((Lead.steps + lead).filter { it != Lead.NONE }.distinct().sortedDescending() + Lead.NONE).forEachIndexed { i, choice ->
        RadioRow(Lead.words(choice), "", choice == lead, divider = i > 0) { onPick(choice) }
    }
}

private fun remindMe(lead: Int) = when (lead) {
    Lead.NONE -> "Don’t remind me"
    Lead.AT_START -> "Remind me when it starts"
    else -> "Remind me " + Lead.words(lead)
}
