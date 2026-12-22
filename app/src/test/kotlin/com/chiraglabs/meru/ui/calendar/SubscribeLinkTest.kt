package com.chiraglabs.meru.ui.calendar

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.chiraglabs.meru.MainActivity
import com.chiraglabs.meru.feedLinkOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A “subscribe” link on any site can open Meru. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SubscribeLinkTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private fun view(link: String) = Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE)
    private fun opensMeru(link: String) = context.packageManager.queryIntentActivities(view(link).setPackage(context.packageName), 0).any { it.activityInfo.name == MainActivity::class.java.name }

    @Test fun aSubscribeLinkOpensMeru() {
        assertTrue(opensMeru("webcal://riverside.example/season.ics"))
        assertTrue(opensMeru("webcals://riverside.example/season.ics"))
        assertEquals("webcal://riverside.example/season.ics", feedLinkOf(view("webcal://riverside.example/season.ics")))
    }

    @Test fun nothingElseDoes() {
        assertTrue(!opensMeru("https://riverside.example/season.ics"))
        assertNull(feedLinkOf(view("https://riverside.example/season.ics")))
        assertNull(feedLinkOf(Intent(Intent.ACTION_MAIN)))
        assertNull(feedLinkOf(null))
    }

    @Test fun comingBackFromRecentsDoesNotAskAgain() =
        assertNull(feedLinkOf(view("webcal://riverside.example/season.ics").addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
}
