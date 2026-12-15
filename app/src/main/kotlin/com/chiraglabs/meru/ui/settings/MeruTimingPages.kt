package com.chiraglabs.meru.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.chiraglabs.meru.meru.Meru
import com.chiraglabs.meru.meru.MeruPauses
import com.chiraglabs.meru.meru.MeruPrefs
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.meru.MeruCap
import com.chiraglabs.meru.ui.meru.MeruKicker
import com.chiraglabs.meru.ui.meru.MeruPanel
import com.chiraglabs.meru.ui.meru.MeruPrimary
import com.chiraglabs.meru.ui.meru.MeruQuiet
import com.chiraglabs.meru.ui.meru.MeruRow
import com.chiraglabs.meru.ui.meru.hairlineColor
import com.chiraglabs.meru.ui.meru.strokeIcon
import com.chiraglabs.meru.ui.meru.text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Meru 0.4 (plan canvas, Screens04 board 2 and 3): the explanation before
 * Android's Usage access page, and Tuck in these apps.
 */

private val PhoneIcon: ImageVector by lazy { strokeIcon("UaPhone", "M7 3h10a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM9 7h6") }
private val ClockIcon: ImageVector by lazy { strokeIcon("UaClock", "M12 4a8 8 0 1 0 0 16 8 8 0 0 0 0-16zM12 8v4l3 2") }
private val HiddenIcon: ImageVector by lazy {
    strokeIcon("UaHidden", "M3 3l18 18M10.6 10.6a2 2 0 0 0 2.8 2.8M9.9 5.1A9.8 9.8 0 0 1 12 5c5 0 9 5 9 7a10 10 0 0 1-2.1 3M6.6 6.6C4.3 8 3 10.4 3 12c0 2 4 7 9 7a9.6 9.6 0 0 0 5.4-1.6")
}

/**
 * Screens04 board 2: what Usage access lets Meru see, then Android's page. Back
 * with access on, it closes by itself ([onAllowed]).
 */
@Composable
fun UsageAccessPage(onBack: () -> Unit, onAllowed: () -> Unit) {
    val context = LocalContext.current
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    var asked by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val prefs = remember { MeruPrefs(context) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (asked && MeruPauses.granted(context)) {
            asked = false
            scope.launch {
                prefs.setUsageAskDone()
                MeruPauses.note(context, "usage access allowed")
                Meru.update(context)
                onAllowed()
            }
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = ink) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MeruKicker("USAGE ACCESS · OPTIONAL")
                Text("Let Meru see when you switch apps?", style = text(28f, 34f, FontWeight.ExtraBold, -0.5f), color = ink, modifier = Modifier.semantics { heading() })
                Text(
                    "Meru waits for a pause before it blooms. With this, leaving an app or going home counts as one, so a bloom comes then, not up to 10 minutes later.",
                    style = text(14f, 21f),
                    color = ink2,
                )
            }
            MeruCap("MERU SEES", Modifier.padding(top = 8.dp))
            MeruPanel {
                SeeRow(PhoneIcon, "Which app is in front", "And when that changes. Nothing inside it.", divider = false)
                SeeRow(ClockIcon, "Only while a bloom waits", "Every few seconds, for 10 minutes at most.", divider = true)
            }
            MeruCap("NEVER SEES")
            MeruPanel {
                SeeRow(HiddenIcon, "Your screen, typing, messages", "Or notifications. Nothing leaves your phone.", divider = false)
            }
            Text(
                "On the next page, find Meru and turn on Permit usage access, then come back.",
                style = text(12f, 17f),
                color = ink2,
                modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 12.dp),
            )
        }
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MeruPrimary("Open Usage access", Modifier.fillMaxWidth()) {
                if (MeruPauses.granted(context)) {
                    scope.launch { prefs.setUsageAskDone(); Meru.update(context); onAllowed() }
                } else {
                    asked = true
                    runCatching { context.startActivity(MeruPauses.settingsIntent(context)) }
                }
            }
            MeruQuiet("Not now", Modifier.fillMaxWidth()) {
                scope.launch { prefs.setUsageAskDone() }
                onBack()
            }
        }
    }
}

