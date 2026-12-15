package com.chiraglabs.meru.ui.settings

import android.app.NotificationManager
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.DEFAULT_MOMENTS
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.meru.Bead
import com.chiraglabs.meru.meru.BeadEdge
import com.chiraglabs.meru.meru.BeadState
import com.chiraglabs.meru.meru.Meru
import com.chiraglabs.meru.meru.MeruClock
import com.chiraglabs.meru.meru.MeruEngine
import com.chiraglabs.meru.meru.MeruLevel
import com.chiraglabs.meru.meru.MeruNotifier
import com.chiraglabs.meru.meru.MeruPrefs
import com.chiraglabs.meru.meru.MeruSource
import com.chiraglabs.meru.notifications.LOOK_BACK_MINUTE
import com.chiraglabs.meru.notifications.NotifPrefs
import com.chiraglabs.meru.ui.components.RadioCard
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.SheetScaffold
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.meru.HeroInk
import com.chiraglabs.meru.ui.meru.HeroMark
import com.chiraglabs.meru.ui.meru.HeroPill
import com.chiraglabs.meru.ui.meru.LevelCards
import com.chiraglabs.meru.ui.meru.LevelWords
import com.chiraglabs.meru.ui.meru.MalaDots
import com.chiraglabs.meru.ui.meru.MeruCap
import com.chiraglabs.meru.ui.meru.MeruPanel
import com.chiraglabs.meru.ui.meru.MeruRow
import com.chiraglabs.meru.ui.meru.MeruValue
import com.chiraglabs.meru.ui.meru.OverApps
import com.chiraglabs.meru.ui.meru.SettingsBead
import com.chiraglabs.meru.ui.meru.malaWords
import com.chiraglabs.meru.ui.meru.meruHero
import com.chiraglabs.meru.ui.meru.notificationsOn
import com.chiraglabs.meru.ui.meru.openAppNotificationSettings
import com.chiraglabs.meru.ui.meru.quietRange
import com.chiraglabs.meru.ui.meru.rememberNotificationAsk
import com.chiraglabs.meru.ui.meru.text
import com.chiraglabs.meru.ui.meru.wakeWords
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.isDarkScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/** What the hero card says: today's mala, what's left, the last peek, the tuck. */
private data class MeruToday(
    val beads: List<Bead> = emptyList(),
    val left: Int = 0,
    val lastPeek: Long? = null,
    val tuckedUntil: Long = 0L,
    val now: Long = 0L,
    /** "digital sunset": the habit Close the day folds in, if one is due near it. */
    val evening: String? = null,
    /** Each habit's hue as the dark theme draws it: the hero is dark in both themes. */
    val darkHues: Map<String, Int> = emptyMap(),
)

/**
 * Settings › Bead & card (16 Nov, audit canvas "Settings, simpler"): the hero
 * with Tuck 1 h; a row only when something blocks the card; the bead, How
 * often, Check-ins and More options; Turn off. More options folds the rest. Shown only while Meru is on; with Meru off the
 * Settings row opens the setup instead. With the bead off (or on a phone that
 * can't show it) the page reads as 0.2's: the card alone.
 * [onOpenOverApps]: the Over other apps step, when Android hasn't allowed it.
 */
