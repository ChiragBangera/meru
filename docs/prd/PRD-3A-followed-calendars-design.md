# PRD 3 · Phase A design: calendars you already follow

**Approved by the owner on 22 Dec 2026, with the screens and all four choices. One part changed before building, also approved that day: see “What Android won't tell Meru”.**

[PRD 3](PRD-3-calendar-feeds.md) holds the requirements and the owner's choices Q1 to Q5. This page says how phase A meets them. Following a new calendar is phase B.

## In short

- **Meru stops guessing.** A calendar that isn't syncing no longer counts as read. If it takes up your time, free time is hidden until it's back.
- **Turning sync on takes one tap in Meru.** Only that phone setting changes.
- **A race doesn't take up your time** unless you say so. It still shows.
- **A race can ring.** Meru keeps a small reminder that follows the race when its time changes.
- **No copy.** Meru still stores no titles or places. A reminder keeps only which event it is for and when.

## What Android won't tell Meru

Read in Android's own source on 22 Dec 2026 ([ContentService](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/content/ContentService.java), AccountManagerService). Not tried on a device.

Calendar permission does not give an app access to the Google *account*. Without that access:

| The design says | What Android does |
|---|---|
| Read the account's own sync switch | Always answers "off", with no error. Trusting it would show "Calendar sync is off" to everyone |
| "Ask again" and "Ask Google again" | Silently ignored |
| Read the whole phone's sync switch | Works, with `READ_SYNC_SETTINGS` |
| Turn one calendar on | Not affected by this check. Still to be tried on a device |

**So this replaces what the tables below and the drawings say (approved 22 Dec 2026):**

- The "account off" notice appears only when sync is off for the whole phone: "Sync is off on this phone".
- "Ask again" and "Ask Google again" become "Open Google Calendar".
- Meru can't see that a single account's sync is off, and the "A calendar is missing?" sheet says where to look instead.

## What today's code does

Read on 22 Dec 2026, at `51bab4e`.

| Today | Problem |
|---|---|
| `GoogleCalendar.read` treats a shown calendar with sync off as fully read | Meru can call a time free when it doesn't know |
| The chooser says "Sync is off on this phone" and stops there | No way forward |
| Every shown event counts as busy unless its publisher marked it "Free" | An evening race hides a free evening |
| An all-day event hides the whole day's free time | So does a "race weekend" entry |
| A calendar you can only see offers no reminder | A race can't ring |
| Nothing says a calendar follows a link | You can't tell why a change is late |

## Which calendars follow a link

Android gives each calendar an owner address. For a calendar Google follows from a link, it should end in `@import.calendar.google.com`. **This comes from experience, not from Google's documentation, and is check P7 on the [phone list](ROADMAP.md#waiting-for-the-phone).**

`CalendarSource.followed` is true only for that ending. If Google uses another one, nothing breaks: the calendar is treated as any other you can only see, and one switch gives the same result.

A public *Google* calendar, or one shared by a friend, looks the same as a family calendar shared with you. Those keep counting as busy, because calling a time free by mistake is worse than the opposite.

## Does it take up your time

One rule, decided in one place.

- `Choice` gets `takesTime: Boolean?`. Null means "never set": no for a followed calendar, yes for all others. Old files have no such field, so they read as null.
- `GoogleCalendar.events` marks an event as free if its publisher did, **or** its calendar doesn't take up time. Everything else already asks `CalEvent.free`: the Day's free time, all-day events, Plan tomorrow, and voice's overlap check. They need no change, and PRD 4 gets the same answer.
- Details list everything that is on at the same time. The warning before saving names only what takes up time. Voice already works this way.
- In Day, the "Free 5–10" label moves to the longest part of the gap that no block covers, so a race never hides it. Tapping it adds where the gap starts, as now.

## Is it syncing

`CalendarRead` gets `asleep`: the shown calendars that aren't syncing, each with a reason.

