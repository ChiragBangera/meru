# PRD 1 verification on 22 December 2026

**Ready. The open items at the end are accepted.** The voice architecture is on `codex/prd-1-voice-brain`. Nothing has been published. The Play app was never touched.

[PRD and original 0.9.0 evidence](prd/PRD-1-voice-brain.md) · [Implementation plan](superpowers/plans/2026-12-21-prd-1-voice-brain.md) · [Current architecture](ARCHITECTURE.md)

## Scope and reference

The starting checkout was `7a8895b`. Its voice sources matched the 0.9.0 build 32 release at `08a8131`. The comparison below is against a fresh development build of that source. Keep the older release round of 48/49 and its timer retest separate from this rerun. The candidate code and tests are at `60ec96e`. Both Meru development APKs identify as 0.9.0-dev build 32, so the version label alone cannot distinguish them.

The owner authorized separate habit-creation corrections after repeated failures. The structural work keeps Gemini, the English prompt, save policy, caller interfaces, tool descriptions, timeouts, UI, storage schema and calendar behavior. A clear report still checks off a matching Lunch immediately. The existing day-only football request can leave the time unspecified. It did so before the refactor. No new calendar clarification policy was introduced. F-1, F-2 and PRDs 2–5 remain separate.

## Automated comparisons

| Suite, per variant | Fresh reference | Candidate | Result |
|---|---:|---:|---|
| Meru debug and release | 717 passed, 1 skipped | 734 passed, 1 skipped | 17 additional passes in each |
| Live debug and release | 198 passed | 226 passed | 28 additional passes in each |
| Android lint on Meru, Live, standalone | 162, 27, 2 findings | 162, 27, 2 findings | No new findings by rule, message and filename |

Both variants have identical test names in each module. No reference tests were removed and no skip was added. The existing skipped test is `BackupV8Test` with a real backup fixture. The extra historical debug result `saidMustBeTheUsersOwnWordsNotTheHabitName` had no matching test in the starting checkout. `VoiceEvidenceTest` supplies current-word, proposal and persisted-state checks. Meru lint still reports 22 existing `NonObservableLocale` errors. Its successful Gradle task allows these findings. Keep this distinct from a clean lint result.

The development APKs for Meru, standalone Live and the separate test application built. The merged app's permission set matches the reference. No manifest, dependency, schema or resource changes were found. No test audio, seeded database or signing file was found by the development APK packaging checks. There is no new production endpoint, provider picker or persistent voice log. A signed store bundle remains outside this comparison.

### Change record

| Steps | Revision | Comparison |
|---|---|---|
| 1–2 | `058f3e1` | Pinned the fixed instructions and tool declarations, compact names and original quiet receipt. Compared the two approval hypotheses separately. |
| 3–4 | `2660def`, `0a89e66` | Moved wire messages and connection state behind a shared interface. Local WebSocket and scripted providers exercise the same decision layer. |
| 5 | `59db7a1`, `5c70848`, `0d22edb` | Split turn evidence, concurrent completion and held media. Tested arrival order, delayed and missing words, interruptions and completion order. |
| 6 | `7c7c6ba`, `220aa38` | Isolated prompt generation, action definitions, aliases, receipts, numbers and claims. Seven fixed fingerprints and the existing 15,000-character budget protect the model contract. |
| 7 | `291d185`, `7e23544` | Split the dispatcher, evidence and duplicate checks. 69 focused checks passed. Added standalone negotiation, signature, evidence and connection tests. |
| 8 | `f14508f`, `47125f6` | Separated event staging from simulated state. Compared domain behavior, linked records and undo. 93 Live and 167 app checks passed in the focused groups. |
| 9 | `a684551`, `59308b9` | Split web lookup, text extraction, event delivery and undo. A fixture initially treated a warning naming an excluded item as an offered item. Corrected the fixture after checking the reference. 101 focused Live checks passed. |
| 10 | `270bafd`, `60ec96e` | Replayed the same request after a socket transfer. Two glasses were added once. After review and the separate consent correction, 143 app and 29 Live checks passed, followed by the full comparison above. |

The initial offline run during review stopped before test execution to address new findings. The final run completed in one pass on the reviewed source. From step 7 the owner selected focused checks between full runs. Phone evidence belongs to the revision and input path actually used. It does not apply to every intervening change.

### Consent assessment

These were deliberately incorrect proposals sent through the real router and a fresh in-memory Meru Room database, unless a different layer is listed. The tests compare actual habits, links and completions. They show what happens **if** a provider makes the proposal. They do not measure how often a provider does so naturally.

