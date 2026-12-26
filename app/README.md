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

- **The program** you train, with its next session, when you last trained and whether a session is in progress. Tap **Start** (or **Resume**).
  - With more than one program in the folder, tap the program's name to pick another. The choice is kept, and the widgets follow it.
  - When a program has ended and its preamble names the next one (`next: file.md`), the card offers **Continue with** that program.
  - **Maxes** on the card opens the program's maxes.
- **Bodyweight:** your latest weight; tap to log today's weight and other measurements.
- **History:** this week's working sets; tap for history and volume.
- Pull down to read the folder again and check for an update.
- The menu has **Maxes**, **Back up now** and **Settings**.

Programs with `ignore: true` or inside an `ignore` folder are left out.

### A session

Two tabs; swipe or tap, and the app remembers the last one.

**Focus** shows only the set to do now:
- the exercise, set N of M (rung N of M on a ladder), and big weight and reps fields;
- a **Done** button that says what follows ("rest 2:00", "then Press");
- the next set below it.

Supersets go round by round (A1, A2, A1, A2). **Skip for now** moves an exercise to the end, and **Undo last set** takes back a Done.

**All exercises** lists every exercise with:
- weight and the increase, sets and target, rest, tempo;
- the last result ("150 kg x 5 . 5 . 5"), alternatives and comments.

Each card's menu adds or removes a set and opens a note. The top menu switches to another session of the program.

**Entering sets:**
- Weight and reps start from the plan. Rest-pause sets take `10+5+3+1`.
- **Hold Done** (or a set's tick) to log the set as written, without the sheet. A set with nothing to log yet (an as-many-reps-as-possible set) still opens it.
- A ladder (`1x10..1`) shows each rung as its own set, and the log gets one value per ladder (`10..1`, or `10..6` if you stopped).
- When the plan needs to know what you did (a rep range, double progression, RPE, an as-many-reps-as-possible set), Done opens a sheet with two number wheels, one for the weight and one for the reps. Swipe or tap -/+, or tap the middle number to type.
- When every set of a weighted lift hits its target, the app asks whether to go up next time or hold.
- When a lift should go up but has no jump yet, the app asks for the weight. The step from last time is written on the line as its jump (`j2.5`), so it is asked only once.
- Timed, distance and unweighted lines (mobility, cardio) are ticked as written.
- Lines marked `noask` (neck, grip, prehab), or under a heading marked `noask`, are ticked as written too.

**Rest timer:**
- Starts when you tick a set; not after the last set of the workout. In a superset it starts after the last exercise of each round, plus any rest written on an earlier line of it. On EMOM lines it counts the interval. Between ladder rungs it runs the rung rest (`(r30..5s)`), or none.
- Timed sets (`2x15s`): Start counts the set down, vibrates, then runs the rest. Turn this off in Settings.
- Runs in the background with a quiet notification, then vibrates and alerts when rest is over.
- The screen stays on during a session.

**Floating rest timer** (Settings, off by default): while rest runs and Training is in the background, a round countdown floats over other apps, with a ring that empties as the rest runs out. It works like a chat bubble:
- flick it and it glides to the nearer side of the screen and sticks there;
- drag it onto the X at the bottom to hide it until the next rest;
- tap it to come back to Training.

Android asks once to allow drawing over other apps.

**Finish** writes `logs/YYYY-MM-DD.md`; a second session that day is added below the first, with its own header. Sets not done are written as `-`. Everything you enter is saved as a draft after each change, so a session survives the app being closed or killed.

### History

Four tabs; swipe or tap.

- **Exercises:** every exercise you have logged, most recent first, with a search box.
  - Tap one for its sessions, best estimated 1RM, heaviest set and a chart of estimated 1RM per session (tap a point to read it).
  - A `nocount` line with a weight and no result ("start here") shows greyed as "Start here" and never counts as a best.
- **Volume:** hard sets per muscle tag, one bar per period. **All sets** adds the `nocount` sets, stacked on each bar in a second colour. Tap the heading to choose:
  - bars per day, week or month;
  - the range: 7 days, 4 or 8 weeks, 3 or 6 months, a year, all of it, or any number of days, weeks or months;
  - the end date (today by default; ‹ › page through earlier ranges);
  - the number at the end of each row: the latest period, the average per period, or the total.

  The choice is kept. Tap a row for each period's count.
- **Body:** a chart of one measurement at a time: bodyweight, waist, arm, or any column in the body log.
  - Pick the measurement and the range (1, 3 or 6 months, a year, or all); both are kept.
  - The latest value, its 7-day average, the change over the range, and every entry with the change from the one before.
  - The chart draws the entries as thin dots and the 7-day average as the line.
  - Dates are spaced by time, so a gap in logging shows as a gap. Tap or drag on the chart to read a point.
  - **Log today** opens the body log dialog.
- **Combined:** writes every session between two dates into one file, `generated/log-FROM-to-TO.md`.
  - Pick the dates, or tap one of the suggested ranges: all logs, or each stretch of training on one program.
  - The file starts with the next session, maxes and last weights, and **Share** sends it to another app.
  - The app never reads `generated/`, so nothing counts twice.

Numbers only: nothing labels a lift as stalled.

### Maxes

**Maxes** (menu or the program card) lists the maxes of the selected program: every max it uses, with its training max and your best estimated 1RM of the last 8 weeks next to it. Lifts that the program loads by percentage but that have no max yet show **No max**.

- Tap one to change it. The change is written as a `!max` line in today's log and applies from today.
- A max set in the program file wins over logged ones for that program, so it is shown but changed in the file.
- At the end of a wave on a percentage program, the message after saving offers **Maxes**. Nothing changes unless you change it.

### Body log

The **Bodyweight** tile (or the Bodyweight widget, or **Log today** on the Body tab) opens today's body log: a field for bodyweight and one for every measurement logged before, each with the last value as a hint. **Add a measurement** offers waist, hips, chest, neck, arm, thigh, calf, resting heart rate and sleep, or any other one-word name.

The keyboard's Next moves to the following field and Done on the last one saves. Only the fields you fill in are saved, as one line in `body/bw-YYYY.md`. A new measurement starts a new header line that keeps the old columns, so earlier lines read the same. Bodyweight keeps `@bw` loads current.

### Widgets

Four home-screen widgets:
- **Next session:** the selected program's next session. Tap to start or resume it.
- **Volume:** working sets per week for the last 8 weeks, with this week's top muscles. Tap for the volume page.
- **Bodyweight:** the latest weight, its 7-day average and the last 90 days. Tap to log today's body measurements.
- **Overview:** next session on the left, volume and bodyweight on the right. Each part opens its own screen.

Each widget has its own settings: the background on or off, and its opacity. The Bodyweight and Overview widgets also pick up to three body measurements for their chart; with more than one, each line has its own colour, named by a dot of that colour in the title. They open when you place a widget, and from Android 12 also from the widget's long-press menu. Widgets update when you save a session or a weight, and every half hour.

### Settings and backup

- **Data folder:** change the folder the app reads.
- **Backup:** **Back up now** (also in the home menu) zips the whole data folder into `training-YYYY-MM-DD.zip`, by default in the phone's Download folder. Pick another folder here. Syncthing's `.stversions` is left out.
- **Timed sets:** count a set for time down before its rest (on by default).
- **Floating rest timer:** on or off.
- **App:** the version, and **Check for updates**.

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
