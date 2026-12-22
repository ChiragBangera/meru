# Ask Meru to plan: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans, inline. Steps use checkbox (`- [x]`) syntax.

**Goal:** Meru Live can say when someone is free, suggest a day or a week, move things when asked, and save or undo it.

**Architecture:** `WeekDraft` puts phase A's `PlanDraft` side by side for several days. `VoicePlan` (app) holds one suggestion, checks every request against the person's words and the days as they are now, and words the answer and the card. Meru Live gets one tool, `plan`, routed like the event tools.

**Tech stack:** Kotlin, Room v27, Compose, JUnit with Robolectric. No new library.

**Spec:** [PRD-4B-ask-meru-to-plan-design.md](../../prd/PRD-4B-ask-meru-to-plan-design.md)

## Global constraints

- `BrainTest.whatIsReadEveryTurnStaysSmall`: instructions and tools together under 15,000 characters, measured with every action offered.
- An answer with its card stays under 8,000 characters (`MAX_ANSWER`).
- No event name, place, calendar name or id in any answer of `plan`. With voice's calendar switch off, no event is read.
- No named topics, sites or test sentences in instructions (`BrainTest.theAssistantIsGivenNoHints`).
- Never the Play app, never a real calendar. Throwaway emulator only. Nothing to Play.
- Database 27, backup format 14.

## Review focus

- “Yes, but …” sets nothing (task 3).
- A swap, where each half lands on the other's old time (tasks 1 and 3).
- A habit due today asked onto a day that has its own (task 3).
- The same yes twice, and Undo after it (task 3).
- An event on the day while voice's switch is off changes no byte of the answer (task 3).

### Task 0: phase A's five mistakes

- [x] Tests in `PlanThingsTest` and `PlanDraftTest`, then the fixes.

### Task 1: several days saved in one step

**Files:** `data/SetPlan.kt`, `data/Repository.kt`, `SetPlanTest`

**Produces:** `data class DayPlan(val day: LocalDate, val items: List<PlanItem>)`, `Repository.setPlans(days: List<DayPlan>, cleared: List<Pair<String, LocalDate>>, lengths: Map<Long, Int>, remind: Boolean, zone): List<SetPlan>`, `Repository.undoPlans(sets: List<SetPlan>): Undone`, `SetPlan.Cleared(before: PlanOverrideEntity)`. `setPlan` and `undoPlan` call them.

- [x] Tests: two days saved and undone together; a habit moved from Tuesday to Thursday leaves Tuesday, and Undo brings it back; a failure in the second day saves nothing.

### Task 2: a draft for a week

**Files:** create `plan/WeekDraft.kt`, `WeekDraftTest`; modify `PlanThings.kt` (`busy: List<Taken>` as events), `PlanDesk.kt` (`look(from, to, counted, busy)`)

**Produces:** `WeekDraft.make(days: List<Facts>)`, `.move(key, to: LocalDate, at: Int?)`, `.placed: Map<LocalDate, List<Placed>>`, `.waiting`, `.leave(key)`, `.check(days: List<Facts>)`.

- [x] Tests: due tasks before their date and first; at most half full, then first that fits; goal sessions on different days with the right minutes; a move changes nothing else; nothing after the due date; the same week gives the same plan.

### Task 3: the rules for a spoken plan

**Files:** create `voice/VoicePlan.kt`, `VoicePlanTest`; modify `VoiceContract.kt`, `VoiceActions.kt`, `LocalMeru.kt`

**Produces:** `VoicePlan.call(args, heard): Outcome`, `.answer(id): Outcome`, `.close()`, `VoiceContract.PLAN = "plan"`.

- [x] Tests: every row of “When something is saved”, “What a move means”, “Your calendar” and “Hard cases”.
- [x] `update_task` on a planned task needs deadline words to change `due_date`; `update_habit` with `when` and a day needs “always” or the like.

### Task 4: Meru Live's side

**Files:** `ActionCatalogue`, `VoiceInstructions`, `ActionResults`, `ActionEvidence`, `Tools`, `TurnResults`, `TalkBackRules`, `LiveSession`, `Conversation`, `LiveCall`, `EventCardView`; tests beside them

- [x] Tests: a suggestion is spoken with talk back off; a set plan is silent; “no” and a tap reach the plan; a bare yes can't do anything else while a suggestion is open; “plan tomorrow” may be asked about; logs keep counts; the size limit.
- [x] A whole conversation, scripted, through `Tools` and the real `VoiceActions`.

### Task 5: the planning page goes

**Files:** remove `PlanDayScreen`, `PlanDayParts`, `PlanDay`, `PlanLines` and what only they use; modify `App`, `MainActivity`, `TodayScreen`, `CalendarScreen`, `HabitNotifier`, `YourDaySheet`, `PlanDaySheets` (hours and reminder stay)

- [x] Tests: the evening reminder with and without voice; “Find another time” moves one thing.

### Task 6: finish

- [ ] All unit tests and lint once. The flow on a throwaway emulator with a stand-in for Gemini.
- [ ] One fresh review of the branch, one round of fixes.
- [ ] `PRIVACY.md`, `ARCHITECTURE.md`, PRD 4, ROADMAP, TRACE. Pull request, then main.
