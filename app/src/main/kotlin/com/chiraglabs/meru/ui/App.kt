package com.chiraglabs.meru.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import com.chiraglabs.meru.ui.calendar.openInBrowser
import com.chiraglabs.meru.ui.components.BottomButtons
import com.chiraglabs.meru.ui.components.LocalSnackbarHost
import com.chiraglabs.meru.ui.components.MeruSnackbarHost
import com.chiraglabs.meru.ui.components.showNote
import com.chiraglabs.meru.ui.components.offerUndo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.timer.SessionTimerService
import com.chiraglabs.meru.timer.TimerStateHolder
import com.chiraglabs.meru.ui.components.FocusingBanner
import com.chiraglabs.meru.ui.components.UpdateBanner
import com.chiraglabs.meru.ui.navigation.AppTabs
import com.chiraglabs.meru.ui.navigation.GlassDock
import com.chiraglabs.meru.ui.effort.EffortScreen
import com.chiraglabs.meru.ui.effort.EffortViewModel
import com.chiraglabs.meru.ui.effort.EffortViewModelFactory
import com.chiraglabs.meru.ui.habits.HabitsScreen
import com.chiraglabs.meru.ui.habits.HabitsViewModel
import com.chiraglabs.meru.ui.habits.HabitsViewModelFactory
import com.chiraglabs.meru.ui.today.TodayScreen
import com.chiraglabs.meru.ui.settings.SettingsScreen
import com.chiraglabs.meru.ui.tasks.TasksScreen
import com.chiraglabs.meru.ui.tasks.TasksViewModel
import com.chiraglabs.meru.ui.tasks.TasksViewModelFactory
import com.chiraglabs.meru.settings.AppFont
import com.chiraglabs.meru.ui.theme.MeruTheme
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.voice.CallButton
import com.chiraglabs.meru.ui.voice.CallFace
import com.chiraglabs.meru.ui.voice.HeaderCall
import com.chiraglabs.meru.ui.voice.LocalHeaderCall
import com.chiraglabs.meru.ui.voice.ScrollAway
import com.chiraglabs.meru.ui.voice.callFace
import com.chiraglabs.meru.ui.voice.micPlace

private val TAB_ORDER = AppTabs.routes

/** What the dock takes at the bottom of a page. */
private val DockRoom = 104.dp

private data class ThemeChoice(val dark: Boolean, val font: AppFont)

/**
 * Whether the tap that opened Meru has been followed already: its screen was [rebuilt] and read the same intent again.
 * Every intent adds one to [epoch], so past the first it's a new tap, as when a reminder opens Meru after Android closed it.
 */
internal fun isOldTap(rebuilt: Boolean, epoch: Long): Boolean = rebuilt && epoch <= 1

