# PRD 4 · Phase A design: plan a day

**Approved by the owner on 22 Dec 2026: the 25 screens, each light and dark, and all three choices below.** How it is built: [build plan](../superpowers/plans/2026-12-22-prd-4a-plan-a-day.md).

[PRD 4](PRD-4-plan-day-week.md) holds the requirements and choices Q1 to Q6, all approved on 22 Dec 2026. This page says how phase A meets them. The week is phase B and voice is phase C.

## In short

- **Meru fills your free time with a draft, and you change it.** Nothing is saved until you tap “Set the plan”. One Undo takes it all back.
- **Plan tomorrow grows.** The same page now plans today's remaining hours or any other day.
- **A task keeps its due date.** The time you plan it for is kept beside it.
- **Every suggestion says why it is there,** and everything left out says why not.
- **It works without voice, a key, the internet or a connected calendar.**

## What was found out

Read in the code on 22 Dec 2026, at `c7bbdcc`.

| Today | What it means for this |
|---|---|
| Picking a day for a task without choosing a time gives it 6 pm | The time on a due date is often not one you chose. So a task due on a *later* day can be planned earlier, whatever its time says. A task due on the day being planned, at a time, stays where it is |
| The page that shapes a day already takes any date, but only Today's card and the evening notification open it | Calendar gets a way in |
| A habit's one-day time already has its own length and Undo | A shorter session needs nothing new |
| A habit without a usual time gets no reminder at a one-day time (`NotificationScheduler`) | Fixed here, or the reminder switch wouldn't be true |
| `freeGaps` leaves out gaps under 60 minutes | Right for Calendar, too long for planning. Planning counts gaps from 15 minutes |
| A repeating task becomes a new task when you tick it | A planned time belongs to the one you planned, and the next one starts without |

## Where it starts

- **Calendar, Day:** a “Plan” button at the end of the Habits, Tasks and Events row. It plans the day you are looking at. Past days don't have it.
- **Today:** the card that offers “Plan tomorrow” gets a row above it: “Plan the rest of today”, with the free time and how many things have no time. The row is there only when something could be planned.
- “Shape Wednesday” is called “Plan Wednesday” from now on, in the app and in the evening notification.

## Your hours

The first time, Meru asks when you work. After that it's “Your hours” on the page.

- Work days, start and end, a stretch to keep free after work, when your day ends, and a stretch to keep free before that.
- No work day or start time is filled in. The two ends come from “Work ends” and “Bedtime” in Your day, and say so. Changing them here doesn't change those moments.
- “I don't have set hours” is one tap. The day then runs from “Waking up” to its end.
- “Working today” turns work off for the day being planned only.
- Work that runs past midnight takes up both days. Meru itself places nothing after midnight.
- Kept on the phone beside your calendar choices, outside Android's backup.

## Working out the free time

Taken away, each minute once: work, events that take up your time, tasks at a time that day, habits with a time that aren't done, a running timer, and the stretches you keep free. For today it starts at the next quarter hour.

On a work day Meru fills only the time after work. A habit that usually happens before work stays there, and you can put anything there yourself.

If a calendar couldn't be read, there is no draft and no free time shown. You can try again or tap “Plan without it”, and then the page says that calendar isn't counted until you leave it.

## What goes in, and where

**Which things (choice 1),** in this order:

1. Tasks that are late, or due by the day after the one being planned.
2. Time habits still open that day, or with minutes left this week.
3. Tasks due in the next 7 days, soonest first.
4. High-priority tasks without a date.

Everything else waits under “Add something”. A habit that is done, paused, resting or already at its weekly amount isn't offered.

**How much:** Meru's own picks use at most three quarters of the free time. What you add goes in first and may use the rest.

**Where:** first the habits, near the time you usually start them. Then the longest thing first, each in the first gap where it fits whole, with 15 minutes after it. The same day always gives the same draft.

**No length yet:** the task is listed under “How long will these take?” with 15, 30, 45 minutes, 1 hour or another length. One tap puts it in, and the length is kept on the task. A check-off habit you add counts as 20 minutes.

**No room:** listed with the reason, the length it needs and the longest gap. You can plan a part of it, use time you keep free, or leave it. Planning a part doesn't change the task's own length. Moving it to another day comes with the week in phase B.