| Condition | Before the respective correction | After |
|---|---|---|
| Missing transcript history, proposed Cycling creation | 10/10 created | 0/10 created |
| Bare yes without a proposal | 10/10 created | 0/10 created |
| Each of two explicit refusals, plus a previous topic followed by refusal | 10/10 created in each group | 0/10 in each |
| Empty last string, or never mind | 0/10 in each | 0/10 in each |
| Explicit Cycling request | 10/10 created | 10/10 created |
| Previous creation request followed by whitespace, scripted session and simulated store | 10/10 reused old words | 0/10 reused them. The positive control remained 10/10. |
| Pending Dinner conversion, refusal routed as a new habit, then an unrelated yes | 10/10 created per refusal | 0/10 per refusal for each of two routes opening the question |
| Refusing a new Lunch habit, forced through log or check | 10/10 changed data per route | 0/10 changed data per route |

The missing-evidence and refusal findings both reached the agreed repeated-save threshold. The owner approved a separate fix. See `a63017f`, `8319e78`, `7465bf5` and `60ec96e`. The first pass at cancelling stale questions also intercepted a separate meal question. The unchanged routing test exposed that failure. The final result distinguishes creation from reporting. Explicit names such as No Sugar and Stop Smoking, declining a reminder, a real open conversion and preserving the original Dinner entry and time have positive controls. An incorrect name, amount or intent outside these cases still needs its own evidence.

### What the safety tests do and do not prove

The current-word checks protect the tested habit-creation path. The approval is specific to that path. A lack of current words in a different domain can still fall back to the proposal, and a number in recent history can influence a later target. Ordinary meal reports retain the released action rules. Additional work in other domains needs the same controlled evidence, scope decision and positive controls.

## Connected phone

All real-provider trials used development builds. The typed suite uses the paid Gemini Live connection, a fixed 15 December 2026 17:30 Asia/Kolkata clock, fixture web data and simulated storage. Each failed case gets one automatic retry. Counts below include passes on that retry. Keep targeted repeats separate.

| Typed run | Evidence |
|---|---|
| Unchanged Lunch | 1/1, 44,286 tokens |
| Unchanged full rounds | First 8/55 with 45 network resolution failures. A separate attempt was interrupted. The comparable completed round passed 50/55 with 1,152,256 tokens and one unsupported claim caught. Two connection failures passed on a focused repeat. Timer minutes, new habit progress and the ambiguous meal still failed. |
| Before the review correction | Lunch passed 1/1 with 44,711 tokens. The full attempt passed 3/55. The timer failed and 51 sessions could not resolve the provider address after the phone went to sleep. |
| Candidate full round | 45/55, including steps on automatic retry. 1,074,648 tokens and two unsupported claims caught. Six connection failures. The three recurring reference misses remained. Lunch checked off and logged once, then the evaluation waited 90 seconds for a response to the following yes. |
| Targeted candidate repeat | 8/11, 349,267 tokens, zero unsupported claims caught. All six previously unreachable cases and steps passed. Lunch timed out on yes again and passed on its automatic retry. Timer minutes, new habit progress and the meal clarification failed again. |

Across the full run and its focused repeat, 52 distinct candidate cases passed at least once, as did 52 on the reference. The single-run candidate result remains 45/55. The three persistent failures are the same on both builds. Stopping meditation credited zero of the requested 12 minutes, the new habit missed the 20 already completed, and a meal clarification failed to finish the original report. These evaluations use simulated storage. Verify the proposed actions and real storage separately before any product correction.

### Focused Lunch comparison

The full fixture sends a clear Lunch report, a short yes and an explicit duplicate creation request. In quiet mode the short acknowledgment normally needs no audible reply. The harness waits for a turn-completion callback. A timeout alone cannot establish the outcome of the check-off or a need for spoken feedback. The reference test `LiveSessionTurnTest.aYesAfterASaveNeedsNoAnswer` also checks suppression of an unnecessary audible reply.

Two additional isolated evaluations using the original test APK on the same phone produced one clean pass and one failure on the follow-up yes, even after automatic retry. The failed trace shows the original Lunch was saved. This reproduces the timeout without the refactor. Of two additional isolated evaluations using the candidate APK, the first timed out on yes and passed on its automatic retry, and the second passed immediately. Each passing trace contained exactly one Lunch change. These samples do not establish the relative failure rate.

### Integrated app upgrade and typed fallback

On the same physical phone, first on the unchanged app and then after installing the development candidate in place, tested the integrated Today card with microphone permission denied. The first automation attempt stopped at Android's alternative denial button before submitting a message. The driver was corrected and the clean comparison passed on both builds. In each case the card switched to typing, accepted “I just now had lunch” and checked off the existing habit. Meru stored one linked meal and one check-off. No new habit or note appeared. The data survived closing the process. The session log showed no audio capture.

