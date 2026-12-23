package com.chiraglabs.meru.ui.settings

import com.chiraglabs.meru.ui.components.LiveButton
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.backup.BackupPrefs
import com.chiraglabs.meru.backup.BackupState
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.settings.AppFont
import com.chiraglabs.meru.settings.DarkModeOption
import com.chiraglabs.meru.settings.LandingTab
import com.chiraglabs.meru.settings.TimerChimeOption
import com.chiraglabs.meru.timer.TimerChimePlayer
import com.chiraglabs.meru.ui.components.MeruAlertDialog
import com.chiraglabs.meru.ui.components.MeruDialogDismissButton
import com.chiraglabs.meru.ui.components.MeruDialogPrimaryButton
import com.chiraglabs.meru.ui.components.AppPanel
import com.chiraglabs.meru.ui.components.AppRow
import com.chiraglabs.meru.ui.components.ChoiceSheet
import com.chiraglabs.meru.ui.components.MeruSegmented
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.components.SectionLabel
import com.chiraglabs.meru.ui.navigation.AppTabs
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.fontFamilyFor
import com.chiraglabs.meru.ui.theme.isDarkScheme
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Settings (board Settings): Appearance, Your day, Focus and reminders, Tags,
 * Your data, Help, and the promise at the bottom. Notifications, Backup and
 * Tags open their own pages.
 */
