package com.chiraglabs.meru.live

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioRecord
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** A whole call on the laptop: the widget's service, a microphone that counts, and a local stand-in for Gemini. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveCallTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val gemini = FakeGemini()
    private val frames = AtomicInteger()
    /** The keys aren't read before this opens, so Gemini isn't connected before it either. */
    private val keys = CountDownLatch(1)
    /** Writing in Meru waits for this. */
    private val write = CountDownLatch(1)
    private val begun = CountDownLatch(1)
    private val written = mutableListOf<String>()
    private lateinit var call: LiveCall
    private lateinit var service: ServiceController<LiveService>
    private val before = LiveHost.findMeru

    @Before fun setUp() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ShadowAudioRecord.setSourceProvider { _ -> object : ShadowAudioRecord.AudioRecordSource {
            override fun readInByteArray(data: ByteArray, offset: Int, size: Int, blocking: Boolean): Int {
                Thread.sleep(10)
                val n = frames.incrementAndGet()
                data.fill(0, offset, offset + size)
                // Every piece carries its own number.
                data[offset] = n.toByte(); data[offset + 1] = 0
                return size
            }
        } }
        val prefs = context.getSharedPreferences("meru_live", 0)
        prefs.edit().putString("sealed.key", "x").commit()
        LiveSettings.load(prefs).copy(accepted = true, pretend = false).save(prefs)
        val fake = FakeMeru()
        val meru = object : MeruPort by fake {
            override fun call(name: String, args: JSONObject, heard: List<String>): JSONObject {
                if (name != "add_task") return fake.call(name, args, heard)
                begun.countDown()
                write.await(5, TimeUnit.SECONDS)
                synchronized(written) { written += args.optString("title") }
                return JSONObject().put("ok", true).put("id", "t${written.size}").put("say", "Added ${args.optString("title")}.")
            }
        }
        LiveHost.findMeru = { meru to "" }
        call = LiveCall(context, { _, _ -> keys.await(5, TimeUnit.SECONDS); "test" }, gemini.url)
        Live.instance = call
        service = Robolectric.buildService(LiveService::class.java).create()
    }

    @After fun tearDown() {
        keys.countDown(); write.countDown()
        call.end()
        repeat(20) { pass(20) }
        service.destroy()
        Live.instance = null
        LiveHost.findMeru = before
        ShadowAudioRecord.clearSource()
        gemini.close()
    }

    private fun pass(ms: Long) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); Thread.sleep(5) }
    private fun until(what: String, yes: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!yes()) { check(System.currentTimeMillis() < end) { "never: $what" }; pass(10) }
    }
    private fun tap(action: String) { service.withIntent(LiveService.intent(context, action)).startCommand(0, ++id) }
    private var id = 0
    private fun shown() = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications
        .lastOrNull()?.let { shadowOf(it).contentText?.toString() }
    private fun connected() { keys.countDown(); until("connected") { call.phase == Phase.Listening } }

    private fun number(audio: String) = java.util.Base64.getDecoder().decode(Regex("\"data\"\\s*:\\s*\"([^\"]+)\"").find(audio)!!.groupValues[1].replace("\\/", "/"))[0].toInt() and 255

    @Test fun whatIsSaidBeforeGeminiIsThereArrivesFirstAndWhole() {
        tap(LiveService.CALL)
        until("the microphone runs before there is a connection") { frames.get() >= 12 }
        assertEquals(Phase.Connecting, call.phase)
        assertFalse(gemini.sent("\"realtimeInput\":"))
        connected()
        assertEquals((1..14).toList(), (1..14).map { number(gemini.awaitClient("\"realtimeInput\":")) })
    }

    @Test fun hangingUpWhileItCallsStopsTheMicrophoneAndSendsNothing() {
        tap(LiveService.CALL)
        until("recording") { frames.get() > 3 }
        pass(700)
        tap(LiveService.HANG_UP)
        assertFalse(call.active)
        Thread.sleep(300)
        val last = frames.get()
        keys.countDown()
        repeat(20) { pass(20) }
        assertEquals("silent", last, frames.get())
        assertFalse(gemini.sent("\"realtimeInput\":"))
    }

    @Test fun aSecondTapThatComesTooSoonDoesNotHangUp() {
        tap(LiveService.CALL)
        val chat = call.chat
        tap(LiveService.CALL)
        pass(100)
        tap(LiveService.HANG_UP)
        assertTrue(call.active)
        assertTrue("still the same call", chat === call.chat)
        pass(700)
        tap(LiveService.HANG_UP)
        assertFalse(call.active)
    }

    @Test fun theNotificationHangsUpAtOnce() {
        tap(LiveService.CALL); pass(50)
        tap(LiveService.END)
        assertFalse(call.active)
    }

    @Test fun whatWasSavedStaysItsMomentWhenYouHangUp() {
        tap(LiveService.CALL); connected()
        write.countDown()
        gemini.hears("Add a task to buy milk")
        gemini.sendToolCall("add_task", JSONObject().put("title", "Buy milk"))
        until("shown as saved") { shown()?.contains("Buy milk") == true }
        pass(700)
        tap(LiveService.HANG_UP)
        pass(500)
        assertTrue("${shown()}", shown()?.contains("Buy milk") == true)
        until("then at rest") { shadowOf(service.get()).isStoppedBySelf }
    }

    @Test fun hungUpInTheMiddleOfTwoSavesBothAreDoneAndShown() {
        tap(LiveService.CALL); connected()
        gemini.hears("Add a task to buy milk and a task to buy eggs")
        gemini.sendToolCalls("add_task" to JSONObject().put("title", "Buy milk"), "add_task" to JSONObject().put("title", "Buy eggs"))
        assertTrue(begun.await(4, TimeUnit.SECONDS))
        pass(700)
        tap(LiveService.HANG_UP)
        assertFalse(call.active)
        assertTrue(call.saving)
        write.countDown()
        until("finished") { !call.saving }
        assertEquals(listOf("Buy milk", "Buy eggs"), synchronized(written) { written.toList() })
        assertNotNull(call.doneLine)
        pass(200)
        assertTrue("${shown()}", shown()?.contains("Buy eggs") == true)
    }

    @Test fun withoutAnAnswerTheCallGivesUp() {
        tap(LiveService.CALL)
        until("recording") { frames.get() > 0 }
        repeat(110) { pass(100) }
        assertFalse(call.active)
        assertEquals(NO_ANSWER, call.chat.error)
    }

    /** Two requests at once: the one that only looks something up is done first. */
    @Test fun aLookupThatEndsDoesNotHideThatSomethingIsStillBeingSaved() {
        tap(LiveService.CALL); connected()
        gemini.hears("Add a task to buy milk. And what is on my list?")
        gemini.sendToolCall("add_task", JSONObject().put("title", "Buy milk"))
        assertTrue(begun.await(4, TimeUnit.SECONDS))
        val events = call.eventsForTest()
        val lookup = Thread { events.acting(listOf("find")); events.begin(true); events.acted() }
        lookup.start(); lookup.join()
        pass(700)
        assertTrue(call.saving)
        tap(LiveService.HANG_UP)
        pass(200)
        assertTrue(call.saving)
        assertFalse(shadowOf(service.get()).isStoppedBySelf)
        write.countDown()
        until("saved and shown") { shown()?.contains("Buy milk") == true }
    }

    @Test fun whatWasSaidBeforeAConnectionThatNeverCameIsKnownToBeLost() {
        tap(LiveService.CALL)
        repeat(110) { pass(100) }
        assertFalse("silence is nothing to repeat", call.lost)
    }
}
