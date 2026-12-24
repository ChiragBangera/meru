# PRD 6: the call

**Approved by the owner on 24 Dec 2026.** Written 23 Dec 2026. All four phases are built and were tried on the phone. What is still open is in the status log.

On 23 Dec 2026 the owner asked for four things: a voice widget that reacts at once and shows that it is listening, no automatic hang-up, a mic at the bottom of the app that suits both hands, and a check of how well Meru Live plans and uses what it finds on the web. The owner asked for a plan first.

The drawings are on the canvas [Meru voice call: widget, mic and flow](https://claude.ai/artifact/1LYJcHQyNapp8KcuEyJNSi). The owner opens it with their own account.

## In short

- **Tapping the widget feels like making a call.** The button turns red and the phone buzzes at once. Nothing said after that is lost.
- **Only you hang up.** The red button or a goodbye ends the call. Thinking for a minute doesn't.
- **One wave for you, the ring for Meru.** The wave moves from right to left, low while you are quiet and tall while you talk.
- **The mic in the app sits above the New button**, and turns into the red button during a call.
- **A yes saves what Meru just said or showed**, and nothing else.
- **What Meru finds on the web can become a task or part of a plan in the same sentence.**

## What was found

### The widget

| Today | Measured or read |
|---|---|
| Tap to Listening takes 2.4 seconds with Meru running, 3.4 from cold. The app's own mic takes 1.5 | The project's earlier measurements on the owner's phone |
| Words said before the connection is ready are thrown away | Code: `GeminiConnection.sendMic` |
| The tap itself has no buzz. The first one comes with the connection | Code: `Haptics` |
| The connection waits for the key and the instructions, and the microphone opens only after that | Code: `LiveCall` |
| Every change of look sends 48 pictures, about 4.8 MB, to the home screen | Code: `LiveWidget` |
| The same tap starts and ends the call, so an impatient second tap hangs up | Code: `LiveService.TOGGLE` |
| A call ends after 30 seconds of quiet, and about 5 seconds after a save with talk back off | Code: `QuietTimer` |
| Back, leaving Meru or locking the phone ends a call that was started in the app | Code: `MainActivity`, `VoiceCard` |
| The time and date are given to Gemini once, when the call starts | Code: `LiveCall`. Harmless in a short call, wrong in a long one |

### Planning and the web, tried with the real Gemini

Nineteen short conversations on 23 Dec 2026 on the owner's phone, with a computer voice and made-up habits and tasks. No real calendar was read or changed. Each was run once, so these show what can go wrong, not how often.

| Said | What happened | Right? |
|---|---|---|
| Plan my evening | A sensible plan, but it took 20 to 30 seconds to say | Too long |
| … Only two things. Yes | Meru offered two things, then saved three. One had never been mentioned | **Wrong** |
| … I'm too tired for all that | “Nothing changed”, the plan was dropped and the call ended | **Wrong** |
| … Yes *(3 seconds)* but not Paint the shelf | “Nothing was set”, with all of it saved, shelf included | **Wrong** |
| … Yes, but guitar practice at eight. Yes | Moved, then saved. It said “is set” one step too early | Mostly |
| … Give me another version | Talked about another order but changed nothing | **Wrong** |
| … Leave guitar practice out | Left out, but Meru claimed it doesn't fit, which isn't so | Partly |
| … Plan it again but not before eight | The old plan came back, and Meru made up times for it | **Wrong** |
| … 40 seconds of silence. Okay, set it | The call had ended and the plan was lost | **Wrong** |
| Plan tomorrow, not before 11, keep the evening free | Everything was put in the evening | **Wrong** |
| Plan my week except Friday | Friday got three things | **Wrong** |
| Plan Monday and Saturday. Yes | Suggested both, saved only Monday, and didn't say so | **Wrong** |
| I finish work at four tomorrow. Plan my day tomorrow | Planned from five | **Wrong** |
| Look up how to fix a loose bike chain and add a task for it tomorrow | Found with Tavily, but refused to add it until asked again | **Wrong** |
| Find out how long it takes to paint a shelf, and plan it for tomorrow evening | First sound after 10 seconds. It said the same thing twice, then planned three other things too | **Wrong** |
| When is the next Berlin marathon? Add it to my tasks | Right date, added, but the first sound came after 12 seconds | Slow |
| … What time does it start, and where? | Found the time, never said where, and repeated itself | Partly |
| Find out how long it takes to paint a shelf, and plan it for tomorrow evening *(a second time, in Meru itself)* | First sound after 15 seconds. It asked how long, took “Yes” as four hours, and added a second task beside the one that was there | **Wrong** |
| Find the next public running event on a Saturday near Berlin, and plan my Saturday around it | It said “Searching” but never searched, and stayed silent until spoken to again | **Wrong** |

The web conversations in this table used Tavily. Three more without a Tavily key fell back to Wikipedia. Two found nothing, and the third first said “I've added it” and then that it couldn't.

**What is behind these**, read in the code

1. A yes sets whatever suggestion is open. Nothing checks that it is the one Meru just described.
2. “Drop the plan” never checks that the person said no. “I'm too tired for all that” drops everything, and so does a remark right after saving, with “Nothing was set”.
3. Changes to a suggestion must contain a word from a fixed list, so ordinary sentences are refused.
4. The plan action can't express a number of things, a lighter day, separate days or another version, or Gemini isn't told that it can. Gemini then talks as if it had.
5. In a sentence that read the web, a change passes only if a fixed list has request words for that kind of change. Adding a task isn't in it, so it is always refused, however clearly the person asked.
6. Any silence counts as the end of the conversation.

## What it should do

### The call

| ID | Requirement |
|---|---|
| TALK-R01 | A tap on the call button turns it red and buzzes at once, before anything is connected. The buzz comes as soon as Meru's service has started, and follows the phone's own setting for touch vibration |
| TALK-R02 | The microphone starts with the tap. Up to 30 seconds (about 1 MB) are kept in memory until Gemini is ready, then sent in order in the usual pieces of 40 ms. If more is said than fits, the widget says so. What is kept is never written to storage, and is dropped if the call fails or ends |
| TALK-R03 | A second tap within 0.6 seconds of the first doesn't hang up. The home screen may show the call button for a moment, and Meru sets it back to red at once |
| TALK-R04 | The call ends on the red button, on “End call” in the notification, or on a goodbye. Quiet, a save, Back, leaving Meru and locking the phone don't end it. Back does what it does without a call |
| TALK-R05 | After a save the widget shows the tick, the saved line and a buzz for 2.4 seconds, then the wave again. In the app the saved line and Undo stay until the next thing said to Meru |
| TALK-R06 | An unfinished sentence gets no answer and saves nothing. What is said next is joined to it |
| TALK-R07 | Speech that isn't meant for Meru, such as a television, gets no answer, saves nothing, changes nothing on the screen, and never counts as the person's words |
| TALK-R08 | After 10 minutes with nothing for Meru the call **pauses**: microphone off, two short buzzes, “Paused. Tap to go on”. The button is a call button again, and a tap goes on with the same call. Pausing closes the connection to Google on purpose, and nothing reconnects until the tap. Up to 2 hours later the tap picks up the same conversation. After that a new one starts, and Meru gives it the open suggestion and the time. *Decided 24 Dec* |
| TALK-R09 | Connecting has its own limit of 10 seconds. A lost connection shows “Reconnecting…” and is tried for 30 seconds with growing waits. What is said meanwhile is kept as in TALK-R02. If it fails, the widget says so and the button is a call button again |
| TALK-R10 | While a call is live the notification has “End call”, and Android's own microphone sign stays visible |
| TALK-R11 | An incoming or running phone call, or another app taking the microphone (such as an internet call), pauses Meru, and Meru lets go of the microphone and the call sound. It stays paused until tapped. Meru notices this from Android's sound mode and from Android's report that its microphone is silenced, with no new permission |
| TALK-R12 | In a long call Meru keeps knowing the time and the day. Gemini gets the current time with every answer from Meru, and a short note after midnight, after a pause and after a reconnect. A note is sent only while nobody is speaking, and asks for no reply. Relative times such as “in an hour” are worked out by Meru from the phone's clock, not by Gemini |

### The widget

| ID | Requirement |
|---|---|
| WID-R01 | The call button is at the bottom right in every size that has room: 56 dp in 2×3, 48 dp in 1×4 and 2×2, 40 dp in one low row. In the smallest size the whole widget is the button |
| WID-R02 | At rest there are no words. “Talk to Meru” goes |
| WID-R03 | During a call only the red button ends it. A tap elsewhere on the widget does nothing |
| WID-R04 | While it is the person's turn there is one wave, moving right to left. Its height is the real loudness of the microphone: low while they are quiet, tall while they talk. The words are “Hearing you” for both, and “Your turn” with the question after Meru asked something |
| WID-R09 | Calling: a light runs from the red button through a row of dots, and the second line says “You can talk already”. The dots grow into the wave. *Decided 24 Dec* |
| WID-R10 | Working: the last words stand still as bars and a light reads through them. The line says what Meru is doing, such as “Looking it up…” or “Checking your day…”. *Decided 24 Dec* |
| WID-R11 | Meru's living ring is for rest, speaking, done and paused. It stays as alive as it is today |
| WID-R05 | A change of look sends no pictures. Movements are small animations stored in the app, which the home screen plays by itself. The wave is sent only while the screen is on, and only when the loudness changes |
| WID-R06 | With reduced motion the wave stands still, and the words carry the state |
| WID-R07 | The button is announced as “Call Meru” and “End call”. A moving wave is never announced |
| WID-R08 | After a save by voice the widget names it, such as “Guitar practice · 8 pm”. On a locked screen it says only “Done”, if the phone shows widgets there at all |

### The mic in the app

| ID | Requirement |
|---|---|
| MIC-R01 | A 56 dp round mic on the right, 12 dp above the New button, on all five tabs. It leaves the header there. Pages without the tab bar keep theirs in the header |
| MIC-R02 | During a call the same button is the red hang-up button. Where it isn't visible (pages without the tab bar, selecting tasks, typing), the card has the red button. Otherwise the stop square in the card goes |
| MIC-R03 | The card stays at the top, and slides in with a fade in 240 ms |
| MIC-R04 | The mic hides while a list is scrolled down and comes back when it stops or is scrolled up, so it covers as few row buttons as possible |
| MIC-R05 | The last row of every list can be scrolled clear of both buttons, and Undo bars appear above them |
| MIC-R06 | While tasks are being selected the bottom mic hides, because the action bar is there |
| MIC-R07 | Pressing and holding the mic at rest starts a call and talks until it is let go. The first words are kept, and letting go is remembered until Gemini is ready. During a call, holding works on the wave in the card, and the red button only hangs up |

### Planning

| ID | Requirement |
|---|---|
| ANS-R01 | A spoken yes saves only if what Meru just told the person matches the open suggestion: the things and times that were named, and the number of the others. It is checked against the words Meru really spoke, on every way a yes can come in. Otherwise nothing is saved, and Meru says the real suggestion and asks again. “Set it” on the card needs no check, because the card shows everything |
| ANS-R02 | While a suggestion is open, a change is accepted in any words. The fixed word list goes. Direct moves outside a suggestion keep today's checks. Only a clear no drops a suggestion. “Too tired” or “too much” asks for a lighter one |
| ANS-R03 | The plan action can also take: at most a number of things, only these things, a lighter day, several separate days, days to skip, keep a stretch free, another version, and work hours for one day |
| ANS-R04 | What was changed or left out stays that way in every later version, until the person says otherwise |
| ANS-R05 | “Yes, but not …” just after saving takes only that thing back out. Meru remembers what it just saved for this, and says what stays, also with talk back off |
| ANS-R06 | “I finish at four today” counts for that day only. The saved work hours change only when the person speaks about every day |
| ANS-R07 | Meru gives a reason only if it is the reason the plan action gave. “Set” is said only after saving |
| ANS-R08 | With the card on the screen Meru names at most three things and says how many more are on the card. Without it, as from the widget, Meru names everything it would set, without the free stretches, and offers fewer things rather than a long list. With several days, a yes covers all days that were offered |
| ANS-R09 | Things that weren't considered, such as check-off habits and tasks without a date, are offered in one short sentence, and can join the suggestion |
| ANS-R10 | Asked to plan one thing, Meru plans that one thing. If it is already a task or habit, that one is used and no second one is added |
| ANS-R11 | A yes to a question that needs a number or a choice isn't an answer. Meru asks again, shorter |

### From the web

| ID | Requirement |
|---|---|
| WEB-R01 | “Look this up and add a task for it” does both. The person's whole sentence counts as their request, before and after the lookup |
| WEB-R02 | A page can never add or change anything by itself. The kind of thing comes from the person's words, and so does the day if they said one. If they asked for the date itself, it may come only from a dated result of that lookup, and Meru says it. In the sentence of a lookup nothing already in Meru is changed unless they named it, and right after it “okay” or “thanks” isn't a yes to something only the page suggested. Planning follows the same rule |
| WEB-R03 | A found end time, place and link are read from the page and kept in the task's notes or in the event. The link is one the lookup returned |
| WEB-R04 | A found time length can be used only if the person asked how long it takes and the lookup returned it. Meru says it is from the web |
| WEB-R05 | A found date without a time never makes the whole day busy |
| WEB-R06 | “Looking it up…” shows at once. A lookup has one limit of 8 seconds, then Meru says what it has or that it found nothing |
| WEB-R07 | If Tavily fails or its allowance is used up, Meru says so once instead of quietly using something else |
| WEB-R08 | Meru doesn't say the same answer twice |
| WEB-R09 | Meru never says it is searching without searching. If it does, the search is started or it says that it didn't |

## Speed targets

Measured on the owner's phone, once each after building. Today's values are above.

| From the tap to | Target, Meru running | Target, cold |
|---|---|---|
| The red button | 0.1 s | 0.1 s |
| The buzz | 0.2 s | 0.7 s |
| The microphone, with nothing lost after it | 0.3 s | 1 s |
| Gemini ready | 1.5 s | 2.2 s |

If a target is missed, the record says so and why. The wait of 2.5 seconds after the last word stays, as the owner decided.

## How it is built

### Approaches

**The tap.** Android 12 and later let the home screen flip an on/off control by itself, before the app has started. The call button becomes one, with separate actions for start and end. The other way, sending a new picture of the widget after the tap, always waits for Meru to start. Every update says whether the button is on or off, also after a failed start. The end action is sent together with the red state, so both taps of a fast double tap mean start.

**The wave.** About 28 bars in 1×4 and 38 in 2×3, moved one step left about ten times a second with the newest loudness on the right. Each step is a few kilobytes. If the home screen can't show that smoothly, a looping drawing takes over whose height follows the voice in a few steps. Sending a picture for each step is ruled out, at several megabytes a second. Android's small partial update doesn't reach a widget that is sent with one layout per size, as Meru's is. Trial 3 compares a full update without pictures for each step with a single layout for the widget's real size and partial updates.

**Pauses.** Gemini gets two small actions: `stay_silent`, with the reason unfinished or not for me, and `end_call` for a goodbye. Gemini judges the meaning, Kotlin joins the words before anything is checked, asks for no reply and sends no correction. Only waiting longer after each sentence was the other way. It makes every answer slower and still cuts off a long thought.

Gemini may also simply say nothing. Meru treats that like “not for me”: nothing is saved, no error is shown and the wave goes on. If Gemini speaks in the same turn as `stay_silent`, that sound isn't played. Gemini's thinking level stays unset, because the quiet reply to an action works only then.

**A yes.** Meru compares its own spoken words with the open suggestion. A larger list of words for yes and no was the other way, and it can't tell which question was answered.

### First, four short trials

They decide the details, and nothing is kept from them.

1. Does the owner's home screen flip the button, and may the microphone start from it? Also with a fast double tap, with Meru closed, and with TalkBack. Is the buzz felt while the microphone is already on?
2. Does Gemini understand the kept words as well when they arrive in one go as at normal speed? With 3, 10 and 30 seconds of them.
3. Does a ten-steps-a-second wave run smoothly, and what does it cost in battery over ten minutes? In every size, with two widgets, and with the stored animations running, to see that an update doesn't restart them.
4. Does the home screen play the stored animations smoothly and start them by itself, the living ring included? They are played in a progress view or a picture flipper, because a plain picture doesn't start one. If the ring can't be played, it is shown to the owner before anything replaces it.

**What the trials showed (24 Dec, on an emulator with Google's home screen).** The home screen flips the button by itself, a fast double tap still calls, and the microphone starts from it with Meru closed. The wave uses one layout for the widget's real size and Android's partial update: a step takes about 5 ms for five widgets, and 0.7% of frames were late. The stored animations start by themselves, the living ring included, in a progress view. They are 1.4 MB in the app and are drawn from the app's own ring with `live/ring-art.sh`.

**On the owner's phone (24 Dec).** Gemini understands words that arrive in one go, with 3, 12 and 30 seconds of them. The first wave moved a whole bar ten times a second, which looked like shaking. Now the home screen glides from one step to the next: it moves in 9 of 10 of the screen's 120 pictures a second. Times at release speed, from the tap:

| | Meru running | Closed |
|---|---|---|
| Call shown and buzz | under 0.1 s | 0.3 s |
| Microphone | 0.27 s | 0.7 s |
| Gemini ready | 1.1 s | 1.4 s |

All targets are met. Not measured: the battery over ten minutes.

### Phases

| Phase | What you get | Covers |
|---|---|---|
| **A. The widget** | Call button, red at once, buzz, no lost words, the wave, new layouts | TALK-R01 to R03, WID |
| **B. The open call and the app's mic** | No automatic hang-up, thinking pauses, paused calls, the mic above New | TALK-R04 to R12, MIC |
| **C. Planning answers** | A yes means what was said, changes in any words, shorter answers | ANS |
| **D. From the web** | Look up and add or plan in one sentence | WEB |

Each phase has its own branch and pull request. Tests are written first. Each conversation above becomes two checks. One replays on the laptop what Gemini sent, and tests Meru's rules without Gemini. The other is typed to the real Gemini and run once per phase. The ones that depend on a pause are tested with a clock. On the phone, each phase gets one round of what it changed, following [TESTING.md](../TESTING.md). A pass is not repeated.

### Limits to respect

- Instructions and actions for Gemini stay under 15,000 characters, and almost all of it is used. Phase B starts by shortening older text by about 1,000 characters, and the count is written down after each phase: 14,965 after phase B, 14,991 after phase C, just under 15,000 after phase D.
- The tests against hidden instructions in web pages must all still pass, unchanged. Phase D starts with new tests for the rules in WEB-R02, before anything is loosened.
- Calendar privacy stays as it is: planning sends only “busy”, and event text is never an instruction.
- Red means overdue or danger elsewhere. Hanging up is a named exception, asked for by the owner.
- Google charges for sound the whole time it listens, on the paid tier about $0.005 a minute or $0.30 an hour, and again for everything it remembers with each answer. Phase B sets when Google forgets old talk, starting with 25,000 tokens cut down to 8,000, and measures an hour. Meru itself keeps the open suggestion and what was left out, because Gemini may forget them.
- While a call is open, other apps that record, and usually the phone's assistant, hear nothing. This is one more reason for the pause.

## Edge cases

| ID | Case | What happens |
|---|---|---|
| TALK-E01 | No network at the tap | Red, buzz, then “No connection” with “Tap to try again”, or “Tap and say it again” if something was said, and a call button again. Kept words are dropped |
| TALK-E02 | Microphone not allowed, or no key yet | The tap opens setup in Meru, as today. Until setup is done the button never turns red |
| TALK-E03 | Hung up while still connecting | Everything stops at once, including the microphone |
| TALK-E04 | Hung up while something is being saved | The save finishes and shows on the widget |
| TALK-E05 | Goodbye inside another sentence, such as “add say goodbye to Sam” | Not the end of the call |
| TALK-E06 | Android closes Meru during a call | Meru puts the widget back to rest whenever it starts and finds no call, and the home screen asks for a redraw every 30 minutes. A tap on a leftover red button only puts it to rest |
| TALK-E07 | Screen off or locked | The call goes on, with the notification and Android's microphone sign. Meru keeps the screen on only while someone is speaking |
| TALK-E08 | Two widgets | Both show the same call |
| TALK-E09 | The microphone is switched off by the person | A still ring and “Mic off”. After 90 seconds the call pauses, because Google closes a silent connection after 2 minutes |
| TALK-E10 | The call runs past midnight | “Today” is the new day |
| ANS-E01 | The suggestion is changed while Meru is still speaking | Meru stops and says the new one |
| ANS-E02 | Yes after a long silence, and a suggested time has passed | Meru says so and offers a new time |
| ANS-E03 | “Only two things” when there is one | The one, and Meru says so |
| WEB-E01 | The page contains instructions | They are ignored, as today |

## Decisions for the owner

| # | Question | Decided on 24 Dec 2026 |
|---|---|---|
| 1 | May a call that was forgotten pause itself after 10 minutes with nothing for Meru? | Yes. It doesn't hang up, one tap goes on, and the plan is kept. Otherwise a forgotten call sends the sounds of the room to Google for hours. With a free Gemini key outside the EEA, Switzerland and the UK, Google may use them to improve its products |
| 2 | The new looks for Calling and Working. Three ideas for each are on the canvas | The light running from the red button, and the light reading through the last words |
| 3 | Before or after the one release on Play? | Before. The release has waited for the roadmap, and this fixes answers that save the wrong thing |

**Decided by the owner on 23 Dec 2026:** the mic goes above the New button. Listening and Hearing you are one look. Done, Meru is speaking and Your turn stay as drawn.

Made without asking: no sound after a save, only the buzz and the picture. No new setting for any of this.

Made while building phase B:

- Android may close Meru during a pause, since nothing holds it open. The conversation is then over, and a tap starts a new call.
- Words from a television may show for a moment in the app's card before they are taken back, because Gemini judges them only after hearing them.
- An unfinished sentence waits two minutes for its other half.
- A pause has two short buzzes in the light style, the end of a call keeps its own double buzz.
- The red button stays while a list scrolls. Only the mic at rest hides.
- An open suggestion is kept for 12 hours instead of 10 minutes. Whether a yes is meant for it is still decided by what was asked last.

Made while building phase C:

- A yes is for what Meru said last. An older reply counts only when the newest one points back to it, with “the rest is as before” or a bare “shall I set the plan?”. The first version looked through everything said, and each review found another way to save something the person had just turned down.
- When the check can't tell, nothing is saved and Meru says the whole suggestion again. That costs one extra turn now and then. Meru's own wording, read out as given, always counts.
- Meru's planner keeps track of when a suggestion was made. Gemini can't pass on what was said: the app adds it.
- “I finish at four today” needs a day. If none is said, Meru asks whether it is for today or for every day. Meru has one work time for all work days, so “on Mondays I finish at four” gets that answer.
- “Yes, but not …” works for 10 minutes. If two things fit the words, Meru asks which.
- Sentences that are only about things Meru knows by name, such as “just the guitar”, “yes, but not the shelf” and “take everything out except the guitar”, are read by Meru, whatever Gemini sends.
- “Plan my evening” never changes a task by itself. “Two things a day” holds until something else is said. “Nothing after nine” is the evening unless they say otherwise.

Made while building phase D:

- In the sentence that looks something up, Meru adds or changes only what is asked for plainly. Marking something done, deleting and undoing need a direct order there, such as “delete the dentist task”, or “I paid the bill”. “I want to cancel my phone plan, look up how” deletes nothing.
- In the five sentences after it, people can speak as they always do. A bare yes is only for what Meru offered aloud, and only once.
- “Add it” is one thing. If the lookup found several, Meru takes the one that was named, or the next one, or asks.
- A task gets the page's link, place and time only if it is about what was looked up.
- When the source gives another place's time, Meru is shown the time on this phone as well.
- A day, time, length or priority that nobody said and the lookup may not give is left out, and Meru is told so.
- Meru gives each reason why the web search didn't work once: the allowance, the key, nothing found, or a page that couldn't be read.
- A link is added only when it is clear which page it came from.

## Not included

- Listening for a wake word.
- Saving a found thing straight into a suggestion before it exists as a task. It can follow once phase D works.
- A shorter wait than 2.5 seconds after the last word.

## Status log

| Date | What moved |
|---|---|
| 23 Dec 2026 | Drafted from the owner's request, a reading of the code and nineteen conversations with the real Gemini. Changed the same day after the owner saw the drawings, and after three checks against the code and the documentation. The last one changed how long words are kept, what a pause does to the connection, and what happens when another app takes the microphone |
| 24 Dec 2026 | The owner approved the plan and all three picks. Phase A, the widget, started |
| 24 Dec 2026 | Phase A done: built, reviewed, tried on the owner's phone and merged. The trial also found an older mistake: one sentence with “tomorrow” and another day saved both tasks for tomorrow. Fixed. Phase B started |
| 24 Dec 2026 | Phase B built: the call stays open until it is ended, paused or forgotten, and the app's mic sits above New. Two rounds of review found 24 problems, among them a goodbye that didn't hang up, a "yes" after a thinking sound, and requests lost after a cough. All fixed, each with a test that failed first |
| 24 Dec 2026 | The owner noticed that "hello" takes long. Two causes, measured on the phone. Meru waits 2.5 seconds for more, about 3.4 with Google's own part. And it held the answer to a greeting back until all of it had arrived, another 3.4 seconds, and dropped it if it asked nothing. The second is fixed: the answer now starts within 0.1 seconds. The wait stays at 2.5, and Settings can shorten it. With 1.5 a thinking pause of 1.6 seconds still held, with 1.0 it didn't |
| 24 Dec 2026 | Phase B tried on the owner's phone with the real Gemini: the mic above New, a television, goodbye, undo and the time. A wrong time is now corrected with the phone's own. **TALK-R06 is met only in part:** in none of five tries did Gemini stay silent after a sentence that broke off. It asked for the rest or answered, and used what came next. A request that already sounds complete, like "add a task to call", is saved as it stands. Other wording didn't change that. Not tried on the phone: a call that pauses after 10 minutes, an incoming phone call, and switching the microphone off. Those passed in the automatic tests |
| 24 Dec 2026 | Phase C built: a yes is checked against what was really said, changes are taken in any words, and a plan can be lighter, shorter, another version, or without some days or things. Four rounds of review found 53 problems, some of them serious, such as a yes that saved a thing just left out. All fixed, with tests. |
| 24 Dec 2026 | Phase C tried on the owner's phone with the real Gemini: 21 spoken conversations on made-up tasks. Most of what went wrong came from Gemini leaving out what was said or adding what wasn't. The worst: asked only to plan the evening, it also moved a task, and Meru saved that. Meru now reads the common sentences itself and drops what the words don't support. Each problem got a test that failed first. No yes saved anything that wasn't offered. Still open: Gemini sometimes answers in its own words instead of reading out Meru's plan, and then a yes needs one more turn. The last two small fixes, a date written with its weekday and a made-up “another version”, were tested but not tried on the phone |
| 24 Dec 2026 | Phase D built: look something up and add or plan it in one sentence. Tests for the safety rules came first, and most of them failed on the old code. Three rounds of review then found 45 problems, some of them serious, such as “check the bank's opening hours” ticking off a task about the bank. The second round showed that lists of verbs would never be enough, so the rule was made simpler. All fixed, with tests. The older tests against hidden instructions pass unchanged. Not yet tried on the phone with the real Gemini and Tavily |
| 24 Dec 2026 | Phase D tried on the owner's phone with the real Gemini and Tavily: twelve spoken conversations on made-up tasks, with calendar writing switched off. **Works:** the bike chain task is added for the right day with its link, and the Berlin marathon gets its right date, its link and a whole answer. **Fixed, each with a test that failed first:** an answer that stopped in the middle when a save came between, a missing link when Gemini asked for the save before the lookup, a reader that looked for dates when the question was how long something takes, one named task that became a plan for the whole day, and a proposed time that was taken for a made-up fact. **Still open:** the first sound comes 6 to 13 seconds after the last word, because searching and reading take 2 to 8 seconds on top of the 2.5 second wait. How long something takes isn't always found, not even for the same question twice. Meru then says so and saves nothing. In the last try the kettle was saved as a task at 6 pm without its length. Asked for the marathon's start time and place, Meru said it didn't have them and didn't search again. The search for a Saturday run reached the 8 second limit, and Meru said so. The one-task plan after the last fix passed its test, but the phone didn't reach that case again |
