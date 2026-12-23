# Coverage of the 21 December planning conversation

**Planning record · 21 Dec 2026 · PRD 1 verification added 22 Dec 2026**

[Roadmap and status rules](ROADMAP.md) · [1 Voice](PRD-1-voice-brain.md) · [2 Calendar](PRD-2-one-calendar.md) · [3 Feeds](PRD-3-calendar-feeds.md) · [4 Planning](PRD-4-plan-day-week.md)

## Reading the record

The scope is the owner's 21 December request, the replies and follow-ups supplied with it and the existing roadmap. The final instruction limits this work to that day's discussion. No older backlog has been imported. Current behaviour below is based on source review at `7a8895b`. Device verification remains open.

- **Agreed** records a direction the owner accepted. It does not mean the entire draft is approved.
- **Requested** records an outcome the owner wants. Its detailed design still needs review.
- **Proposed** identifies a recommendation, a test threshold or a suggested scope limit.
- **Finding** distinguishes an existing capability or limitation from a requested change. A device report remains unverified until reproduced.
- **Open** indicates a decision with alternatives in the named PRD. **Excluded** preserves a direction considered and set aside.

Every requirement and edge case has its own status in its product document. This index locates them and records why they exist. The [roadmap](ROADMAP.md) is the release board. All 59 requirements and 73 edge cases start at Todo, including conditional options in the notes decision. No test run is implied.

## Six roadmap questions at a glance

**Already agreed** — Meru is the main view. Google stores its events. Meru keeps its tasks and habits local. Timed tasks have a start and end. Widget actions open the right place in the app. Apple is excluded. The owner wants repeated evidence before any consent fix.

| Roadmap question | Current recommendation | What changes if the owner chooses differently |
|---|---|---|
| 1 · [Reminder cycle](PRD-2-one-calendar.md) | Pick one lead from 30, 15, 10 and 5 minutes, with Off available. | A sequence needs multiple local alarms, provider limit handling and an explicit list of alerts to edit or cancel. |
| 2 · [When Live asks](PRD-2-one-calendar.md) | Ask on the first eligible new item, remember an explicit default and allow overrides. | Asking for every new item adds a voice turn. A batch still needs a clear rule for applying the answer. |
| 3 · [Consent evidence](PRD-1-voice-brain.md) | The owner settled the need for repetition. The proposed threshold is two independent failures of the same full-path check in at least three fresh trials. | Requiring a naturally generated attempt as well would extend evaluation. Keep forced attempts, natural attempts and saved changes separate in either case. |
| 4 · [Who refreshes feeds](PRD-3-calendar-feeds.md) | Google manages the subscription. Meru helps find, add and verify it. | A phone-managed reader needs a separate decision about background networking, storage, cross-device limits and refresh frequency. |
| 5 · [Who finds time](PRD-4-plan-day-week.md) | Decided 22 Dec 2026: Meru works out the free time and makes the plan on the phone. Voice changes it. | Allowing wider model proposals would require additional disclosure and rejection of invalid times. Local validation before saving remains essential. |
| 6 · Notes | Dropped by the owner on 23 Dec 2026. Meru's own notes stay as they are. | None. |

## Calendar, tasks, habits and reminders

