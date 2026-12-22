package com.chiraglabs.meru.ui.calendar

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.calendar.Choice
import com.chiraglabs.meru.calendar.Chosen
import com.chiraglabs.meru.calendar.GoogleCalendar
import com.chiraglabs.meru.live.FeedLink
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.elevation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/**
 * The sheets of following a new calendar (canvas "Meru calendar feeds, phase B"), over whatever page is open:
 * the chooser, a link tapped on a site and a voice card all lead here. [onVoice] starts talking.
 */
@Composable
fun FollowHost(app: MeruApp, is24: Boolean, onVoice: () -> Unit) {
    val follow = app.follow
    val google = app.googleCalendar
    val context = LocalContext.current
    val step by follow.step.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { follow.returned() }
    // The phone gets it by itself while the sheet is open.
    if (step is FollowStep.Waiting) LaunchedEffect(Unit) { google.changes.collect { follow.again() } }
    val startSync = rememberStartSync(app.calendarEditor) { }

    fun hand(inside: FollowStep.Inside) {
        follow.handedOver(inside)
        // No browser on this phone: the way that always works.
        if (!context.openInBrowser(inside.link.google())) follow.computer(inside)
    }
    // Without access Meru can't see the new calendar arrive. A no isn't an answer to the calendar itself.
    var adding by remember { mutableStateOf<FollowStep.Inside?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { adding?.let(::hand); adding = null }
    fun add(inside: FollowStep.Inside) { if (google.allowed()) hand(inside) else { adding = inside; ask.launch(Manifest.permission.READ_CALENDAR) } }
    fun show(source: CalendarSource, choice: Choice) {
        follow.show(source, choice.busyOnly, choice.takesTime)
        if (!source.syncOn) startSync(listOf(source.key))
    }

    val now = step ?: return
    MeruSheet(onDismissRequest = follow::close) {
        key(now::class) {
            when (now) {
                is FollowStep.Link -> LinkSheet(now, follow, onVoice = { follow.close(); onVoice() }, onPage = { link ->
                    // Its own button may add the calendar, so what arrives is waited for too.
                    follow.expect(link.site)
                    if (context.openInBrowser(link.address)) follow.close()
                })
                is FollowStep.Inside -> InsideSheet(now, is24, ::add, follow)
                is FollowStep.Have -> HaveSheet(now, ::add, follow) { show(now.source, Choice(now.source.key, now.source.name, false)) }
                is FollowStep.Waiting -> WaitingSheet(now, follow)
                is FollowStep.Here -> HereSheet(now.source, google, follow) { show(now.source, it) }
                is FollowStep.Which -> WhichSheet(now, follow)
                is FollowStep.Computer -> ComputerSheet(now.link, follow)
            }
        }
    }
}

/** "Show it" on a voice card: a calendar that is on the phone but not in Meru, by its key. */
@Composable
internal fun rememberShowCalendar(app: MeruApp, onShown: () -> Unit): (String) -> Unit {
    val scope = rememberCoroutineScope()
    val startSync = rememberStartSync(app.calendarEditor) { }
    return { key ->
        scope.launch {
            val source = withContext(Dispatchers.IO) { app.googleCalendar.sources().firstOrNull { it.key == key } } ?: return@launch
            app.follow.show(source, busyOnly = false, takesTime = null)
            if (!source.syncOn) startSync(listOf(source.key))
            onShown()
        }
    }
}

/** Calendars that arrived since the person went to add one, while they're waiting for it. */
@Composable
internal fun rememberNews(google: GoogleCalendar, chosen: Chosen): List<CalendarSource> {
    val owner = LocalLifecycleOwner.current
    var news by remember { mutableStateOf(emptyList<CalendarSource>()) }
    LaunchedEffect(chosen.expected, chosen.calendars, owner) {
        if (chosen.expected == null) news = emptyList()
        else owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            google.changes.onStart { emit(Unit) }.collect { news = withContext(Dispatchers.IO) { google.news() } }
        }
    }
    return news
}

/**
 * Opens [url] in the phone's browser on purpose. Google Calendar's app is registered for Google's
 * ready-made link and may do nothing with it, so only an app that opens any page is asked.
 */
