# PRD 4 phase A: plan a day · build plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** Meru fills the free time of today or any other day with a draft, you change it, and “Set the plan” saves exactly that, with one Undo.

**Architecture:** A task gets a planned time in columns of its own, and one pure function answers “when is this task on this day?” for every screen that shows it. Free time, the picks and every change to the draft are plain Kotlin that is handed the day's facts and never looks at a clock. The page only draws that and asks `Repository` to save or undo it in one database step.

**Tech Stack:** Kotlin, Compose, Room, CalendarContract, AlarmManager, Robolectric.

**Spec:** [PRD-4A-plan-a-day-design.md](../../prd/PRD-4A-plan-a-day-design.md) and its canvas (25 screens, light and dark). Requirements: PLN-R01 to R09, R12, E01 to E06, E08, E10 to E13, E17.

## Global Constraints

- Android 12 and later. No new permission. Nothing is written to Google, and voice gets nothing new.
- Database 26 to 27 by adding columns only. Backup file 13 to 14; older ones still open.
- Late, due and repeating read `dueAt` and nothing else.
- Meru's own picks: gaps from 15 minutes, 15 minutes after each thing, at most three quarters of the free time together with what was added, nothing after midnight, nothing inside work.
- The same facts always give the same draft.
- Nothing about an event is stored. Its name shows only where that calendar shows titles.
- Nothing is saved before “Set the plan”. Leaving throws the draft away.
- Words and sizes come from the drawings. No person's hours or habits are built in.
- While building, run only the tests of the code being changed.

## Review Focus

1. Opened at 6:29 pm and set at 6:31: a thing at 6:30 still counts. Set at 7 pm, it is held back. (Task 4)
2. A task is planned for tonight and its time is changed on its own page, or it is ticked, before Undo: Undo leaves it alone. (Task 5)
3. A late task planned for tonight stays under Late, with its planned time. It doesn't stop being late. (Task 2)
4. Bedtime after midnight, or before waking up: the day ends at midnight and free time is never negative. (Task 3)
5. Two dozen late tasks: the page stays short and the draft comes at once. (Tasks 4 and 6)

---

### Task 1: A planned time beside the due date

**Files:** `data/Entity.kt`, `data/Plan.kt`, `data/AppDatabase.kt`, `data/Repository.kt`, `data/DataExporter.kt`, schema 27; tests `MigrationTest` family, exporter tests, new `PlannedTimeStoreTest`.

**Produces:** `TaskEntity.plannedDay: Long?` (epoch day), `plannedMinute: Int?`, `plannedMinutes: Int?`, `plannedRemind: Boolean = false`; `PlanOverrideEntity.remind: Boolean = false`; `MIGRATION_26_27`; `BACKUP_FORMAT_VERSION = 14`.

- [x] Tests: a version 26 database opens with everything kept and no planned times; a backup goes out and comes back with them, a version 13 one opens without, and a planned time with a missing or impossible half is dropped; the next copy of a repeating task has none; Undo of its tick still finds that copy; “Move to today” and a new due date leave it alone.
- [x] See them fail, build, see them pass, commit.

### Task 2: One answer to “when is this task on this day?”

**Files:** new `data/TaskTime.kt`; `ui/calendar/CalendarModel.kt`, `ui/today/TodayModel.kt`, `ui/tasks/TaskList.kt`, `widget/TasksCard.kt`, `data/Repository.kt`; tests `TaskTimeTest`, `CalendarModelTest`, `TodayModelTest`, `TaskListTest`, `TasksCardTest`.

**Produces:** `data class TaskTime(minute: Int?, minutes: Int?, planned: Boolean)`; `TaskEntity.timeOn(day: LocalDate, zone): TaskTime?` (null: not on that day; planned time first, then due); `TaskEntity.plannedFor(today: LocalDate): LocalDate?` (null once its day is over); `Repository.moveTask` moves the planned time when the block shown is the planned one, and `restoreTaskPlacement` puts it back; `CalendarModel.blockMinutes(habit, override)`.