@Composable
private fun SeeRow(icon: ImageVector, title: String, line: String, divider: Boolean) {
    val ink = MaterialTheme.colorScheme.onSurface
    Column {
        if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(hairlineColor()))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = text(15f, 20f, FontWeight.ExtraBold), color = ink)
                Text(line, style = text(12.5f, 17f), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

/**
 * Screens04 board 3: the phone's apps, video and game apps switched on to start
 * (their Play category). Any change is remembered as the whole list.
 */
@Composable
fun TuckAppsPage(onBack: () -> Unit, onOpenUsage: () -> Unit) {
    val context = LocalContext.current
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val prefs = remember { MeruPrefs(context) }
    val scope = rememberCoroutineScope()
    val stored by prefs.tuckApps.collectAsState(initial = null)
    var apps by remember { mutableStateOf<List<MeruPauses.AppEntry>?>(null) }
    var icons by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    var granted by remember { mutableStateOf(MeruPauses.granted(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = MeruPauses.granted(context) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val list = MeruPauses.launchable(context)
            apps = list
            val pm = context.packageManager
            icons = list.associate { a -> a.pkg to runCatching { pm.getApplicationIcon(a.pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull() }
                .filterValues { it != null }.mapValues { it.value!! }
        }
    }
    val list = apps
    val chosen = stored ?: list?.filter { it.videoOrGame }?.map { it.pkg }?.toSet() ?: emptySet()
    fun toggle(pkg: String, on: Boolean) {
        scope.launch {
            prefs.setTuckApps(if (on) chosen + pkg else chosen - pkg)
            Meru.update(context)
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
        Row(Modifier.padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = ink) }
            Text("Tuck in these apps", style = text(22f, 28f, FontWeight.ExtraBold), color = ink, modifier = Modifier.semantics { heading() })
        }
        Text(
            "While one of these is in front, the bead tucks to a crescent and nothing blooms. When you leave, what came due blooms once.",
            style = text(13.5f, 20f),
            color = ink2,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp),
        )
        if (!granted) {
            MeruPanel(Modifier.padding(top = 14.dp)) {
                MeruRow("Needs Notice app switches", "Meru can’t tell which app is in front without it", divider = false, onClick = onOpenUsage) {
                    FixButton(onClick = onOpenUsage)
                }
            }
        }
        if (list == null) return@Column
        val games = list.filter { it.videoOrGame }
        val others = list.filter { !it.videoOrGame }
        if (games.isNotEmpty()) {
            MeruCap("VIDEO AND GAMES · BY THEIR PLAY CATEGORY")
            MeruPanel { games.forEachIndexed { i, a -> AppRow(a, icons[a.pkg], a.pkg in chosen, i > 0) { on -> toggle(a.pkg, on) } } }
        }
        MeruCap("OTHER APPS")
        MeruPanel { others.forEachIndexed { i, a -> AppRow(a, icons[a.pkg], a.pkg in chosen, i > 0) { on -> toggle(a.pkg, on) } } }
        Text(
            "Apps you open from the home screen, A to Z. Firm items still bloom over any app.",
            style = text(12f, 17f),
            color = ink2,
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 12.dp),
        )
    }
}

@Composable
private fun AppRow(app: MeruPauses.AppEntry, icon: ImageBitmap?, on: Boolean, divider: Boolean, onChange: (Boolean) -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth()) {
        if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(hairlineColor()))
        Row(
            Modifier.fillMaxWidth()
                .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
                .semantics { stateDescription = switchStateWords(on) }
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) Image(icon, null, Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)))
            else Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh))
            Text(app.label, style = text(14.5f, 19f, FontWeight.Bold), color = ink, modifier = Modifier.weight(1f))
            MeruSwitch(checked = on, onCheckedChange = null)
        }
    }
}
