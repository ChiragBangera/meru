# Privacy policy: Meru and Meru Live

Effective 20 December 2026. The parts on Google Calendar in Meru and on planning were added on 22 and
23 December 2026 and apply from the first release after 0.9.0. Meru and Meru Live are open source; the code
that does everything described here is in this repository.

## Meru

Your habits, tasks, notes and settings stay on your phone. There are no accounts, no
analytics, no ads and no servers of ours. Meru goes online in two cases only: voice (below, called
Meru Live in its separate app), during a session you start, and a calendar link you ask it to
look inside (see "Following a calendar"). Backups go to
a file or folder you choose. Android's own device backup may copy app data to your Google
account if you have that turned on in Android settings.

**Google Calendar in Meru:** off until you allow Android's calendar permission and choose which
calendars to show. Meru then reads the events for the days on screen from your phone's own
calendar and shows them beside your habits and tasks. It keeps no copy: events are never saved,
backed up, logged or sent anywhere. Meru remembers, on this phone
only, which calendars you chose (their names and accounts) and how each counts toward your time.
If you ask Meru to remind you of an event you can see but not change, it also remembers which
event, when it is and how long before, but not its name. None of this is in a backup. The Calendar widget shows events on your home screen, if you add it.
Meru writes to your calendar only when you add, change, move or undo an event yourself, and
Google then syncs it as usual. It turns on a calendar's sync on this phone only when you tap
Turn on sync. None of this lets voice see your events; that is a separate
switch.
Stop at any time in Settings → Google Calendar.

**Following a calendar:** when you give Meru a calendar's link and tap See what's in it, Meru opens
that link once, straight from your phone. The site sees your phone's internet address, as with any
page you open, and that Meru is asking. It gets nothing else: no cookies, no name and no key. Meru tries a secure
connection first. It uses a plain one only when the link itself allows that and doesn't look private.
What it reads stays in memory and is forgotten when you close it. The link is never saved, logged,
backed up or given to voice, and Meru reads your clipboard only when you tap Paste. A site's
"subscribe" button can open Meru with its link filled in; nothing is opened until you tap.
Add it in Google opens Google's own page in your browser with the link, and Google follows it from
there. To tell you when the new calendar arrives, Meru remembers on this phone which calendars were here
before and the name or site of the one you're adding. It looks for it for a week. That is not in a backup.
To say whether you already have a calendar, it also looks at the ones on your phone you don't show
in Meru. That check stays on your phone.

Meru Live, built in or as the separate app, reads your day and makes the changes you ask
for. The separate app gets in only because Android checks its signing certificate; no
other app can.

## Meru Live

Meru Live is the optional voice companion you talk or type to: built into Meru (off until
you set it up with your key), or as a separate app. It goes online, but only
to the services below, and only during a session you start. We (the developers) receive
nothing: there are no accounts, no analytics, no ads and no servers of ours.

**Sent to Google (Gemini API), with your own API key, during a session:**
- your voice (streamed while the microphone is on) or the text you type;
- a short summary of your day in Meru (habits, tasks and their progress);
- when Meru looks up a task for you, that task's details, including the note you wrote on it;
- when you ask about, add or change an event, and only if you allowed it: the names, times,
  places and calendar names of the events Meru finds for that request. Nothing from your
  calendar is sent before you ask;
- when you ask it to plan, or when you're free: the hours you work and when your day ends, the names,
  lengths and times of the habits and tasks on those days, and the times that are free or busy. Events
  count only if you allowed voice to use your calendar, and go as "busy" with their times, never their
  names. If you didn't, your calendar isn't read for planning and Meru says it isn't counted;
- the results of what Meru Live does for you (for example "2 glasses of water logged");
- when you ask it to look something up, short excerpts of the pages it reads. When you ask for a
  calendar to follow, that includes public calendar links on those pages, never ones that look private.
  A calendar link you type or paste to voice yourself stays on your phone.

Google handles this data under its own terms for the Gemini API, which you accept when
you create your key: <https://ai.google.dev/gemini-api/terms>.

**Sent to Tavily (if you add a Tavily key) or Wikipedia:** the search terms for things
you ask Meru Live to look up. Tavily's terms: <https://www.tavily.com/terms>.

**Kept on your phone only:**
- your API keys, encrypted with Android Keystore; they are sent only to the service they
  belong to;
- the conversation, which is kept in memory for the current session and not saved;
- what a session saves. The widget and the notification show it for a few seconds, for example
  "Lunch checked off at 13:00". They never show what you said, and for events they only say
  "Added to your calendar", "Event changed" or "Reminder set", without a name.

**Microphone:** used only during a session you start, from the app or its widget. A
notification shows while a session runs, with a button to end it.

**Google Calendar by voice:** off until you turn it on in Meru, in Settings → Talk to Meru. If
you allowed it before voice could also change events, you are asked once more. Voice sees only
the calendars you show in Meru, and a calendar shown as "Busy" stays "Busy". It can add events
and change the name, time, place and reminder of one, and you can undo that. For an event you can
only see, it can set Meru's own reminder. It never deletes
your events, changes repeating ones, or changes ones with guests. Turn it off with the same
switch. The separate app never opens your calendar itself: it asks Meru, under Meru's switch.

**Planning by voice:** Meru works out the free time and the suggestion on your phone. Your hours are
kept in a small file on this phone that is not in a backup. Nothing gets a time until you say yes or tap,
and you can undo it. Planned times stay in Meru and are never written to Google Calendar.

**Your choices:** remove your keys in Settings → Talk to Meru (in the separate app, in its Settings), revoke permissions in
Android settings, or uninstall the app. Nothing remains with us, because we never had it.

Meru Live is not directed at children under 13.

## Contact

chiraglabscontact@gmail.com
