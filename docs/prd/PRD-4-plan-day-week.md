# PRD 4 · Plan my day and week

**Changed on 23 Dec 2026: planning is something you ask Meru Live to do, not a page. [How it works](PRD-4B-ask-meru-to-plan-design.md) replaces the screens of [phase A](PRD-4A-plan-a-day-design.md) and the drawn week. Built and checked with made-up data. The real Gemini is still to be tried (P12) · Builds on [Voice](PRD-1-voice-brain.md), [One calendar](PRD-2-one-calendar.md) and [Feeds](PRD-3-calendar-feeds.md), all merged**

[Roadmap](ROADMAP.md) · [Coverage](TRACE.md)

## The outcome

“I work from 09:30 to 18:30 and want to finish by 23:30. Help me find time to make progress on a goal, keep my habits and leave space for the rest of my evening. If a meeting runs late, show me what can move.”

Meru shows a draft of your day or week: what fits, when, and what doesn't fit. You change it by hand or by voice. Nothing is saved until you say so, and Undo takes it all back.

**It works when** nothing lands on a meeting or on work, nothing changes without your yes, done and planned time are never counted twice, everything left out is named with a reason, and what you accepted is exactly what the calendar shows.

**Not in this:** planning while you're away, changing meetings, writing plans to Google (a “Busy” block for focus is a separate decision for later), ticking a habit because it was planned, a separate goals feature, travel times.

## What Meru can do today

Checked in the code on 22 Dec 2026. The first draft of this PRD was written before PRD 2 and 3, and much of what it asked for now exists.

| Piece | Today | What's missing |
|---|---|---|
| Free time | Day shows free gaps between habits, tasks and events. It hides them if any calendar couldn't be read | It doesn't know your work hours. Only today's screen uses it |
| Plan tomorrow | “Shape Thursday”: that day's habits in time order, with meetings around them. Drag, change a time, a warning when something runs into a meeting, Set or Repeat | Only things that already have a time. Tasks without a time and any-time habits aren't there. No week, and it isn't for today |
| A habit's time for one day | Exists. The habit's usual plan stays as it is | A habit that normally has no time gets no reminder at its one-day time. A shorter session can't have its own length |
| A task's time | One date does two jobs: when it's due and when you'll do it | Giving a time to a task that's due Friday would erase Friday |
| A weekly goal | A time habit can already be “45 minutes, 4 times a week”. Meru adds up the week whatever way it was split | Nothing spreads the rest over the days left |
| Voice | Knows today's habits and tasks. Finds events when asked | It can't see free time or make a plan. The text it is given has almost no room left (limit 15,000 characters) |

## Three ways to build it

| | How it works | Good | Not so good |
|---|---|---|---|
| **1. Meru makes the plan, voice changes it** (approved) | Meru works out free time and places things by fixed rules. What you say (“finish by 11”, “move guitar to Thursday”, “a lighter day”) changes the same draft | Works without voice, a key or the internet. The same day gives the same plan, so it can be tested. Every reason is true. Gemini gets very little | Rules are plainer than a conversation. A vague wish needs voice |
| 2. Gemini fills the free time | Meru sends the free gaps and everything that could go in them. Gemini picks, Meru checks | Better with vague wishes | No plan without a key. Different every time. More of your day goes to Google. Its reasons can't be checked |
| 3. Only make Plan tomorrow richer | Add free time and a list of things without a time. You place each one | Smallest | You do the planning. Doesn't spread a goal over a week |

With 1, Gemini never decides whether something fits. It only turns your words into a change, and Meru checks the change like a tap.

## How it works

**What Meru plans around, always:** work hours, events that take up your time, tasks and habits that already have a time, a running timer, anything you pinned, and any stretch you keep free, like the half hour before bed. An all-day event that takes up your time blocks the day, as now. An invitation you declined doesn't count. If a calendar couldn't be read, Meru says so and makes no claim about free time.

**What it can place**
- Tasks: late first, then due soonest, then by priority. A task needs a length. If it has none, Meru asks with one tap (15, 30, 45 min, 1 h) and never guesses.
- Time habits planned for that day, or with minutes left this week.
- Check-off habits only when you add them. Counts, like glasses of water, never.

**Where it puts them:** a habit goes near the time you usually start it, if that's free. Everything else goes in the first gap where it fits whole. Nothing is shortened or split unless you do it. What doesn't fit is listed with the reason: “Needs 2 h. The longest gap is 1 h 30 m.”

**The draft** is only on the screen. Planned and saved things look different without relying on colour. You can drag, pin, shorten, skip or add, and “Plan the rest again” moves only what isn't pinned. Leaving throws it away.