| Conversation point | Disposition and interpretation | Requirements | Proof cases |
|---|---|---|---|
| Are there two calendars? Which one creates tasks? | Finding. The Meru tab uses local items. Live can add a Meru task or a phone event. A Google Tasks integration is absent. | CAL-R01, CAL-R07, NTE-R08 | CAL-E02, CAL-E15, NTE-E09 |
| Can Meru edit existing Google events or just events it added? | Finding and request. Current real voice editing rejects both. Future eligible single events use actual account and event rights, regardless of creator. Narrow undo is distinct from general deletion. | CAL-R08, CAL-R09, CAL-R14, CAL-R16 | CAL-E09, CAL-E10, CAL-E11, CAL-E20 |
| Keep, merge, mirror or retire the Meru calendar? | Agreed. Keep Meru as the main view. Show Google events through Android and let Google manage account sync. No separate event mirror. | CAL-R01, CAL-R03, CAL-R04, CAL-R05 | CAL-E04, CAL-E06, CAL-E07 |
| Google only. Apple was withdrawn. | Agreed. Select Google calendars already on the device. No Apple scope, new Meru account or separate cloud backend. | CAL-R02, CAL-R06 | CAL-E01, CAL-E02, CAL-E03 |
| What syncs, where, when and how much? | Requested. Bound reads by visible dates. Refresh on relevant changes and return. Distinguish account availability, device read, write result and cloud propagation. | CAL-R02, CAL-R04, CAL-R05, CAL-R11 | CAL-E03, CAL-E05, CAL-E06, CAL-E07, CAL-E13 |
| What happens when visibility, permission and editability differ? | Requested. Separate read from write, provider rights from app grants, and app visibility from widget titles, Live sharing and planning. | CAL-R02, CAL-R05, CAL-R06, CAL-R15 | CAL-E01, CAL-E02, CAL-E08, CAL-E11 |
| Also copy habits and timed tasks to Google? | Agreed after discussion. Keep both local. A person can deliberately create a Google event. Preserve task and habit semantics, privacy and alert ownership. | CAL-R07, CAL-R08, CAL-R13, PLN-R08 | CAL-E15, PLN-E13, PLN-E15 |
| A timed Meru item is simply a task from one time to another. | Agreed. Round-trip start and duration, preserve existing tasks and use correct event ends. | CAL-R07, CAL-R09 | CAL-E05, CAL-E09, CAL-E15 |
| Day, Week, Month and Plan tomorrow should make a useful combined schedule. | Requested. Use the same occurrence and overlap rules on every surface. | CAL-R03, CAL-R04, CAL-R17 | CAL-E04, CAL-E05, CAL-E06 |
| Can it be as convenient as Google Calendar? | Requested. Measure direct contextual access, read/edit round trips, source clarity, conflict visibility and alert outcomes. No blanket claim of feature parity. | CAL-R07, CAL-R09, CAL-R12, CAL-R17 | CAL-E09, CAL-E16, CAL-E17 |
| Pre-reminders in Planned, task entry, events and voice | Finding and request. Lead-time support already exists in data and some voice paths. Add a shared choice across creation surfaces and preserve prior alerts. | CAL-R10, CAL-R11, CAL-R13, CAL-R14 | CAL-E12, CAL-E14, CAL-E15, CAL-E19 |
| Cycle 30, 15, 10, 5. Allow declining. Ask when new. | Agreed presets and opt-out. Open Q1 and Q2 on one versus multiple alerts and first-use versus each creation. Distinguish Off, at-start and no alert. | CAL-R10, CAL-R13, CAL-R14 | CAL-E14, CAL-E19 |
| Widget is light despite Meru Dark. | Reported defect F-1. Separate installed appearance from fixed picker preview. Preserve both light and dark throughout calendar design. | CAL-R12, CAL-R17 | CAL-E17, F-1 below |
| Widget plus, precise day, time or item routing, editing in app | Agreed. A tap opens the exact relevant Meru surface. No inline widget editor. | CAL-R12 | CAL-E16, CAL-E17 |
| Which tools can act, where did it save and can it undo? | Requested. Use source-aware lookups, a scoped proposal and confirmed receipt. Preserve failure and partial outcomes. | CAL-R14, CAL-R15, CAL-R16 | CAL-E12, CAL-E13, CAL-E18, CAL-E19, CAL-E20 |

## Subscriptions, discovery and import