## Changing the draft

- Tap something to move it by 15 minutes, set a time, change its length, see why it is there, or leave it out. Leaving it out never deletes it.
- Drag works as on today's page, and TalkBack gets “Move earlier” and “Move later”.
- Anything you change by hand gets a small lock and “You put it here”. “Plan the rest again” moves only things without one. The switch in its sheet is “Keep it here”, because Tasks already uses “pin” for something else.
- Two things at the same time are shown as such, with “Move to 7:45” or “Keep 9:30”.
- Everything not saved has a dashed edge and a dashed mark, and a line on top says “Not saved yet”. TalkBack says “suggested, not saved”.
- Leaving the page throws the draft away. If Android closes Meru, you get a fresh draft, without your changes.

## Setting it

1. Meru reads the calendars, tasks and habits once more.
2. Things that still fit are saved together, in one step: all of them or none.
3. Something a new meeting hits is held back and named: “2 of 3 are set”. You can look for another time, undo the others or leave it out.
4. The answer on screen is read back from what was stored, never assumed.

| State | What Meru says |
|---|---|
| All saved | “The plan is set”, with Undo |
| Some held back | “2 of 3 are set”, and which one isn't and why |
| Nothing saved | “The plan isn't set”. The draft is still there |
| A meeting changes while you look | “Your calendar just changed”, before you tap anything |

A second tap, or trying again, writes the same times to the same things, so nothing is saved twice.

**Undo** stays as long as Meru's other Undo. It puts back each thing as it was, unless you changed that one since: “2 of 3 undone. Evening walk stays.”

**Reminders (choice 2):** “Remind me at these times” covers the whole plan. A habit that already reminds you moves to its new time and rings once. Undo, a tick or clearing the planned time takes the reminder away.

## Afterwards

- **A task planned for today** is under Today in Tasks, in Today's list and in Calendar, with “Planned 10:15 pm” and “Due Wed”. The Tasks widget shows it too, in the row it already has, so that isn't drawn. Moving it in Calendar moves the planned time, not the due date.
- **When the time passes,** it says “Was planned for 10:15 pm” until midnight and is never red for that. The next day it has no time again. It is late only after its due date.
- **Ticking it** works as before. Planning never ticks, logs or counts anything.
- **The task's own page** shows the planned time, with a button to clear it.
- **A meeting lands on it:** one card on Today and in Calendar, with “Plan the rest again” and “Keep it”. It names the meeting only if that calendar shows titles in Meru, and says “a busy time” otherwise. No notification. Only the thing it hits is moved. “Keep it” holds for that thing for that day, and nothing about the meeting is stored.
- **Planning a day again** keeps what is already set.

## What is saved

| Thing | Where | Note |
|---|---|---|
| A task's planned day, time, length and reminder | Four new columns on the task | Day and clock time, not an instant. In another time zone 10:15 pm stays 10:15 pm, as for habits |
| A habit's time and length for one day | The one-day time Meru already has | One new column for the reminder |
| Your hours, a day off, and the reminder switch as you last left it | A private file on the phone | Not in backups |
| The draft | Memory only | |
| Events, free time | Nowhere | |

The database goes from version 26 to 27 by adding columns, and Meru's own backup file from 13 to 14. Older backups still open, without planned times.

Nothing is written to Google. Voice isn't changed: it gets neither the draft, nor your hours, nor planned times of tasks. The microphone on the page is the usual one and can't change a draft until phase C.

## Where the code goes

| Part | Change |
|---|---|
| `DayPlan` (new) | Free time, what goes in, where, and the reasons. Plain Kotlin, no Android, no clock of its own |
| `PlanDraft` (new) | The draft and every change to it. Plain Kotlin |
| `PlanHours` (new) | Your hours, in their private file |
| `Repository` | Set and undo a plan, each in one database step |
| `PlanTomorrowScreen` | Becomes the page for any day. Its moments row, “you keep starting later” hint, swap by dragging and “Repeat today's plan” stay |
| New sheets | Your hours, one thing, Add something, partly set, not set |
| `CalendarModel`, `TodayModel`, `TaskList`, `TasksCard` | One shared answer to “when is this task today?”: its planned time first, then its due date |
| `ReminderPolicy`, `NotificationScheduler` | Reminders at planned times, and the fix for habits without a usual time |
| `DataExporter`, `AppDatabase` | The new columns |