@Composable
fun MeruApp(
    openHabitId: Long? = null,
    openHabitTitle: String? = null,
    openHabitIcon: String? = null,
    openTab: String? = null,
    openBackfillDay: Long? = null,
    /** Meru's quick add, handed over to the task editor; [onNewTaskShown] once it's open. */
    newTask: com.chiraglabs.meru.ui.tasks.QuickState? = null,
    onNewTaskShown: () -> Unit = {},
    /** A widget's task to open in its editor; [onOpenTaskShown] once it's open. */
    openTask: Long? = null,
    onOpenTaskShown: () -> Unit = {},
    /** The Calendar widget's day to open Calendar on; [onOpenCalendarDayShown] once it's shown. */
    openCalendarDay: Long? = null,
    onOpenCalendarDayShown: () -> Unit = {},
    /** What the widget was tapped on, by its key: opened once Calendar has that day. */
    openCalendarItem: String? = null,
    /** The voice widget before it's set up: talk as soon as Meru is open; [onTalkShown] once it's on its way. */
    talk: Boolean = false,
    onTalkShown: () -> Unit = {},
    /** What the tap asks for, when it was more than to talk. */
    ask: String? = null,
    intentEpoch: Long = 0L,
    forceOnboarding: Boolean = false,
    forceWhatsNew: Boolean = false,
) {
    val activity = LocalActivity.current
    val app = LocalContext.current.applicationContext as MeruApp
    val isSystemDark = androidx.compose.foundation.isSystemInDarkTheme()

    // Effective dark mode — SettingsStore.isDarkNow stays the single source of truth.
    val darkModeOption by app.settings.darkModeOption.collectAsStateWithLifecycle(initialValue = null)

    // Minute ticker ONLY while SCHEDULED mode is active — otherwise a cold
    // placeholder so nothing wakes or recomposes every minute.
    val minuteTicker = remember(darkModeOption) {
        if (darkModeOption == com.chiraglabs.meru.settings.DarkModeOption.SCHEDULED) {
            kotlinx.coroutines.flow.flow {
                while (true) {
                    emit(System.currentTimeMillis())
                    kotlinx.coroutines.delay(60_000)
                }
            }
        } else {
            kotlinx.coroutines.flow.flowOf(0L)
        }
    }

    // The first screen, decided once before anything draws: onboarding (a
    // fresh install; an update never does), What's new (an update) or the
    // landing tab, so the nav graph starts on the tab the app opens on.
    var onboarding by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var whatsNew by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var landing by rememberSaveable { mutableStateOf<String?>(null) }
    var landOnToday by remember { mutableStateOf(false) }
    // Outlives the What's new screen, so its "seen" write isn't cancelled with it.
    val gateScope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(forceOnboarding, forceWhatsNew) {
        if (onboarding != null) return@LaunchedEffect
        val onboard = forceOnboarding ||
            com.chiraglabs.meru.ui.onboarding.OnboardingViewModel.needsOnboarding(app.repository, app.settings)
        // A tab this build doesn't have opens Today instead.
        landing = app.settings.defaultLandingTab.first().route.takeIf { it in AppTabs.routes } ?: "today"
        // What's new: once, for people updating from before the redesign.
        // A fresh install has nothing to compare with.
        val seen = app.settings.whatsNewSeen.first()
        val gate = com.chiraglabs.meru.ui.onboarding.WhatsNew.gate(seen = seen, force = forceWhatsNew)
        whatsNew = !onboard && gate.first != null
        if (!onboard && gate.markAllSeen) gateScope.launch { app.settings.setWhatsNewSeen(com.chiraglabs.meru.ui.onboarding.WhatsNew.EDITION) }
        onboarding = onboard
    }

    // Everything the theme needs, read together. Null until settings answer,
    // and nothing is drawn till then: a dark or custom theme never flashes the
    // default first.
    val themeChoice by remember(isSystemDark, darkModeOption, minuteTicker) {
        kotlinx.coroutines.flow.combine(
            kotlinx.coroutines.flow.combine(
                app.settings.darkModeOption,
                app.settings.darkScheduleOn,
                app.settings.darkScheduleOff,
            ) { option, onTime, offTime -> Triple(option, onTime, offTime) },
            app.settings.appFont,
            minuteTicker,
        ) { (option, onTime, offTime), font, _ ->
            // Let isDarkNow read the clock exactly once internally — splitting
            // hour/minute across two now() calls can straddle a boundary (its
            // sentinel-default contract).
            val dark = com.chiraglabs.meru.settings.SettingsStore.isDarkNow(
                option = option,
                scheduleOnMinutes = onTime,
                scheduleOffMinutes = offTime,
                systemDark = isSystemDark,
            )
            ThemeChoice(dark, font)
        }
    }.collectAsStateWithLifecycle(initialValue = null)
    val choice = themeChoice ?: return
    val darkTheme = choice.dark
    val view = LocalView.current

    LaunchedEffect(darkTheme, view) {
        val window = activity?.window ?: return@LaunchedEffect
        val applySystemBarAppearance = {
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
        applySystemBarAppearance()
        view.post { applySystemBarAppearance() }
    }

    MeruTheme(
        darkTheme = darkTheme,
        font = choice.font,
    ) {
        when (onboarding) {
            // Nothing drawn while the first screen is decided: the window
            // background (Paper) shows, never a frame of the wrong screen.
            null -> return@MeruTheme
            true -> {
                com.chiraglabs.meru.ui.onboarding.OnboardingFlow(onDone = {
                    // A fresh install has nothing to compare with: no What's new.
                    whatsNew = false
                    onboarding = false
                })
                return@MeruTheme
            }
            false -> Unit
        }
        if (whatsNew == true) {
            com.chiraglabs.meru.ui.onboarding.WhatsNewScreen(
                onDone = {
                    gateScope.launch { app.settings.setWhatsNewSeen(com.chiraglabs.meru.ui.onboarding.WhatsNew.EDITION) }
                    landOnToday = true
                    whatsNew = false
                },
                last = true,
            )
            return@MeruTheme
        }
        val navController = rememberNavController()
        val backStack by navController.currentBackStackEntryAsState()
        val currentDestination = backStack?.destination
        val snackbarHostState = remember { SnackbarHostState() }
        val context = LocalContext.current

        val habitsVm: HabitsViewModel = viewModel(
            factory = HabitsViewModelFactory(app.repository, app.settings, app.dailyGoalStore),
        )
        val effortVm: EffortViewModel = viewModel(
            factory = EffortViewModelFactory(app.repository, app.settings),
        )
        val tasksVm: TasksViewModel = viewModel(
            factory = TasksViewModelFactory(app.repository, app.settings),
        )

        val timerState = TimerStateHolder.state.collectAsStateWithLifecycle()
        val updateUiState by com.chiraglabs.meru.update.InAppUpdateHelper.updateState.collectAsStateWithLifecycle()

        // One-line confirmations from the focus timer ("25 min logged to …"),
        // except on the focus screen, whose finish summary already says it.
        LaunchedEffect(Unit) {
            TimerStateHolder.feedback.collect { message ->
                if (navController.currentDestination?.route?.startsWith("timer/") != true) {
                    snackbarHostState.showNote(message)
                }
            }
        }

        // "Show me Today" on What's new.
        LaunchedEffect(landOnToday) {
            if (landOnToday) {
                navController.navigate("today") {
                    popUpTo(navController.graph.startDestinationId) { saveState = true }
                    launchSingleTop = true
                }
            }
        }

        // Deep-link / Notification routing:
        // - When openTab is provided (e.g. from completion notification), navigate to that tab.
        // - When opened with a habit id, jump to the timer screen ONLY IF an active session is
        //   running. If the session has already completed, navigate to Habits so the user lands
        //   on their completed practice without being stuck on an empty/dead timer screen.
        // A recreate (rotation, theme switch) re-reads the same launch intent. The nav stack is
        // restored already, so the first run after a restore must not route again: a page that
        // closed by itself (Usage access, Screens04 board 2) would otherwise come back.
        val routedOnce = rememberSaveable { mutableStateOf(false) }
        val skipRestoredRoute = remember { booleanArrayOf(routedOnce.value) }
        LaunchedEffect(openHabitId, openHabitTitle, openHabitIcon, openTab, intentEpoch) {
            routedOnce.value = true
            val old = isOldTap(rebuilt = skipRestoredRoute[0], epoch = intentEpoch)
            skipRestoredRoute[0] = false
            if (old) return@LaunchedEffect
            if (openTab != null) {
                navController.navigate(openTab) {
                    popUpTo(navController.graph.startDestinationId) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
                return@LaunchedEffect
            }
            val habitId = openHabitId ?: return@LaunchedEffect
            val title = openHabitTitle ?: return@LaunchedEffect
            val icon = openHabitIcon ?: "meditation"
            val activeState = TimerStateHolder.state.value
            if (activeState != null && activeState.habitId == habitId) {
                val limit = activeState.limitSeconds
                val colorKey = "auto"
                navController.navigate(
                    "timer/$habitId/${android.net.Uri.encode(title)}/${
                        android.net.Uri.encode(icon)
                    }/${limit ?: -1}/${android.net.Uri.encode(colorKey)}",
                )
            } else {
                // A nudge opens its habit's page.
                navController.navigate("habitHistory/$habitId") { launchSingleTop = true }
            }
        }

        // The morning check-in's "Go through": Backfill on yesterday.
        var shadeBackfillDay by remember { mutableStateOf<Long?>(null) }
        LaunchedEffect(openBackfillDay, intentEpoch) {
            if (openBackfillDay != null) shadeBackfillDay = openBackfillDay
        }
        shadeBackfillDay?.let { day ->
            com.chiraglabs.meru.ui.habits.BackfillSheet(startDay = day, onDismiss = { shadeBackfillDay = null })
        }

        // Voice: one session for the whole app, drawn over whatever page is open.
        val voice = remember { com.chiraglabs.meru.live.Voice.of(context) }
        var talkOnceReady by rememberSaveable { mutableStateOf(false) }
        val startVoice = com.chiraglabs.meru.ui.voice.rememberVoiceStart(voice) {
            talkOnceReady = true
            navController.navigate("settings/voice") { launchSingleTop = true }
        }
        LaunchedEffect(talk) {
            if (talk) {
                onTalkShown()
                startVoice(ask)
            }
        }
        val callNow by rememberUpdatedState { startVoice(null) }
        val headerCall = remember(voice) {
            HeaderCall(face = { callFace(voice.on, voice.paused) }) {
                if (callFace(voice.on, voice.paused) == CallFace.END) voice.hangUp() else { voice.tapFeel(strong = true); callNow() }
            }
        }
        // Selecting tasks: the batch bar takes the dock's place (TaskBatch board).
        var tasksSelecting by remember { mutableStateOf(false) }
        var calendarDragging by remember { mutableStateOf(false) }
        val scrollAway = remember { ScrollAway() }
        val keyboard = WindowInsets.ime
        val density = LocalDensity.current
        val route by rememberUpdatedState(currentDestination?.route)
        // Read by the button and the card, so the keyboard redraws them and not the pages.
        val hasMic = remember(voice, keyboard, density) {
            derivedStateOf {
                micPlace(
                    route,
                    selecting = tasksSelecting,
                    typing = keyboard.getBottom(density) > 0 || voice.on && voice.typing,
                    dragging = calendarDragging,
                )
            }
        }

        val openSettings: () -> Unit = {
            navController.navigate("settings") { launchSingleTop = true }
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = {
                // On a tab, above the mic and the New button.
                val overButtons = route in TAB_ORDER && !(tasksSelecting && route == "tasks")
                MeruSnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = if (overButtons) DockRoom + BottomButtons.Clear else 100.dp),
                )
            },
        ) { innerPadding ->
            CompositionLocalProvider(
                LocalSnackbarHost provides snackbarHostState,
                LocalHeaderCall provides headerCall,
                com.chiraglabs.meru.ui.voice.LocalAskMeru provides if (voice.ready) ({ words -> startVoice(words) }) else null,
            ) {
            Box(Modifier.fillMaxSize()) {
            val isOnTimerScreen = currentDestination?.route?.startsWith("timer/") == true
            // The focus screen is dark edge to edge and pads itself for the system bars.
            Box(Modifier.padding(if (isOnTimerScreen) PaddingValues(0.dp) else innerPadding)) {
            val isSettingsRoute = currentDestination?.route?.startsWith("settings") == true
            val hidesDock = currentDestination?.route?.startsWith("logReports/") == true || currentDestination?.route == "dayLog" || isSettingsRoute || isOnTimerScreen || (tasksSelecting && currentDestination?.route == "tasks")
            val ground = MaterialTheme.colorScheme.background
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = if (hidesDock) 0.dp else DockRoom)
                    // Above the floating dock rows leave through a short fade to the ground;
                    // the straight cut sliced cards in half. 12 dp: the FAB sits just above it.
                    .then(
                        if (hidesDock) Modifier
                        else Modifier.drawWithContent {
                            drawContent()
                            val fade = 12.dp.toPx()
                            drawRect(
                                brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                    listOf(ground.copy(alpha = 0f), ground),
                                    startY = size.height - fade,
                                    endY = size.height,
                                ),
                                topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - fade),
                                size = androidx.compose.ui.geometry.Size(size.width, fade),
                            )
                        },
                    ),
            ) {

                if (!isOnTimerScreen) {
                    UpdateBanner(
                        state = updateUiState,
                        onUpdateClick = {
                            activity?.let { app.appUpdateHelper.startUpdate(it) }
                        },
                        onCompleteUpdate = {
                            app.appUpdateHelper.completeUpdate()
                        },
                    )
                }

                // Show the focusing banner on non-habits tabs — but NOT on immersive
                // screens. Expands/collapses smoothly as sessions start and end.
                // Every tab but Today, where the habit's own row shows the run (TimerMinimized board);
                // on Today too when that habit has no row in sight.
                val todayShowsRun by com.chiraglabs.meru.ui.today.TodayRun.shown.collectAsStateWithLifecycle()
                val showBanner =
                    (currentDestination?.route != "today" || !todayShowsRun) && !isOnTimerScreen && !isSettingsRoute
                val hasTimerSession = timerState.value != null
                AnimatedVisibility(
                    visible = showBanner && hasTimerSession,
                    enter = expandVertically(MotionTokens.bannerExpand()) +
                        fadeIn(MotionTokens.tabEnterFade()),
                    exit = shrinkVertically(MotionTokens.bannerCollapse()) +
                        fadeOut(MotionTokens.exitTween()),
                ) {
                    if (showBanner && timerState.value != null) {
                        val openTimer = {
                            val t = TimerStateHolder.state.value
                            if (t != null) {
                                navController.navigate(
                                    "timer/${t.habitId}/${android.net.Uri.encode(t.habitTitle)}/${android.net.Uri.encode(t.habitIcon)}/${t.limitSeconds ?: -1}/auto",
                                ) { launchSingleTop = true }
                            }
                        }
                        val habitRows by habitsVm.state.collectAsStateWithLifecycle()
                        val ringColor = habitRows.rows.firstOrNull { it.habit.id == timerState.value?.habitId }?.habit
                            ?.let { com.chiraglabs.meru.ui.theme.HabitAccentPalette.resolve(it.colorKey, it.id, darkTheme = true).main }
                        FocusingBanner(
                            onTogglePause = {
                                if (TimerStateHolder.state.value?.paused == true) {
                                    SessionTimerService.resume(context)
                                } else {
                                    SessionTimerService.pause(context)
                                }
                            },
                            onDone = {
                                val t = TimerStateHolder.state.value
                                SessionTimerService.stop(context)
                                if (t != null) {
                                    navController.navigate(
                                        "timer/${t.habitId}/${android.net.Uri.encode(t.habitTitle)}/${android.net.Uri.encode(t.habitIcon)}/${t.limitSeconds ?: -1}/auto",
                                    ) { launchSingleTop = true }
                                }
                            },
                            onOpenTimer = openTimer,
                            ring = ringColor ?: androidx.compose.ui.graphics.Color(0xFFB0ADFB),
                        )
                    }
                }
                Box(Modifier.weight(1f).nestedScroll(scrollAway)) {
                    val reduceMotion = com.chiraglabs.meru.ui.theme.rememberReduceMotion()
                    NavHost(
                        navController = navController,
                        startDestination = landing ?: "today",
                        modifier = Modifier.fillMaxSize(),
                        enterTransition = {
                            if (reduceMotion) return@NavHost fadeIn(MotionTokens.reduced())
                            val fromIdx = TAB_ORDER.indexOf(initialState.destination.route)
                            val toIdx = TAB_ORDER.indexOf(targetState.destination.route)
                            if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
                                val dir = if (toIdx > fromIdx) 1 else -1
                                slideInHorizontally(MotionTokens.tabShift()) { dir * it / 12 } +
                                    fadeIn(MotionTokens.tabShiftEnterFade())
                            } else {
                                fadeIn(MotionTokens.deepEnterFade()) +
                                    slideInVertically(MotionTokens.deepEnterFade()) { it / 24 }
                            }
                        },
                        exitTransition = {
                            if (reduceMotion) return@NavHost fadeOut(MotionTokens.reduced())
                            val fromIdx = TAB_ORDER.indexOf(initialState.destination.route)
                            val toIdx = TAB_ORDER.indexOf(targetState.destination.route)
                            if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
                                val dir = if (toIdx > fromIdx) 1 else -1
                                slideOutHorizontally(MotionTokens.tabShift()) { -dir * it / 12 } +
                                    fadeOut(MotionTokens.tabShiftExitFade())
                            } else {
                                fadeOut(MotionTokens.deepExitFade())
                            }
                        },
                        popEnterTransition = {
                            if (reduceMotion) return@NavHost fadeIn(MotionTokens.reduced())
                            fadeIn(MotionTokens.deepEnterFade()) +
                                slideInVertically(MotionTokens.deepEnterFade()) { it / 24 }
                        },
                        popExitTransition = { fadeOut(if (reduceMotion) MotionTokens.reduced() else MotionTokens.deepExitFade()) },
                    ) {
                        composable("today") {
                            TodayScreen(
                                onDayLog = { navController.navigate("dayLog") { launchSingleTop = true } },
                                habitsVm = habitsVm,
                                tasksVm = tasksVm,
                                onOpenSettings = openSettings,
                                onOpenTimer = { habitId, title, icon, limitSeconds, colorKey ->
                                    navController.navigate(
                                        "timer/$habitId/${android.net.Uri.encode(title)}/${android.net.Uri.encode(icon)}/${limitSeconds ?: -1}/${android.net.Uri.encode(colorKey)}",
                                    ) { launchSingleTop = true }
                                },
                                onOpenHistory = { habitId ->
                                    navController.navigate("habitHistory/$habitId") { launchSingleTop = true }
                                },
                            )
                        }
                        composable("calendar") {
                            com.chiraglabs.meru.ui.calendar.CalendarScreen(
                                habitsVm = habitsVm,
                                tasksVm = tasksVm,
                                onOpenHistory = { habitId ->
                                    navController.navigate("habitHistory/$habitId") { launchSingleTop = true }
                                },
                                onOpenTimer = { habitId, title, icon, limitSeconds, colorKey ->
                                    navController.navigate(
                                        "timer/$habitId/${android.net.Uri.encode(title)}/${android.net.Uri.encode(icon)}/${limitSeconds ?: -1}/${android.net.Uri.encode(colorKey)}",
                                    ) { launchSingleTop = true }
                                },
                                onEditDay = { day -> shadeBackfillDay = day },
                                onPlansChanged = { app.notifications.rescheduleAll() },
                                onOpenSettings = openSettings,
                                openDay = openCalendarDay,
                                openItem = openCalendarItem,
                                onOpenDayShown = onOpenCalendarDayShown,
                                onDragging = { calendarDragging = it },
                            )
                        }
                        composable("habits") {
                            HabitsScreen(
                                vm = habitsVm,
                                onOpenSettings = openSettings,
                                onOpenEffort = {
                                    navController.navigate("effort") {
                                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                onHabitsChanged = { app.notifications.rescheduleAll() },
                                onOpenTimer = { habitId, title, icon, limitSeconds, colorKey ->
                                    navController.navigate(
                                        "timer/$habitId/${android.net.Uri.encode(title)}/${android.net.Uri.encode(icon)}/${limitSeconds ?: -1}/${android.net.Uri.encode(colorKey)}",
                                    ) { launchSingleTop = true }
                                },
                                onOpenHistory = { habitId ->
                                    navController.navigate("habitHistory/$habitId") { launchSingleTop = true }
                                },
                            )
                        }
                        composable("habitHistory/{habitId}") { back ->
                            val habitId = back.arguments?.getString("habitId")?.toLongOrNull() ?: return@composable
                            val vm: com.chiraglabs.meru.ui.habits.HabitHistoryViewModel = viewModel(
                                factory = com.chiraglabs.meru.ui.habits.HabitHistoryViewModelFactory(habitId, app.repository),
                            )
                            var shareHabitId by rememberSaveable { mutableStateOf<Long?>(null) }
                            var editingHabitId by rememberSaveable { mutableStateOf<Long?>(null) }
                            var backfillDay by rememberSaveable { mutableStateOf<Long?>(null) }
                            var optionsForHabit by rememberSaveable { mutableStateOf<Long?>(null) }

                            com.chiraglabs.meru.ui.habits.HabitHistoryScreen(
                                habitId = habitId,
                                viewModel = vm,
                                onBack = { navController.popBackStack() },
                                onLogReport = { key -> navController.navigate("logReports/$key") { launchSingleTop = true } },
                                onEditHabit = { habit -> editingHabitId = habit.id },
                                onLogDay = { day -> backfillDay = day },
                                // Start, Sit again and Extend today's goal open start options (HabitDetail board).
                                onStartTimer = { habit, _ -> optionsForHabit = habit.id },
                                onShareHabit = { habit, _, _ -> shareHabitId = habit.id },
                            )
                            backfillDay?.let { day ->
                                com.chiraglabs.meru.ui.habits.BackfillSheet(startDay = day, onDismiss = { backfillDay = null })
                            }
                            val pagePlans by habitsVm.plans.collectAsStateWithLifecycle()
                            val pageRows by habitsVm.state.collectAsStateWithLifecycle()
                            optionsForHabit?.let { id -> pageRows.rows.firstOrNull { it.habit.id == id } }?.let { row ->
                                com.chiraglabs.meru.ui.focus.StartOptions(
                                    habit = row.habit,
                                    info = pagePlans[row.habit.id],
                                    goalMinutes = row.effectiveTarget,
                                    doneMinutes = row.todayEffort,
                                    onStarted = { limit ->
                                        navController.navigate(
                                            "timer/${row.habit.id}/${android.net.Uri.encode(row.habit.title)}/${android.net.Uri.encode(row.habit.icon)}/${limit ?: -1}/${android.net.Uri.encode(row.habit.colorKey)}",
                                        ) { launchSingleTop = true }
                                    },
                                    onDismiss = { optionsForHabit = null },
                                )
                            }
                            shareHabitId?.let { id ->
                                com.chiraglabs.meru.ui.social.ShareCardSheet(habitId = id, onDismiss = { shareHabitId = null })
                            }
                            // The habit being edited is this page's habit; its history and tags come with it.
                            val pageState by vm.state.collectAsStateWithLifecycle()
                            val pageTagIds by vm.tagIds.collectAsStateWithLifecycle()
                            val toEdit = editingHabitId?.let { id -> pageState.habit?.takeIf { it.id == id } }
                            if (toEdit != null) {
                                val allTags by app.repository.watched.tags.collectAsStateWithLifecycle(initialValue = emptyList())
                                com.chiraglabs.meru.ui.habits.HabitEditorSheet(
                                    initial = toEdit,
                                    allTags = allTags,
                                    initialTagIds = pageTagIds,
                                    hasHistory = pageState.hasHistory,
                                    onSave = { updated, tagIds ->
                                        habitsVm.saveHabitWithTags(updated, tagIds) {}
                                        editingHabitId = null
                                    },
                                    onCreateTag = { name -> habitsVm.createTag(name) },
                                    onPause = { until ->
                                        habitsVm.pauseHabit(toEdit, until)
                                        editingHabitId = null
                                        snackbarHostState.offerUndo(com.chiraglabs.meru.ui.habits.pausedWords(toEdit.title, until), com.chiraglabs.meru.ui.habits.PAUSED_DETAIL) { habitsVm.undoPause(toEdit) }
                                    },
                                    onResume = {
                                        habitsVm.resumeHabit(toEdit)
                                        editingHabitId = null
                                    },
                                    onDelete = {
                                        habitsVm.delete(toEdit) {}
                                        editingHabitId = null
                                        navController.popBackStack()
                                        snackbarHostState.offerUndo("${toEdit.title} archived", com.chiraglabs.meru.ui.habits.ARCHIVED_DETAIL) { habitsVm.restoreHabit(toEdit) }
                                    },
                                    onDeleteForever = {
                                        habitsVm.deleteForever(toEdit) {}
                                        editingHabitId = null
                                        navController.popBackStack()
                                    },
                                    onDismiss = { editingHabitId = null },
                                )
                            }
                        }
                        composable("timer/{habitId}/{title}/{icon}/{minutes}/{colorKey}") { back ->
                            val habitId = back.arguments?.getString("habitId")?.toLongOrNull() ?: return@composable
                            val plans by habitsVm.plans.collectAsStateWithLifecycle()
                            val habitRows by habitsVm.state.collectAsStateWithLifecycle()
                            val row = habitRows.rows.firstOrNull { it.habit.id == habitId }
                            var againFor by remember { mutableStateOf<com.chiraglabs.meru.data.HabitEntity?>(null) }
                            com.chiraglabs.meru.ui.focus.FocusScreen(
                                habitId = habitId,
                                repository = app.repository,
                                settings = app.settings,
                                plans = plans,
                                dailyGoalMinutes = row?.effectiveTarget,
                                onClose = { navController.popBackStack() },
                                onAgain = { againFor = it },
                            )
                            againFor?.let { h ->
                                com.chiraglabs.meru.ui.focus.StartOptions(
                                    habit = h,
                                    info = plans[h.id],
                                    goalMinutes = row?.effectiveTarget ?: h.target,
                                    doneMinutes = row?.todayEffort ?: 0.0,
                                    onStarted = { },
                                    onDismiss = { againFor = null },
                                )
                            }
                        }
                        composable("effort") {
                            EffortScreen(
                                vm = effortVm,
                                onLogReports = { navController.navigate("logReports/all") { launchSingleTop = true } },
                                onOpenSettings = openSettings,
                                onHabitsChanged = { app.notifications.rescheduleAll() },
                                onOpenHistory = { habitId ->
                                    navController.navigate("habitHistory/$habitId") { launchSingleTop = true }
                                },
                            )
                        }
                        composable("tasks") {
                            TasksScreen(
                                vm = tasksVm,
                                habitsVm = habitsVm,
                                onSelecting = { tasksSelecting = it },
                                newTask = newTask,
                                onNewTaskShown = onNewTaskShown,
                                openTask = openTask,
                                onOpenTaskShown = onOpenTaskShown,
                                onOpenSettings = openSettings,
                            )
                        }
                        composable("dayLog") {
                            com.chiraglabs.meru.ui.today.DayLogScreen(app.repository,
                                onReports = { navController.navigate("logReports/all") { launchSingleTop = true } },
                                onBack = { navController.popBackStack() })
                        }
                        composable("logReports/{topic}") { back ->
                            com.chiraglabs.meru.ui.today.LogReportsScreen(
                                repo = app.repository,
                                initialKey = back.arguments?.getString("topic"),
                                onBack = { navController.popBackStack() },
                                onOpenHabit = { id -> navController.navigate("habitHistory/$id") { launchSingleTop = true } },
                                onCreated = { app.notifications.rescheduleAll() },
                            )
                        }
                        composable("settings") {
                            val settingsVm: com.chiraglabs.meru.ui.settings.SettingsViewModel = viewModel(
                                factory = com.chiraglabs.meru.ui.settings.SettingsViewModelFactory(app.repository, app.settings),
                            )
                            SettingsScreen(
                                onDayLog = { navController.navigate("dayLog") { launchSingleTop = true } },
                                vm = settingsVm,
                                onBack = { navController.popBackStack() },
                                onOpenNotifications = { navController.navigate("settings/notifications") { launchSingleTop = true } },
                                onOpenBackup = { navController.navigate("settings/backup") { launchSingleTop = true } },
                                onOpenVoice = { navController.navigate("settings/voice") { launchSingleTop = true } },
                                onOpenTags = { navController.navigate("settings/tags") { launchSingleTop = true } },
                            )
                        }
                        composable("settings/backup") {
                            val settingsVm: com.chiraglabs.meru.ui.settings.SettingsViewModel = viewModel(
                                factory = com.chiraglabs.meru.ui.settings.SettingsViewModelFactory(app.repository, app.settings),
                            )
                            com.chiraglabs.meru.ui.settings.BackupPage(vm = settingsVm, onBack = { navController.popBackStack() })
                        }
                        composable("settings/tags") {
                            val settingsVm: com.chiraglabs.meru.ui.settings.SettingsViewModel = viewModel(
                                factory = com.chiraglabs.meru.ui.settings.SettingsViewModelFactory(app.repository, app.settings),
                            )
                            com.chiraglabs.meru.ui.settings.TagsPage(vm = settingsVm, onBack = { navController.popBackStack() })
                        }
                        composable("settings/voice") {
                            com.chiraglabs.meru.ui.settings.VoicePage(
                                onBack = { talkOnceReady = false; navController.popBackStack() },
                                startAfter = talkOnceReady,
                                onReady = {
                                    if (talkOnceReady) {
                                        talkOnceReady = false
                                        startVoice(null)
                                    }
                                },
                            )
                        }
                        composable("settings/notifications") {
                            com.chiraglabs.meru.ui.settings.NotificationsPage(onBack = { navController.popBackStack() })
                        }
                    }
                }
            }

            // Floating glass dock - content scrolls beneath it.
            // Hidden on the timer and on Settings, which is pushed from the gear.
            val effectiveTabRoute = AppTabs.tabFor(currentDestination?.route, navController.previousBackStackEntry?.destination?.route)
            AnimatedVisibility(
                visible = !hidesDock,
                enter = slideInVertically(
                    animationSpec = tween(MotionTokens.DurationDockSlideIn, easing = MotionTokens.EnterEasing),
                    initialOffsetY = { it },
                ) + fadeIn(MotionTokens.tabEnterFade()),
                exit = slideOutVertically(
                    animationSpec = tween(MotionTokens.DurationDockSlideOut, easing = MotionTokens.EnterEasing),
                    targetOffsetY = { it },
                ) + fadeOut(MotionTokens.tabExitFade()),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                // Overdue badge: read here, so a task change redraws the dock, not the app.
                val tasks by tasksVm.allTasks.collectAsStateWithLifecycle()
                val overdueCount = remember(tasks) { com.chiraglabs.meru.ui.tasks.TaskList.overdueCount(tasks, System.currentTimeMillis()) }
                GlassDock(
                    items = AppTabs.items,
                    selectedRoute = effectiveTabRoute,
                    overdueCount = overdueCount,
                    onSelect = { route ->
                        navController.navigate(route) {
                            popUpTo(navController.graph.startDestinationId) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                )
            }

            // One mic for all tabs, outside the pages, so it stays put while they change.
            LaunchedEffect(route) { scrollAway.stopped() }
            CallButton(
                voice,
                place = { hasMic.value },
                scroll = scrollAway,
                start = { startVoice(null) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = BottomButtons.Side, bottom = DockRoom + BottomButtons.MicBottom),
            )
        }
            // The card's buttons that need one of Meru's own sheets. The sheet can outlast the card.
            var waiting by remember { mutableStateOf<com.chiraglabs.meru.live.EventCard.Button?>(null) }
            /** What was asked before the button goes on now, or not at all. */
            fun carryOn(yes: Boolean) { waiting?.let { if (yes) voice.carryOn(it) }; waiting = null }
            // Nothing picked: voice still can't look, so the card stays as it is.
            val chooseCalendars = com.chiraglabs.meru.ui.calendar.rememberCalendarConnect(app.googleCalendar, changed = true) { shown -> carryOn(shown) }
            val letVoice = com.chiraglabs.meru.ui.voice.rememberVoiceCalendar { on ->
                if (on && app.googleCalendar.choices.state.value.calendars.isEmpty()) chooseCalendars() else carryOn(on)
            }
            com.chiraglabs.meru.ui.calendar.FollowHost(app, com.chiraglabs.meru.ui.components.rememberIs24Hour(), onVoice = { startVoice(null) })
            val showCalendar = com.chiraglabs.meru.ui.calendar.rememberShowCalendar(app) { voice.shownNow() }
            com.chiraglabs.meru.ui.voice.VoiceCard(voice, place = { hasMic.value }, goOn = { startVoice(null) }) { button ->
                when (button.act) {
                    com.chiraglabs.meru.live.EventCard.Act.TURN_ON -> { waiting = button; letVoice() }
                    com.chiraglabs.meru.live.EventCard.Act.CHOOSE_CALENDARS -> { waiting = button; chooseCalendars() }
                    com.chiraglabs.meru.live.EventCard.Act.OPEN_SITE -> app.follow.site(button.value) { url -> context.openInBrowser(url) }
                    com.chiraglabs.meru.live.EventCard.Act.LOOK_INSIDE -> { app.follow.tapped(button.value); app.follow.look() }
                    com.chiraglabs.meru.live.EventCard.Act.PASTE_LINK -> app.follow.open()
                    com.chiraglabs.meru.live.EventCard.Act.ADD_KEY -> navController.navigate("settings/voice") { launchSingleTop = true }
                    com.chiraglabs.meru.live.EventCard.Act.SHOW_CALENDAR -> showCalendar(button.value)
                    com.chiraglabs.meru.live.EventCard.Act.SEE_DATES -> app.datesDesk.open()
                    else -> Unit
                }
            }
            com.chiraglabs.meru.ui.calendar.DatesHost(app, com.chiraglabs.meru.ui.components.rememberIs24Hour())
            }
            }
    }
}
}