| Conversation point | Disposition and interpretation | Requirements | Proof cases |
|---|---|---|---|
| Already follows Formula One and MotoGP through Google | Requested. Discover existing calendars first. Subscription in the account does not prove the phone exposes it. | FED-R01, FED-R02 | FED-E01, FED-E02, FED-E03 |
| New seasons and changing schedules should update | Requested. Verify coverage and cancellations after device sync. A single-year address may need replacement. Refresh timing belongs to the publisher and Google. | FED-R06, FED-R07 | FED-E04, FED-E05, FED-E06 |
| What is the calendar format? Can it import? | Requested. Distinguish iCalendar data, a live URL, a static file and a list of dates. Meru doesn't open files itself (PRD-3 Q5). Built: Meru looks inside a live link, and adds a list of dates once after you see them. | FED-R03, FED-R04, FED-R05 | FED-E08, FED-E09, FED-E12 |
| Discover sources with Tavily and Meru Live | Built for calendars of any kind. Search only with permission. Show publisher evidence and coverage. A returned link cannot instruct Meru to save anything. | FED-R03, FED-R08, FED-R10 | FED-E02, FED-E07, FED-E08 |
| Google subscription or a Meru-managed feed reader? | Decided 22 Dec 2026: Google follows the link and Meru helps (PRD-3 Q1). Guidance, device recheck and a visible pending state. No promise of one-tap subscription. | FED-R02, FED-R04, FED-R07 | FED-E03, FED-E04, FED-E12 |
| Remove, hide, edit or plan around read-only events | Built. Distinguish account unsubscribe from display preferences and reserving time. An individual import needs deliberate review. | FED-R05, FED-R06, FED-R09, FED-R10 | FED-E09, FED-E10, FED-E11 |

## Day, week and goal planning

| Conversation point | Disposition and interpretation | Requirements | Proof cases |
|---|---|---|---|
| Live should see enough of the real day and week to plan | Requested. Use complete bounded availability, selected sources and overlap information. No unbounded transfer of a full calendar. | PLN-R01, PLN-R02, PLN-R10 | PLN-E04, PLN-E05, PLN-E14 |
| Work 09:30–18:30, plan remaining time to 23:30 | Requested example. Preserve work and rest. Illustrate exact free intervals, realistic buffers and a request that cannot fit. | PLN-R01, PLN-R03, PLN-R05 | PLN-E01, PLN-E02, PLN-E03, PLN-E06 |
| Gemini proposes freely or Meru calculates usable time? | Decided 22 Dec 2026 (PRD-4 Q1): Meru makes the plan on the phone, voice changes it, and Meru checks again before every change. | PLN-R02, PLN-R03, PLN-R07 | PLN-E02, PLN-E05, PLN-E10 |
| Help progress toward a goal across a week | Requested. Distinguish planned, completed and remaining effort. Respect eligible habit windows and focus. | PLN-R04, PLN-R11 | PLN-E07, PLN-E08, PLN-E16 |
| Slot things in and out. Keep focus and adjust when the day changes. | Requested. Revise individual suggestions, preserve pinned choices and show what cannot fit. A calendar conflict triggers review. | PLN-R05, PLN-R06, PLN-R12 | PLN-E06, PLN-E09, PLN-E10, PLN-E13, PLN-E17 |
| A proposed plan should be explainable, reversible and safe. | Proposed safeguards. Require a current decision. Save only the selected subset and recover partial changes. | PLN-R07, PLN-R08, PLN-R09 | PLN-E09, PLN-E11, PLN-E12, PLN-E13 |
| Possible anonymous Google Busy hold for focus | Proposed in prior reply. Deferred until separately approved. An accepted plan alone cannot publish private work. | PLN-R08 | PLN-E15 |
| Expanded data shared with Gemini | Requested scope decision. Minimize fields, review Title and Busy permissions, retention and disclosure before release. | PLN-R10, CAL-R06 | PLN-E14, CAL-E08 |

## Notes and Google products

Dropped by the owner on 23 Dec 2026. The rows below keep what was asked that day. The `NTE` requirements are closed, not planned.

