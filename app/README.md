# Android app

Logs a session on the phone from the same plain files the CLI reads. Kotlin + Jetpack Compose, using the shared parser in `../parser/core`.

## What it does

- Asks once for "All files access" and the data folder (the one with `logs/`, `programs/`, `body/`; usually a Syncthing folder), then reads and writes it directly.
- Home lists the programs in `programs/` (except those with `ignore: true` in the preamble or inside an `ignore` folder), each with its next session, when it was last trained and whether a session is in progress; tap one to start or resume it. Pull the list down to read the folder again (new or edited files) and check for a new app version. Back returns to the list and keeps what was entered.
- A session has two tabs (swipe or tap; the app remembers the last one):
  - **Focus**: only the set to do now (exercise, set N of M, big kg × reps fields, a Done button that says what follows: "rest 2:00" or "then Press") and what comes next. Supersets go round by round (A1, A2, A1, A2…). **Skip for now** / **Skip superset** moves it to the end; **Undo last set** takes back a Done.
  - **All exercises**: every exercise as values, not log syntax: weight (and the increase), sets × target, rest (or "Then X" inside a superset), tempo, last result ("150 kg × 5 · 5 · 5"), alternatives, comments. Each card's ⋮ menu adds or removes a set and opens a note.
- The top menu switches to another session of the program.
- **History and progress** (card under the programs, or the home menu):
  - **Exercises**: every logged exercise, most recent first, with a search box. Tap one for its sessions (newest first), best estimated 1RM, heaviest set and a chart of each session's estimated 1RM (tap a point to read it). Lines marked `nocount` are listed greyed as "Not counted" and never make a best set.
  - **Volume**: hard sets per muscle tag for 8 weeks, one small bar per week and this week's number; ‹ › pages through earlier weeks; tap a row for each week's count. Exercises without a tag are listed under it.
  - Numbers only: nothing labels a lift as stalled.
- Dark theme is true black (AMOLED) with thin outlines instead of grey blocks; colour only marks what matters (weight, done sets, Resume, Finish). Light theme follows the system. Colours follow the wallpaper (Material You).
- Each set has load and reps fields pre-filled from the plan (rest-pause sets take `10+5+3+1`); ✓ marks it done. When every set of a weighted lift hits its target it asks: go up next time or hold.
- Done asks what was done when it decides what comes next: any line with a weight and a reps target (double progression, rep ranges, rest-pause, RPE), and every max-reps set (`3x?`, starting from the last best set). A sheet has a number wheel for the weight (steps of the jump) and one for the reps: swipe left/right, tap -/+, tap a side number to jump to it, or tap the centre number to type any value. Save (it shows "80 kg x 6") logs the set and starts the rest. Rest-pause takes `13+4+2`. With no planned weight it asks for one first, and a changed weight carries to the next sets. Timed, distance and unweighted lines (mobility, cardio) are ticked as written.
- Rest timer: starts on ✓ (in a superset, after the last exercise of each round, plus any rest written on an earlier line of it; on EMOM lines it counts the interval), runs as a foreground service with a quiet countdown notification; when rest is over it vibrates and alerts. The screen stays on during a session.
- Updates itself from the GitHub releases (banner with Update; see below).
- Everything entered is saved as a draft after each change, so a killed app restores the session.
- Finish writes `logs/YYYY-MM-DD.md` with the shared log writer (resolved settings, `-` for sets not done, `deload` header).

## Install on the phone

Open this link on the phone, download `training.apk` and open it:

https://github.com/zigakorosak/training-tracker/releases/latest/download/training.apk

Android asks once to allow installing apps from the browser. After that the app updates itself: on launch (and when you pull down on the program list) it checks the GitHub releases, and when there is a newer version a banner offers **Update**. The first time, Android asks to allow installs from Training ("Allow from this source"); then it is Update → confirm. Play Protect may ask to scan the app first. Settings are kept, and a session in progress is restored from its draft. Your training files are never inside the app.

## Release

`scripts/release-app.sh` builds the signed, shrunk APK (about 2.5 MB), runs the tests and publishes it as a GitHub release (`app-vX.Y.Z`). Bump `versionCode` and `versionName` in `app/build.gradle.kts` first. The signing key is not in the repo: `trainingStoreFile` and `trainingStorePassword` in `~/.gradle/gradle.properties` point to it. Keep a backup of the key, because Android only installs updates signed with the same key (without it, uninstall and reinstall).

## Build

Needs an Android SDK with platform 37 (`sdk.dir` in `../parser/local.properties`, or `ANDROID_HOME`). Without one the Gradle build simply leaves the app out.

```
cd ../parser
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:installDebug         # onto a connected phone with USB debugging
```

## Not done yet

Floating timer bubble, home-screen widget, `!` prompts (new jump, raise max), a history/volume screen.
