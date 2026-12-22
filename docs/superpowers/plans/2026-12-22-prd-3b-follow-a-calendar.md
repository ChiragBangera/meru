# PRD 3 phase B: follow a new calendar · build plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give Meru a calendar link, see what's in it, let Google follow it, and Meru shows the calendar when it reaches the phone. Voice helps find one, and adds plain dates once only after you see them all.

**Architecture:** The link rules are one plain class in `:live`, so voice and the app use the same ones. Reading a calendar file is plain Kotlin; one class opens the address. The steps from link to calendar are one state holder at the top of the app, so the chooser, a tapped link and a voice card all open the same sheets. Voice's new tool answers with cards that Meru writes.

**Tech Stack:** Kotlin, Compose, CalendarContract, OkHttp (already in the app through `:live`), Robolectric, MockWebServer.

**Spec:** [PRD-3B-follow-a-calendar-design.md](../../prd/PRD-3B-follow-a-calendar-design.md) and its canvas (28 boards, light and dark). Requirements: FED-R03, R04, R05, R08, R10, FED-E02, E07, E08, E09, E12.

## Global Constraints

- Android 12 and later. No database change, no new permission.
- No topic, site or publisher is built in. A test fails if a site's name appears in what voice is told.
- A link is never in a file, log, saved screen, backup, voice session or search. After it was opened, only its site is shown.
- At most 5 redirects, 15 seconds, 5 MB. No address inside the phone's own network, also after a redirect or a name lookup. No user name or password in a link.
- Plain `http` only if the link says so, `https` failed, and the link doesn't look private.
- Meru never says "followed", "live" or "official".
- Voice's instructions and tools stay under 15,000 characters.
- Words and sizes come from the drawings. Test calendars are made up.
- While building, run only the tests of the code being changed.

## Review Focus

1. A name that looks public but points into the home network: refused before anything is sent. (Task 3)
2. A calendar file with one broken event, or a repeat rule Meru doesn't know: the rest is still read, and nothing is called over. (Task 2)
3. Android closes Meru while the browser is open: the link is gone, the waiting isn't, and the card in Calendar still comes. (Task 4)
4. A site's text tells the assistant to follow another address: only addresses its own search returned get a card. (Task 8)
5. "Yes, add them" after the ticks were changed: exactly what is ticked goes in, once. (Task 9)

---

### Task 1: What a link is

**Files:** new `live/…/FeedLink.kt`; test `FeedLinkTest`.

**Produces:** `class FeedLink { val site: String; val private: Boolean; val shown: String; val feed: Boolean; fun tries(): List<String>; fun google(): String }`, `FeedLink.of(text): FeedLink?`, `FeedLink.inText(text): FeedLink?`, `FeedLink.safeName(name): String`, `FeedLink.local(address: InetAddress): Boolean`. `toString()` gives only the site.

- [ ] Tests: the four schemes, a link without one, spaces and brackets around it; refused: other schemes, a user name in it, an address in the own network in any spelling, a name without a dot; private: a long random part, the words for secret addresses, a token in the query; not private: a plain file name, a long readable one; `shown` hides everything after the site; Google's link; a name that is a link becomes its site.
- [ ] See them fail, build, see them pass, commit.

### Task 2: What's in a calendar file

**Files:** new `app/…/calendar/FeedText.kt`, `FeedRepeats.kt`; test `FeedTextTest`.

**Produces:** `FeedText.read(text, now, zone): Feed?` (null: not a calendar); `Feed(name, coming, first, last, next: List<FeedEvent>, endless, past)`; `FeedEvent(title, begin, end, allDay, timeKnown)`.

- [ ] Tests: folded lines, escapes, several time zones, all-day, a length instead of an end, cancelled, left out and moved days, repeats with a count, an end date and none, by weekday and by day of the month; an unknown time zone gives a date without a time; one broken event doesn't lose the others; an unknown repeat isn't "over"; another language; no name; an empty calendar; a web page; control characters and length cut.
- [ ] See them fail, build, see them pass, commit.

### Task 3: Opening it, once

**Files:** new `app/…/calendar/FeedLook.kt`, `res/xml/network.xml`; manifest, `app/build.gradle.kts`; test `FeedLookTest`.

**Produces:** `suspend fun FeedLook.open(link: FeedLink): Looked`; `Looked.Inside(feed, site)`, `WebPage`, `TooBig`, `Failed`.

- [ ] Tests with a small server: a calendar; a page; too big; an error; a redirect to another site names that site; five redirects pass and six don't; a redirect to the own network, and a name that resolves there, send nothing; no cookie and no language or model name sent; `http` only after `https` failed, and never for a private link; nothing in the log.
- [ ] See them fail, build, see them pass, commit.

### Task 4: Waiting for it

**Files:** `CalendarChoices.kt`, `GoogleCalendar.kt`, `GoogleEventBook.kt`; tests `CalendarChoicesTest`, `GoogleCalendarTest`.

**Produces:** `Expected(since, name, before: Set<String>)` in `Chosen.expected`; `CalendarChoices.expect(name, before, now)`, `stopExpecting()`; `GoogleCalendar.news(now): List<CalendarSource>`; `GoogleCalendar.has(next: List<FeedEvent>): CalendarSource?`; `CalendarSource.name` never a link.

