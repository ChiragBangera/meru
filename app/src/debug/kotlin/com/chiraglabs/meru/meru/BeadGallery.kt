package com.chiraglabs.meru.meru

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.chiraglabs.meru.ui.meru.BeadLook
import com.chiraglabs.meru.ui.meru.BeadMoment
import com.chiraglabs.meru.ui.meru.BeadScene
import com.chiraglabs.meru.ui.meru.BeadSize
import com.chiraglabs.meru.ui.theme.rememberReduceMotion

/**
 * Dev app only (Meru 0.3 slice 2): every bead state over a light and a dark app,
 * as on the States03 board, in Standard or Large, animations on or off.
 *
 *   adb shell am start -n com.chiraglabs.sadhana.dev/com.chiraglabs.meru.meru.BeadGalleryActivity
 *     --es size large  --ez still true
 *     --es mode compare --ei state 4 --ef t 1500   board's CSS above, Compose below, both frozen at t ms
 */
class BeadGalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val compare = intent.getStringExtra("mode") == "compare"
        val state = intent.getIntExtra("state", 1)
        val t = if (intent.hasExtra("t")) intent.getFloatExtra("t", 0f) else null
        val large = intent.getStringExtra("size") == "large"
        val stillExtra = if (intent.hasExtra("still")) intent.getBooleanExtra("still", false) else null
        setContent {
            val reduce = rememberReduceMotion()
            var size by remember { mutableStateOf(if (large) BeadSize.LARGE else BeadSize.STANDARD) }
            var still by remember { mutableStateOf(stillExtra ?: reduce) }
            Box(Modifier.fillMaxSize().background(Color(0xFFF5F3EE)).safeDrawingPadding()) {
                if (compare) Compare(BeadGallery.cells[(state - 1).coerceIn(0, BeadGallery.cells.lastIndex)], state, t, size, still)
                else Gallery(size, still, onSize = { size = it }, onStill = { still = it })
            }
        }
    }
}

/** One board cell: the frame, how the board places the bead, and its name. */
data class GalleryCell(
    val n: Int,
    val title: String,
    val frame: BeadFrame,
    val centerY: Dp,
    val moment: BeadMoment = BeadMoment.PILL,
    val shy: Boolean = false,
    val loops: Boolean = false,
    val look: BeadLook = BeadGallery.look,
)

object BeadGallery {
    private const val MEDITATE = "h:1"
    private const val JOURNAL = "h:2"
    private const val STRETCH = "h:3"
    private const val WATER = "h:4"
    private const val DEEP = "h:5"
    private const val READ = "h:6"
    private const val SUNSET = "h:7"
    private const val RENT = "t:1"

    /** The habits' light tints (their dark-theme hues), as the board draws them. */
    val look = BeadLook(
        hues = mapOf(MEDITATE to 0xFFB0ADFB.toInt(), JOURNAL to 0xFFDF9ED9.toInt(), STRETCH to 0xFF82CB92.toInt(), WATER to 0xFF4FCDCD.toInt(), DEEP to 0xFF71C1F7.toInt(), READ to 0xFFDCAF61.toInt(), SUNSET to 0xFFBEB6AC.toInt()),
        icons = mapOf(MEDITATE to "meditation", JOURNAL to "journaling", STRETCH to "pushups", WATER to "hydration", DEEP to "work", READ to "reading", SUNSET to "digital_detox"),
        progress = mapOf(WATER to 3f / 8f),
        timerProgress = .38f,
        timerMinutes = 12,
    )

    private fun b(key: String) = Bead(BeadState.OPEN, null, key.startsWith("t:"), key)
    private fun tail(vararg keys: String) = keys.map(::b)

    private val meditatePill = BeadPill(PillKind.NOW, "Meditate", "20 min · until 7:10", MeruButton("Start", MeruAction.START, MEDITATE), keys = listOf(MEDITATE))