**Set the plan** checks again first. If a meeting arrived meanwhile, only the things it hits are held back and shown. The rest is saved in one go, with one Undo that leaves alone anything you changed since.

**What is saved:** a habit gets a time for that day only, a task gets a planned time, and its due date doesn't move. Nothing is ticked, logged or sent to Google.

**When the day changes,** Meru shows what no longer fits and offers to plan the rest of the day again. It never moves things by itself.

**A week** is Monday to Sunday, as in Calendar (settled by the owner on 23 Dec 2026). Opened midweek, the days that are left get planned. Each day shows how full it is. A goal shows done, planned and still to place. Changing Thursday leaves the other days alone.

**By voice:** “plan my evening”, “move the second one”, “why there?”, “skip the walk”, “set it”. It works on the same draft, on screen if Meru is open. A yes counts only for the plan as it was last shown or read out.

**What Gemini gets, and when:** only during a session, and only when you ask to plan: your own habits, tasks and their times in the draft. Meetings are “busy”, never by name. If voice isn't allowed in your calendar, it gets no free or busy times at all, and Meru says “that time isn't free” without saying why.

## Worked examples

### Today

It is 18:30, work has just ended, and the evening ends at 23:30. The hours are an example, never a default.

| Time | Source or proposal | Minutes | Effect |
|---|---|---|---|
| 18:30–19:00 | Time you keep free after work | 30 | Not used |
| 19:00–19:45 | Existing timed dinner task | 45 | Already reserved |
| 19:45–20:30 | Proposed goal session | 45 | A time habit with minutes left this week |
| 20:30–20:45 | Break | 15 | Left open |
| 20:45–21:30 | Busy event on a private Google calendar | 45 | Fixed. No title needed |
| 21:30–22:00 | Proposed walk, a habit | 30 | A time for today only. Not ticked, and its usual plan stays |
| 22:00–22:15 | Break | 15 | Left open |
| 22:15–22:45 | Proposed preparation, a task without a time | 30 | Gets a planned time. Its due date stays |
| 22:45–23:00 | Break | 15 | Left open |
| 23:00–23:30 | Time you keep free before bed | 30 | Not used |

The evening is 300 minutes. What is already there and what you keep free take 150. The two free gaps are 19:45–20:45 and 21:30–23:00, 60 + 90 minutes. The suggestions use 105 and leave 45 open. Two hours in one piece can’t fit. Meru offers a shorter session, another day or leaving it out, and never moves the end of the evening by itself.

If the meeting moves to 20:15–21:30 during review, the 45-minute session no longer fits where shown. Keep the unchanged selections, explain the conflict and ask before moving or shortening anything.

### This week

A 180-minute goal has 45 minutes done. Two planned 30-minute sessions cover 60 more. Show **135 minutes still to do** and **75 minutes still to schedule**. A 45-minute Tuesday block and a 30-minute Thursday block fill the gap. They don’t change what is done. If Thursday disappears, show 30 minutes unplaced and offer alternatives. The goal here is a time habit: 45 minutes, 4 times a week. A session counts once.

## Phases

**A · Plan a day in Meru.** Plan tomorrow grows into planning any day, today's remaining hours included. Work hours, free time, things without a time, the draft, Set and Undo, and “plan the rest again” when a meeting moves. Needs new screens. Changes Meru's database for planned times.

**B · A week and its goals.** The days of the week, how full each is, a weekly amount spread over the days left, moving things between days. New screens.

**C · By voice.** The same draft by talking, in Meru and in the separate app. Cards in the voice panel. Trims the voice text to make room, and updates the [privacy page](../PRIVACY.md).

Each phase is drawn, approved, built and merged on its own. Nothing goes to Play until the roadmap is done.

## Requirements

