# Android app

Logs a session on the phone from the same plain files the CLI reads. Kotlin + Jetpack Compose, using the shared parser in `../parser/core`.

## What it does

- Asks once for "All files access" and the data folder (the one with `logs/`, `programs/`, `body/`; usually a Syncthing folder), then reads and writes it directly.
- Shows the next session from the resolver: load and where it came from, sets, rep stage, rest, tempo, last result, alternatives, comments. The menu switches to another session of the program.
- Each set has load and reps fields pre-filled from the plan (rest-pause sets take `10+5+3+1`); ✓ marks it done. When every set hits its target it asks: increase next time or hold.
- Rest timer: starts on ✓ (after the last exercise of a superset; on EMOM lines it counts the interval), runs as a foreground service with a countdown notification and vibrates when rest is over. The screen stays on during a session.
- Everything entered is saved as a draft after each change, so a killed app restores the session.
- Finish writes `logs/YYYY-MM-DD.md` with the shared log writer (resolved settings, `-` for sets not done, `deload` header).

## Build

Needs an Android SDK with platform 37 (`sdk.dir` in `../parser/local.properties`, or `ANDROID_HOME`). Without one the Gradle build simply leaves the app out.

```
cd ../parser
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:installDebug         # onto a connected phone with USB debugging
```

## Not done yet

Floating timer bubble, home-screen widget, `!` prompts (new jump, raise max), a history/volume screen.
