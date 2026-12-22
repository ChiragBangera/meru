# PRD 4 · Phase B design: plan a week and its goals

**Waiting for the owner's approval.** Nothing on this page is built. On 23 Dec 2026 the owner settled one thing: the plan is simply their week, Monday to Sunday.

[PRD 4](PRD-4-plan-day-week.md) holds the requirements. [Phase A](PRD-4A-plan-a-day-design.md) plans one day and is built. This page adds the week, and changes phase A only where it says so.

## In short

- **One page, “Plan my week”.** It is the week Calendar shows, Monday to Sunday. It answers three things in order: does it all fit, how are my goals, what happens on each day.
- **Meru picks the day with one new rule. Phase A picks the time.** So a day looks the same whether you plan it alone or in a week.
- **One draft, one “Set the plan”, one Undo,** for the whole week.
- **Changing one day leaves the others alone.** Something you move touches only the day it leaves and the day it goes to.
- **No new settings, no new kind of goal, no new notification, no change to the database.** A goal is a time habit with an amount for the week or month.

## What was found out

Read in the code on 22 Dec 2026, at `504b613`.

| Today | What it means for this |
|---|---|
| Goals count from Monday to Sunday, except on Effort, which looks at the last 7 days | A plan from Monday to Sunday holds exactly one goal week |
| A habit has one planned time a day | One session a day for each goal |
| Picking only a day for a task fills in 6:00 pm | 6:00 pm says little about when you want to do it (choice 2) |
| A streak counts days that reached the daily amount, or its minimum for a bad day, not minutes | A week can reach its 180 minutes and still show missed days (choice 3) |
| Today and the widgets can hide a weekly goal's session, and call it done by the week's minutes | A session set for today has to be shown, with its own length |
| Reminders for habits are made fresh each day | Sessions days ahead need no new kind of reminder |

### Mistakes in phase A, to put right first

Found while designing this, by reading the code. They are in the main branch and not on Google Play. The week's sums stand on the same lines, so each one gets a failing test and a fix before anything new.

| Mistake | What you would see |
|---|---|
| An all-day event that arrives while a draft is open isn't noticed, and neither is one that lands on a day already set | Only the line under the title changes. No card appears, and the plan is saved on a day that is taken |
| The weekly amount looks only at sessions *before* the planned day | With a session set for Sunday, planning Wednesday can suggest more than you need |
| A session already set isn't read once the week's amount is covered, or once you've done part of it today | It is missing from the page, and its time counts as free |
| A second session added in Calendar isn't read. For a monthly goal, neither is the first | Its time counts as free, and its minutes as still to do |
| The 15 minutes after each thing are kept only within one draft | A suggestion can start right after something set earlier |

A second session counts as still to do until you start one at or after its time that day. For a monthly goal, Calendar's Add saves the first session of a day as that day's time, as it does for weekly ones.

## Where it starts

- **Calendar, Week:** the “Plan” button that Day already has. It plans the week you are looking at. Past weeks don't have it.
- **This week, opened midweek,** plans the days that are left. Days that are over stay in the strip, dim.
- **On Sunday** only today is left, so “Plan next week” stands under it. It opens the next week, and what wasn't set for today isn't kept.
- **A day's page, under “No room”:** “Another day” opens that day's week with its draft kept, and scrolls to where the thing went. If the day is a Sunday, it opens the week after.

No new button on Today. The first time, “When do you work?” is asked here too. With less than 15 minutes left today, the plan starts tomorrow. On a Sunday that is next week.

## The page

1. **Title and dates.** “Plan my week”, “21 to 27 December, from today”. The week after is “Plan next week”, a later one “Plan 4 to 10 January”.
2. **The week as a strip, Monday to Sunday.** Each day that is left has a small bar of its free time: solid is already set, dashed is suggested, empty is open, hatched means no free time. The time under each bar is what stays open. It stays on screen while you scroll, and a tap scrolls to that day. TalkBack says it in full: “Tuesday 22, today. 45 minutes open of 2 hours 30. 1 hour 45 suggested.”
3. **Does it fit?** “Everything fits”, “30 min of Guitar practice has no place yet”, “3 things have no place”, or “Everything has its time” when all is set. If everything else fits, it adds “1 task needs a length”.
4. **Goals this week, until Sunday.** Not there without a goal.
5. **The days.** Each says how much is open, and opens that day. Only things that can go to another day are rows. Habits that belong to that day share one line: “Also Evening walk 9:30 pm”. From three on it says “Also 3 habits, 7:30–10:30 pm”.
6. **The rest is phase A's:** reminders, “How long will these take?”, no room, Add something, “Set the plan”. The switch for a day off is only on a single day's page. After “Plan without it”, “Personal isn't counted” stands under the dates.

## Goals in words and numbers

Each goal has what is done, a bar, and one sentence that adds up.

| When | It says |
|---|---|
| Before a draft | 45 of 180 min · 135 still to do: 60 already set, 75 still to place |
| With the draft | 135 still to do: 60 already set, 75 suggested |
| Thursday's session is gone | 135 still to do: 60 already set, 45 suggested. **30 still to place** |
| Set | 135 still to do, all already set |
| Reached | 180 of 180 min done this week |
| By the month | 180 of 300 min in December · 120 still to do by 31 December |
| A month that goes on after these days | 90 of 300 min in December · 60 suggested, 150 left for later |
| A set session was moved | 135 still to do: 30 already set, 105 suggested |