| Conversation point | Disposition and interpretation | Requirements | Proof cases |
|---|---|---|---|
| Can Live read or edit Google Keep? | Finding. Personal Keep integration is unsupported by the reviewed API. Managed access also has operation limits. | NTE-R01, NTE-R03 | NTE-E01, NTE-E02 |
| Can it edit other Google products? | Finding. Separate product, account, permission and operation reviews are required. A calendar grant supplies no general Google access. | NTE-R08 | NTE-E01, NTE-E09 |
| Notes already exist or do we need a separate product? | Finding and open Q6. Local notes appear in Day log and task descriptions stay separate. A general notes library remains optional. | NTE-R01, NTE-R02, NTE-R06, NTE-R07 | NTE-E03, NTE-E07, NTE-E08 |
| One-way Keep handoff | Proposed option only. User selects a receiver. No promise of saving or later synchronization. | NTE-R03, NTE-R04, NTE-R05 | NTE-E04, NTE-E05, NTE-E06 |

## Voice architecture, verification and delivery

| Conversation point | Disposition and interpretation | Requirements | Proof cases |
|---|---|---|---|
| Put Gemini behind an interface so it can be replaced | Requested. Separate protocol, session lifecycle, action policy and storage. Prove with a second scripted adapter before considering another vendor. | VOI-R01, VOI-R03, VOI-R04 | VOI-E10, VOI-E12, VOI-E14, VOI-E15 |
| Large mixed files, including Brain and FakeMeru | Requested. Split by responsibility and preserve the real event preparation path. Stage further large-file work only where a feature touches it. | VOI-R05, VOI-R07, VOI-R10 | VOI-E08, VOI-E12, VOI-E13 |
| Is the model checking its own description when words are missing? | Source finding. Fallback exists. Measure wordless paths, stale context, authorization and persisted effects independently. Frequency is unknown. | VOI-R02, VOI-R06 | VOI-E01, VOI-E02, VOI-E03 |
| Does “I don't want a new habit” or “no, don't add that” count as yes? | Source finding. Broad habit-creation checks differ from the short yes list. A matching word does not demonstrate a final unwanted write. | VOI-R02, VOI-R06 | VOI-E04, VOI-E05, VOI-E06, VOI-E07 |
| Test several times before fixing either gap | Owner instruction. Repeat independently with controls. Preserve the earlier recommendation in the roadmap as history. No immediate consent change is authorized by it. | VOI-R01, VOI-R02, VOI-R11 | VOI-E01 to VOI-E07 |
| Protect current behaviour and maintain clear user communication | Requested. Verify integrated, standalone and fake outcomes, duplicates, errors, privacy, performance and accurate receipts. | VOI-R04, VOI-R08, VOI-R09, VOI-R11, VOI-R12 | VOI-E09, VOI-E10, VOI-E11, VOI-E13, VOI-E14, VOI-E15 |
| Tools should fit the architecture | Requested. Reuse a common evidence, permission, capability and results boundary for calendar, discovery, planning and future notes. | VOI-R05, VOI-R06, CAL-R15, FED-R10, PLN-R07, NTE-R03 | VOI-E08, VOI-E12, CAL-E18, FED-E07, PLN-E09, NTE-E08 |
| Each product needs goals, requirements, modules, tasks, phases and clear status | Requested. The five linked drafts own product detail. The roadmap owns sequencing, canvas approval and release criteria. | All five requirement tables | Every product's edge-case table and dated log |
| Finish each PRD's edge cases before marking it done | Agreed. Require passing evidence or a specific written owner deferral. Keep failures, retries and incomplete coverage visible. | [Roadmap gates](ROADMAP.md) | Evidence format below |
| Only today's material, preserve existing PRDs, no code yet | Agreed scope. Existing roadmap retained. The missing linked drafts and index are supplied. Earlier requests and later unspecified improvements remain outside this set. | Documentation review only | Scope and link checks only |

## Existing widget reports carried from the roadmap

These are pre-existing entries in the board, separate from new product scope. F-2 comes from that board alone. No additional bug or product work has been assumed.

