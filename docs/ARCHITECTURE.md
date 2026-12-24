# How Meru Live works

Both the built-in voice card and the standalone app use the [Live library](../live/README.md). Keep UI, provider transport, action decisions and data access independently testable. The [PRD 1 comparison](voice-brain-verification.md) records which paths were exercised.

| Project | Owns |
|---|---|
| `app/` | Meru screens, integrated card, Room, reports, local actions and the Android content provider |
| `live/` | Shared voice library, widgets, audio, streaming, action rules and simulated data |
| `live-app/` | Standalone launcher and updater |
| `experiments/live-test/` | Separate development host for typed and spoken checks |

## Two hosts, one set of actions

```mermaid
flowchart TB
  mic["Meru mic and widget"] --> call["LiveCall and CallAudio"]
  external["Standalone app and widget"] --> call
  call <--> session["LiveSession"]
  session <-->|"VoiceProviderSession"| connection["GeminiConnection and GeminiProtocol"]
  connection <-->|"WebSocket"| google["Gemini Live"]
  session -->|"tool callback"| tools["Tools"]
  tools --> port["MeruPort"]
  port -->|"built in"| local["LocalMeru"] --> actions["VoiceActions"] --> db[("Room")]
  port -->|"standalone"| remote["RealMeru"] -->|"ContentResolver.call"| door["VoiceProvider"] --> actions
  port -.->|"demo, tests, evaluations"| fake["FakeMeru and FakeState"]
  tools --> web["WebActions"] --> lookup["WebSearch"]
  lookup --> sites["Tavily, Wikipedia and allowed pages"]
  lookup --> extract["PageExtractor"] --> model["Gemini text model"]
  tools --> events["EventActions"] --> port
  actions --> plans["VoicePlan"] --> desk["PlanDesk"] --> db
  actions --> rules["VoiceEvents"] --> book["GoogleEventBook"] --> phone["Google Calendar on the phone"]
```

- The built-in app creates a [LocalMeru](../app/src/main/kotlin/com/chiraglabs/meru/voice/LocalMeru.kt) per call. It invokes the same [VoiceActions](../app/src/main/kotlin/com/chiraglabs/meru/voice/VoiceActions.kt) and timer integration as the standalone path, directly in the app.
- The standalone host negotiates compatibility and advertised actions with Meru. Its [RealMeru](../live/src/main/kotlin/com/chiraglabs/meru/live/MeruPort.kt) crosses the signature-checked Android `VoiceProvider` door. A missing or incompatible connection cannot substitute a real write with a simulated success.
- The Android content provider and the speech provider have different jobs. The former checks access to Meru. The latter streams speech and proposes actions. Neither chooses whether a habit creation is authorized.
- The release build forces the development Pretend setting off. The offline demo still uses simulated state. Each `FakeMeru` owns one `FakeState` with domain handlers for habits, tasks, logs, reports and timers, plus one shared change history. These handlers must stay isolated from Room.

## One utterance

```mermaid
sequenceDiagram
  actor User
  participant Host as LiveCall and CallAudio
  participant Session as LiveSession
  participant Adapter as GeminiConnection
  participant Gemini as Gemini Live
  participant Tools
  participant Data as MeruPort or destination
  User->>Host: Speak or type
  Host->>Session: 16 kHz PCM or text
  Session->>Adapter: sendMic or sendText
  Adapter->>Gemini: Encoded input
  Gemini-->>Adapter: Transcription and tool call in either order
  Adapter-->>Session: Ordered provider events
  Session->>Session: TurnEvidence pairs words to action
  Session->>Tools: Resolve, check evidence and repeats
  alt Rejected
    Tools-->>Session: Error or clarification
  else Allowed
    Tools->>Data: Call with arguments and evidence
    Data-->>Tools: Receipt
    Tools-->>Session: Verified result
  end
  Session-->>Adapter: Reply to originating batch and action ID
  Adapter-->>Gemini: toolResponse
  Gemini-->>Adapter: Text and 24 kHz PCM
  Adapter-->>Session: Content and completion
  Session-->>Host: LiveEvents and permitted playback
  Host-->>User: Card, notification, widget or spoken answer
```

