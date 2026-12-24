package com.chiraglabs.meru.live

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * One per process (see [Live]): the app screen and the widget show the same session, and a
 * foreground service keeps it running when the app isn't open. Only the existing Tools and
 * MeruPort implementations perform writes.
 */
internal class LiveCall(
    context: Context,
    /** Test hooks: a key without Android's key store, and a local WebSocket instead of Gemini. */
    private val readKey: (SharedPreferences, String) -> String = LiveKeys::read,
    private val socketUrl: String = GEMINI_SOCKET_URL,
) {
    private val host = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    /** The app screen, while it's open: keep it awake during a session. */
    var screen: ((Boolean) -> Unit)? = null
    /** Started from the widget: leaving the app doesn't end it. */
    var fromWidget = false
        private set
    /** Hold-to-talk: the mic sends only while the button is held. */
    var holdMode by mutableStateOf(false)
        private set
    val prefs = host.getSharedPreferences("meru_live", 0)
    var options by mutableStateOf(LiveSettings.load(prefs))
    var chat by mutableStateOf(Conversation())
    var typing by mutableStateOf(false)
        private set
    var muted by mutableStateOf(false)
        private set
    var active by mutableStateOf(false)
        private set
    var demo by mutableStateOf(false)
        private set
    /** The microphone and the connection are off, and a tap goes on with the same call. */
    var paused by mutableStateOf(false)
        private set
    private var startedAt = -Tap.TOO_SOON
    /** Milliseconds since the last start, or going on after a pause. */
    val sinceStart get() = SystemClock.elapsedRealtime() - startedAt
    var sending by mutableStateOf(false)
        private set
    var undoing by mutableStateOf(false)
        private set
    private val scope = MainScope()
    private val fake = FakeMeru()
    private var tools: Tools? = null
    @Volatile private var socket: LiveSession? = null
    @Volatile private var audio: CallAudio? = null
    @Volatile private var transmit = false
    @Volatile private var generation = 0
    private var lock: PowerManager.WakeLock? = null
    private var job: Job? = null
    private var queued: String? = null
    private var ready = false
    /** What is said while Gemini isn't there yet. */
    @Volatile private var kept = KeptWords()
    /** Starting and stopping the microphone takes a moment, and must happen in the order it was asked for. */
    private val sound = Executors.newSingleThreadExecutor { Thread(it, "sound").apply { isDaemon = true } }
    /** The connection was lost, and is being made again. */
    var again = false
        private set
    /** What Meru is doing, for the widget. */
    var doing: String? = null
        private set
    /** The threads that are changing something in Meru right now. That finishes even if you hang up. */
    private val writing = ConcurrentHashMap.newKeySet<Thread>()
    val saving get() = writing.isNotEmpty()
    /** Something was said, and there never was a connection to send it over. */
    var lost = false
        private set
    /** You have been heard in this call. */
    val heard get() = spoke || (audio?.lastVoiceAt ?: 0L) > 0L
    private var spoke = false
    /** More was said while connecting than can be kept. */
    val overflow get() = kept.full
    private var toolBusy by mutableStateOf(false)
    private var quiet = QuietTimer(0)
    private var goodbye = false
    private var playing by mutableStateOf(false)

    val configured get() = options.accepted && prefs.contains("sealed.key")
    val canUndo get() = !sending && !undoing && !toolBusy && tools != null && chat.lastChange >= 0
    val phase get() = when {
        active && playing -> Phase.Speaking
        muted && chat.phase == Phase.Listening -> Phase.Muted
        else -> chat.phase
    }
    fun volume() = if (transmit) audio?.level ?: 0f else 0f
    fun loudness() = if (transmit) audio?.loudness ?: 0f else 0f

    fun start(text: String? = null, widget: Boolean = false) {
        if (active || undoing || !configured) return
        fromWidget = widget
        holdMode = false
        val settings = options
        val current = ++generation
        // Dev builds keep each session's log on the phone (adb pull); release builds never log.
        if (devBuild) TestLog.file = host.getExternalFilesDir(null)?.let { dir ->
            java.io.File(dir, "live-" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".log")
        }
        chat = Conversation().apply { phase = Phase.Connecting }
        active = true
        startedAt = SystemClock.elapsedRealtime()
        muted = false
        demo = false
        ready = false
        goodbye = false
        queued = text
        sending = text != null
        tools = null
        again = false
        doing = null
        spoke = false
        lost = false
        kept = KeptWords()
        val words = kept
        quiet = QuietTimer(SystemClock.elapsedRealtime(), options.waitMs)
        screen?.invoke(true)
        // First of all the microphone: what is said from now on is kept until Gemini is ready.
        if (!typing && !openAudio { if (generation == current) end("Microphone unavailable. You can still type.") }) {
            return end("Microphone unavailable. You can still type.")
        }
        job = scope.launch {
            // From the tap, whatever it is that takes so long.
            launch { delay(CONNECT); if (generation == current && !ready && !again) end(NO_ANSWER) }
            try {
                val keys = async(Dispatchers.IO) {
                    readKey(prefs, "key") to readKey(prefs, "tavily")
                }
                val port = if (settings.pretend) fake else {
                    val (real, why) = withContext(Dispatchers.IO) { LiveHost.findMeru(host) }
                    real ?: return@launch end(why)
                }
                val instructions = withContext(Dispatchers.IO) {
                    Brain.instructions(settings.language, LocalDateTime.now(), ZoneId.systemDefault(), port, talkBack = settings.talkBack)
                }
                val (key, tavily) = keys.await()
                if (key.isBlank()) return@launch end("Add your Google key in Settings.")
                val events = CallEvents(current, words)
                lateinit var session: LiveSession
                val engine = Tools(port, WebSearch(key, tavily), note = events::progress, heard = { session.heard() },
                    turn = { session.utterance }, counts = { session.counts() }, onScreen = { screen != null })
                tools = engine
                session = LiveSession(
                    key, settings.model, settings.voice, instructions,
                    Brain.tools(report = "report" in port.actions, actions = port.actions), false,
                    { name, args ->
                        synchronized(engine) {
                            // Hung up before it began: not done. In the middle of several: the rest is done too.
                            if (!events.begin(generation == current)) JSONObject().put("error", "session ended")
                            else {
                                events.working(name)
                                engine.run(name, args)
                            }
                        }
                    },
                    { if (current == generation) audio else null }, events, settings.waitMs,
                    isWrite = Brain::changed,
                    claimCheck = true, latinOnly = true, numberCheck = true,
                    talkBack = settings.talkBack, socketUrl = socketUrl,
                )
                socket = session
                session.start()
                while (isActive && active) {
                    delay(50)
                    playing = audio?.speaking == true
                    if (!playing && goodbye) { end(); break }
                    if (quiet.expired(SystemClock.elapsedRealtime(), if (transmit) audio?.lastVoiceAt ?: 0L else 0L,
                            playing || toolBusy || undoing)) {
                        end(if (ready) null else NO_ANSWER)
                        break
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                end("Check your Google key in Settings.")
            }
        }
    }

    /** Another group of actions in the same call. */
    @VisibleForTesting internal fun eventsForTest() = CallEvents(generation, kept)

    internal inner class CallEvents(private val id: Int, private val words: KeptWords) : LiveEvents {
        private val conversation = chat
        private fun post(block: () -> Unit) {
            main.post {
                if (generation == id && active) {
                    quiet.touch(SystemClock.elapsedRealtime())
                    block()
                }
            }
        }
        override fun status(text: String) {
            val back = text.startsWith("Reconnecting")
            val connecting = back || text.startsWith("Connecting")
            // At once, not when the main thread gets to it: a word could fall in between.
            if (connecting) words.hold()
            post {
                when {
                    connecting -> { ready = false; if (back) again = true; chat.phase = Phase.Connecting }
                    text.contains("cut in") -> { chat.phase = Phase.Listening; sending = false }
                    text == "Speaking" -> chat.phase = Phase.Speaking
                }
            }
        }
        override fun ready() {
            words.release(end = { socket?.endAudio() }) { socket?.sendMic(it) }
            post {
                ready = true
                chat.phase = Phase.Listening
                queued?.let { queued = null; send(it) }
            }
        }
        /** The sentence so far asks for nothing ("okay, thanks"). More words can still make it a request. */
        private var nodding = false
        override fun you(text: String, newTurn: Boolean) = post {
            chat.speech(true, text, newTurn)
            if (newTurn || nodding) {
                val nod = socket?.needsNothing() == true
                if (nod || nodding) chat.stands(nod)
                if (newTurn || !nod) quiet.words(SystemClock.elapsedRealtime(), nod)
                nodding = nod
            }
        }
        override fun gemini(text: String, newTurn: Boolean) = post { chat.speech(false, text, newTurn) }
        override fun geminiCut(heard: String) = post { chat.cut(heard) }
        override fun latency(fromLastWordMs: Long?, fromServerEndMs: Long?) = Unit
        override fun tokens(total: Int) = Unit
        override fun processed(total: Long) = post { chat.tokens = total }
        override fun searched(queries: String) = progress(queries)
        fun progress(message: String) = post {
            chat.phase = Phase.Working
            doing = doingOf("web_search")
            chat.caption = if ("reading:" in message) "Reading " + message.substringAfter("://").substringBefore("/")
                else "Looking up " + message.substringAfter("searching: ")
        }
        fun working(name: String) = post { toolBusy = true; doing = doingOf(name); chat.phase = Phase.Working }
        /** Threads that began their actions while the call was on: those are finished. */
        private val begun = ConcurrentHashMap.newKeySet<Thread>()
        fun begin(live: Boolean): Boolean {
            if (live) begun += Thread.currentThread()
            return Thread.currentThread() in begun
        }
        override fun acting(actions: List<String>) {
            if (generation == id && actions.any { it in ActionResults.WRITES }) writing += Thread.currentThread()
        }
        override fun acted() {
            val done = Thread.currentThread()
            begun -= done
            // After the result, which is on its way to the main thread too.
            main.post { writing -= done }
        }
        override fun tool(name: String, args: JSONObject, result: JSONObject) = late(name, result)
        override fun late(name: String, result: JSONObject) {
            // Decided on the main thread, where a hang-up happens too: what was done is always shown.
            main.post {
                conversation.result(name, result)
                if (generation == id && active) {
                    quiet.touch(SystemClock.elapsedRealtime())
                    toolBusy = false
                    // An action's error is written for the model ("the user hasn't asked…"), which says what
                    // went wrong in plain words; showing it on screen confused people (16 Dec 2026).
                    if (result.optBoolean("ok")) chat.error = null
                }
            }
        }
        override fun claimCaught(reply: String) = post {
            chat.phase = Phase.Working
            doing = null
            chat.caption = "Checking what was saved…"
        }
        override fun idle(reply: String) = post { finishReply(reply) }
        override fun silentSaved() = post {
            finishReply("")
            // Done, and nothing to say: one command is one short session. Typing stays open to read.
            if (!typing && !chat.question) quiet.saved(SystemClock.elapsedRealtime())
        }
        override fun nothingDone() = post {
            finishReply("")
            chat.error = "That didn’t save. Say it another way."
        }
        private fun finishReply(reply: String) {
            sending = false
            chat.finishReply(reply)
            // "Bye", or "good night" (they're going to sleep): end once the reply has been heard.
            goodbye = socket?.heard()?.lastOrNull()?.trim()?.trimEnd('.', '!')?.lowercase()?.let { w ->
                w in setOf("bye", "goodbye", "bye meru", "goodbye meru") || ENDS_NIGHT.containsMatchIn(w)
            } == true
        }
        override fun ended(reason: String) = post {
            end(whyEnded(reason))
        }
    }

    fun composing() {
        quiet.touch(SystemClock.elapsedRealtime())
    }

    fun sendText(text: String) {
        val words = text.trim()
        if (words.isEmpty() || sending || undoing || demo) return
        if (chat.keepsBack(words)) { quiet.touch(SystemClock.elapsedRealtime()); return }
        if (!active) start(words)
        else if (ready) send(words)
        else { queued = words; sending = true }
    }

    private fun send(words: String) {
        quiet.touch(SystemClock.elapsedRealtime())
        if (audio?.speaking == true) socket?.localBargeIn()
        chat.speech(true, words, true)
        chat.phase = Phase.Working
        doing = null
        chat.reminderChoice = false
        sending = true
        socket?.sendText(words)
    }

    fun undo() {
        if (!canUndo) return
        val engine = tools ?: return
        quiet.touch(SystemClock.elapsedRealtime())
        val target = chat.lastChange
        val conversation = chat
        undoing = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    synchronized(engine) {
                        if (conversation.lastChange != target) null else engine.undoFromReceipt()
                    }
                }
                if (result?.optBoolean("ok") == true) {
                    conversation.result("undo", result)
                    socket?.undone()
                    if (active && !typing && !options.talkBack) quiet.saved(SystemClock.elapsedRealtime())
                }
                // Meru says on the card why it's still there.
                else if (result != null && EventCard.of(result) != null) { conversation.error = null; conversation.result("undo", result) }
                else conversation.error = "Couldn’t undo this change. Check Meru."
            } catch (_: Exception) {
                conversation.error = "Couldn’t reach Meru to undo."
            } finally { undoing = false }
        }
    }

    /** A tap on one of the card's answers. Meru made [id] and knows what it stands for; no words are needed. False: something else is being done. */
    fun answer(id: String): Boolean {
        if (id.isEmpty() || sending || undoing || toolBusy) return false
        val engine = tools ?: return false
        quiet.touch(SystemClock.elapsedRealtime())
        val conversation = chat
        val asked = conversation.card
        // Talking over a tap would be two answers to one question.
        audio?.let { if (it.speaking) socket?.localBargeIn() }
        undoing = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    synchronized(engine) { if (conversation.card !== asked) null else engine.answer(id) }
                } ?: return@launch
                conversation.result(EventActions.CHANGE, result)
                socket?.tapped(result)
                if (active) {
                    conversation.finishReply("")
                    if (!conversation.question && !typing && !options.talkBack) quiet.saved(SystemClock.elapsedRealtime())
                }
                if (EventCard.of(result) == null && !result.optBoolean("ok")) conversation.error = "That didn’t work. Say it another way."
            } catch (_: Exception) {
                conversation.error = "Couldn’t reach Meru. Nothing was changed."
            } finally { undoing = false }
        }
        return true
    }

    fun showTranscript() {
        typing = true
        closeAudio()
        if (!ready) kept.finish()
    }

    fun showVoice() {
        typing = false
        if (audio == null) muted = false
        fun refused() { typing = true; chat.error = "Microphone unavailable. You can still type." }
        val current = generation
        if (active && !demo && audio == null && !openAudio { if (generation == current) refused() }) refused()
    }

    fun toggleMute() {
        quiet.touch(SystemClock.elapsedRealtime())
        muted = !muted
        transmit = !muted && audio != null
        if (muted && !ready) kept.finish()
        // A tap after holding switches to hands-free.
        if (!muted) holdMode = false
    }

    /** The mic is held: start a session if none, and send the mic while it's held. */
    fun holdStart() {
        quiet.touch(SystemClock.elapsedRealtime())
        if (!active) start()
        if (!active) return
        holdMode = true
        muted = false
        transmit = audio != null
    }

    /** Let go: stop sending, and tell Google the speech is over so Meru answers now. */
    fun holdEnd() {
        if (!holdMode) return
        quiet.touch(SystemClock.elapsedRealtime())
        muted = true
        transmit = false
        if (kept.finish()) socket?.endAudio()
    }

    /** What was just saved, with its time the way this phone shows times. */
    val doneLine get() = chat.doneLine?.let { clock(it, android.text.format.DateFormat.is24HourFormat(host)) }

    /** Starts the microphone, off the main thread. False: it isn't allowed. [failed]: it couldn't be had after all. */
    private fun openAudio(failed: () -> Unit): Boolean {
        if (host.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false
        val words = kept
        val route = options.route
        val channel = CallAudio(host, { if (transmit) words.add(it) },
            { if (transmit) socket?.localBargeIn() }, route, options.boost)
        audio = channel
        transmit = !muted
        proximity()
        sound.execute {
            if (audio !== channel) return@execute
            if (runCatching { channel.start() }.isFailure) {
                channel.stop()
                main.post { if (audio === channel) { closeAudio(); failed() } }
            }
            // Another output was chosen while it was starting.
            else main.post { if (audio === channel && options.route != route) route(options.route) }
        }
        return true
    }

    fun route(value: String) {
        val am = host.getSystemService(AudioManager::class.java)
        if (audio != null) {
            val devices = am.availableCommunicationDevices
            val preferred = when (value) {
                "speaker" -> listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
                "earpiece" -> listOf(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)
                else -> listOf(AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
            }
            val target = preferred.firstNotNullOfOrNull { type -> devices.firstOrNull { it.type == type } }
            if (target == null || !runCatching { am.setCommunicationDevice(target) }.getOrDefault(false)) {
                chat.error = "That audio output is unavailable."
                return
            }
        }
        options = options.copy(route = value).also { it.save(prefs) }
        proximity()
    }

    private fun proximity() {
        lock?.let { if (it.isHeld) it.release() }
        lock = null
        if (audio != null && options.route == "earpiece") {
            val pm = host.getSystemService(PowerManager::class.java)
            val flag = PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK
            if (pm.isWakeLockLevelSupported(flag)) lock = runCatching {
                pm.newWakeLock(flag, "meru:ear").apply { acquire(30 * 60 * 1000L) }
            }.getOrNull()
        }
    }

    private fun closeAudio() {
        transmit = false
        playing = false
        val old = audio
        spoke = heard
        audio = null
        proximity()
        if (old != null) sound.execute { old.stop() }
    }

    fun reset() {
        end()
        demo = false
        tools = null
        chat = Conversation()
    }

    /** Local walkthrough. Never creates a socket, touches real data or requests the mic. */
    fun preview() {
        if (active || undoing) return
        demo = true
        ready = false
        active = true
        typing = false
        chat = Conversation()
        val desk = FakeMeru()
        val engine = Tools(desk, null)
        tools = engine
        job = scope.launch {
            chat.speech(true, "I just drank two glasses of water", true)
            delay(3600)
            chat.phase = Phase.Working
            delay(1000)
            val result = engine.run("add_count", JSONObject().put("habit", "h2").put("said", "water").put("amount", 2))
            chat.result("add_count", result)
            val water = desk.snapshot().habits.first { it.id == "h2" }
            val left = FakeMeru.num(water.target - water.amount)
            chat.speech(false, if (result.optBoolean("ok")) "Logged. $left more glasses to go." else "Nothing changed.", true)
            delay(4100)
            chat.speech(true, "Add tomorrow’s running club meet.", true)
            delay(2500)
            chat.phase = Phase.Working
            delay(1100)
            // Looked up, and the page has no start time: the one case where an event needs a question.
            val found = desk.keepList("running club", "${java.time.LocalDate.now().plusDays(1)} | Running club", fromPage = true)
            val args = JSONObject().put("from_list", found.optString("list"))
            chat.result("add_events", engine.run("add_events", args))
            val question = "There’s no start time. Add it to Meru anyway?"
            chat.speech(false, question, true)
            chat.finishReply(question)
            demoEvent = args
        }
    }

    private var demoEvent: JSONObject? = null

    fun answerReminder(time: String?) {
        val reply = when (time) {
            null -> "Don’t add it."
            "none" -> "Add without start times and with no reminder."
            else -> "Add without start times and remind me at $time on the day."
        }
        if (!demo) { sendText(reply); return }
        val args = demoEvent ?: return
        demoEvent = null
        chat.speech(true, reply, true)
        chat.reminderChoice = false
        val answer = if (time == null) "No events added." else {
            val result = tools!!.run("add_events", args.put("remind_at", time).put("without_times_ok", true))
            chat.result("add_events", result)
            result.optString("say", "No events added.")
        }
        chat.speech(false, if (answer.startsWith("Added")) "Added for tomorrow." else answer, true)
        job = scope.launch { delay(3200); end() }
    }

    fun end(error: String? = null) {
        if (!active) return
        generation++
        job?.cancel()
        job = null
        lost = heard && !ready && !again
        active = false
        muted = false
        sending = false
        toolBusy = false
        queued = null
        kept.drop()
        socket?.stop()
        socket = null
        closeAudio()
        chat.end()
        chat.error = error
        screen?.invoke(false)
    }
}

/** How long the first connection may take. */
private const val CONNECT = 10_000L
internal const val NO_ANSWER = "Couldn’t connect. Check your network and try again."

/** "Good night", "hi Meru, good night", "good night Meru": the last words of the day. */
private val ENDS_NIGHT = Regex("""good ?night[,.!]*( meru)?$""")
