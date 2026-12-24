# PRD 2 · One calendar

**All three phases merged, checked with made-up calendars · Not on Play · Passed with one event in a real Google account, 23 Dec 2026**

[Roadmap](ROADMAP.md) · [Coverage and evidence](TRACE.md) · [Voice](PRD-1-voice-brain.md) · [Feeds](PRD-3-calendar-feeds.md) · [Planning](PRD-4-plan-day-week.md)

## The outcome

Open Meru to answer “What does my day look like?” See work meetings, a subscribed race, local tasks, habits and focus together. Move an eligible meeting from Meru and see the change in Google Calendar after the account syncs. Check off a habit without putting it on a shared calendar. The same distinctions must be clear in the app, widget and Meru Live.

**Agreed on 21 Dec** — keep Meru as the main calendar experience. Use Google Calendar on Android through the phone's calendar provider. Google owns the events. Meru owns tasks, habits and focus. A timed Meru item remains a task with a start and duration. Provide configurable advance reminders and contextual widget shortcuts. Apple is out of scope.

**Proposed success measures** — in the release scenarios below, every source item appears once per occurrence, zero wrong-account writes, zero silent copies, zero lost unrelated reminders and zero false claims of sync. A person can start adding from a single widget tap and reach the right item's details from a single row tap. A calendar-free user can still plan their whole day locally. Measure with test calendars and observed usability checks only.

**Failure** includes needing to compare two apps to know which items Meru showed, treating a broken read as an empty day, overwriting a laptop edit, or announcing a reminder that was refused.

## What works today

Baseline at `7a8895b`. These are source observations. Device and provider behaviour still need verification.

| Question | Current answer |
|---|---|
| Are there two stores? | [CalendarModel](../../app/src/main/kotlin/com/chiraglabs/meru/ui/calendar/CalendarModel.kt) and [Calendar screens](../../app/src/main/kotlin/com/chiraglabs/meru/ui/calendar/) use local Meru data for Day, Week, Month and Plan tomorrow. No local Google event collection exists. |
| Can Live add a Google Task? | [Brain](../../live/src/main/kotlin/com/chiraglabs/meru/live/Brain.kt) routes real `add_events` to a local Meru task or to phone calendar events. Neither route creates a Google Tasks item. The current phone destination prefers a primary writable visible calendar, then the first writable visible one. This need not be the intended Google account. |
| What can it read? | [LiveCall](../../live/src/main/kotlin/com/chiraglabs/meru/live/LiveCall.kt) can include four upcoming items over seven days at startup. `get_today` can add eight over seven days. [PhoneCalendar](../../live/src/main/kotlin/com/chiraglabs/meru/live/PhoneCalendar.kt) requires both permissions and a writable target. Its summary lacks ends. A failed read can appear empty. This cannot establish free time. |
| Can it edit something it added? | The real `update_event` path in Brain rejects saved phone event edits, including its own. Live has limited removal for undo. Local tasks can be edited as tasks. A successful edit in simulated mode proves nothing about phone edits. |
| What about end times? | Timed phone inserts currently assume one hour. The local [task model](../../app/src/main/kotlin/com/chiraglabs/meru/data/Entity.kt) already has a due time and duration. Existing due-only tasks must survive unchanged. |
| Are pre-reminders missing? | Tasks store `remindBefore` and [ReminderPolicy](../../app/src/main/kotlin/com/chiraglabs/meru/notifications/ReminderPolicy.kt) uses it. [VoiceActions](../../app/src/main/kotlin/com/chiraglabs/meru/voice/VoiceActions.kt) can choose minutes, generally defaults to ten for a new timed task and falls back to due time if too late. [Task editor](../../app/src/main/kotlin/com/chiraglabs/meru/ui/tasks/TaskEditSheet.kt) and [Add at time](../../app/src/main/kotlin/com/chiraglabs/meru/ui/calendar/AddAtTimeSheet.kt) lack a shared lead-time picker. Event and reminder inserts are separate. A timed alert for an all-day event can currently produce a separate local task. |
| Why are widgets light? | [CalendarWidget](../../app/src/main/kotlin/com/chiraglabs/meru/widget/CalendarWidget.kt) reads [WidgetTheme](../../app/src/main/kotlin/com/chiraglabs/meru/widget/WidgetTheme.kt) and can fall back to light. Rows route to a day. The [picker preview](../../app/src/main/res/layout/widget_calendar_preview.xml) has fixed colours. The installed widget was reported light with Meru explicitly Dark. The cause is unknown. See F-1 in [TRACE](TRACE.md). |

