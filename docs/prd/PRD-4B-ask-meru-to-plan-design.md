# PRD 4 · Phase B design: ask Meru to plan

**Being built.** On 23 Dec 2026 the owner asked for this ability to be planned thoroughly and built. Three reviews against the code, the owner's words and the safety rules changed this page before anything was written.

On 23 Dec 2026 the owner said what planning is for: you ask Meru, and Meru does it. It looks at your day or week, says where you are free and what fits there, and moves things when you ask. There is no page to plan on, because planning by hand is too much work. This replaces the week page that was drawn on 22 Dec, and takes in what was going to be phase C, planning by voice.

[PRD 4](PRD-4-plan-day-week.md) holds the requirements. [Phase A](PRD-4A-plan-a-day-design.md) is built.

## In short

- **You talk, Meru plans.** “Plan my day”, “plan my week”, “when am I free on Thursday?”, “move guitar to tomorrow evening”.
- **No planning page.** You add tasks and habits as always. What you plan shows up in Today and Calendar.
- **Meru works out the free time and what fits.** Phase A's rules do that on the phone. Gemini turns your words into a request and says the answer.
- **A suggestion is only a suggestion.** Nothing is saved until you say yes. When you ask for one clear move, that is the yes.
- **One Undo** for everything a yes saved.

## How it sounds

It is Tuesday, 6:30 pm. Dinner is at 7, you're busy from 8:45 to 9:30, and you keep the last half hour before 11:30 free. All of it is made up.

> **You:** Plan the rest of my day.
> **Meru:** You're free from 7:45 to 8:45, and from 9:30 to 11. Guitar fits at 7:45 for 45 minutes, and packing at 9:30 for 30. Shall I set that?
> **You:** Packing first.
> **Meru:** Packing at 7:45, guitar at 9:30. Okay?
> **You:** Yes.

> **You:** When am I free on Thursday?
> **Meru:** From 7 to 11 in the evening.

> **You:** Move guitar to tomorrow evening.
> **Meru:** *(moves it, and the card says “Guitar · tomorrow, 7 pm”, with Undo)*

> **You:** Swap guitar and packing.
> **Meru:** *(swaps them in one step, with one Undo)*

> **You:** I'm busy until 9. What now?
> **Meru:** Then guitar goes to 9:30. Okay?

“Plan my week” works the same way. With the card on your screen Meru says the main points. Without it, from the home screen widget, it reads out everything it would set.

## What is missing today

Read in the code on 23 Dec 2026.

| Today | What it means |
|---|---|
| Voice is told your habits and tasks, but not what is set for a day, when you're free, or what other days look like | It can't plan, or answer “when am I free?” |
| Asked to move a habit, voice changes its usual time for good | “Move guitar to 8 tonight” would change every day |
| Asked to move a task, voice changes its due date | “Do it on Thursday” would lose Friday's deadline |
| Phase A knows the free time, picks a place, checks again, saves in one step and can undo it | Voice can use all of that. Nothing connects the two yet |

## What Meru Live gets

One new action, **plan**, and Meru does the work behind it.

| Meru Live asks | Meru answers |
|---|---|
| When are they free | What has a time and what is open, for up to seven days. It never makes or replaces a suggestion |
| Suggest a day or a week | The same, with times for what is waiting, why, and what doesn't fit |
| Change: one or more things to another time or day, longer or shorter, left out; a stretch they're busy or want free | What was saved, or the new suggestion, or why not and where it would fit |
| Set it | What was really saved, and what was held back and why |
| Their hours, a day off, and whether to remind them | Saved on this phone |

**When something is saved**