internal fun Context.openInBrowser(url: String): Boolean = runCatching {
    startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply {
        selector = Intent(Intent.ACTION_VIEW, Uri.fromParts("https", "", null)).addCategory(Intent.CATEGORY_BROWSABLE)
    })
}.isSuccess

/** What the clipboard holds, read only when Paste is tapped. */
private fun Context.pasted(): String {
    val item = runCatching { getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0) }.getOrNull() ?: return ""
    val text = (item.text ?: item.uri?.toString() ?: "").toString().trim().take(4_000)
    return if (FeedLink.of(text) == null) FeedLink.inText(text)?.address ?: text else text
}

private fun Context.copy(link: FeedLink) {
    val clip = ClipData.newPlainText("Calendar link", link.address)
    // Android 13 shows what was copied: not this.
    if (link.private) clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    runCatching { getSystemService(ClipboardManager::class.java).setPrimaryClip(clip) }
}

private fun Context.send(link: FeedLink) {
    runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(ClipDescription.MIMETYPE_TEXT_PLAIN).putExtra(Intent.EXTRA_TEXT, link.address), null)) }
}

@Composable
private fun Para(text: String) = SheetWords(text, Modifier.padding(start = 2.dp, end = 2.dp, top = 12.dp), size = 12.5f)

