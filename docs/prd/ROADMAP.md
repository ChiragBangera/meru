# Meru roadmap

Last updated 24 Dec 2026

This is the one place to see what is planned, in what order, and where each piece stands.
Everything here comes from the planning conversation of 21 Dec 2026. [TRACE.md](TRACE.md)
maps every point made that day to the requirement that covers it.

## Status board

| ID | What | Kind | Status | Needs first | Next step | Ships in |
|---|---|---|---|---|---|---|
| F-1 | Widgets stay light when Meru is set to Dark | Bug fix | Fixed | none | Look once on your phone | With PRD-2 phase B |
| F-2 | The 2×2 voice widget splits "1 pm" over two lines | Bug fix | Fixed | none | Look once on your phone | With PRD-2 phase B |
| [PRD-1](PRD-1-voice-brain.md) | Voice brain: structure and safety | Product | Checking, ready | none | Waits for the release after the whole roadmap | One small update (nothing visible changes) |
| [PRD-2](PRD-2-one-calendar.md) | One calendar | Product | All three phases merged | PRD-1, for its voice part only | Passed with a real Google account and the real Gemini. One look at the widgets (P3, P6) | Three updates (phases A, B, C) |
| [PRD-3](PRD-3-calendar-feeds.md) | Calendar feeds | Product | Built and checked with made-up calendars | PRD-2 | Look at it on your phone (P7 to P10) | Two updates (phases A, B) |
| [PRD-4](PRD-4-plan-day-week.md) | Plan my day and week | Product | [Asked of Meru Live](PRD-4B-ask-meru-to-plan-design.md), built and checked with made-up data | PRD-1, PRD-2 | Passed on your phone. Waits for the release after the whole roadmap | One update |
| PRD-5 | Notes and other Google apps | Decision | Dropped by you, 23 Dec 2026 | none | None | Nothing |
| [PRD-6](PRD-6-the-call.md) | The call: a fast voice widget, no automatic hang-up, better answers | Product | Phase A, the widget, merged. Phase B, the open call and the mic in the app, merged. Phase C, planning answers, merged. Phase D, web answers, built and tried | PRD-4 | Passed for phase A. Phases B, C and D tried, with the gaps written down | One update, before the release |

## Order

Build order: **F-1 and F-2, then PRD-1, then PRD-2 (A, B, C), then PRD-3, then PRD-4, then PRD-6.**

- The two fixes come first because they are bugs people see today.
- PRD-1 comes before the calendar's voice work, so the new voice actions land in the
  cleaned-up structure and nothing is restructured twice. PRD-2's phases A and B don't
  touch voice, so they can start while PRD-1 is being finished, as long as they don't
  share files.
- PRD-3 and PRD-4 both need Meru to see calendar events, which PRD-2 adds.
- Only one PRD is in its final checks at a time. One marked "ready" has finished them and
  doesn't hold up the next.

## How a PRD moves

Draft → Approved → Designed → Planned → Building → Checking → Released → Done

| Stage | What it means | Who moves it |
|---|---|---|
| Draft | Written and waiting for your review | Claude |
| Approved | You agreed to its requirements and decisions | You |
| Designed | Its screens are on the design canvas and you approved them. Skipped when there are no screens | You |
| Planned | A step-by-step build plan exists, with the tests written first | Claude |
| Building | Code in progress on its own branch | Claude |
| Checking | One full test run, then one phone check of what changed ([how](../TESTING.md)) | Claude |
| Released | Out in the one Play release after the whole roadmap, with your go-ahead | You |
| Done | Released, and nothing is left open in its tables | Claude, once you confirm |

**On hold** means paused. The reason goes in the PRD's status log.

## How status is tracked

- Every requirement has an ID, like `CAL-R04`, and every edge case has one, like `CAL-E12`.
- Each one carries a status: **Todo**, **Building**, **Built**, or **Tested**. Tested means a
  passing automated test or a recorded device check proves it.
- Each PRD ends with a dated status log. Whenever anything moves, the PRD's tables, its log
  and the board above change in the same commit.
- Each pull request lists the IDs it moves.

## When a PRD is done

A PRD is done only when all of these hold:

1. Every P0 requirement is Tested.
2. Every edge case is Tested, or you agreed in writing to move it to a later PRD.
3. The full test suite and lint pass, run once when the code is finished. The number of tests
   never goes down.
