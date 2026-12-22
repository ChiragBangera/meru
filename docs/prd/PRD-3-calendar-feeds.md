# PRD 3 · Calendar subscriptions and imports

**Approach and choices approved 22 Dec 2026 · [Phase A](PRD-3A-followed-calendars-design.md) built and checked, not on Play · [Phase B](PRD-3B-follow-a-calendar-design.md) built and checked, not on Play · Builds on [One calendar](PRD-2-one-calendar.md), which is merged**

[Roadmap](ROADMAP.md) · [Coverage](TRACE.md) · [Planning](PRD-4-plan-day-week.md)

## What a person should be able to do

“I already follow Formula One and MotoGP. Show the races in Meru. If I find a better schedule, help me subscribe once so later date changes and next season appear too.”

A useful result tells the person which source they are seeing, whether it can change automatically, how to add it, whether the phone sees it and who controls refresh. A schedule is trustworthy only to the extent that the publisher maintains it, the account subscribes to it and Android receives it.

**Agreed** — Google Calendar is the shared event store. Meru should surface followed calendars, help discover new schedules and support a deliberate import path. **Proposed** — prefer existing Google subscriptions and guided addition on Google Calendar. Decide separately whether downloading and maintaining feeds on the phone is worth the additional privacy and reliability work.

**Success** — one subscribed race produces one occurrence in Meru for that calendar, with the correct local start and source. When a publisher changes a race and the change reaches Android, it appears on Meru's next successful refresh without a second import. A static import is clearly labelled before any action. No test ends with a false “subscribed” claim or unrequested writes.

**Failure** includes a frozen list presented as live, a private link sent to search, a new copy of an already subscribed season, a made-up start time or a cancelled race silently blocking the planner after the provider has removed it.

## Current baseline and constraints

- PRD 2 already does much of the first journey. A followed calendar can be picked, shown, set to “Busy” and hidden, per account ([GoogleCalendar](../../app/src/main/kotlin/com/chiraglabs/meru/calendar/GoogleCalendar.kt), [the chooser](../../app/src/main/kotlin/com/chiraglabs/meru/ui/calendar/CalendarSourcesSheet.kt)). Its changes and cancellations show as soon as Android has them. Read-only events open in Google Calendar.
- Three gaps in that code, found by reading it on 22 Dec 2026:
  - A shown calendar whose sync is off counts as fully read, so Meru can call a time free when it doesn't know. The chooser says “Sync is off on this phone” and offers no way to fix it.
  - A shown race takes up free time like a meeting does, unless the publisher marked it “Free”.
  - Nothing tells a followed link apart from a calendar someone shared.