- “Done” is only what you did. A plan never counts as doing. Each session counts once.
- “This week” always means Monday to Sunday.
- Minutes left for days that aren't on the page are never called “to place”.

A weekly goal gets everything it still needs until Sunday.

**Months** don't end with the week. A month that ends in it gets everything it still needs. A new one gets an even share, to the nearest whole session, and a line “January starts” stands before it. A month that goes on gets an even share of what is left, by the days left in it. The rest is named as left for later, never as missing.

## Which day

Meru places things one after another. First what a meeting landed on, then what you added yourself. Then the rest by its last possible day, soonest first:

- late tasks, and tasks due within the week or the Monday after;
- habits that belong to a day, on that day only;
- goals, whose last day is Sunday or the end of the month.

On the same last day: tasks, then daily habits, then goals. High-priority tasks without a date come last.

Then **one rule: the first day that stays at most half full. If there is none, the first day it fits at all.** “Fits” is phase A's rule: a whole gap, 15 minutes between it and other things Meru placed or set, and never more than three quarters of the day. Before a meeting no 15 minutes are kept.

- **A goal's sessions are spread.** The days that can take one are split into as many groups as there are sessions, in date order, the earlier groups taking the extra day. Each group gets one by the same rule. Never two on a day.
- **Sessions are the habit's own length,** and the last one is what is left. Less than 15 minutes is added to the last one, and the page says so.
- **A task goes before the day it's due.** The due day itself is used only when nothing earlier fits.
- **The same week always gives the same plan.**

What this does, worked out with a script on made-up weeks:

| Case | Result |
|---|---|
| 25 late tasks of 30 minutes | 4 on each evening from Tuesday to Friday, 9 on Saturday. Every day that is left can still take a 45-minute session |
| 8 tasks of 45 minutes due next Monday | 2 on each evening from Tuesday to Friday, a free weekend |
| Four goals of 3 × 45 minutes | 90 minutes each evening from Tuesday to Friday, 180 on Saturday |
| On a Sunday, with 135 minutes left | 45 on Sunday, 90 still to place |
| A whole week from Monday: goals of 180 and 90 minutes, 10 tasks of 30 | Every goal fits, spread over all seven days. The tasks are done by Thursday |

## Changing it

- **Tap** something for phase A's sheet. Beside its time is now its day. That opens “Which day?”: the days left in the week, each with the time it would get and what stays open. A day that can't take it says why.
- **Drag** something onto a day in the strip. While you drag, each day shows its time, or why it can't. The lifted card says “After it's due” when that is so. Dropped anywhere else, it goes back.
- **TalkBack:** “Move a day earlier”, “Move a day later”, “Choose a day”. Earlier and later go to the next day that can take it, and TalkBack says the new day and time.
- What you move gets the lock and “You put it here”. Nothing else moves, on any day.
- **Everything stays inside the week.** Something for the week after is planned there.
- **Something already set** can move too. It shows the old day struck through, with “Put it back”. The same shows, with the reason and without a lock, when Meru finds a new day for something a meeting landed on.
- **“Leave it out”** for a goal's session leaves those minutes open. The goal says so and offers the next best day.
- **A day** opens phase A's page for it, on the same draft. It only knows what the week gave that day. “Add something” can bring a thing over from another day, which moves it. “Repeat” isn't there. “Done”, the X and Back all return to the week with everything kept.
- **“Plan the rest again”** appears after you change something, and moves only suggestions without a lock. What is already set stays.
- **Leaving the week** throws the draft away. If Android closed Meru, you get the week with a fresh draft, never a day on its own.

**A meeting lands on a day while you look:** a card names it, and “Find another time” moves only what it hit.

## Setting it

As in phase A, for all days at once: read everything again, save what still fits in one step, name what is held back with its day, and answer from what was really stored.

- “The plan is set · 9 things have a time, Tuesday to Sunday”, and Calendar opens in Week, wherever you started.
- Something moved from one day to another is one change. If the new place is held back, the old one stays. Undo takes back both halves or neither.
- A session you no longer need, because you did the minutes meanwhile, is held back.
- Undo leaves alone what you changed since: “8 of 9 undone. Pack for the trip stays.”

**Afterwards,** phase A's clash card also shows in Calendar's Week, with the day in it. Otherwise a meeting on Friday would stay unseen until Friday. The earliest clash is named first. “Find another time” opens that week with only what was hit moved. The card in Day gets the same words.

A goal's session set for a day gets a block with its time in Calendar's Week, like a task. Today every habit is only a dot there. Habits that belong to a day stay dots, and Month stays as it is.

**On Today and in the widgets,** a session set for today is always shown until it is done. Its own length is used for the words, the timer and “done”.

## Where the code goes