| State | How Meru knows | What it says | What you can do |
|---|---|---|---|
| **This calendar is off** | Its `SYNC_EVENTS` is 0 | "Family isn't syncing" | Turn on sync, Stop showing |
| **The phone's sync is off** | Android's sync switch for the whole phone | "Sync is off on this phone" | Open Android settings |
| **Just turned on** | Meru turned it on and no event of that calendar has arrived | "Getting Family from Google" | Wait |
| **Still nothing** | The same, two minutes later | "Nothing from Family yet" | Open Google Calendar, or close |
| **Working** | None of the above | Nothing | |
| **Gone from the phone** | Not in the list any more | As today: "couldn't be read" | Choose again |

- **Free time is hidden** when a calendar in the first four states, or an unread one, takes up your time. If it doesn't, free time stays and the notice only says that changes won't arrive.
- An empty calendar is not a problem. The "nothing yet" state exists only after Meru turned sync on. Closing it, or the first event, ends it.
- One notice at a time. The order is: access off, unread, phone's sync off, calendar off, waiting. Several of one kind share a notice: "2 calendars aren't syncing".

**Turning it on.** `CalendarEditor.startSync(source)` writes `SYNC_EVENTS = 1` for that one calendar, and reads it back. Android lists the setting among [those an app may change](https://developer.android.com/reference/android/provider/CalendarContract.Calendars), and [its calendar storage](https://android.googlesource.com/platform/packages/providers/CalendarProvider/+/refs/heads/main/src/com/android/providers/calendar/CalendarProvider2.java) schedules a sync by itself when it changes. If the read-back disagrees, Meru says so and offers Google Calendar.

- It needs the calendar permission's writing half. After you allowed Meru to see calendars, Android normally grants that without another question.
- Reading the phone's switch needs one new permission, `READ_SYNC_SETTINGS`. Android gives it at install and it shows no question. Meru never changes account or phone switches.
- Meru can't make Google ask the publisher, and says that where you see the link.

## The chooser

- Tapping a shown calendar opens it: titles or "Busy", **Takes up your time**, and for a followed one, what it covers.
- Coverage is the last event on this phone within a year: "Events here run until 24 May." With none coming up: "Nothing coming up. That's normal between seasons, but a new season may use a new link." It never says the link expired.
- Sync is turned on right there. That happens at once, since it is the phone's setting. The rest still waits for the button at the bottom.
- "A calendar is missing?" lists the accounts looked at, says where to look, and opens Google Calendar.

## A reminder for an event you can't change

**This differs from Q3 as approved, so it is choice 1 on the canvas.** Q3 said a Meru *task* with the race's time. Drawing it showed three faults: the race appears twice in Day, the task takes up the time the race was meant to leave free, and it turns overdue in red once the race starts. So it is a reminder and nothing to tick.

| | Task (Q3) | Reminder (this design) |
|---|---|---|
| In Day | The race twice | The race once |
| Free time | Used up | Left alone |
| After the start | Overdue, in red | Gone |
| Race moves | Stays at the old time | Moves with it |
| Kept by Meru | The race's name, also in backups | Which event and when, not its name |

**Where.** In the details of an event with a time, if its calendar can only be seen, titles are shown and Google has no reminder on it. If Google already rings, the row says so and Meru offers none, so nothing rings twice. Not for all-day events. The row is the same "Remind me" as everywhere. The first tap sets your usual time, or 10 minutes.

**What is kept.** `EventReminders`, one small file left out of both backups like the calendar choices: the calendar's key, the event's number, the start it was set for, the start last seen, and the minutes before. The name is read from the phone when it rings.

**How it follows.** Meru looks at the event again when the phone's calendar changes, when Meru opens, after a restart, at midnight, and right before ringing.

| What it finds | What happens |
|---|---|
| Same time | It rings |
| Another time | The alarm moves. The notification says what time it was before |
| Moved closer than the reminder | It rings at once |
| Already started | It says when it started, once |
| Gone, but the same calendar has exactly one event at that start | Google renumbered it. The reminder takes the new number |
| Gone | At the time it would have rung: "The event you set this for is gone" |
| Gone while its calendar isn't syncing | Not called gone, because Android drops those events until sync is back. It rings without a name |
| Can't be read | It still rings: "An event starts at 8 pm", without a name |
| Calendar set to "Busy" | The same, without a name |

- One reminder for one event. No "all races" switch: no batch of alarms nobody asked for. Google Calendar can already do that for a whole calendar.
- Hiding a calendar ends its reminders, and the chooser says so before you save.
- It uses the exact alarms Meru already has, with its own range of numbers, and the "Task deadlines" switch, whose name becomes "Tasks and events".
- If Meru's notifications are off, the row says that instead of promising to ring.

## Voice

- "Remind me 10 minutes before the City game" finds the event as today, sees that it can only be seen, and sets Meru's reminder. The receipt says who rings. Undo removes it. It goes through a new `EventBook.remind`, so the app and voice share one path.
- Moving a race is refused as today, with "Its times come from the link it follows."
- A calendar that isn't syncing joins the ones voice reports as unread. It names the calendar and never calls the time free if that calendar takes it up.
- `find_events` says when an event doesn't take up time. Nothing else new is sent to Gemini.
- Whole schedules by voice (Q4) belong to phase B.

## Where the code goes

| Part | Change |
|---|---|
| `CalendarSource`, `Choice` | `followed`, `takesTime` |
| `GoogleCalendar` | The free rule, `asleep`, the phone's switch, coverage. Still only reads |
| `CalendarChoices` | Also keeps since when Meru waits for a calendar it turned on |
| `CalendarEditor` | `startSync`. Still the only place that writes |
| `EventReminders` (new) | The file and the rules in the table above, as plain Kotlin |
| `NotificationScheduler`, `HabitNotifier` | Arm and show them |
| `CalendarWidget.watch` | Moves to its own class, since reminders need the same wake-up without a widget |
| Chooser, notices, details, Day's label | As drawn |
| `EventBook`, `GoogleEventBook`, `PretendEventBook`, `VoiceEvents` | `remind`, not-syncing, doesn't take up time |
| Privacy page | Sync can be turned on by you. Reminders keep which event and when |

No database change and no new network use.

## Hard cases

| Case | Outcome |
|---|---|
| The same race in two followed calendars | Both show. Meru doesn't guess that they are one |
| Sync turned off in Google Calendar while Meru is open | The notice appears by itself |
| Turn on sync while offline | The switch is on, "Getting…" then "Nothing yet". Free time stays hidden |
| Sync off removes and later returns the events with new numbers | The reminder finds its event again by its start |
| One of a repeating session moves | The reminder follows Android's link from the changed one to the original |
| Race crosses midnight, or the clocks change | The start is a moment, not a clock time, so the reminder is right |
| A calendar goes from "can only be seen" to "can be changed" | Meru's reminder stays, and the details show it so it can be removed |
| Work profile or a second phone | Only calendars and reminders on this phone |
| Large text, 24-hour clock, dark, TalkBack | As in PRD 2. Drawn in large text |

## What it proves

| ID | In phase A |
|---|---|
| FED-R01, R02, R09 | All, except finding new calendars |
| FED-R06, R07 | What reaches the phone. How fast Google fetches can only be observed |
| FED-R08 | No link is read, sent or stored |
| FED-R10 | Same choices for the app and voice |
| FED-E01, E03, E04, E05, E06, E10, E11 | Tests with made-up calendars. E03 to E05 also need one look with a real followed calendar |
| FED-E02 | Two accounts and doubles. Comparing sources is phase B |
| FED-R03, R04, R05, E07, E08, E09, E12 | Phase B |

## Risks

1. **The owner address (P7).** The fallback is safe, but then the free-time default isn't automatic.
2. **Google's sync may take long after turning it on.** Meru waits and never claims it's done until events are there.
3. **A race moved shortly before it starts.** If Google hasn't fetched the change, Meru rings for the old time. Nothing on the phone can know better.