    val cells = listOf(
        GalleryCell(1, "Tucked · dusk", BeadFrame(BeadSky.DUSK, BeadLight.CORE, BeadPose.TUCKED, tail = tail(MEDITATE, JOURNAL, STRETCH, RENT)), 44.dp),
        GalleryCell(2, "Dawn", BeadFrame(BeadSky.DAWN, BeadLight.SOON, BeadPose.OUT, tail = tail(MEDITATE, JOURNAL, STRETCH, RENT), glowKey = MEDITATE), 44.dp),
        GalleryCell(3, "Bloom", BeadFrame(BeadSky.SUNRISE, BeadLight.NOW, BeadPose.OUT, tail = tail(JOURNAL, STRETCH), lotus = true, pill = meditatePill), 56.dp, moment = BeadMoment.BLOOM, loops = true),
        GalleryCell(4, "Pill", BeadFrame(BeadSky.SUNRISE, BeadLight.NOW, BeadPose.OUT, tail = tail(JOURNAL, STRETCH), lotus = true, pill = meditatePill), 51.dp),
        GalleryCell(5, "Bundle", BeadFrame(BeadSky.SUNRISE, BeadLight.NOW, BeadPose.OUT, tail = tail(DEEP, READ, RENT), lotus = true, pill = BeadPill(PillKind.BUNDLE, "2 now", "Stretch · Water", keys = listOf(STRETCH, WATER))), 51.dp),
        GalleryCell(6, "Daylight · running", BeadFrame(BeadSky.DAYLIGHT, BeadLight.TIMER, BeadPose.OUT, tail = tail(JOURNAL, STRETCH), runningKey = MEDITATE), 46.dp),
        GalleryCell(7, "Gold · kept", BeadFrame(BeadSky.GOLD, BeadLight.CHECK, BeadPose.OUT, tail = tail(JOURNAL, STRETCH), pill = BeadPill(PillKind.KEPT, "Kept on plan · strength 87", keys = listOf(MEDITATE))), 48.dp),
        GalleryCell(8, "Pace", BeadFrame(BeadSky.DUSK, BeadLight.CORE, BeadPose.OUT, tail = tail(DEEP, READ), hold = MeruButton("+2 Water · 5 of 8", MeruAction.PLUS, WATER, 2)), 44.dp, moment = BeadMoment.HELD, loops = true),
        GalleryCell(9, "Owed", BeadFrame(BeadSky.DUSK, BeadLight.CORE, BeadPose.OUT, owed = 1, tail = tail(RENT, DEEP, READ)), 44.dp),
        GalleryCell(10, "Chain", BeadFrame(BeadSky.SUNRISE, BeadLight.NOW, BeadPose.OUT, tail = tail(JOURNAL, STRETCH), glowKey = JOURNAL, pill = BeadPill(PillKind.CHAIN, "Next: Journal", "after meditating", more = listOf(MeruButton("Undo kept", MeruAction.UNDO_ITEM, MEDITATE)), keys = listOf(JOURNAL))), 51.dp),
        GalleryCell(11, "Last call", BeadFrame(BeadSky.SUNRISE, BeadLight.NOW, BeadPose.OUT, tail = tail(DEEP, READ), lotus = true, pill = BeadPill(PillKind.LAST_CALL, "Last 10 min", "Deep work, on plan", MeruButton("Start", MeruAction.START, DEEP), keys = listOf(DEEP))), 51.dp),
        GalleryCell(12, "Evening", BeadFrame(BeadSky.EVENING, BeadLight.MOON, BeadPose.OUT, tail = tail(RENT, SUNSET)), 44.dp),
        GalleryCell(13, "Night · quiet", BeadFrame(BeadSky.NIGHT, BeadLight.STAR, BeadPose.NIGHT), 62.dp),
        GalleryCell(14, "Tucked · call or camera", BeadFrame(BeadSky.DUSK, BeadLight.CORE, BeadPose.TUCKED), 43.dp, shy = true),
        GalleryCell(15, "All kept", BeadFrame(BeadSky.GOLD, BeadLight.SUN, BeadPose.OUT, lotus = true, pill = BeadPill(PillKind.ALL_KEPT, "All 9 kept", "Tomorrow: 9 practices")), 48.dp),
        // 5 Nov Beads board 16 and 17.
        GalleryCell(16, "Running · just started", BeadFrame(BeadSky.DAYLIGHT, BeadLight.TIMER, BeadPose.OUT, runningKey = MEDITATE, pill = BeadPill(
            PillKind.RUNNING, "Meditate", "12:18 left · focusing",
            more = listOf(MeruButton("Pause", MeruAction.TIMER_PAUSE, MEDITATE), MeruButton("Finish", MeruAction.TIMER_FINISH, MEDITATE)),
            keys = listOf(MEDITATE),
        )), 51.dp),
        GalleryCell(17, "Task due", BeadFrame(BeadSky.SUNRISE, BeadLight.NOW, BeadPose.OUT, tail = tail(RENT, "t:2"), lotus = true, pill = BeadPill(
            PillKind.NOW, "Pay rent · due now", "Monthly on the 6th", MeruButton("Done", MeruAction.TASK_DONE, RENT),
            more = listOf(MeruButton("Tomorrow", MeruAction.TASK_TOMORROW, RENT)), keys = listOf(RENT),
        )), 51.dp),
    )
}