4. What changed was checked once on a phone, following [How Meru is tested](../TESTING.md). New
   or changed screens are looked at in light and dark, with large text on a narrow phone, with
   both clocks where they show a time, and with TalkBack.
5. Nothing that worked before works worse. Only a new failure is tried again, once.
6. The privacy policy and Play's data-safety form are updated if the data Meru uses changed.
7. Release notes are written and the pull request is merged.

Nothing goes to Play production until the whole roadmap is complete (your decision, 22 Dec 2026).
Until then a finished PRD waits at **Checking**, marked "ready", and the next one can start.

## Rules every PRD follows

These are the project's standing rules, saved before today:

- Meru needs no account, no sign-in and no server.
- Gemini is never trusted. The person's own words decide what Meru changes, and what Meru
  actually saved decides what it says back.
- English only. Prompts carry no hints: no named sites, no topic examples, no test sentences.
- Screens are drawn on the design canvas first, and the canvas is the spec, in light and dark.
- Colour rules: tasks have no hue, saffron marks only "now", red is only for overdue items
  and badges.
- Android 12 and up.
- Settings stay short.
- New code goes in small files with one job each. An existing big file is split when a
  feature changes it, never all at once.

## Decisions made on 21 Dec 2026

1. Meru's calendar becomes the main calendar. It shows and edits Google Calendar directly on
   the phone, and Google keeps storing and syncing the events. Meru keeps no copy and builds
   no sync of its own. ([PRD-2](PRD-2-one-calendar.md))
2. Habits and tasks stay in Meru only. Nothing is copied into Google Calendar. (PRD-2)
3. A Meru item with a time stays a task with a start and an end. Meru gets no separate event
   type of its own. (PRD-2)
4. "Remind me before" becomes a default, with 30, 15, 10 and 5 minutes to choose from, and
   it can be turned off. (PRD-2)
5. Adding and editing happen in Meru, not inside the widget. A widget tap opens Meru exactly
   where you tapped, and the widget gets a + button. (PRD-2)
6. Google Calendar only. Apple is out.
7. Google Keep can't be connected: its API works only for company (Workspace) accounts.
8. The two voice gaps are tested first, and fixed only when the tests show them failing.
   ([PRD-1](PRD-1-voice-brain.md))
9. Every PRD lists its edge cases, and isn't done until each one is tested.

## Waiting for your decision

| # | Question | My pick | Where |
|---|---|---|---|
| 3 | The yes-check already fails every time on "no, don't add that". Fix it now, or only if an eval shows Gemini actually trying to add after a no? | Fix now: the fix is small | PRD-1 Q1 |

## Waiting for the phone

The phone wasn't connected when these were due. Each is done once, the next time it is. Made-up
data only, and nothing on a personal calendar is touched.

| # | What to check | From | Why it's still open |
|---|---|---|---|
| P1 | A change made in Google Calendar shows in Meru | PRD-2 | The other way passed on 23 Dec: an event added and moved in Meru reached Google |
| P3 | What the voice widget says after an event | PRD-2 | The voice card was right on 23 Dec. The home screen can't be read by a tool, so it needs your own look |
| P6 | F-1 and F-2, one look each | Fixes | Both are on your home screen or in its widget list, so they need your own look |
| P7 | How a calendar that follows a link names itself on a real phone | PRD-3 | Phase A tells such calendars apart by that name. It wasn't found in Google's documentation |
| P8 | Turning a calendar's sync on from Meru brings its events to the phone | PRD-3 | The change is kept on an emulator, which has no Google account to sync with |
| P9 | Google's ready-made link opens in the phone's browser, not in the Google Calendar app, and the new calendar arrives by itself | PRD-3 | You added one with it on 22 Dec, but where it opened wasn't noted. The emulator has no Google account, so Google's own question was never reached there |
| P10 | The real Gemini looks for a calendar to follow, for a few everyday things, before it offers dates | PRD-3 | So far only a pretend Gemini and a made-up search |

## Not in these plans

- Requests from before 21 Dec 2026. You asked for these plans to use only what was said on
  21 Dec.
- The smaller "niggling" improvements you plan to list later.

## Status log

