# Android app

Logs a session on your phone from the plain files in your data folder. It shows the next session with every weight worked out, takes each set as you do it, times your rest, and writes the log file when you finish. It is built with Kotlin and Jetpack Compose on the shared parser in [`../parser/core`](../parser).

![Program list, a set in progress, exercise history and weekly volume](../docs/images/app.png)

## Install

On the phone, open this link, download `training.apk` and open it:

https://github.com/zigakorosak/training-tracker/releases/latest/download/training.apk

Android asks once to allow installs from your browser.

**First start:**
1. The app asks for "All files access". It reads and writes your data folder directly, so the files stay yours and sync like any others.
2. Pick the data folder: the one with `programs/`, `logs/` and `body/`, usually a Syncthing folder.

**Updates:** the app checks GitHub for a new release when it starts and when you pull down the program list. When there is one, a banner offers **Update**.
- The first time, Android asks you to allow installs from Training.
- Play Protect may ask to scan the app.
- Settings are kept, and a session in progress is restored.
- Your training files are never inside the app, so updating or uninstalling never touches them.

## Using it

### Home

- Lists your programs with the next session of each, when you last trained, and whether a session is in progress. Tap one to start or resume.
- Programs with `ignore: true` or inside an `ignore` folder are left out.
- Pull the list down to read the folder again and check for an update.
- The **History and progress** card shows this week's hard sets and recent exercises.
- When a program has ended and its preamble names the next one (`next: file.md`), its card offers **Continue with** that program.
- The menu also has **Maxes**, **Log bodyweight** and **Floating rest timer** (see below).

### A session

Two tabs; swipe or tap, and the app remembers the last one.

**Focus** shows only the set to do now:
- the exercise, set N of M, and big weight and reps fields;
- a **Done** button that says what follows ("rest 2:00", "then Press");
- the next set below it.

Supersets go round by round (A1, A2, A1, A2). **Skip for now** moves an exercise to the end, and **Undo last set** takes back a Done.

**All exercises** lists every exercise with:
- weight and the increase, sets and target, rest, tempo;
- the last result ("150 kg x 5 . 5 . 5"), alternatives and comments.

Each card's menu adds or removes a set and opens a note. The top menu switches to another session of the program.

**Entering sets:**
- Weight and reps start from the plan. Rest-pause sets take `10+5+3+1`.
- When the plan needs to know what you did (a rep range, double progression, RPE, an as-many-reps-as-possible set), Done opens a sheet with two number wheels, one for the weight and one for the reps. Swipe or tap -/+, or tap the middle number to type.
- When every set of a weighted lift hits its target, the app asks whether to go up next time or hold.
- When a lift should go up but has no jump yet, the app asks for the weight. The step from last time is written on the line as its jump (`j2.5`), so it is asked only once.
- Timed, distance and unweighted lines (mobility, cardio) are ticked as written.

**Rest timer:**
- Starts when you tick a set. In a superset it starts after the last exercise of each round, plus any rest written on an earlier line of it. On EMOM lines it counts the interval.
- Runs in the background with a quiet notification, then vibrates and alerts when rest is over.
- The screen stays on during a session.

**Floating rest timer** (menu, off by default): while rest runs and Training is in the background, a small round countdown floats over other apps. Drag it anywhere; tap it to come back. Android asks once to allow drawing over other apps.

**Finish** writes `logs/YYYY-MM-DD.md`. Sets not done are written as `-`. Everything you enter is saved as a draft after each change, so a session survives the app being closed or killed.

### History and progress

- **Exercises:** every exercise you have logged, most recent first, with a search box.
  - Tap one for its sessions, best estimated 1RM, heaviest set and a chart of estimated 1RM per session (tap a point to read it).
  - Lines marked `nocount` show greyed as "Not counted" and never count as a best.
- **Volume:** hard sets per muscle tag for 8 weeks, with this week's number. ‹ › pages through earlier weeks. Tap a row for each week's count.
- **Combined:** writes every session between two dates into one file, `generated/log-FROM-to-TO.md`.
  - Pick the dates, or tap one of the suggested ranges: all logs, or each stretch of training on one program.
  - The file starts with the next session, maxes and last weights, and **Share** sends it to another app.
  - The app never reads `generated/`, so nothing counts twice.

Numbers only: nothing labels a lift as stalled.

### Maxes

The menu's **Maxes** lists the maxes of the program you last opened: every max it uses, with its training max and your best estimated 1RM of the last 8 weeks next to it. Lifts that the program loads by percentage but that have no max yet show **No max**.

- Tap one to change it. The change is written as a `!max` line in today's log and applies from today.
- A max set in the program file wins over logged ones for that program, so it is shown but changed in the file.
- At the end of a wave on a percentage program, the message after saving offers **Maxes**. Nothing changes unless you change it.

### Bodyweight

**Log bodyweight** adds today's weight to `body/bw-YYYY.md`, in the `bw` column, so `@bw` loads stay current.

### Widget

Add the **Training** widget to the home screen to see the next session of the program you last opened and its first exercises. Tap it to open the app. It updates when you save a session and every half hour.

### Look

The dark theme is true black, for OLED screens, with thin outlines and colour only where it matters. The light theme follows the system. Colours follow your wallpaper (Material You).

## For developers

### Build

Needs an Android SDK with platform 37, set as `sdk.dir` in `../parser/local.properties` or as `ANDROID_HOME`. Without an SDK, the Gradle build leaves the app out.

```
cd ../parser
./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:installDebug      # onto a phone connected with USB debugging
```

### Release

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Run `scripts/release-app.sh`. It runs the tests, builds the signed, shrunk APK (about 2.5 MB) and publishes it as a GitHub release `app-vX.Y.Z`.

The signing key is not in the repository. `trainingStoreFile` and `trainingStorePassword` in `~/.gradle/gradle.properties` point to it. Keep a backup: Android only installs an update signed with the same key, so without it everyone has to uninstall and reinstall.
