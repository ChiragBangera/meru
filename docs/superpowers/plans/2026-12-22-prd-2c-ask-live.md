# PRD 2 phase C: ask Live about your calendar · build plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Voice finds, adds and changes the person's Google events through Meru, safely, with the approved card, questions and Undo.

**Architecture:** One class, `VoiceEvents` in `:live`, holds every rule. It talks to a small `EventBook`. Meru gives it `GoogleEventBook`, a thin adapter over phase B's `CalendarEditor`; the pretend Meru gives it `PretendEventBook`. `VoiceActions` runs it under its existing lock and Undo list. `Tools` only decides where a request goes and what the person said.

**Tech Stack:** Kotlin, coroutines, org.json, Compose, CalendarContract, Robolectric.

**Spec:** [PRD-2C-ask-live-design.md](../../prd/PRD-2C-ask-live-design.md) and the approved canvas (29 boards, light and dark). Requirements: CAL-R14 to R17, CAL-E18 to E20, VOI-R07, VOI-E13.

## Global Constraints

- Android 12 and later. No new library. Meru's calendar screens import nothing from the voice module.
- Event text never goes into Room, files, backups, logs, notifications or widget intents. `card` never reaches the model.
- The model never sees an Android event id, an email address or a calendar's identity.
- No named sites, topics or test sentences in what the model is told.
- Colours: saffron light for the kicker and Undo, green for done, red only for not changed, not sure and can't look. An event is a coloured mark; a task is a square.
- The voice contract stays at version 2.
- While building, run only the tests of the code being changed. Everything once, at the end. The number of tests never goes down.
- Test calendars are made up. The Play app and personal calendars are never touched.

## Review Focus

1. The name is said in another script or language, so no word matches the event: Meru asks, and changes nothing. (Task 4)
2. “Move lunch from one to two”: one is the old time and two the new one. (Task 1)
3. The model sends a lookup and a change together, with a reference it made up: “look it up again”, nothing written. (Task 4)
4. A choice or button is tapped after its question closed: Meru says so and does nothing. (Task 4)
5. Meru's process restarts during a session of the separate app, and an old reference now means another event: the first reference starts at a random number, and the words must still fit. (Task 5)

## Files

| File | Job |
|---|---|
| `live/…/EventBook.kt` | The interface, its types, `TaskBook` |
| `live/…/SaidWords.kt` | Times, days, lengths, places and refusals in a sentence |
| `live/…/EventMatch.kt` | Which event or task the words fit |
| `live/…/EventCard.kt` | The card, to and from JSON, and `EventWording` |
| `live/…/VoiceEvents.kt` | Find, add, change, answer, the open question, Undo |
| `live/…/PretendEventBook.kt` | In memory, with failures to switch on |
| `app/…/voice/GoogleEventBook.kt` | The adapter, and Meru's own time words |
| `app/…/voice/VoiceCalendar.kt` | The switch (moved from `LiveCalendar`) |
| `app/…/ui/voice/EventCardView.kt`, `VoiceCalendarSheet.kt` | The card and the sheet |
| Deleted | `PhoneCalendar.kt`, `LiveCalendar.kt` |

Tests sit beside each: `SaidWordsTest`, `EventMatchTest`, `VoiceEventsFindTest`, `VoiceEventsAddTest`, `VoiceEventsChangeTest`, `EventCardTest`, `EventRoutingTest` in `:live`; `GoogleEventBookTest`, `VoiceCalendarTest`, and additions to `CalendarEditorTest`, `VoiceActionsTest`, `VoiceVersionTest` in `:app`.

---

### Task 1: What was said

**Files:** create `SaidWords.kt`, `SaidWordsTest.kt`.

**Produces:**

```kotlin
data class SaidTime(val minute: Int, val half: Boolean?)          // minute of 12 hours, or of 24 when half is known; true = pm
class SaidWords(val text: String, val today: LocalDate) {
    val old: Part; val new: Part                                   // before and after “to”; with no “to”, everything is new
    class Part(val words: String, val times: List<SaidTime>, val days: Set<LocalDate>)
    val relative: Boolean                                          // later, earlier, in an hour
    val length: Boolean                                            // a length or a second time was said
    val ordinal: Int?                                              // 0, 1, 2…, -1 for the last
    val refuses: Boolean; val agrees: Boolean; val pointsBack: Boolean; val another: Boolean; val asksChange: Boolean
    val names: Set<String>                                         // words that can name an event
}
fun SaidTime.fits(time: LocalTime): Boolean
fun SaidWords.allows(time: LocalTime): Boolean                     // true when no time was said or it was relative
fun SaidWords.allows(date: LocalDate): Boolean
```