- 21 Dec 2026: Roadmap and the drafts of PRD-1 to PRD-5 written. F-1 reported by you and
  F-2 found while making the store pictures.

## Review of the 21 December drafts

The roadmap above is retained in full. At review, the roadmap was present and the five linked files and coverage table were absent from this checkout. The linked drafts now contain the requirements, module responsibilities, design needs, work sequence, edge cases and acceptance evidence. [TRACE](TRACE.md) maps the conversation to them. The original dated entry records the earlier handoff. All products remain **Draft**.

### Review order and handoffs

Read the calendar decision first because it determines what the widget, feeds, Live and planner can rely on. The original delivery order still applies. This table gives the review and completion boundaries for each product.

| Product | Requirement and case counts | Decision before planning | Evidence needed for handoff |
|---|---|---|---|
| [2 · One calendar](PRD-2-one-calendar.md) | 17 requirements, 20 cases | Confirm reminder behaviour, default destination and edit scope. | A proves scoped reads without new Live disclosure. B proves editor, reminders, widget and Google round trip. C proves voice parity and verified results. |
| [1 · Voice](PRD-1-voice-brain.md) | 12 requirements, 15 cases | Confirm the repeated-failure protocol and provider boundary. | Distinguish predicate, action and storage results. Verify both hosts, scripted adapter, real provider and no regressions before phase C. |
| [3 · Feeds](PRD-3-calendar-feeds.md) | 10 requirements, 12 cases | Choose Google-managed or native refresh and the import scope. | Verify existing feeds, subscription return, changed seasons, cancellations and explicit snapshot handling. |
| [4 · Planning](PRD-4-plan-day-week.md) | 12 requirements, 17 cases | Confirm local availability, sharing limits and what a plan may reserve. | Demonstrate exact day and week arithmetic, revised plans, explicit approval, actual saved changes and safe undo. |
| 5 · Notes | 8 requirements, 9 cases | Dropped by the owner on 23 Dec 2026. | None. |

### Clarifications that govern the drafts

- **Roadmap question 3** retains the earlier immediate-fix recommendation for context. The owner's instruction to test repeatedly first governs both voice concerns. Matching a word in a habit-creation check does not establish that the whole app wrote a record after a refusal. See [PRD 1](PRD-1-voice-brain.md) for the proposed evidence threshold.
- **Roadmap question 6** is closed: the owner dropped notes on 23 Dec 2026. Questions 4 and 5 were answered on 22 Dec 2026: Google follows links and Meru helps, and Meru makes the plan while voice changes it. The recommendations in each draft give a reviewable default. Agreement on one calendar and local-only tasks and habits stands.
- **Calendar access** means access to selected Google calendars available through Android. Provider permissions, calendar rights, visibility and account sync are separate. Seeing a Google subscription on the web does not prove the device has it. Calendar access for the app cannot silently authorize more sharing with Live.
- **Shared permission risk** can affect phase A even before voice features ship. Establish the privacy boundary first. Coordinate with PRD 1 if this requires shared work. No phase may expose newly readable titles to an existing voice session by accident.
- **Design and delivery** follow approval. The detailed PRDs describe work and expected outcomes. The design canvases and test-first build plans are later deliverables. A scheduled phase is neither a release date nor a completed feature.
- **Status** starts at Todo for all 59 requirements and 73 cases. [TRACE](TRACE.md) gives the evidence format and the separate F-1 and F-2 checks. Record a passing result or a written owner decision for every applicable case. Keep the original P0 completion rules.

### Review log