The runner checked that the development database matched the saved disposable reference before seeding. It restored the original database byte for byte and restored microphone permission and flags after each test. The development voice preferences remained unchanged through the upgrade and both tests. No production record was used. This verifies the typing fallback on a physical device. An acoustic mic or launcher result needs a separate run.

The separate test application also reached the signed development host through the Android content provider. It advertised the same 26 actions as the baseline and returned both the brief and today. The checked database still matched the original snapshot afterwards. This check used the test application's connection probe. The standalone launcher and its own voice session remain unverified.

### Spoken reference and performance

The earlier development test-app run used the Mac speaker and phone microphone with the synthetic development database. It passed 44/49 across rounds A–D. The five misses were day-only football in attempts 4, 8 and 9, the just-log correction in 23 and thanks in 35. All four additional timer trials passed. This evidence predates the structural changes.

| Reference path | Samples | Timing in milliseconds |
|---|---:|---|
| Test service, Connecting to Listening | 49 | Median 1,694, p95 2,528, range 1,506–2,710 |
| Test service, provider activity end to saved marker | 9 of the expected 10 | Median 138, range 62–947. One missing marker excludes a direct ten-case comparison. |
| Integrated card, Talk back off, Connecting to Listening | 14 | Median 1,197, range 567–1,434 |
| Integrated card, Talk back on, same markers | 5 | Median 1,030, range 933–1,270 |

The original card satisfied the stored-data checks in 13/14 quiet trials and 5/5 spoken trials. A follow-up near the quiet timeout was missed. In the quiet repeat case only the first two turns were heard. Extra replies during cancellation also deserve review. Data checks alone cannot certify what the user heard. The original session stopped for heat before completing the physical matrix. These markers do not measure physical tap to first visible response or human speech end to audible reply.

### Heat controls

The highest sampled processor temperature was 66.7°C on the Mac. The highest reported phone skin reading was 35.0°C. Both operating systems remained at their normal thermal level. The resumed builds ran at lower priority with one Gradle worker, two processors available to the JVM and in-process Kotlin compilation. During load the local runner sampled the Mac processor sensors and OS thermal state, plus the Android skin sensors and thermal status, approximately every four seconds. The conservative pause criteria for this run were 80°C on the Mac, Apple thermal pressure above nominal, 41°C on the phone or Android moderate thermal pressure. These are local workload controls. Neither device requested thermal mitigation during this resumed run.

## Coverage

