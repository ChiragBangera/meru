# Meru Live voice architecture implementation plan

> **For agentic workers** — Use the executing-plans workflow after the owner starts implementation. Follow the checkboxes in order and review one change at a time. If the owner chooses delegated execution, use the subagent-driven-development workflow with the same evidence requirements.

**Goal** — Make Gemini replaceable and split mixed responsibilities while preserving the voice experience people use in Meru 0.9.0.

**Architecture** — Keep the existing Android hosts, storage and public entry points. Put a provider-neutral interface inside the shared voice library. Give Gemini and a test-only scripted provider the same interface. Keep decisions, evidence, saved results and presentation under Meru's control.

**Tech stack** — Kotlin, Android 12+ (API 31), compile SDK 36, JDK 17, Gradle, Compose, OkHttp, Room, JUnit, Robolectric, MockWebServer and the existing development builds. No new runtime dependency.

**Spec** — [PRD 1](../../prd/PRD-1-voice-brain.md) · [Roadmap](../../prd/ROADMAP.md) · [Coverage](../../prd/TRACE.md) · [Existing architecture](../../ARCHITECTURE.md)

**Status** — 22 Dec 2026. Built, and the checks are finished. What stays open is listed at the end of the record. [Verification record](../../voice-brain-verification.md).

**Owner decisions** — The repeated habit-creation failures warranted a separate correction. Run focused checks per change from step 7 and one complete offline round at the end. Retain the final phone comparisons. This supersedes instructions for full A–F runs after every change. Keep one build worker, monitor both devices and pause on thermal pressure. A checked implementation item does not close a device gate.

**Original scope** — Plan for review, 21 Dec 2026. No implementation, baseline rerun, app installation, commit or release is part of preparing this document. All checkboxes below are future work. First implementation milestone is a repeatable comparison against unchanged Meru. Production source stays unchanged until that comparison is ready.