- **Meru holds the suggestion, not Gemini.** Only a plain yes, in a later sentence than the one that made or changed it, sets it. “Yes, but guitar at 9” changes it and asks again. A yes can do nothing else while a suggestion is open. Since PRD 6 a spoken yes also has to match what Meru really said: the things and times it named, and how many others there are. If it doesn't, nothing is saved and Meru says the suggestion again. “Set it” on the card needs no check.
- **A clear move is saved at once.** “Move guitar to Thursday at 7” needs no yes. Several in one sentence, or a swap, are checked together against the day as it will be, saved in one step and undone with one Undo.
- **A move of something in the open suggestion** changes the suggestion. A move of anything else is saved, and the suggestion stays open.
- **A time that is taken or has passed** isn't saved. Meru says what is in the way and the nearest time that fits, and a yes puts it there anyway. If a suggested time passes before the yes, Meru offers new times first.
- **A suggestion ends** when it is set or refused, when the conversation ends, or after twelve hours. A second yes answers “already set” and changes nothing. Right after a yes, “but not the shelf” takes only that thing back out.
- **What they asked of a suggestion stays** in every later version: what is left out, times they chose, only so many things, days to skip. “Too much” asks for a lighter one and drops nothing.
- **“I finish at four today”** is for that day. The saved hours change only when they speak of every day.
- **A yes after a meeting arrived** sets what still fits and names what was held back.

**What a move means**

- **A task gets a time and keeps its due date.** Once a task has a planned time, its due date changes only when you talk about the deadline.
- **A habit with a weekly or monthly amount** can go to another day. Its old time goes away in the same step.
- **A habit that belongs to a day** gets another time on that day. Asked to put it on another day, Meru says it belongs to this one.
- **A habit's usual time** changes only when you say so, with words like “always” or “from now on”.
- **Events** move the way they do now, by asking for that event.

## How Meru picks times

The rules sit in one place, so the same week gives the same first suggestion. After that, what you say goes first.

- **Within a day,** phase A's rules: around work, meetings and what you keep free, 15 minutes between things, and at least a quarter of the free time left open.
- **Within a week,** Monday to Sunday, only the days that are left. Meru places late tasks and tasks due within the week or the Monday after, then what belongs to a day, then weekly goals. Each goes on the first day that stays at most half full, or else the first day it fits.
- **A weekly goal** is spread over the days left, once a day at most. “Guitar, 45 of 180 minutes done, 60 already set” leaves 75 to place. A plan never counts as done.
- **A monthly goal** that ends in the week gets all it still needs. Otherwise it gets an even share.
- **What doesn't fit is named,** with the reason. Meru never shortens or splits something by itself.
- **A task without a length:** Meru asks how long it takes, one question for all of them, and remembers it.
- **A task due at a time that day** stays there, unless you ask to move it.

## Your calendar

- **With voice's calendar switch on,** planning works with your events as “busy”. Their names are never sent for planning, as already approved for PRD 4. Asking what's on still gives names, as now.
- **With it off,** every step is worked out without reading a single event, so no answer can give one away. Meru says your calendar isn't counted, calls no time free, and offers the switch.
- **With no calendar shown in Meru,** there is nothing to leave out. Meru plans and says when you're free.
- **When a calendar can't be read,** Meru says which, and calls no time free.
- **Event names can't steer a plan.** They aren't in it, and only your own words set one.
- **The switch's page and [the privacy page](../PRIVACY.md)** say that asking to plan sends your hours, the times of what you planned, and when you're busy.

## On the screen

**The voice card as it is now** shows the suggestion: each time and thing, under its day for a week, with **Set it** and **Not now**. After that it says how many things have a time, with **Undo**. A long week scrolls. With talk back off Meru still answers when you ask it to plan. The widget and the notification say only “Plan set”.

**What goes away:**

| Goes | What takes its place |
|---|---|
| Phase A's “Plan Wednesday” page | Asking Meru. You can still drag things in Calendar |
| “Plan the rest of today” and “Plan tomorrow” on Today | One row that asks Meru to plan, only when voice is set up |
| The “Plan” button in Calendar | Nothing. The mic is already there |
| The evening reminder that opens the page | It asks Meru to plan tomorrow. Without voice it opens Calendar on tomorrow |
| “Plan the rest again” when a meeting lands on something | “Find another time”. One tap moves only that, with Undo |
| “Repeat today's plan” and the hint that a habit keeps starting later | Nothing on that page. Calendar still has the hint |

