package com.chiraglabs.meru.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.DEFAULT_MOMENTS
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.notifications.HabitNotifier
import com.chiraglabs.meru.notifications.NotifChannels
import com.chiraglabs.meru.notifications.NotifKind
import com.chiraglabs.meru.notifications.NotifPrefs
import com.chiraglabs.meru.notifications.NotificationScheduler
import com.chiraglabs.meru.ui.components.AppPanel
import com.chiraglabs.meru.ui.meru.meruHero
import com.chiraglabs.meru.ui.components.AppRow
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.components.SectionLabel
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import kotlinx.coroutines.launch

/**
 * Settings › Notifications (NotifSettings board, with the review board's
 * changes: "Android settings" in place of "See how they look", planning and
 * backup rows hidden until they exist, Focus timer shown as always on).
 */
@Composable
fun NotificationsPage(onBack: () -> Unit, onOpenMeru: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { NotifPrefs(context) }
    val on by prefs.all.collectAsState(initial = NotifKind.entries.associateWith { true })
    val quiet by prefs.quiet.collectAsState(initial = true)
    val master by prefs.master.collectAsState(initial = true)
    val moments by (context.applicationContext as MeruApp).repository.watched.moments.collectAsState(initial = DEFAULT_MOMENTS)
    val is24 = rememberIs24Hour()
    // Meru on: its board ("Settings › Notifications, Meru on") replaces the kinds it handles.
    val meruOn by remember { com.chiraglabs.meru.meru.MeruPrefs(context).on }.collectAsState(initial = remember { com.chiraglabs.meru.meru.MeruPrefs.isOnNow(context) })

    val nm = context.getSystemService(android.app.NotificationManager::class.java)
    val am = context.getSystemService(android.app.AlarmManager::class.java)
    fun allowedNow() = androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
    fun exactNow() = am.canScheduleExactAlarms()
    var allowed by remember { mutableStateOf(allowedNow()) }
    var exact by remember { mutableStateOf(exactNow()) }
    var dnd by remember { mutableStateOf(nm.isNotificationPolicyAccessGranted) }
    var muted by remember { mutableStateOf(NotifKind.entries.filterNot { NotifChannels.allowedBySystem(context, it) }.toSet()) }
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        allowed = granted
        // Once denied, Android stops showing its dialog and refuses at once:
        // send them to the app's notification settings instead.
        if (!granted) {
            context.startActivity(
                android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        NotifChannels.ensure(context)
        allowed = allowedNow()
        val e = exactNow()
        if (e && !exact) NotificationScheduler(context).rescheduleAll()
        exact = e
        dnd = nm.isNotificationPolicyAccessGranted
        muted = NotifKind.entries.filterNot { NotifChannels.allowedBySystem(context, it) }.toSet()
    }
    androidx.activity.compose.BackHandler(onBack = onBack)

    fun openAppSettings() {
        context.startActivity(
            android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }

    fun toggle(kind: NotifKind, value: Boolean) {
        scope.launch {
            prefs.set(kind, value)
            NotificationScheduler(context).rescheduleAll()
        }
    }

    val sorted = moments.sortedBy { it.minuteOfDay }
    val wake = sorted.firstOrNull()
    val bed = sorted.lastOrNull()

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 32.dp),
    ) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("SETTINGS", style = MeruMono.kicker.copy(fontSize = 12.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            "Notifications",
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp).semantics { heading() },
        )
        Text(
            if (meruOn) "Meru has your reminders now. What it doesn’t handle is here."
            else "One nudge per moment, never repeated. Each switch here is also a channel in Android settings.",
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp),
        )

        if (meruOn) {
            HandedToMeru(onOpenMeru)
            SectionLabel("All")
        } else {
            Spacer(Modifier.height(16.dp))
        }
        // One switch for all of it; the kinds below keep their own settings for when it's back on.
        AppPanel {
            SwitchRow(
                title = "All notifications",
                subtitle = when {
                    meruOn && master -> "Off silences Meru’s card too. A running timer still shows its card."
                    meruOn -> "Everything is off, Meru’s card too. A running timer still shows its card."
                    master -> "Meru can remind you · each kind below can still be off"
                    else -> "Everything is off. A running timer still shows its card."
                },
                checked = master,
                divider = false,
            ) { v ->
                scope.launch {
                    prefs.setMaster(v)
                    if (!v) nm.activeNotifications
                        .filter { it.id != com.chiraglabs.meru.timer.SessionTimerService.FOCUS_NOTIFICATION_ID }
                        .forEach { n -> nm.cancel(n.id) }
                    NotificationScheduler(context).rescheduleAll()
                    if (v) com.chiraglabs.meru.meru.Meru.refreshAsync(context)
                }
            }
        }

        SectionLabel("Permissions")
        if (meruOn) AppPanel {
            MeruPermissionRow(allowed, if (allowed) "Notifications allowed" else "Notifications are off", if (allowed) "The card and its peeks can appear" else "Meru’s card can’t show until you allow them", divider = false) {
                if (android.os.Build.VERSION.SDK_INT >= 33) permission.launch(android.Manifest.permission.POST_NOTIFICATIONS) else openAppSettings()
            }
            MeruPermissionRow(exact, if (exact) "Exact alarms on" else "Exact alarms are off", if (exact) "Firm items and timers arrive on the minute" else "Firm items and timers may land a few minutes late") {
                context.startActivity(
                    android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + context.packageName)),
                )
            }
            MeruPermissionRow(dnd, "Do Not Disturb access", "So focus sessions can quiet other apps", okText = "Allowed") {
                context.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }
        } else AppPanel {
            PermissionRow(
                ok = allowed,
                title = if (allowed) "Notifications allowed" else "Notifications are off",
                subtitle = if (allowed) "Reminders can appear" else "Nothing reaches the shade until you allow it",
                divider = false,
                onFix = {
                    if (android.os.Build.VERSION.SDK_INT >= 33) permission.launch(android.Manifest.permission.POST_NOTIFICATIONS) else openAppSettings()
                },
            )
            PermissionRow(
                ok = exact,
                title = if (exact) "Exact alarms on" else "Exact alarms are off",
                subtitle = if (exact) "Reminders arrive on the minute" else "Reminders may land up to 10 min late",
                onFix = {
                    // With the package, Android opens the app's own switch, not the list of every app.
                    context.startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + context.packageName)),
                    )
                },
            )
            PermissionRow(
                ok = dnd,
                title = "Do Not Disturb access",
                subtitle = "So focus sessions can quiet other apps",
                onFix = { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) },
            )
        }

        if (meruOn) {
            SectionLabel("Focus and data")
            AppPanel(Modifier.alpha(if (master) 1f else 0.45f)) {
                AppRow(
                    title = NotifKind.TIMER.title,
                    subtitle = "The live card while a session runs · Android keeps it on",
                    value = "Always",
                    divider = false,
                )
                val tu = NotifKind.TIMES_UP
                SwitchRow(
                    title = tu.title,
                    subtitle = "Silent while the card is on · vibration is in Bead & card",
                    checked = on[tu] != false,
                    divider = true,
                ) { toggle(tu, it) }
                val bk = NotifKind.BACKUP
                SwitchRow(
                    title = bk.title,
                    subtitle = if (on[bk] != false && bk in muted && allowed) "Muted in Android settings" else bk.summary,
                    checked = on[bk] != false,
                    divider = true,
                ) { toggle(bk, it) }
            }
            NotifButtons(
                test = "Send a test peek",
                onTest = { scope.launch { com.chiraglabs.meru.meru.Meru.testPeek(context) } },
                onAndroid = ::openAppSettings,
                meru = true,
            )
            return@Column
        }

        SectionLabel("Habits")
        AppPanel(Modifier.alpha(if (master) 1f else 0.45f)) {
            listOf(NotifKind.HABIT, NotifKind.PACING, NotifKind.STEP, NotifKind.MORNING).forEachIndexed { i, kind ->
                KindRow(kind, on[kind] != false, kind in muted && allowed, divider = i > 0) { toggle(kind, it) }
            }
        }

        SectionLabel("Tasks and focus")
        AppPanel(Modifier.alpha(if (master) 1f else 0.45f)) {
            KindRow(NotifKind.TASK_DUE, on[NotifKind.TASK_DUE] != false, NotifKind.TASK_DUE in muted && allowed, divider = false) { toggle(NotifKind.TASK_DUE, it) }
            KindRow(NotifKind.OVERDUE, on[NotifKind.OVERDUE] != false, NotifKind.OVERDUE in muted && allowed) { toggle(NotifKind.OVERDUE, it) }
            // Android shows a running session's card whatever the app says, so this one isn't a switch.
            AppRow(
                title = NotifKind.TIMER.title,
                subtitle = "The live card while a session runs · Android keeps it on",
                value = "Always",
            )
            KindRow(NotifKind.TIMES_UP, on[NotifKind.TIMES_UP] != false, NotifKind.TIMES_UP in muted && allowed) { toggle(NotifKind.TIMES_UP, it) }
        }

        SectionLabel("Planning")
        AppPanel(Modifier.alpha(if (master) 1f else 0.45f)) {
            val evening by prefs.eveningMinute.collectAsState(initial = com.chiraglabs.meru.notifications.EVENING_PLAN_MINUTE)
            val k = NotifKind.EVENING_PLAN
            SwitchRow(
                title = k.title,
                subtitle = if (on[k] != false && k in muted && allowed) "Muted in Android settings" else clockWords(evening, is24) + " · shape tomorrow in a minute",
                checked = on[k] != false,
                divider = false,
            ) { toggle(k, it) }
            val lb = NotifKind.LOOK_BACK
            SwitchRow(
                title = lb.title,
                subtitle = if (on[lb] != false && lb in muted && allowed) "Muted in Android settings" else "Sunday ${clockWords(com.chiraglabs.meru.notifications.LOOK_BACK_MINUTE, is24)} · drift and next week’s focus, on Effort",
                checked = on[lb] != false,
                divider = true,
            ) { toggle(lb, it) }
            val bk = NotifKind.BACKUP
            SwitchRow(
                title = bk.title,
                subtitle = if (on[bk] != false && bk in muted && allowed) "Muted in Android settings" else bk.summary,
                checked = on[bk] != false,
                divider = true,
            ) { toggle(bk, it) }
        }

        SectionLabel("Quiet")
        AppPanel(Modifier.alpha(if (master) 1f else 0.45f)) {
            val range = if (wake != null && bed != null) {
                "From ${bed.name} (${clockWords(bed.minuteOfDay, is24)}) to ${wake.name} (${clockWords(wake.minuteOfDay, is24)}). "
            } else ""
            SwitchRow(
                title = "Quiet at night",
                subtitle = range + "Pacing, steps and digests wait for morning; a nudge you planned at night comes without sound.",
                checked = quiet,
                divider = false,
            ) { v -> scope.launch { prefs.setQuiet(v) } }
        }

        NotifButtons(
            test = "Send a test reminder",
            onTest = { scope.launch { HabitNotifier.test(context) } },
            onAndroid = ::openAppSettings,
            meru = false,
        )
    }
}