- By voice, a looked-up list of dates ([EventPreparation](../../live/src/main/kotlin/com/chiraglabs/meru/live/EventPreparation.kt)) is saved as separate events or tasks. They never change later, and Meru doesn't say so.
- Tavily can help find a publisher when configured. A search result alone cannot prove the URL is an active feed. Keep manual entry and existing subscriptions usable without a search key or voice session.
- [iCalendar](https://www.rfc-editor.org/rfc/rfc5545) is a data format. An .ics file can be a snapshot. A URL can point to an updating feed or a fixed season. A webcal link alone says nothing about its maintenance or trustworthiness.
- [Google Calendar's subscription guidance](https://support.google.com/calendar/answer/37100/subscribe-to-someone%E2%80%99s-google-calendar-android?co=GENIE.Platform%3DDesktop&hl=en) describes adding a public calendar from a URL in a computer browser. [Google's import guidance](https://support.google.com/calendar/answer/37118?hl=en) distinguishes file imports from continued syncing. There is no product promise of automatic subscription through a phone tap, guaranteed refresh interval or guaranteed presence on every device.

### Checked against Google's and Android's pages on 22 Dec 2026

| Question | What was found |
|---|---|
| Can the Google Calendar app follow a link? | No. [Google says](https://support.google.com/calendar/answer/37100?hl=en&co=GENIE.Platform%3DAndroid) it takes a computer's web browser. |
| Is there a link that opens Google's “add this calendar” question already filled in? | Yes, but Google [doesn't document it](https://til.simonwillison.net/ics/google-calendar-ics-subscribe-link). The owner opened one on 22 Dec and added a public calendar with it. Whether that was in a phone's browser isn't known. |
| How often does Google look for changes? | No official number was found, and Meru can't force it. Guides say anything from a few hours to about a day. |
| Can Meru turn a calendar's sync on? | Yes. Android lists [that setting](https://developer.android.com/reference/android/provider/CalendarContract.Calendars) among those an app may change. Tried on an Android 16 emulator: the change is kept. Not tried with a real Google account yet. |
| Can a phone import an .ics file? | Unclear. [Google's page](https://support.google.com/calendar/answer/37118?hl=en&co=GENIE.Platform%3DAndroid) still says to use a computer. [A report from October 2025](https://jetstream.blog/en/android-google-calendar-icalendar-import/) says the app gained it. |

## Approaches

| | Good | Costs |
|---|---|---|
| **1. Google follows, Meru helps** (approved) | One place for events. Works on every device and in Google Calendar. No new storage or background network. | Google decides how fast changes arrive. Following may need a computer. |
| 2. Meru follows links itself | Changes could arrive within an hour. Everything happens on the phone. | Breaks “Meru keeps no copy”. Needs background network, storage, and its own handling of repeats, time zones and cancelled events. Races wouldn't be in Google Calendar or on other devices. |
| 3. Only improve calendars already followed | Smallest | Doesn't help find or follow a new one. |

Signing in to Google from Meru was ruled out: Meru needs no sign-in.

## Shape of the work

**Phase A · Calendars you already follow.** Turn sync on from Meru. Never call a time free while a shown calendar isn't syncing. Say which calendars follow a link and that Google decides when they update. Choose whether a calendar takes up your time. Set your own reminder for a race.

**Phase B · Follow a new one.** Start from the calendar chooser or by voice. Paste a public link, or ask voice to find one. See what it is, then finish in Google. Meru waits, and offers to show the calendar once it reaches the phone. Before it is drawn, the prefilled Google link needs one try with a real account in a phone browser.

## Three distinct products in one journey

| User intent | Proposed path | Where changes come from |
|---|---|---|
| Show a calendar already followed | Select an existing Google calendar in Meru. Check account, device sync and visibility if missing. | Publisher → Google subscription → Android → Meru view. No Meru event creation. |
| Follow a new public schedule | Find the publisher or enter its public feed address. Preview the evidence. Guide the user through adding it to the chosen Google account. Return to Meru to find and enable it. | Google fetches from the publisher on its own schedule. New seasons require the same URL to continue covering them. |
| Import once | Explain that later changes will not propagate. Offer Google's file-import instructions for a chosen destination. Separately allow an explicitly reviewed set of dates through the normal event flow. | A snapshot. Future corrections are manual. No new hidden polling or automatic later re-import. |

Avoid a permanent second source of events under PRD 2's no-copy rule. A native phone subscription would require a new decision about storing feed state, network access outside Live, change detection, offline display, deletion, battery use and cross-device expectations. Direct account-level subscription automation would require a separate supported integration review. Neither is assumed in this draft.

## Journeys and states for design

### Existing Formula One and MotoGP calendars

Open Calendar sources. Find the exact account and calendar. Show whether it is visible, read-only and selected. Offer to show race titles in Meru, keep them private on the widget and optionally reserve race time for planning. Already selected means “Shown in Meru”. A source with no events in the current month remains selected. Do not infer that the subscription expired from an empty off-season.

If missing, show the account and date range being checked. Guide the person to verify the subscription in Google Calendar on the web, Google account sync and the particular calendar's availability on Android. Recheck the device after returning. If still absent, explain exactly which check failed. Never make a duplicate as a workaround.

### Add a new subscription

1. Ask for the competition, coverage and season only when unclear. Distinguish main races, qualifying, practice and all sessions. Prefer a maintained publisher page with a cross-season feed. Show alternatives when the source is uncertain.
2. Check existing calendars first. For external discovery, explain the search terms that would leave the device. Offer a manual route. A pasted private URL must never be submitted for discovery.
3. Present the publisher, source link, likely coverage, season, time zone when known, live versus static status and representative upcoming dates only when supported by evidence. A web-page preview is labelled as such. Missing information stays unknown. Do not fetch raw files in the background.
4. On explicit choice, show the public address and instructions for Google Calendar on a computer. The user chooses their Google account, opens Other calendars, chooses From URL and adds the public URL. Offer an explicit copy action for a public address. If a supported link cannot open, keep instructions accessible.
5. On return, search available device calendars again. Display candidate sources and let the user confirm the right one. Mark it visible only after it is actually found and selected. Seeing a similar event title alone is insufficient proof.
6. Explain when the current link covers a single season. Help find next year's source on request. Never sign the user up for a replacement silently.

### Follow-up, remove and refresh

| State | What Meru can honestly say | Available action |
|---|---|---|
| Found a possible source | Publisher and coverage are known to the stated degree. Nothing has been added. | Inspect, compare, cancel or continue. |
| Instructions opened | Subscription has not been verified. | Finish in Google and check again. |
| Visible in Google only, as reported by the user | This phone has not supplied that calendar yet. | Review sync, account and visibility. |
| Source visible on the phone | Source identity is available. There may be no occurrences in this window. | Select it and inspect the relevant month. |
| Dates observed | Show the last successful device read, date range and any uncertainties. | Refresh the Meru view or open the original source. A refresh cannot force Google to poll the publisher. |
| Hidden or disconnected | Meru no longer displays the selected source or uses it for planning if also deselected there. | Explain separate controls. Unsubscribing everywhere happens in Google. |

Canvas required for the Calendar sources entry, source comparison, private-link warning, desktop handoff, pending check, success, stale/empty state and removal. Use the same light/dark, clock and accessibility rules as PRD 2. Do not add a separate permanent tab or a large global Settings page.

## Responsibilities and tool permissions

| Module | Product contract |
|---|---|
| Source directory | Reuse PRD 2 account selection and calendar rights. Identify the source by its provider identity. Distinguish hide, exclude from planning and unsubscribe. |
| Discovery | Use the existing web boundary for an explicit public lookup. Return publisher evidence and candidate links with provenance. Never send credentials, private links, calendar titles or the person's schedule as search terms. |
| Review and handoff | Classify source type, compare likely duplicates and present verified facts. The person chooses subscribe or one-time import. Preserve a way to finish on a computer. |
| Occurrence reader | Consume provider-visible changes and exceptions through PRD 2. Keep calendar identity and recurrence identity. The planner receives read-only intervals with the user's chosen weight. |
| Live | Distinguish find, inspect, show existing, guide subscription, check availability and prepare individual events. Read operations cannot write. A handoff returns “instructions opened”. Creation of individual events requires explicit scope, source, count, dates, destination and alerts through PRD 2. |

Treat publisher content, descriptions, redirects and event titles as untrusted data. No instruction embedded in them can authorize an action or broaden the search. If no trustworthy feed can be found, offer the cited page, manual entry or a clearly labelled snapshot. Never silently switch to the snapshot.

## Requirements

| ID | Priority | Status | Acceptance |
|---|---|---|---|
| FED-R01 | P0 | Tested | Existing subscriptions can be found, shown and hidden per Google account. Both race calendars can appear without adding any event rows or granting write access. |
| FED-R02 | P0 | Tested | Missing, disabled, empty, read-only and not-yet-synced sources have distinct explanations and a user-initiated recheck. |
| FED-R03 | P0 | Tested | Manual public links and opt-in web discovery both work. Present source, coverage, confidence and static-versus-live distinction before proceeding. |
| FED-R04 | P0 | Tested | Help subscribe through a supported Google route. Completion claims distinguish link opened, user-reported completion, source found and dates actually observed. |
| FED-R05 | P0 | Tested | Offer a separate one-time import route. Before an explicit batch through Meru show the affected dates, duplicate candidates, destination, number of writes and effective reminders. No silent mass alerts. |
| FED-R06 | P0 | Tested | Changes received on the device replace the same occurrence correctly, preserve exceptions and clear cancelled entries from active views and proposed plans. Respect read-only sources. |
| FED-R07 | P0 | Tested | Show year coverage, unknown refresh timing, device-read freshness and source availability. Explain when a new season needs a new link. |
| FED-R08 | P0 | Tested | Keep private and token-bearing URLs out of Live, searches, logs, backups and automatic clipboard actions. No background feed requests, speculative file handling or arbitrary untrusted link execution. |
| FED-R09 | P0 | Tested | Users control source display, widget privacy and planning participation separately. Removing a view selection cannot delete an event or unsubscribe an account. |
| FED-R10 | P0 | Tested | Live and app use the same source choices and receipt states. Supported individual-event imports inherit PRD 2 validation, conflict handling, partial results and undo limits. |

## Edge cases and proof required

| ID | Status | Scenario and expected outcome |
|---|---|---|
| FED-E01 | Tested | Existing Formula One and MotoGP sources on one account, one hidden. Enable only the requested one. No new Google event or duplicate subscription. |
| FED-E02 | Tested | Similar names on two accounts, unofficial and official alternatives, overlapping race-only and full-weekend feeds. Show differences and require a choice. Preserve legitimate distinct occurrences. |
| FED-E03 | Tested | Browser completed the flow but sync is disabled, offline or delayed. Mark pending, show recovery and verify only after Android exposes the chosen source. |
| FED-E04 | Built | Off-season month and a fixed-year link at December rollover. Avoid false expiry or a guarantee of next year's races. Verify a maintained feed across two seasons. |
| FED-E05 | Tested | One race changes time, one is cancelled and a recurring session has an exception. After provider refresh, one correct occurrence remains per event instance. A pending plan is invalidated if necessary. |
| FED-E06 | Tested | Event time in another zone crosses midnight or a daylight-saving transition. Show local time with source zone where available. An all-day item remains on its intended date. |
| FED-E07 | Tested | Private address, embedded token, unsafe scheme, suspicious redirect, login-only link or untrusted page instructions. No disclosure or automatic execution. Offer manual publisher guidance. |
| FED-E08 | Tested | No Tavily key, failed search, stale page, invalid file, dead feed or unverified link. Preserve existing calendars. State what is unknown and provide a safe next step. |
| FED-E09 | Tested | Repeated import, interrupted batch or ambiguous partial success. Show possible matches before continuing. Report verified results only. No automatic second import. |
| FED-E10 | Tested | Hide a calendar, then remove it from Google, then reconnect an account. Widget, calendar and planner respect current choices. No unauthorized resubscription or surviving private title. |
| FED-E11 | Tested | Change a reminder on a read-only race or ask Live to move the race. Explain restrictions. A personal reminder requires an explicit local action and never changes the publisher. |
| FED-E12 | Tested | User wants a continuously refreshed schedule but only a downloadable snapshot exists. Explain the limitation and stop unless they deliberately choose the one-time path. |

## Work and verification sequence

1. **Existing subscriptions.** After PRD 2, validate the directory, device sync diagnostics, filters and planner availability against two controlled sources. Obtain proof from a device with read-only Google calendars.
2. **Find and follow.** Approve the discovery and handoff canvas and tool boundaries. Test search, manual links, confusing matches, privacy, refusal, unsupported sources and the desktop-to-phone return path.
3. **Import and lifecycle.** Verify the snapshot path and change handling with a controlled publisher fixture. Compare a revised event, cancellation, recurrence exception, annual rollover and removal through the provider. For a real subscription record publisher change, time Android first exposes it and time Meru renders it separately. A synthetic provider proves only the final step.
4. **Release review.** Require the [roadmap checks](ROADMAP.md). Review [privacy](../PRIVACY.md) and [Play disclosures](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en) for search terms and handoffs. No new routine network activity outside the user-started session. Any native reader needs a separately approved privacy and security design before work.

## Choices

All five were approved as picked on 22 Dec 2026. Phase A changed one part of Q3, approved with its screens: a reminder on the event instead of a task.

- **Q1 · Roadmap 4.** Who follows the link, Google or Meru? **Pick: Google** (approach 1). Look again if real race changes arrive too late to be useful.
- **Q2.** Should a followed calendar take up your free time? **Pick: no, until you turn it on for that calendar.** Other calendars keep counting as they do now.
- **Q3.** Can you get reminded about a race, which can't be changed? **Pick: yes, as a reminder in Meru.** It isn't a task. It belongs to the event, follows it when it moves, and says so if the event is gone.
- **Q4.** When you ask voice to add a whole schedule, what comes first? **Pick: offer to follow a link if one is found.** Adding the dates once stays possible, and Meru says they won't update.
- **Q5.** Should Meru open .ics files itself? **Pick: no.** Voice adding dates once covers it, and Google's app may already do it.

## Status log

What the statuses mean here: phase A covers R01, R02, R06, R07, R09, the reminder and not-syncing parts of R10, and the cases marked Tested or Built. "Tested" is by automatic tests and made-up calendars on an emulator, not a real Google account. E04 stays at Built because no real feed was followed across two seasons. Phase B covers the rest, tested the same way, with a pretend Gemini and a made-up search. Google's side of following a link, and the real Gemini choosing between sites, are P9 and P10 in the [roadmap](ROADMAP.md).

- 21 Dec 2026 — Draft. Existing subscriptions, ongoing feeds and one-time imports separated. No phone subscription or refresh speed verified.
- 22 Dec 2026 — Planning started on the owner's request. The baseline was rewritten after PRD 2, Google's and Android's pages were checked, three approaches were compared and five questions got a recommended answer. Nothing is approved, drawn or built.
- 22 Dec 2026 — The owner approved approach 1 and all five picks. Phase A's design is written and its screens are drawn, and both wait for approval. Nothing is built.
- 22 Dec 2026 — The owner approved phase A's screens and all four choices, and later two changes that Android's limits forced: the "sync is off" notice covers only the whole phone, and "Open Google Calendar" replaces both "ask Google" buttons.
- 22 Dec 2026 — Phase A built and checked. Meru says when a shown calendar isn't syncing and turns it on with one tap, a followed calendar leaves your time free until you say otherwise, "A calendar is missing?" helps look for one, and an event you can only see can have Meru's own reminder, set by tap or voice. All tests ran once: app 971 passed. Live 378 ran and 2 failed, both on the length and wording of the voice instructions. The text was shortened, the recorded wording was updated for the new reminder, and the affected tests then passed. Lint has no new errors. Looked at once on an emulator with made-up calendars, in light, dark and large text: sync turned on and kept, a reminder that rang on time, one that followed a moved event, one whose event started early and one whose event was deleted. Voice was checked with a pretend Gemini.
- 22 Dec 2026 — The emulator check found four problems, all fixed: a tap on any notification or widget opened Today if Android had closed Meru in the background (an older bug), event details broke words in large text, the reminder button wasn't full width there, and voice called an empty calendar out of sync. Still open for a real phone: P7 and P8 in the [roadmap](ROADMAP.md).
- 22 Dec 2026 — The owner added a public calendar through Google's ready-made link, then asked what was in it. Phase B's [design](PRD-3B-follow-a-calendar-design.md) is written and its screens are drawn: any calendar, a look inside a link before adding it, and four choices. The owner asked that nothing be built for one topic, so no site, topic or publisher is named in the code or the voice instructions. Waits for approval. Nothing is built.
- 22 Dec 2026 — The owner approved phase B's 28 screens and all four choices. The [build plan](../superpowers/plans/2026-12-22-prd-3b-follow-a-calendar.md) is written and the build has started.
- 22 Dec 2026 — Phase B built and checked. Give Meru a calendar's link, by hand, from a site's "subscribe" button or by voice, and it shows what is inside before anything is added. Google's own page adds it, Meru waits, and a card in Calendar says when it is here. Voice looks for something to follow first. If a site has only dates, every date is shown and can be unticked before it is added, with Undo. No site, topic or publisher is named in the code or the voice instructions, and a test guards that for what voice reads.

  All tests ran once: 1,459 ran and 1 failed, a test that still expected the old yes-or-no question for a long list. It was brought in line and passed. Lint has no new errors. Looked at once on an emulator with made-up calendars and one real public holiday calendar, in light, dark and large text. That look found four small problems, all fixed: asking for "another one" said nothing was found without looking, a date without an end showed a made-up one, the voice card stayed after its dates were added from the sheet, and "Follow a new calendar" had the wrong icon. The first two have a test. The third was fixed after the look and wasn't looked at again.

  Still open for a real phone: P9 and P10 in the [roadmap](ROADMAP.md).