- [ ] Tests: only calendars that weren't there count; 7 days; survives a restart and an old file reads; saving choices doesn't end it; no link in the file; the next three events in one calendar match, two of three don't, in two different calendars don't; a link as a name shows its site, also one saved earlier.
- [ ] See them fail, build, see them pass, commit.

### Task 5: The steps

**Files:** new `app/…/ui/calendar/Follow.kt` (state and words); `MeruApp.kt`; test `FollowTest`.

**Produces:** `class Follow(google, look, …)` with `step: StateFlow<FollowStep?>`; `FollowStep` = `Link(text, tapped, trouble)`, `Inside`, `Have`, `Waiting`, `Here(source, sleeping)`, `Which(sources)`, `Computer`; `open()`, `tapped(uri)`, `look()`, `handedOver()`, `returned()`, `again()`, `show(source, busyOnly, takesTime)`, `close()`; `insideRows(feed, is24, locale): List<FollowRow>`.

- [ ] Tests: every row of the design's tables, with the drawn words; a tapped link opens nothing by itself; closing while it opens forgets it; coming back without having opened Google changes nothing; the new calendar starts with "Takes up your time" off when it follows a link.
- [ ] See them fail, build, see them pass, commit.

### Task 6: The sheets

**Files:** new `app/…/ui/calendar/FollowSheets.kt`; `CalendarSourcesSheet.kt`, `App.kt`; test `CalendarSheetWordsTest`.

**Produces:** `@Composable FollowHost(follow, …)`; `Context.openInBrowser(url): Boolean`; chooser rows "Follow a new calendar" and "Stop following"; `StopFollowingSheet`.

- [ ] Test the words that change with state. Build the sheets as drawn, light, dark and large text, commit.

### Task 7: The card in Calendar, and tapped links

**Files:** `CalendarNotices.kt`, `CalendarScreen.kt`, manifest, `MainActivity.kt`, `App.kt`; tests `CalendarNoticeTest`, new `FeedDoorTest`.

**Produces:** `NoticeAct.SHOW_NEW`, `CLOSE_NEW`; `feedLinkOf(intent): String?`.

- [ ] Tests: the card's place in the order; closing it ends the waiting; one or several; the link is read once, not from recents and not after a rebuild, and is taken out of the intent; both schemes reach Meru.
- [ ] See them fail, build, see them pass, commit.

### Task 8: Voice finds one

**Files:** new `live/…/VoiceFollow.kt`, `FollowActions.kt`; `EventCard.kt`, `EventCardView.kt`, `WebActions.kt`, `ActionCatalogue.kt`, `VoiceInstructions.kt`, `Tools.kt`, `LiveSession.kt`, `LiveCall.kt`, `FakeMeru.kt`, `VoiceScreen.kt`; app `VoiceActions.kt`, `VoiceContract.kt`, `GoogleEventBook.kt`, `VoiceCard.kt`, `App.kt`; tests new `VoiceFollowTest`, `BrainTest`, `InjectionTest`, `VoiceBaselineTest`, `EventCardTest`, `VoiceCalendarTest`.

**Produces:** tool and action `follow_calendar {want, links, from_list}`; `VoiceFollow.follow(want, offers, dates): Outcome`; acts `OPEN_SITE`, `LOOK_INSIDE`, `PASTE_LINK`, `ADD_KEY`, `SHOW_CALENDAR`, `SEE_DATES`; `Voice.keepsBack(text): Boolean`.

- [ ] Tests: each card; a match that isn't shown is named on the card and not to the model; no match is mentioned with calendar access off; an address the search didn't return is refused; "shown to them, nothing added"; no address in the answer; a typed link stays on the phone and out of the log; the tool isn't offered by an older Meru; no site's name in the instructions; under 15,000.
- [ ] See them fail, build, see them pass, commit.

### Task 9: Dates, once

**Files:** `VoiceEvents.kt`, `EventActions.kt`, `EventPreparation.kt`, `FoundLists.kt`; new `app/…/ui/calendar/DatesSheet.kt`; `App.kt`, `VoiceCard.kt`; tests new `VoiceDatesTest`, `EventRoutingTest`, `VoiceEventsAddTest`.

**Produces:** `VoiceEvents.dates: StateFlow<Dates?>`; `Dates(site, place, lead, rows)`, `DateRow(title, line, ticked)`; `tick(i)`, `aim(place)`, `lead(minutes)`, `addDates()`, `putAway()`.

- [ ] Tests: 6 dates or more, or any list after `follow_calendar`, are shown first and nothing is saved; ones already there start unticked; a date without a time is all day; the reminder only for ones with a time; "yes, add them" and the button do the same; the receipt; some refused: only those are tried again, after a look; Undo takes back all.
- [ ] See them fail, build, see them pass, commit.

### Task 10: Finish

- [ ] Privacy page, the manifest's comment, PRD 3, ROADMAP, TRACE and P9.
- [ ] All unit tests and lint once. One look at the changed screens on a throwaway emulator, light, dark and large text; the browser hand-over with a pretend page.
- [ ] Self-review of the whole change against Review Focus. Pull request, merge to `main`. Not to Play.
