package com.chiraglabs.meru.live

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import org.json.JSONObject

/**
 * Where Meru Live's habit and task actions go: the real Meru on this phone ([RealMeru]), or
 * the pretend one the evals and laptop tests use ([FakeMeru]). The assistant can't tell them
 * apart, so an eval that passes on the pretend Meru means the same rules on the real one.
 */
interface MeruPort {
    /** One action; [heard] = what the user actually said lately, newest last. */
    fun call(name: String, args: JSONObject, heard: List<String> = emptyList()): JSONObject
    /** The short start-of-session picture of the day, with ids. */
    fun brief(): String
    /** What it suggested and is still waiting to hear about, for a conversation that starts anew. Blank: nothing. */
    fun open(): String = ""
    /** What the habit or task with this id is called. Null: there is none, or this Meru doesn't say. */
    fun title(id: String): String? = null
    /** For the screen: which Meru this is. */
    val label: String
    /** The actions this Meru answers (an older Meru has no report): Meru Live only offers what's here. */
    val actions: Set<String> get() = emptySet()
}

/**
 * The real Meru, through its voice door (Meru's VoiceProvider): `ContentResolver.call`, JSON in
 * and out. The door only opens to an app signed with Meru's key, so a debug Meru Live pairs with
 * Meru's dev app and a release one with the Play app. Keep the names below in step with Meru's
 * VoiceContract.
 */
class RealMeru private constructor(private val context: Context, private val authority: String) : MeruPort {
    override var actions: Set<String> = emptySet()
        private set

    override val label: String = if (authority.contains(".dev.")) "Meru (dev app)" else "Meru"

    override fun call(name: String, args: JSONObject, heard: List<String>): JSONObject = runCatching {
        val extras = Bundle().apply { putStringArrayList(HEARD, ArrayList(heard)) }
        val out = context.contentResolver.call(Uri.parse("content://$authority"), name, args.toString(), extras)
        JSONObject(out?.getString(RESULT) ?: "{\"error\":\"Meru didn't answer\"}")
    }.getOrElse { e ->
        JSONObject().put("error", if (e is SecurityException) "Meru won't let this app in (it's signed with a different key)" else "Meru couldn't be reached: ${e.message}")
    }

    override fun brief(): String = call("brief", JSONObject()).optString("brief").ifBlank { "Meru's day couldn't be read." }

    companion object {
        const val PERMISSION = "com.chiraglabs.meru.permission.VOICE"
        private const val RESULT = "json"
        private const val HEARD = "heard"
        const val CONTRACT_VERSION = 2

        /** Meru's Play app, then its dev app. Meru's Play ID is from before it was called Meru. */
        private val AUTHORITIES = listOf("com.chiraglabs.sadhana.voice", "com.chiraglabs.sadhana.dev.voice")

        /** Meru's package names: on Play (its id from before it was called Meru), and its dev app. */
        private val PACKAGES = setOf("com.chiraglabs.sadhana", "com.chiraglabs.sadhana.dev")

        /**
         * Google's original Play signing key for Meru (SHA-256 of its certificate). Google has
         * since rotated it (362c… → 1b11… → f633…), and on Android 13+ Meru is signed with the
         * newest key, so the check looks for this one anywhere in Meru's key history. Android
         * only accepts a history where each key signed off on the next, so no other app can
         * carry it.
         */
        private val PLAY_MERU = setOf("362cdbe1c36fa48755141976789ca0fcd3e451c640fc2604818b61c20b19e706")

        /**
         * Is this the real Meru? Its package name, and either Google's Play key for Meru in its
         * key history ([certs]) or the same key as this build (a dev pair). Checked before
         * anything is sent, so an app posing as Meru (say, with Meru not installed) never hears
         * what the user says.
         */
        internal fun isMeru(pkg: String, certs: List<String>, sameKeyAsUs: Boolean) =
            pkg in PACKAGES && (sameKeyAsUs || certs.any { it.lowercase() in PLAY_MERU })

        private fun trusted(context: Context, pkg: String): Boolean = runCatching {
            val pm = context.packageManager
            val same = pm.checkSignatures(context.packageName, pkg) == PackageManager.SIGNATURE_MATCH
            // One signer: its whole rotation history. Several (rare): the current ones only.
            val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            val signers = if (info?.hasMultipleSigners() == true) info.apkContentsSigners.orEmpty() else info?.signingCertificateHistory.orEmpty()
            val certs = signers.map { s -> java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }
            isMeru(pkg, certs, same)
        }.getOrDefault(false)

        /** The Meru on this phone, to open it. Asks it nothing. */
        internal fun installed(context: Context): String? = AUTHORITIES.firstNotNullOfOrNull { auth ->
            context.packageManager.resolveContentProvider(auth, 0)?.packageName?.takeIf { trusted(context, it) }
        }

        /** The Meru that answers this app, or why none does. */
        fun find(context: Context): Pair<RealMeru?, String> {
            var why = "Meru isn't installed on this phone."
            for (auth in AUTHORITIES) {
                val provider = context.packageManager.resolveContentProvider(auth, 0) ?: continue
                if (!trusted(context, provider.packageName)) {
                    why = "An app that isn't Meru answers as Meru, so Meru Live won't talk to it."
                    continue
                }
                val m = RealMeru(context.applicationContext, auth)
                val v = m.call("version", JSONObject().put("version", CONTRACT_VERSION))
                when {
                    v.has("version") && v.optInt("version") == CONTRACT_VERSION -> {
                        m.actions = v.optJSONArray("actions")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }.orEmpty()
                        return m to "Connected to ${m.label}."
                    }
                    v.has("version") -> why = "${m.label} speaks voice version ${v.optInt("version")}; this app needs $CONTRACT_VERSION. Update both."
                    else -> why = v.optString("error", why)
                }
            }
            return null to why
        }
    }
}
