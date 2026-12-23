package com.chiraglabs.meru.voice

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import com.chiraglabs.meru.MeruApp
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/**
 * Meru's door for Meru Live: `call()` only, no tables. Android doesn't apply a provider's
 * permission to `call()`, so every call checks [VoiceContract.PERMISSION] itself: only an app
 * signed with Meru's key gets through. Calls arrive on a binder thread, never the main one.
 */
class VoiceProvider : ContentProvider() {

    private val made = lazy { voiceActions(context!!.applicationContext as MeruApp) }
    private val actions: VoiceActions by made

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = context ?: return answer(JSONObject().put("error", "Meru isn't ready"))
        if (ctx.checkCallingPermission(VoiceContract.PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("Meru Live only")
        }
        // Only Meru Live gets here, but the door still bounds what it accepts.
        if ((arg?.length ?: 0) > MAX_ARGS) return answer(JSONObject().put("error", "arguments too long"))
        val args = runCatching { JSONObject(arg ?: "{}") }.getOrElse { return answer(JSONObject().put("error", "arguments must be JSON")) }
        if (method == VoiceContract.VERSION_CALL) {
            // Asked once, when a conversation starts.
            if (made.isInitialized()) runBlocking { actions.newConversation() }
            return answer(VoiceContract.versionReply(args))
        }
        val heard = extras?.getStringArrayList(VoiceContract.HEARD).orEmpty().takeLast(10).map { it.take(2_000) }
        return answer(runBlocking { actions.call(method, args, heard) })
    }

    private fun answer(o: JSONObject) = Bundle().apply { putString(VoiceContract.RESULT, o.toString()) }

    private companion object {
        /** A whole event list fits in far less; anything bigger is a mistake or an attack. */
        const val MAX_ARGS = 64_000
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
