package com.chiraglabs.meru.meru

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.chiraglabs.meru.ui.meru.BeadOrb
import com.chiraglabs.meru.ui.meru.CardUi
import com.chiraglabs.meru.ui.meru.DayCardView

/**
 * Dev app only (Meru 0.3 slice 5): the day card at the DayCard03 board's place,
 * with the board's own words, or the board's CSS itself in the same spot, to
 * flip between two screenshots.
 *
 *   adb shell am start -n com.chiraglabs.sadhana.dev/com.chiraglabs.meru.meru.CardGalleryActivity --es show board|compose --ez dark false
 */
class CardGalleryActivity : ComponentActivity() {
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val board = intent.getStringExtra("show") == "board"
        val dark = intent.getBooleanExtra("dark", false)
        setContent {
            Box(Modifier.fillMaxSize().background(Color(if (dark) 0xFF0F0F12 else 0xFFF7F6F4))) {
                if (board) {
                    AndroidView(
                        { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.allowFileAccess = true
                                loadUrl("file:///android_asset/daycard_board.html#" + (if (dark) "dark," else "") + "plain")
                            }
                        },
                        Modifier.size(390.dp, 844.dp),
                    )
                } else {
                    // 5 Nov: the card in the app's theme over a plain app and the 40% scrim (Cards board), --es moment day14 for Day 14.
                    val day14 = intent.getStringExtra("moment") == "day14"
                    Box(Modifier.size(390.dp, 844.dp).background(Color(if (dark) 0xFF0E0E10 else 0xFFFFFFFF))) {
                        Box(Modifier.fillMaxSize().background(com.chiraglabs.meru.ui.theme.SystemScrim))
                        val clock = remember { mutableFloatStateOf(0f) }
                        BeadOrb(
                            BeadFrame(if (day14) BeadSky.DAWN else BeadSky.SUNRISE, if (day14) BeadLight.SOON else BeadLight.NOW, BeadPose.OUT, owed = if (day14) 0 else 1), CardBoard.look, dark, 1f, still = true, clock,
                            Modifier.offset(358.dp - 74.dp, 76.dp - 74.dp).size(148.dp),
                        )
                        DayCardView(
                            if (day14) CardBoard.day14 else CardBoard.frame, CardUi(), 0, dark,
                            hueOf = { CardBoard.look.hues[it] }, iconOf = { CardBoard.look.icons[it] }, act = {},
                            modifier = Modifier.align(Alignment.TopCenter).padding(top = 112.dp),
                            maxHeight = 690.dp,
                        )
                    }
                }
            }
        }
    }
}

/** The DayCard03 board's day, word for word. */
object CardBoard {
    private const val MEDITATE = "h:1"
    private const val JOURNAL = "h:2"
    private const val STRETCH = "h:3"
    private const val WATER = "h:4"
    private const val DEEP = "h:5"
    private const val READ = "h:6"
    private const val SUNSET = "h:7"

    val look = com.chiraglabs.meru.ui.meru.BeadLook(
        hues = mapOf(MEDITATE to 0xFFB0ADFB.toInt(), JOURNAL to 0xFFDF9ED9.toInt(), STRETCH to 0xFF82CB92.toInt(), WATER to 0xFF4FCDCD.toInt(), DEEP to 0xFF71C1F7.toInt(), READ to 0xFFDCAF61.toInt(), SUNSET to 0xFFBEB6AC.toInt()),
        icons = mapOf(READ to "reading", MEDITATE to "meditation"),
    )

