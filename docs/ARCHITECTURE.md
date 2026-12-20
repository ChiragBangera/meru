# Meru voice: how it fits together

The map for the voice code. It covers the shape, the trust boundary, and the
places that are easy to get wrong. The user-facing guide is
[live/README.md](../live/README.md).

## The pieces

| Where | What it is |
|---|---|
| `app/` | Meru: Room, screens, widgets, and the voice door (`app/src/main/kotlin/com/chiraglabs/meru/voice/`) |
| `live/` | The voice library: session, instructions, actions, audio, widget |
| `live-app/` | The standalone APK: a launcher and updater around `live/` |

`live/` is a library, not an app. Meru builds it in, and `live-app/` wraps it
for GitHub releases. Both run the same code.

## One utterance, end to end

1. `CallAudio` records 16 kHz mono PCM in 40 ms frames (`live/.../Audio.kt`).
2. `LiveSession` sends each frame as base64 `realtimeInput` over a raw
   WebSocket to Gemini Live (`live/.../LiveSession.kt`).
3. Google returns `inputTranscription` (what it heard) and `toolCall` (what it
   wants to do). They can arrive in either order, so the session pairs them by
   utterance (`utterance`, `awaitWords`, `stillThatSentence`).
4. `Brain.resolve` turns a short tool name (`timer`, `habit_state`, `tick`)
   into the action Meru knows (`start_timer`, `pause_habit`, ...).
5. `Tools.route` applies the rules: did the user ask? is this a duplicate? is
   the day right? was a reminder choice ignored? (`live/.../Brain.kt`).
6. `MeruPort.call` crosses to Meru: `ContentResolver.call` → `VoiceProvider` →
   `VoiceActions` → Room. The answer is JSON with a `say` receipt.
7. The receipt goes back as `toolResponse`; `LiveEvents` updates the screen,
   notification and widget. Gemini's voice returns as 24 kHz PCM.

## The three seams

| Seam | Interface | Adapters |
|---|---|---|
| `MeruPort` | `call`, `brief`, `label`, `actions` | `RealMeru` (Binder), `FakeMeru` (in memory) |
| `LiveEvents` | status, transcripts, tool results, idle | UI, foreground service, eval recorder |
| `Web` | `search`, `readPage` | `WebSearch` (Tavily/Wikipedia), `FixtureWeb` (evals) |

`MeruPort` is why the test strategy works. `Brain` and `Tools` are shared, so a
conversation that passes against `FakeMeru` runs the same rules on the phone.

## The trust boundary

The model is treated as untrusted input. It never touches Room and never
composes a receipt. Five gates sit between it and the user's data:

1. **Permission, before a write.** `Tools.fromUser` checks the user's own words:
   they mention the thing, ask for this kind of change, or say yes. Otherwise
   the app returns an error and changes nothing.
2. **Only known tools.** `Tools.known` refuses any action the model was not
   given, and `Brain.tools` offers only what the connected Meru reports.
3. **The receipt, after a write.** `VoiceActions` saves and returns `say` —
   "Water: 4 of 8." The model may relay that; it cannot invent it.
4. **Claim check, after speech.** If the model says something was saved and no
   write happened, `Claims.found` catches it and the app sends a correction
   turn (`LiveSession.kt`). If it still claims it, the screen says it did not
   save.
5. **Number and source checks.** Every number and time in a reply must come
   from the brief, a tool result, or the user's words (`Numbers`). Dated web
   results must show their date and time in the source page (`Grounding`).

A web page is not the user: `read_page` can open only pages this session's
searches returned or the user named, and page text never counts as consent
(`InjectionTest`).

## What the model may not do

- Read ids aloud. It gets short ids (`h2`, `t4`, `L1`) and is told not to say them.
- Retype data it looked up. Results stay in a list and are added by reference
  (`from_list`), so 24 rows cannot become 30.
- Change something twice for one sentence. `Tools.signature` and the echo
  window collapse a repeated call into "Already done."
- Guess a meal, a habit or a target. It asks, or the app refuses.

## Threading

- All WebSocket messages arrive on OkHttp's thread (`LiveSession.handle`).
- Tool calls run on a plain `Thread` so audio keeps flowing; `LiveCall`
  serialises them with `synchronized(engine)`.
- UI updates go through `Handler(Looper.getMainLooper())` in `LiveCall`.
- `VoiceProvider.call` runs `runBlocking` on a Binder thread (pooled, so fine).
- **Known weak spot:** held reply state (`heldText`, `heldAudio`) is touched
  from the socket thread and from `sendText` on the main thread, and only some
  accesses are under `synchronized(this)`. Confine it to one thread or lock
  every access before adding features there.

## When things fail

- The socket reconnects up to five times with the session-resumption handle;
  `goAway` moves to a fresh connection before the limit.
- `whyEnded` turns Google's reason into something a person can act on (key,
  quota, model, network).
- A tool error is spoken, never hidden: the user has to know nothing was saved.
- With Talk back off, a successful save is silent and the widget shows Done;
  answers, questions and errors are still spoken (`TalkBackRules`).

## Tests

| Suite | Covers |
|---|---|
| `app` unit tests | Room, reports, widgets, voice door, contract |
| `live` unit tests | session protocol, policy, numbers, injection, widget frames |
| Evals (56 cases) | real model, typed, fixed clock, fixture web, fake Meru |

`FakeGemini` and MockWebServer test the protocol without Google. Evals are a
release gate, not CI: they need a phone and a paid key, and each case re-reads
the whole context (about 38k tokens). A failure is retried once; a case that
passes only on the retry is reported as FLAKY.

On-device checks live in `experiments/live-test/` and drive the real dev app
(`com.chiraglabs.sadhana.dev`), never the Play install.

## Known limits

- The consent and intent checks are English regexes. A second language needs
  structured signals, not more patterns.
- `FakeMeru` mirrors the real Meru's semantics by hand, so it can drift.
  Contract tests and on-device runs are the guard.
- `Brain.kt` holds the prompt, the tool schema and the policy in one object.
  They must stay in step; it is still the file that needs splitting first.
- The merged Meru APK declares `INTERNET` and `RECORD_AUDIO` because `live/`
  is built in. Network code lives only in `live/`; the app module has none.
- Voice is Gemini Live only. There is no offline or cascaded fallback.

## Where to change what

| Change | Files |
|---|---|
| A new action | `VoiceContract`, `VoiceActions`, `Brain.tools`, `FakeMeru`, one eval |
| A new safety rule | `Tools.route` / `fromUser`, then `BrainTest` or `InjectionTest` |
| Prompt wording | `Brain.instructions`, then the evals |
| A new screen or widget state | `Conversation`, `LiveCall`, `WidgetLook` |
| The contract version | `VoiceContract.VERSION`, `RealMeru.CONTRACT_VERSION` |