/**
 * The page's two buttons. Without Meru they sit side by side (NotifSettings
 * board); with Meru on they stack, test peek in ink over Android settings on
 * the sunken neutral (Notifications, Meru on board).
 */
@Composable
private fun NotifButtons(test: String, onTest: () -> Unit, onAndroid: () -> Unit, meru: Boolean) {
    val ink = MaterialTheme.colorScheme.onSurface
    val paper = MaterialTheme.colorScheme.background
    val style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
    if (meru) {
        val shape = RoundedCornerShape(18.dp)
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.fillMaxWidth().height(52.dp).clip(shape).background(ink).clickable(role = Role.Button, onClick = onTest),
                contentAlignment = Alignment.Center,
            ) { Text(test, color = paper, style = style) }
            Box(
                Modifier.fillMaxWidth().height(52.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(role = Role.Button, onClick = onAndroid),
                contentAlignment = Alignment.Center,
            ) { Text("Android settings", color = ink, style = style) }
        }
        return
    }
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val shape = RoundedCornerShape(16.dp)
        Box(
            Modifier
                .weight(1f)
                .heightIn(min = 50.dp)
                .elevation(Elevation.E2, shape)
                .clip(shape)
                .background(ink)
                .clickable(role = Role.Button, onClick = onTest)
                .padding(horizontal = 10.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(test, color = paper, textAlign = TextAlign.Center, style = style)
        }
        Box(
            Modifier
                .weight(1f)
                .heightIn(min = 50.dp)
                .elevation(Elevation.E1, shape)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .clickable(role = Role.Button, onClick = onAndroid)
                .padding(horizontal = 10.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("Android settings", color = ink, textAlign = TextAlign.Center, style = style)
        }
    }
}