| Item | Existing status | Reproduction evidence needed | Acceptance for a future fix |
|---|---|---|---|
| F-1 · Installed widgets are light when Meru is Dark | Fixed 22 Dec 2026. A Calendar widget already on the home screen followed Light and Dark correctly, even with Meru closed. The previews in the launcher's widget list were always light. On Android 15 and later they now use Meru's Light or Dark, also right after an update; before that, and for System and Scheduled, they follow the phone. Widgets also turn at Scheduled times, by unit test only. Seen on an emulator with Meru Dark on a light phone. | Record app theme, system theme, actual placed widget, size, launcher and picker preview separately. Compare fresh placement with existing instances, a live Appearance switch, scheduled transition, resize, restart and day rollover. Check Calendar and other affected Meru widgets. | Explicit Dark works even with a light phone. Light, System and Scheduled match the app at refresh. Content remains legible. Record preview limitations separately. A dark preview alone cannot close this issue. |
| F-2 · 2×2 voice widget wraps “1 pm” | Fixed 22 Dec 2026 with a non-breaking space, covered by a unit test. Not yet looked at on an installed widget. | Use the smallest supported width, both clocks, long and short times, font scale, launcher resize and both themes. | Time and suffix stay readable together without clipping the action or obscuring status. Verify on an installed widget. |

## Keeping status accurate

For each future change record the product ID, requirement and edge IDs, old and new status, date, owner, build or revision, test fixture or device, expected and observed result, evidence location, remaining risk and next action. Use synthetic data. Attach no raw voice sessions, personal calendars, account identifiers, keys or private feed links to public records.

| Situation | How to record it |
|---|---|
| No implementation, only a decision or source review | Leave rows Todo. Label the decision separately. |
| Implementation in progress or ready for verification | Use Building or Built. A failing, skipped or inconclusive check remains open with its reason. |
| Verified | Use Tested only with passing evidence for all applicable paths. A simulated provider result cannot establish a Google round trip. A written regex check cannot establish a saved change. |
| Owner defers a case | Retain the row with the existing status. Record owner, date, reason, destination and re-entry condition in both logs. A deferral is never a passing test. Required P0 scope needs explicit re-approval if it changes. |
| Conditional decision such as notes | Record the chosen option and written disposition of other branches. No feature release is claimed for an option that stays unbuilt. |
| Phase or product changes stage | Update PRD tables, dated status log and roadmap board together. Identify gate failures, next action and the supporting review or release. Close the full product only after all phases meet the original rules. |

## Status log

- 21 Dec 2026 — Reconciled the supplied discussion against the roadmap. All five drafts have requirement and case IDs. Scope remains documentation only. No feature, fix or test has advanced to a delivery stage.


## PRD 1 implementation record

