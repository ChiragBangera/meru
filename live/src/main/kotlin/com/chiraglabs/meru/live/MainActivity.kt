package com.chiraglabs.meru.live

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*

internal val Gold = Color(0xffffbc6b)
internal val Ink = Color(0xff0d0c0b)
internal val White = Color(0xfff7f4ee)
internal val Dim = Color(0xffb6afa7)
internal val Raised = Color(0xff252422)
internal val outputs = mapOf("auto" to "Auto", "speaker" to "Speaker", "earpiece" to "To my ear")
internal val devBuild get() = BuildConfig.BUILD_TYPE != "release"
internal enum class Sheet { Menu, Route, Settings }

@OptIn(ExperimentalTextApi::class)
internal val manrope = FontFamily(*listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
    Font(R.font.manrope_variable, weight = it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
}.toTypedArray())

class MainActivity : ComponentActivity() {
    private lateinit var call: LiveCall
    private var sheet by mutableStateOf<Sheet?>(null)
    private var startWhenReady = false
    private var initialized by mutableStateOf(false)
    private var widgetAction: String? = null
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) talk() else call.chat.error = "Microphone access is off. Allow it in Android settings or type instead."
    }

    private val notify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(0), navigationBarStyle = SystemBarStyle.dark(0))
        call = Live.call(this)
        call.screen = { on ->
            if (on) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        if (call.active) call.screen?.invoke(true)
        if (savedInstanceState == null) acceptWidget(intent)
        lifecycleScope.launch {
            val migrated = withContext(Dispatchers.IO) {
                runCatching {
                    LiveKeys.read(call.prefs, "key")
                    LiveKeys.read(call.prefs, "tavily")
                }.isSuccess
            }
            if (!migrated) {
                call.options = call.options.copy(accepted = false).also { it.save(call.prefs) }
                call.chat.error = "Couldn’t read your saved keys. Re-enter them in Settings."
            }
            initialized = true
            openWidget()
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Gold, onPrimary = Ink, background = Ink, surface = Ink,
                onBackground = White, onSurface = White, onSurfaceVariant = Dim,
                surfaceContainer = Raised, surfaceContainerHigh = Raised, secondaryContainer = Raised, onSecondaryContainer = White,
            )) {
                ProvideTextStyle(MaterialTheme.typography.bodyLarge.copy(fontFamily = manrope)) {
                    CompositionLocalProvider(LocalContentColor provides White) { Content() }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        acceptWidget(intent)
        openWidget()
    }

    private fun acceptWidget(intent: Intent) {
        if (intent.component?.className == "com.chiraglabs.meru.live.WidgetEntry") widgetAction = intent.action
    }

    private fun openWidget() {
        if (!initialized) return
        val action = widgetAction ?: return
        widgetAction = null
        dismiss()
        if (call.demo) call.reset()
        if (action == LiveWidget.TYPE) call.showTranscript() else if (action == LiveWidget.TALK) talk()
    }

    private fun talk() {
        if (!initialized || call.undoing) return
        if (call.demo && call.active) { call.showVoice(); return }
        if (!call.configured) {
            startWhenReady = true
            sheet = Sheet.Settings
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        // The session's notification (with End) needs this on Android 13+. Asked once.
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !call.prefs.getBoolean("asked_notify", false)) {
            call.prefs.edit().putBoolean("asked_notify", true).apply()
            notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        call.showVoice()
        if (!call.active) call.start()
    }

    private fun dismiss() {
        sheet = null
        startWhenReady = false
    }

    override fun onResume() {
        super.onResume()
        if (!call.active) call.options = LiveSettings.load(call.prefs)
        Updater.maybeCheck(this)
    }

    override fun onStop() {
        // Proximity blanking the display on an earpiece call must not hang up.
        // A session started from the widget carries on without the app.
        if (!call.fromWidget && (call.options.route != "earpiece" || getSystemService(android.os.PowerManager::class.java).isInteractive)) call.end()
        // Setup or the mic permission may have changed: the widget's tap follows.
        if (!call.active) Thread { runCatching { LiveWidget.refresh(applicationContext) } }.start()
        super.onStop()
    }

    override fun onDestroy() {
        call.screen = null
        if (!call.fromWidget && !isChangingConfigurations) call.end()
        super.onDestroy()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Content() {
        BackHandler(sheet != null || call.typing || call.active) {
            when {
                sheet != null -> dismiss()
                call.typing && call.active -> talk()
                call.typing -> call.showVoice()
                else -> call.end()
            }
        }
        Box(Modifier.fillMaxSize().background(Ink).safeDrawingPadding().imePadding()) {
            if (call.typing) Transcript(call, ::talk, { sheet = Sheet.Settings })
            else VoiceScreen(call, ::talk, { sheet = it })
        }
        val panel = sheet ?: return
        ModalBottomSheet(onDismissRequest = ::dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xff1e1c1a)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 24.dp)) {
                when (panel) {
                    Sheet.Route -> {
                        Heading("Audio output")
                        outputs.forEach { (value, title) ->
                            Option(routeIcon(value), title, call.options.route == value) { call.route(value); dismiss() }
                        }
                        Note("Auto uses connected headphones first, then the speaker.")
                    }
                    Sheet.Menu -> {
                        Heading("Meru Live")
                        Note("${call.chat.tokens} tokens this session" + if (call.options.pretend || call.demo) " · Sample data" else "")
                        Option(LiveIcons.Forum, "Transcript") { dismiss(); call.showTranscript() }
                        if (!call.active && !call.undoing) {
                            Option(LiveIcons.Settings, "Settings") { sheet = Sheet.Settings }
                            Option(LiveIcons.PlayCircle, "Try offline demo") { dismiss(); call.preview() }
                            if (Updater.enabled) Option(LiveIcons.Replay, "Check for updates") { Updater.check(this@MainActivity) }
                            if (Updater.enabled) Note(updateLine(Updater.state, LiveHost.version(this@MainActivity)))
                            if (devBuild) Option(LiveIcons.Science, "Developer checks") {
                                if (!call.configured) sheet = Sheet.Settings else {
                                    dismiss()
                                    call.reset()
                                    startActivity(Intent().setClassName(this@MainActivity, "com.chiraglabs.meru.live.DiagnosticsActivity"))
                                }
                            }
                        } else if (call.active) {
                            Option(LiveIcons.CallEnd, "End session") { dismiss(); call.end() }
                        }
                    }
                    Sheet.Settings -> SettingsPanel(call, startWhenReady) {
                        val launch = startWhenReady
                        dismiss()
                        if (launch && call.configured) talk()
                    }
                }
            }
        }
    }
}

/** One line for the menu: where the update stands. */
internal fun updateLine(s: Updater.State, version: String) = when (s) {
    Updater.State.Idle -> "Version $version"
    Updater.State.Checking -> "Checking GitHub…"
    Updater.State.UpToDate -> "Version $version · up to date"
    is Updater.State.Available -> "Version ${s.release.version} is available (${s.release.size / 1_000_000} MB)"
    is Updater.State.Downloading -> "Downloading ${s.release.version}… ${s.percent}%"
    is Updater.State.Ready -> "Version ${s.release.version} is ready to install"
    Updater.State.Installing -> "Installing…"
    is Updater.State.Failed -> s.why
}