private val Ink = Color(0xFF1A1814)
private val Ink2 = Color(0xFF5F5B53)

@Composable
private fun Gallery(size: BeadSize, still: Boolean, onSize: (BeadSize) -> Unit, onStill: (Boolean) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("MERU 0.3 · THE BEAD", style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8A4B00)))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Toggle("Standard 44", size == BeadSize.STANDARD) { onSize(BeadSize.STANDARD) }
                    Toggle("Large 56", size == BeadSize.LARGE) { onSize(BeadSize.LARGE) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Toggle("Animations on", !still) { onStill(false) }
                    Toggle("Remove animations", still) { onStill(true) }
                }
            }
        }
        items(BeadGallery.cells, key = { it.n }) { cell ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pair(cell, size, still, null, Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(cell.title, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = Ink))
                    Text("%02d".format(cell.n), style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink2))
                }
            }
        }
    }
}

@Composable
private fun Toggle(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(10.dp)).background(if (on) Ink else Color(0xFFECE9E2)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    ) { Text(label, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (on) Color.White else Ink)) }
}

/** The board's own CSS for this cell above, the Compose drawing below, the same width and both at [t] ms. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Compare(cell: GalleryCell, state: Int, t: Float?, size: BeadSize, still: Boolean) {
    val w = 360
    Column {
        AndroidView(
            { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = true
                    setBackgroundColor(0xFFF5F3EE.toInt())
                    val q = "state=$state&w=$w" + (t?.let { "&t=$it" } ?: "")
                    webChromeClient = object : android.webkit.WebChromeClient() {
                        override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                            android.util.Log.d("BeadGallery", "board: ${m.message()} @${m.lineNumber()}")
                            return true
                        }
                    }
                    loadUrl("file:///android_asset/bead_board.html#$q")
                }
            },
            Modifier.width(w.dp).height(272.dp),
        )
        Spacer(Modifier.height(8.dp))
        Pair(cell, size, still, t, Modifier.width(w.dp))
    }
}

/** States03 `.pair`: the light app above, the dark one below, each 136 tall (taller at Large, so nothing clips). */
@Composable
private fun Pair(cell: GalleryCell, size: BeadSize, still: Boolean, t: Float?, modifier: Modifier) {
    val k = size.scale
    Column(modifier) {
        listOf(false, true).forEach { dark ->
            Box(Modifier.fillMaxWidth().height(136.dp * k).clip(RoundedCornerShape(0.dp)).background(if (dark) Color(0xFF0F0F12) else Color(0xFFFBFAF8))) {
                AppSketch(cell, dark, 136.dp * k)
                BeadScene(
                    cell.frame, cell.look, dark, Modifier.fillMaxSize(),
                    size = size, still = still, centerY = cell.centerY * k, moment = cell.moment, shy = cell.shy, loops = cell.loops, frozenAtMs = t,
                )
            }
        }
    }
}

/** `.sk` lines (or the call screen), and the LIGHT / DARK label. */
@Composable
private fun AppSketch(cell: GalleryCell, dark: Boolean, height: Dp) {
    val line = if (dark) Color(0xFF2A2A2E) else Color(0xFFE4E1DC)
    val disc = if (dark) Color(0xFF2E2E34) else Color(0xFFDDD9D2)
    if (cell.shy) {
        Box(Modifier.fillMaxWidth().height(136.dp)) {
            val mid = 180.dp
            Box(Modifier.offset(mid - 20.dp, 18.dp).size(40.dp).clip(RoundedCornerShape(50)).background(disc))
            Box(Modifier.offset(mid - 48.dp, 66.dp).size(96.dp, 9.dp).clip(RoundedCornerShape(4.dp)).background(line))
            listOf(-64, -15, 34).forEach { x -> Box(Modifier.offset(mid + x.dp, 92.dp).size(30.dp).clip(RoundedCornerShape(50)).background(disc)) }
        }
    } else {
        listOf(22 to 120, 40 to 150, 58 to 100).forEach { (top, w) ->
            Box(Modifier.offset(14.dp, top.dp).size(w.dp, 9.dp).clip(RoundedCornerShape(4.dp)).background(line))
        }
    }
    val label = when {
        cell.shy && dark -> "DARK · CAMERA IN USE"
        cell.shy -> "LIGHT · IN A CALL"
        dark -> "DARK"
        else -> "LIGHT"
    }
    Text(
        label,
        Modifier.offset(14.dp, height - 22.dp),
        style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp, color = if (dark) Color(0xFFA8A298) else Ink2),
    )
}
