# Meru Live

Meru Live is the voice companion to [Meru](../README.md). You talk (or type), and it
makes the change in Meru: ticks a habit, logs a count or minutes, adds a task, puts an
event on your calendar, or tells you how your week went.

Meru includes it: the mic on Meru's screens, the voice widget and **Settings → Talk to
Meru**. It uses your own API key and connects during a session you start. A standalone
build, called Meru Live, is also available.

**A clear report or request is the go-ahead.** It's done once, at the time you said, without
asking first. With **Talk back** off (the default) nothing is said either: you see a tick and
what was saved, and the session ends by itself a few seconds later. Meru speaks to answer a
question, or when it can't tell what you meant. With Talk back on it also says what it saved.

## Meals and check-offs

| What you say | What happens |
| --- | --- |
| “I had lunch at 3 pm” | Lunch is checked off at 3 pm and saved in the Day log, as one row. Saying it again changes nothing. |
| “I had rice and dal” | It can't tell which meal, so it asks. |
| “Just log it” | The meal stays in the Day log and the habit is left alone. |
| “Lunch done” | The same as “I had lunch”. It links a meal logged earlier today. |
| “I had dinner at 9:30 pm” with no Dinner habit | It's saved in the Day log. You can turn the log into a habit later (below). |
| “Actually, lunch was at 3:30” | Live updates the meal and its linked check-off. If there are several entries it asks which one. |
| “What did I do today?” | Live can read the day's log, counting a linked meal and check-off once. Ask for notes separately. |

Say **“Always just log lunch”** to keep a habit out of it from then on. **Settings →
Talk to Meru → Logged, not ticked** lists those habits and turns ticking back on.
**“Undo that”**, or Undo on the card, reverses the last change in the session.

Automatic matching covers simple breakfast, lunch, dinner, snack and wake-up
checks planned for today. A walk after lunch is a different habit. Live asks
when several habits match and leaves checklists, paused habits and rest days alone.

**Today → Day log** and **Settings → Day log** include earlier
entries. A pencil opens the time picker. Edits stay on the original date and
cannot go into the future. Earlier meals without a linked check-off stay logged
only until you explicitly check them off.

## Log reports and conversion

**Effort → Log reports** and **Today → Day log → Reports** open the same view.
Choose an activity and a period of 7, 30 or 90 days or all time. Each dot is
one event at its local time. The dashed line marks the median. The weekday
bars count distinct dates, so two dinners on Tuesday contribute two dots and
one Tuesday. Food counts come from the descriptions you provided. History
shows every entry in the period, including unlinked entries.

Use **Convert to habit** to start a daily check habit today. The dialog
leaves today open by default. You can select one of today's entries to check
off at the recorded time. All past entries remain available under **Log
report** on the habit, even after a rename. Earlier dates have no planned
checks, so they do not affect consistency or streaks. New manual check-offs
with known times join the chart. A linked meal and check-off appear once.

You can also say “Turn my dinner logs into a habit” or “Make that a habit”
after saving a meal. Add “and check it off” to use an entry from today.
Live asks which one if several match. Undo in the same session restores the
original log.

## Get it

**In Meru**, tap the mic on any screen, or open **Settings → Talk to Meru**. Choose
**Settings → Voice widget** to start from the home screen.
Android asks before placing the widget on supported launchers.

