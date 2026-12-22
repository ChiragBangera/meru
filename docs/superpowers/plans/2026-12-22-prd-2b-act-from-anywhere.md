# Act from anywhere (PRD 2, phase B) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add and change Google events from Meru, give tasks and events one shared reminder choice, and make the Calendar widget show and open real items.

**Architecture:** `CalendarEditor` is the only class that writes to Android's calendar. It re-reads before a change and reads back after it, and returns what really happened as a plain value. Reminder rules live in one pure file used by tasks and events. Screens only draw drafts and results.

**Tech Stack:** Kotlin, Compose, CalendarContract, RemoteViews, WorkManager, Robolectric/JUnit.

**Spec:** [PRD 2](../../prd/PRD-2-one-calendar.md), CAL-R07 to R13 and R17 for B, CAL-E09 to E17, F-1, F-2, and the design canvas approved on 22 Dec 2026 ("Meru one calendar, phase B") with all six choices.

## Global Constraints

- Only the Event tab, Edit, a confirmed move and their Undo write to Google Calendar. Habits and tasks never do.
- Writes go only to a calendar that is shown, can be changed and syncs. No fallback to another one.
- Meru asks itself before the first write, even when Android already allows it.
- "Added" means saved on this phone and read back. Never say Google has it.
- No event content in Room, files, backups, logs or widget intents. An intent carries ids and times only.
- Showing or writing events never turns on Live's calendar.
- Meru rings for tasks, Google Calendar for events. Never both.
- Copy is word for word from the canvas. Light and dark, 12 and 24 hour, large text.
- Android 12 and up. Tests follow [How Meru is tested](../../TESTING.md). Nothing goes to Play.

## Review Focus

1. The event changed or went away while the editor was open: nothing is saved until the person chooses (Task 2).
2. The insert worked but the answer was lost: checking finds the one event and never adds a second (Task 2).
3. A lead that has already passed, or a start in the past: at the start, or no alert at all, and the row says so (Task 1).
4. An event with two alerts and an email one: only the alert that was tapped changes (Task 2).
5. A widget row whose event has since moved or gone: Meru opens the day and says so (Task 7).

---

### Task 1: Reminder rules and the remembered choice

**Files:** Create `data/Lead.kt`. Modify `settings/SettingsStore.kt`. Test `data/LeadTest.kt`, `settings` round trip in the same file.

**Interfaces produced:** `object Lead { NONE = -1; AT_START = 0; steps = [30, 15, 10, 5, 0, NONE]; fun next(lead): Int; fun words(lead): String; fun fit(lead, start, now): Int; fun at(lead, start): Long? }`; `leadLine(lead, start, now, is24, by): String` ("At 4:50 pm, by Meru", "Nothing will ring", "10 min before has passed, so at 1:15 pm"); `SettingsStore.remindBefore: Flow<Int?>` (null = never answered) and `setRemindBefore(Int)`.

- [ ] Tests first: tapping goes 30, 15, 10, 5, start, none, 30; a custom 20 goes to 15 and 1 day goes to 30; too late falls to the start; a past start gives none; words as on the canvas; unanswered is not the same as none.
- [ ] Fail, implement, pass, commit.

### Task 2: Writing to Google Calendar safely

**Files:** Create `calendar/CalendarEditor.kt`. Modify `calendar/CalendarChoices.kt` (`target: String?`, dropped when its calendar is no longer shown). Extend `FakeCalendarProvider` to store events, reminders and attendees and to fail on demand. Test `calendar/CalendarEditorTest.kt`, `CalendarChoicesTest.kt`.

**Interfaces produced:**
- `data class EventDraft(title, begin, end, allDay, place = "", lead = Lead.NONE)`
- `data class Alert(id: Long, minutes: Int, method: Int)` with `ours` (a pop-up with real minutes)
- `enum class Hold { NONE, REPEATS, GUESTS, OTHERS, SEE_ONLY, BUSY, LONG }`
- `data class EventNow(title, place, begin, end, allDay, alerts, guests, hold)`
- `sealed interface Saved { Done(id); NoReminder(id); Unsure(trace); Refused; Gone; Changed(now); Held(hold) }`
- `class CalendarEditor(context, google)`: `allowed()`, `places(): List<CalendarSource>`, `target(): CalendarSource?`, `add(source, draft)`, `look(trace)`, `remind(id, lead)`, `open(event): EventNow?`, `change(event, was, to: EventChange)`, `remove(id, draft)`.