@Composable
fun MeruSettingsPage(onBack: () -> Unit, onTurnedOff: () -> Unit, onOpenOverApps: () -> Unit, onOpenUsage: () -> Unit = {}, onOpenTuckApps: () -> Unit = {}) {
    val context = LocalContext.current
    val app = context.applicationContext as MeruApp
    val scope = rememberCoroutineScope()
    val prefs = remember { MeruPrefs(context) }
    val notif = remember { NotifPrefs(context) }
    val level by prefs.level.collectAsState(initial = MeruLevel.BALANCED)
    val morning by prefs.morningOn.collectAsState(initial = true)
    val evening by prefs.eveningOn.collectAsState(initial = true)
    val lookBack by prefs.lookBackOn.collectAsState(initial = true)
    val stepBack by prefs.stepBackOn.collectAsState(initial = true)
    val betterTimes by prefs.betterTimesOn.collectAsState(initial = true)
    val tuckSet by prefs.tuckApps.collectAsState(initial = null)
    var usageOk by remember { mutableStateOf(com.chiraglabs.meru.meru.MeruPauses.granted(context)) }
    var tuckCount by remember { mutableStateOf<Int?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { usageOk = com.chiraglabs.meru.meru.MeruPauses.granted(context) }
    LaunchedEffect(tuckSet) {
        tuckCount = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.chiraglabs.meru.meru.MeruPauses.tuckList(context, tuckSet).size }
    }
    val memory by prefs.memory.collectAsState(initial = null)
    val eveningMinute by notif.eveningMinute.collectAsState(initial = com.chiraglabs.meru.notifications.EVENING_PLAN_MINUTE)
    val quietOn by notif.quiet.collectAsState(initial = true)
    val master by notif.master.collectAsState(initial = true)
    val moments by app.repository.watched.moments.collectAsState(initial = DEFAULT_MOMENTS)
    val beadOn by prefs.beadOn.collectAsState(initial = MeruPrefs.beadOnNow(context))
    val insideLoaded by prefs.insideToo.collectAsState<Boolean, Boolean?>(initial = null)
    val insideToo = insideLoaded ?: false
    val edge by prefs.edge.collectAsState(initial = MeruPrefs.edgeNow(context))
    val size by prefs.size.collectAsState(initial = MeruPrefs.SIZE_STANDARD)
    val offerable = remember { OverApps.offerable(context) }
    var overlayOk by remember { mutableStateOf(OverApps.allowed(context)) }
    // The bead is out (or will be at the next change): the page speaks of blooms, not peeks.
    val bead = offerable && beadOn && overlayOk
    var moreOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var pickCheckIns by remember { mutableStateOf(false) }
    var pickSize by remember { mutableStateOf(false) }
    var pickOpensOn by remember { mutableStateOf(false) }
    var opensOnTasks by remember { mutableStateOf(MeruPrefs.opensOnTasksNow(context)) }
    val is24 = rememberIs24Hour()
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant

    var today by remember { mutableStateOf(MeruToday()) }
    // The page body waits for today's mala and the switches, then fades in once:
    // drawn with placeholders first, the hero grew a tail and pushed the page down.
    var todayLoaded by remember { mutableStateOf(false) }
    val ready = todayLoaded && insideLoaded != null
    val bodyAlpha = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(ready) { if (ready) bodyAlpha.animateTo(1f, com.chiraglabs.meru.ui.theme.MotionTokens.enterTween(160)) }
    var tick by remember { mutableIntStateOf(0) }
    var allowed by remember { mutableStateOf(notificationsOn(context)) }
    var cardChannelOn by remember { mutableStateOf(cardChannelOn(context)) }
    var pickLevel by remember { mutableStateOf(false) }
    val ask = rememberNotificationAsk(onAllowed = { allowed = true; Meru.refreshAsync(context) }, onRefused = {})

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        allowed = notificationsOn(context)
        cardChannelOn = cardChannelOn(context)
        overlayOk = OverApps.allowed(context)
        tick++
    }
    LaunchedEffect(tick, memory, level, eveningMinute) {
        today = withContext(Dispatchers.Default) {
            runCatching {
                val loaded = MeruSource.load(context)
                val mem = memory ?: prefs.memory()
                val frame = MeruEngine.decide(loaded.inputs, mem)
                val i = loaded.inputs
                val beads = frame.card.mala.orEmpty()
                val window = i.level.bundleMinutes
                val joins = i.items.firstOrNull { !it.isTask && !it.done && it.nudgeAt != null && it.nudgeAt in (i.eveningMinute - window)..(i.eveningMinute + window) }
                MeruToday(
                    beads = beads,
                    left = if (beads.isNotEmpty()) beads.count { it.state == BeadState.OPEN } else i.items.count { !it.done },
                    lastPeek = mem.lastBloomAt?.takeIf { it >= i.today && it <= i.now },
                    tuckedUntil = mem.tuckedUntil,
                    now = i.now,
                    evening = joins?.title?.lowercase(),
                    darkHues = loaded.darkHues,
                )
            }.getOrDefault(MeruToday())
        }
        todayLoaded = true
    }
    BackHandler(onBack = onBack)

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 30.dp),
    ) {
        Row(Modifier.padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = ink) }
            Text("Bead & card", style = text(22f, 28f, FontWeight.ExtraBold), color = ink, modifier = Modifier.semantics { heading() })
        }

        if (!ready) return@Column
        Column(Modifier.graphicsLayer { alpha = bodyAlpha.value }) {
            Hero(
                today = today,
                level = level,
                is24 = is24,
                where = if (bead) (if (edge == BeadEdge.LEFT) "Left edge" else "Right edge") else null,
                onTuck = {
                    scope.launch {
                        val tucked = today.tuckedUntil > today.now
                        val now = MeruClock.now(context)
                        Meru.update(context) { if (tucked) MeruEngine.wake(it) else MeruEngine.tuck(it, now) }
                        tick++
                    }
                },
            )

            // 16 Nov, "Settings, simpler" board: only what blocks the card gets a row, with its fix.
            val blocked: Pair<String, () -> Unit>? = when {
                !allowed -> "The card can’t show until you allow them" to ask
                // "All notifications" off in Settings › Notifications silences the card too (Gap check).
                !master -> "All notifications are off in Meru, so there’s no card" to {
                    scope.launch {
                        notif.setMaster(true)
                        app.notifications.rescheduleAll()
                        tick++
                    }
                }
                !cardChannelOn -> "Meru’s card is off in Android settings" to {
                    context.startActivity(
                        Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                            .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, MeruNotifier.CH_CARD),
                    )
                }
                else -> null
            }
            if (blocked != null) {
                MeruPanel(Modifier.padding(top = 14.dp)) {
                    MeruRow("Notifications are off", blocked.first, divider = false) { FixButton(onClick = blocked.second) }
                }
            }

            // The four things people change. Everything else folds under More options.
            MeruPanel(Modifier.padding(top = if (blocked != null) 10.dp else 14.dp)) {
                if (offerable) {
                    SettingsSwitchRow(
                        "Bead over other apps",
                        if (bead) "Rests at the edge. Drag it to move it" else "Off: the card stays in your notifications",
                        bead,
                        divider = false,
                    ) { v ->
                        when {
                            !v -> OverApps.choose(context, false)
                            overlayOk -> OverApps.choose(context, true)
                            // Android hasn't allowed it yet: the step explains where the switch is.
                            else -> onOpenOverApps()
                        }
                    }
                }
                MeruRow("How often", LevelWords.short(level), divider = offerable, onClick = { pickLevel = true }) { MeruValue(LevelWords.title(level)) }
                val checkIns = checkInWords(morning, evening && level != MeruLevel.LIGHT, lookBack)
                MeruRow("Check-ins", checkIns, divider = true, onClick = { pickCheckIns = true })
                val turn by androidx.compose.animation.core.animateFloatAsState(
                    if (moreOpen) 180f else 0f,
                    com.chiraglabs.meru.ui.theme.MotionTokens.sheetIn(),
                    label = "more.chevron",
                )
                MeruRow(
                    "More options",
                    if (moreOpen) null else if (bead) "Size, the card, app switches, suggestions" else "Suggestions",
                    divider = true,
                    onClick = { moreOpen = !moreOpen },
                    modifier = Modifier.semantics { stateDescription = if (moreOpen) "Expanded" else "Collapsed" },
                ) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        null,
                        tint = ink2,
                        modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = turn },
                    )
                }
            }
            // Fast one way: opens easing out, folds easing in.
            androidx.compose.animation.AnimatedVisibility(
                visible = moreOpen,
                enter = androidx.compose.animation.expandVertically(com.chiraglabs.meru.ui.theme.MotionTokens.sheetIn(), expandFrom = Alignment.Top) +
                    androidx.compose.animation.fadeIn(com.chiraglabs.meru.ui.theme.MotionTokens.sheetIn()),
                exit = androidx.compose.animation.shrinkVertically(com.chiraglabs.meru.ui.theme.MotionTokens.sheetOut(), shrinkTowards = Alignment.Top) +
                    androidx.compose.animation.fadeOut(com.chiraglabs.meru.ui.theme.MotionTokens.sheetOut()),
            ) {
                Column {
                    if (bead) {
                        MeruCap("BEAD AND CARD")
                        MeruPanel {
                            MeruRow("Size", "Large is easier to see and tap", divider = false, onClick = { pickSize = true }) {
                                MeruValue(if (size == MeruPrefs.SIZE_LARGE) "Large" else "Standard")
                            }
                            // 5 Nov: the card's first page. A bloom still opens the page of what bloomed.
                            MeruRow("Card opens on", "A bloom opens the page of what bloomed", divider = true, onClick = { pickOpensOn = true }) {
                                MeruValue(if (opensOnTasks) "Tasks" else "Habits")
                            }
                            SettingsSwitchRow(
                                "Inside Meru too",
                                if (insideToo) "On: it rests over Meru as well" else "Off: Today already shows what is left",
                                insideToo,
                                divider = true,
                            ) { v -> scope.launch { prefs.setInsideToo(v); Meru.update(context) } }
                            MeruRow(
                                "Notice app switches",
                                if (usageOk) "Shows as you leave an app, not up to 10 min later" else "Off · it waits for the unlock or a call ending",
                                divider = true,
                                onClick = if (usageOk) ({ runCatching { context.startActivity(com.chiraglabs.meru.meru.MeruPauses.settingsIntent(context)) }; Unit }) else onOpenUsage,
                            ) { if (usageOk) MeruValue("Allowed") else FixButton(onClick = onOpenUsage) }
                            MeruRow(
                                "Tuck in these apps",
                                if (usageOk) "Hides while one is in front, then shows once you leave" else "Needs Notice app switches",
                                divider = true,
                                onClick = onOpenTuckApps,
                            ) { MeruValue(tuckCount?.let { n -> if (n == 1) "1 app" else "$n apps" } ?: "") }
                        }
                    }
                    MeruCap("SUGGESTIONS")
                    MeruPanel {
                        SettingsSwitchRow("Step back from strong habits", "Asks first, after 18 of 21 days on plan", stepBack, divider = false) { v ->
                            scope.launch { prefs.setStepBackOn(v) }
                        }
                        SettingsSwitchRow("Suggest better times", "On the morning card, once a week at most", betterTimes, divider = true) { v ->
                            scope.launch { prefs.setBetterTimesOn(v) }
                        }
                    }
                }
            }

            Text(
                if (quietOn) "Quiet ${quietRange(moments, is24)}, from your day’s moments. It never makes a sound."
                else "It never makes a sound.",
                style = text(12f, 17f),
                color = ink2,
                modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 10.dp),
            )

            Column(
                Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 18.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (isDarkScheme) InkSaffron.LiftedDark else InkSaffron.Settled)
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
            ) {
                Text("Turn them off and your reminders come back as they were, at the same times.", style = text(12.5f, 18f), color = ink2)
                Box(
                    Modifier
                        .padding(top = 2.dp)
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button) {
                            scope.launch {
                                Meru.setOn(context, false)
                                onTurnedOff()
                            }
                        },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        if (bead) "Turn off the bead and card" else "Turn off the card",
                        style = text(13f, 17f, FontWeight.ExtraBold),
                        color = if (isDarkScheme) InkSaffron.DangerDark else InkSaffron.Danger,
                    )
                }
            }
        }
    }

    if (pickSize) {
        ChoiceSheet(
            title = "Size",
            options = listOf("Standard" to "44 dp", "Large" to "56 dp"),
            selected = if (size == MeruPrefs.SIZE_LARGE) 1 else 0,
            onPick = { i -> scope.launch { prefs.setSize(i == 1); Meru.update(context) } },
            onDismiss = { pickSize = false },
        )
    }

    if (pickOpensOn) {
        ChoiceSheet(
            title = "Opens on",
            options = listOf("Habits" to null, "Tasks" to null),
            selected = if (opensOnTasks) 1 else 0,
            onPick = { i -> opensOnTasks = i == 1; MeruPrefs.setOpensOnTasks(context, i == 1) },
            onDismiss = { pickOpensOn = false },
        )
    }

    if (pickCheckIns) {
        MeruSheet(onDismissRequest = { pickCheckIns = false }) {
            SheetScaffold(title = "Check-ins", onClose = { pickCheckIns = false }, primaryLabel = "Done", onPrimary = { pickCheckIns = false }) {
                Text(
                    "Meru looks at the day with you at these times. Each one is a single card.",
                    style = text(13.5f, 20f),
                    color = ink2,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp),
                )
                MeruPanel {
                    SettingsSwitchRow("Morning summary", if (bead) "First unlock after Waking up" else "At Waking up, ${wakeWords(moments, is24)}", morning, divider = false) { v ->
                        scope.launch { prefs.setMorningOn(v); Meru.update(context) }
                    }
                    val light = level == MeruLevel.LIGHT
                    SettingsSwitchRow(
                        "Close the day",
                        when {
                            light -> "Not on Light touch: no evening check-in"
                            today.evening != null -> "${clockWords(eveningMinute, is24)}, joins ${today.evening}"
                            else -> "${clockWords(eveningMinute, is24)} · what’s left, then tomorrow"
                        },
                        evening && !light,
                        divider = true,
                        enabled = !light,
                    ) { v -> scope.launch { prefs.setEveningOn(v); Meru.update(context) } }
                    SettingsSwitchRow("Sunday look-back", "Sunday ${clockWords(LOOK_BACK_MINUTE, is24)} · your week", lookBack, divider = true) { v ->
                        scope.launch { prefs.setLookBackOn(v); Meru.update(context) }
                    }
                }
            }
        }
    }

    if (pickLevel) {
        MeruSheet(onDismissRequest = { pickLevel = false }) {
            SheetScaffold(title = "How often", onClose = { pickLevel = false }, primaryLabel = "Done", onPrimary = { pickLevel = false }) {
                Text(
                    // Pace04: the bead's words while it's out; the card's otherwise.
                    if (bead) "The bead rests at the edge of your screen. When something is due it opens like a lotus for a few seconds, then folds back. It never makes a sound."
                    else "When something is due, the card shows at the top of your screen for a few seconds. It never makes a sound.",
                    style = text(13.5f, 20f),
                    color = ink2,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp),
                )
                LevelCards(level, { l -> scope.launch { prefs.setLevel(l); Meru.update(context) } }, Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}

/** [where]: "Right edge" while the bead is out; null with the card alone (0.2's hero). */
@Composable
private fun Hero(today: MeruToday, level: MeruLevel, is24: Boolean, where: String?, onTuck: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    val tucked = today.tuckedUntil > today.now
    fun minuteOf(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).let { it.hour * 60 + it.minute }
    val left = if (today.left == 1) "1 left today" else "${today.left} left today"
    val line = when {
        where != null && tucked -> "$where · $left · tucked until ${clockWords(minuteOf(today.tuckedUntil), is24)}"
        where != null && today.lastPeek != null -> "$where · $left · last bloom at ${clockWords(minuteOf(today.lastPeek), is24)}"
        where != null -> "$where · $left · no bloom yet today"
        tucked -> "$left · tucked until ${clockWords(minuteOf(today.tuckedUntil), is24)}, no peeks"
        today.lastPeek != null -> "$left · last showed itself at ${clockWords(minuteOf(today.lastPeek), is24)}"
        else -> "$left · hasn’t shown itself yet today"
    }
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
            .fillMaxWidth()
            .meruHero(shape)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (where != null) {
            SettingsBead(
                open = today.beads.filter { it.state == BeadState.OPEN },
                hueOf = { b -> today.darkHues[b.key] ?: b.hue },
                dark = isDarkScheme,
                description = "The bead at rest, " + malaWords(today.beads).replaceFirstChar { it.lowercase() },
            )
        } else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HeroMark(44.dp, 22.dp)
            if (today.beads.isNotEmpty()) {
                MalaDots(
                    beads = today.beads.take(4),
                    size = 8.dp,
                    gap = 3.dp,
                    stroke = 1.5.dp,
                    ink = HeroInk,
                    missed = HeroInk.copy(alpha = 0.4f),
                    hueOf = { b -> (today.darkHues[b.key] ?: b.hue)?.let { androidx.compose.ui.graphics.Color(it) } },
                    description = malaWords(today.beads),
                )
            }
        }
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text("On · ${LevelWords.title(level)}", style = text(16f, 21f, FontWeight.ExtraBold), color = HeroInk)
            Text(line, style = text(12.5f, 18f), color = HeroInk.copy(alpha = 0.72f))
        }
        HeroPill(if (tucked) "Wake now" else "Tuck 1 h", onClick = onTuck)
    }
}