| ID | Priority | Status | Phase | Acceptance |
|---|---|---|---|---|
| PLN-R01 | P0 | Tested | A, B | Plan a chosen day or a week, Monday to Sunday. Ask only for what changes the answer. No built-in personal hours. |
| PLN-R02 | P0 | Tested | A | Use every shown calendar for the whole range, on the phone. Say when one couldn't be read. “Busy” stays “Busy”. |
| PLN-R03 | P0 | Tested | A | Free time comes from everything that takes up time, work hours and the breaks between. No suggestion ever breaks one of these. |
| PLN-R04 | P0 | Tested | A, B | Suggest tasks, habits and sessions toward a weekly amount, sized to what's left. Done, planned and still to place are separate. |
| PLN-R05 | P0 | Tested | A, B | Say and show the suggestion, a reason for each place, free time, clashes and what didn't fit. Pinned and existing things stay. |
| PLN-R06 | P0 | Tested | A, C | Add, move, shorten, remove, skip and plan again, by voice. A changed draft needs a new yes. |
| PLN-R07 | P0 | Tested | A, C | Nothing is saved before a clear yes to this exact draft. Meru checks again right before saving. |
| PLN-R08 | P0 | Tested | A | Save only what was accepted. Due dates, usual habit times, reminders and history stay. Planning never counts as doing, and never writes to Google. |
| PLN-R09 | P0 | Tested | A, C | Say what was saved and what wasn't, from what's really stored. One Undo. Trying again never saves twice. |
| PLN-R10 | P0 | Tested | C | Gemini gets only what the section above lists. Without voice you give things a time by hand in Calendar. |
| PLN-R11 | P0 | Tested | B | A week is Monday to Sunday. Meru says what goes where, and what has no room. Changing one day keeps the others. |
| PLN-R12 | P0 | Built | A, B, C | The voice card shows every state: day, week, nothing to plan, too full, a calendar missing, out of date, partly saved. Planned and saved are told apart without colour. |

## Edge cases

| ID | Status | Case and what should happen |
|---|---|---|
| PLN-E01 | Tested | The 18:30–23:30 example: 150 free minutes, 45 left after the suggestions. Two hours in one piece is refused, with the reason. |
| PLN-E02 | Tested | Events that overlap work and each other, or touch end to start. Time is taken away once. |
| PLN-E03 | Tested | Starting late, work past midnight, clocks going forward or back, travel, a changed clock before saving. Never a time that has passed or doesn't exist. |
| PLN-E04 | Tested | All-day busy, private meeting, tentative, declined, marked free, cancelled. Only what takes up time blocks it. |
| PLN-E05 | Tested | A very full day, an event running overnight, a calendar that isn't syncing. All events count, or Meru says it can't tell. |
| PLN-E06 | Tested | No length, a deadline that can't be met, a week with no room. Ask or list it. Never shorten or split silently. |
| PLN-E07 | Tested | The week example: 135 minutes to do, 75 to place, and what is left when a day goes. |
| PLN-E08 | Tested | A habit that's done, paused, resting, not due that day, or already at its weekly amount isn't suggested. A running timer is left alone. |
| PLN-E09 | Tested | “Move that one” with several, a correction, a no, an unclear answer, an old yes, or an instruction inside a meeting's name. Ask or stop. Nothing changes. |
| PLN-E10 | Tested | A meeting arrives, a task is edited or calendar access goes away while a draft is open. Hold back what it hits, keep the rest. |
| PLN-E11 | Tested | Meru closes while saving, a lost answer, a second yes, storage fails. All of it is saved or none of it, and never twice. |
| PLN-E12 | Tested | Undo after you changed one item by hand. That one stays. Reminders move or go once. |
| PLN-E13 | Tested | Taking a task out of the draft never deletes it or changes its due date. |
| PLN-E14 | Tested | Voice's calendar switch is off, or a calendar is hidden during planning. No name, free time or busy time reaches Gemini. |
| PLN-E15 | Building | Asked to block the time for coworkers. Meru says a plan stays in Meru, and offers to add an event the normal way. |
| PLN-E16 | Tested | A week across a month or year, started midweek, with one day changed. Seven right dates, everything else kept. |
| PLN-E17 | Tested | A planned time passes and the task isn't done. It goes back to “no time yet” and isn't called overdue before its due date. |

## Choices

All six were approved as picked on 22 Dec 2026.

- **Q1 · Roadmap 5.** Who makes the plan? **Pick: Meru, and voice changes it** (way 1).
- **Q2.** When Meru plans a task, what happens to its due date? **Pick: it stays. A planned time is kept beside it.** A task due Friday can be planned for Tuesday, and missing Tuesday doesn't turn it red. This is the biggest change in phase A, because 26 files read a task's date today. The alternative, moving the due date, is smaller but loses your deadline.
- **Q3.** What is a “goal”? **Pick: a time habit with a weekly amount, which Meru already has.** No new kind of thing to manage. A big one-time task gets one block. If it doesn't fit, Meru says so and you decide.
- **Q4.** Should Meru remember your work hours? **Pick: yes, on this phone.** The first time you plan, it asks for work days, start and end, filled in from “Work ends” and “Bedtime” in Your day. The first draft of this PRD said to ask every time, which would be a chore.
- **Q5.** How full may a plan be? **Pick: leave at least a quarter of the free time open, with 15 minutes after each thing Meru places.** You can add more by hand.
- **Q6.** When a meeting lands on something you planned, how do you find out? **Pick: on Today and in Calendar, with “Find another time”. No notification.** Meru already sends reminders, and one more kind should be asked for, not assumed.