@Composable
fun SettingsScreen(
    vm: SettingsViewModel,
    onBack: () -> Unit,
    onOpenNotifications: () -> Unit = {},
    /** Settings › Meru while it's on, its setup while it's off. */
    onOpenBackup: () -> Unit = {},
    onOpenTags: () -> Unit = {},
    onDayLog: () -> Unit = {},
    onOpenVoice: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by vm.state.collectAsStateWithLifecycle()
    val is24Hour = com.chiraglabs.meru.ui.components.rememberIs24Hour()
    val dark = isDarkScheme

    var showOnTimePicker by remember { mutableStateOf(false) }
    var showOffTimePicker by remember { mutableStateOf(false) }
    var soundsOpen by rememberSaveable { mutableStateOf(false) }
    var showYourDaySheet by remember { mutableStateOf(false) }
    var showHours by rememberSaveable { mutableStateOf(false) }
    val planHours = (context.applicationContext as com.chiraglabs.meru.MeruApp).planHours
    val planning by planHours.state.collectAsStateWithLifecycle()
    var showTrimDialog by rememberSaveable { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var updateLine by remember { mutableStateOf("Meru is up to date") }

    // Do Not Disturb access and notification permission are granted outside the app: re-check on return.
    val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
    var hasDndPermission by remember { mutableStateOf(notificationManager.isNotificationPolicyAccessGranted) }
    var pendingDndEnable by rememberSaveable { mutableStateOf(false) }
    var notificationsAllowed by remember { mutableStateOf(androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasDndPermission = notificationManager.isNotificationPolicyAccessGranted
        notificationsAllowed = androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
        if (pendingDndEnable) {
            pendingDndEnable = false
            if (hasDndPermission) vm.setDndDuringFocus(true)
        }
    }
    DisposableEffect(Unit) { onDispose { TimerChimePlayer.stopPreview() } }

    val notifPrefs = remember { com.chiraglabs.meru.notifications.NotifPrefs(context) }
    val eveningMinute by notifPrefs.eveningMinute.collectAsStateWithLifecycle(initialValue = com.chiraglabs.meru.notifications.EVENING_PLAN_MINUTE)
    val kindsOn by notifPrefs.all.collectAsStateWithLifecycle(initialValue = emptyMap())
    val quietOn by notifPrefs.quiet.collectAsStateWithLifecycle(initialValue = true)
    val masterOn by notifPrefs.master.collectAsStateWithLifecycle(initialValue = true)
    val backup by remember { BackupPrefs(context).state }.collectAsStateWithLifecycle(initialValue = BackupState())
    var pickEvening by remember { mutableStateOf(false) }
    var pickLanding by remember { mutableStateOf(false) }
    var pickTarget by remember { mutableStateOf(false) }
    var pickReminder by remember { mutableStateOf(false) }
    val usualReminder = com.chiraglabs.meru.ui.calendar.rememberUsualReminder()

    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 40.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 10.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = ink, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.weight(1f))
            LiveButton()
        }
        Text(
            "Settings",
            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
            color = ink,
            modifier = Modifier.padding(horizontal = 20.dp).semantics { heading() },
        )
        Text(
            "Look, reminders, focus and your data.",
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
            color = ink2,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp),
        )

        SectionLabel("Voice")
        AppPanel { VoiceRows(onOpenVoice, onDayLog) }

        // ── APPEARANCE ──
        SectionLabel("Appearance")
        AppPanel {
            Column(Modifier.padding(14.dp)) {
                MeruSegmented(
                    options = listOf(DarkModeOption.FOLLOW_SYSTEM, DarkModeOption.LIGHT, DarkModeOption.DARK, DarkModeOption.SCHEDULED),
                    selectedOption = state.darkModeOption,
                    onSelect = vm::setDarkModeOption,
                    labelProvider = { it.label },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.darkModeOption == DarkModeOption.SCHEDULED) {
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        ScheduleTime("Dark from", clockWords(state.darkScheduleOn, is24Hour)) { showOnTimePicker = true }
                        Spacer(Modifier.weight(1f))
                        ScheduleTime("to", clockWords(state.darkScheduleOff, is24Hour)) { showOffTimePicker = true }
                    }
                }
                // Font cards are fixed-size swatches: their labels don't grow with large text.
                SubLabel("Font")
                com.chiraglabs.meru.ui.habits.CappedFont {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(AppFont.MANROPE, AppFont.JETBRAINS_MONO, AppFont.GOOGLE_SANS).forEach { f ->
                            FontCard(f, selected = f == state.appFont) { vm.setAppFont(f) }
                        }
                    }
                }
            }
        }

        // ── YOUR DAY ──
        SectionLabel("Your day")
        AppPanel {
            AppRow(
                title = "Your day's moments",
                subtitle = momentsSummary(state.moments, is24Hour),
                divider = false,
                chevron = true,
                onClick = { showYourDaySheet = true },
            )
            AppRow(
                title = "Your hours",
                subtitle = com.chiraglabs.meru.plan.PlanWords.hours(planning.hours, is24Hour),
                chevron = true,
                onClick = { showHours = true },
            )
            AppRow(
                title = "Evening plan",
                subtitle = "A minute to plan tomorrow",
                value = clockWords(eveningMinute, is24Hour),
                valueMono = true,
                onClick = { pickEvening = true },
            )
            AppRow(
                title = "Open the app on",
                value = state.defaultLandingTab.label,
                onClick = { pickLanding = true },
            )
            val n = state.tags.size
            AppRow(
                title = "Tags",
                subtitle = (if (n == 1) "1 tag" else "$n tags") + " · rename, recolour or delete",
                chevron = true,
                onClick = onOpenTags,
            )
        }

        // ── CALENDAR ── (board SettingsRow)
        val google = remember { (context.applicationContext as com.chiraglabs.meru.MeruApp).googleCalendar }
        val chosen by google.choices.state.collectAsStateWithLifecycle()
        val connect = com.chiraglabs.meru.ui.calendar.rememberCalendarConnect(google, changed = true)
        // Android's own switch can be off while calendars are still picked here.
        var access by remember { mutableStateOf(google.allowed()) }
        androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { access = google.allowed() }
        SectionLabel("Calendar")
        AppPanel {
            AppRow(
                title = "Google Calendar",
                value = calendarValue(access, chosen.calendars.size),
                divider = false,
                chevron = true,
                onClick = connect,
            )
            if (chosen.calendars.isNotEmpty()) {
                AppRow(
                    title = "New events go to",
                    value = chosen.calendars.firstOrNull { it.key == chosen.target }?.name ?: "Not picked yet",
                    chevron = true,
                    onClick = { pickTarget = true },
                )
            }
            AppRow(
                title = "Remind me",
                value = usualReminder?.let(com.chiraglabs.meru.data.Lead::words) ?: "Not picked yet",
                chevron = true,
                onClick = { pickReminder = true },
            )
        }

        // ── REMINDERS ── (16 Nov, "Settings, simpler": Notifications is always listed again.)
        SectionLabel("Reminders")
        AppPanel {
            AppRow(
                divider = false,
                title = "Notifications",
                subtitle = when {
                    !masterOn -> "All off"
                    else -> notificationsSummary(notificationsAllowed, kindsOn, quietOn)
                },
                chevron = true,
                onClick = onOpenNotifications,
            )
            // The home-screen widget (audit canvas, "Home-screen widget · Meru Today").
            AppRow(
                title = "Home-screen widget",
                subtitle = "Your day on the home screen: start, add one or tick",
                value = "Add",
                onClick = { com.chiraglabs.meru.widget.DayWidget.pin(context) },
            )
        }

        // ── FOCUS TIMER ──
        SectionLabel("Focus timer")
        AppPanel {
            val chevronTurn by animateFloatAsState(if (soundsOpen) 180f else 0f, label = "sound.chevron")
            AppRow(
                divider = false,
                title = "Timer sound",
                subtitle = "Plays once when a session reaches its goal",
                value = state.timerChimeOption.title,
                onClick = { soundsOpen = !soundsOpen },
                trailing = { Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Roles.ink3, modifier = Modifier.size(18.dp).rotate(chevronTurn)) },
            )
            AnimatedVisibility(soundsOpen) {
                Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp)) {
                    var previewing by remember { mutableStateOf<TimerChimeOption?>(null) }
                    TimerChimeOption.entries.forEach { opt ->
                        SoundRow(
                            option = opt,
                            selected = opt == state.timerChimeOption,
                            playing = previewing == opt,
                            onPick = { vm.setTimerChimeOption(opt) },
                            onPreview = {
                                val started = TimerChimePlayer.togglePreview(context, opt) { previewing = null }
                                previewing = if (started) opt else null
                            },
                        )
                    }
                }
            }
            SwitchRow(
                title = "Vibrate when a session ends",
                subtitle = "So you know without looking",
                checked = state.timerChimeVibrate,
            ) { vm.setTimerChimeVibrate(it) }
            SwitchRow(
                title = "Do Not Disturb while focusing",
                subtitle = if (state.dndDuringFocus && !hasDndPermission) "Needs Do Not Disturb access · tap to allow it" else "Other alerts wait; your settings come back after",
                checked = state.dndDuringFocus,
            ) { enable ->
                if (enable && !hasDndPermission) {
                    // Not saved as on without the grant; settled on return (ON_RESUME).
                    pendingDndEnable = true
                    context.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                } else {
                    vm.setDndDuringFocus(enable)
                }
            }
        }

        // ── YOUR DATA ──
        SectionLabel("Your data")
        AppPanel {
            AppRow(
                title = "Backup",
                subtitle = backupSummary(backup, is24Hour),
                divider = false,
                chevron = true,
                onClick = onOpenBackup,
            )
            AppRow(
                title = "Export spreadsheets",
                subtitle = "CSV files for Excel, Numbers or Sheets",
                value = if (exporting) "Exporting…" else "Export",
                valueColor = MaterialTheme.colorScheme.secondary,
                onClick = {
                    if (!exporting) {
                        exporting = true
                        scope.launch {
                            try {
                                val files = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                    com.chiraglabs.meru.data.DataExporter.toCsvFiles(vm.exportData())
                                }
                                shareExportFiles(context, files, "text/csv")
                            } catch (_: Exception) {
                                Toast.makeText(context, "Export failed. Please try again.", Toast.LENGTH_SHORT).show()
                            } finally {
                                exporting = false
                            }
                        }
                    }
                },
            )
            val trimDays = state.trimCompletionHistoryDays
            AppRow(
                title = "Keep finished tasks",
                subtitle = "How long the Logbook remembers them",
                value = if (trimDays == 0) "Forever" else "$trimDays days",
                onClick = { showTrimDialog = true },
            )
        }

        // ── HELP ──
        SectionLabel("Help")
        AppPanel {
            AppRow(
                title = "Send feedback",
                subtitle = "Report an issue, ask a question or suggest an idea",
                divider = false,
                onClick = { sendFeedbackEmail(context) },
            )
            AppRow(
                title = "Rate on Google Play",
                subtitle = "A rating helps other people find Meru",
                onClick = { openPlayStore(context) },
            )
            AppRow(
                title = "Check for updates",
                subtitle = updateLine,
                onClick = {
                    val app = context.applicationContext as? com.chiraglabs.meru.MeruApp
                    if (com.chiraglabs.meru.BuildConfig.DEBUG) {
                        app?.appUpdateHelper?.simulateUpdateAvailableForTesting()
                        updateLine = "Update banner shown (debug)"
                    } else {
                        updateLine = "Checking…"
                        app?.appUpdateHelper?.checkForUpdate { hasUpdate ->
                            updateLine = if (hasUpdate) "An update is ready · see the banner at the top" else "Meru is up to date"
                        }
                    }
                },
            )
        }

        // ── The promise ──
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Diya, contentDescription = null, tint = InkSaffron.SaffronDeep, modifier = Modifier.size(36.dp))
            Text("The effort is the reward.", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold), color = ink, modifier = Modifier.padding(top = 6.dp))
            Text(
                "Everything stays on this device; only voice, when you use it, goes online. No accounts, no cloud, no tracking.",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                color = ink2,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text("VERSION ${com.chiraglabs.meru.BuildConfig.VERSION_NAME.uppercase()}", style = MeruMono.kicker.copy(fontSize = 11.sp), color = ink2, modifier = Modifier.padding(top = 6.dp))
        }
    }

    val app = context.applicationContext as com.chiraglabs.meru.MeruApp
    if (pickReminder) {
        com.chiraglabs.meru.ui.calendar.UsualReminderSheet(
            usualReminder,
            onPick = { lead -> pickReminder = false; scope.launch { app.settings.setRemindBefore(lead) } },
            onDismiss = { pickReminder = false },
        )
    }
    if (pickTarget) com.chiraglabs.meru.ui.calendar.NewEventsSheet(app.calendarEditor, app.googleCalendar, onDismiss = { pickTarget = false })
    if (pickLanding) {
        val tabs = LandingTab.entries.filter { it.route in AppTabs.routes }
        ChoiceSheet(
            title = "Open the app on",
            options = tabs.map { it.label to null },
            selected = tabs.indexOf(state.defaultLandingTab).coerceAtLeast(0),
            onPick = { i -> vm.setDefaultLandingTab(tabs[i]) },
            onDismiss = { pickLanding = false },
        )
    }
    if (pickEvening) {
        com.chiraglabs.meru.ui.components.TimeOfDayDialog(
            title = "Evening plan",
            initialMinutes = eveningMinute,
            onConfirm = { m ->
                pickEvening = false
                scope.launch {
                    notifPrefs.setEveningMinute(m)
                    com.chiraglabs.meru.notifications.NotificationScheduler(context).rescheduleAll()
                }
            },
            onDismiss = { pickEvening = false },
        )
    }
    if (showOnTimePicker) {
        com.chiraglabs.meru.ui.components.TimeOfDayDialog(
            title = "Dark from",
            initialMinutes = state.darkScheduleOn,
            onConfirm = { minutes ->
                if (minutes == state.darkScheduleOff) {
                    // Equal times would leave the schedule empty.
                    Toast.makeText(context, "Start and end times can’t be the same", Toast.LENGTH_SHORT).show()
                } else {
                    vm.setDarkScheduleOn(minutes)
                    showOnTimePicker = false
                }
            },
            onDismiss = { showOnTimePicker = false },
        )
    }
    if (showOffTimePicker) {
        com.chiraglabs.meru.ui.components.TimeOfDayDialog(
            title = "Light from",
            initialMinutes = state.darkScheduleOff,
            onConfirm = { minutes ->
                if (minutes == state.darkScheduleOn) {
                    Toast.makeText(context, "Start and end times can’t be the same", Toast.LENGTH_SHORT).show()
                } else {
                    vm.setDarkScheduleOff(minutes)
                    showOffTimePicker = false
                }
            },
            onDismiss = { showOffTimePicker = false },
        )
    }
    if (showTrimDialog) {
        val options = listOf(0 to "Forever", 90 to "90 days", 180 to "180 days", 365 to "365 days")
        var selected by rememberSaveable { mutableStateOf(state.trimCompletionHistoryDays) }
        MeruAlertDialog(
            onDismissRequest = { showTrimDialog = false },
            title = { Text("Keep finished tasks for", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    options.forEach { (days, label) ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
                                .selectable(selected = selected == days, role = Role.RadioButton) { selected = days },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected == days, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = ink, unselectedColor = Roles.ink3))
                            Spacer(Modifier.width(8.dp))
                            Text(label, style = MaterialTheme.typography.bodyMedium, color = ink)
                        }
                    }
                    Text(
                        "A shorter window removes older Logbook entries for good. Your task list isn’t touched.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ink2,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
            confirmButton = { MeruDialogPrimaryButton(text = "Save", onClick = { vm.setTrimCompletionHistoryDays(selected); showTrimDialog = false }) },
            dismissButton = { MeruDialogDismissButton(onClick = { showTrimDialog = false }) },
        )
    }
    if (showYourDaySheet) {
        YourDaySheet(
            moments = state.moments,
            momentUse = state.momentUse,
            onSave = vm::saveMoment,
            onDelete = vm::deleteMoment,
            onDismiss = { showYourDaySheet = false },
        )
    }
    if (showHours) {
        val today = LocalDate.now()
        com.chiraglabs.meru.ui.calendar.HoursSheet(
            planning, state.moments, today, is24Hour,
            onSave = { hours, works, remind ->
                planHours.save(hours)
                works?.let { planHours.work(today, it) }
                planHours.remind(remind)
                showHours = false
            },
            onDismiss = { showHours = false },
        )
    }
}