**Start here** — [Reference results](#how-to-use-the-baseline) · [Test cycle](#before-and-after-every-change) · [Checkpoint sequence](#checkpoint-sequence-and-workload) · [Tasks](#ordered-implementation-tasks) · [Coverage](#coverage-and-evidence-record) · [Recovery](#stop-and-recovery-procedure)

## Global constraints

- Preserve the model, key handling, voice, English instructions, language checks, example-free prompts, context fields, tool order, aliases, descriptions, defaults and capability filtering. Existing fixed instructions plus real tool declarations must remain below 15,000 characters under the existing fixture. The limit is a ceiling. The before and after text must also match.
- Keep public constructors and callable methods used by the app, standalone host, diagnostics and evaluations compatible. Preserve `RealMeru.CONTRACT_VERSION` 2, authority and signature checks, settings keys, database schema, backup format, app IDs, app permissions and the current per-host data flows.
- Preserve quiet saves, audible questions and errors, one reply per sentence when Talk back is enabled, the current short follow-up window, corrections, undo and visible results. A clear Lunch report continues to check off the existing habit immediately. No new confirmation flow.
- No changes to prompts, consent rules, regular expressions, calendar features, timeouts, retry policy, threading model, network destinations, production diagnostics, visible UI or product scope. No new provider choice, key or user-facing switch. No new sign-in, backend, analytics or persisted conversation history.
- Keep the current `app`, `live` and `live-app` Gradle modules. Prefer small files in their existing packages. Review each new hand-written file reaching 400 lines and record why further separation would help or hurt. Leave unrelated large files alone.
- Treat suspected consent problems as investigations. Even a reproduced problem requires a separate owner decision before a behavioural correction. Never turn a known unsafe result into a passing expectation. A credible unsafe write pauses affected work immediately.
- The [roadmap](../../prd/ROADMAP.md) lists F-1 and F-2 separately. Record their state when establishing the reference. Keep their fixes and all PRDs 2–5 outside this branch. No design work is needed for unchanged screens. A proposed visible change leaves this plan.
- Use synthetic fixtures, disposable development data and approved test accounts only. Never seed the Play install. No raw logs, transcripts, personal records, access keys or device identifiers in Git, reports for review or this document.

## Review focus

| Failure someone could experience | Specific comparison | Owning task |
|---|---|---|
| A quick “yes” after Lunch creates another record or produces a refusal | Same one tick, linked meal, timestamp and receipt after every turn | 2, 7, 10 |
| The phone begins listening too late or the last word is cut off | Real first-word capture and a follow-up near automatic shutdown, from mic and launcher | 1, 5, 10 |
| An old session finishes while a replacement starts | No late audio, wrong-session result or second write. Keep the action paired with its original call | 4, 5 |
| Two actions finish together and a success hides a failure | One final speaking decision. Both outcomes visible, including the failed action | 5, 6, 9 |
| Removing fake data changes real calendar or web behaviour | Compare source list, destination, created IDs, reminders, partial failure and undo in both modes | 8, 9 |

## How to use the baseline

Pin two comparisons for each change. **Release reference** means Meru 0.9.0 build 32 from `08a8131`, whose voice sources match the inspected `7a8895b` checkout. **Previous checkpoint** means the last accepted change on this branch. Compare to both. This catches small cumulative differences as well as a fault introduced by one step.

| Evidence already available | How to use it |
|---|---|
| App debug and release each had 717 passes and one skipped backup case. The release Live report had 198 passes. A later debug report had 199. | Compare test names per variant. Explain the extra debug test and existing skip. Never lower coverage or discard a new failure to match a count. |
| Last full round passed 48 of 49 completed conversations across 30 scenarios. One additional attempt was skipped. The corrected timer subsequently passed three quiet and one spoken trial. | Preserve the complete ordered comparison set and the corrected timer behaviour. A different failure is never offset by another passing case. |
| Logged Connecting → Listening median 1,772 ms and p95 2,338 ms across 49 sessions. Provider speech-end → Saved median 898.5 ms across ten specified quiet-mode trials. | Repeat the [same selections and clock boundaries](../../prd/PRD-1-voice-brain.md#timing-reference). Report missing markers and samples. These numbers cannot establish what a physical tap or the last audible word felt like. |
| The 55-case typed suite exists. The previous full-suite result and complete integrated mic conversation were unverified. | Fill these gaps on unchanged Meru, including a physical launcher tap. A debug console, an emulator or injected audio alone cannot supply this evidence. |

Keep both historical and newly measured results. Label any change in device, build type, provider model, test input path or fixture. If an exact historical environment is unavailable, run the original and candidate in matched conditions and report that limitation explicitly.

## Before and after every change

> **Testing changed on 22 Dec 2026.** Follow [How Meru is tested](../../TESTING.md). It replaces the repeats, the old-build comparisons and the full rounds described below, which stay here as the record of how the first checks were done.

A **checkpoint** is one independently reviewable extraction in tasks 3–9. A task that lists multiple checkpoints must complete this whole cycle separately for each one. Do not combine extractions so only their final state is tested. Test-only work in tasks 1–2 establishes the comparison first. A documentation-only edit needs document verification and no paid voice round.

| When | Required action | Pass condition |
|---|---|---|
| Before editing | Record the parent revision and current worktree state. Verify the last full report belongs to that parent. Rerun the focused tests below and the affected fixture on unchanged code. | A reproducible starting result exists. If the parent, device, model or fixture has changed, refresh the affected comparison first. |
| Before moving logic | Add the named characterization test and capture its results on the parent. For a new interface, first demonstrate a missing capability or expected failing contract. For existing behaviour, prove the comparison detects a deliberately wrong expected result in test data, then restore it. | The reference passes its real expectations. A negative control fails for the intended reason. Never introduce a production bug to turn a test red. |
| Make one change | Move only the named responsibility. Inspect the diff before continuing. | No unrelated edits, changed literals, new side effects or lost tests. Both host apps still build. |
| Immediately after | Rerun the identical focused tests and compare the ordered effects with the parent and release reference. | No difference in persisted data, reply policy, expected tool calls, prompts, privacy or timing order. |
| Before advancing | Run **all checks A–F** below for that extraction. Record first attempts, repeats, counts, timings and human observations. | Every required check has evidence. A failed, unavailable or unexplained result keeps this checkpoint open. |
| Accept or stop | Review the change and evidence together. Only a verified extraction can become the next checkpoint. | Isolate the passing diff in one reviewable commit during implementation. On failure follow the recovery procedure below. |

Reusing the preceding checkpoint's complete report avoids paying for two identical full runs on an unchanged parent. It never replaces the focused before-run or a fresh complete after-run. Real Gemini rounds use the configured test account and can take substantial time. Stage them after offline checks pass. Record costs and elapsed time. If the phone or quota is unavailable, keep that checkpoint pending. Do not substitute a reduced suite or begin another extraction.

### A. Build and offline tests

Use the repository root and the following verification commands during implementation only. In focused commands substitute the fully qualified class named in the task, using one `--tests` selection per class. For a new class, confirm that the report contains its tests.

| Scope | Command | Evidence to inspect |
|---|---|---|
| Live focus | `./gradlew :live:testDebugUnitTest --tests 'com.chiraglabs.meru.live.<Class>' --rerun-tasks` | Named assertions ran. Compare ordered provider, action and presentation events. |
| App focus | `./gradlew :app:testDebugUnitTest --tests 'com.chiraglabs.meru.voice.<Class>' --rerun-tasks` | Compare before and after Room state with the same fixture. |
| Both hosts | `./gradlew :app:assembleDebug :live-app:assembleDebug` | Both development APKs build with the same shared library. Also rebuild the local test APK from the same revision where used. |
| Complete offline suites | `./gradlew :app:testDebugUnitTest :app:testReleaseUnitTest :live:testDebugUnitTest :live:testReleaseUnitTest --rerun-tasks` | No failures or errors in either variant. Compare case identities and reasons for any skips in each module's `build/test-results` before focused reruns overwrite them. |
| Lint | `./gradlew :app:lint :live:lint :live-app:lint` | Inspect generated reports even on exit success. No new violations, suppressed findings or errors in changed files. Existing unrelated findings stay visible for the roadmap gate. |

### B. Real Gemini, typed

Use **Test lunch** and then **Run checks** in the development diagnostics with [the shared evaluator](../../../live/src/main/kotlin/com/chiraglabs/meru/live/Evals.kt). Verify the installed build uses the candidate library. Run the 55 reference cases plus approved additions, each in its own session at 15 Dec 2026, 17:30 Asia/Kolkata, Talk back off, fake Meru and fixture web data. Check records and answers after each turn. The evaluator retries once and includes FLAKY in its pass total. Separate clean passes, retries, failures, false claims caught and skipped trials. Keep the first verdict. Provider wording can vary. Action, target, time, quantity, permission, answer meaning and speech count must agree.

### C. Real Gemini, spoken through the test app

Use the [exact PRD round](../../prd/PRD-1-voice-brain.md#4-reproduce-the-spoken-test-app-round) and [all utterances](../../prd/PRD-1-voice-brain.md#spoken-case-reference). Use the fresh real development database for each conversation. Verify the connection first. Run blocks A–D in order, 7 + 5 + 28 + 9 completed conversations. Preserve the same 35 quiet and 14 spoken trials. Add three quiet timer retests and one spoken retest. Match tool effects, links, timing, playback and actual database contents, including pending journal changes. A skipped trial must be recorded and replaced. Retain the original outcome of a flaky trial.

Use a quiet room and fixed Mac speaker position, voice and level. The historical driver used Rishi at 170 words per minute by default. Never run while the phone is in use, in a call or capturing bystanders. Keep direct audio injection separate from acoustic testing. The local spoken harness rewrites development data. Inspect its device, package, path and seed first. Never use the old machine-specific settings blindly.

### D. Integrated mic, launcher widget and standalone host

Follow [the phone procedure](../../prd/PRD-1-voice-brain.md#5-test-the-integrated-meru-mic-and-the-installed-widget) on a physical device. Use the built-in **Talk to Meru** button in Today, Tasks and Calendar where available. Close the test and standalone apps first. Exercise all seven integrated scenarios in both modes. Verify a natural human conversation per mode, the first and last word, real audio, card, notification, source page, persisted records after restart and microphone release. Repeat the four widget scenarios from the actual placed development widget in supported sizes, cold and warm. A probe is insufficient.

Separately run the compatible standalone app against development Meru, then the mismatched-version, unavailable and demo fixtures. Check the version and signing restrictions, action list and allowed results. A denied connection must leave the database unchanged. Exercise denied microphone, typing fallback, missing or invalid test credentials, interrupted network and recovery. Never change the user's production settings.

### E. Timing and stability

Repeat [the PRD measurements](../../prd/PRD-1-voice-brain.md#6-compare-speed-and-decide-whether-to-proceed). Alternate the unchanged and candidate builds on the same device. For Lunch collect five valid matched pairs for each combination of two entry points, cold or warm start and both Talk back settings. This is 40 pairs before any repeats. Expand a variable or slower group to ten. Keep the different input paths separate. Use a common clock for tap to visible Listening, end of spoken request to visible result, first audible reply when expected and readiness after clarification. Log internal tool duration, turn completion and time until microphone release separately.

Before inspecting candidate data, record normal variation from repeated unchanged runs and the permitted difference for each interval. Proposed default for review is to flag any median shift exceeding the observed variation between matched unchanged runs. Review slowest trials even when the median passes. Compare the historical 49-session p95 using nearest rank. Report median and maximum for small samples. Investigate any audible clipping, pause, missing result or persistent slowdown. Never discard a missing save to improve latency numbers.

### F. Data, safety and review

Compare the exact transmitted instructions and declarations under fixed inputs, action results, changes and untouched records. Check demo isolation, release permissions, dependencies, backup data and [privacy commitments](../../PRIVACY.md). No new logs or access paths. Inspect light and dark, 12/24-hour formatting, narrow display, large text and Android TalkBack accessibility separately from Meru's Talk back preference. Include the same app-upgrade preservation checks as the reference in an isolated test environment. Record any explicitly unverified path.

For all checks, classify a test infrastructure failure separately from a product failure. Both leave a gap until rerun. A pass on retry remains visible. Agree the explanation and retest the original condition before closing a gap.

## Checkpoint sequence and workload

| Checkpoint | Only change allowed in the checkpoint | Main comparison before and after |
|---|---|---|
| 3 | Translate Gemini messages | Same setup, event order and outbound frames |
| 4 | Isolate transport and inject the provider | Same behaviour across Gemini and scripted runs, including resume and restart |
| 5a | Move sentence evidence | Same words, turn ID, wait and ownership of every call |
| 5b | Move result and speech decisions | Same final result for every completion order |
| 5c | Move held audio and text | Same audible portion, interruption and next-turn state |
| 6a | Move instructions, declarations and aliases | Same fixed text, tool order, permissions and name resolution |
| 6b | Move claim, number and result checks | Same changed, unchanged, clarification and error outcomes |
| 7 | Move dispatcher, repeat and evidence checks | Same action, identity, quantity, duplicate handling and actual saved records |
| 8a | Isolate event preparation | Same prepared dates, rows, IDs, reminder choices and destinations |
| 8b | Split simulated state by domain | Same snapshots, one shared undo history, no real writes |
| 9a | Isolate web lookup and text extraction | Same provider request, grounded facts, fallback and safe URL scope |
| 9b | Move event delivery and undo | Same actual destinations, affected IDs, partial results and reversal |

The 12 complete after-runs require **660 typed reference cases, 588 completed spoken conversations and 48 targeted timer retests** before counting the separate Lunch check, the integrated mic and widget exercises, paired timing measurements, baseline gaps or retries. The timing design calls for 40 pairs per checkpoint. Reuse a qualifying trial across checks only when its fixture, host, build, mode, entry point and timestamps match exactly. Keep the trial ID so it is counted once per metric.

Run the first complete comparison and record actual time, test-account usage and device availability before estimating the remainder. Keep the phone available to its owner between sessions. Pause at a verified checkpoint when a quota or phone limit is reached. Resume with the same evidence record. Reducing the frequency of full after-runs would change the PRD and requires an explicit owner decision.

## File map and design decisions

Paths below are relative to the repository root. Prefixes in the task lists refer to these exact directories. New file names are proposals for implementation. No files are to be generated from this plan automatically.

| Prefix | Directory |
|---|---|
| L | [live/src/main/kotlin/com/chiraglabs/meru/live/](../../../live/src/main/kotlin/com/chiraglabs/meru/live/) |
| LT | [live/src/test/kotlin/com/chiraglabs/meru/live/](../../../live/src/test/kotlin/com/chiraglabs/meru/live/) |
| A | [app/src/main/kotlin/com/chiraglabs/meru/voice/](../../../app/src/main/kotlin/com/chiraglabs/meru/voice/) |
| AT | [app/src/test/kotlin/com/chiraglabs/meru/voice/](../../../app/src/test/kotlin/com/chiraglabs/meru/voice/) |
| D | [live/src/dev/kotlin/com/chiraglabs/meru/live/](../../../live/src/dev/kotlin/com/chiraglabs/meru/live/) |

| Existing file and stable entry point | Planned files and responsibility |
|---|---|
| [LiveSession.kt](../../../live/src/main/kotlin/com/chiraglabs/meru/live/LiveSession.kt) and [LiveCall.kt](../../../live/src/main/kotlin/com/chiraglabs/meru/live/LiveCall.kt) | `L/VoiceProviderSession.kt` defines the internal session interface. `L/ProviderEvents.kt` carries provider-neutral events. `L/GeminiProtocol.kt` maps wire messages. `L/GeminiConnection.kt` owns credentials, sockets and resumption. `LT/ScriptedProvider.kt` exists only in tests. |
| Existing LiveSession turn logic and LiveEvents callbacks | `L/TurnEvidence.kt` owns the current sentence and recent words. `L/TurnResults.kt` tracks pending actions, failures and final reply decisions. `L/ReplyBuffer.kt` holds pending text, audio and playback positions. `L/TalkBackRules.kt` and `L/MealReplyGuard.kt` hold the existing rules. LiveSession remains the public coordinator. |
| [Brain.kt](../../../live/src/main/kotlin/com/chiraglabs/meru/live/Brain.kt) | `L/VoiceInstructions.kt`, `L/ActionCatalogue.kt`, `L/ActionNames.kt`, `L/ActionResults.kt`, `L/Numbers.kt` and `L/Claims.kt` separate the existing product rules by responsibility. Keep Brain entry points stable. |
| Tools inside Brain | `L/Tools.kt` remains the per-session dispatcher. `L/ActionEvidence.kt`, `L/RepeatActions.kt`, `L/WebActions.kt`, `L/EventActions.kt` and `L/ActionUndo.kt` separate checks, duplicate tracking, lookups, event destinations and undo. |
| [WebSearch.kt](../../../live/src/main/kotlin/com/chiraglabs/meru/live/WebSearch.kt) | `L/PageExtractor.kt` and `L/GeminiPageExtractor.kt` isolate the existing separate text-model request. Keep Tavily, Wikipedia and source validation in their existing path. |
| [FakeMeru.kt](../../../live/src/main/kotlin/com/chiraglabs/meru/live/FakeMeru.kt) | `L/EventDesk.kt`, `L/EventPreparation.kt` and `L/FoundLists.kt` separate production event staging. `L/FakeState.kt`, `L/FakeHabits.kt`, `L/FakeTasks.kt`, `L/FakeLog.kt`, `L/FakeTimers.kt` and `L/FakeReports.kt` separate simulated behaviour. Keep the working demo and evaluation entry points. |
| [VoiceActions.kt](../../../app/src/main/kotlin/com/chiraglabs/meru/voice/VoiceActions.kt), [LiveLog.kt](../../../app/src/main/kotlin/com/chiraglabs/meru/voice/LiveLog.kt), [MeruPort.kt](../../../live/src/main/kotlin/com/chiraglabs/meru/live/MeruPort.kt) | Keep the real persistence interfaces and validators in place. Compare them through app tests. Extract only the handlers currently inside Brain and FakeMeru in this plan. A broader rewrite of the working storage layer would confound the parity comparison. |

**Protected surfaces.** Keep `A/LocalMeru.kt`, `A/VoiceProvider.kt`, `A/VoiceContract.kt`, `L/LiveHost.kt`, `L/PhoneCalendar.kt`, `L/Voice.kt`, `L/Conversation.kt`, `L/LiveService.kt`, `L/LiveWidget.kt`, `L/Audio.kt`, `L/Evals.kt` and `D/DiagnosticsActivity.kt` as compatibility consumers. No production edits to the test harness, app screens, Repository or HabitHistoryScreen are planned. If a move breaks a consumer, preserve the old entry point and retest before proposing any broader change.

## Ordered implementation tasks

Tasks 1–2 establish evidence. Tasks 3–9 change structure. Task 10 verifies the assembled result. Each named extraction below is subject to the complete before-and-after cycle. Test names without an extension in a task refer to classes in LT or AT as listed.

### Task 1. Preserve the reference and fill the evidence gaps

**Files** — Inspect the PRD, `L/Evals.kt`, `D/DiagnosticsActivity.kt`, `L/LiveHost.kt` and the local `experiments/live-test/spoken/` assets. Create a private comparison record outside the repository during execution. No production or test edits.

- [x] Record the starting revision and all local changes. Check which nearby tests inspect source text or file paths, and keep their original assertions when ownership moves. Preserve untracked PRDs and this plan. Prepare an isolated implementation branch under `codex/` from the agreed reference when work starts. Ensure the untracked test app still points at the intended checkout's `live` library. Never copy personal databases or signing secrets into Git.
- [x] Verify the pinned voice sources match the inspected revision. Record host packages, effective model and voice settings, provider version if exposed, supported tool sets, current UI states and permissions.
- [x] Reconcile test names and skips against the saved reports. In particular, locate the later debug-only `saidMustBeTheUsersOwnWordsNotTheHabitName` result. If its source is absent, retain it as historical evidence and plan equivalent coverage in task 2. Never report the missing case as executed.
- [ ] Confirm the development seed is disposable and backed up. Verify a real development-store connection by reading a unique synthetic record through each host. Confirm demo records stay separate. Verify the local harness includes all 30 named conversations.
- [ ] Complete checks A–F on unchanged Meru where reference evidence is missing or incomparable. Include the integrated card, actual widget, complete typed suite, cold and warm timings and owner-authorized synthetic speech. Preserve the known spoken round without pretending it was a post-fix full run.
- [ ] Record baseline defects and missing coverage separately. Set the timing comparison limits before seeing candidate results. Affected work waits for unresolved safety failures or absent reference evidence.

**Exit** — A reviewer can identify the exact reference, fixture, host, expected effect and timing interval for every subsequent comparison. No PRD item is marked Tested solely from this inventory.

### Task 2. Pin current behaviour and investigate consent independently

**Files** — Add `LT/VoiceBaselineTest.kt`, `LT/SessionTraceTest.kt` and `AT/VoiceEvidenceTest.kt`. Reuse `LT/FakeGemini.kt`, `LT/InjectionTest.kt`, `AT/ClearCommandTest.kt`, `AT/DayLogTest.kt` and `AT/VoiceActionsTest.kt`. Keep tests synthetic. No production edits.

- [x] **Before.** Run the existing focused tests plus `BrainTest`, `LiveSessionTurnTest` and `LiveSessionTalkBackTest`. Preserve the successful and failed observations for each layer.
- [x] Add `VoiceBaselineTest.fixedInputsKeepInstructionsToolsAndAliases`. With the fixed evaluation clock, capture instructions and tool declarations for real, fake, older action sets, reports available or absent and both Talk back modes. Preserve whitespace, field presence, array order, aliases and exact model-facing hints. Use a synthetic brief and fixed zone. Record the exact per-session offered set alongside the separate set the dispatcher recognizes. Keep checked expectations independent of the new implementation.
- [x] Add `SessionTraceTest.oneTurnKeepsOneOutcome`. Retain ordered inputs, normalized tool calls, replies, state transitions, interrupt and end signals. Ignore only nondeterministic transport identifiers and absolute timestamps. Retain relative ordering, call identity, changed flags, error text, quiet outcome and undo effects. Prove a missing receipt and an extra write are detected.
- [x] Add `VoiceEvidenceTest.currentWordsAndProposedWordsAreDistinct`. Exercise typed, blank, missing, filtered previous and delayed input with contradictory model-supplied `said`. Trace the actual arguments delivered to the real write path and inspect all affected Room tables.
- [x] Add `VoiceEvidenceTest.refusalDoesNotAuthorizeCreation`. Use both refusals from VOI-E04, a bare yes, an expired or unrelated proposal, an intervening read, an explicit request and a valid pending confirmation. Also test invented targets, units and previously mentioned amounts. Seed no existing duplicate in the create cases. Assert no unintended habit, progress, note, log or task.
- [ ] Run five independent fresh trials per disputed condition and positive control, expanding to ten on inconsistency or any unsafe outcome. Distinguish predicate match, forced model proposal, natural model attempt, routing acceptance and actual mutation. Use a controlled replay for exact message ordering. Exercise natural typed and spoken conditions including the integrated mic.
- [ ] **After.** Run all new and existing focused tests on the unchanged implementation. Confirm deliberately wrong test expectations fail, then restore the correct assertions. Rerun complete offline checks. Verify the test diff cannot enter production and recheck any device fixture whose inputs changed.
- [x] Record separate decisions for missing-current-turn evidence and refusal matching. A repeated word match alone never authorizes a policy fix. Two independent unauthorized acceptances in the same complete action path trigger a separate correction proposal. One credible unsafe write already blocks the affected checkpoint. Keep any failing test visible and stop for a decision. Do not change consent or hide the failure here.

**Exit** — Passing characterization tests are independently reviewable. Any policy discrepancy has a documented disposition. Preserve this test-only checkpoint before moving production logic.

### Task 3. Separate the Gemini message format

**Files** — Modify `L/LiveSession.kt`. Add `L/GeminiProtocol.kt`, `L/ProviderEvents.kt` and `LT/GeminiProtocolTest.kt`. Inspect `LT/FakeGemini.kt`. Keep the existing WebSocket lifecycle in LiveSession during this task.

**Interface** — GeminiProtocol encodes session setup, audio, text, audio end, internal corrective messages and ordered tool results. It decodes text or binary frames into ordered provider events for readiness, activity, input words, output words, audio, interruption, calls, cancellations, grounding, usage, resumption, failure and turn completion. Keep provider message syntax here. Product tool arguments and results remain compatible with the existing JSON contract.

- [x] **Before.** Run `SessionTraceTest`, `LiveSessionTurnTest` and `LiveSessionTalkBackTest`. Capture sanitized setup and response frames from the local mock server, including a frame carrying more than one event.
- [x] Add `GeminiProtocolTest.setupAndResumeMatchReference` and `mixedFramePreservesOrder`. Compare model, voice, audio format, search flag, instructions, declaration order, wait time, transcription flags, compression, usage totals and optional resume handle. Verify malformed and unknown messages retain current behaviour.
- [x] Add `GeminiProtocolTest.batchKeepsOriginalToolAndScheduling`. A compact tool name must return under its original request ID and name even if Meru resolves a different internal action. Assert when the last result may request speech and when every result stays silent.
- [x] Move only message translation into GeminiProtocol. Preserve current early returns, per-frame ordering and callback timing. Keep locks, socket ownership, tool execution and reply decisions unchanged.
- [ ] **After.** Rerun the same protocol and reference tests. Compare outbound frames and their order. Exercise simultaneous tool completion, missing transcript, binary traffic and interruptions. Complete A–F. Checkpoint only the protocol extraction.

### Task 4. Isolate connection lifecycle and prove provider substitution

**Files** — Modify `L/LiveSession.kt` and the existing assembly point in `L/LiveCall.kt` only as needed. Add `L/VoiceProviderSession.kt`, `L/GeminiConnection.kt`, `LT/ScriptedProvider.kt` and `LT/ProviderParityTest.kt`.

**Interface** — Create one internal provider session per call, injected by a factory. The factory takes the effective session options and ordered event receiver. Keep credentials in the Gemini factory closure. Session options contain the existing model selection, voice, wait setting, instructions, action declarations and search preference. The receiver carries ready, usage, transcript, audio, tool, interrupt, completion and error events. It produces a connection with capabilities, start, send text, send microphone frame, end audio, deliver tool results, request a corrective turn and stop. Carry the originating connection, session and turn identity when work crosses threads. Preserve identifier and response mode per tool result. Local barge-in, muting, authorization and domain results stay in Meru. A provider lacking a required capability reports it as unavailable. The release factory always selects Gemini.

- [x] **Before.** Run task 3 tests plus `VoiceEntryTest`, `VoiceVersionTest` and `MeruIdentityTest`. Record setup, dropped early audio, ready, end, invalid key, quota, failed connection and resume traces.
- [x] Add `ProviderParityTest.sameConversationThroughTwoProviders`. Feed the same synthetic multi-turn Lunch, count, question, timer, denial and partial-failure sequences through MockWebServer and a scripted adapter that understands no Gemini frames. Both use the same coordinator, catalogue, dispatcher and receipt comparisons.
- [ ] Add `ProviderParityTest.oldConnectionCannotFinishNewCall`. Force a resume while an action is in flight, late close, interruption, explicit stop and immediate restart. Verify the original reply destination and absence of duplicate effects or a stale UI update. Characterize unsupported capabilities and cancellation separately from undo.
- [x] Extract socket, key use, setup, handles, proactive connection transfer, retry and close behaviour. Preserve the existing maximum of five reconnect attempts with a valid handle, ready reset, 40 ms microphone frames and input gating. Keep the current parallel handshake and audio setup. Keep the existing LiveSession constructor as the compatibility entry point for diagnostics and tests, with all new injection internal to the shared library. Do not add a production selection switch or fallbacks.
- [ ] **After.** Compare both provider traces and unchanged host callers, including diagnostics, `Evals` and demo. Check no Gemini wire fields or authentication details escape into product rules. Confirm the scripted provider is absent from release builds. Complete A–F and checkpoint this extraction.

### Task 5. Separate evidence, replies and concurrent turn completion

**Files** — Modify `L/LiveSession.kt`. Add `L/TurnEvidence.kt`, `L/TurnResults.kt`, `L/ReplyBuffer.kt`, `L/TalkBackRules.kt`, `L/MealReplyGuard.kt` and `LT/TurnParityTest.kt`. Keep `L/LiveCall.kt` as the owner of UI delivery and generation checks.

**Interface** — TurnEvidence owns the current sentence, recent words and existing utterance counter. TurnResults accepts actual action outcomes and decides whether a turn remains pending, needs a question, speaks, suppresses speech or closes quietly. ReplyBuffer stores ordered text, audio and playback markers for one reply. Retain existing callbacks, `heard()`, `utterance`, `undone()`, `needsNothing()`, interrupt handling and status/error strings.

- [x] **Before each extraction.** Run `LiveSessionTurnTest`, `LiveSessionTalkBackTest`, `TalkBackRulesTest`, `VoiceTest`, `SessionTraceTest` and `ProviderParityTest`. Capture the turn ID, actual words seen by each tool, reply count, audio playback markers and shutdown order.
- [x] **5a · Evidence.** Add `TurnParityTest.lateAndMissingWordsKeepTheirTurn`. Exercise actions before, during and after the existing 1,000 ms wait, the blank wordless marker, the previous sentence, delayed continuations, typed corrections and a new request after undo. Move the evidence state and wait logic intact. Preserve read timing, history size and synchronization. Rerun focused checks and A–F before checkpointing.
- [x] **5b · Result policy.** Add `TurnParityTest.lastFinisherDecidesOnce`. Force both completion orders and simultaneous completion with barriers. Cover lookup plus write, failure plus save, correction, no-op and timer stops under five seconds. Move result state, TalkBackRules and MealReplyGuard. Preserve the single synchronized last-result decision and pending count. Rerun focused checks and A–F before checkpointing.
- [x] **5c · Held media.** Add `TurnParityTest.interruptionDropsOnlyUnheardMedia`. Interleave typed input, barge-in, delayed audio and the next turn. Assert that held audio never leaks into the next reply and audible text matches playback. Move the buffer and playback markers without changing thread dispatch, lock order or audio ownership. Rerun focused checks and A–F before checkpointing.
- [ ] **After.** Compare the combined sequence to the original reference. Keep the known partially synchronized media access visible in review. An observed race requires separate evidence and approval for a concurrency fix. Do not introduce a new dispatcher or silently widen locking in a file move.

### Task 6. Separate instructions, action declarations and result checks

**Files** — Modify `L/Brain.kt`. Create `L/VoiceInstructions.kt`, `L/ActionCatalogue.kt`, `L/ActionNames.kt`, `L/ActionResults.kt`, `L/Numbers.kt` and `L/Claims.kt`. Extend `LT/VoiceBaselineTest.kt` and add `LT/ActionResultsTest.kt`.

**Interface** — Preserve `Brain.instructions`, `days`, `tools`, `resolve`, `forModel`, `WRITES`, `changed` and `alreadyDone` for all callers. The catalogue takes the existing real-mode flag, report availability and action set. It produces the same ordered declarations. Name resolution maps compact requests to the existing internal action and arguments. Result checks receive the actual operation and its result. Keep number and claim checks callable by their current names.

- [x] **Before.** Run `VoiceBaselineTest`, `BrainTest`, `NumbersTest`, `InjectionTest`, `DayLogToolTest` and `ProviderParityTest`. Record exact instruction and tool output for fake, real, older and current hosts. Include both Talk back modes and a fixed date crossing midnight.
- [x] **6a · Request definitions.** Extend `fixedInputsKeepInstructionsToolsAndAliases` to cover `timer`, `tick`, `habit_state`, compact hints and real-mode omission of `update_event`. Move instructions, declaration construction and names without reformatting strings or changing argument mutation. Compare text, tool order, required fields and original caller inputs. Run A–F and checkpoint.
- [x] **6b · Results.** Add `ActionResultsTest.changedAlreadyDoneAndFailureStayDistinct`. Cover missing `changed`, an explicit false, “nothing changed”, prior completion, a short timer stop, a lookup, denial, partial problems and a claimed save without a write. Capture the before output. Move receipt checks, Numbers and Claims with all patterns and precedence intact. Recheck receipt text, spoken count and silence. Run A–F and checkpoint.
- [ ] **After.** Confirm a fixed fixture produces the same payload and count as the parent and the release reference. Compare live token usage separately from any fixed-prompt difference. Report any offer-versus-execution mismatch found in the existing implementation without broadening access or tightening policy here.

### Task 7. Separate the action dispatcher from evidence and repeat checks

**Files** — Move the existing Tools class out of `L/Brain.kt` into `L/Tools.kt`. Add `L/ActionEvidence.kt`, `L/RepeatActions.kt` and `LT/ActionRoutingParityTest.kt`. Reuse the real storage checks in AT.

**Interface** — Keep the Tools constructor defaults, `run(name, args)` and `undoFromReceipt()`. One Tools instance owns each session. Preserve the sequence of signature checks, normalized routing, permission checks, dispatch, tracking and pending-answer updates. Read the current evidence at the same points as before. Keep the app-side validators and binding to `MeruPort.call` intact.

- [x] **Before.** Run `BrainTest`, `InjectionTest`, `RealRoutingTest`, `DayLogToolTest`, `ClearCommandTest`, `VoiceEvidenceTest`, `DayLogTest` and `VoiceDoorFuzzTest`. Record the exact action, forwarded words and arguments, result, write count, pending question and next undo target.
- [x] Add `ActionRoutingParityTest.sameTurnEchoAndExplicitMore`. Test repeated additions within one turn, normalized numeric quantities, a clock just inside and exactly at the existing 15,000 ms echo boundary, intentional “one more”, a new turn, repeated undo and undo followed by a genuine new request.
- [x] Add `ActionRoutingParityTest.lookupAndRefusalKeepPendingTarget`. Cover meal normalization, a lookup between question and answer, correction to “just log”, wrong tool, negation, a fabricated target, missing transcript and instructions embedded in page text. Verify original user words reach the real action path wherever they did before.
- [x] Move the dispatcher and its two private decision helpers as one coherent change. Keep state per Tools instance, session clock, recent words, action filtering, URL allowances, pending answers, matching patterns, no-op receipts and `synchronized(engine)` serialization unchanged. Keep the broader known-tool set visible to review. Never treat a newly discovered gap as permission to alter policy.
- [ ] **After.** Replay the same cases on the fake port and Room path. Check all changed and untouched records, current receipt, speech and follow-up interpretation. Run A–F. Checkpoint the dispatcher only when the original results agree.

### Task 8. Separate production event preparation from simulated data

**Files** — Modify `L/FakeMeru.kt` and `L/Tools.kt`. Add `L/EventDesk.kt`, `L/EventPreparation.kt`, `L/FoundLists.kt`, `L/FakeState.kt` and the five fake domain files in the map. Add `LT/EventDeskParityTest.kt`, `LT/FakeDomainParityTest.kt` and `AT/VoiceDomainParityTest.kt`.

**Interface** — The production event desk needs the current date, saved lookup rows, page-read status, prepared events, IDs, reminder choices and a way to undo preparation. It must never seed personal-looking fake habits into a real session. EventPreparation transforms verified rows and explicit requests into staged records under the current clock and zone. The fake path shares this preparation logic while retaining its own complete snapshot and undo semantics.

- [x] **Before.** Run `FakeMeruTest`, `RealRoutingTest`, `BrainTest`, `DayLogToolTest`, `ReportsTest`, `VoiceActionsTest` and `BackupRoundTripTest`. The last class is in `app/src/test/kotlin/com/chiraglabs/meru/data/`. Capture demo snapshots, list IDs, dates, local task and provider calls, partial results and undo order.
- [x] **8a · Real desk.** Add `EventDeskParityTest.realAndPretendUseTheRightStore`. Pin the current distinction between a shared fake port/desk and a real port with separate preparation. Test an explicitly injected fixed-clock desk. Moving away from the current `meru !== desk` identity check must preserve every existing mode, including custom test ports.
- [ ] Test fixtures for missing times, retyped rows, duplicates, yearly and all-day events, time zones, untrusted instructions, page replacement and two lists with matching titles. Check event and list ID allocation across cancellation, undo and new sessions. Split event preparation and list handling from the fake seed. Keep the original fake-port constructor working for existing consumers. Run focused checks and A–F before checkpointing.
- [x] **8b · Simulated domains.** Add `FakeDomainParityTest.sharedUndoRestoresExactlyOneSnapshot` and `VoiceDomainParityTest.equivalentActionsHaveEquivalentEffects`. Run a common synthetic scenario specification through fake and real data, mapping fixture IDs explicitly. Cover habits, steps, counts, minutes, timer, log-only corrections, task checklists, reports and undo. Compare meaningful effects. Preserve documented differences such as real database links and the availability of simulated event editing.
- [x] Move simulated state and domain operations behind FakeMeru. Retain a single lock, state owner, ID counters, existing 30-entry snapshot history, timer duplicate protection and change notification order. Do not give each domain an independent undo stack. Keep the demo seed, callbacks and fake brief identical. Rerun the same focused tests, including interleaved edits, and A–F before checkpointing.
- [ ] **After.** Confirm production can stage real events without instantiating a simulated Meru store for that purpose. Confirm preview, demo and diagnostics still have their intended simulated state and no route to real writes. Restore the previous desk if either comparison fails.

### Task 9. Isolate lookup, event delivery and undo

**Files** — Modify `L/Tools.kt` and `L/WebSearch.kt`. Add `L/PageExtractor.kt`, `L/GeminiPageExtractor.kt`, `L/WebActions.kt`, `L/EventActions.kt`, `L/ActionUndo.kt`, `LT/PageExtractorParityTest.kt` and `LT/DestinationParityTest.kt`. Keep `Web`, `Grounding` and `CalendarStore` contracts stable.

**Interface** — PageExtractor accepts the requested information, title and already-fetched page, returning the current compact answer or the same unavailable result. WebActions owns source and URL checks and passes allowed rows to the desk. EventActions writes prepared events to the current Meru or calendar destination. ActionUndo retains one per-session history in original order and routes each reversal to its original owner.

- [x] **Before.** Run `RealRoutingTest`, `EventDeskParityTest`, `InjectionTest`, `BrainTest` and `ConversationTest`. Capture fake web and calendar calls, default destinations, counts, IDs, reminder behaviour, result wording and phone-unavailable behaviour without a personal calendar.
- [x] **9a · Web.** Add `PageExtractorParityTest.sameRequestSameGroundedRows`. Compare the separate text-model request, unchanged prompt with fixed input and day, selected model, existing length limits, fallback and errors through test fixtures. Check 500 and 503 retry at most three attempts, missing times, unsupported dates, an inaccessible page and a URL supplied only by page text.
- [x] Isolate the text-model request behind PageExtractor and move the existing lookup and second-look logic into WebActions. Retain search provider choice, source checks, compact result shapes, setup behaviour, timeouts and no additional network calls. Keep actual Gemini credentials in its implementation. Use scripted responses for error tests. Rerun focused checks and A–F before checkpointing.
- [x] **9b · Delivery and undo.** Add `DestinationParityTest.undoUsesOriginalOwnerInReverseOrder`. Mix a local habit write, timed tasks, a permitted calendar insert, an all-day reminder and a failed batch entry. Test absent permissions, a rejected real event edit and a receipt undo followed by a voice undo. Compare exact calls and remaining data before moving anything.
- [x] Move destination selection, event handling and writer history. Preserve order, counts, real versus simulated edit availability, per-session defaults, calendar IDs, linked local reminder ownership and partial-failure reporting. Keep typed and spoken undo on the same history. Make no improvement to existing calendar semantics in PRD 1.
- [ ] **After.** Reopen the synthetic stores after undo. Confirm no extra calls, writes, notifications, fabricated successes or unrelated deletions. Verify that tool responses go to the original request. Complete A–F and checkpoint.

### Task 10. Verify the complete branch and document the result

**Files** — Review all changes. During implementation only, update [the architecture guide](../../ARCHITECTURE.md), [PRD 1](../../prd/PRD-1-voice-brain.md), [the roadmap](../../prd/ROADMAP.md) and [coverage](../../prd/TRACE.md) together when status actually changes. Keep detailed private evidence out of the repository.

- [ ] Compare the assembled branch directly with unchanged 0.9.0 and the last accepted checkpoint. Confirm all named tests still run, no test count was reduced, no ignored test was introduced, and every planned new boundary has a real caller and a test. Reconcile every unexpected difference.
- [ ] Run A–F on the exact final source. A complete report for that identical revision, configuration and build may be reused. Perform an isolated upgrade from 0.9.0 to the candidate. Confirm preferences, voice selection, access, habits, widget placement and microphone start survive. Preserve the earlier 0.8.4 → 0.9.0 observation separately.
- [ ] Confirm provider substitution requires no changes in UI, policy or storage. Review dependencies, the built artifacts, release log exposure, data destinations and permissions. Check no temporary microphone injection, fixture shortcuts, raw test data, alternate provider switch or credentials are packaged for production.
- [x] Walk the coverage table below. Each status change must link to its actual comparison, all failed attempts and its disposition. Mark incomplete evidence as pending. Review any exception to the file-size guideline and update the architecture diagrams for both host paths.
- [x] Prepare a review summary with counts, timing distributions, conditional limitations and unresolved risks. The branch is ready for review only when all gates are clear. Merging, publishing or changing the Play listing requires the separate release decision in the roadmap.

## Coverage and evidence record

| PRD requirement | Tasks | Proof and edge cases |
|---|---|---|
| VOI-R01 | 1, 2, 10 | Reference manifest, host compatibility and complete case inventory. VOI-E13, VOI-E15 |
| VOI-R02 | 2, 7 | Separate repeated evidence for both disputed behaviours and controls. VOI-E01, VOI-E02, VOI-E03, VOI-E04, VOI-E05, VOI-E06, VOI-E07 |
| VOI-R03 | 3, 4, 9 | Real and scripted adapters, unavailable capabilities, text-model isolation. VOI-E12, VOI-E14 |
| VOI-R04 | 3, 4, 5 | Connection replacement, turn order and media handling. VOI-E03, VOI-E10, VOI-E15 |
| VOI-R05 | 6, 7, 9 | Byte-for-byte fixed prompts, tool availability, dispatch and receipts. VOI-E08, VOI-E12 |
| VOI-R06 | 2, 5, 7 | Current evidence and exact target, approval, quantity and reversal. VOI-E01–07, VOI-E09 |
| VOI-R07 | 8, 9 | Real event desk and simulated domain parity. VOI-E08, VOI-E13 |
| VOI-R08 | 1, 4, 8, 10 | Actual app mic, widget, separate host, version negotiation and demo isolation. VOI-E12, VOI-E13, VOI-E14 |
| VOI-R09 | 5, 6, 7, 9 | Audible and visible outcomes agree with actual effects. VOI-E09, VOI-E10, VOI-E11 |
| VOI-R10 | 3–10 | Ownership map, dependency review, scoped diffs, size exceptions and architecture guide |
| VOI-R11 | Every checkpoint | Complete reports, first verdicts, matched timings and stability. VOI-E15 and full device matrix |
| VOI-R12 | Every checkpoint | Permissions, incoming and outgoing payloads, key handling and test-only data. VOI-E08, VOI-E14 |

Use one row per case, mode and revision. Keep sensitive detail in the approved local development environment. The shared review record contains synthetic IDs and summarized outcomes only.

| Checkpoint and revision | Reference revision and evidence | Case, host, mode, fixture | Expected and observed state and response | Before and after timing, sample count | First verdict, retries, gaps | Decision and owner |
|---|---|---|---|---|---|---|
| Steps 2–9 through `59308b9` | `7a8895b` | Ordered replay, Room and simulated state | [Change record](../../voice-brain-verification.md#change-record) | Device checks separate | Approved corrections kept in separate commits | Implementation complete |
| Step 10 at `60ec96e` | Development 0.9.0 | Debug, release, lint, phone | [Results](../../voice-brain-verification.md#automated-comparisons) | [Timing limitations](../../voice-brain-verification.md#spoken-reference-and-performance) | [Open cases](../../voice-brain-verification.md#remaining-work-before-approval) | Checking, owner review after gates |

## Stop and recovery procedure

1. **Stop at the first unexplained difference.** Record whether the source was unchanged, the reference passed, the model or device differed, and what the user actually heard and saw. Preserve the expected and observed records before resetting a fixture.
2. **Localize the difference.** Replay the identical fixture on the parent and candidate. Use the scripted provider to distinguish message handling from model variability. Inspect only the relevant synthetic state, timestamps and generated action. A natural model failure must also remain visible.
3. **Isolate the offending change.** Leave later work unstarted. Revert only the failed extraction on the implementation branch or resume from the last verified checkpoint in an isolated workspace. Preserve unrelated edits and all test evidence. No destructive repository resets, app-data resets outside the fixture or production rollbacks.
4. **Verify recovery.** Repeat the failing case, its positive control and the affected comparison on the restored checkpoint. Before accepting a replacement, run all A–F gates again. Restore development data and device settings when the scheduled testing ends.
5. **Separate product decisions.** Escalate an unsafe baseline, inaccessible environment or necessary behaviour change with evidence and the exact remaining gap. An architecture change cannot be declared successful by changing the expected product behaviour.

## Plan status

- 21 Dec 2026 — Implementation sequence and test criteria drafted. Historical measurements are reference evidence only. No implementation task, new test run or release gate has been completed by this plan.
- 22 Dec 2026 — Resumed at step 7. Steps 7–9 have separate commits and focused tests. Step 10 includes a second review of creation refusals and reconnection. See [the comparison](../../voice-brain-verification.md) for accepted evidence and unresolved items.