- 21 Dec 2026 — Added the five linked drafts and coverage index. Preserved the earlier decisions, open questions and status history. No product approval, implementation, device check or release is implied.
- 22 Dec 2026 — PRD 1 moved from Draft to Checking on `codex/prd-1-voice-brain`. The owner authorized implementation and a separate correction after repeated unauthorized saves. The original question 3 is resolved for these cases only. The [verification record](../voice-brain-verification.md) lists the remaining gates. Other products keep their previous status.
- 22 Dec 2026 — Testing shortened on your request: a pass is never repeated, a new failure gets one more try, and only what a change can affect is checked on the phone. See [How Meru is tested](../TESTING.md). Nothing goes to Play production until the roadmap is complete.
- 22 Dec 2026 — PRD 2 phase A designed and approved by the owner, planned, and building on `claude/prd-2-one-calendar`. Phases B and C stay drafts.
- 22 Dec 2026 — PRD 2 phase A built and checked with made-up calendars. What still needs a real Google account is in its log.
- 22 Dec 2026 — PRD 2 phase A merged to main, not on Play. Phase B's screens are drawn and wait for your approval.
- 22 Dec 2026 — You approved phase B's screens and all six choices. The build has started. F-1 and F-2 are part of it.
- 22 Dec 2026 — PRD 2 phase B built and checked with made-up calendars, F-1 and F-2 with it. What still needs a real Google account is in its log. Not on Play.
- 22 Dec 2026 — You approved phase C's screens and four choices. It is built and checked with made-up calendars: voice can find, add and change events. What still needs a real Google account or the real Gemini is in its log. Not on Play.
- 22 Dec 2026 — You approved PRD 3's approach and its five choices. Google follows links and Meru helps. Phase A is being designed. The checks that need your phone are now listed in one place above.
- 22 Dec 2026 — You approved PRD 3 phase A's screens, its four choices and two changes forced by what Android tells apps. It is built and checked with made-up calendars. The check also found and fixed an older bug: a tap on a notification or widget opened Today if Android had closed Meru in the background. Not on Play.
- 22 Dec 2026 — You asked for calendars of any kind, not only races. PRD 3 phase B is designed and drawn that way: look inside a link, add it through Google, and Meru shows it when it arrives. It waits for your approval, with four choices.
- 22 Dec 2026 — You approved PRD 3 phase B's screens and four choices. It is built and checked with made-up calendars: look inside any calendar link, add it through Google, and Meru shows it when it arrives. Voice looks for one to follow first, and shows every date before adding dates once. Not on Play.
- 22 Dec 2026 — PRD 4 planning started. The draft was rewritten around what Meru can do now, in three phases: a day, a week with goals, then voice.
- 22 Dec 2026 — You approved PRD 4's approach and its six choices. Phase A, planning a day, is designed and drawn. You approved its screens and three choices, and the build has started.
- 22 Dec 2026 — PRD 4 phase A is built and checked with made-up things: plan the rest of today, tomorrow or any day, change the draft, set it in one step, undo it, and be told when a meeting lands on it. A task keeps its due date. Not on Play.
- 22 Dec 2026 — PRD 4 phase B, the week and its goals, is designed and drawn. You made it simpler: a plan is your week, Monday to Sunday. It waits for your approval, with three choices. Five mistakes in phase A were found on the way and are the first thing to fix. Not built.
- 23 Dec 2026 — You made planning something Meru Live does when you ask, not a page to fill in. The drawn week was dropped, and the planning page from phase A was taken out. Asking for a day or a week, free time, moves and your hours by voice is built and checked with made-up data. Not on Play.
- 23 Dec 2026 — You dropped PRD 5, notes and other Google apps. Meru's own notes stay as they are. PRD 4 is the last one to build.
- 23 Dec 2026 — Your phone was connected, with made-up tasks and habits and the real Gemini. Passed: planning today and a week by voice, “when am I free”, moves, yes, no and Undo, one task, one habit, a reminder at a planned time (P11), and the separate Meru Live app beside Meru (P2). The real Gemini also showed mistakes the stand-in had hidden. They are fixed and listed in [PRD 4](PRD-4-plan-day-week.md#status-log). P5 and P6 were not seen, so they stay open. So does everything that needs a real Google Calendar.
- 23 Dec 2026 — With your OK, one throwaway event went to your Google Calendar by voice and the real Gemini: added, found and moved twice. The new event and its last time reached Google. A change made in Google and seen in Meru was not tried. “The Thursday one” picked it (P4). Voice refused to delete it, as designed, so I removed it, and it is gone from the phone and from Google (P12). The first lookup for a day was refused and asked again, because the day came with a time. That is fixed and has automatic tests with what Gemini sent; it was not tried again by voice. A review of the fix found four more mistakes in it, all fixed. The voice calendar question has the room it should have (P5). P3 and P6 need a look at your home screen, which only you can take.
- 23 Dec 2026 — You asked whether Meru really does everything it claims, and said you couldn't connect Google. Every claim was held against the code and its proof. The way to connect was there but out of sight: Day view opened further down than its card, two rows contradicted each other, and two apps were both called Meru. Calendar now opens on the card, the rows say what is true, the test build is called Meru test, and one switch shows every calendar in an account. By voice, what was done yesterday, a task's length, a stopped timer's minutes, one part of the day and undo now do what was promised. Two reviews found mistakes in the first fixes, all put right. The lesson: Gemini sends what a sentence means, and Meru checks it against the words instead of guessing. 1,804 automatic tests pass, and the calendar screens were looked at on an emulator with made-up calendars. The real Gemini has not tried the new voice parts yet (P13). Not on Play.
- 23 Dec 2026 — The new voice parts were tried on your phone with the real Gemini, a computer voice and made-up tasks and habits (P13). Passed: a habit done yesterday, dinner last night with its time, a task from five to six, a timer stopped with the minutes you say, “just log it”, a new habit with a short answer, a new habit called off, undo right after a save, and a plan for tomorrow afternoon only. “Plan my evening” got as far as asking for your hours. The try found two mistakes, both fixed with tests: the end of a task was once taken for its start, and “just log it” once left the habit ticked. Still wrong: “I read ten pages of the book I bought yesterday” counts the pages for yesterday. Undo works only while the voice card is open, or in the same talk. 1,805 automatic tests ran, none failed. Not on Play.
- 23 Dec 2026 — You asked for a voice widget that works like a call: red and a buzz at once, only you hang up, a wave while it listens, the mic above the New button, and answers that do what you asked. Nineteen conversations with the real Gemini showed where planning and web lookups go wrong. [PRD 6](PRD-6-the-call.md) plans it, with drawings, and waits for your three decisions.
- 24 Dec 2026 — You saw meetings side by side in Meru that Google Calendar doesn't show. Google still sends some old repeating meetings to Android. Meru now shows, counts and says identical events of one calendar once. Old ones that don't match anything still show; hiding those was drawn, and left for later on 24 Dec because the overlaps are gone.
- 24 Dec 2026 — You approved [PRD 6](PRD-6-the-call.md) with its three picks: a forgotten call pauses after 10 minutes, the two new looks as drawn, and the call comes before the Play release. Building starts with the widget.
- 24 Dec 2026 — Phase B of PRD 6 is built: a call stays open until you end it or it is forgotten, and there is a mic above the New button. You noticed that Meru takes long to answer "hello". It held the whole answer back; that is fixed, and what is left is mostly the 2.5 seconds it waits for you to go on.
- 24 Dec 2026 — Phase C of PRD 6 is built: a yes sets only what Meru said last, and you can ask for a lighter day, fewer things, another version or a free Friday in your own words. Tried on your phone with the real Gemini, which found more to fix than the tests had. Only phase D, web answers, is left to build.
- 24 Dec 2026 — Phase D of PRD 6 is built: you can ask Meru to look something up and add or plan it in the same sentence, and a web page can't change anything by itself. It still has to be tried on your phone with the real Gemini and Tavily.
- 24 Dec 2026 — Phase D of PRD 6 is tried on your phone with the real Gemini and Tavily. Adding something with its link and right date works. Five mistakes were found and fixed. A web answer still takes 6 to 13 seconds to start, and how long something takes isn't always found. With this every PRD on the roadmap is built.
- 24 Dec 2026 — Before the release you asked for three things, and they are in. Meru gives a task a short name and sums up the details in its note without being told. Every task name starts with a capital, however it is saved. Voice works on open tasks, and on finished ones only when you ask for them. Tried on your phone with the real Gemini and made-up tasks. With this you gave the go-ahead for the Play release, as 0.10.0.
- 24 Dec 2026 — After 0.10.0 you asked for two old features to go, completely: "Your day" moments, and the evening plan with its notification. Habits planned at a moment keep that time as a clock time, old backups too. "Your hours" stays, and planning is asked of Meru. You also asked what happens to a dinner at 1 am. It now counts for the day it belongs to: until your own day starts, a habit goes to yesterday when yesterday's planned time is nearer than today's. There is no fixed hour and no list of evening habits. Voice, taps, widgets, notifications and the timer all ask the same rule, Meru says when it used yesterday, and a day you name always wins.
