# How Meru is tested

One rule: **a pass is done**. Something runs again only if it could have broken, or if it did.
Owner's decision, 22 Dec 2026. It replaces the longer procedures in the PRDs and plans.

| When | What runs |
|---|---|
| While building | The unit tests for the code being changed |
| Once, when the PRD's code is finished | All unit tests and lint, one time |
| After that, on the phone | Only the conversations and screens the change can affect, each one time |
| Before a Play release | One short phone pass over the main paths |

Changing words, a setting's default or a document needs no phone check.

## When something fails

1. **Meru saved something nobody asked for.** Stop and find out why. Trying again never settles this.
2. **It failed the same way before the change.** Write it down as a known problem and move on.
3. **It is a new failure.** Look at why, then try that one again, once.
   - It passes: write down that it took two tries, and move on.
   - It fails again: it is a regression. Fix it, add a unit test for it, and check only that one.

A phrase the microphone misheard is written down as misheard, not as a Meru fault, if Meru did
the right thing with what it heard.

## What we no longer do

- Repeat a check that passed, to be more sure.
- Run the old build next to the new one. The last recorded result is the comparison.
- Run every check after every step.
- Time the voice on the phone, unless the change touches audio, the connection or start-up. Then
  three runs, compared with the last recorded numbers.

## What stays

- Unit tests come first and their number never goes down. They are fast, so they carry most of
  the weight, including every rule about what Meru may save.
- Checks run on the development app with made-up data, never on the Play app. They wait while
  the phone is in use, and the phone's data and settings are put back afterwards.
- Failures, second tries and anything skipped are written in the PRD, never hidden.