On 22 Dec 2026 the owner-approved development work moved from Draft to Checking. The [PRD 1 tables](PRD-1-voice-brain.md#requirements) preserve every original ID. See [evidence by requirement and case](../voice-brain-verification.md#coverage) for changes from Todo, the test and host used, the original failures and outstanding work. The original source findings above apply to the reference revision. A forced model request demonstrates how the app handles it. It cannot estimate how often Gemini makes the request in conversation.

## PRD 2 phase C implementation record

On 22 Dec 2026 phase C moved CAL-R14, CAL-R15, CAL-R16, CAL-E18, CAL-E19, CAL-E20, VOI-R07 and VOI-E13. Made-up calendars only.

| ID | Status | Evidence |
|---|---|---|
| CAL-R14, CAL-E19 | Built | `VoiceEventsFindTest`, `VoiceEventsAddTest`, `VoiceEventsChangeTest`, `GoogleEventBookTest`; emulator check with a stand-in for Gemini. With the real Gemini and a real Google account, 23 Dec 2026: one event added, found and moved twice. The new event and its last time reached Google. |
| CAL-R15, CAL-E18 | Tested | `SaidWordsTest`, `EventRoutingTest`, `EventTurnTest`, `VoiceEventsChangeTest`: the words said, the event as it is now, and references the model can't make up. |
| CAL-R16, CAL-E20 | Tested | `CalendarEditorTest`, `VoiceEventsAddTest`, `VoiceEventsChangeTest`, `GoogleEventBookTest`; Undo after an outside change on the emulator. |
| VOI-R07 | Tested | Both hosts run `VoiceEvents`; `FakeMeruTest` and `GoogleEventBookTest` cover its two calendars. |
| VOI-E13 | Built | `HostContractTest`, `CalendarPermissionTest`. The separate app beside Meru passed on a phone, 23 Dec 2026: a lookup, a change and Undo. |

## PRD 4 phase A implementation record

On 22 Dec 2026 phase A moved PLN-R01 to PLN-R09, PLN-R12, PLN-E01 to PLN-E06, PLN-E08, PLN-E10 to PLN-E13 and PLN-E17. Made-up tasks, habits and calendars only. “Building” means phase A's part is tested and phase B or C has the rest.

| ID | Status | Evidence |
|---|---|---|
| PLN-R02, PLN-E04, PLN-E05 | Tested | `PlanThingsTest`, `PlanDayTest`: what takes up time counts whenever it began, and a calendar that couldn't be read is never taken for free time. |
| PLN-R03, PLN-E01, PLN-E02, PLN-E03 | Tested | `DayRoomTest`, `PlanDraftTest`: the evening example to the minute, overlaps, midnight, clock changes and times that have passed. |
| PLN-R08, PLN-E13, PLN-E17 | Tested | `SetPlanTest`, `PlannedTimeAndDueTest`, `TaskTimeTest`: the due date, the usual plan and what was done stay as they were. |
| PLN-E08 | Tested | `PlanThingsTest`: done, paused, resting, off and running aren't offered. |
| PLN-E10 | Tested | `PlanDraftTest`, `PlanDayTest`, `PlanClashTest`; a meeting moved under an open draft on the emulator. |
| PLN-E11, PLN-E12 | Tested | `SetPlanTest`, `PlannedReminderTest`; a save made to fail, and Undo, on the emulator. |
| PLN-R01, PLN-R04, PLN-R05, PLN-E06 | Building | `PlanDraftTest`, `PlanLinesTest`, `PlanWordsTest`. The week is phase B. |
| PLN-R06, PLN-R07, PLN-R09 | Building | `PlanDayTest`, `SetPlanTest`. By voice is phase C. |
| PLN-R12 | Building | The 25 drawings against the emulator, in light, dark, large text and 24-hour. The week and voice are still to draw. |

## PRD 4 voice planning implementation record

On 23 Dec 2026 planning became an ability of Meru Live. This moved PLN-R01, PLN-R04 to PLN-R07, PLN-R09 to PLN-R12, PLN-E06, PLN-E07, PLN-E09, PLN-E14 and PLN-E16 to Tested or Built. `PlanDayTest` and `PlanLinesTest`, named above, went with the page. What they proved about saving and calendars is in `VoicePlanTest`, `PlanDeskTest` and `SetPlanTest`.

| ID | Status | Evidence |
|---|---|---|
| PLN-R01, PLN-R04, PLN-R11, PLN-E06, PLN-E07, PLN-E16 | Tested | `WeekDraftTest`, `PlanThingsTest`: a goal spread over Monday to Sunday, what's done and set taken off, what has no room named, one day changed and the rest kept. |
| PLN-R05, PLN-R06, PLN-R07, PLN-R09, PLN-E09 | Tested | `VoicePlanTest`, `PlanTurnTest`: suggestion, change, a new yes, checking again before saving, Undo, by speech and by tap, through the same tools the model calls. |
| PLN-R10, PLN-E14 | Tested | `VoicePlanTest`: with voice's calendar switch off nothing is read and nothing is said about it; no event name in any answer. `BrainTest` keeps the text sent each turn under its limit. |
| PLN-E15 | Building | A plan is never written to Google: `SetPlanTest` saves in Meru only. That Meru says so and offers an event has not been tried with the real Gemini. |
| PLN-R12 | Built | The voice card on a throwaway emulator with a stand-in for Gemini, 23 Dec 2026: a day, a week, a change, yes and Undo. The same with the real Gemini on a phone, 23 Dec 2026. |
| PLN-E10 | Tested | `PlanClashTest`, `PlanDeskTest`: “Find another time” moves only what the meeting landed on. |
