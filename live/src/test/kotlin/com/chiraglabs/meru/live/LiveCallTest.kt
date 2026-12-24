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
    private var time = java.time.LocalDateTime.of(2026, 12, 24, 14, 5)
    /** How loud the next pieces are: past a few hundred it counts as somebody speaking. */
    @Volatile private var loud = 0

    @Before fun setUp() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ShadowAudioRecord.setSourceProvider { _ -> object : ShadowAudioRecord.AudioRecordSource {
            override fun readInByteArray(data: ByteArray, offset: Int, size: Int, blocking: Boolean): Int {
                Thread.sleep(10)
                val n = frames.incrementAndGet()
                data.fill(0, offset, offset + size)
                // Every piece carries its own number.
                data[offset] = n.toByte(); data[offset + 1] = 0
                if (loud > 0) for (i in offset + 2 until offset + size - 1 step 2) { data[i] = loud.toByte(); data[i + 1] = (loud shr 8).toByte() }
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
                if ("impossible" in args.optString("title")) return JSONObject().put("error", "that can't be done")
                return JSONObject().put("ok", true).put("id", "t${written.size}").put("say", "Added ${args.optString("title")}.")
            }
        }
        LiveHost.findMeru = { meru to "" }
        call = LiveCall(context, { _, _ -> keys.await(5, TimeUnit.SECONDS); "test" }, gemini.url, { time })
        Live.instance = call
        Voice.one = null
        service = Robolectric.buildService(LiveService::class.java).create()
    }

    @After fun tearDown() {
        keys.countDown(); write.countDown()
        call.end()
        repeat(20) { pass(20) }
        service.destroy()
        Live.instance = null
        Voice.one = null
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

    // --- a call that stays open ---

    private fun save(title: String) {
        gemini.hears("Add a task to $title")
        gemini.sendToolCall("add_task", JSONObject().put("title", title))
        until("saved") { call.doneLine?.contains(title) == true }
    }
    private fun forgotten() = repeat(130) { pass(5_000) }

    @Test fun afterASaveAndAfterAnAnswerItGoesOnListening() {
        write.countDown()
        tap(LiveService.CALL); connected()
        save("Buy milk")
        repeat(30) { pass(2_000) }
        assertTrue("a minute after a save", call.active)
        gemini.hears("What is on my list?"); gemini.sendReply("Only milk.")
        repeat(30) { pass(2_000) }
        assertTrue("a minute after an answer", call.active)
        assertFalse(call.paused)
    }

    @Test fun aForgottenCallPausesAndTheMicrophoneStops() {
        write.countDown()
        tap(LiveService.CALL); connected()
        save("Buy milk")
        forgotten()
        assertTrue(call.paused)
        assertFalse(call.active)
        assertEquals(Phase.Paused, call.phase)
        until("the connection is closed") { gemini.closed.isNotEmpty() }
        val last = frames.get()
        Thread.sleep(200)
        assertEquals("silent", last, frames.get())
        until("nothing is held open") { shadowOf(service.get()).isStoppedBySelf }
        assertEquals("Tap to go on", shown())
        assertTrue("the conversation is still there", call.canUndo)
    }

    @Test fun aTelevisionDoesNotKeepACallOpen() {
        tap(LiveService.CALL); connected()
        repeat(13) {
            gemini.voice("ACTIVITY_START"); gemini.voice("ACTIVITY_END")
            gemini.hears("and now the weather"); gemini.sendSilence("not_for_me")
            repeat(10) { pass(5_000) }
        }
        assertTrue(call.paused)
    }

    @Test fun aTapGoesOnWithTheSameConversation() {
        write.countDown()
        tap(LiveService.CALL); connected()
        gemini.handle("h1"); save("Buy milk")
        val chat = call.chat
        call.pause()
        assertTrue(call.paused)
        time = time.plusHours(3)
        tap(LiveService.CALL)
        assertFalse(call.paused)
        until("listening again") { call.active && call.phase == Phase.Listening }
        assertTrue("the same conversation", chat === call.chat)
        assertEquals("h1", gemini.setups.last().getJSONObject("sessionResumption").getString("handle"))
        assertTrue(gemini.awaitClient("it is now").contains("17:05"))
        save("Buy eggs")
        assertEquals(listOf("Buy milk", "Buy eggs"), synchronized(written) { written.toList() })
    }

    @Test fun aPausedCallCanBeEnded() {
        tap(LiveService.CALL); connected()
        call.pause()
        call.end()
        assertFalse(call.paused)
        assertFalse(call.active)
        assertEquals(Phase.Done, call.phase)
        assertEquals("its notification is gone", 0, shadowOf(context.getSystemService(NotificationManager::class.java)).size())
    }

    @Test fun aPhoneCallPausesItAndNothingIsHeard() {
        tap(LiveService.CALL); connected()
        call.taken()
        assertTrue(call.paused)
        val last = frames.get()
        Thread.sleep(200)
        assertTrue("silent", frames.get() - last <= 1)
    }

    @Test fun whatWasBeingSavedWhenItPausedIsDoneAndShown() {
        tap(LiveService.CALL); connected()
        gemini.hears("Add a task to buy milk")
        gemini.sendToolCall("add_task", JSONObject().put("title", "Buy milk"))
        assertTrue(begun.await(4, TimeUnit.SECONDS))
        call.pause()
        write.countDown()
        until("saved") { !call.saving && call.doneLine != null }
        assertEquals(listOf("Buy milk"), synchronized(written) { written.toList() })
        assertEquals("still a paused call", Phase.Paused, call.phase)
    }

    @Test fun mutedForAMinuteAndAHalfItPauses() {
        tap(LiveService.CALL); connected()
        call.toggleMute()
        repeat(14) { pass(5_000) }
        assertTrue(call.active)
        repeat(6) { pass(5_000) }
        assertTrue(call.paused)
    }

    @Test fun typingToAPausedCallGoesOnWithIt() {
        tap(LiveService.CALL); connected()
        call.pause()
        call.sendText("What is on my list?")
        assertTrue(call.active)
        until("sent") { gemini.sent("What is on my list?") }
    }

    // --- goodbye ---

    @Test fun sayingGoodbyeEndsTheCall() {
        tap(LiveService.CALL); connected()
        gemini.hears("Okay, that is all, bye Meru")
        gemini.sendToolCall("end_call", JSONObject())
        until("ended") { !call.active }
        assertFalse(call.paused)
    }

    @Test fun aGoodbyeInsideATaskDoesNotEndIt() {
        write.countDown()
        tap(LiveService.CALL); connected()
        gemini.hears("Add a task to say goodbye to the neighbours")
        gemini.sendToolCalls("add_task" to JSONObject().put("title", "Say goodbye to the neighbours"), "end_call" to JSONObject())
        until("saved") { call.doneLine != null }
        repeat(20) { pass(500) }
        assertTrue(call.active)
    }

    @Test fun aGoodbyeWaitsForWhatIsStillBeingSaved() {
        tap(LiveService.CALL); connected()
        gemini.hears("Add a task to buy milk, and goodbye")
        gemini.sendToolCalls("add_task" to JSONObject().put("title", "Buy milk"), "end_call" to JSONObject())
        assertTrue(begun.await(4, TimeUnit.SECONDS))
        repeat(20) { pass(500) }
        assertTrue("not before it is saved", call.active)
        write.countDown()
        until("ended") { !call.active }
        assertEquals(listOf("Buy milk"), synchronized(written) { written.toList() })
    }

    @Test fun sayingMoreAfterAGoodbyeKeepsItOpen() {
        tap(LiveService.CALL); connected()
        gemini.hears("Bye Meru")
        gemini.sendToolCall("end_call", JSONObject())
        until("heard") { call.chat.turns.isNotEmpty() }
        gemini.voice("ACTIVITY_START"); gemini.hears(" wait, what is on my list?"); gemini.sendReply("Only milk.")
        repeat(20) { pass(300) }
        assertTrue(call.active)
    }

    // --- what isn't for Meru ---

    @Test fun wordsThatWereNotForMeruLeaveNoTrace() {
        write.countDown()
        tap(LiveService.CALL); connected()
        save("Buy milk")
        val turns = call.chat.turns.size
        gemini.voice("ACTIVITY_START"); gemini.voice("ACTIVITY_END")
        gemini.hears("and here is the news"); until("shown for a moment") { call.chat.turns.size > turns }
        gemini.sendSilence("not_for_me")
        until("taken back") { call.chat.turns.size == turns }
        assertTrue(call.doneLine!!.contains("Buy milk"))
        assertEquals(Phase.Listening, call.phase)
    }

    @Test fun theScreenMaySleepWhileNobodySpeaks() {
        val awake = mutableListOf<Boolean>()
        call.screen = { awake += it }
        tap(LiveService.CALL); connected()
        repeat(8) { pass(1_000) }
        assertEquals("on while it connects, then not", listOf(true, false), awake.distinct())
        assertFalse(call.stirs)
        loud = 9_000
        until("on again for a voice") { call.stirs }
    }

    @Test fun afterMidnightMeruIsToldTheDay() {
        time = java.time.LocalDateTime.of(2026, 12, 24, 23, 59)
        tap(LiveService.CALL); connected()
        time = time.plusMinutes(2)
        repeat(10) { pass(1_000) }
        assertTrue(gemini.awaitClient("it is now").contains("2026-12-25 00:01"))
        repeat(10) { pass(1_000) }
        assertFalse("once", gemini.sent("it is now"))
    }

    // --- found in review ---

    @Test fun aGoodbyeWaitsToSayWhatWentWrong() {
        write.countDown()
        tap(LiveService.CALL); connected()
        gemini.hears("Add a task to do the impossible, bye")
        gemini.sendToolCalls("add_task" to JSONObject().put("title", "Do the impossible"), "end_call" to JSONObject())
        until("tried") { synchronized(written) { written.isNotEmpty() } }
        repeat(8) { pass(500) }
        assertTrue("not before it says so", call.active)
        gemini.sendReply("I couldn't add that.")
        until("ended") { !call.active }
    }

    @Test fun aGoodbyeThatLeadsToAQuestionStaysOpen() {
        write.countDown()
        tap(LiveService.CALL); connected()
        gemini.hears("Add a task to do the impossible, bye")
        gemini.sendToolCalls("add_task" to JSONObject().put("title", "Do the impossible"), "end_call" to JSONObject())
        until("tried") { synchronized(written) { written.isNotEmpty() } }
        gemini.sendReply("I couldn't add that. Shall I note it instead?")
        repeat(30) { pass(500) }
        assertTrue(call.active)
    }

    @Test fun aGoodbyeNobodyAnswersStillEnds() {
        write.countDown()
        tap(LiveService.CALL); connected()
        gemini.hears("Add a task to do the impossible, bye")
        gemini.sendToolCalls("add_task" to JSONObject().put("title", "Do the impossible"), "end_call" to JSONObject())
        until("tried") { synchronized(written) { written.isNotEmpty() } }
        repeat(30) { pass(500) }
        assertFalse(call.active)
    }

    @Test fun speakingAgainAfterAGoodbyeIsNotCutOff() {
        tap(LiveService.CALL); connected()
        gemini.hears("Bye Meru")
        loud = 9_000
        gemini.sendToolCall("end_call", JSONObject())
        repeat(10) { pass(300) }
        assertTrue("still talking, words on their way", call.active)
        loud = 0
        repeat(20) { pass(500) }
        assertFalse("nothing came of it", call.active)
    }

    @Test fun aGoodbyeThatGeminiPassesOverEndsTheCall() {
        tap(LiveService.CALL); connected()
        gemini.hears("Bye Meru"); gemini.turnEnds()
        until("ended") { !call.active }
    }

    @Test fun aBreakRightAfterGoingOnIsTriedAgain() {
        tap(LiveService.CALL); connected()
        gemini.handle("h1")
        call.pause(); tap(LiveService.CALL)
        until("listening again") { call.active && call.phase == Phase.Listening }
        repeat(8) { pass(1_000) }
        gemini.reachable(false); gemini.drop()
        until("reconnecting") { call.again }
        repeat(4) { pass(1_000) }
        assertTrue(call.active)
        assertFalse(call.paused)
        gemini.reachable(true)
    }

    @Test fun whenAndroidStopsATypedCallItSaysPaused() {
        tap(LiveService.CALL); connected()
        service.get().onTimeout(id)
        service.destroy()
        assertTrue(call.paused)
        assertEquals("Tap to go on", shown())
        service = Robolectric.buildService(LiveService::class.java).create()
    }

    @Test fun goingOnWithATypedCallKeepsTheMicrophoneOff() {
        tap(LiveService.CALL); connected()
        val voice = Voice.of(context)
        voice.type()
        repeat(20) { pass(5_000) }
        assertTrue(voice.paused)
        val last = frames.get()
        voice.start()
        until("on again") { call.phase == Phase.Listening }
        assertTrue(voice.typing)
        assertTrue("silent", frames.get() - last <= 1)
    }

    @Test fun aDoubleTapOnTheRedButtonDoesNotCallAgain() {
        val voice = Voice.of(context)
        tap(LiveService.CALL); connected(); pass(700)
        voice.hangUp(); pass(100); voice.start()
        assertFalse(voice.on)
        voice.holdStart()
        assertFalse(voice.on)
        pass(700); voice.start()
        assertTrue(voice.on)
    }

    @Test fun aGoodbyeToAQuestionEndsTheCallEvenBeforeItsWords() {
        tap(LiveService.CALL); connected()
        gemini.hears("What is on my list?"); gemini.sendReply("Only milk. Anything else?")
        until("asked") { call.phase == Phase.Asking }
        gemini.voice("ACTIVITY_START"); gemini.voice("ACTIVITY_END")
        gemini.sendToolCall("end_call", JSONObject())
        repeat(5) { pass(100) }
        gemini.hears("No, that's all, bye")
        repeat(10) { pass(500) }
        assertFalse(call.active)
    }

    @Test fun aTelevisionDoesNotStopAGoodbye() {
        tap(LiveService.CALL); connected()
        gemini.hears("Okay, that is all, bye"); loud = 9_000
        gemini.sendToolCall("end_call", JSONObject())
        repeat(4) { pass(300) }
        gemini.voice("ACTIVITY_START"); gemini.voice("ACTIVITY_END")
        gemini.hears("goal for the visitors"); gemini.sendSilence("not_for_me")
        repeat(30) { pass(500) }
        assertFalse(call.active)
    }

    @Test fun typingAfterMutingShowsTheAnswer() {
        tap(LiveService.CALL); connected()
        call.toggleMute(); call.showTranscript()
        call.sendText("What is on my list?")
        until("sent") { gemini.sent("What is on my list?") }
        gemini.sendReply("Only milk.")
        until("answered") { call.chat.caption.contains("Only milk") }
        repeat(5) { pass(100) }
        assertEquals(Phase.Listening, call.phase)
    }
}