/** "Automatic · last copy today, 3:12 am", "Off · last copy Oct 12", "Not set up". */
internal fun backupSummary(b: BackupState, is24: Boolean, now: LocalDate = LocalDate.now()): String {
    val last = b.lastAt?.let { at ->
        val z = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
        val day = when (z.toLocalDate()) {
            now -> "today"
            now.minusDays(1) -> "yesterday"
            else -> DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()).format(z)
        }
        "last copy $day, " + clockWords(z.hour * 60 + z.minute, is24)
    }
    return when {
        b.auto && b.folder != null && b.failures >= 2 -> "Didn’t save the last ${b.failures} times · fix it here"
        b.auto && b.folder != null -> "Automatic · " + (last ?: "first copy tonight")
        last != null -> "Off · $last"
        else -> "Not set up · keep nightly copies in a folder you pick"
    }
}

@Composable
private fun SubLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun ScheduleTime(label: String, time: String, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClickLabel = "Change", onClick = onClick).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$label ", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
        Text(time, style = MeruMono.kicker.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun RowScope.FontCard(font: AppFont, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .weight(1f)
            .height(64.dp)
            .elevation(if (selected) Elevation.E2 else Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, shape) else Modifier)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        androidx.compose.foundation.text.BasicText(
            "Aa 6:40",
            style = MaterialTheme.typography.titleLarge.copy(fontFamily = fontFamilyFor(font), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface),
            maxLines = 1,
            softWrap = false,
            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 20.sp),
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Text(
            font.title,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun SoundRow(option: TimerChimeOption, selected: Boolean, playing: Boolean, onPick: () -> Unit, onPreview: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).selectable(selected = selected, role = Role.RadioButton, onClick = onPick).padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(20.dp).clip(CircleShape)
                    .border(if (selected) 6.dp else 2.dp, if (selected) MaterialTheme.colorScheme.onSurface else Roles.ink3, CircleShape),
            )
            Column(Modifier.weight(1f)) {
                Text(option.title, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
                Text(option.subtitle, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = if (playing) "Stop" else "Play ${option.title}", onClick = onPreview),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                Icon(if (playing) StopGlyph else PlayGlyph, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(11.dp))
            }
        }
    }
}