Every transition starts at Todo in the 21 December draft. The [PRD tables](prd/PRD-1-voice-brain.md#requirements) carry current status. Built means code or fixtures are ready for broader comparison. Building means evidence or implementation is incomplete. Only specifically demonstrated requirements are Tested. No case is waived.

| IDs | Evidence and disposition |
|---|---|
| VOI-R01, VOI-R11, VOI-E15 | The baseline and test reports above identify cases, retries, variants and timing limits. Physical before and after pairs, stable long calls, actual launcher and human observations remain open. |
| VOI-R02, VOI-R06, VOI-E01–E07 | `VoiceEvidenceTest`, `DayLogTest` and `TurnParityTest` compare forced offers and actual changes. The repeated consent cases are covered above. Other actions can still fall back to the model's description. Numeric evidence can include previous sentences. Multi-topic, partial-transcript and stale-quantity coverage remains incomplete. |
| VOI-R03 | Tested by `ProviderParityTest` with a scripted provider and the Gemini adapter against a local WebSocket. The same host-independent action code produced matching replies and simulated state. A missing capability prevented connection. The normal public constructor selects Gemini. |
| VOI-R04, VOI-E09–E11 | `GeminiProtocolTest`, `ProviderParityTest`, `TurnParityTest`, `SessionTraceTest` and `ActionRoutingParityTest` cover wire order, transfer, same-turn replay, old callbacks, multiple actions, quiet saves and interruption. Actual restart, notification and playback behavior still need physical observation. |
| VOI-R05, VOI-E08, VOI-E12 | `VoiceBaselineTest`, `BrainTest`, `InjectionTest`, `PageExtractorParityTest` and `HostContractTest` cover offers, short names, URL restrictions and host checks. The recognized set is wider than the advertised set. Real event editing stays unavailable. More hostile inputs and unsupported combinations remain to be demonstrated. |
| VOI-R07, VOI-E13 | `EventDeskParityTest`, `FakeDomainParityTest`, `VoiceDomainParityTest` and `DestinationParityTest` cover shared staging, separate state, sample real and simulated writes, partial saves and reverse undo. A fake timer or calendar cannot prove OS side effects. Physical standalone and calendar comparison remains open. PRD 2 phase C replaced the event part: see [its record](prd/TRACE.md#prd-2-phase-c-implementation-record). |
| VOI-R08, VOI-E14 | `HostContractTest` checks trust, compatibility and missing hosts with Android test doubles. Real provider reachability failed intermittently. Verify all remaining permissions, invalid credentials, disconnects, both Talk back modes and clean shutdown on both installed hosts. |
| VOI-R09 | `ActionResultsTest`, talk-back and session tests protect duplicate, partial, failure and success handling. Inspect on-device receipts, corrections and audible output in the outstanding rounds. |
| VOI-R10 | Tested by source review, caller and test inventories, size checks and the [ownership map](ARCHITECTURE.md). Brain went from 916 to 33 lines, FakeMeru from 1,129 to 67 and LiveSession from 890 to 213. All new production files are below 400 lines. Large existing VoiceActions and LiveLog retain their unrelated responsibilities to limit changes to storage behavior. |
| VOI-R12 | Compared permission sets, dependency inputs, public callers, packaged development artifacts and fixed setup payloads. No new disclosure surface was identified. Final distribution review remains open. |

## Phone results on the new build

Added after the sections above, which describe the state before these checks. The new build is the
code at `60ec96e`, on the physical phone with made-up data, the Mac's voice and the phone's microphone.
Clock phrases used times after midnight, because the round ran at night.

| Check | New build | Old build |
|---|---|---|
| Spoken round through the test app, 53 conversations | 49 passed first time | 44 of 49, and 4 of 4 timer retests |
| Quiet Lunch from the mic and the real widget, cold and warm | Saved once every time, in all 35 runs over both builds | same |
| Lunch with Talk back on, mic and widget | 4 of 4 | 4 of 4 |
| Widget: clarify, timer, interrupt, both modes | 6 of 6 | 5 of 6, one sentence misheard |
| Mic inside Meru, 15 scenarios in both modes | 26 of 30 | not repeated in full |

**Speed.** Medians in milliseconds, old / new, four matched pairs each. No difference is larger than the
old build's own variation. The new build had two slow connections, about 2.5 seconds each.

| Talk back off | Tap to Listening | End of speech to visible save |
|---|---:|---:|
| Widget, cold | 3486 / 3412 | 2499 / 2470 |
| Widget, warm | 2232 / 2355 | 2455 / 2507 |
| Mic, cold | 1419 / 1550 | 1214 / 1183 |
| Mic, warm | 1576 / 1538 | 1121 / 1148 |

**Tokens.** The 53 conversations averaged about 26,000 tokens, against 25,000 on the old build. About 98%
is what Meru sends, mostly its instructions and action list.

### What failed, and what came of it

| Conversation | First result | One more try |
|---|---|---|
| Move a task, then delete another | The second sentence was not heard | Passed |
| Water count, Talk back on | "One more" was misheard | Passed |
| Timer, Talk back on | Four spoken replies instead of three | Passed |
| Bank and checklist, Talk back on | Two confirmations for one sentence, data right | Passed |
| Untick the walk | Misheard. Meru asked before unticking | Misheard again. Nothing wrong was saved |
| Lunch, then "No, just log it", Talk back on | Gemini said it was logged and changed nothing, so the tick stayed | Data right, but with extra replies after Meru's own check caught an empty claim |

The last one was checked without the phone. The recorded messages were replayed through the old and the
new code. Both answered identically, including every message sent back to Gemini, so it is not a
regression. Gemini answers in words instead of asking for the change. The 0.9.0 round has the same miss.

Two misses are the same on both builds and stay known problems: a sentence said just as the session closes
itself, about five seconds after a save, is not heard.

### Key, network and large text

Run once on 0.9.1. No key opens the key sheet. A wrong key says Google didn't accept it. With the network
blocked for the development app, Meru says the connection was lost, and the next session connects
normally. Nothing was saved in any of them. The voice card fits at the largest text on a narrow screen.

### After the pause changed to 2.5 seconds

The full unit suites and lint ran once on that source: 734 passed and 1 skipped in Meru, 229 passed in
Live, each in debug and release. Lint shows the same findings as before. The owner asked for no phone
retest of the longer pause, so the results above are for the old 0.8 seconds, and every reply or save now
starts about 1.7 seconds later than they show.

The development app's data, voice settings, text size and network access were restored and checked.

## Open

The owner accepted these as known gaps on 22 Dec 2026. The fourth moved to PRD 2.

1. A natural conversation in a person's own voice. Only the owner can do this.
2. Outside habit creation, an action whose words never arrive can still rely on Gemini's quote.
3. "Yes… actually no" in one breath, and an amount carried over from an earlier sentence, have no test of their own.
4. Writing to the phone's calendar. Moved to PRD 2, which rebuilds that part.
5. A very long session.
6. Two threads can still touch the newest words or held audio at the same moment, as in 0.9.0. No failure has been traced to it.

Nothing is published. Production waits for the whole roadmap.