- [x] Tests: planned today and due tomorrow is on both days, each with its own time; planned yesterday counts for nothing; a time zone change keeps 10:15 pm; Today, Calendar, its widget, Tasks and the Tasks widget all show the planned time; Tasks puts it under Today, and a late one stays under Late; the words “Planned 10:15 pm”, “Planned Wed 7 pm”, “Was planned for 10:15 pm”; a habit without a usual time shows at its one-day time with that day's length, a weekly one too; moving the block changes only the planned time.
- [x] A test over every reader of a due date: late, due, repeats, reminders for the due date, the digest and voice's words are the same with and without a planned time.
- [x] See them fail, build, see them pass, commit.

*Decided while building:* the Board and the Due filter keep to the due date, because dropping a card there changes that date. A habit put at another time by hand keeps the length and the reminder its plan gave it.

### Task 3: Your hours, and the free time

**Files:** new `plan/PlanHours.kt`, `plan/DayRoom.kt`; `MeruApp.kt`; tests `PlanHoursTest`, `DayRoomTest`.

**Produces:** `Hours(days: Set<DayOfWeek>, start: Int, end: Int, after: Int, until: Int, before: Int)`; `Planning(hours: Hours?, off: Set<LocalDate>, remind: Boolean = true, kept: Set<String>)`; `class PlanHours(file) { state; save(hours); work(day, on); remind(on); keep(day, key) }`; `Taken(key, title, from, to, kind: What, thing: Thing?)` with `What { WORK, KEPT, EVENT, TASK, HABIT, TIMER }`; `DayRoom(date, from, until, taken, free: List<Gap>, whole: String?)` with `minutes`, `longest`; `DayRoom.of(date, now: LocalDateTime, wake, planning, taken, whole, zone)`.

- [x] Tests: the evening example gives 150 minutes in gaps of 60 and 90; overlapping and touching things are taken once; the next quarter hour today; only after work on a work day, the whole day on others; a day off; work past midnight on both days; bedtime after midnight; an hour that doesn't exist and one that comes twice; an all-day event; no hours set; the file opens after being cut short, forgets old days, and isn't in a backup.
- [x] See them fail, build, see them pass, commit.

### Task 4: The draft

**Files:** new `plan/PlanDraft.kt`, `plan/PlanThings.kt`, `plan/PlanWords.kt`; tests `PlanDraftTest`, `PlanThingsTest`, `PlanWordsTest`.

**Produces:** `Thing(key, title, minutes: Int?, rank: Rank, usual: Int?, due: LocalDate?, …)`; `Placed(thing, from, minutes, why: Why, byHand, keep, was, knows)`; `PlanDraft.make(room, things)`, then `move(key, at)`, `length(key, minutes)`, `keep(key, on)`, `leave(key)`, `add(key)`, `size(key, minutes)`, `part(key, minutes)`, `again()`, `with(room, things)`, each a new draft; `overlaps`, `unsized`, `noRoom`, `planned`, `open`; `check(room, things, now): Checked(fits, held)`; `PlanThings.of(…): Facts(taken, things)` from habits, scores, tasks, events and the running timer; `PlanWords` for every line on the drawings.

- [x] Tests for the draft: the evening example, to the minute; two hours refused with the longest gap; three quarters is the limit; an added thing goes first and the picks make room; near the usual start; longest first; the same twice; a move locks, and “again” moves only the rest; what a hand put on an event stays, what an event landed on is held back; a time that has passed is held back only after its quarter hour; gone, ticked or changed things leave; twenty-four late tasks.
- [x] Tests for the things: the four groups in order; done, paused, resting, off, at its weekly amount and running aren't offered; a missed one is; weekly minutes count what is planned before that day; due that day at a time stays; declined, free and cancelled events don't count, one from yesterday does; a calendar that couldn't be read gives no draft; a set thing hit by a meeting comes back with its old time, unless it was kept.
- [x] See them fail, build, see them pass, commit.