The page is removed last, once asking works.

**Your hours** are asked the first time you plan. They also get one row in Settings → Your day, with the reminder switch, so you can see and change them.

## What happened to the work so far

| Work | Now |
|---|---|
| Free time, choosing what goes in, checking, saving, Undo, planned times beside due dates, planned reminders, the meeting card | Stays. This is what voice uses |
| The rules for a week and the sums for goals | Stay, as above |
| Phase A's page and its sheets | Built, and taken out again in this phase |
| The drawings of the week page | Not used. None of it was built |

PRD 1, 2 and 3 are not affected.

## Mistakes in phase A

Found by reading the code on 22 Dec 2026, and fixed on 23 Dec, each with a test that failed first: an all-day event that arrives later, a session set later in the week, a set session whose week is covered, a second session, and the 15 minutes beside something set earlier.

## Where the code goes

| Part | Change |
|---|---|
| `plan/WeekDraft` (new) | A draft for several days, and the rule for which day. Plain Kotlin on top of `PlanDraft` |
| `voice/VoicePlan` (new) | Holds the suggestion, checks words and times, words the answer and the card |
| `PlanThings`, `PlanDesk` | Several days from one read, without events when voice may not see them, and stretches they're busy |
| `Repository` | Several days in one step, clearing the old day, with one Undo |
| `VoiceContract`, `VoiceActions` | The new action and its taps, for voice in Meru and for the separate app. An older Meru doesn't offer it |
| `ActionCatalogue`, `VoiceInstructions` | One tool and a few lines |
| `Tools`, `ActionEvidence`, `TurnResults`, `TalkBackRules`, `LiveSession` | A suggestion is an answer and setting it is a change. A yes, a no and a tap reach it. Logs keep only counts |

**Room for the new words:** what Gemini reads on every turn may be 15,000 characters, and it was at 14,953. Other text gets shorter first. An answer and its card stay below 8,000; a very full week is shortened with a count, never refused.

The database stays at version 27, and backups at 14.

## Hard cases

| Case | Outcome |
|---|---|
| “Yes” in the sentence that changed it, or to something Meru didn't suggest | Nothing is saved |
| “Move that one” with several | One question. Nothing changes until you answer |
| “Plan my week” on a Sunday | Today, and Meru offers next week. Any later day or week can be asked about |
| Nothing waits for a time, or no room | Meru says so, and what doesn't fit |
| The connection drops around the yes | It is saved once or not at all. Asking again tells you which |
| “Clear my evening” | What was set there gets new times as a suggestion |
| Asked to block the time for coworkers | A plan stays in Meru. Meru offers to add an event |
| Large text, 24-hour clock, TalkBack | The card follows them, as it does now |

## What it proves

| ID | How |
|---|---|
| PLN-R01, R04, R05, R11, E07, E16 | Day and week by asking, with the PRD's numbers |
| PLN-R06, R07, E09 | A change needs a new yes, except one clear move |
| PLN-R09 | One Undo, and an answer from what is really stored |
| PLN-R10, E14 | “Your calendar”. Two things change: with the switch off Meru plans without the calendar and says so, and there is no planning by hand |
| PLN-R12 | The card in every state |
| PLN-E15 | Coworkers |

## Decided here

Small things the owner hasn't been asked about, and can change:

1. In a week, Meru fills a day to about half before it uses the next one.
2. Without voice set up there is no “Plan tomorrow” any more. Dragging in Calendar stays.

## Risks

1. **How well Gemini follows a longer back and forth is unknown until it is tried.** That is why Meru holds the suggestion and checks every time.
2. **Hearing a whole week is tiring.** So Meru says the main points and shows the rest.
3. **A week's answer is read again on every later turn,** which costs a little more of your Gemini allowance.
