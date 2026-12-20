# Meru

A calm habit, focus and task tracker for Android. Plan your day around moments
you already have, focus with a timer that logs the minutes for you, and keep
your tasks beside your habits.

**Private by design.** No account, no cloud, no ads, no analytics. Your habits,
tasks and history stay on your phone; backups go to a file you keep. The only
part that goes online is voice, and only during a session you start with your
own key.

[Get it on Google Play](https://play.google.com/store/apps/details?id=com.chiraglabs.sadhana)

## What's in it

- **Today**: the day in order, habits placed at their moments ("after coffee")
  or times, tasks due today, overdue tasks kept at the top.
- **Habits**: time, count or check habits, daily or on chosen days. Strength
  grows with every kept day and dips a little on a miss; it never resets.
  Pause a habit for a holiday or illness.
- **Focus timer**: a ring of minute beads. Finish and the time is logged.
- **Calendar**: day, week and month; move a habit for today or from now on.
- **Tasks**: list, board and matrix views, quick add that reads dates
  ("call bank tomorrow 10am"), repeats, checklists and the Logbook.
- **Effort**: time on plan, sessions and minutes for every habit.
- **Widgets**: Today, Habits, Tasks, a single Task list, and Calendar.
- **Backup**: export and restore to a file, and automatic copies to a folder
  you pick.

## Talk to Meru (optional, built in)

Say what you did and Meru saves it: "I had lunch at one", "I drank two glasses
of water", "remind me to call the plumber tomorrow at 10". Ask "how was my week?"
and it answers from the same numbers as Meru's own screens.

Tap the mic on any screen and it opens right there, over the page you're on. Or
add the **voice widget**: tap it, say it, see the tick, without opening Meru. Clear
requests are done at once and quietly. Meru speaks only to answer you, or when it
can't tell what you meant. Turn on **Talk back** to have it say what it saved.

Voice is off until you add your own Gemini API key in **Settings → Talk to Meru**. It
goes online only during a session you start. There are no accounts or servers of ours.

Open **Today → Day log** to see meals and check-offs together and edit their times.
**Effort → Log reports** charts your entries even if you have no habit.
You can [convert a log to a habit](live/README.md#log-reports-and-conversion)
without losing earlier times or food details.

Anyone who'd rather keep voice in a separate app can install the standalone
Meru Live APK from this repository's
[releases](https://github.com/ChiragBangera/meru/releases/latest); it reaches
Meru through a single door that Android opens only to an app signed with Meru
Live's certificate. Details, and how it is kept safe: [live/README.md](live/README.md).
Privacy policy: [docs/PRIVACY.md](docs/PRIVACY.md).

## Repository

| Folder | What's there |
| --- | --- |
| `app/` | Meru |
| `live/` | Voice: the session, the actions and the widget (a library: built into Meru, and wrapped by `live-app/`) |
| `live-app/` | The separate Meru Live app for GitHub releases (launcher, self-updater) |
| `baselineprofile/` | Startup profile and benchmarks |
| `scripts/` | Sample data for the dev app |
| `docs/` | Privacy policy |

## Build

Requirements: JDK 17 or newer and the Android SDK (compileSdk 36). Meru runs on
Android 12 (API 31) and later.

```sh
./gradlew :app:assembleDebug       # the dev app (".dev" id), installs beside a Play copy
./gradlew :app:testDebugUnitTest :live:testDebugUnitTest   # app, Room, voice and widget tests
```

Publishing a release APK or bundle to Play runs both offline test suites. They replay
whole conversations through the real database and the voice tools. For a live
model check before release, use **Test lunch** in the diagnostics of the debug
Meru Live app (`./gradlew :live-app:assembleDebug`).
It uses a fresh sample habit, typed turns and the configured Gemini key, with Talk
back off: the lunch must be saved at once, with nothing said. Check the
saved state and replies in the eval report. A retry marked FLAKY needs inspection.
Separately check microphone timing and widget animation on a phone.

A release build needs your own signing key: put `keyAlias`, `keyPassword` and
`storePassword` in `keystore.properties` and the key at
`meru-release-key.jks` in the project root (or set `storeFile`) (both are git-ignored). Without
them the release build is unsigned. Publishing to Play (the `play { }` block)
needs a `play-service-account.json` of your own; it is never needed to build.

If you publish your own build, please change `applicationId` in
`app/build.gradle.kts` (and `live/build.gradle.kts`) and use your own name and
icon (see Name and icon below). Meru and Meru Live only pair when both are
signed with the same key.

Dev data: `scripts/seed_dev_*.py` fill the dev app's database with sample
habits and tasks; each script's header says how to run it.

### Speed

- **Baseline Profile** (`app/src/release/generated/baselineProfiles/`):
  regenerate after big UI changes, on an emulator:
  `ANDROID_SERIAL=emulator-5554 ./gradlew :app:generateReleaseBaselineProfile`
- **Benchmarks** (`baselineprofile/`): cold start and first tab visits:
  `ANDROID_SERIAL=emulator-5554 ./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest`

## Code

Kotlin, Jetpack Compose (Material 3), Room (database v24, schemas in
`app/schemas/`, every migration kept and tested from v15), DataStore and
WorkManager. Widgets are plain RemoteViews. The code lives in
`com.chiraglabs.meru`; Meru Live's in `com.chiraglabs.meru.live`, and Meru's
side of the connection in `com.chiraglabs.meru.voice`.

## License

Meru is free software under the [GNU General Public License v3.0](LICENSE).
You may use, study, change and share it; copies and changed versions must stay
under the same license, with their source available.

Bundled fonts (JetBrains Mono, Manrope, Outfit) are under the SIL Open Font
License 1.1; their license texts are in `licenses/fonts/`.

## Name and icon

The license covers the code. The name "Meru" and the Meru icon identify this
app; please don't use them for your own builds or forks.