*Decided while building:* what is already set for the day counts as planned, not as taken, so planning a day twice never fills more than three quarters. What you add yourself may use the last quarter. “Around when you usually go” on the drawing became “Around when you usually start”, because it has to be true for any habit.

### Task 5: Set it, undo it, ring

**Files:** `data/Repository.kt`, `data/Dao.kt`, `notifications/ReminderPolicy.kt`, `notifications/NotificationScheduler.kt`, `notifications/ReminderReceiver.kt`, `notifications/HabitNotifier.kt`; tests new `SetPlanTest`, `ReminderDecisionTest`, scheduler tests.

**Produces:** `PlanItem(key, minute, minutes)`; `suspend Repository.setPlan(day, items, lengths: Map<Long, Int>, remind): SetPlan` (what is stored afterwards, and what was there before); `suspend Repository.undoPlan(set): Undone(back: Int, stays: List<String>)`; `ReminderPolicy.dayTimes(…)`, `taskPlannedAt(task, zone)`. The × in the task editor clears the planned time when the task is saved, so it needs nothing here.

*Decided while building:* with the switch on, a habit rings when it starts, in place of its own reminder; with it off, its own reminder moves along as it already did. A planned time that passed while the phone was off is not rung late.

- [x] Tests: all or nothing when one write fails; twice is the same as once; the answer is what is stored; Undo restores a time that was there before; a thing changed or ticked since stays and is named; the length goes to the task, a part doesn't; due date, usual plan and history are untouched.
- [x] Tests for ringing: a habit without a usual time rings at its planned one; one with its own reminder rings once, at the new time; the switch off adds none; a task with two reminders gets both, and one when they fall together; ticked, cleared or undone rings nothing; after a restart they are there again.
- [x] See them fail, build, see them pass, commit.

### Task 6: The page and its sheets

**Files:** `ui/calendar/PlanTomorrowScreen.kt` becomes `ui/calendar/PlanDayScreen.kt`; new `PlanDayParts.kt`, `PlanDaySheets.kt`; `ui/App.kt`; test `PlanWordsTest`.

- [x] Build, against the drawings: top, day bar, rows, reminder row, lengths, no room, Add something; the sheets Your hours (first time and later), one thing, Add something, partly set, not set; calendar missing, calendar changed, full, nothing to plan. Moments, the “later” hint, swap by dragging and “Repeat today's plan” stay.
- [x] TalkBack: “suggested, not saved”, Move earlier, Move later. Long lists show three and a “more” button.
- [x] Look at each in light and dark once, commit.

### Task 7: Ways in, and afterwards

**Files:** `ui/calendar/CalendarHeaderTuck.kt`, `CalendarScreen.kt`, `ui/today/TodayScreen.kt`, `ui/tasks/TasksScreen.kt`, `TaskEditSheet.kt`, `notifications/NotifWords.kt`, `NotifChannels.kt`; tests `PlanClashTest`, `NotifWordsTest`.

**Produces:** `PlanClash.of(day, tasks, book, habits, events, kept): PlanClash?`.

- [x] Tests: a clash only with something that takes up time, only for what was planned, not after “Keep it”; no event name unless its calendar shows titles; “Plan Wednesday” everywhere.
- [x] Build the Plan button, Today's two rows, the clash card in both places, the task rows, the row on the task's page with its clear button.
- [x] See the tests pass, look at each in light and dark once, commit.

### Task 8: Once over everything

- [x] Compare each screen with its drawing in light, dark, large text and 24-hour, on the throwaway emulator with made-up data. Fix what differs.
- [x] All unit tests and lint, once.
- [x] Review the whole change against the design page and the Review Focus.
- [x] Records: PRD 4, roadmap, coverage. Push, pull request, merge to main. Not to Play.
