package com.chiraglabs.meru.live

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.core.net.toUri

// The card is dark ink in both themes and in both apps, so its colours are its own.
private val CardInk = Color(0xFF1A1814)
private val CardWords = Color(0xFFEEEAE3)
private val CardPaper = Color(0xFFF5F3EE)
private val Under = CardWords.copy(alpha = .72f)
private const val MOST_LINES = 10

/** Under the card's sentence: which calendar, what it was before, what it overlaps. */
@Composable
fun EventCardLines(card: EventCard, modifier: Modifier = Modifier) {
    if (card.subs.isEmpty()) return
    // A whole week: it scrolls inside the card, so the buttons under it stay in reach.
    val long = if (card.subs.size > MOST_LINES) Modifier.heightIn(max = with(LocalDensity.current) { (MOST_LINES * 20).sp.toDp() }).verticalScroll(rememberScrollState()) else Modifier
    Column(modifier.padding(top = 4.dp).then(long), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        card.subs.forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                if (line.color != null || line.task) {
                    // As tall as the text it stands beside, at any text size.
                    val side = with(LocalDensity.current) { 13.sp.toDp() }
                    Box(Modifier.padding(top = side * .27f)) { CardMark(line.color, line.task, side) }
                }
                Text(
                    if (line.old) buildAnnotatedString { append("was "); withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(line.text) } }
                    else buildAnnotatedString { append(line.text) },
                    style = LocalTextStyle.current.copy(fontSize = 13.5.sp, lineHeight = 19.sp, fontWeight = if (line.strong) FontWeight.Bold else FontWeight.Medium),
                    color = if (line.strong) CardWords else Under,
                )
            }
        }
    }
}

/** What can be tapped: the answers to a question, then the buttons. */
@Composable
fun EventCardActions(card: EventCard, onChoose: (EventCard.Choice) -> Unit, onPress: (EventCard.Button) -> Unit, modifier: Modifier = Modifier) {
    if (card.choices.isEmpty() && card.buttons.isEmpty()) return
    Column(modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        card.choices.forEach { choice ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = .08f))
                    .clickable(role = Role.Button) { onChoose(choice) }.heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CardMark(choice.color, choice.task, with(LocalDensity.current) { 16.sp.toDp() })
                Column(Modifier.weight(1f)) {
                    Text(choice.title, style = LocalTextStyle.current.copy(fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.ExtraBold), color = CardWords)
                    if (choice.sub.isNotEmpty()) Text(choice.sub, style = LocalTextStyle.current.copy(fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium), color = Under)
                }
            }
        }
        if (card.buttons.isNotEmpty()) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            card.buttons.forEach { b ->
                val ink = if (b.main) CardInk else CardWords
                Row(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(15.dp)).background(if (b.main) CardPaper else Color.White.copy(alpha = .10f))
                        .clickable(role = Role.Button) { onPress(b) }.heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                ) {
                    if (b.main && (b.act == EventCard.Act.OPEN_EVENT || b.act == EventCard.Act.OPEN_SITE)) Icon(LiveIcons.OpenOutside, null, Modifier.size(16.dp), tint = ink)
                    Text(b.label, style = LocalTextStyle.current.copy(fontSize = 13.5.sp, lineHeight = 17.5.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center), color = ink)
                }
            }
        }
    }
}

/** The small calendar in its own colour, or the square Meru draws for a task. */
@Composable
private fun CardMark(color: Int?, task: Boolean, size: Dp) {
    if (task) { Box(Modifier.size(size - 1.dp).border(2.dp, Under, RoundedCornerShape(size * .25f))); return }
    if (color == null) return
    val hue = Color(seen(color))
    Box(Modifier.size(size).drawBehind {
        val u = this.size.width / 12f
        val corner = CornerRadius(2.5f * u)
        drawRoundRect(hue, Offset(u, u), Size(10 * u, 10 * u), corner, Stroke(1.8f * u))
        drawRoundRect(hue, Offset(u, u), Size(10 * u, 4 * u), corner)
        drawRect(hue, Offset(u, 3 * u), Size(10 * u, 2 * u))
    })
}

/** A calendar's own colour, made lighter only as far as it needs to be seen on the card (3 to 1). */
internal fun seen(color: Int): Int {
    val full = color or (0xFF shl 24)
    return (0..10).map { ColorUtils.blendARGB(full, CardWords.toArgb(), it / 10f) }.first { ColorUtils.calculateContrast(it, CardInk.toArgb()) >= 3.0 }
}

/** The buttons that open something outside Meru. False when nothing could, or it isn't one of those. [meru]: the app Android's settings are for. */
fun Context.openFor(button: EventCard.Button, meru: String = packageName): Boolean {
    val intent = eventIntent(button, meru) ?: return false
    val apps = if (button.act == EventCard.Act.ANDROID_SETTINGS) listOf(null) else listOf("com.google.android.calendar", null)
    return apps.any { app -> runCatching { startActivity(Intent(intent).setPackage(app)) }.isSuccess }
}

/** An event's value is "id begin end"; a calendar's is the moment to show. */
internal fun eventIntent(button: EventCard.Button, meru: String): Intent? {
    val numbers = button.value.split(' ').mapNotNull { it.toLongOrNull() }
    return when (button.act) {
        EventCard.Act.OPEN_EVENT -> if (numbers.size != 3) null else Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, numbers[0]))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, numbers[1]).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, numbers[2])
        EventCard.Act.OPEN_CALENDAR -> numbers.singleOrNull()?.let { Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(it.toString()).build()) }
        EventCard.Act.ANDROID_SETTINGS -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$meru".toUri())
        else -> null
    }
}

/** Places in Meru that the separate app can open. They only show something: turning it on stays a tap in Meru. */
object MeruPlace {
    const val TAB = "open_tab"
    const val ITEM = "open_calendar_item"
    const val CHOOSE = "choose"
}

/** Meru's own launch intent, on the page [button] is about. */
internal fun Intent.placed(button: EventCard.Button): Intent = when (button.act) {
    EventCard.Act.TURN_ON -> putExtra(MeruPlace.TAB, "settings/voice")
    EventCard.Act.CHOOSE_CALENDARS -> putExtra(MeruPlace.TAB, "calendar").putExtra(MeruPlace.ITEM, MeruPlace.CHOOSE)
    else -> this
}