26 files read a task's date. Everything about being late, due or repeating keeps reading the due date and isn't touched. Only the places that show *when you'll do it* use the shared answer. A test goes through both groups, so a planned time can't make a task late.

## Hard cases

| Case | Outcome |
|---|---|
| The evening example: 18:30 to 23:30 | 150 free, 105 suggested, 45 open. Two hours in one piece: “Needs 2 h. The longest gap is 1 h 30 m” |
| Events overlap work or each other, or touch | Each minute is taken away once. Ending at 20:45 and starting at 20:45 isn't a clash |
| The clocks change that night | Only times that exist that day are offered, and the free time is that day's real length |
| The time zone or the clock changes while a draft is open | Meru works the day out again before saving. A time that has passed is held back |
| All-day event that takes up your time | The day has no free time, and the page names why |
| Declined, cancelled or marked free | Doesn't count. Tentative counts |
| An event from yesterday that is still running | Counts until it ends |
| Access to the calendar is turned off while a draft is open | The page says so, and Set waits for “Plan without it” |
| A task is ticked, changed or deleted elsewhere while in the draft | It leaves the draft, or is held back at Set and named |
| A running timer | It keeps running, and its habit isn't planned again |
| Meru closes while saving | The database step is whole or not there. Reopening shows what is stored |
| No calendar connected | Planning works with habits, tasks and your hours, and says nothing about meetings |
| A very full day | “No room left today”, and what is waiting |
| Nothing to plan | “Nothing is waiting for a time”, Add something or leave it free |
| Large text, 24-hour clock, dark, TalkBack | Drawn in large text and 24-hour. Everything reachable by dragging also works by tapping |

## What it proves

| ID | How |
|---|---|
| PLN-R01, R12 | Today, tomorrow and any other day. Phase A's states are all drawn |
| PLN-R02, E05 | “Working out the free time”, and a calendar that couldn't be read |
| PLN-R03, E01, E02, E04 | The free time rules and the evening example |
| PLN-R04, E08 | “What goes in, and where”. Sharing a goal over a week is phase B |
| PLN-R05, E06 | The reason on each thing, no length and no room |
| PLN-R06, R07, E10 | “Changing the draft” and the check before saving. By voice in phase C |
| PLN-R08, E13, E17 | “Afterwards” and “What is saved” |
| PLN-R09, E11, E12 | “Setting it” and Undo |
| PLN-E03 | Midnight, clock changes and time zones |

## Settled while building

Small things the drawings left open, or that looked wrong once they were on a screen.

- The reason on a habit says “Around when you usually **start**”. The drawing said “go”, which only fits a walk.
- Adding something moves nothing else while there is still a gap for it. Only when there isn't, Meru's own picks make room.
- An event that is marked free is shown but not filled in, like in Calendar, because it takes up no time.
- Of two things at the same time, the one that has to move comes second, under the one it meets.
- On another day's page a due date is named, “due Wednesday”, because “tomorrow” could be read from that day.
- On Today, a planned thing that a meeting lands on says “45 min · overlaps a busy time”, so the line stays short.
- Something put over a meeting on purpose is settled for that day, and no card asks about it again.
- A plan that can't be undone says so: “The plan is still set”.

## Choices (all approved)

1. **What goes in by itself.** Pick: late tasks, those due in the next 7 days, high-priority ones, and time habits still open that day. Everything else waits under “Add something”. Otherwise a free Saturday would fill up with every old idea.
2. **One reminder switch for the whole plan.** Pick: on at first, and Meru remembers what you choose. It rings when each thing starts.
3. **Calendar still shows gaps inside work hours.** Pick: yes, only planning uses your hours. You may want to put something between two meetings yourself.

## Risks

1. **A planned time beside a due date is new everywhere a task is shown.** That is the largest part of the build, so it comes first, with its tests, before any new screen.
2. **The order and the three-quarters rule are a first guess at what helps.** They sit in one place and are easy to change after real use.
3. **A draft is only as good as the lengths.** Meru asks once per task and never guesses.
