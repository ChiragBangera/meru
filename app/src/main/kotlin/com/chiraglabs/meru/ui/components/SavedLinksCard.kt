package com.chiraglabs.meru.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.SavedLinkEntity
import com.chiraglabs.meru.data.siteOf
import com.chiraglabs.meru.ui.tasks.TaskIcons
import com.chiraglabs.meru.ui.theme.MeruMono
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Colours for the card: the dark focus screen, or the paper habit page. */
data class SavedCardColors(
    val surface: Color,
    val ink: Color,
    val ink2: Color,
    val accent: Color,
    val well: Color,
    val pill: Color,
)

/**
 * SAVED FOR <PRACTICE> (board Saved): links shared into the app for this
 * practice, oldest first, up to three. Open goes to the page (a running timer
 * keeps going); "Done with it" clears one, with Undo for 5 s. Nothing shows
 * when nothing is saved.
 */
@Composable
fun SavedLinksCard(habitId: Long, habitTitle: String, colors: SavedCardColors, modifier: Modifier = Modifier, corner: androidx.compose.ui.unit.Dp = 20.dp) {
    val ctx = LocalContext.current
    val repo = (ctx.applicationContext as MeruApp).repository
    val links by remember(habitId) { repo.savedLinks(habitId) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val cleared = remember(habitId) { mutableStateMapOf<Long, SavedLinkEntity>() }
    val scope = rememberCoroutineScope()
    if (links.isEmpty() && cleared.isEmpty()) return

    val shown = links.take(MAX_SHOWN)
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(corner))
            .background(colors.surface)
            .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 6.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "SAVED FOR ${habitTitle.uppercase(Locale.getDefault())}",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
                color = colors.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val n = links.size
            if (n > 0) Text(if (n == 1) "1 link" else "$n links", style = MeruMono.kicker.copy(fontSize = 11.sp), color = colors.ink2)
        }
        shown.forEach { link ->
            LinkRow(link, colors, onOpen = {
                if (link.url.isNotBlank()) {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }, onDone = {
                cleared[link.id] = link
                scope.launch { repo.setSavedLinkDone(link.id, System.currentTimeMillis()) }
            })
        }
        cleared.values.sortedBy { it.savedAt }.forEach { link ->
            LaunchedEffect(link.id) {
                delay(UNDO_MILLIS)
                cleared.remove(link.id)
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(top = 4.dp, end = 2.dp).semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Cleared “${link.title.take(28)}”",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = colors.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).background(colors.pill)
                        .clickable(role = Role.Button) {
                            cleared.remove(link.id)
                            scope.launch { repo.setSavedLinkDone(link.id, null) }
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("Undo", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold), color = colors.ink) }
            }
        }
    }
}

@Composable
private fun LinkRow(link: SavedLinkEntity, colors: SavedCardColors, onOpen: () -> Unit, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .then(if (link.url.isNotBlank()) Modifier.clickable(role = Role.Button, onClickLabel = "Open") { onOpen() } else Modifier),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(colors.well), contentAlignment = Alignment.Center) {
                Icon(TaskIcons.Link, contentDescription = null, tint = colors.accent, modifier = Modifier.size(16.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    link.title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val site = if (link.url.isBlank()) "" else siteOf(link.url) + " · "
                Text(
                    site + "saved " + savedWhen(link.savedAt),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = colors.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onDone).padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) { Text("Done with it", style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold), color = colors.ink2) }
    }
}

/** "today", "Tue", "Oct 12". */
private fun savedWhen(at: Long): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    return when {
        day == today -> "today"
        day.isAfter(today.minusDays(7)) -> DateTimeFormatter.ofPattern("EEE", Locale.getDefault()).format(day)
        else -> DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()).format(day)
    }
}

private const val MAX_SHOWN = 3
private const val UNDO_MILLIS = 5_000L
