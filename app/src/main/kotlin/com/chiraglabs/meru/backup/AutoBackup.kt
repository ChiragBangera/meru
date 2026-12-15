package com.chiraglabs.meru.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.DataExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

// ── Automatic backup (board Backup) ──────────────────────────────────────
// Copies of the full backup file, written into a folder the person picks
// (one Drive or Dropbox syncs, if they want a copy off the phone). The app
// never uploads anything itself. Nightly (or weekly) while the phone charges;
// the oldest copies beyond Keep are removed.

private val Context.backupPrefs by preferencesDataStore(name = "backup_prefs")

data class BackupState(
    val auto: Boolean = false,
    /** A persisted tree Uri from the folder picker; null until chosen. */
    val folder: String? = null,
    /** 1 = daily, 7 = weekly. */
    val everyDays: Int = 1,
    val keep: Int = 14,
    val lastAt: Long? = null,
    val lastBytes: Long = 0L,
    val failures: Int = 0,
)

class BackupPrefs(private val context: Context) {
    private val autoKey = booleanPreferencesKey("auto")
    private val folderKey = stringPreferencesKey("folder")
    private val everyKey = intPreferencesKey("every_days")
    private val keepKey = intPreferencesKey("keep")
    private val lastAtKey = longPreferencesKey("last_at")
    private val lastBytesKey = longPreferencesKey("last_bytes")
    private val failuresKey = intPreferencesKey("failures")
    private val cancelledKey = booleanPreferencesKey("work_cancelled")

    val state: Flow<BackupState> = context.backupPrefs.data.map { p ->
        BackupState(
            auto = p[autoKey] ?: false,
            folder = p[folderKey],
            everyDays = p[everyKey] ?: 1,
            keep = p[keepKey] ?: 14,
            lastAt = p[lastAtKey],
            lastBytes = p[lastBytesKey] ?: 0L,
            failures = p[failuresKey] ?: 0,
        )
    }

    suspend fun setAuto(on: Boolean) = context.backupPrefs.edit { it[autoKey] = on }
    suspend fun setFolder(uri: String) = context.backupPrefs.edit { it[folderKey] = uri; it[failuresKey] = 0 }
    suspend fun setEveryDays(days: Int) = context.backupPrefs.edit { it[everyKey] = days }
    suspend fun setKeep(n: Int) = context.backupPrefs.edit { it[keepKey] = n }

    /** Whether the nightly job is known to be cancelled (so a start with backup off can skip WorkManager). */
    internal suspend fun cancelled(): Boolean = context.backupPrefs.data.first()[cancelledKey] == true
    internal suspend fun setCancelled(on: Boolean) = context.backupPrefs.edit { it[cancelledKey] = on }

    internal suspend fun recordSuccess(at: Long, bytes: Long) = context.backupPrefs.edit {
        it[lastAtKey] = at
        it[lastBytesKey] = bytes
        it[failuresKey] = 0
    }

    /** Returns the failures in a row, this one included. */
    internal suspend fun recordFailure(): Int {
        var n = 0
        context.backupPrefs.edit { n = (it[failuresKey] ?: 0) + 1; it[failuresKey] = n }
        return n
    }

    // Android device backup: read by the backup agent, which can't wait on DataStore.
    fun deviceBackup(): Boolean = context.getSharedPreferences(DEVICE_PREFS, Context.MODE_PRIVATE).getBoolean(DEVICE_KEY, false)

    fun setDeviceBackup(on: Boolean) {
        context.getSharedPreferences(DEVICE_PREFS, Context.MODE_PRIVATE).edit().putBoolean(DEVICE_KEY, on).apply()
        runCatching { android.app.backup.BackupManager(context).dataChanged() }
    }

    companion object {
        internal const val DEVICE_PREFS = "backup_flags"
        internal const val DEVICE_KEY = "device_backup"
    }
}

/** Why a copy didn't save, in words for the Backup page. */
sealed interface BackupResult {
    data class Saved(val name: String, val bytes: Long) : BackupResult
    data object NoFolder : BackupResult
    data class Failed(val why: String) : BackupResult
}

object AutoBackup {
    private const val WORK = "auto_backup"
    const val PREFIX = "meru-backup-"
    /** Copies made before the app was called Meru (their files keep that name). Still counted and tidied with the new ones. */
    private const val OLD_PREFIX = "sadhana-backup-"
    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")

