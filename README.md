# Training tracker

A plain-file system for planning and logging strength training and body measurements. Every file is plain markdown that reads well in any editor or Obsidian; a parser reads the same files to work out progression, weekly volume and history. There is no database: the log files are the history.

```
# 2026-01-05 Lower A r120s pdouble
A. Back squat @ 3x5-8 r3min #quads #glutes [@110 6,6,6]
C. Leg press @ 1xmyo12(r15s) #quads [@160 13+5+4+2+1]
```

A log line is the program line (exercise, load, sets × reps, settings, muscle tags) with what was done in `[ ]`.

## Contents

```
docs/syntax-spec-v0.md   the syntax: programs, logs, body measurements
docs/ios-notes.md        iPhone plan and research (deferred)
parser/                  Kotlin Multiplatform parser + desktop CLI
app/                     Android app (Jetpack Compose) for logging sessions
obsidian/                Obsidian plugin: next session, log template, history, volume (desktop and mobile)
examples/                made-up data folder: two programs, two weeks of logs, a body log
```

A data folder looks like this (the app is meant to run on a folder synced between phone and computer):

```
programs/      programs, written by hand; the app only reads them
logs/          one file per session, plus settings-only blocks
body/          body measurements, one file per year (bw-2026.md), one line per day
```

## Try it

Needs JDK 21.

```
cd parser
./gradlew test installDist
cli/build/install/trening/bin/trening --dir ../examples check
cli/build/install/trening/bin/trening --dir ../examples volume 4
cli/build/install/trening/bin/trening --dir ../examples history squat
cli/build/install/trening/bin/trening --dir ../examples next --log
cli/build/install/trening/bin/trening --dir ../examples next --program Maintenance
```

## Example programs

- `examples/programs/upper-lower.md`: a 4-day upper/lower split; the example logs follow it.
- `examples/programs/maintenance.md`: every training quality at its minimum effective (maintenance) dose in four sessions a week: strength, hypertrophy, power, speed, agility, VO2max, Zone 2, anaerobic capacity, muscular endurance, mobility, flexibility, balance and tendon work, with a deload every sixth week. It uses most of the syntax: percentage waves, alias loads, complexes, rest-pause sets, rep stages, alternatives, supersets, an alternating EMOM, an as-many-rounds-as-possible block, timed and distance work, tempo, RPE caps and a custom progression.

## Status

- Syntax spec v0 settled; covers supersets, alternatives, rest-pause (myo) sets, rep stages, waves, percentages, RPE, timed work, tags and settings.
- Parser v0 reads every construct the examples use and reports problems as `file:line` diagnostics; analysis gives weekly sets per muscle and per-exercise history with estimated 1RM.
- Next-session resolver: rotation and meso/micro position, double progression, rep stages, steps, hold, waves, percentage loads from maxes and training max, bodyweight loads, jump lookup; a writer turns the finished session into a log with the settings that applied.
- Deloads: a default profile (half the sets, same weights), scheduled with `x/x/x/d` meso patterns or taken on demand; they never move progression.
- Obsidian plugin v0.1: next session, today's log to fill in, history, weekly volume, problems (see `obsidian/README.md`).
- Android app v0.1: next session, set-by-set logging with increase/hold, background rest timer, crash-safe drafts, writes the log file (see `app/README.md`).
- Not done: program chaining, floating timer bubble, widget, an Obsidian plugin.

The tools report numbers and never label a lift as stalled: performance depends on what came earlier in the session, and a technique reset can look like a step back while working the muscle better. That call is the lifter's.

All data in `examples/` is made up.
