package com.chiraglabs.meru.live

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ProviderInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.net.Uri
import android.os.Bundle
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

/** Exercise the standalone client's actual discovery, version exchange and transcript bundle.
 * The provider here has no reference to Room or an installed application. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HostContractTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val calls = mutableListOf<String>()
    private val authority = "com.chiraglabs.sadhana.dev.voice"
    private var received = emptyList<String>()

    @Suppress("DEPRECATION")
    private fun install(version: Int, sameSigner: Boolean = true) {
        val app = "com.chiraglabs.sadhana.dev"
        val pm = shadowOf(context.packageManager)
        fun installPackage(pkg: String, signer: String, endpoint: Boolean) {
            val certs = arrayOf(Signature(signer.toByteArray()))
            pm.installPackage(PackageInfo().apply {
                packageName = pkg
                applicationInfo = ApplicationInfo().apply { packageName = pkg }
                signatures = certs
                signingInfo = SigningInfo().apply { shadowOf(this).setSignatures(certs) }
                if (endpoint) providers = arrayOf(ProviderInfo().apply {
                    packageName = pkg
                    name = "FixtureDoor"
                    authority = this@HostContractTest.authority
                    exported = true
                    enabled = true
                })
            })
        }
        installPackage(context.packageName, "host", false)
        installPackage(app, if (sameSigner) "host" else "other", true)
        ShadowContentResolver.registerProviderInternal(authority, object : ContentProvider() {
            override fun onCreate() = true
            override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
                calls += method
                received = extras?.getStringArrayList("heard").orEmpty()
                val result = if (method == "version") {
                    assertEquals(RealMeru.CONTRACT_VERSION, JSONObject(requireNotNull(arg)).getInt("version"))
                    JSONObject().put("version", version).put("actions", JSONArray().put("log_day"))
                } else JSONObject().put("ok", true)
                return Bundle().apply { putString("json", result.toString()) }
            }
            override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?) = null
            override fun insert(u: Uri, v: ContentValues?) = null
            override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
            override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
            override fun getType(u: Uri) = null
        })
    }

    @Test fun matchingHostCarriesLastBlankAsWellAsPreviousWords() {
        install(RealMeru.CONTRACT_VERSION)
        val (client, reason) = RealMeru.find(context)
        assertNotNull(reason, client)
        val real = requireNotNull(client)
        assertEquals(setOf("log_day"), real.actions)
        val words = listOf("Lunch", "")
        assertTrue(real.call("log_day", JSONObject(), words).getBoolean("ok"))
        assertEquals(words, received)
        assertEquals(listOf("version", "log_day"), calls)
    }

    @Test fun mismatchExchangesOnlyTheVersion() {
        install(RealMeru.CONTRACT_VERSION + 1)
        val (client, reason) = RealMeru.find(context)
        assertNull(client)
        assertTrue(reason, reason.contains("Update both"))
        assertEquals(listOf("version"), calls)
    }

    @Test fun untrustedAndAbsentHostsReceiveNothing() {
        assertNull(RealMeru.find(context).first)
        install(RealMeru.CONTRACT_VERSION, sameSigner = false)
        val (client, reason) = RealMeru.find(context)
        assertNull(client)
        assertTrue(reason, reason.contains("won't talk"))
        assertTrue(calls.isEmpty())
    }

    @Test fun cleanEndAndRecoverableFailuresAreDistinct() {
        assertNull(whyEnded("Closed (1000)"))
        assertTrue(whyEnded("API key not valid").orEmpty().contains("Settings"))
        assertTrue(whyEnded("quota").orEmpty().contains("limit"))
        assertTrue(whyEnded("model").orEmpty().contains("model"))
        assertTrue(whyEnded("disconnected").orEmpty().contains("network"))
    }
}