@Composable
internal fun SwitchRow(title: String, subtitle: String, checked: Boolean, divider: Boolean = true, onChange: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        if (divider) com.chiraglabs.meru.ui.components.Hairline()
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
                .heightIn(min = 58.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 1.dp))
            }
            MeruSwitch(checked = checked, onCheckedChange = null)
        }
    }
}

private fun glyph(name: String, path: String, fill: Boolean, width: Float = 2f): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
        pathData = addPathNodes(path),
        fill = if (fill) SolidColor(Color.Black) else null,
        stroke = if (fill) null else SolidColor(Color.Black),
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ).build()

private val Diya by lazy { glyph("Diya", "M12 3v3M5.6 7.6l2.1 2.1M18.4 7.6l-2.1 2.1M3 17h18M7 17a5 5 0 0 1 10 0M8 21h8", fill = false, width = 1.8f) }
private val PlayGlyph by lazy { glyph("Play", "M7 4.5v15l12-7.5z", fill = true) }
private val StopGlyph by lazy { glyph("Stop", "M6 6h12v12H6z", fill = true) }

/** Shares every file produced by DataExporter.toCsvFiles as one send. */
internal suspend fun shareExportFiles(context: Context, files: Map<String, String>, mimeType: String) {
    val stamp = System.currentTimeMillis()
    val uris = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val dir = exportDir(context)
        cleanupStaleExports(context)
        files.map { (key, content) ->
            val name = "meru_" + key.substringBeforeLast('.') + "_" + stamp + ".csv"
            val file = java.io.File(dir, name)
            file.writeText(content)
            androidx.core.content.FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
        }
    }
    startShareIntent(context, uris, mimeType)
}

