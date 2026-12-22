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
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

/** The page from opening to setting, over a real database and a made-up calendar. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PlanDayTest {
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
    private lateinit var page: PlanDay

    private fun at(time: Int, day: LocalDate = date) = day.atStartOfDay(zone).toInstant().toEpochMilli() + time * 60_000L
    private val set get() = Hours(until = 1410, before = 30)

    @Before fun setUp() {
        phone.install()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        google = GoogleCalendar(app, CalendarChoices(folder.root.resolve("calendars.json")), zone)
        hours = PlanHours(folder.root.resolve("plan.json")) { date }
        desk = PlanDesk(repo, google, hours, zone, { null }) { now }
        page = PlanDay(desk, date)
    }

    @After fun tearDown() = db.close()

    private fun connect() {
        phone.calendar(1, "Personal")
        google.choices.save(google.sources().map { Choice(it.key, it.name, true) })
    }

    private suspend fun task(title: String, minutes: Int?, due: LocalDate? = date.plusDays(1)) =
        repo.saveTask(TaskEntity(title = title, dueAt = due?.let { at(0, it) }, allDay = due != null, durationMinutes = minutes))

    private suspend fun habit(title: String, minutes: Double = 45.0) = repo.saveHabit(
        HabitEntity(title = title, trackingMode = TrackingMode.MINUTES.ordinal, target = minutes, planKind = PlanKind.ANYTIME.ordinal, createdAt = at(0, date.minusDays(9))),
    )

    private suspend fun look() = page.saw(desk.look(date))
    private fun times() = page.state.value.draft?.placed?.associate { it.key to it.from }

    @Test fun `it asks about work once, and then drafts`() = runBlocking<Unit> {
        val t = task("Pack", 30)
        look()
        assertTrue(page.state.value.asks)
        assertNull(page.state.value.draft)
        page.answer(set)
        look()
        assertFalse(page.state.value.asks)
        assertEquals(mapOf("t:$t" to 1110), times())
    }

    @Test fun `without a calendar it can't read, it doesn't guess`() = runBlocking<Unit> {
        connect(); hours.save(set); task("Pack", 30)
        shadowOf(app).denyPermissions(Manifest.permission.READ_CALENDAR)
        look()
        assertTrue(page.state.value.unsure)
        assertNull(page.state.value.draft)
        page.without()
        assertFalse(page.state.value.unsure)
        assertNotNull(page.state.value.draft)
        page.set()
        assertEquals(1, (page.state.value.end as Ending.Set).set.items.size)
    }

    @Test fun `a calendar that comes back brings the draft with it`() = runBlocking<Unit> {
        connect(); hours.save(set); task("Pack", 30)
        shadowOf(app).denyPermissions(Manifest.permission.READ_CALENDAR)
        look()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        look()
        assertEquals(1, page.state.value.draft!!.placed.size)
    }

    @Test fun `what you changed stays when the day changes`() = runBlocking<Unit> {
        hours.save(set)
        val a = task("Pack", 30); val b = habit("Guitar")
        look()
        page.change { it.move("t:$a", 1200) }
        val was = times()
        repo.setDoneTasks(setOf(task("Something else", 30, null)), true)
        look()
        assertEquals(was, times())
        // New hours plan it again, around what you put there.
        page.answer(Hours(until = 1410, before = 120))
        look()
        assertEquals(1200, times()!!["t:$a"])
        assertTrue(times()!!["h:$b"].let { it == null || it + 45 <= 1290 })
    }

    @Test fun `a meeting just before setting holds back only what it hits`() = runBlocking<Unit> {
        connect(); hours.save(set)
        val a = task("Pack", 30); val b = habit("Guitar")
        look()
        val (hit, other) = times()!!.entries.sortedBy { it.value }.let { it[0] to it[1] }
        phone.event(9, 1, "Call", at(hit.value), at(hit.value + 15))
        page.set()
        val end = page.state.value.end as Ending.Partly
        assertEquals(listOf(other.key), end.set!!.items.map { it.key })
        assertEquals(listOf(Held.CLASH), end.held.map { it.why })
        page.another()
        assertNull(page.state.value.end)
        page.state.value.draft!!.let { d ->
            assertEquals(listOf(hit.key), d.placed.map { it.key })
            assertTrue(d.placed.single().from >= hit.value + 15)
            assertTrue(d.there.any { it.key == other.key && it.set })
        }
        assertEquals(setOf("t:$a", "h:$b"), setOf(hit.key, other.key))
    }

    @Test fun `undoing the others brings the whole draft back`() = runBlocking<Unit> {
        connect(); hours.save(set); task("Pack", 30); habit("Guitar")
        look()
        val was = times()
        phone.event(9, 1, "Call", at(1110), at(1125))
        page.set()
        page.undoOthers()
        assertNull(page.state.value.end)
        assertEquals(was, times())
        assertTrue(db.taskDao().getById(1)!!.plannedDay == null && db.planDao().getPlanOverrides().isEmpty())
    }

    @Test fun `ticked just before setting is named, not set`() = runBlocking<Unit> {
        hours.save(set)
        val a = task("Pack", 30); task("Call", 15)
        look()
        repo.setDoneTasks(setOf(a), true)
        page.set()
        val end = page.state.value.end as Ending.Partly
        assertEquals(listOf("Pack" to Held.GONE), end.held.map { it.title to it.why })
        assertFalse(end.canMove)
        page.finish()
        assertEquals(1, (page.state.value.end as Ending.Set).set.items.size)
    }

    @Test fun `when nothing could be saved, the draft is still there`() = runBlocking<Unit> {
        hours.save(set)
        val a = task("Pack", 30); habit("Guitar")
        look()
        val was = page.state.value.draft
        val sql = db.openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER full BEFORE INSERT ON plan_overrides BEGIN SELECT RAISE(ABORT, 'full'); END")
        page.set()
        assertEquals(Ending.NotSaved, page.state.value.end)
        assertEquals(was!!.placed, page.state.value.draft!!.placed)
        assertNull(db.taskDao().getById(a)!!.plannedDay)
        sql.execSQL("DROP TRIGGER full")
        page.set()
        assertEquals(2, (page.state.value.end as Ending.Set).set.items.size)
    }

    @Test fun `put over a meeting on purpose, it is not brought up again`() = runBlocking<Unit> {
        connect(); hours.save(set)
        val a = task("Pack", 30)
        phone.event(9, 1, "Call", at(1200), at(1260))
        look()
        page.change { it.move("t:$a", 1215) }
        page.set()
        assertTrue(page.state.value.end is Ending.Set)
        assertNull(desk.look(date).facts.clash)
        // Another meeting over something set by itself is.
        val b = task("Wrap", 30)
        repo.setPlan(date, listOf(com.chiraglabs.meru.data.PlanItem("t:$b", 1290, 30)), emptyMap(), remind = false)
        phone.event(10, 1, "Late call", at(1300), at(1330))
        assertEquals("t:$b", desk.look(date).facts.clash!!.first.key)
    }

    @Test fun `the length goes to the task, the reminder follows the switch`() = runBlocking<Unit> {
        hours.save(set)
        val a = task("Pack", null)
        look()
        page.change { it.size("t:$a", 30) }
        hours.remind(false)
        page.set()
        db.taskDao().getById(a)!!.let { assertEquals(listOf(30, 30, false), listOf(it.durationMinutes, it.plannedMinutes, it.plannedRemind)) }
    }

    @Test fun `undo says what stayed`() = runBlocking<Unit> {
        hours.save(set)
        val a = task("Pack", 30); habit("Guitar")
        look(); page.set()
        val set = (page.state.value.end as Ending.Set).set
        repo.movePlannedTask(a, 1300)
        assertEquals("1 of 2 undone" to "Pack stays. You moved it yourself after.", PlanWords.undone(repo.undoPlan(set)))
    }

    @Test fun `a task made while planning goes in first`() = runBlocking<Unit> {
        hours.save(set)
        habit("Guitar"); look()
        val sized = task("Someday", 30, null); val open = task("One day", null, null)
        page.expect("t:$sized"); page.expect("t:$open")
        look()
        page.state.value.draft!!.let { d ->
            assertTrue(d.placed.any { it.key == "t:$sized" })
            assertEquals(listOf("t:$open"), d.unsized.map { it.key })
        }
        // Only once: left out, it stays out.
        page.change { it.leave("t:$sized") }
        look()
        assertTrue(page.state.value.draft!!.placed.none { it.key == "t:$sized" })
    }

    @Test fun `when the others can't be undone, that is what it says`() = runBlocking<Unit> {
        connect(); hours.save(set); task("Pack", 30); habit("Guitar")
        look()
        phone.event(9, 1, "Call", at(1110), at(1125))
        page.set()
        val sql = db.openHelper.writableDatabase
        for (on in listOf("DELETE ON plan_overrides", "UPDATE ON tasks")) sql.execSQL("CREATE TRIGGER full${on.first()} BEFORE $on BEGIN SELECT RAISE(ABORT, 'full'); END")
        assertFalse(page.undoOthers())
        assertTrue(page.state.value.end is Ending.Partly)
        sql.execSQL("DROP TRIGGER fullD"); sql.execSQL("DROP TRIGGER fullU")
        assertTrue(page.undoOthers())
        assertNull(page.state.value.end)
    }

    /** Two dozen late tasks are drafted at once, and only some go in. */
    @Test fun `a long list is quick`() = runBlocking<Unit> {
        hours.save(set)
        repeat(24) { task("Late $it", 30 + it % 4 * 15, date.minusDays(3)) }
        look()
        val seen = desk.look(date)
        val from = System.nanoTime()
        PlanDraft.make(seen.facts.day, seen.facts.things).waiting
        assertTrue((System.nanoTime() - from) / 1_000_000 < 500)
        assertTrue(page.state.value.draft!!.planned * 4 <= page.state.value.draft!!.free * 3)
    }
}