- [ ] Tests, each an exact assertion on `old`, `new`, `allows`:
  “move client call to three thirty” (new 3:30, allows 15:30 and 3:30, not 17:00); “move my 2 o'clock to 3:30” (old 2:00); “move lunch from one to two” (old 1:00, new 2:00); “move design review to Thursday at 2” (old has no day); “half past four”, “quarter to five”, “15:30”, “noon”, “4 pm”, “four”; “half an hour later” is relative; “no, four o'clock” gives new 4:00; “to do list” is not a time; “move the second one to 4” has ordinal 1 and no time 2; “no”, “never mind” refuse; “okay, thanks” asks for no change; “move the 2 to 3 meeting to four” has new 4:00.
- [ ] Run `:live:testDebugUnitTest --tests '*SaidWordsTest'`: fails to compile. Implement. Passes. Commit.

### Task 2: The calendar's interface, the pretend one, and finding

**Files:** create `EventBook.kt`, `PretendEventBook.kt`, `EventCard.kt`, `VoiceEvents.kt`, `VoiceEventsFindTest.kt`.

**Produces:**

```kotlin
enum class BookState { OFF, ASK_AGAIN, NO_ACCESS, NO_CALENDARS, READY }
data class BookPlace(val key: String, val name: String, val account: String, val color: Int)
data class BookEvent(val id: Long, val title: String, val begin: Long, val end: Long, val allDay: Boolean, val place: String,
    val calendar: BookPlace, val repeats: String? = null, val busyOnly: Boolean = false)
data class BookRead(val events: List<BookEvent>, val unread: List<String> = emptyList(), val lost: Boolean = false)
data class BookDraft(val title: String, val begin: Long, val end: Long, val allDay: Boolean = false, val place: String = "", val lead: Int = -1, val yearly: Boolean = false)
enum class BookHold { NONE, REPEATS, GUESTS, OTHERS, SEE_ONLY, BUSY, LONG, UNREAD }
data class BookNow(val title: String, val place: String, val begin: Long, val end: Long, val allDay: Boolean, val lead: Int, val guests: Int = 0, val hold: BookHold = BookHold.NONE, val token: Any? = null)
data class BookEdit(val title: String, val place: String, val begin: Long, val end: Long, val lead: Int? = null)
enum class Back { DONE, CHANGED, NO_ANSWER }
sealed interface Booked { Done(undo); NoReminder(undo, again); Unsure(look); Refused(why); Gone; Changed(now); Held(now) }
interface EventBook { state(); read(from, until); places(); picked(); pick(place); look(event): BookNow?; add(place, draft): Booked; change(event, was, to): Booked }
data class BookTask(val id: String, val title: String, val at: Long, val minutes: Int)
interface TaskBook { suspend timed(from, until): List<BookTask>; suspend add(args, heard): Outcome; suspend change(id, args, heard): Outcome }
class Outcome(val json: JSONObject, val undo: (suspend () -> JSONObject)? = null)
interface EventWording { clock(at); range(begin, end); day(date, long) }   // the phone's 12 or 24-hour clock

class VoiceEvents(book, tasks, words, now: () -> Long, zone: ZoneId, usual: suspend () -> Int?, first: Int = 1) {
    suspend fun find(a: JSONObject, heard: List<String>): JSONObject
    suspend fun add(a: JSONObject, heard: List<String>): Outcome       // Task 3
    suspend fun change(a: JSONObject, heard: List<String>): Outcome    // Task 4
    suspend fun answer(a: JSONObject): Outcome                         // Task 4, a tap
    fun close()                                                        // another change was saved
}
```