The screen and service still start a `LiveSession` with the same public constructor. It selects the Gemini implementation. Inside the library, inject a `VoiceProviderFactory` for a different transport. A factory receives session options and an event sink. Credentials belong to the adapter. Capabilities are checked before starting. There is no provider selector or extra production endpoint.

| Responsibility | Source in live |
|---|---|
| Provider contract and ordered messages | `VoiceProviderSession`, `ProviderEvents`. Audio, typed input, correction, cancellation, usage and replies are independent of wire frames. |
| Transport | `GeminiConnection` owns the socket, resumption handle, transfer and reconnect attempts. `GeminiProtocol` translates frames, including setup options, PCM and response scheduling. |
| Turn boundaries | `TurnEvidence` keeps current and prior words, waits for late transcripts, records missing input and collects numeric evidence. |
| Reply policy | `TurnResults` aggregates batches, claim checks and corrections. `TalkBackRules` and `MealReplyGuard` decide when a save, question or refusal needs speech. `ReplyBuffer` holds text and audio together and handles interruptions. |
| Model contract | `Brain` delegates to `VoiceInstructions`, `ActionCatalogue`, `ActionNames` and `ActionResults`. `Claims` and `Numbers` check assertions independently of the provider. |
| Dispatch | `Tools` coordinates pending answers and routing. `ActionEvidence` checks words and lookup provenance. `RepeatActions` handles same-sentence duplicates and the echo window. |
| Lookup | `WebActions` validates URLs and preserves source rows. `WebSearch` fetches pages. `GeminiPageExtractor` implements the separate text-only `PageExtractor` contract. `Grounding` checks dates and times against the original source. |
| Event preparation | `FoundLists` retains lookup rows by reference. `EventPreparation` validates dates, reminders and duplicates. The pretend Meru answers events with the same `VoiceEvents` rules over `PretendEventBook`, a made-up calendar. |
| Delivery and undo | `EventActions` says from the words whether an event is for Google Calendar or a Meru task, and asks Meru. In Meru, `VoiceEvents` holds the rules for finding, adding and changing events, and `GoogleEventBook` does it through the same editor as Meru's own screens, behind voice's own switch. Everything Meru saves is in one list there, so one Undo covers habits, tasks and events. `Tools` itself has no way to the calendar. |
| Planning | One action, `plan`, defined in `PlanActions`. In Meru, `VoicePlan` keeps the open suggestion and decides what the words ask for. `WeekDraft` and `PlanDraft` place things by fixed rules, `PlanDesk` reads the days and saves them in one step, and `PlanAnswers` writes what goes back. Calendar events reach the model only as busy times, and not at all when voice's calendar switch is off. |

## Evidence and effects

1. Resolve short names such as `timer` to the existing action. Preserve the advertised action list, the known-name check and destination checks separately. For example, an older Meru doesn’t offer `find_events`, so a session with it never advertises that action.
2. For writes, compare the latest request, short answers and overlap with recent words. Web page text cannot grant permission. A lookup restricts which requests can follow it. Short answers such as “nine am” can resolve a pending reminder question.
3. Free-standing habit creation also requires a current request. A refusal, missing current words or an unbound “yes” cannot authorize creation. For log conversion, Meru owns the pending topic, expiry and selection. The provider's description alone cannot supply the missing answer. This targeted correction does not remove every use of the legacy `said` fallback on other paths.
4. Validate IDs and data at the destination. Return a receipt for the actual outcome. Duplicates, failures and partial changes must stay distinguishable from a new save. A tap on Undo is its own request and does not reinterpret the previous sentence.
5. Keep answers and clarifications audible when Talk back is off. Ordinary successful saves can be quiet. If a reply claims an unsupported save, request a correction. Match numbers and times against supplied evidence. A speech recognizer can still mishear the request, so a scripted test cannot predict natural model accuracy.

## Trust boundary

Treat the model's action name, arguments, claims, page contents and proposal about what someone said as untrusted. Keep short IDs out of spoken replies. When someone asks to use a previously found list, preserve the original rows and their source. The model may select by reference. A page may never grant permission to open a second arbitrary URL or change a record.