- [ ] Tests first: a timed and an all-day add land in the named calendar with the right end and zone; a calendar that lost its rights refuses; a rejected reminder is reported and retried without a second event; a lost answer is found by looking; a second identical event that was there before isn't mistaken for it; only changed fields are written; notes, zone and other alerts stay; a change made elsewhere returns the new values and writes nothing; a deleted event isn't made again; repeats, guests, another organiser, see-only and Busy are held back; undo leaves an event that has changed since; the new target is forgotten when its calendar is hidden.
- [ ] Fail, implement, pass, commit.

### Task 3: Reminder row, list and first question; tasks use them

**Files:** Create `ui/calendar/ReminderParts.kt` (`RemindRow`, `ReminderSheet`, `FirstReminderSheet`). Modify `TaskDraft.kt`, `TaskEditSheet.kt`, `QuickAddSheet.kt`, `SettingsScreen.kt`. Test `TaskDraftTest.kt`.

- [ ] Tests first: a draft keeps a stored lead of any size; no date or all day keeps its old behaviour; a new timed task takes the remembered choice; unanswered gives no reminder; turning it off and on keeps the lead.
- [ ] Boards `ReminderList`, `ReminderTaps`, `FirstReminder`, `TooLate`, `SettingsRows`. Commit.

### Task 4: Add a task or an event

**Files:** Modify `AddAtTimeSheet.kt`, `CalendarScreen.kt`. Create `ui/calendar/EventAdd.kt` (first question, calendar picker, problem sheets). Test `EventSheetWordsTest.kt`.

- [ ] Tests first: an end before the start means the next day; moving the start keeps the length; snackbar and button words; the first question lists only calendars that can be changed and names the others.
- [ ] Boards `Main`, `AddTask`, `FirstEvent`, `Added`, `AddedOffline`, `NoReminderSaved`, `NotSure`, `NoWrite`, `NoneWritable`, `LargeText`. The button stays off while saving. Commit.

### Task 5: See, edit and hand off

**Files:** Modify `EventSheet.kt`, `CalendarScreen.kt`. Create `ui/calendar/EventEditSheet.kt`.

- [ ] Boards `Details`, `Edit`, `Repeats`, `Guests`, `SeeOnly`, `Changed`, `GoneWhileEditing`. Overlaps come from the day being moved to. Undo puts back only what was changed. Commit.

### Task 6: Drag

**Files:** Modify `CalendarModel.kt`, `DayView.kt`, `DayParts.kt`, `CalendarScreen.kt`. Create `ui/calendar/MoveEventSheet.kt`. Test `CalendarEventsTest.kt`.

- [ ] Tests first: an open timed task and an editable event can be dragged; a done task, a preview, a see-only, Busy, repeating or overnight event can't; moving a task keeps its length, lead and date.
- [ ] Tasks move at once with Undo, events ask first (board `Move`). Commit.

### Task 7: The Calendar widget, F-1 and F-2

**Files:** Modify `CalendarCard.kt`, `CalendarWidget.kt`, `widget_calendar*.xml`, `MainActivity.kt`, `App.kt`, `MeruApp.kt`, `GoogleCalendar.kt`, and Live's 2×2 layout. Test `CalendarCardTest.kt`, `CalendarWidgetTest.kt`.

- [ ] Tests first: events with their calendar and length, all-day ones first; Busy stays Busy; past ones drop off; the footer shows only when access is off; a row's intent carries a key and no title; the plus carries its day; the theme for Dark, Light, System and Scheduled, and the next scheduled switch asks for a redraw.
- [ ] F-1: reproduce on the emulator, find the cause, write the failing test, fix. F-2 the same.
- [ ] Boards `Widget4x3`, `Widget4x2`, `WidgetNarrow`, `WidgetTall`, `WidgetLarge`, `WidgetOff`. Commit.

### Task 8: Finish

- [ ] All unit tests and lint, once.
- [ ] On the emulator with made-up Google calendars: each board once in light and dark. Live's calendar stays off after an event is added.
- [ ] Review the whole diff. Update PRD 2, ROADMAP, TRACE and `docs/PRIVACY.md`. Not proven here: the event reaching Google and coming back, which needs a real account.