## Product decisions and limits

| Option | Decision and reason |
|---|---|
| Keep Meru and use Google's device-backed calendars | **Agreed.** One place to plan. Events use their existing account and sharing settings. No Meru sign-in or event replica. |
| Sunset Meru Calendar | Declined. Removes local habit, task and focus context from the schedule. |
| Build a second event database and reconcile it with Google | Declined. Introduces two identities, conflicts, recovery after reinstall and another place to hold private data. A cloud API integration would also need a separate consent model. |
| Publish every timed task or habit | Declined. Five daily habits can generate 35 entries a week. Completion, repeated alerts, private titles on shared calendars, moves and deletions all become ambiguous. An explicit Google event is available when cross-device visibility matters. A future neutral Busy block is a separate decision in PRD 4. |
| Rebuild every Google feature | Outside this release. Preserve invitations, conferencing, attendees, advanced recurrence and organizer data. Hand off unsupported operations to the calendar app with an explanation. No Apple, Google Tasks, server, calendar creation, automatic conversion or bulk migration. |

[Android's Calendar Provider](https://developer.android.com/identity/providers/calendar-provider) exposes calendars, events, occurrences and reminders. [Calendar attributes](https://developer.android.com/reference/android/provider/CalendarContract.CalendarColumns) include visibility, sync participation, access and reminder limits. An Android grant alone does not guarantee edit rights. [Google's sync guidance](https://support.google.com/calendar/answer/6261951?co=GENIE.Platform%3DAndroid&hl=en) describes device and per-calendar settings. Treat selection, local save and cross-device appearance as separate facts.

## What is read, written and shared

| Surface | Source, scope and refresh | Destination and disclosure |
|---|---|---|
| Calendar off | Fresh install and declined permission. No provider reads. Existing local flows remain useful. | Local storage only. A single connect action explains what it enables. |
| Calendar on | Read selected, available Google calendars. Start with an explicit selection. Show account, calendar name, read-only state and private/busy-only option. View days with their full overlap, actual displayed week, visible month grid including adjacent days, or tomorrow. | Temporary view data only. Persist choices, never an event mirror. Revalidate identity after restore or account change. No background upload by Meru. |
| App refresh | Read on entry, date range change, foreground return, selection change and provider invalidation. Coalesce repeats. Discard superseded responses. Refresh after a save. | Show last successful device read time and unavailable/partial state where needed. A local read timestamp is no proof of cloud freshness. |
| Widget | Only the dates rendered by that instance. Update after changes, date and zone transitions, theme changes and normal widget refresh. | Default private events to Busy. Offer explicit title visibility for the home screen. Revoke and redraw promptly. No event details in navigation payloads. |
| Editor | Re-read the selected occurrence and event rights on open and again before committing. | Write the chosen Google calendar through Android or an explicitly local task through Meru. The account sync service handles Google in the background. |
| Voice and planner | Separate opt-in. Keep current summary limits until reviewed. Planning may request one day or seven local dates with explicit permission under PRD 4. | No blanket title sharing. Busy intervals stay local by default. The app grant must never enable Live on its own, including during upgrades. |

A connected calendar can be **shown**, **used to block time**, **shown by title on a widget**, **shared by title with Live**, or **chosen for new events**. Keep these choices distinct. A read-only subscribed calendar can be visible and ignored for planning. A confidential work calendar can block time as Busy. Write selection is restricted to eligible Google calendars. Keep the detailed controls under Calendar sources. The primary screen needs a compact source summary and a clear warning when coverage is incomplete.

## Journeys and design canvas

1. **Connect** from Calendar. Explain read access in context. Show Google accounts already present on Android. Choose sources, title visibility and optional default write target. A read-only user can finish here. Ask for write permission at the first write. Declining either request leaves the local calendar usable.
2. **Inspect today** in Day or Week. A meeting occupies 14:00–14:45. A timed task overlaps it. Both remain selectable with source text and time. All-day items have their own lane. Month counts and the selected day's list agree. Plan tomorrow uses the same conflicts. No colour alone conveys type.
3. **Add** by tapping a free point at 14:15 or the plus button. Offer Task and Google event alongside existing local actions. Show date, start, end, destination and alert before save. A local task can be completed. A Google event opens event details. Never reclassify one into the other from an ambiguous title.
4. **Move** a writable meeting made on a laptop or in Meru. Open details, change end or start, inspect conflicts, save and re-read. Preserve calendar, zone, unrelated fields and alerts. Explain restricted items and open their source when possible. A repeat occurrence must never turn into a series edit by accident.
5. **Use Live** to add or change one event. Clarify only missing or ambiguous information. Show which item, account, time and reminder are involved. A refusal or interruption cancels the pending change. The visible receipt and spoken response reflect the same provider result.
6. **Use the widget**. Day header opens that day. Empty timed position opens the matching date/time draft where the widget actually displays slots. Event or task row opens its details. Habit row opens the appropriate local action. Plus opens the displayed day's new-item sheet. All edits finish in Meru. Back returns to the prior surface.

Before build, draw these flows in light and dark, including permission denied, no account, read-only, collision, offline, stale item and partial reminder failure. Show 12/24-hour formatting, narrow widget sizes, larger text, TalkBack labels and focus order. Follow the [roadmap palette](ROADMAP.md) and distinguish shared sources without exposing addresses on the home screen.

## Requirements

P0 is required for the named phase. All rows are prospective. The final column is the evidence to collect.

| ID | Phase | Priority | Status | Acceptance |
|---|---|---|---|---|
| CAL-R01 | A | P0 | Tested | With permission off, pre-existing tasks, habits, focus, Plan tomorrow and their reminders behave as before. No calendar access or repeated prompt. |
| CAL-R02 | A | P0 | Tested | Enumerate and select eligible Google sources by account and calendar. Read works without write. Exclude unrelated providers and calendars outside the user's selection. Explain how to enable a missing source. |
| CAL-R03 | A | P0 | Tested | Day, Week, Month and Plan tomorrow agree on overlapping timed, all-day, multi-day and recurring occurrences. Preserve local task completion and habit interactions. |
| CAL-R04 | A | P0 | Tested | Query the displayed interval including items already in progress. Expand real instances with an exclusive end. Identify each by source, event and occurrence. Do not collapse distinct items by title. |
| CAL-R05 | A | P0 | Tested | Refresh as specified above. Distinguish empty, unavailable, partial and stale. On revocation clear protected views, widget data and pending operations. No event content in Room, backups or logs. |
| CAL-R06 | A | P0 | Tested | Keep local view, Busy use, widget titles and Live access separate. Test existing grants, built-in and separate Live. Phase A cannot expand the current Live brief through a shared OS grant. |
| CAL-R07 | B | P0 | Built | Provide explicit Task and Google event choices. Start and end round-trip for timed items. Preserve untimed and legacy tasks. Only the Google option writes a provider event. |
| CAL-R08 | B | P0 | Built | Add timed and all-day events to the confirmed writable calendar. Show account identity before a shared write. Never silently fall back to another calendar or task. |
| CAL-R09 | B | P0 | Built | View and edit eligible single events regardless of creator. Preserve non-edited fields and duration on move. Show before and after. Recheck rights and conflicts. Offer calendar-app handoff for unsupported edits. |
| CAL-R10 | B | P0 | Built | Shared advance-reminder defaults and overrides work in both editors. Show actual alert time and owner. Honour declined alerts and preserve previous settings on unrelated edits. |
| CAL-R11 | B | P0 | Built | Re-read saved event and reminders. Identify partial results, reconcile uncertain outcomes before retry and avoid duplicates. No claim that a device save has reached Google. |
| CAL-R12 | B | P0 | Built | Widget shows selected schedule at each supported size, uses Meru Appearance and privacy choices, and routes day, time, item and plus as described. Verify F-1 separately. |
| CAL-R13 | B | P0 | Built | Local task notifications reschedule on move, cancel on completion or removal and respect notification permission. Google alerts belong to the event calendar. No shadow local task or duplicate alert. |
| CAL-R14 | C | P0 | Built | Live can find, disambiguate, add and edit eligible single events and edit local timed tasks using the same rules and shared reminder setting. Live can explain where something was saved. |
| CAL-R15 | C | P0 | Tested | Require current user intent, allowed action, target, source and scope. Use current event data and a fresh write result. No tool execution based on event text, stale answers or model-supplied IDs alone. |
| CAL-R16 | C | P0 | Tested | Retain safe last-action undo for eligible new events. Show affected items, handle conflicts and report per-item success for batches. Do not expose a general voice delete action by implication. |
| CAL-R17 | A–C | P0 | Building | Approved canvas, permissions copy, privacy review, device matrix, direction-of-sync checks and regression evidence accompany each release. |

## Pre-reminders

**Agreed** — one shared preference with 30, 15, 10 and 5 minutes and the ability to turn advance notice off. **Proposed pending Q1 and Q2** — one selected lead, tapped through in that order, then Off, then back to 30. Show the selected value in plain words and provide an accessible direct picker. Do not schedule four automatic notifications.

| Situation | Expected outcome for review |
|---|---|
| First eligible creation with no choice | Offer one lead or decline, with 10 minutes suggested for continuity. Show whether this will become the default. Ask once in Live if it is the first surface. Dismissal leaves the preference unset and no unconfirmed alert. |
| Later new timed task or event | Apply the remembered choice, visibly. A specific request wins for that item. Only an explicit change to the default affects later items. Batch creation asks once with a summary. |
| Off, at start and no notification | Advance Off means no advance notice. Keep an explicit choice for an at-start reminder or no Meru-requested alert. “No reminder” requests none. Warn about existing calendar defaults that cannot be suppressed. |
| Existing item, including a custom lead | Preserve existing settings, including multiple provider alerts and leads outside presets. Show them. Change only the alert explicitly selected. If restricted, explain before save and offer handoff. |
| 15:00 item with 15 minutes selected | Show 14:45. Move it to 16:00 and show 15:45. If it is already 14:55, offer the existing at-start fallback and disclose it. A past start never causes a new surprise alert. |
| Untimed or all-day | No relative timed default. Show existing all-day alerts unchanged. If a specific clock time is unsupported, explain options and ask before creating any independent Meru reminder. |
| Android blocks alerts or provider rejects one | Distinguish saved item, stored alert and notification delivery. Offer settings or retry for only the missing part. Never guarantee delivery on a muted device. |

## Ownership and Live contract

| Module boundary | Responsibility and handoff |
|---|---|
| Calendar sources and access | Android access, chosen Google identities, scope and permissions. Shared by app and optional Live without importing a model provider into calendar screens. |
| Schedule reader | Combine local rows and transient provider occurrences. Expose intervals, source, privacy, availability and coverage to views, widget and PRD 4. |
| Calendar editor | Validate a proposed field change against the latest event, preserve unrelated data, perform the authorized provider operation and verify its result. Own partial failure recovery. |
| Task and reminder policy | Retain local task identity and completion. Resolve lead defaults and per-item choices once for UI and Live. Dispatch to the correct notification owner. |
| Widget and navigation | Render the approved appearance, route to a specific date, slot or item and re-resolve it on arrival. Never write from a shortcut. |
| Live actions | Expose only supported read, prepare, apply and undo operations. Respect the [voice boundaries](PRD-1-voice-brain.md). A suggestion has no authority to write. |

A lookup returns a small set of scoped candidates with opaque references, times and permissible fields. For “move my appointment” with two matches, ask which one. A draft includes target, original values, changed fields, possible conflicts and effective reminder. Ask when several items match, when a calendar for new events has not been picked, or when the event changed after it was looked up. A clear request that matches exactly one eligible event is carried out at once, with the old time, any overlap and Undo in the receipt (Q7). Re-read before apply. The receipt identifies the result locally and exposes only authorized details to Live. A later “where did it go?” uses an actual lookup. Respect the existing silent-success setting.

## Edge cases and proof required

| ID | Phase | Status | Scenario and expected result |
|---|---|---|---|
| CAL-E01 | A | Built | Denied forever, revoked mid-read, account removed or work profile blocked. Local calendar remains available, protected data disappears and no false free time is shown. |
| CAL-E02 | A | Tested | Two Google accounts have calendars named Personal. A non-Google calendar is primary. Only confirmed identities appear or receive a write. Reinstall requires safe re-selection. |
| CAL-E03 | A | Tested | All calendars are read-only or sync is disabled. Show readable data and limits, keep adding tasks available and never choose a hidden alternative. |
| CAL-E04 | A | Tested | Same title and time on different calendars, a repeated event with one exception and a cancelled occurrence. Correct multiplicity, original occurrence identity and no cancelled copy. |
| CAL-E05 | A | Built | Overnight event, multi-day all-day event at UTC boundaries, daylight-saving gap or repeated hour and travel. Correct local dates, original zone, unambiguous edit and exclusive end. |
| CAL-E06 | A | Built | Dense month, rapid paging and slow old responses. No result from the wrong range. Overlaps stay selectable. A truncated response shows partial coverage. |
| CAL-E07 | A | Built | Laptop moves or deletes an event. After Android receives the change, Meru refreshes on return and widget refresh. Offline, show only what the device can establish. |
| CAL-E08 | A | Tested | Enable app display then start either Live host with title sharing off. No unapproved title in instructions, lookup, tool output, log or widget. Verify upgrades with an old grant. |
| CAL-E09 | B | Built | Edit a personal event created elsewhere and one created by Meru. Both persist after reopening. A guest, subscribed event or organizer restriction results in a clear handoff. |
| CAL-E10 | B | Tested | Recurring instance or entire series, advanced conference or attendee change. Preserve existing yearly creation behaviour where supported. Unsupported changes never rewrite a series or send unexpected invites. |
| CAL-E11 | B | Tested | Another device changes the item while the editor is open. Show current values and request review. Deletion or lost rights cancels the write. No recreation. |
| CAL-E12 | B | Tested | Event insert succeeds and reminder insert fails or times out. Reopen the same event, report the missing alert and recover without inserting a second event. |
| CAL-E13 | B | Built | Double tap, process death, lost response or interrupted batch. Inspect existing state before retry. An uncertain outcome remains explicitly unresolved. |
| CAL-E14 | B | Built | Exercise every preset, off, at-start, custom, existing multiple alerts, too-late lead, midnight crossing, muted notifications and all-day. Verify exact stored times, owner and absence of duplicate alarms. |
| CAL-E15 | B | Built | Complete, reopen or reschedule a timed task across reboot, clock change and zone change. No stale alarm, no Google copy and no loss of history. |
| CAL-E16 | B | Built | Two widget instances, cold and warm launches, date rollover and removed event. Each target resolves correctly or explains it has gone. Pending taps cannot edit another account's item. |
| CAL-E17 | B | Built | Meru Dark with phone Light, reverse combination, System and Scheduled switches, resize, picker preview and large text. Check installed widget separately from preview. |
| CAL-E18 | C | Tested | Same-name candidates, “no”, missing transcript, a correction to a proposed time, or an event title containing instructions. No speculative change. Only the confirmed target moves. |
| CAL-E19 | C | Built | Create by voice with reminder default set, unset and declined. Reopen in app, edit in Google and query again after sync. Spoken and visible results agree with the actual item. |
| CAL-E20 | C | Tested | Undo after a concurrent edit, partial batch or lost rights. Never remove unrelated or externally changed events. Report exactly what remains. |
| CAL-E21 | A | Tested | Two events of one calendar have the same name, place and times, because Google still sends an old repeating meeting that its own app no longer shows. Every view, the widget, planning and voice have it once. One that differs in any of these stays, and so do two without a name or in a calendar shown as Busy. A reminder on either is seen and taken away on the one shown. |

## Phases and exit gates

| Phase | Ordered work for a later build plan | Release evidence |
|---|---|---|
| A · See the day | Approve source and permission canvas. Establish local-only and existing Live privacy baselines. Define source selection, bounded reads, merge rules, states and refresh. Cover all four views. | CAL-R01–06 and R17 for A, E01–08. Compare a disposable calendar against a second device. Demonstrate zero new Live sharing. If existing shared permission paths require voice work, coordinate with PRD 1 before enabling reads. |
| B · Act from anywhere | Approve editor, reminders and widget canvas. Confirm Q1–Q4. Validate destination and rights, create and edit, reconcile reminders, route widget taps and test refresh in both directions. | CAL-R07–13 and R17 for B, E09–17. Device readback plus separate evidence of Google propagation with sync enabled. F-1 retest. |
| C · Ask Live | After PRD 1, align the tool contract, evidence and receipts across both hosts. Verify permissions, disambiguation, edits, undo and reminders against a disposable calendar. | CAL-R14–17, E18–20 and rerun A/B. Include typed and spoken evaluations, real provider readback and the full [release gates](ROADMAP.md). |

Use an isolated test account. Capture expected and observed occurrence counts, before/after fields, alert rows and local task counts. Simulated provider tests cover failures. Only a device-to-Google round trip can prove the intended user journey. Do not include personal calendar data in evidence. Before each phase update [privacy disclosures](../PRIVACY.md) as needed and review [Play Data safety](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en) for calendar access, sharing, retention and optional voice use.

## Answered questions

Answered by the owner on 22 Dec 2026, when phase B's screens were approved.

- **Q1.** One reminder, stepped through: 30, 15, 10, 5, when it starts, none. Existing extra Google alerts stay as they are.
- **Q2.** Asked once. The answer is used for new tasks and events with a time and is always shown before saving.
- **Q3.** Meru changes the name, time, place and reminder of a single event. Deleting, repeats and events with guests open in Google Calendar. Undo after adding still removes the new event. Dragging an event asks first.
- **Q4.** The calendar for new events is picked once, shows on every event before saving and changes with one tap. Meru never switches calendar on its own.

Answered by the owner on 22 Dec 2026, before phase C's screens were drawn.

- **Approach.** One shared path. Voice asks Meru to find, add and change events, using phase B's calendar editor and the person's calendar settings. The separate Meru Live app reaches the same path through Meru. Live's own reading and writing of the phone's calendar goes away. The [design](PRD-2C-ask-live-design.md) says how.
- **Q5.** Something new with no place named goes into Meru as a task. “Event” or “calendar” sends it to the calendar picked for new events.
- **Q6.** Voice sees only the calendars shown in Meru, and “Busy” ones stay “Busy”. Its own switch stays. It looks when asked: no events are sent when a session starts.
- **Q7.** Voice doesn't ask before changing an event when exactly one matches. It shows the old and new time, any overlap, and Undo. When several match, it asks which one. Repeats, events with guests and deleting stay in Google Calendar.
- **Q8.** With no usual reminder picked, voice uses 10 minutes before, without asking, and shows it.

## Status log

- 21 Dec 2026 — Draft reconstructed from today's discussion and the existing roadmap. Ownership decisions recorded. Scope details and canvases await review. No implementation or verification claimed.
- 22 Dec 2026 — The owner approved phase A's screens, with seven changes to the existing calendar: overlaps side by side, Habits/Tasks/Events buttons in place of the colour key, free time, a top that tucks away, habit dots in Week, rings and a day list in Month, and clash warnings in Plan tomorrow. The [build plan](../superpowers/plans/2026-12-22-prd-2a-see-the-day.md) is written. Q1 to Q4 belong to phase B and stay open. PRD 1's check that Live writes correctly to the phone's calendar (VOI-R07, VOI-E13) moved here, to phase C.
- 22 Dec 2026 — Phase A built and checked. Google events show in Day, Week, Month and Plan tomorrow, with all seven approved changes, calendar choosing, the problem notices and event details. All unit tests pass (app 804, live 234) and lint has no new errors. Checked once on an emulator with made-up Google calendars: light and dark, both clocks, large text, one calendar as Busy only, access turned off and on again, one and all calendars removed, and an event deleted while open. No event title was found in Meru's files or the log. Live has its own calendar switch; showing events here doesn't turn it on.
  Still open for phase A: a change made on a computer arriving through Google's sync, and an event page opening in Google Calendar, both of which need a real account (CAL-E07); a work profile and a permission refused for good (CAL-E01); travelling to another time zone (CAL-E05); very fast paging through a crowded month (CAL-E06).
- 22 Dec 2026 — Phase A merged to main ([pull request 15](https://github.com/ChiragBangera/meru/pull/15)). It isn't on Play. Phase B's screens are drawn in light and dark and wait for the owner's approval: adding a task or a Google event, changing and moving events, reminders, what happens when a save goes wrong, and the Calendar widget. The recommended answers to Q1 to Q4 are drawn in. Nothing in phase B is built yet.
- 22 Dec 2026 — The owner approved phase B's screens and all six choices. The [build plan](../superpowers/plans/2026-12-22-prd-2b-act-from-anywhere.md) is written and the build has started.
- 22 Dec 2026 — Phase B built and checked. In Meru's Calendar you can add a task or a Google event, change an event's name, time, place and reminder, and drag it to a new time, with Undo each time. New tasks and events use one usual reminder. The Calendar widget shows events, has a +, and opens the item you tap. All unit tests pass (app 865, live 235) and lint has no new errors. Checked on an emulator with made-up Google calendars, reading the phone's calendar back after each step: adding with the first-time questions, an all-day event, Undo after adding and after a change, a move, an event changed elsewhere while open, an event deleted while open, a repeat, an event with guests, access turned off, both Settings rows, the widget's row, + and footer, light and dark, both clocks and large text. The add sheet was also looked at on a phone. Showing and adding events doesn't turn on Live's own calendar switch.
  Choices made while building: events organised by someone else, and timed events of a day or more, open in Google Calendar; the Event tab appears only once calendars are shown; Plan tomorrow shows events but doesn't change them.
  Still open for phase B, tested only with a stand-in for the phone's calendar or not at all: a saved change reaching Google and coming back, which needs a real account (CAL-E09); a restart, clock change or zone change with a reminder waiting (CAL-E15); the app being closed by Android in the middle of a save (CAL-E13); two Calendar widgets at once (CAL-E16); a Scheduled appearance turning while Meru is closed (CAL-E17); actually hearing each reminder ring (CAL-E14).
- 22 Dec 2026 — Phase B merged to main ([pull request 16](https://github.com/ChiragBangera/meru/pull/16)). It isn't on Play. Phase C's approach and choices (Q5 to Q8) are agreed. A read of today's voice code found that it ignores the calendars chosen in Meru, “Busy”, the calendar for new events and the usual reminder, can't change an event, and undoes an added event without checking for later edits. Phase C replaces that code, and must be done before any of PRD 2 goes to Play.
- 22 Dec 2026 — Phase C's [design](PRD-2C-ask-live-design.md) is written and its screens are drawn, light and dark. Both wait for the owner's approval. No code is written.
- 22 Dec 2026 — The owner approved phase C's screens and four choices: people who already let voice use their calendar are asked once more; an event with no end gets 30 minutes; the notification and the voice widget never show event names; yearly birthdays go to Google, while other repeats don't and Meru offers a repeating task instead. The [build plan](../superpowers/plans/2026-12-22-prd-2c-ask-live.md) is written.
- 22 Dec 2026 — Phase C built and checked. By voice you can ask what's on, add events, and change the name, time, place and reminder of a single event, all through phase B's editor and the calendars shown in Meru. Voice's own reading and writing of the phone's calendar is gone, and the separate Meru Live app no longer asks for calendar permission. The full unit test run passed (app 899, live 361) and lint has no new errors. Two fixes made after it were covered by rerunning the tests they affect.
  Checked on an emulator with made-up Google calendars and a stand-in for Gemini that sent fixed sentences and requests: the consent sheet and Android's permission, picking a calendar for new events, adding, moving, an overlap, two events with one name, an event changed elsewhere before saving and before Undo, Undo, a repeat, an event with guests, a request to delete, voice's switch off, access turned off, and the notification's words. Light and dark, both clocks and large text. The check found two faults, both fixed: a question stayed on the card after it was answered, and “the Thursday one” was heard as one o'clock.
  VOI-R07 and VOI-E13 from PRD 1 are met by sharing one class: the pretend Meru and the real one run the same event rules.
  Still open for phase C: talking to the real Gemini, which decides when to look at the calendar (CAL-R14); a voice change reaching Google and coming back, which needs a real account (CAL-E19); the separate app beside Meru on a phone (VOI-E13); the voice widget's words after an event, covered by unit tests only. “The Thursday one” and a small spacing fix in the consent sheet were not looked at again on the emulator.
- 22 Dec 2026 — Phase C merged to main ([pull request 17](https://github.com/ChiragBangera/meru/pull/17)). It isn't on Play.
- 24 Dec 2026 — Identical events of one calendar are read once (CAL-E21). It was found on a phone: clearing Android's own calendar copy removed part of the extra meetings, and Google sent the rest again without anything that marks them. All 1,818 unit tests pass.