/** "Handed to Meru": what the card now carries, and the way to its settings. */
@Composable
private fun HandedToMeru(onOpenMeru: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 16.dp)
            .fillMaxWidth()
            .meruHero(shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            com.chiraglabs.meru.ui.meru.HeroMark(36.dp, 18.dp)
            Text(
                "Handed to Meru",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold),
                color = com.chiraglabs.meru.ui.meru.HeroInk,
                modifier = Modifier.semantics { heading() },
            )
        }
        Text(
            "Habit reminders, pacing, steps, the morning check-in, task deadlines, the overdue digest, the evening plan and the Sunday look-back now come as one quiet card.",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
            color = com.chiraglabs.meru.ui.meru.HeroInk.copy(alpha = 0.76f),
        )
        com.chiraglabs.meru.ui.meru.HeroPill("Bead & card settings", onClick = onOpenMeru)
    }
}

@Composable
private fun KindRow(kind: NotifKind, checked: Boolean, mutedInAndroid: Boolean, divider: Boolean = true, onChange: (Boolean) -> Unit) {
    SwitchRow(
        title = kind.title,
        subtitle = if (checked && mutedInAndroid) "Muted in Android settings" else kind.summary,
        checked = checked,
        divider = divider,
        onChange = onChange,
    )
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, divider: Boolean, onChange: (Boolean) -> Unit) {
    AppRow(
        title = title,
        subtitle = subtitle,
        divider = divider,
        onClick = { onChange(!checked) },
        trailing = { MeruSwitch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.semantics(mergeDescendants = true) {},
    )
}

/**
 * A permission: an ink tick on the sunken neutral when granted; a saffron "!"
 * with Turn on when not, since fixing it is the next action.
 */
@Composable
private fun PermissionRow(ok: Boolean, title: String, subtitle: String, divider: Boolean = true, onFix: () -> Unit) {
    val dark = isDarkScheme
    val okBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val okFg = MaterialTheme.colorScheme.onSurface
    val warnBg = if (dark) Color(0xFF4A3214) else Color(0xFFFCEBD3)
    val warnFg = if (dark) Color(0xFFF5B562) else Color(0xFF8A4B00)
    Column(Modifier.fillMaxWidth()) {
        if (divider) com.chiraglabs.meru.ui.components.Hairline()
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(if (ok) okBg else warnBg),
                contentAlignment = Alignment.Center,
            ) {
                if (ok) {
                    Icon(Icons.Rounded.Check, null, tint = okFg, modifier = Modifier.size(16.dp))
                } else {
                    Text("!", color = warnFg, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
            if (!ok) {
                Spacer(Modifier.width(8.dp))
                val shape = RoundedCornerShape(12.dp)
                Box(
                    Modifier
                        .heightIn(min = 44.dp)
                        .clip(shape)
                        .clickable(role = Role.Button, onClick = onFix),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .height(36.dp)
                            .clip(shape)
                            .background(MaterialTheme.colorScheme.onSurface)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Turn on", color = MaterialTheme.colorScheme.background, style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold))
                    }
                }
            }
        }
    }
}

/** "Allowed · 7 kinds on · quiet at night" for the Settings row. */
fun notificationsSummary(allowed: Boolean, on: Map<NotifKind, Boolean>, quiet: Boolean): String {
    if (!allowed) return "Blocked · tap to allow"
    val count = NotifKind.entries.count { on[it] != false }
    return listOfNotNull("Allowed", "$count kinds on", if (quiet) "quiet at night" else null).joinToString(" · ")
}

/**
 * A permission with Meru on (Notifications, Meru on board): words left, a tick
 * on the right, or [okText] when it isn't needed for the card; Turn on when not.
 */
@Composable
private fun MeruPermissionRow(ok: Boolean, title: String, subtitle: String, divider: Boolean = true, okText: String? = null, onFix: () -> Unit) {
    AppRow(
        title = title,
        subtitle = subtitle,
        divider = divider,
        modifier = Modifier.semantics(mergeDescendants = true) {},
        trailing = {
            when {
                ok && okText != null -> Text(okText, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                ok -> Box(
                    Modifier.size(30.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Check, "Allowed", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(15.dp)) }
                else -> {
                    val shape = RoundedCornerShape(12.dp)
                    Box(Modifier.heightIn(min = 44.dp).clip(shape).clickable(role = Role.Button, onClick = onFix), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier.height(36.dp).clip(shape).background(MaterialTheme.colorScheme.onSurface).padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Turn on", color = MaterialTheme.colorScheme.background, style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold))
                        }
                    }
                }
            }
        },
    )
}