## Status log

- 21 Dec 2026 — Draft. Nothing verified.
- 22 Dec 2026 — Planning started on the owner's request. Today's code was read, the draft was rewritten around what now exists, three ways were compared and six questions got a pick. PLN-E17 was added. Nothing is approved, drawn or built.
- 22 Dec 2026 — The owner approved way 1 and all six picks.
- 22 Dec 2026 — [Phase A](PRD-4A-plan-a-day-design.md) is designed and drawn: 25 screens, light and dark, with three choices. The owner approved the screens and all three. The build has started.
- 22 Dec 2026 — Phase A built and checked. Meru drafts the rest of today, tomorrow or any day around your hours, your calendars and what already has a time, with a reason for each thing and for what has no room. You change it by hand, set it in one step and can undo it. A task keeps its due date, and a meeting that lands on a planned thing shows on Today and in Calendar.

  All tests ran once: 1,165 in the app, 2 failed, both in the tests themselves. One expected the old database version, and one met a database another test had closed. Both were fixed and passed. Lint has nothing new in the added files. Every drawing was compared on a throwaway emulator with made-up things, the main ones also in dark, large text and with a 24-hour clock, and a planned reminder rang on time there. That look found small things, all fixed and listed in the [design page](PRD-4A-plan-a-day-design.md#settled-while-building).

  The whole change was reviewed by its author only. Still open for a real phone: P11 in the [roadmap](ROADMAP.md).
- 22 Dec 2026 — Phase B is designed and drawn: 26 screens, light and dark, with choices for the owner. The owner then made it simpler: the plan is their week, Monday to Sunday, not seven days from today. Designing it turned up five mistakes in phase A, found by reading the code. They get fixed first, each with a failing test. Nothing is approved or built.
- 23 Dec 2026 — The owner changed the direction: “I do not want a new page saying plan my week… That's why we have an agent.” Planning is now one ability of Meru Live. Ask it to plan a day or a week, ask when you're free, have things moved around, and say yes. The drawn week was dropped before any of it was built. Phase A's rules stayed and its page was removed, with “Plan tomorrow” from the published app. Numbers on how a day or week went are set aside for now.
- 23 Dec 2026 — Built. One tool, worked out in Meru, for the built-in voice and the separate app alike. Phase A's five mistakes were fixed first, each with a failing test. Today has one row that asks Meru to plan, once voice is set up. The evening reminder asks it to plan tomorrow, or opens Calendar without voice. A meeting on something planned offers “Find another time” for that one thing. Your hours and the reminder switch are in Settings → Your day.
- 23 Dec 2026 — Checked. A fresh review found 19 mistakes, mostly in sentences that ask for two things at once, and in how times are heard. Two more looks, each only at the newest fixes, found 15 and then 6. All were fixed, each with a test that failed first. What was left came from guessing whether “evening” belonged to a thing, so Meru doesn't guess any more: when a sentence can be read two ways, Gemini has to say which. All tests then ran: 1,232 in the app and 443 in Live, none failed, 1 skipped. Lint has nothing new. On a throwaway emulator with made-up things and a stand-in for Gemini, before those last two looks: a day, a week, a change, counting the calendar, yes, Undo, “Find another time”, the evening reminder and Your hours, with a look in dark and in large text. Known: for calendar events, a time with “evening” further off in the sentence isn't checked against it. Still open: the real Gemini and a real phone, P11 and P12 in the [roadmap](ROADMAP.md).
- 23 Dec 2026 — Tried on a real phone with the real Gemini and made-up things. It planned today and a week, said when there was free time, moved things, and took a yes, a no and Undo. A reminder rang at a planned time. What went wrong, each fixed with a test:
  - “Looks good, set it” wasn't taken as a yes, and “No, leave it” wasn't taken as a no.
  - Leaving one thing out was taken as a no to the whole plan, and then the same refused step was tried 23 times. Now Meru asks after the third.
  - “A quarter to ten” in the evening was heard as the morning.
  - A week was read aloud for 34 seconds. Now only the first day is, and the rest is on the screen.
  - “When am I free tonight?” went to the wrong tool.
  - Giving a task a time added a second task with the same name, or moved its due date.
- 23 Dec 2026 — Those fixes were reviewed twice, and the reviews found nine mistakes and then eight more in the fixes for them. All were fixed, each with a test that failed first. Among them: a yes to “do you mean tonight?” could set the whole plan, “Not today, thanks” could be refused, and one reminder at two times was added once. The last fixes were checked by tests, not by another review and not on the phone. A time that is only still to come tonight is now simply read as tonight and said back. All tests then ran: 1,249 in the app and 446 in Live, none failed, 1 skipped.