/** Exports live in their own cache subdirectory so the FileProvider never
 *  needs to expose the whole cache. */
private fun exportDir(context: Context): java.io.File =
    java.io.File(context.cacheDir, "exports").apply { mkdirs() }

/** Deletes exports older than a day so the cache can't grow unbounded, while
 *  never touching recent files an in-flight share sheet may still be reading. */
private fun cleanupStaleExports(context: Context) {
    val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
    exportDir(context).listFiles()
        ?.filter { it.name.startsWith("meru_") && it.lastModified() < cutoff }
        ?.forEach { it.delete() }
}

private fun startShareIntent(context: Context, uris: List<android.net.Uri>, mimeType: String) {
    try {
        val intent = if (uris.size == 1) {
            android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(android.content.Intent.EXTRA_STREAM, uris.first())
            }
        } else {
            android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE).apply {
                type = mimeType
                putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, ArrayList(uris))
            }
        }
        intent.putExtra(android.content.Intent.EXTRA_SUBJECT, "Meru Data Export")
        intent.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // clipData grants the chooser permission to render a preview/mime.
        intent.clipData = android.content.ClipData.newRawUri("Meru Data Export", uris.first())
        context.startActivity(android.content.Intent.createChooser(intent, "Export Meru Data"))
    } catch (_: android.content.ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "No app can receive this export", android.widget.Toast.LENGTH_SHORT).show()
    }
}

