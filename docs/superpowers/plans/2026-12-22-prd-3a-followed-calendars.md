# PRD 3 phase A: calendars you already follow · build plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Meru says when a calendar isn't syncing, can turn it on, lets a race leave your time free, and rings for a race you can't change.

**Architecture:** `GoogleCalendar` stays the only reader and `CalendarEditor` the only writer. Whether a calendar takes up time is decided once, while reading, so every screen and voice agree. Reminders are a small file plus one plain function that says what to do with each; one alarm is set for the next one due.

**Tech Stack:** Kotlin, Compose, CalendarContract, AlarmManager, WorkManager, Robolectric.

**Spec:** [PRD-3A-followed-calendars-design.md](../../prd/PRD-3A-followed-calendars-design.md) and its canvas (23 boards, light and dark). Requirements: FED-R01, R02, R06 to R10, FED-E01 to E06, E10, E11.

## Global Constraints

- Android 12 and later. No new library, no database change, no network use.
- One new permission: `READ_SYNC_SETTINGS`. Meru never changes the phone's or an account's sync switch.
- No event name or place in a file, backup, log or intent. A reminder keeps the calendar's key, the event's number, two starts and the minutes.
- Never say a time is free when a calendar that takes up time couldn't be read or isn't syncing.
- Words come from the drawings. Android settings and Google Calendar replace "Ask again" (approved 22 Dec).
- Test calendars are made up. While building, run only the tests of the code being changed.

## Review Focus

1. The app restarts while waiting for a calendar: it still waits, and doesn't call the time free. (Task 2)
2. Sync was off for weeks and old events are still on the phone: turning it on doesn't make them count at once. (Task 2)
3. The phone was off when a reminder was due: it rings late only while the event is on. (Task 4)
4. One day of a repeating session moves: only that day's reminder moves. (Task 4)
5. "Remind me" for an event Google already rings for: no second ring. (Task 4, 5)

---

### Task 1: Does it take up your time

**Files:** `CalEvent.kt`, `CalendarChoices.kt`, `GoogleCalendar.kt`, `EventWords.kt`, `DayView.kt`; tests `CalendarChoicesTest`, `GoogleCalendarTest`, `CalendarSheetWordsTest`, `CalendarEventsTest`.

**Produces:** `CalendarSource.followed: Boolean`; `Choice(key, name, busyOnly, takesTime: Boolean? = null)` with `val takesUp: Boolean`; `CalendarRead.blind: Boolean`; `fun Gap.label(blocks: List<DayBlock>): Gap?`.

- [x] Tests: an owner ending `@import.calendar.google.com` is followed; its busy event reads as free; the switch turns that round both ways; an old file reads as "never set"; an unread followed calendar leaves `complete` true, a normal one doesn't; the warning before saving skips events that leave time free; the label sits in the longest part no block covers, and nowhere if under 30 minutes are clear.
- [x] See them fail, build, see them pass, commit.

### Task 2: Is it syncing

**Files:** `GoogleCalendar.kt`, `CalendarChoices.kt`, `CalendarEditor.kt`, `CalendarNotices.kt`, `CalendarSourcesSheet.kt`, `CalendarScreen.kt`, `PlanTomorrowScreen.kt`, `CalendarCard.kt`, manifest; tests `GoogleCalendarTest`, `CalendarEditorTest`, new `CalendarNoticeTest`.

**Produces:** `enum Sleep { PHONE, OFF, COMING, NOTHING }`; `Asleep(key, name, state, takesUp)`; `CalendarRead.asleep`; `Waiting(since, hadEvents)` in `Chosen.waiting: Map<String, Waiting>`; `CalendarChoices.await(key, hadEvents, now)` and `arrived(key)`; `CalendarEditor.startSync(source): Boolean`; `fun noticeOf(read, chosen, stretch, freeTime): NoticeWords?`.

- [x] Tests: each state and its order; two minutes; survives a restart; old events don't end the wait early; the first event or closing ends it; `startSync` writes only `SYNC_EVENTS`, on one row, and says no when the phone didn't keep it; every sentence in the notice.
- [x] See them fail, build, see them pass, commit.

### Task 3: The chooser

**Files:** `CalendarSourcesSheet.kt`, `EventWords.kt`, `GoogleCalendar.kt` (`coverage(source): Coverage`); tests `GoogleCalendarTest`, `CalendarSheetWordsTest`.

- [x] Tests: coverage (last day, nothing coming, can't say); the row's words in every state; "Its 2 reminders will stop".
- [x] See them fail, build, see them pass, commit.

### Task 4: Reminders that follow the event

**Files:** new `calendar/EventReminders.kt`, `notifications/EventRinger.kt`, `widget/CalendarWatch.kt`; `GoogleCalendar.kt`, `ReminderReceiver.kt`, `NotificationScheduler.kt`, `HabitNotifier.kt`, `NotifWords.kt`, `NotifChannels.kt`, `CalendarWidget.kt`, `EventSheet.kt`, `MeruApp.kt`; tests `EventRemindersTest`, `EventRingerTest`, `NotifWordsTest`.

**Produces:** `EventReminder(calendar, event, set, seen, lead)`; `EventReminders(file)` with `state`, `put`, `remove`, `of(event)`; `Found.At(id, begin, end, title, calendar)`, `Found.Gone`, `Found.Unread`; `GoogleCalendar.find(r): Found`; `fun next(r, found, now): Step` where `Step` is `Wait(r, at)`, `Ring(words)` or `Drop`; `EventRinger.check()`.

- [x] Tests: every row of the design's table; Review Focus 3 and 4; the file holds no title; hiding a calendar ends its reminders.
- [x] See them fail, build, see them pass, commit.

### Task 5: Voice

**Files:** `EventBook.kt`, `PretendEventBook.kt`, `VoiceEvents.kt`, `ActionCatalogue.kt`, `VoiceInstructions.kt`, `GoogleEventBook.kt`, `LocalMeru.kt`; tests `VoiceEventsFindTest`, `VoiceEventsChangeTest`, `GoogleEventBookTest`.

**Produces:** `EventBook.remind(event, lead): Booked`; `BookPlace.followed`; `BookNow.ours`; `BookRead.asleep` and `stale`; `BookWhy.QUIET`.

- [x] Tests: a reminder for an event that can only be seen, its card and Undo; Google already rings; removing it; moving a followed race; a calendar that isn't syncing; `takes_up_time`.
- [x] See them fail, build, see them pass, commit.

### Task 6: Finish

- [x] Privacy page, `TRACE.md`, roadmap, PRD log.
- [x] Full suites and lint once. Look at the new screens on a throwaway emulator, light, dark and large text. Open the pull request.
