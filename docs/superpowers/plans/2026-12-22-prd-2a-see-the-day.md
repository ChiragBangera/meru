# See the day (PRD 2, phase A) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Show the person's chosen Google calendars inside Meru's Day, Week, Month and Plan tomorrow, read-only, with the seven approved changes to the existing calendar.

**Architecture:** A new `calendar` package reads Android's calendar provider and returns plain values. `CalendarModel` stays pure and takes those values as one more input. Screens draw the result. Nothing read is stored; only the choice of calendars is saved, outside backups.

**Tech Stack:** Kotlin, Compose, CalendarContract, Robolectric/JUnit.

**Spec:** [PRD 2](../../prd/PRD-2-one-calendar.md) and the design canvas approved on 22 Dec 2026 ("Meru one calendar, phase A").

## Global Constraints

- Read only. Ask for `READ_CALENDAR` alone. No event is added, changed or removed.
- Only accounts of type `com.google`. Nothing is shown until the person picks a calendar.
- No event content in Room, files, backups or logs.
- Showing events never gives Live more: Live needs its own saved yes and both permissions.
- With no calendar chosen, habits, tasks, reminders and Plan tomorrow work as before.
- Colours: an event is neutral with a calendar mark; tasks have no hue; saffron is now only.
- Copy is word for word from the canvas. Light and dark. 12 and 24 hour.
- Android 12 and up. Tests follow [How Meru is tested](../../TESTING.md).

## Review Focus

1. An event that crosses midnight, or lasts over 24 hours: it appears on every day it covers, clipped to that day (Task 2).
2. An all-day event read in a zone behind UTC: it stays on its own dates (Task 1).
3. One calendar fails while others load: its name is shown and free time is hidden (Tasks 1 and 2).
4. The same account restored on a new phone, where row ids changed: the choice still means the same calendar, or none (Task 1).
5. Short items back to back: they stay one under the other; only real overlaps share the width (Task 2).

---

### Task 1: Reading and choosing calendars

**Files:** Create `app/src/main/kotlin/com/chiraglabs/meru/calendar/{CalEvent,CalendarChoices,PhoneEvents,GoogleCalendar}.kt`. Modify `MeruApp.kt`. Test `app/src/test/kotlin/com/chiraglabs/meru/calendar/{PhoneEventsTest,CalendarChoicesTest}.kt`.

**Interfaces produced:**
- `data class CalendarSource(id: Long, key: String, account: String, name: String, color: Int, canEdit: Boolean, syncOn: Boolean)`; `key` is the account and the calendar's owner address, never the row id.
- `data class CalEvent(id: Long, begin: Long, end: Long, allDay: Boolean, title: String, place: String, rule: String?, declined: Boolean, free: Boolean, source: CalendarSource, busyOnly: Boolean)` with `key`, `blocks`, `firstDate(zone)`, `lastDate(zone)`, `repeatWords()`.
- `data class Choice(key: String, name: String, busyOnly: Boolean)`; `class CalendarChoices(file: File)` with `state: StateFlow<Chosen>`, `save(List<Choice>)`, `closeOffer()`.
- `data class CalendarRead(access: Access, events: List<CalEvent>, missing: List<String>, gone: Boolean)`, `enum class Access { NONE, OFF, ON }`, `complete`.
- `class GoogleCalendar(...)` with `sources()`, `read(from, until)`, `stillThere(event)`, `changes: Flow<Unit>`.

- [ ] Tests first: only `com.google` accounts; two calendars called Personal stay apart; cancelled occurrences are left out; an all-day event keeps its dates in `America/Los_Angeles`; the end is exclusive; an event already running at `from` is returned; "Only Busy" returns no title or place; a failing calendar is named in `missing`; no permission gives `OFF` without a query; nothing chosen gives `NONE` without a query; choices survive a new instance, a damaged file means nothing chosen.
- [ ] Run them, see them fail. Implement. Run them, see them pass. Commit.

### Task 2: One day's rules

**Files:** Modify `ui/calendar/CalendarModel.kt`. Create `ui/calendar/DayLayout.kt`. Test `CalendarModelTest.kt`, `DayLayoutTest.kt`, `CalendarEventsTest.kt`.

**Interfaces produced:** `events: List<CalEvent> = emptyList()` as the last input of `day`, `items`, `week`, `month`; `BlockLook.EVENT`, `ItemLook.EVENT`, `event` on `DayBlock`, `AllDayRow`, `CalItem`; `lanes(blocks): Map<String, Lane>`; `freeGaps(blocks, from): List<Gap>`; `bars(days, events): List<EventBar>`; `clash(from, length, busy): Clash?`.

- [ ] Tests first: overlap shares the width and back-to-back does not; Day, Week and Month agree on the same events; an overnight event shows on both days; free time is 60 minutes or more, never in the past, and ignores free and declined events; a clash offers the nearest time that fits both events and other habits; no events gives exactly today's result.
- [ ] Run, fail, implement, pass, commit.

### Task 3: Live keeps its own switch

**Files:** Create `live/.../LiveCalendar.kt`. Modify `LiveCall.kt`, `SettingsPanel.kt`, `VoicePage.kt`, `Voice.kt`. Test `live/src/test/.../LiveCalendarTest.kt`.

**Interfaces produced:** `object LiveCalendar { fun allowed(prefs, granted: Boolean): Boolean; fun set(prefs, on: Boolean) }`. The first call saves the answer: an existing full permission came from Live's own switch, so it stays on; anything else is off for good until the person turns it on.

- [ ] Tests first: old full permission stays on; no permission saves off, and a later permission does not turn it on; on without permission is off.
- [ ] Run, fail, implement, pass, commit. The calendar's permission request calls `allowed` before it asks.

### Task 4: Turning it on, and problems

**Files:** Create `ui/calendar/CalendarSourcesSheet.kt`, `ui/calendar/CalendarNotices.kt`, `ui/calendar/EventSheet.kt`. Modify `SettingsScreen.kt`.

- [ ] The offer, chooser, no-account sheet, access-off and partly-read notices, event details and "not on your calendar any more", word for word from the canvas.
- [ ] Build, commit.

### Task 5: The seven changes

**Files:** Modify `CalendarScreen.kt`, `CalendarParts.kt`, `DayView.kt`, `DayParts.kt`, `WeekView.kt`, `MonthView.kt`, `PlanTomorrowScreen.kt`. Create `ui/calendar/CalendarHeaderTuck.kt`.

- [ ] 1 lanes · 2 Habits/Tasks/Events buttons in place of the key · 3 free time · 4 the top tucks away · 5 Week habit dots and event bars · 6 Month rings and the day list · 7 clashes in Plan tomorrow.
- [ ] Build, commit.

### Task 6: Finish

- [ ] All unit tests and lint, once.
- [ ] On the emulator with made-up Google calendars: each canvas screen once in light and dark, large text, 24 hour, access removed, calendar removed, event deleted while open. Live's instructions contain no event title.
- [ ] Update PRD 2, ROADMAP, `docs/PRIVACY.md`. Not proven here: a change made on a computer arriving through Google sync, which needs a real account.