@Composable
private fun ColumnScope.LinkSheet(now: FollowStep.Link, follow: Follow, onVoice: () -> Unit, onPage: (FeedLink) -> Unit) {
    val focus = LocalFocusManager.current
    val link = remember(now.text) { FeedLink.of(now.text) }
    fun look() { focus.clearFocus(); follow.look() }
    SheetBody(buttons = {
        when {
            now.trouble == Trouble.WEB_PAGE && link != null -> PrimaryButton("Open the page", { onPage(link) }, icon = Icons.AutoMirrored.Rounded.OpenInNew)
            now.trouble == Trouble.FAILED -> PrimaryButton("Try again", ::look)
            else -> PrimaryButton(if (now.busy) "Opening it…" else "See what’s in it", ::look, enabled = now.text.isNotBlank() && !now.busy && now.trouble == null)
        }
        if (now.text.isBlank()) LineButton("Find one by voice", Icons.Rounded.Mic, onVoice) else QuietButton("Not now", follow::close)
    }) {
        SheetTitle("Follow a calendar", Modifier.padding(top = 14.dp))
        SheetWords("Google keeps it up to date and shows it on all your devices.", Modifier.padding(top = 4.dp))
        LinkField(now.text, link, follow::type, ::look)
        when (now.trouble) {
            Trouble.WEB_PAGE -> Note("That’s a web page, not a calendar", "Look on it for “Sync calendar” or “Add to calendar”.")
            Trouble.FAILED -> Note("Meru couldn’t open this link", "The site may be down, or it may want you to sign in. Google can’t follow a link that needs signing in.")
            Trouble.NOT_A_LINK -> Note("Meru can’t open that", "A calendar link starts with https or webcal, and leads to a site on the internet.")
            null -> when {
                link?.private == true -> Note("This looks like a private link", "Anyone who has it can see that calendar. Meru doesn’t keep it, and voice never gets it.")
                now.tapped -> Para("From the link you just tapped. Meru hasn’t opened it yet.")
                now.text.isBlank() -> Para("No link? Many sites have a “Sync calendar” or “Add to calendar” button. Pick Google Calendar there, and it comes to Meru too.")
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}

/** The link. A private one shows only its site as soon as nobody is typing in it, and the keyboard is asked not to learn it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun LinkField(text: String, link: FeedLink?, onText: (String) -> Unit, onGo: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val shape = RoundedCornerShape(18.dp)
    var typing by remember { mutableStateOf(false) }
    val style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
    Row(
        Modifier.padding(top = 14.dp).fillMaxWidth().elevation(Elevation.E1, shape).clip(shape).background(scheme.surface).heightIn(min = 58.dp).padding(start = 16.dp, end = 7.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f)) {
            if (text.isEmpty()) Text("Its link", style = style.copy(fontWeight = FontWeight.Medium, color = Roles.ink3))
            if (link != null && !typing && link.private) Text(link.shown, style = style) else InterceptPlatformTextInput(interceptor = { request, next ->
                next.startInputMethod(object : PlatformTextInputMethodRequest {
                    override fun createInputConnection(outAttributes: EditorInfo): InputConnection =
                        request.createInputConnection(outAttributes).also { outAttributes.imeOptions = outAttributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING }
                })
            }) {
                BasicTextField(
                    if (typing || link == null) text else link.shown, { onText(it.replace("\n", "").take(4_000)) }, textStyle = style, maxLines = 4, cursorBrush = SolidColor(scheme.onSurface),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { onGo() }),
                    modifier = Modifier.fillMaxWidth().onFocusChanged { typing = it.isFocused }.semantics { contentDescription = "The calendar’s link" },
                )
            }
        }
        if (text.isEmpty()) {
            val button = RoundedCornerShape(14.dp)
            Box(
                Modifier.heightIn(min = 44.dp).clip(button).background(scheme.background).border(1.dp, scheme.outline, button)
                    .clickable(role = Role.Button) { focus.clearFocus(); onText(context.pasted()) }.padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Paste", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)) }
        } else IconButton({ onText("") }, Modifier.size(44.dp)) { Icon(Icons.Rounded.Close, "Clear", Modifier.size(18.dp), tint = scheme.onSurfaceVariant) }
    }
}

@Composable
private fun ColumnScope.InsideSheet(now: FollowStep.Inside, is24: Boolean, onAdd: (FollowStep.Inside) -> Unit, follow: Follow) {
    val over = now.feed?.over == true
    val out = Icons.AutoMirrored.Rounded.OpenInNew
    SheetBody(buttons = {
        if (over) {
            PrimaryButton("Try another link", follow::open)
            LineButton("Add it anyway", out) { onAdd(now) }
        } else {
            PrimaryButton("Add it in Google", { onAdd(now) }, icon = out)
            LineButton("Finish on a computer") { follow.computer(now) }
        }
        QuietButton("Not now", follow::close)
    }) {
        SheetTitle(now.name, Modifier.padding(top = 14.dp))
        SheetWords("From ${now.site}", Modifier.padding(top = 2.dp, bottom = 14.dp))
        Card { insideRows(now.feed, LocalDate.now(), is24, ZoneId.systemDefault()).forEachIndexed { i, r -> Detail(r.label, listOf(r.value to r.sub), first = i == 0) } }
        Para(
            if (over) "This may be an old link. Look on the site for this year’s."
            else "Your browser opens and Google asks if you want to add it. Check that it’s the right account.",
        )
    }
}

@Composable
private fun ColumnScope.HaveSheet(now: FollowStep.Have, onAdd: (FollowStep.Inside) -> Unit, follow: Follow, onShow: () -> Unit) {
    val same = now.inside.feed?.next?.size ?: 0
    SheetBody(buttons = {
        if (now.shown) PrimaryButton("Keep the one I have", follow::close) else PrimaryButton("Show ${now.source.name}", onShow)
        LineButton("Add it anyway", Icons.AutoMirrored.Rounded.OpenInNew) { onAdd(now.inside) }
        if (!now.shown) QuietButton("Not now", follow::close)
    }) {
        SheetTitle("You may already have this", Modifier.padding(top = 14.dp))
        SheetWords(if (same == 1) "The next event in this link is also in:" else "The next $same events in this link are also in:", Modifier.padding(top = 4.dp, bottom = 14.dp))
        Card { PartRow(now.source.name, now.source.account + if (now.shown) " · shown in Meru" else " · not shown in Meru", divider = false, lead = { EventMark(now.source.color, 16.dp) }) }
    }
}

@Composable
private fun ColumnScope.WaitingSheet(now: FollowStep.Waiting, follow: Follow) = SheetBody(buttons = {
    PrimaryButton("Look again", follow::again)
    now.link?.let { link -> LineButton("Finish on a computer") { follow.computer(link) } }
    QuietButton("Close", follow::close)
}) {
    SheetTitle("Not on this phone yet", Modifier.padding(top = 14.dp))
    SheetWords("If you added it, Google can take a while to send it. You can close this. Calendar tells you when it’s here.", Modifier.padding(top = 4.dp, bottom = 14.dp))
    Card {
        if (now.accounts.isEmpty()) PartRow("No Google account on this phone", "Add yours in Android’s settings", divider = false)
        now.accounts.forEachIndexed { i, account -> PartRow(account, "Nothing new", divider = i > 0) }
    }
}

@Composable
private fun ColumnScope.HereSheet(source: CalendarSource, google: GoogleCalendar, follow: Follow, onShow: (Choice) -> Unit) {
    var choice by remember(source.key) { mutableStateOf(Choice(source.key, source.name, false)) }
    SheetBody(buttons = {
        PrimaryButton(if (source.syncOn) "Show it in Meru" else "Show it and turn on sync", { onShow(choice) })
        QuietButton("Not now", follow::notNow)
    }) {
        SheetTitle("${source.name} is here", Modifier.padding(top = 14.dp))
        SheetWords(if (source.syncOn) "It’s new on this phone." else "Its sync is off on this phone, so its events aren’t here yet.", Modifier.padding(top = 4.dp, bottom = 14.dp))
        Card {
            PartRow(source.name, source.account, divider = false, lead = { EventMark(source.color, 16.dp) })
            Spacer(Modifier.height(4.dp))
            SourceChoices(source, choice, google, about = false) { choice = it }
        }
        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun ColumnScope.WhichSheet(now: FollowStep.Which, follow: Follow) {
    var picked by remember(now.sources) { mutableStateOf(now.sources.first()) }
    SheetBody(buttons = {
        PrimaryButton("Next", { follow.pick(picked) })
        QuietButton("Not now", follow::notNow)
    }) {
        SheetTitle("Which one did you add?", Modifier.padding(top = 14.dp))
        SheetWords((if (now.sources.size == 2) "Two" else "${now.sources.size}") + " calendars are new on this phone.", Modifier.padding(top = 4.dp, bottom = 14.dp))
        Card(Modifier.selectableGroup()) {
            now.sources.forEachIndexed { i, s -> RadioRow(s.name, s.account, s.key == picked.key, divider = i > 0, lead = { EventMark(s.color, 16.dp) }) { picked = s } }
        }
        Spacer(Modifier.height(2.dp))
    }
}

/** A step on the left in a circle, what to do, and more about it. */
@Composable
private fun Numbered(words: String, more: String, divider: Boolean, lead: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    if (divider) HorizontalDivider(color = scheme.outlineVariant)
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 14.dp, vertical = 12.dp)) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(scheme.surfaceContainerHighest), contentAlignment = Alignment.Center) { lead() }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(top = 2.dp)) {
            Text(words, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold))
            if (more.isNotEmpty()) Text(more, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ColumnScope.ComputerSheet(link: FeedLink, follow: Follow) {
    val context = LocalContext.current
    SheetBody(buttons = {
        PrimaryButton("Send the link to yourself", { context.send(link) }, icon = CalIcons.Send)
        LineButton("Copy the link", CalIcons.Copy) { context.copy(link) }
        QuietButton("Close", follow::close)
    }) {
        SheetTitle("Finish on a computer", Modifier.padding(top = 14.dp, bottom = 14.dp))
        Card {
            listOf("Open calendar.google.com" to "", "Next to “Other calendars”, choose +" to "Then “From URL”", "Paste the link and choose “Add calendar”" to "").forEachIndexed { i, (what, more) ->
                Numbered(what, more, divider = i > 0) { Text("${i + 1}", style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)) }
            }
        }
        Text(link.shown, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold), modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 12.dp))
    }
}

/** Meru can hide a calendar. Only Google can stop following it, and only on a computer. */
@Composable
internal fun StopFollowingSheet(source: CalendarSource, onHide: () -> Unit, onDismiss: () -> Unit) = MeruSheet(onDismissRequest = onDismiss) {
    SheetBody(buttons = {
        PrimaryButton("Hide it in Meru", onHide)
        QuietButton("Close", onDismiss)
    }) {
        SheetTitle("Stop following ${source.name}?", Modifier.padding(top = 14.dp, bottom = 14.dp))
        Card {
            Numbered("Only in Meru", "Hide it here. Google Calendar keeps it.", divider = false) { EventMark(source.color, 13.dp) }
            Numbered("Everywhere", "On a computer, open Google Calendar’s settings, choose this calendar, then Unsubscribe.", divider = true) {
                Icon(Icons.Rounded.Close, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}