/** The app's usual choice sheet: radio cards, Done. */
@Composable
internal fun ChoiceSheet(title: String, options: List<Pair<String, String?>>, selected: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    MeruSheet(onDismissRequest = onDismiss) {
        SheetScaffold(title = title, onClose = onDismiss, primaryLabel = "Done", onPrimary = onDismiss) {
            Column(Modifier.padding(horizontal = 16.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                options.forEachIndexed { i, (name, line) ->
                    RadioCard(selected = i == selected, onClick = { onPick(i) }, title = name, subtitle = line)
                }
            }
        }
    }
}

/** "Turn on": the fix is the next action, so it's the ink pill. Also used on Tuck in these apps. */
@Composable
internal fun FixButton(onClick: () -> Unit) {
    // Screens04 .fix: 32 tall, fully round (16), 12 side padding; 44 dp touch target around it.
    val shape = RoundedCornerShape(16.dp)
    Box(Modifier.heightIn(min = 44.dp).clip(shape).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(
            Modifier.height(32.dp).clip(shape).background(MaterialTheme.colorScheme.onSurface).padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("Turn on", style = text(12.5f, 16f, FontWeight.ExtraBold), color = MaterialTheme.colorScheme.background)
        }
    }
}

/**
 * A switch row whose whole row is one toggleable switch, so TalkBack reads its
 * title, line and On or Off (MeruSwitch with a null onCheckedChange carries no state).
 */
@Composable
internal fun SettingsSwitchRow(title: String, line: String?, checked: Boolean, divider: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    MeruRow(
        title = title,
        line = line,
        divider = divider,
        modifier = Modifier
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .semantics { stateDescription = switchStateWords(checked) },
    ) { MeruSwitch(checked = checked, onCheckedChange = null, enabled = enabled) }
}

/** The Check-ins row: "Morning, evening and Sunday", "Morning and Sunday", "Off". */
internal fun checkInWords(morning: Boolean, evening: Boolean, sunday: Boolean): String {
    val on = listOfNotNull("morning".takeIf { morning }, "evening".takeIf { evening }, "Sunday".takeIf { sunday })
    val words = when (on.size) {
        0 -> return "Off"
        1 -> on[0]
        else -> on.dropLast(1).joinToString(", ") + " and " + on.last()
    }
    return words.replaceFirstChar { it.uppercase() }
}

/** What TalkBack says for a switch row's state. */
internal fun switchStateWords(checked: Boolean): String = if (checked) "On" else "Off"

private fun cardChannelOn(context: android.content.Context): Boolean {
    val nm = context.getSystemService(NotificationManager::class.java) ?: return true
    val ch = nm.getNotificationChannel(MeruNotifier.CH_CARD) ?: return true
    return ch.importance != NotificationManager.IMPORTANCE_NONE
}