| Part | Change |
|---|---|
| `GoalSum` (new) | One place that adds up a goal: done, set, still to do, to place. The day page uses it too. Plain Kotlin |
| `PlanWeek` (new) | One of phase A's drafts for each day left in the week and the rule for the day. Plain Kotlin, no Android, no clock of its own |
| `PlanDraft` | Four additions: “can you take this too?”, 15 minutes kept clear of things set earlier, where a moved thing came from (day and time), and a set thing that leaves this day |
| `SetPlan` | Everything is known by thing *and* day, also when leaving out and when answering after saving |
| `PlanThings` | The five fixes, and one list of tasks shared by the days |
| `PlanDesk` | One read of the calendars and one of the tables for the whole week, away from the screen's thread |
| `Repository` | `setPlan` takes several days and moves, still one step. Undo treats a move as one |
| `PlanWeekScreen` (new), “Which day?” (new) | The page and its sheet |
| `PlanDay`, `PlanDayScreen` | A day inside the week, on the week's draft |
| `TodayModel`, `MeruSource` | A session set for today is shown, with its own length |
| `CalendarScreen`, `CalendarModel` | “Plan”, the clash card and blocks for goal sessions in Week. Calendar can be opened in Week |
| `PlanScore`, and where Habits, Today, the widget and Add say “2 of 4” | Choice 3 only |

The database stays at version 27, and backups at 14. Voice gets nothing from this, as in phase A.

**Speed:** a week has to be worked out in under 300 ms on the owner's phone with 200 tasks, 30 habits and 100 events. Not measured yet, so it is checked early in the build.

## Hard cases

| Case | Outcome |
|---|---|
| The PRD's example, with the two set sessions on Saturday and Sunday | 135 to do, 75 to place. Tuesday 45, Thursday 30. Without Thursday 30 is left, and done stays 45. The sums hold for all 15 pairs of days those two could be on |
| Opened midweek, or a week across a month or a year | The days left until Sunday, by the calendar. A monthly goal splits at the month's end |
| The clocks change in the week | Each day has its real length |
| An all-day event takes up a day | No free time, and the page names it. A habit that belongs to that day has no place and is named there |
| A deadline that can't be met | “Due today and needs 2 h in one go. The longest gap today is 1 h 30 m.” Meru never puts it after its due date by itself |
| No room in the week | Listed with its reason. Meru never shortens or splits it by itself |
| A calendar couldn't be read | No draft for any day until “Try again” or “Plan without it” |
| No goals, or nothing to plan | No goals part, or “Nothing is waiting for a time” |
| Opened again when all is set | “Everything has its time”, with Add something and Close |
| Three habits every day | One line a day that opens the day |
| A late task | Phase A's words and its red, as on Tasks |
| The page stays open past midnight | The day that ended closes. The others stay. After Sunday the page closes |
| A task is due at a time you chose | It stays there and takes up its time (choice 2) |
| Paused or resting | Those days don't count for that goal |
| Large text, 24-hour clock, dark, TalkBack | Large text is drawn for the page and “Which day?”. While dragging, times use Calendar's short form, “10p”. Everything you can drag you can also tap |

## What it proves

| ID | How |
|---|---|
| PLN-R11, E07, E16 | The page, “Goals in words and numbers”, and tests with the PRD's numbers |
| PLN-R01 | The owner's Monday to Sunday week, this one or any later one. That replaces “seven days from any day” |
| PLN-R04 | Sessions toward a weekly amount, with done, set and still to place apart |
| PLN-R05, E06 | A reason on each thing, no length, no room, and a deadline that can't be met |
| PLN-R07, R09 | One check, one step and one Undo for all days |
| PLN-R12 | Every state is drawn. Set and suggested differ by the dashed edge, not only by colour |

## Choices for the owner

1. **Which day does something go on?** Pick: the first day that stays at most half full. Things get done early, evenings keep room, and a free Saturday isn't filled first. Goals come before tasks that are due after Sunday, which differs a little from the order you approved for one day.
2. **Is 6:00 pm a time you chose?** Pick: no. A task due at exactly 6:00 pm can be planned for earlier. Any other time stays where it is. This would hold for planning one day too, where today a task due on a later day can be planned earlier whatever its time. If you did mean 6:00 pm, you'll see the suggestion before anything is saved, and the due date never moves.
3. **Does a week that reached its minutes have missed days?** Pick: no. For a habit without a minimum, 45 + 45 + 30 + 30 + 30 is all 180 minutes, but only two days reached 45, so your streak ends on Sunday. This only forgives. Some old streaks, strengths and on-plan shares may go up. Habits, Today and the widget would then say the week is done too.

## How it was checked

The rules ran once in a small script on made-up weeks. Then three reviewers (separate AI agents) checked the numbers, the fit with the code and the screens. What they found is worked into this page and the drawings. The change to a Monday to Sunday week came after that. The script ran again for it, and the author checked the drawings. Nothing has run in the app.

## Risks

1. **The half-full rule is a first guess.** It has been tried in a script with made-up weeks, not with a real one. It sits in one place and is easy to change.
2. **On a free day the first gap is right after Waking up.** So a task can land at 8 am on a Saturday. That is phase A's rule, and a week shows it more often.
3. **A whole week at once is more to read and work out.** That is why speed is checked early.