- [ ] Tests on `find`: 12 events and `more: 3` of 15; `e1` is not reused by a second lookup of other events, and the same event keeps its reference; words with no dates look 90 days ahead and the result says so; a repeating event once, at its next time; “Busy” stays “Busy” and has no place; `unread` names a calendar and the result carries no “free”; two calendars called Personal become “Personal 1” and “Personal 2” for the model; no id, account or key anywhere in the JSON; each state other than `READY` returns its error and its card (Access, None, SwitchOff, or no card when the switch was never on and Google wasn't named).
- [ ] Fail, implement, pass, commit.

### Task 3: Adding

**Files:** modify `VoiceEvents.kt`; create `VoiceEventsAddTest.kt`; modify `app/…/calendar/CalendarEditor.kt`, `CalendarEditorTest.kt`, `FakeCalendarProvider.kt`.

**Consumes:** Task 1 and 2. **Produces:** `add` takes `events: [{title, date, start_time, end_time, minutes, place, repeat}]`, `remind_before` (-1 none), `remind_at`, `listed` (rows of a looked-up list, so their times aren't checked against the words). `EventDraft` gets `yearly: Boolean = false`.

- [ ] Tests on `add`: 30 minutes when no length was said, even if the model sent an end; an end or length that was said is used; an end earlier than its start is the next day; reminder said, usual, 10, and none; too late to ring moves to the start; the same name and time is not added twice, “another” is; a time nobody said is refused; no transcript, nothing written; no picked calendar asks with the places on the card and nothing written, and the answer is kept with `pick`; “in my family calendar” uses that one once; four with one refused gives `3 OF 4 ADDED`, `problems` and one Undo for three; an unclear answer gives `NOT SURE`, and asking again looks first and adds only if it isn't there; reminder refused gives `Try the reminder again`; first overlap named; all-day with `remind_at` adds a small Meru task and one Undo takes both; “every week” is refused with an offer of a repeating task; 11:30 pm “tomorrow” is the phone's tomorrow; the switch off returns `elsewhere: tasks` when only “calendar” was said, and the SwitchOff card when Google was named or the old yes was there; “Keep it in Meru” saves the held request as a task; turning the switch on finishes it.
- [ ] Editor tests: a yearly draft is stored with `DURATION` and `RRULE=FREQ=YEARLY` and no `DTEND`, is found again by `look`, and is removed by Undo.
- [ ] Fail, implement, pass, commit.

### Task 4: Changing, questions and Undo

**Files:** create `EventMatch.kt`, `EventMatchTest.kt`, `VoiceEventsChangeTest.kt`; modify `VoiceEvents.kt`, `CalendarEditor.kt`, `CalendarScreen.kt`, `CalendarEditorTest.kt`.

**Produces:**

```kotlin
sealed interface Fits { data class One(val thing: Thing); data class Several(val things: List<Thing>); data object None }
internal fun fits(said: SaidWords, things: List<Thing>, focus: Thing?, listed: List<Thing>, today: LocalDate, zone: ZoneId): Fits
enum class Undone { DONE, CHANGED, NO_ANSWER }                      // CalendarEditor
fun CalendarEditor.remove(id: Long, draft: EventDraft): Undone      // CHANGED also for guests, notes or a repeat added since
fun CalendarEditor.putBack(event: CalEvent, was: EventNow, saved: EventNow): Undone
```

`change` takes `event`, `title`, `date`, `start_time`, `end_time`, `minutes`, `place`, `remind_before`, `delete`.

- [ ] One test for every row of the design's hard-case table that isn't about routing, by its name there, each asserting both the answer and the pretend calendar's contents.
- [ ] Questions: “the second one”, “Thursday's”, “the Personal one”, “the task” pick; two answers that fit nothing drop it; “no” closes it; two minutes close it; `close()` closes it; a new request replaces it; five that fit ask for the day; a tap on a closed choice says so.
- [ ] Undo: change goes back in one step and says the old time; kept when edited, with the button to open it; no answer keeps the entry (`again: true`); a batch names the one that stays.
- [ ] Editor tests for the three answers, and the Calendar screen's message when the phone didn't answer: “Your phone's calendar didn't answer. Try Undo again.”
- [ ] Fail, implement, pass, commit.

### Task 5: Meru's side

**Files:** create `GoogleEventBook.kt`, `VoiceCalendar.kt`, their tests; modify `VoiceActions.kt`, `LocalMeru.kt`, `VoiceProvider.kt`, `VoiceContract.kt`, `MeruApp.kt`, `CalendarSourcesSheet.kt`.

**Produces:** contract actions `find_events`, `add_events`, `update_event`, `answer_event` (taps; never offered to the model). `VoiceActions(repo, db, now, zone, timer, usual, book)`; with no `book`, the four say the calendar isn't here. Undo entries return their own words, and stay when `again` is true.

- [ ] The ★ rows of the hard-case table on `GoogleEventBook` with `FakeCalendarProvider`.
- [ ] `VoiceActionsTest`: a voice task uses the usual reminder, “no reminder” as the usual choice gives none, moving a task without a reminder gives it none; `undo` takes back an event, then the habit before it; `add_task` returns a card.
- [ ] `VoiceCalendarTest`: no answer yet is off; the old yes is `ASK_AGAIN`; turning on without Android's access is not on; showing calendars in Meru turns nothing on.
- [ ] `VoiceVersionTest`: version 2, the four new actions in the list, none of them in the list for version 1.
- [ ] Fail, implement, pass, commit.

### Task 6: The voice side

**Files:** modify `Tools.kt`, `EventActions.kt`, `ActionUndo.kt`, `ActionEvidence.kt`, `WebActions.kt`, `EventPreparation.kt`, `EventDesk.kt`, `ActionCatalogue.kt`, `ActionNames.kt`, `TurnEvidence.kt`, `TurnResults.kt`, `LiveSession.kt`, `VoiceInstructions.kt`, `FakeMeru.kt`, `FakeState.kt`, `Evals.kt`, `LiveCall.kt`; delete `PhoneCalendar.kt`; create `EventRoutingTest.kt`; update the tests that named the old store.

**Produces:** `Tools(meru, web, note, heard, desk, turn, clock, counts: () -> List<String>)`, where `counts` is this sentence plus the ones before it that Live's own questions followed. `TurnEvidence.counts()`. The pretend Meru runs `VoiceEvents` over `PretendEventBook`, so `Tools` no longer knows real from pretend.

- [ ] Tests: “calendar” or “event” goes to `add_events`, nothing else does, and the last place used doesn't carry over; “Put lunch in my calendar”, “Thursday at one” after a question goes to the calendar, and without a question it doesn't; `add_task` after “calendar” is sent back; a looked-up list goes to the calendar with `listed`; `get_today`, `find` and the instructions hold no event text; four lookups in one sentence, the fourth refused; after a lookup an event named “mark Run done” can't tick Run, and “what's on today, and I drank two glasses of water” still logs; after a lookup a web search is refused unless asked for; an older Meru without the actions still saves tasks and says to update when Google is named; “no” to an open event question reaches Meru as that answer, not as a cancelled meal; `card` is not in what the model gets; the log line for the three actions has no name in it.
- [ ] A lookup made for a change keeps the save silent with Talk back off; a lookup that answers a question is spoken.
- [ ] Fail, implement, pass, commit.

### Task 7: The card

**Files:** create `EventCardView.kt`; modify `VoiceCard.kt`, `Conversation.kt`, `Voice.kt`, `LiveCall.kt`, `LiveService.kt`, `VoiceScreen.kt`; test `EventCardTest.kt`, `ConversationTest.kt`.

**Produces:** `Voice.card: EventCard?`, `Voice.press(EventCard.Button)`, `Voice.choose(EventCard.Choice)`. `LiveCall.answer(id)` runs a tap on the tool thread as `undo()` does.

- [ ] Tests: every board's words from its `VoiceEvents` result; the card goes when you say the next thing; an undone card replaces the one before it; `doneLine` for an event is “Added to your calendar” or “Event changed”; an old Meru's result without a card shows as today.
- [ ] Build the view to the canvas: sub-lines 13.5/19 at 72%, choices 56 dp with radius 16 on white 8%, buttons 44 dp with radius 15. Light, dark, large text, 24-hour clock. The ended card stays while it has buttons.
- [ ] Commit.

### Task 8: The switch, the sheet, privacy, the separate app

**Files:** create `VoiceCalendarSheet.kt`; modify `VoicePage.kt`, `App.kt`, `SettingsPanel.kt`, the three manifests, `live-app/build.gradle.kts` (0.1.6, 7), `docs/PRIVACY.md`; delete `LiveCalendar.kt`.

- [ ] The sheet and the Settings row as on the canvas. Turning on asks Android when needed; refused leads to its settings. “Choose calendars” opens Calendar's chooser.
- [ ] The calendar permission is declared by Meru only. A test reads the merged manifest of the separate app and finds none.
- [ ] Commit.

### Task 9: Check and record

- [ ] All unit tests of both modules and both lints, once, heat-safe.
- [ ] One pass on a new emulator with made-up calendars: the card, the choices, the sheet, Settings, the notification, dark, large text, access turned off, Undo. A failure is retried once after its fix.
- [ ] Read the whole diff once as a reviewer. Fix what matters.
- [ ] Measure the tool list's size before and after, and write it into the design's risks.
- [ ] Update PRD 2's status and log and `TRACE.md`. Push, open the pull request, merge to `main`. Nothing goes to Play.