```mermaid
flowchart TD
  call["Model request"] --> resolve["Brain.resolve and ActionNames"]
  resolve --> repeat["RepeatActions matches turn and recent echoes"]
  repeat -->|replay| prior["Unchanged receipt"]
  repeat -->|new| route["Tools routes meal and event replies"]
  route --> evidence["ActionEvidence uses speech and lookup provenance"]
  evidence -->|unsupported| ask["Decline or clarify"]
  evidence -->|eligible| handler["Known action and destination checks"]
  handler -->|habit creation| guard["HabitCreation and Meru's open conversion question"]
  guard --> store["Storage checks the target and returns the outcome"]
  handler -->|other writes| store
  store --> history["ActionUndo records the original writer"]
  history --> receipt["ActionResults and TurnResults"]
  prior --> receipt
  ask --> receipt
  receipt --> policy["Reply policy, claim checks, UI and audio"]
```

The diagram shows a typical write. A refusal can dismiss a pending question before action dispatch. A receipt undo bypasses speech interpretation. Event and lookup actions have their own handlers. The known-name set includes actions available in some modes only. Check destination support before assuming a known name is executable. Verification covers specific paths and leaves broader authorization questions [open for review](voice-brain-verification.md).

## Threading and failure handling

- OkHttp callbacks enter `GeminiConnection`. Superseded sockets are ignored and a reply closure retains its original socket. A connection that broke is tried again for 30 seconds with growing waits, with the resumption handle if there is one. A handle Google no longer accepts starts a new conversation, which gets the open suggestion and the time. The first connection of a call is not retried.
- A call has three states: on, paused, ended. Only the red button, the notification or a goodbye ends it. Ten minutes with nothing for Meru, 90 seconds with the microphone switched off, or another app taking the microphone pause it: the microphone and the connection close, and `LiveCall` keeps the session, its tools and the conversation. A paused call holds no service, so Android may close Meru, and then that conversation is over.
- Gemini says when a sentence is unfinished or was not for Meru (`stay_silent`), and when it was a goodbye (`end_call`). `TurnEvidence` then joins the next words to the sentence or forgets them, so a television never backs a save. Both actions stop in `LiveSession` and never reach Meru.
- Gemini gets the time with every answer. Times counted from now arrive as minutes, and `RelativeTime` works them out from the phone's clock.
- Tool batches run off the audio path. `LiveCall` serializes access to its action engine. The main thread receives UI updates. The standalone door runs storage calls on a Binder thread. The in-app path runs them on the action thread.
- Session stop blocks new provider events and late UI receipts. An operation already dispatched can finish. Check the saved state before retrying an uncertain write. The existing shared-thread model still needs care when editing held audio or typed input.
- Preserve the existing failure messages for credentials, quota, model and network errors. Do not log secrets or enable development traces in production.

## Regression checks

The app tests inspect Room, reports, widgets and the voice contract. The library tests compare fixed instructions, action catalogues, provider frames and ordered effects. `FakeGemini` uses a local WebSocket. `ScriptedProvider` delivers the same conversation through the independent interface. The 55-case typed suite uses a fixed clock, fixture web and fake Meru with a real paid provider. Its pass count includes retries. Keep first failures visible.

The development test service, actual Meru mic, launcher widget and standalone host require separate observations. Follow the [device procedure](prd/PRD-1-voice-brain.md#regression-test-procedure) with synthetic data. The fake mirrors Room behavior by hand and can drift. Consent and intent checks are English language heuristics.

## Where to change what

| Change | Code and checks |
|---|---|
| Another speech provider | Implement `VoiceProviderSession` and inject a factory in tests. Exercise the shared trace in `ProviderParityTest`. Review privacy and credentials before proposing a production choice. |
| Gemini wire format | `GeminiProtocol`, `GeminiProtocolTest` and local WebSocket transcripts |
| Add a data operation | `VoiceContract`, `VoiceActions`, the relevant domain handler, `ActionCatalogue`, `Tools`, simulated behavior and an evaluation |
| Safety rule | `ActionEvidence`, the real destination and tests of stored state. Include a hostile proposal, a refusal and an explicit valid request. |
| Prompt wording | `VoiceInstructions`, payload fingerprints, size budget and paired evaluations. Do not refresh the reference merely to silence a mismatch. |
| Card, widget or notification | `Conversation`, `LiveCall`, `WidgetLook` and a real launcher test |
| Cross-app version | `VoiceContract.VERSION`, `RealMeru.CONTRACT_VERSION`, provider authorization and older host cases |