private fun sendFeedbackEmail(context: Context) {
    val versionName = com.chiraglabs.meru.BuildConfig.VERSION_NAME
    val versionCode = com.chiraglabs.meru.BuildConfig.VERSION_CODE
    val osVersion = Build.VERSION.RELEASE
    val sdkInt = Build.VERSION.SDK_INT
    val deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}"

    val subject = "[Meru Feedback] v$versionName"
    val body = """
        Hi,

        [Write your feedback or bug report here]


        ──────────────────────────
        Diagnostic Info (auto-generated)
        App Version: $versionName ($versionCode)
        Android: $osVersion (API $sdkInt)
        Device: $deviceModel
        ──────────────────────────
    """.trimIndent()

    // Subject and body ride in the mailto: URI itself — several mail apps
    // (Gmail among them) ignore EXTRA_TEXT on ACTION_SENDTO, which dropped the
    // diagnostic block. Extras are kept too for apps that do read them.
    val uri = Uri.parse(
        "mailto:chiraglabscontact@gmail.com" +
            "?subject=" + Uri.encode(subject) +
            "&body=" + Uri.encode(body),
    )
    val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
    }

    // No chooser: a chooser always "succeeds" (even with no mail app), so
    // the fallback toast below could never show.
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No email app found on your device", Toast.LENGTH_SHORT).show()
    }
}

private fun openPlayStore(context: Context) {
    val packageName = context.packageName
    val marketUri = Uri.parse("market://details?id=$packageName")
    val webUri = Uri.parse("https://play.google.com/store/apps/details?id=$packageName")

    val marketIntent = Intent(Intent.ACTION_VIEW, marketUri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
    }

    try {
        context.startActivity(marketIntent)
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent(Intent.ACTION_VIEW, webUri))
    }
}

