# Meru

A calm habit, focus and task tracker for Android. Plan your day around moments
you already have, focus with a timer that logs the minutes for you, and keep
your tasks beside your habits.

**Private by design.** No account, no cloud, no ads, no analytics. Meru does not
ask Android for internet access at all: everything stays on your phone. Backups
go to a file you keep.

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
- **The bead and card** (optional): one quiet card in your notifications, or a
  small bead at the edge of the screen that opens when something is due.
- **Widgets**: Today, Habits, Tasks, a single Task list, and Calendar.
- **Backup**: export and restore to a file, and automatic copies to a folder
  you pick.

## Build

Requirements: JDK 17 or newer and the Android SDK (compileSdk 36). Meru runs on
Android 12 (API 31) and later.

```sh
./gradlew assembleDebug        # the dev app (".dev" id), installs beside a Play copy
./gradlew testDebugUnitTest    # unit, Robolectric and Room migration tests
```

A release build needs your own signing key: put `keyAlias`, `keyPassword` and
`storePassword` in `keystore.properties` and the key at
`meru-release-key.jks` in the project root (or set `storeFile`) (both are git-ignored). Without
them the release build is unsigned. Publishing to Play (the `play { }` block)
needs a `play-service-account.json` of your own; it is never needed to build.

If you publish your own build, please change `applicationId` in
`app/build.gradle.kts` and use your own name and icon (see Name and icon below).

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
`com.chiraglabs.meru`.

## License

Meru is free software under the [GNU General Public License v3.0](LICENSE).
You may use, study, change and share it; copies and changed versions must stay
under the same license, with their source available.

Bundled fonts (JetBrains Mono, Manrope, Outfit) are under the SIL Open Font
License 1.1; their license texts are in `licenses/fonts/`.

## Name and icon

The license covers the code. The name "Meru" and the Meru icon identify this
app; please don't use them for your own builds or forks.
