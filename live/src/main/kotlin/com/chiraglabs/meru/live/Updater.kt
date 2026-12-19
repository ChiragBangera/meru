package com.chiraglabs.meru.live

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.util.concurrent.TimeUnit

/** A Meru Live APK published in a GitHub release. */
internal data class Release(val version: String, val url: String, val size: Long, val page: String)

/**
 * Meru Live isn't on Play, so it updates itself from this repository's GitHub releases:
 * check (at most every 12 hours), download (by itself on Wi-Fi), check the file, install.
 *
 * The file is only installed if it is Meru Live, a newer version, and signed with the same
 * key as the app already installed; Android refuses a different signer too. Android asks the
 * user to approve the first update; after that it may let Meru Live update itself silently.
 * Release builds only: dev builds are a different app.
 */
internal object Updater {
    private const val REPO = "ChiragBangera/meru"
    private const val EVERY_MS = 12 * 60 * 60 * 1000L
    private val APK = Regex("""^MeruLive-(\d+(?:\.\d+)*)\.apk$""")

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: Release) : State
        data class Downloading(val release: Release, val percent: Int) : State
        data class Ready(val release: Release, val file: File) : State
        data object Installing : State
        data class Failed(val why: String) : State
    }

    var state by mutableStateOf<State>(State.Idle)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build() }
    private var job: Job? = null
    /** The checked file, kept so an interrupted install can be tapped again. */
    private var ready: State.Ready? = null

    val enabled get() = LiveHost.selfUpdate && BuildConfig.BUILD_TYPE == "release"

    /** On opening the app: check if it's been a while, and fetch on Wi-Fi. */
    fun maybeCheck(context: Context) {
        if (!enabled) return
        val prefs = context.getSharedPreferences("meru_live", 0)
        if (!dueForCheck(prefs.getLong("update_checked", 0), System.currentTimeMillis())) return
        check(context, manual = false)
    }

    /** At most one automatic check every 12 hours, including across fresh app processes. */
    internal fun dueForCheck(lastChecked: Long, now: Long) = now - lastChecked >= EVERY_MS

    /** "Check for updates": now, and download even on mobile data. */
    // ACCESS_NETWORK_STATE is checked before isActiveNetworkMetered is read (see canSee below).
    @android.annotation.SuppressLint("MissingPermission")
    fun check(context: Context, manual: Boolean = true) {
        if (!enabled || job?.isActive == true || state is State.Installing) return
        val app = context.applicationContext
        job = scope.launch {
            state = State.Checking
            val found = runCatching { latest() }.getOrElse { state = State.Failed("Couldn't reach GitHub."); return@launch }
            app.getSharedPreferences("meru_live", 0).edit().putLong("update_checked", System.currentTimeMillis()).apply()
            if (found == null || !newer(found.version, LiveHost.version(app))) { state = State.UpToDate; return@launch }
            // The separate app declares ACCESS_NETWORK_STATE; without it, assume mobile data and ask first.
            val canSee = app.checkSelfPermission(android.Manifest.permission.ACCESS_NETWORK_STATE) == PackageManager.PERMISSION_GRANTED
            val metered = if (!canSee) true else app.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
            if (manual || !metered) download(app, found) else state = State.Available(found)
        }
    }

    fun download(context: Context, release: Release) {
        val app = context.applicationContext
        if (job?.isActive == true && state !is State.Checking) return
        job = scope.launch {
            val dir = File(app.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
            val file = File(dir, "MeruLive-${release.version}.apk")
            state = State.Downloading(release, 0)
            val ok = runCatching {
                http.newCall(Request.Builder().url(release.url).build()).execute().use { r ->
                    if (!r.isSuccessful) error("HTTP ${r.code}")
                    val body = r.body ?: error("empty")
                    val total = body.contentLength().takeIf { it > 0 } ?: release.size
                    body.byteStream().use { input ->
                        file.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var read = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                read += n
                                if (total > 0) state = State.Downloading(release, (read * 100 / total).toInt())
                            }
                        }
                    }
                }
            }.isSuccess
            state = when {
                !ok -> State.Failed("The download didn't finish.")
                !genuine(app, file) -> { file.delete(); State.Failed("The downloaded file isn't a genuine Meru Live update, so it was deleted.") }
                else -> State.Ready(release, file).also { ready = it }
            }
        }
    }

    /** Meru Live, newer than this one, and signed with exactly the key this one is signed with. */
    private fun genuine(context: Context, file: File): Boolean = runCatching {
        val pm = context.packageManager
        val apk = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES) ?: return false
        val mine = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        fun signers(i: android.content.pm.PackageInfo) = i.signingInfo?.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()
        apk.packageName == context.packageName && apk.longVersionCode > mine.longVersionCode &&
            signers(apk).isNotEmpty() && signers(apk) == signers(mine)
    }.getOrDefault(false)

    /** Hands the checked file to Android's installer. Android asks the user the first time. */
    fun install(context: Context) {
        val ready = state as? State.Ready ?: return
        if (!ready.file.exists()) { state = State.Failed("The update file is gone. Check again."); return }
        state = State.Installing
        runCatching {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                if (Build.VERSION.SDK_INT >= 34) setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
            }
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, ready.file.length()).use { out ->
                    ready.file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val result = PendingIntent.getBroadcast(context, id, Intent(context, UpdateReceiver::class.java),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                session.commit(result.intentSender)
            }
        }.onFailure { state = State.Failed("Android couldn't start the install.") }
    }

    /**
     * The first time, Android sends the user to Settings to allow installs, and that cancels
     * the install: the update stays ready, so one more tap finishes it.
     */
    internal fun finished(ok: Boolean, message: String?) {
        val again = ready?.takeIf { !ok && it.file.exists() }
        state = when {
            ok -> State.Idle
            again != null -> again
            else -> State.Failed(message?.let { "Not installed: $it" } ?: "Not installed.")
        }
    }

    /** The newest MeruLive-x.y.z.apk across recent releases (a release may be for Meru only). */
    private fun latest(): Release? {
        val req = Request.Builder().url("https://api.github.com/repos/$REPO/releases?per_page=20")
            .header("Accept", "application/vnd.github+json").build()
        val text = http.newCall(req).execute().use { r -> if (!r.isSuccessful) error("HTTP ${r.code}"); r.body?.string().orEmpty() }
        return pick(JSONArray(text))
    }

    /** Pure, for tests. Skips drafts and pre-releases. */
    internal fun pick(releases: JSONArray): Release? {
        var best: Release? = null
        for (i in 0 until releases.length()) {
            val r = releases.optJSONObject(i) ?: continue
            if (r.optBoolean("draft") || r.optBoolean("prerelease")) continue
            val assets = r.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val a = assets.optJSONObject(j) ?: continue
                val v = APK.matchEntire(a.optString("name"))?.groupValues?.get(1) ?: continue
                val url = a.optString("browser_download_url")
                if (!url.startsWith("https://github.com/$REPO/releases/download/")) continue
                if (best == null || newer(v, best.version)) best = Release(v, url, a.optLong("size"), r.optString("html_url"))
            }
        }
        return best
    }

    /** "0.1.10" is newer than "0.1.9". */
    internal fun newer(a: String, b: String): Boolean {
        val x = a.split('.', '-').mapNotNull { it.toIntOrNull() }
        val y = b.split('.', '-').mapNotNull { it.toIntOrNull() }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }
}

/** Android's answer to an install: ask the user (first time), or done. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { Updater.finished(false, "open Meru Live and tap Update again") }
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.finished(true, null)
            else -> Updater.finished(false, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        }
    }
}