**As a separate app**, install [Meru](https://play.google.com/store/apps/details?id=com.chiraglabs.sadhana)
first. The standalone build in this tree uses voice protocol version 2 and
requires Meru 0.8.1 or later. Meru 0.8.1 also accepts older version 1 clients
with their original actions. Use the built-in mic for the full Day log flow.

1. Download `MeruLive-<version>.apk` from the
   [latest release](https://github.com/ChiragBangera/meru/releases/latest).
2. Open it. Android asks once to allow installs from your browser.
3. Open Meru Live and follow Setup below.

Each release lists the APK's SHA-256 and its signing certificate
(`0e:a3:51:31:09:7b:ac:98:5f:a5:81:21:0a:16:5d:25:79:69:1d:87:28:2e:2a:59:0b:f8:27:d0:37:2d:6e:ac`).
Meru only lets in an app signed with that certificate, so a modified copy simply won't
connect. To check a download yourself: `apksigner verify --print-certs MeruLive-<version>.apk`.

**Updates** (0.1.2 and later): Meru Live checks this repository's releases when you open
it, at most every 12 hours, and downloads a newer version by itself on Wi-Fi (on mobile
data it asks first). Before installing, it checks the file is Meru Live, newer, and signed
with the same key as the app you have; anything else is deleted. Tap **Update to …** on
the main screen. The first time, Android asks you to allow installs from Meru Live; after
that, Android 12 and later can let it update without asking. More options → Check for
updates checks now. If you have 0.1.0 or 0.1.1, install 0.1.2 by hand once.

Each release must attach the app as `MeruLive-<version>.apk` (the updater looks for that
name, on this repository's releases only).

## What it does

- **Habits**: "I drank two glasses of water", "did 20 minutes of reading", "done with
  the journal step". The change lands on the habit you named, never a similar one.
- **Tasks**: "remind me to call the plumber tomorrow at 10", "got the milk" (ticks that
  checklist item, not the whole shopping task), "the report is done".
- **Events**: "add this season's race weekends". It looks them up, keeps only dates it
  found written in a source, and asks before adding anything without a start time.
  Something with a time and no place named becomes a task in Meru. Say "event" or
  "calendar" and it goes to your Google Calendar, once you turn that on in Meru. You can
  also ask what's on, and rename or move a single event.
- **How it went**: "how was my week?", "how much did I read this month?". The answers
  come from the same calculation as Meru's Effort page, so the numbers match.
- **Undo**: every saved change shows on screen with Undo, newest first.

## Using it

- **The mic**: tap for a hands-free conversation (tap again to mute). Or press and hold,
  talk, and let go: Meru answers straight away and the mic stays off between holds.
- **The widget**: one tap starts a session without opening the app; tap again to end. It
  starts at 2 x 2 and can be resized to 3 x 2 or a single 4 x 1 line. A save shows Done, a
  tick and what was saved, never what you said.
  The ring moves and changes colour with the session: amber while it listens, cream
  while you talk, gold while it speaks, violet when it asks you something, green when
  done. A home-screen widget only receives taps (the launcher keeps long presses), so
  hold-to-talk lives in the app.
- **Where you hear it**: automatic (headphones first, then speaker), speaker, or "to my
  ear" like a phone call, with the screen blanking against your face.
- **Typing**: the keyboard button opens the transcript; type instead of talking.
- **English only**: it listens and replies in English. If it hears another language,
  it asks you to say it again in English. The checks that keep it honest read your words,
  and they only understand English.
- **Ending**: tap End, or stop talking. With Talk back off a session closes about 5 seconds
  after a save if you say nothing more; otherwise after 30 seconds of quiet.
- **Try offline demo**: a walkthrough with sample data. No key, no microphone, no network.

A session runs in a foreground service with a small notification and an End button. That
is what keeps it going from the widget or with the screen off (Android 17 silences
background audio without one).

## Setup

1. Install or update Meru (0.7.0 or later) first, then Meru Live.
2. In Meru Live, open Settings (a red dot marks it until this is done).
3. Paste a Gemini API key from [Google AI Studio](https://aistudio.google.com/apikey).
   Optionally add a [Tavily](https://app.tavily.com) key for better web search; without
   one, lookups use Wikipedia.
4. Optionally turn on Google Calendar for voice, in Meru: Settings → Talk to Meru.

In Meru itself none of this is needed: its own Settings → Talk to Meru has the keys.

## How it connects to Meru

Meru exposes one door for Meru Live: a content provider that accepts `call()` and nothing
else (no tables to query). It is guarded by a permission that Android grants only to
apps signed with Meru's own key, or with the one certificate Meru names: the key that
signs the Meru Live APK (Android 12's `knownSigner`, listed in
`app/src/main/res/values/voice_certs.xml`). Every other app is refused. Meru checks that
permission on every call, because Android doesn't apply a provider's permission to
`call()` by itself.

Meru Live checks the other side before it sends anything: the app answering must have
Meru's package name and Meru's signature (Google's Play signature for Meru, or the same
key as Meru Live for a dev pair). So a look-alike app can't receive what you say.

The door carries actions, not raw data: "add 2 to this habit", "read today", "how did
the last 7 days go". Meru does the work with its own code and answers in a few words.

No key is in this repository. Meru on Play is signed by Google; the Meru Live key stays
with the developer. Publishing the certificates above is safe: a certificate says who
signed an app, it can't be used to sign one. If you build the apps yourself, sign both
with the same key of your own (or add your Meru Live certificate to Meru's list), or
Meru won't let your Meru Live in.

## The checks

The model decides what to do; the app checks it before anything is saved. These checks
are code, not prompt wording, and each one comes from a real mistake seen in testing:

- The words you used must match the habit or task being changed.
- A new habit needs you to have asked for one, and a target number you actually said.
- A step goes to the step; a named checklist item is ticked rather than the whole task.
- Times that have already passed are refused, and no reminder time is ever assumed.
- Looked-up dates are kept only when the date is written in the source.
- Lists from a lookup are added by reference, so the model can't retype or invent rows.
- A reply that claims a change no action made is caught and corrected.

The instructions given to the model describe behaviour only: no example topics, no
named websites, nothing from the tests.

## Your data and keys

During a session, Meru Live sends your voice or text, a short summary of your day, the
results of its actions to Google's Gemini API under your key. If you turned the calendar
on, that includes the names, times and places of the events it finds, only when you ask. Lookups send search terms to Tavily or Wikipedia. Your keys are
encrypted with Android Keystore and leave the phone only to the service they belong to.
The conversation is held in memory for the session and not saved. There are no
accounts, analytics or servers of ours. Full policy: [docs/PRIVACY.md](../docs/PRIVACY.md).

Gemini Live re-reads the whole conversation on every reply, so long sessions cost more
than several short ones. More options shows the tokens the current session has used.

## Build and test

JDK 21 and the Android SDK from the parent project. From the repository root:

`live/` is a library: Meru includes it, and `live-app/` wraps it as the separate app.

```sh
./gradlew :live:testDebugUnitTest :app:testDebugUnitTest --tests 'com.chiraglabs.meru.voice.*'
./gradlew :app:assembleDebug                                   # Meru (dev), voice built in
./gradlew :live-app:assembleFast                               # the separate app (dev)
adb install -r app/build/outputs/apk/debug/app-debug.apk       # Meru (dev), first
adb install -r live-app/build/outputs/apk/fast/live-app-fast.apk
```

Inside Meru, voice calls Meru's actions directly (`app/.../voice/LocalMeru.kt`). The
separate app goes through Meru's voice door. Install Meru first so its permission exists
when the separate app asks for it; the dev builds of both carry your local debug key, so
they pair (the dev Meru's door is `…permission.VOICE_DEV`, so it can sit beside a Play Meru).

- **Unit tests** cover the checks above, routing between Meru, the calendar and undo,
  and the conversation state, against a pretend Meru.
- **Evals** (dev builds: More options → Developer checks) run 20 typed conversations
  through the real model and check what was actually saved. They use your key.
- Neither covers audio: before a release, try every output, interrupting, the earpiece,
  denying the mic, leaving the app mid-session and a dropped connection on a real phone.

Dev builds can log sessions to a file on the phone for debugging; release builds log
nothing.

## Code map

| File | What it is |
| --- | --- |
| `Brain.kt` | The instructions, the actions the model can call, and `Tools`, which runs them and applies the checks. Used by the phone and the evals alike. |
| `LiveSession.kt` | The Gemini Live connection: audio in and out, interruptions, the claim and language checks. |
| `MeruPort.kt` | The door into Meru, and finding the right Meru. |
| `FakeMeru.kt` | A pretend Meru for tests and evals; also checks events before they're saved. |
| `VoiceEvents.kt`, `SaidWords.kt`, `EventMatch.kt` | Every rule about spoken events: what was said, which event fits, when to ask, save, or undo. Runs inside Meru. |
| `EventBook.kt`, `PretendEventBook.kt` | The calendar those rules use. Meru gives them the phone's; tests a pretend one. |
| `EventActions.kt`, `Where.kt` | Whether something goes to the calendar or becomes a task. |
| `EventCard.kt`, `EventCardView.kt` | The card with the event, its choices and Undo. |
| `WebSearch.kt`, `Grounding.kt` | Lookups, and keeping only dates the source actually states. |
| `LiveCall.kt`, `Live.kt`, `LiveService.kt` | The session: one per process, held by a foreground service. |
| `VoiceScreen.kt`, `VoiceRing.kt`, `HoldMic.kt`, `SettingsPanel.kt` | The screens, the animated ring and the mic. |
| `LiveWidget.kt` | The home-screen widget and its animated frames. |
| `Audio.kt`, `Haptics.kt` | Microphone, playback and echo handling; what you feel. |

## License

Part of Meru, under the [GNU General Public License v3.0](../LICENSE). The bundled
Manrope font is under the [SIL Open Font License](../licenses/fonts/Manrope-OFL.txt).
