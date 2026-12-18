package com.chiraglabs.meru.ui.settings

import com.chiraglabs.meru.ui.components.LiveButton
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.backup.AutoBackup
import com.chiraglabs.meru.backup.BackupPrefs
import com.chiraglabs.meru.backup.BackupResult
import com.chiraglabs.meru.backup.BackupState
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.components.MeruConfirmDialog
import com.chiraglabs.meru.ui.components.AppPanel
import com.chiraglabs.meru.ui.components.AppRow
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import kotlinx.coroutines.launch

/**
 * Settings › Backup (board Backup): nightly copies into a folder you pick,
 * Back up now, Restore, spreadsheets, and the Android device backup switch.
 */
@Composable
fun BackupPage(vm: SettingsViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { BackupPrefs(context) }
    val b by prefs.state.collectAsStateWithLifecycle(initialValue = BackupState())
    var device by remember { mutableStateOf(prefs.deviceBackup()) }
    var working by remember { mutableStateOf(false) }
    var lastError by remember { mutableStateOf<String?>(null) }
    var pickEvery by remember { mutableStateOf(false) }
    var pickKeep by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(false) }
    var pendingRestoreJson by remember { mutableStateOf<String?>(null) }
    var pendingRestoreSummary by remember { mutableStateOf<BackupSummary?>(null) }
    var backUpAfterPick by remember { mutableStateOf(false) }
    val is24 = com.chiraglabs.meru.ui.components.rememberIs24Hour()

    fun backUpNow() {
        if (working) return
        working = true
        scope.launch {
            val r = AutoBackup.runNow(context)
            working = false
            lastError = (r as? BackupResult.Failed)?.why
            if (r is BackupResult.Saved) Toast.makeText(context, "Saved ${r.name}", Toast.LENGTH_SHORT).show()
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            scope.launch {
                prefs.setFolder(uri.toString())
                if (!b.auto) prefs.setAuto(true)
                AutoBackup.schedule(context)
                lastError = null
                if (backUpAfterPick) {
                    backUpAfterPick = false
                    backUpNow()
                }
            }
        } else {
            backUpAfterPick = false
        }
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
                }
                val summary = json?.let { vm.validateBackup(it) }
                if (json.isNullOrBlank()) {
                    Toast.makeText(context, "Couldn’t read that file", Toast.LENGTH_SHORT).show()
                } else if (summary == null) {
                    Toast.makeText(context, "That doesn’t look like a Meru backup", Toast.LENGTH_SHORT).show()
                } else {
                    pendingRestoreJson = json
                    pendingRestoreSummary = summary
                }
            }
        }
    }

    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 32.dp),
    ) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("SETTINGS", style = MeruMono.kicker.copy(fontSize = 12.sp), color = ink2)
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            LiveButton()
        }
        Text(
            "Backup",
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
            color = ink,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp).semantics { heading() },
        )

        StatusCard(b, lastError, is24)

        AppPanel(Modifier.padding(top = 12.dp)) {
            Row(
                Modifier.fillMaxWidth()
                    .toggleable(value = b.auto && b.folder != null, role = Role.Switch) { on ->
                        if (on && b.folder == null) {
                            folderPicker.launch(null)
                        } else {
                            scope.launch { prefs.setAuto(on); AutoBackup.schedule(context) }
                        }
                    }
                    .heightIn(min = 64.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Back up automatically", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold), color = ink)
                    Text(
                        if (b.everyDays == 7) "Once a week while the phone charges" else "Every night while the phone charges",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                        color = ink2,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
                MeruSwitch(checked = b.auto && b.folder != null, onCheckedChange = null)
            }
            com.chiraglabs.meru.ui.components.Hairline()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Outlined.Folder, null, tint = ink2, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f)) {
                    Text("Folder", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold), color = ink)
                    Text(
                        AutoBackup.folderLabel(b.folder) ?: "None yet",
                        style = MeruMono.kicker.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                        color = ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
                Box(
                    Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { folderPicker.launch(null) }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (b.folder == null) "Pick" else "Change", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.secondary)
                }
            }
            AppRow(title = "How often", value = if (b.everyDays == 7) "Weekly" else "Daily", chevron = true, onClick = { pickEvery = true })
            AppRow(title = "Keep", value = "Last ${b.keep} copies", chevron = true, onClick = { pickKeep = true })
        }
        Text(
            "Pick a folder that Drive or Dropbox syncs if you want a copy off this phone. Meru never uploads anything itself.",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
            color = ink2,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 10.dp),
        )

        AppPanel(Modifier.padding(top = 14.dp)) {
            Row(
                Modifier.fillMaxWidth()
                    .toggleable(value = device, role = Role.Switch) { on -> prefs.setDeviceBackup(on); device = on }
                    .heightIn(min = 68.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Include in Android device backup", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold), color = ink)
                    Text("Encrypted by Android. Comes back when you set up a new phone.", style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp), color = ink2, modifier = Modifier.padding(top = 1.dp))
                }
                MeruSwitch(checked = device, onCheckedChange = null)
            }
        }

        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(
                text = if (working) "Backing up…" else "Back up now",
                onClick = {
                    if (b.folder == null) {
                        backUpAfterPick = true
                        folderPicker.launch(null)
                    } else {
                        backUpNow()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            )
            val shape = RoundedCornerShape(16.dp)
            Box(
                Modifier.fillMaxWidth().height(52.dp).elevation(Elevation.E1, shape).clip(shape).background(MaterialTheme.colorScheme.surface)
                    .clickable(role = Role.Button) { restorePicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                contentAlignment = Alignment.Center,
            ) { Text("Restore from a backup…", style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold), color = ink) }
            Box(
                Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) {
                    scope.launch {
                        runCatching {
                            val files = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { com.chiraglabs.meru.data.DataExporter.toCsvFiles(vm.exportData()) }
                            shareExportFiles(context, files, "text/csv")
                        }.onFailure { Toast.makeText(context, "Export failed. Please try again.", Toast.LENGTH_SHORT).show() }
                    }
                },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Export spreadsheets (CSV)",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline),
                    color = ink,
                )
            }
        }
    }

    if (pickEvery) {
        ChoiceDialog("How often", listOf(1 to "Daily", 7 to "Weekly"), b.everyDays, onPick = { d ->
            pickEvery = false
            scope.launch { prefs.setEveryDays(d); AutoBackup.schedule(context) }
        }, onDismiss = { pickEvery = false })
    }
    if (pickKeep) {
        ChoiceDialog("Keep", listOf(7 to "Last 7 copies", 14 to "Last 14 copies", 30 to "Last 30 copies"), b.keep, onPick = { n ->
            pickKeep = false
            scope.launch { prefs.setKeep(n) }
        }, onDismiss = { pickKeep = false })
    }
    pendingRestoreSummary?.let { summary ->
        MeruConfirmDialog(
            title = "Replace everything with this backup?",
            message = "What’s on this phone now is replaced by the backup:\n\n" +
                "${summary.habits} habits · ${summary.completions} habit completions · " +
                "${summary.sessions} effort sessions · ${summary.tasks} tasks · " +
                "${summary.tags} tags · ${summary.taskLogbook} logbook entries",
            confirmLabel = if (restoring) "Restoring…" else "Replace all",
            isDestructive = true,
            icon = Icons.Outlined.Warning,
            onConfirm = {
                if (!restoring) {
                    restoring = true
                    scope.launch {
                        val ok = vm.restoreBackup(pendingRestoreJson.orEmpty())
                        restoring = false
                        pendingRestoreJson = null
                        pendingRestoreSummary = null
                        Toast.makeText(context, if (ok) "Backup restored" else "Restore failed. The file may be damaged.", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onDismiss = {
                if (!restoring) {
                    pendingRestoreJson = null
                    pendingRestoreSummary = null
                }
            },
        )
    }
}

@Composable
private fun StatusCard(b: BackupState, error: String?, is24: Boolean) {
    val shape = RoundedCornerShape(20.dp)
    val failing = error != null || b.failures >= 2
    val ok = !failing && b.lastAt != null
    val dark = isDarkScheme
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 16.dp)
            .fillMaxWidth()
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val (wellBg, wellFg) = when {
            failing -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.error
            ok -> (if (dark) Color(0xFF1E3324) else Color(0xFFE2F4E5)) to (if (dark) InkSaffron.KeptDark else InkSaffron.Kept)
            else -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
        }
        Box(Modifier.size(44.dp).clip(CircleShape).background(wellBg), contentAlignment = Alignment.Center) {
            Icon(if (failing) Icons.Outlined.ErrorOutline else if (ok) Icons.Rounded.Check else Icons.Outlined.Folder, null, tint = wellFg, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            val title = when {
                failing -> "Backup didn’t save"
                ok -> "Backed up " + lastWords(b.lastAt, is24)
                else -> "No copy yet"
            }
            val line = when {
                error != null -> error
                failing -> "The last ${b.failures} tries didn’t save. Pick the folder again to keep nightly copies."
                ok -> "Everything: habits, sessions, tasks and the logbook. Last ${b.keep} copies kept, about ${kb(b.lastBytes)} each."
                b.folder == null -> "Pick a folder and Meru keeps a copy of everything there every night."
                else -> "The first copy saves tonight while the phone charges, or now with Back up now."
            }
            Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurface)
            Text(line, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

private fun kb(bytes: Long): String = if (bytes < 1024 * 1024) "${(bytes + 512) / 1024} KB" else String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0)

/** "today, 3:12 am", "yesterday, 11:02 pm", "Oct 12, 3:12 am". */
private fun lastWords(at: Long, is24: Boolean): String {
    val z = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault())
    val today = java.time.LocalDate.now()
    val day = when (z.toLocalDate()) {
        today -> "today"
        today.minusDays(1) -> "yesterday"
        else -> java.time.format.DateTimeFormatter.ofPattern("MMM d", java.util.Locale.getDefault()).format(z)
    }
    return "$day, " + com.chiraglabs.meru.data.clockWords(z.hour * 60 + z.minute, is24)
}

@Composable
private fun ChoiceDialog(title: String, options: List<Pair<Int, String>>, current: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    com.chiraglabs.meru.ui.components.MeruAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold) },
        text = {
            Column {
                options.forEach { (v, label) ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.RadioButton) { onPick(v) }.padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            Modifier.size(20.dp).clip(CircleShape)
                                .border(if (v == current) 6.dp else 2.dp, if (v == current) MaterialTheme.colorScheme.onSurface else com.chiraglabs.meru.ui.theme.Roles.ink3, CircleShape),
                        )
                        Text(label, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (v == current) FontWeight.Bold else FontWeight.Normal), color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { com.chiraglabs.meru.ui.components.MeruDialogDismissButton(onClick = onDismiss) },
    )
}

