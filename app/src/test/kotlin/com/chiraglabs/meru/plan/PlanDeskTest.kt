package com.chiraglabs.meru.plan

import android.Manifest
import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.calendar.CalendarChoices
import com.chiraglabs.meru.calendar.Choice
import com.chiraglabs.meru.calendar.FakeCalendarProvider
import com.chiraglabs.meru.calendar.GoogleCalendar
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.PlanItem
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TaskEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Finding another time for the one thing a meeting landed on, from the card on Today and in Calendar. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PlanDeskTest {
    @get:Rule val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.systemDefault()
    private val date = LocalDate.of(2026, 12, 22)
    private val phone = FakeCalendarProvider()
    private val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
    private val repo = Repository(db)
    private var now: LocalDateTime = date.atTime(18, 30)
    private lateinit var google: GoogleCalendar
    private lateinit var hours: PlanHours
    private lateinit var desk: PlanDesk

    private fun at(time: Int, day: LocalDate = date) = day.atStartOfDay(zone).toInstant().toEpochMilli() + time * 60_000L
    private val set get() = Hours(until = 1410, before = 30)

    @Before fun setUp() {
        phone.install()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        google = GoogleCalendar(app, CalendarChoices(folder.root.resolve("calendars.json")), zone)
        hours = PlanHours(folder.root.resolve("plan.json")) { date }
        desk = PlanDesk(repo, google, hours, zone, { null }) { now }
    }

    @After fun tearDown() = db.close()

    private fun connect() {
        phone.calendar(1, "Personal")
        google.choices.save(google.sources().map { Choice(it.key, it.name, true) })
    }

    private suspend fun task(title: String, minutes: Int?, due: LocalDate? = date.plusDays(1)) =
        repo.saveTask(TaskEntity(title = title, dueAt = due?.let { at(0, it) }, allDay = due != null, durationMinutes = minutes))


    private suspend fun put(id: Long, at: Int, minutes: Int = 30) = repo.setPlan(date, listOf(PlanItem("t:$id", at, minutes)), emptyMap(), remind = false)
    private suspend fun plannedAt(id: Long) = db.taskDao().getById(id)!!.plannedMinute

    @Test fun `only what the meeting landed on moves, and it can be undone`() = runBlocking<Unit> {
        connect(); hours.save(set)
        val pack = task("Pack", 30); val wrap = task("Wrap", 30); task("Read", 30)
        put(pack, 1185); put(wrap, 1260)
        phone.event(9, 1, "Call", at(1185), at(1230))
        val to = desk.another(date, "t:$pack") as Another.At
        assertEquals("Pack", to.title)
        assertEquals(to.at, plannedAt(pack))
        assertTrue("${to.at}", to.at >= 1230 && (to.at + 30 <= 1260 || to.at >= 1290))
        assertEquals(1260, plannedAt(wrap))
        assertEquals(2, repo.tasks.first().count { it.plannedMinute != null })
        assertNull(desk.look(date).facts.clash)
        assertNull(PlanWords.undone(desk.undo(to.set)))
        assertEquals(1185, plannedAt(pack))
    }

    @Test fun `with no room left that day it stays, and that is said`() = runBlocking<Unit> {
        connect(); hours.save(set)
        val pack = task("Pack", 30)
        put(pack, 1185)
        phone.event(9, 1, "Call", at(1110), at(1439))
        val none = desk.another(date, "t:$pack")
        assertEquals(Another.NoRoom("Pack"), none)
        assertEquals(1185, plannedAt(pack))
        assertEquals("No other time left today for Pack.", PlanWords.another(none, date, date, is24 = false))
        assertEquals("No other time left on Wednesday for Pack.", PlanWords.another(none, date.plusDays(1), date, is24 = false))
    }

    @Test fun `while a calendar can't be read it moves nothing`() = runBlocking<Unit> {
        connect(); hours.save(set)
        val pack = task("Pack", 30)
        put(pack, 1185)
        phone.event(9, 1, "Call", at(1185), at(1230))
        shadowOf(app).denyPermissions(Manifest.permission.READ_CALENDAR)
        assertEquals(Another.Unread, desk.another(date, "t:$pack"))
        assertEquals(1185, plannedAt(pack))
    }

    @Test fun `ticked just before, there is nothing to move`() = runBlocking<Unit> {
        connect(); hours.save(set)
        val pack = task("Pack", 30)
        put(pack, 1185)
        phone.event(9, 1, "Call", at(1185), at(1230))
        db.taskDao().setDone(pack, true)
        assertEquals(Another.Gone, desk.another(date, "t:$pack"))
    }
}