    /** Cards board, Day 14: two small changes on the morning card. */
    val day14 = DayCardFrame(
        title = "Good morning",
        stamp = "WED 6:14 · 8 TODAY",
        mala = listOf(MEDITATE, JOURNAL, STRETCH, WATER, DEEP, READ).map { MalaDot(it, null, false, DotState.OPEN) } + MalaDot("t:1", null, true, DotState.OPEN) + MalaDot(SUNSET, null, false, DotState.OPEN),
        now = null,
        overdue = emptyList(),
        later = listOf(
            DayRow(MEDITATE, RowKind.TIMED, "6:30", "Meditate", "after coffee", MeruButton("Done", MeruAction.DONE, MEDITATE)),
            DayRow(JOURNAL, RowKind.STEPS, "then", "Journal", "0 of 3 steps", MeruButton("Done", MeruAction.DONE, JOURNAL)),
            DayRow(STRETCH, RowKind.TIMED, "8:00", "Stretch", "quiet after 8:40, waved off twice", MeruButton("Done", MeruAction.DONE, STRETCH)),
        ),
        finished = emptyList(),
        finishedWords = "",
        tuck = MeruButton("Tuck away for 1 hour", MeruAction.TUCK),
        morning = true,
        changes = listOf(
            com.chiraglabs.meru.meru.ChangeRow(MEDITATE, "Meditate", "Meditate has become a habit", "On plan 19 of the last 21 days, strength 88. Meru will stop blooming for it. Its bead stays.",
                MeruButton("Sounds good", MeruAction.COACH_STEP_BACK, MEDITATE), MeruButton("Keep blooming", MeruAction.COACH_KEEP, MEDITATE), strength = 88),
            com.chiraglabs.meru.meru.ChangeRow(READ, "Read", "Read usually starts around 14:10", "Planned for 13:20, it was late 11 of 15 times. Move it to 14:00 so it counts as on plan?",
                MeruButton("Move to 14:00", MeruAction.COACH_MOVE, READ, 840), MeruButton("Leave it", MeruAction.COACH_LEAVE, READ)),
        ),
    )

    val frame = DayCardFrame(
        title = "5 left today",
        stamp = "TUE 13:05 · 4 KEPT",
        mala = listOf(
            MalaDot(MEDITATE, null, false, DotState.KEPT), MalaDot(JOURNAL, null, false, DotState.KEPT), MalaDot(STRETCH, null, false, DotState.KEPT),
            MalaDot(WATER, null, false, DotState.OPEN), MalaDot(DEEP, null, false, DotState.KEPT), MalaDot(READ, null, false, DotState.NOW),
            MalaDot("t:1", null, true, DotState.OPEN), MalaDot("t:2", null, true, DotState.OPEN), MalaDot(SUNSET, null, false, DotState.OPEN),
        ),
        now = NowPanel(
            READ, "NOW · AFTER LUNCH", "Read", "20 pages · on plan until 14:00 · 9-day run", RowKind.CHECK,
            listOf(MeruButton("Done", MeruAction.DONE, READ), MeruButton("Later", MeruAction.LATER, READ)),
            listOf(MeruButton("An hour later", MeruAction.LATER, READ, 60), MeruButton("Not today", MeruAction.NOT_TODAY, READ)),
        ),
        overdue = listOf(DayRow("t:9", RowKind.OVERDUE, "Fri", "Submit expense receipts", "· due Fri", MeruButton("Done", MeruAction.TASK_DONE, "t:9"))),
        later = listOf(
            DayRow(WATER, RowKind.COUNT, "8–20", "Water", "5 of 8, on pace", progress = 5f / 8f, plus = MeruButton("+1", MeruAction.PLUS, WATER, 1)),
            DayRow("t:1", RowKind.TASK, "18:00", "Pay rent", "due today", MeruButton("Done", MeruAction.TASK_DONE, "t:1")),
            DayRow("t:2", RowKind.TASK, "19:30", "Call mom", "", MeruButton("Done", MeruAction.TASK_DONE, "t:2")),
            DayRow(SUNSET, RowKind.CHECK, "22:00", "Digital sunset", "until 6:00", MeruButton("Done", MeruAction.DONE, SUNSET)),
        ),
        finished = listOf(DayRow(MEDITATE, RowKind.FINISHED, "", "Meditate", "kept")),
        finishedWords = "4 kept · Meditate, Journal, Stretch +1",
        tuck = MeruButton("Tuck away for 1 hour", MeruAction.TUCK),
    )
}
