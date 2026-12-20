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

## The map

```mermaid
flowchart TB
  subgraph phone["Phone: Meru app · live-app"]
    ui["Voice screen · widget · notification"]
    lc["LiveCall<br/>session state · audio I/O"]
    audio["CallAudio<br/>mic 16 kHz · speaker 24 kHz"]
    session["LiveSession<br/>raw WebSocket · turn pairing · reply checks"]
    tools["Tools<br/>policy gate"]
    brain["Brain<br/>instructions · tool schemas · resolve"]
    port(["MeruPort<br/>call · brief · label · actions"])
    real["RealMeru"]
    provider["VoiceProvider<br/>signature-checked door"]
    actions["VoiceActions"]
    room[("Room database")]
    fake["FakeMeru<br/>in memory"]
    web["WebSearch<br/>Tavily · Wikipedia"]
    cal["PhoneCalendar"]
  end

  gemini["Gemini Live"]
  www["Web pages"]

  ui --> lc
  lc --> audio
  lc --> session
  lc --> tools
  session <-->|"PCM + JSON"| gemini
  session -->|"toolCall"| lc
  tools --> brain
  tools --> port
  port --- real
  port -.->|"tests · evals · demo · dev Pretend"| fake
  real -->|"ContentResolver.call"| provider --> actions --> room
  tools --> web --> www
  tools --> cal
```

Three paths run through that picture: **audio** (mic ↔ `CallAudio` ↔
`LiveSession` ↔ Gemini), **policy** (`LiveSession` → `Tools` → `Brain`), and
**data** (`Tools` → `MeruPort` → `RealMeru` → Binder → Room, or `FakeMeru` in
memory).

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

```mermaid
sequenceDiagram
  autonumber
  actor U as User
  participant A as CallAudio
  participant S as LiveSession
  participant G as Gemini Live
  participant T as Tools + Brain
  participant M as MeruPort
  participant V as VoiceActions
  participant W as Screen / widget

  U->>A: speaks
  A->>S: 16 kHz PCM, 40 ms frames
  S->>G: realtimeInput (base64 PCM)
  G-->>S: inputTranscription (your words)
  G-->>S: toolCall (action · ids · said)
  S->>T: same utterance pairs the call
  T->>T: known · resolve · duplicate · fromUser
  alt not asked
    T-->>S: error: "the user didn't ask for this"
  else allowed
    T->>M: call(action, args)
    M->>V: ContentResolver.call
    V->>V: check id · write · build receipt
    V-->>M: ok + say "Water: 4 of 8."
    M-->>T: result
    T-->>S: result + receipt
  end
  S->>G: toolResponse (WHEN_IDLE or SILENT)
  G-->>S: 24 kHz audio + outputTranscription
  S->>S: claim · number · language checks
  S-->>W: transcript · Done tick only on a real save
  S-->>U: speaks (silent save when Talk back off)
```

If the model claims a save that did not happen, the claim check sends a
correction turn before the reply stands.

## The brain, up close

Two threads meet at `Tools`: the socket thread produces words and tool calls;
the tool thread decides whether the call may run.

```mermaid
flowchart LR
  subgraph session["LiveSession — socket thread"]
    words["inputTranscription<br/>your words"]
    toolcall["toolCall<br/>name · id · args"]
    pair["turn pairing<br/>utterance · awaitWords"]
    claims["Claims.found<br/>claim without a save"]
    numbers["Numbers.unbacked<br/>number without a source"]
    speech["outputTranscription<br/>what it said"]
  end

  subgraph policy["Tools + Brain — tool thread"]
    resolve["Brain.resolve<br/>timer · habit_state · tick"]
    known["known<br/>only tools that were offered"]
    route["Tools.route"]
    dup["signature + echo<br/>same sentence, twice?"]
    from["fromUser<br/>your words vs the call"]
    intent["INTENT regex"]
    consent["consent word or short answer"]
    overlap["overlap()"]
    execute["execute"]
    desk["desk — in memory<br/>lookup lists · staged events"]
    ground["Grounding.check<br/>date and time must be on the page"]
  end

  port(["MeruPort"])
  real["RealMeru → VoiceProvider → Room"]
  web["WebSearch → Tavily / Wikipedia"]

  words --> pair
  toolcall --> pair
  pair --> resolve --> known --> route
  route --> dup --> from
  from --> intent
  from --> consent
  from --> overlap
  intent --> execute
  consent --> execute
  overlap --> execute
  route --> web --> ground
  route --> desk
  execute --> port --> real
  execute --> desk
  claims -.-> speech
  numbers -.-> speech
```

`fromUser` is the permission gate. It runs only for writes, and it accepts the
call if any of these is true:

```mermaid
flowchart TD
  start["Model returns a tool call<br/>name · ids · args · said"]
  known{"Brain.known<br/>was this tool offered?"}
  resolve["Brain.resolve<br/>short name → real action"]
  route["Tools.route<br/>duplicate · signature · day · reminder"]
  write{"Needs permission?<br/>(writes only)"}
  intent{"INTENT action matches<br/>the last sentence?"}
  looked{"Did this turn read<br/>the web?"}
  consent{"Short reply or<br/>consent word?"}
  overlap{"Overlap: action words<br/>∩ user's words?"}
  exec["MeruPort.call<br/>validate id → write → receipt"]
  refuse["Refuse: nothing written<br/>error goes back to the model"]
  ok["Receipt goes back as toolResponse"]

  start --> known
  known -->|"no"| refuse
  known -->|"yes"| resolve --> route --> write
  write -->|"no (read)"| exec
  write -->|"yes"| intent
  intent -->|"yes"| exec
  intent -->|"no"| looked
  looked -->|"yes: only an explicit ask counts"| refuse
  looked -->|"no"| consent
  consent -->|"yes"| exec
  consent -->|"no"| overlap
  overlap -->|"yes"| exec
  overlap -->|"no"| refuse
  exec --> ok
```

Short answers to the reminder question ("nine am", "no reminder") are also
accepted. The `said` field and the other words in the call (`title`, `item`,
`notes`, `events`) are what gets compared with the user's words; a habit's
stored name is never evidence of consent.

## The three seams


| Seam | Interface | Adapters |
|---|---|---|
| `MeruPort` | `call`, `brief`, `label`, `actions` | `RealMeru` (Binder), `FakeMeru` (in memory) |
| `LiveEvents` | status, transcripts, tool results, idle | UI, foreground service, eval recorder |
| `Web` | `search`, `readPage` | `WebSearch` (Tavily/Wikipedia), `FixtureWeb` (evals) |

`MeruPort` is why the test strategy works. `Brain` and `Tools` are shared, so a
conversation that passes against `FakeMeru` runs the same rules on the phone.

```mermaid
flowchart LR
  T["Tools + Brain<br/>same rules either way"] --> P["MeruPort"]
  P --> R["RealMeru"] -->|"ContentResolver.call"| V["VoiceProvider<br/>signature-checked"] --> A["VoiceActions"] --> DB[("Room")]
  P -.->|"dev · evals · tests · demo"| F["FakeMeru<br/>in memory"]
```

`FakeMeru` is a test double, not a second backend: a release build forces
`pretend = false` (`LiveSettings.load`), so a user's session always goes
through `RealMeru`. The class is still compiled into the release APK because
the offline demo and the `Tools` desk use it as an in-memory store for lookup
lists and staged events. It never reads or writes Room.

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
