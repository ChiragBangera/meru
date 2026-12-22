# PRD 3 · Phase B design: follow a new calendar

**Approved by the owner on 22 Dec 2026: the 28 screens and all four choices below. [Build plan](../superpowers/plans/2026-12-22-prd-3b-follow-a-calendar.md).**

[PRD 3](PRD-3-calendar-feeds.md) holds the requirements and choices Q1 to Q5. [Phase A](PRD-3A-followed-calendars-design.md) covers calendars you already follow.

## In short

- **Any calendar, any source.** School dates, bin days, a theatre season, a team. No topic, site or publisher is built in.
- **You see what's in a link before you add it.**
- **Google follows it, Meru helps.** Meru opens Google's own question, waits, and shows the calendar when you say so.
- **Voice looks for something to follow first.** Adding dates once comes second, and you see every date before it is saved.
- **Meru never says "followed".** It says what it knows: Google opened, nothing here yet, it is here.

## What was found out

Checked on 22 Dec 2026.

| Question | Answer |
|---|---|
| Does Google's ready-made link work? | The owner opened one and added a public calendar with it. Whether that was in the phone's browser or the Google Calendar app isn't known |
| Can Google Calendar's app take the link away from the browser? | It might. The app is registered for both addresses the link uses. So Meru opens the link in a browser on purpose. To be tried while building |
| Does the owner need to know what's in it first? | Yes. They added the test calendar and then asked what was in it |
| Is a pasted link the usual way? | Often not. [One large publisher](https://www.motogp.com/en/blog-articles/motogp-2027-schedule-race-dates-circuits-how-to-sync-calendar/1184232) has its own “Sync Calendar” button, where you pick Google Calendar and may have to sign in. No link is shown |
| What if a calendar has no name? | [Google shows its link as the name](https://meta.discourse.org/t/the-webcal-url-is-incorrectly-passed-to-the-calendar-name-field-in-google-calendar/400167). That can be long, and private |

## Works for anything

- No list of known sites, topics or publishers in the code, in the voice instructions or in the tool descriptions.
- Names on the drawings are made up, on `.example` addresses.
- Tests use several unlike calendars: one with a season, one that repeats all year, all-day dates only, one in another language, one without a name. A test also fails if a site's name appears in the voice instructions.

## Two ways in, one way out

| Way in | What happens |
|---|---|
| Paste a link | “Follow a new calendar” in the chooser |
| Tap a “subscribe” link on a site | Meru opens with the link filled in, and opens nothing by itself (choice 2) |
| The site's own button | You pick Google Calendar there. If voice sent you, Meru waits for it |
| Voice | It finds one of the above |

All of them end the same way: a new calendar reaches the phone and Meru asks whether to show it.

## Looking inside a link

**Choice 1.** Until now only voice went online. `FeedLook` opens one address, once, and only when you tap “See what's in it”.

- It accepts `https`, `http`, `webcal` and `webcals`. It tries `https` first, and uses plain `http` only if that is what the link says, `https` fails and the link doesn't look private.
- It refuses addresses inside your own network, including after a redirect, and links with a user name or password in them.
- At most 5 redirects, 15 seconds and 5 MB. No cookies, and nothing that identifies you or the phone.
- Read in memory and forgotten. Not in a file, log, saved screen or backup.
- Text from the file is shown as plain words, cut to a sensible length. Nothing in it is followed.
- It isn't repeated in the background. After this, only Google reads the link.

What it says:

| Found | Shown |
|---|---|
| Events to come | How many, from when to when, the next one in your time zone, and that nothing comes after the last date yet |
| Events that repeat without an end | “Goes on without an end” in place of the last date, and no line about a new season |
| Only past events | “Everything in it is over” |
| No events | “Nothing in it yet”, and it can still be added |
| A web page | “That's a web page, not a calendar”, and a button to open it |
| No answer, or it wants a sign-in | “Meru couldn't open this link” |
| A time zone it doesn't know | The date without a time |
| The next 3 events, or all if fewer, are already in one calendar on this phone | “You may already have this”, and a button to show that one |

It never says a link is live or official. Whether the publisher keeps it up to date can't be seen from the link.

**Private links.** A link counts as private if it holds a long random part or one of the words Google and others use for secret addresses. It is a guess, so every link is treated as carefully: only its site is shown afterwards, and it never reaches voice, a search or a log. The field is not kept when Android closes Meru, and tells the keyboard not to learn from it. Meru reads the clipboard only when you tap Paste.

## Handing over to Google

- “Add it in Google” opens the ready-made link in your browser. Google asks, and you answer there. Meru never signs in or presses anything.
- Before that, `CalendarChoices` notes that it is waiting: since when, the calendar's name, and the keys of the calendars already here. Never the link.
- When you come back, and when the phone's calendars change, Meru compares. Only calendars that weren't there before count.
- Waiting ends when you answer, when you close the card in Calendar, or after 7 days.

| State | What Meru says |
|---|---|
| Nothing new | “Not on this phone yet”, with the accounts it looked in |
| One new | “… is here”, with titles or “Busy” and “Takes up your time” |
| One new, sync off | The same, and one button for showing it and turning on sync |
| Several new | “Which one did you add?” |
| It arrives later | One card in Calendar (choice 3) |

- “Finish on a computer” gives three steps and sends or copies the link. It is there from the start, because the ready-made link isn't documented by Google and may stop working.
- A new calendar is never shown by itself. If it follows a link, it starts by leaving your time free, as in phase A.

## Afterwards

- A calendar whose name is a link shows only its site. This holds everywhere: the chooser, event details, widgets and voice.
- “Stop following” hides it in Meru, and says how to unsubscribe in Google. Meru can't unsubscribe for you.

## Voice

One new tool, `follow_calendar`. It takes what the person wants and, after a search, up to 3 addresses.

1. It compares the words with the names of calendars on this phone. That happens in Meru, and only the ones shown in Meru are named to the model. For another match the card tells the person, and the model hears only “they may already have it”.
2. If there is none, the model searches as it does today and passes on what it found. Meru accepts only addresses its own search returned, or ones on the same site.
3. The answer is a card. Nothing is opened until you tap.
4. The model hears “shown to them, nothing added”, so it can't say more than that.

| Case | Card |
|---|---|
| The site has its own page for it | “Not added yet”, Open the site |
| A direct link | “Not added yet”, See what's in it |
| Several | “Which calendar?”, and which one is the publisher's own, when that is clear |
| Only dates | See the dates |
| No search key | Paste a link, or Add a key |
| You type or paste a calendar link | It isn't sent. Meru offers to open it |

- The spoken answer never reads out an address.
- The instructions have to stay under 15,000 characters, so this text replaces some of the wording on lists.

## Adding dates once

**Choice 4.** This is the path for a page of dates with no calendar behind it, or when you ask for it.

- Today the model asks “add all 9?” and saves them. From 6 dates on, and for any list found while looking for a calendar, you see the list first.
- The list shows every date, the calendar they go to and the reminder. Dates you already have start unticked. A date without a time becomes an all-day event and says so.
- Your usual reminder applies to dates with a time. All-day ones get none.
- “Yes, add them” by voice does the same as the button. It adds what is ticked.
- Saving goes through PRD 2's path: checked after writing, no second copy, one Undo for all.
- If some don't go in, “Add the other 3” tries only those. Before each one it looks for a copy.
- The receipt says that they won't change by themselves.

## Where the code goes

| Part | Change |
|---|---|
| `FeedLink` (new) | Reads an address: allowed or not, private or not, its site, Google's ready-made link. Plain Kotlin |
| `FeedText` (new) | Reads the calendar file: name, events, repeats, time zones. Plain Kotlin |
| `FeedLook` (new) | The one place in Meru, outside voice, that goes online |
| `CalendarChoices` | Also keeps what it is waiting for |
| `CalendarSource` | A shown name that is never a link |
| Chooser and new sheets | As drawn |
| `EventCard`, `VoiceEvents`, `WebActions` | The cards, `follow_calendar`, the review list |
| Manifest | Opens `webcal` and `webcals` links. No new permission: voice already brought internet access |
| Privacy page | Meru opens a link you give it, when you tap. The clipboard. The review list |

No database change.

## Hard cases

| Case | Outcome |
|---|---|
| The link redirects to another site | The sheet names the site that answered. A redirect into your own network is refused |
| A very large file | Reading stops at 5 MB: “Too big for Meru to look inside”. It can still be added |
| A page tells the assistant to do something | It is data. Only addresses from the search are accepted, and nothing opens without a tap |
| Google's page fails or shows a sign-in | You sign in there, or finish on a computer. Meru keeps waiting and claims nothing |
| The browser uses another Google account than the phone | The calendar never arrives. The waiting sheet names the accounts it looked in |
| A calendar arrives that has nothing to do with this | Meru says which one is new and asks. It isn't shown by itself |
| The same calendar is added twice in Google | The second counts as new. “You may already have this” warns before |
| No browser on the phone | “Finish on a computer” |
| Voice, with calendar access for voice turned off | It can look for a public calendar. It doesn't look at yours and doesn't say whether you have one |
| The separate Meru Live app | It shows the card and opens Meru for the sheets |
| Large text, 24-hour clock, dark, TalkBack | As in PRD 2. Drawn in large text |

## What it proves

| ID | How |
|---|---|
| FED-R03, E08 | Links and voice search, with what is known and unknown |
| FED-R04 | The states under “Handing over to Google” |
| FED-R05, E09 | “Adding dates once” |
| FED-R08, E07 | “Looking inside a link” and private links |
| FED-R10 | The rest: voice follows through the same waiting state as the app |
| FED-E02 | “Which calendar?”, two accounts, and calendars that overlap |
| FED-E12 | Only dates exist: the card says they won't change, and stops there unless you go on |

## Choices (all approved)

1. **Meru opens the link once, when you tap.** Pick: yes. Without it you would add a calendar without knowing what's in it.
2. **“Subscribe” links on sites can open Meru.** Pick: yes. Android does nothing with them otherwise.
3. **A card in Calendar when it arrives, not a notification.** Pick: yes.
4. **Voice offers something to follow first, and shows every date before adding them once.** Pick: yes.

## Risks

1. **The ready-made link isn't documented.** Google can change it. The computer steps stay.
2. **Google Calendar's app may catch the link.** Then nothing may happen. Opening the browser on purpose should prevent it. It needs one look on a real phone.
3. **How fast Google sends a new calendar to the phone isn't known.** So Meru waits and doesn't promise a time.
4. **Reading calendar files is fiddly.** Only the preview depends on it. The events you see later come from Google.
