package com.chiraglabs.meru.live

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class Line(val who: String, val text: String)

class DiagnosticsActivity : ComponentActivity() {

    // Pretend Meru, shaped like the real one. Nothing touches the real app.
    private var version by mutableIntStateOf(0)
    private val meru = FakeMeru(existingLunch = true, onChange = { runOnUiThread { version++ } })
    private val lines = mutableStateListOf<Line>()
    private val gaps = mutableStateListOf<Long>()
    private var status by mutableStateOf("Not started")
    private var tokens by mutableIntStateOf(0)
    private var running by mutableStateOf(false)
    private var level by mutableFloatStateOf(0f)
    private var lastServerGap by mutableStateOf<Long?>(null)
    private var search by mutableStateOf(false)

    // Settings that change how it hears and talks. Kept between runs.
    private lateinit var prefs: android.content.SharedPreferences
    private var language by mutableStateOf("English")
    private var route by mutableStateOf("auto")
    private var boost by mutableStateOf(false)
    /** Talk to the pretend Meru (the evals' data) instead of the real one on this phone. */
    private var pretend by mutableStateOf(false)
    private var meruStatus by mutableStateOf("")
    private var earLock: android.os.PowerManager.WakeLock? = null

    private var audio: CallAudio? = null
    private var webSearch: WebSearch? = null
    private var session: LiveSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        prefs = getSharedPreferences("meru_live", Context.MODE_PRIVATE)
        language = prefs.getString("language", "English").orEmpty()
        route = prefs.getString("route", "auto").orEmpty()
        boost = prefs.getBoolean("boost", false)
        pretend = prefs.getBoolean("pretend", false)
        setContent {
            val dark = isSystemInDarkTheme()
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Screen(
                        savedKey = LiveKeys.read(prefs, "key"),
                        savedModel = prefs.getString("model", "gemini-4-live").orEmpty(),
                        savedVoice = prefs.getString("voice", "Kore").orEmpty(),
                        savedTavily = LiveKeys.read(prefs, "tavily"),
                        savedWait = prefs.getInt("wait", 1200),
                        onWait = { prefs.edit().putInt("wait", it).apply() },
                        onSave = { k, m, v, t -> LiveKeys.save(prefs, k, t); prefs.edit().putString("model", m).putString("voice", v).apply() },
                    )
                }
            }
        }
    }

    @Composable
    private fun Screen(savedKey: String, savedModel: String, savedVoice: String, savedTavily: String, savedWait: Int, onWait: (Int) -> Unit, onSave: (String, String, String, String) -> Unit) {
        var wait by remember { mutableIntStateOf(savedWait) }
        var key by remember { mutableStateOf(savedKey) }
        var tavily by remember { mutableStateOf(savedTavily) }
        var model by remember { mutableStateOf(savedModel) }
        var voice by remember { mutableStateOf(savedVoice) }
        var editing by remember { mutableStateOf(savedKey.isBlank()) }
        val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) begin(key.trim(), model.trim(), voice.trim(), tavily.trim(), wait) else status = "Needs the microphone"
        }
        LaunchedEffect(running) {
            while (running) {
                level = audio?.level ?: 0f
                delay(80)
            }
            level = 0f
        }

        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(8.dp))
            Text("Meru Live", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Text(
                if (pretend) "Gemini Live on your own free key, with pretend data." else "Gemini Live on your own free key, talking to your Meru. ${meruStatus}",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))

            if (editing) {
                OutlinedTextField(
                    value = key, onValueChange = { key = it }, singleLine = true,
                    label = { Text("Gemini API key (from aistudio.google.com)") },
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = tavily, onValueChange = { tavily = it }, singleLine = true,
                    label = { Text("Tavily key for web search (optional, tavily.com)") },
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(value = model, onValueChange = { model = it }, singleLine = true, label = { Text("Model") }, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Kore", "Zephyr", "Puck", "Charon", "Aoede").forEach { v ->
                        FilterChip(selected = voice == v, onClick = { voice = v }, label = { Text(v) })
                    }
                }
                Button(
                    enabled = key.isNotBlank(),
                    onClick = { onSave(key.trim(), model.trim(), voice.trim(), tavily.trim()); editing = false },
                ) { Text("Save") }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$model · $voice · key ••••${key.takeLast(4)} · ${if (tavily.isBlank()) "search: Wikipedia" else "search: Tavily"}", fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TextButton(enabled = !running, onClick = { editing = true }) { Text("Change") }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Wait after you pause", fontSize = 13.sp)
                    listOf(800, 1200, 1800, 2500).forEach { ms ->
                        FilterChip(enabled = !running, selected = wait == ms, onClick = { wait = ms; onWait(ms) }, label = { Text("${ms / 1000.0} s") })
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("I speak", fontSize = 13.sp)
                    val phone = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].getDisplayLanguage(java.util.Locale.ENGLISH)
                    (listOf("English", "Hindi", "Kannada") + listOf(phone)).distinct().forEach { l ->
                        FilterChip(enabled = !running, selected = language == l, onClick = { language = l; prefs.edit().putString("language", l).apply() }, label = { Text(l) })
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Sound", fontSize = 13.sp)
                    listOf("auto" to "Auto", "speaker" to "Speaker", "earpiece" to "To my ear").forEach { (k, l) ->
                        FilterChip(enabled = !running, selected = route == k, onClick = { route = k; prefs.edit().putString("route", k).apply() }, label = { Text(l) })
                    }
                    FilterChip(enabled = !running, selected = boost, onClick = { boost = !boost; prefs.edit().putBoolean("boost", boost).apply() }, label = { Text("Mic boost (phone further away)") })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Data", fontSize = 13.sp)
                    FilterChip(enabled = !running, selected = !pretend, onClick = { pretend = false; prefs.edit().putBoolean("pretend", false).apply() }, label = { Text("My Meru") })
                    FilterChip(enabled = !running, selected = pretend, onClick = { pretend = true; prefs.edit().putBoolean("pretend", true).apply() }, label = { Text("Pretend") })
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    enabled = !editing,
                    onClick = {
                        if (evalRunning) Unit
                        else if (running) end()
                        else if (ContextCompat.checkSelfPermission(this@DiagnosticsActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) begin(key.trim(), model.trim(), voice.trim(), tavily.trim(), wait)
                        else askMic.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    modifier = Modifier.height(52.dp),
                ) { Text(if (running) "Stop" else "Start talking", fontSize = 17.sp) }
                Spacer(Modifier.width(14.dp))
                // Mic level: should jump when you talk, and stay low while Gemini talks (echo removed).
                Box(Modifier.size(18.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f + 0.85f * level)))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(status, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    audio?.let { Text("${it.route} · echo cancel ${if (it.aecOn) "on" else "off"} · $tokens tokens", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }

            if (!running) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        enabled = !editing && !evalRunning && key.isNotBlank(),
                        onClick = { runEvals(key.trim(), model.trim()) },
                    ) { Text(if (evalRunning) "Checking…" else "Run checks (${Evals.cases.size})") }
                    TextButton(
                        enabled = !editing && !evalRunning && key.isNotBlank(),
                        onClick = { runEvals(key.trim(), model.trim(), setOf(Evals.LUNCH_CASE)) },
                    ) { Text("Test lunch") }
                    val failed = prefs.getString("failed", "").orEmpty().split(",").filter { it.isNotBlank() }
                    if (failed.isNotEmpty() && !evalRunning) {
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { runEvals(key.trim(), model.trim(), failed.toSet()) }) { Text("Re-run ${failed.size} failed") }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            val sorted = gaps.sorted()
            Text(
                if (gaps.isEmpty()) "Reply gap: talk to it and stop; the time to its first sound shows here."
                else "Reply gap  last ${gaps.last()} ms · median ${sorted[sorted.size / 2]} ms · ${gaps.size} turns" +
                    (lastServerGap?.let { " · after Google heard you stop: $it ms" } ?: ""),
                fontSize = 13.sp,
            )

            Spacer(Modifier.height(8.dp))
            if (pretend) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                val m = version.let { meru.snapshot() }
                Column(Modifier.padding(12.dp)) {
                    Text("PRETEND MERU", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    m.timer?.let { t ->
                        val sec = java.time.Duration.between(t.startedAt, LocalDateTime.now()).seconds
                        Text("⏱ ${t.title}  ${sec / 60}:${"%02d".format(sec % 60)}" + (t.plannedMinutes?.let { " of $it min" } ?: ""), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFE07A1F))
                    }
                    m.habits.forEach { h ->
                        val p = when (h.kind) {
                            Kind.CHECK -> if (h.steps.isNotEmpty()) "  ·  " + h.steps.joinToString(" ") { (if (it.done) "✓" else "○") + it.title } else ""
                            else -> "  ·  ${FakeMeru.num(h.amount)}/${FakeMeru.num(h.target)} ${h.unit}"
                        }
                        Item((if (h.complete) "✓ " else "○ ") + h.title + p, h.complete)
                    }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    m.dayLog.forEach { (kind, at) ->
                        Item("Day log · $kind · ${at.toLocalTime().withSecond(0).withNano(0)}", false)
                    }
                    m.tasks.forEach { t ->
                        val c = if (t.checklist.isEmpty()) "" else "  ·  " + t.checklist.joinToString(" ") { (if (it.done) "✓" else "○") + it.title }
                        Item(
                            (if (t.done) "✓ " else "□ ") + t.title + "  ·  " + meru.human(t.dueDate, t.dueTime) +
                                (if (t.priority == 2) " · high" else "") + (if (t.stage == Stage.DOING || t.stage == Stage.WAITING) " · " + t.stage.name.lowercase() else "") +
                                (if (t.repeat.isNotBlank()) " · ${t.repeat}" else "") + c,
                            t.done,
                        )
                    }
                    if (m.events.isNotEmpty()) {
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        Text("CALENDAR · ${m.events.size}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        m.events.sortedWith(compareBy({ it.date }, { it.time ?: java.time.LocalTime.MIN })).take(5).forEach { e ->
                            Item("◆ ${meru.whenOf(e)}  ${e.title}${if (e.yearly) "  (every year)" else ""}${if (e.note.isNotBlank()) "  · " + e.note else ""}", false)
                        }
                        if (m.events.size > 5) Text("+ ${m.events.size - 5} more", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            }

            Spacer(Modifier.height(8.dp))
            val listState = rememberLazyListState()
            LaunchedEffect(lines.size, lines.lastOrNull()?.text?.length) { if (lines.isNotEmpty()) listState.scrollToItem(lines.size - 1) }
            LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
                items(lines) { l ->
                    Text(
                        (if (l.who == "you") "You: " else if (l.who == "tool") "" else "Gemini: ") + l.text,
                        fontSize = 15.sp,
                        color = when (l.who) {
                            "you" -> MaterialTheme.colorScheme.onSurface
                            "tool" -> Color(0xFF2E7D32)
                            else -> MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.padding(vertical = 3.dp),
                    )
                }
            }
            if (lines.isNotEmpty() && !running) OutlinedButton(onClick = { lines.clear(); gaps.clear() }) { Text("Clear") }
        }
    }

    @Composable
    private fun Item(text: String, done: Boolean) {
        Text(text, fontSize = 14.sp, textDecoration = if (done) TextDecoration.LineThrough else null, modifier = Modifier.padding(vertical = 1.dp))
    }

    private var evalRunning by mutableStateOf(false)

    /** Typed conversations through the same model and actions, checked on what was saved. */
    private fun runEvals(key: String, model: String, only: Set<String>? = null) {
        if (evalRunning || running) return
        evalRunning = true
        lines.clear()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        TestLog.file = getExternalFilesDir(null)?.let { dir ->
            java.io.File(dir, "live-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + "-evals.log")
        }
        Thread {
            runCatching {
                Evals.run(key, model, getExternalFilesDir(null), only) { line -> runOnUiThread { lines.add(Line("tool", line)); status = line.take(60) } }
                val previous = prefs.getString("failed", "").orEmpty().split(",").filter { it.isNotBlank() }
                val keep = if (only == null) emptyList() else previous.filterNot { it in only }
                prefs.edit().putString("failed", (keep + Evals.lastFailed).distinct().joinToString(",")).apply()
            }.onFailure { e -> runOnUiThread { lines.add(Line("tool", "checks stopped: ${e.message}")) } }
            runOnUiThread {
                evalRunning = false
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }.start()
    }

    private fun begin(key: String, model: String, voice: String, tavily: String, waitMs: Int) {
        if (running || key.isBlank()) return
        // The real Meru on this phone, through its voice door; or the pretend one.
        val port: MeruPort = if (pretend) meru else {
            val (found, why) = RealMeru.find(this)
            meruStatus = why
            found ?: run { status = why; return }
        }
        running = true
        tokens = 0
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val events = object : LiveEvents {
            override fun status(text: String) = runOnUiThread { status = text }
            override fun you(text: String, newTurn: Boolean) = runOnUiThread { add("you", text, newTurn) }
            override fun gemini(text: String, newTurn: Boolean) = runOnUiThread { add("gemini", text, newTurn) }
            override fun geminiCut(heard: String) = runOnUiThread {
                val i = lines.indexOfLast { it.who == "gemini" }
                if (i >= 0) lines[i] = lines[i].copy(text = (heard.ifEmpty { "" }) + " —")
            }
            override fun latency(fromLastWordMs: Long?, fromServerEndMs: Long?) = runOnUiThread {
                fromLastWordMs?.let { gaps.add(it) }
                lastServerGap = fromServerEndMs
            }
            override fun tokens(total: Int) = runOnUiThread { tokens = total }
            override fun searched(queries: String) = runOnUiThread { if (queries.isNotBlank()) lines.add(Line("tool", "→ Google: $queries")) }
            override fun tool(name: String, args: JSONObject, result: JSONObject) = runOnUiThread {
                val what = result.optString("say").ifBlank { result.optString("error").ifBlank { "ok" } }
                lines.add(Line("tool", "→ $name ${args.toString().take(80)}  ($what)"))
            }
            override fun ended(reason: String) = runOnUiThread {
                status = reason
                end(keepStatus = true)
            }
        }
        TestLog.file = getExternalFilesDir(null)?.let { dir ->
            java.io.File(dir, "live-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".log")
        }
        webSearch = WebSearch(key, tavily)
        TestLog.d("pause before replying: $waitMs ms")
        val instructions = Brain.instructions(language, LocalDateTime.now(), ZoneId.systemDefault(), port)
        val tools = Tools(port, webSearch, note = { msg -> runOnUiThread { lines.add(Line("tool", msg)) } }, heard = { session?.heard().orEmpty() }, turn = { session?.utterance ?: -1 },
            counts = { session?.counts().orEmpty() })
        TestLog.d("settings: language $language, sound $route, mic boost $boost; instructions ${instructions.length} chars, tools ${Brain.tools("report" in port.actions, port.actions).toString().length} chars")
        val s = LiveSession(
            key, model, voice, instructions, Brain.tools("report" in port.actions, port.actions), search, tools::run, { audio }, events, waitMs,
            isWrite = Brain::changed,
            claimCheck = language == "English",
            latinOnly = language == "English",
        )
        session = s
        audio = CallAudio(this, onMic = { s.sendMic(it) }, onBargeIn = { s.localBargeIn() }, wantRoute = route, boost = boost).also { it.start() }
        // Held to the ear like a call: the screen goes dark against your face, as in the phone app.
        // A nice-to-have: if the phone has no proximity sensor or refuses, talking still works.
        if (route == "earpiece") {
            val pm = getSystemService(android.os.PowerManager::class.java)
            earLock = runCatching {
                if (!pm.isWakeLockLevelSupported(android.os.PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) null
                else pm.newWakeLock(android.os.PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "meru:ear").also { it.acquire(30 * 60 * 1000L) }
            }.onFailure { TestLog.d("screen-off near the ear unavailable: ${it.message}") }.getOrNull()
            TestLog.d("to my ear: screen-off ${if (earLock != null) "on" else "not available"}")
        }
        s.start()
    }

    private fun add(who: String, text: String, newTurn: Boolean) {
        val last = lines.lastOrNull()
        if (!newTurn && last != null && last.who == who) lines[lines.size - 1] = last.copy(text = last.text + text)
        else lines.add(Line(who, text.trimStart()))
    }

    private fun end(keepStatus: Boolean = false) {
        session?.stop(); session = null
        audio?.stop(); audio = null
        earLock?.let { if (it.isHeld) it.release() }; earLock = null
        running = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (!keepStatus) status = "Stopped"
    }

    /** Looks for Meru each time the screen comes back, so the line under the title is true. */
    override fun onResume() {
        super.onResume()
        if (pretend || running) return
        Thread {
            val (found, why) = RealMeru.find(this)
            val day = found?.brief()?.take(160)
            runOnUiThread { meruStatus = why }
            TestLog.d("meru: $why ${day.orEmpty()}")
        }.start()
    }

    override fun onDestroy() {
        end()
        super.onDestroy()
    }
}