    /** "meru-backup-2026-10-20-0312.json" */
    fun fileName(at: LocalDateTime): String = PREFIX + STAMP.format(at) + ".json"

    private fun stampOf(name: String): String? = when {
        !name.endsWith(".json") -> null
        name.startsWith(PREFIX) -> name.removePrefix(PREFIX)
        name.startsWith(OLD_PREFIX) -> name.removePrefix(OLD_PREFIX)
        else -> null
    }

    /** Which of [names] to remove so only the newest [keep] backups stay, old and new names alike; other files are never touched. */
    fun toPrune(names: List<String>, keep: Int): List<String> =
        names.mapNotNull { n -> stampOf(n)?.let { it to n } }.sortedByDescending { it.first }.drop(keep.coerceAtLeast(1)).map { it.second }

    /** "Documents/Meru backups" from a tree Uri. */
    fun folderLabel(tree: String?): String? {
        tree ?: return null
        val id = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(tree)) }.getOrNull() ?: return null
        val path = id.substringAfter(':', id)
        return if (id.startsWith("primary:")) path.ifEmpty { "Internal storage" } else path.ifEmpty { id }
    }

    /** One copy now: the whole backup file into the folder, then tidy old copies. */
    suspend fun runNow(context: Context): BackupResult = withContext(Dispatchers.IO) {
        val prefs = BackupPrefs(context)
        val state = prefs.state.first()
        val folder = state.folder ?: return@withContext BackupResult.NoFolder
        val result = runCatching {
            val repo = (context.applicationContext as MeruApp).repository
            val json = DataExporter.toJson(repo.exportData())
            val bytes = json.toByteArray(Charsets.UTF_8)
            val cr = context.contentResolver
            val tree = Uri.parse(folder)
            val parentId = DocumentsContract.getTreeDocumentId(tree)
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, parentId)
            val name = fileName(LocalDateTime.now(ZoneId.systemDefault()))
            val doc = DocumentsContract.createDocument(cr, parent, "application/json", name)
                ?: error("The folder wouldn’t take a new file.")
            cr.openOutputStream(doc, "wt")?.use { it.write(bytes) } ?: error("The folder wouldn’t open.")
            prune(context, tree, parentId, state.keep)
            BackupResult.Saved(name, bytes.size.toLong())
        }.getOrElse { e ->
            BackupResult.Failed(
                when (e) {
                    is SecurityException -> "Meru lost access to the folder. Pick it again."
                    is java.io.FileNotFoundException -> "The folder moved or was deleted. Pick it again."
                    else -> e.message ?: "The copy didn’t save."
                },
            )
        }
        when (result) {
            is BackupResult.Saved -> prefs.recordSuccess(System.currentTimeMillis(), result.bytes)
            is BackupResult.Failed -> if (prefs.recordFailure() >= 2) com.chiraglabs.meru.notifications.HabitNotifier.backupFailed(context)
            BackupResult.NoFolder -> Unit
        }
        result
    }

    private fun prune(context: Context, tree: Uri, parentId: String, keep: Int) {
        val cr = context.contentResolver
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val found = mutableMapOf<String, String>()
        cr.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) found[c.getString(1)] = c.getString(0)
        }
        toPrune(found.keys.toList(), keep).forEach { name ->
            runCatching { DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, found.getValue(name))) }
        }
    }

    /** Arms (or cancels) the nightly job to match the settings. */
    suspend fun schedule(context: Context) {
        val prefs = BackupPrefs(context)
        val state = prefs.state.first()
        if (!state.auto || state.folder == null) {
            // Off, and known off: don't start WorkManager just to cancel nothing.
            if (prefs.cancelled()) return
            WorkManager.getInstance(context).cancelUniqueWork(WORK)
            prefs.setCancelled(true)
            return
        }
        prefs.setCancelled(false)
        val wm = WorkManager.getInstance(context)
        val now = LocalDateTime.now()
        val threeAm = now.toLocalDate().plusDays(if (now.hour < 3) 0 else 1).atTime(3, 0)
        val delay = java.time.Duration.between(now, threeAm).toMinutes()
        val request = PeriodicWorkRequestBuilder<BackupWorker>(state.everyDays.toLong(), TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiresCharging(true).build())
            .setInitialDelay(delay, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}

class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        AutoBackup.runNow(applicationContext)
        return Result.success()
    }
}
