package com.chiraglabs.meru.live

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The encryption key never leaves Android Keystore. Migrate each test build key in one edit. */
internal object LiveKeys {
    private const val alias = "meru.live.keys.v1"

    @Synchronized
    private fun secret(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply { init(spec) }.generateKey()
    }

    private fun SharedPreferences.Editor.seal(name: String, value: String) {
        remove(name)
        if (value.isBlank()) {
            remove("sealed.$name")
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret())
        cipher.updateAAD(name.toByteArray())
        putString("sealed.$name", Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP))
    }

    fun save(prefs: SharedPreferences, gemini: String, tavily: String) {
        prefs.edit().apply {
            seal("key", gemini)
            seal("tavily", tavily)
        }.apply()
    }

    /** One key, leaving the other as it is. */
    fun saveOne(prefs: SharedPreferences, name: String, value: String) = prefs.edit().apply { seal(name, value) }.apply()

    fun read(prefs: SharedPreferences, name: String): String {
        val legacy = prefs.getString(name, null)
        if (legacy != null) {
            prefs.edit().apply { seal(name, legacy) }.apply()
            return legacy
        }
        val data = Base64.decode(prefs.getString("sealed.$name", null) ?: return "", Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, data, 0, 12))
        cipher.updateAAD(name.toByteArray())
        return cipher.doFinal(data, 12, data.size - 12).decodeToString()
    }
}

internal data class LiveSettings(
    val model: String = "gemini-4-live",
    val voice: String = "Kore",
    val language: String = "English",
    /** How long you can stop mid-sentence before Meru takes its turn. Most people pause to think. */
    val waitMs: Int = PAUSE,
    val boost: Boolean = false,
    val pretend: Boolean = false,
    val accepted: Boolean = false,
    val route: String = "auto",
    val captions: Boolean = true,
    /**
     * Talk back. Off (default): Meru speaks only to answer a question, ask for clarification or
     * report an error; a saved change stays silent and shows Done on the widget. On: Meru also
     * says each saved change aloud.
     */
    val talkBack: Boolean = false,
) {
    fun save(p: SharedPreferences) {
        p.edit().putString("model", model).putString("voice", voice).putString("language", language)
            .putInt("pause", waitMs).putBoolean("boost", boost).putBoolean("pretend", pretend)
            .putBoolean("accepted", accepted).putString("route", route).putBoolean("captions", captions)
            // A new key on purpose: 0.8.3 shipped "talkback" with the opposite meaning (ON meant
            // silent saves). Ignoring it keeps a stored value from turning talk back on by surprise.
            .putBoolean("talkback_speak", talkBack).apply()
    }

    companion object {
        const val PAUSE = 2500
        /** The default up to 0.9.0. Saving a key stored it with everything else, so it isn't a choice. */
        private const val OLD_PAUSE = 800

        /** "wait" is the old name. Under the new one, 0.8 s is there only because someone picked it. */
        private fun pause(p: SharedPreferences): Int =
            if (p.contains("pause")) p.getInt("pause", PAUSE)
            else p.getInt("wait", PAUSE).let { if (it == OLD_PAUSE) PAUSE else it }

        fun load(p: SharedPreferences) = LiveSettings(
            model = p.getString("model", null).orEmpty().ifBlank { "gemini-4-live" },
            voice = p.getString("voice", "Kore").orEmpty(),
            // English only (16 Dec 2026): other languages broke the app's own checks, which read
            // the user's words in English. A language saved by 0.1.0–0.1.2 is ignored.
            language = "English",
            waitMs = pause(p), boost = p.getBoolean("boost", false),
            pretend = BuildConfig.BUILD_TYPE != "release" && p.getBoolean("pretend", false),
            accepted = p.getBoolean("accepted", false), route = p.getString("route", "auto").orEmpty(),
            captions = p.getBoolean("captions", true),
            talkBack = p.getBoolean("talkback_speak", false),
        )
    }
}
