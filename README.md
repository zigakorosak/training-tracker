# Training tracker

Plan and log strength training in plain text files. Write programs and logs in markdown, with any text editor or in Obsidian. The tools here read the same files to show what to lift next and to chart your history.

- **No database.** Your log files are the history. Edit or delete a line and every number follows.
- **No lock-in.** Every file is readable without the app, and it syncs with anything that syncs folders (Syncthing, Obsidian Sync, Dropbox, git).
- **Progression is worked out for you.** The tools pick each weight from your program and your last sessions: double progression, rep ranges, percentages of a max, waves, deloads.
- **Numbers, not verdicts.** The tools never call a lift "stalled". A worse session can have good reasons, and only you know them.

![The Android app: program list, a set in progress, exercise history and weekly volume](docs/images/app.png)

## What it looks like

A program line says what to do:

```
A. Back squat @ 3x5-8 r3min #quads #glutes
```

Back squat, at your working weight (`@`), 3 sets climbing from 5 to 8 reps, 3 minutes rest, counted for quads and glutes.

The log line is the same line with what you did in `[ ]` at the end:

```
# 2026-01-05 Lower A
A. Back squat @ 3x5-8 r3min #quads #glutes [@110 6,6,6]
```

The next session works out the weight and reps from that. The full syntax is in [docs/syntax.md](docs/syntax.md).

## The tools

| Tool | What it is for | Where |
| --- | --- | --- |
| Android app | Logging at the gym: the next session with every weight, set by set entry, rest timer, history, volume and combined logs | [app/](app/README.md) |
| Obsidian plugin | The next session, a log to fill in (by hand or in a form), history, volume, body charts and combined logs inside Obsidian, on desktop, Android and iPhone | [obsidian/](obsidian/README.md) |
| iPhone app | The Android app's screens on iPhone, built yourself on a Mac with your own Apple ID | [ios/](ios/README.md) |
| Command line | The same checks and views in a terminal | [parser/](parser/README.md) |

All of them use one parser, written in Kotlin Multiplatform, so they always agree on what a file means.

## Your data folder

```
programs/    your programs, written by hand; the tools only read them
logs/        one file per session (the app and the plugin write these)
body/        bodyweight and other measurements, one file per year: bw-2026.md
generated/   combined logs made on request; never read back
```

Put the folder somewhere that syncs between your phone and computer, then point the app or plugin at it. A folder named `ignore` anywhere inside is skipped, which is a good place for old programs and drafts.

[examples/](examples) is a complete made-up data folder to try things on. It has two programs, two weeks of logs and a body log:

- `examples/programs/upper-lower.md`: a 4-day upper/lower split. The example logs follow it.
- `examples/programs/maintenance.md`: every training quality at a minimum maintenance dose in four sessions a week, with a deload every sixth week. It uses most of the syntax: percentage waves, supersets, rest-pause sets, an EMOM, timed work, tempo and a custom progression.

## Quick start

**On an Android phone:** install the app from the [latest release](https://github.com/zigakorosak/training-tracker/releases/latest/download/training.apk), choose your data folder, and start a session. See [app/README.md](app/README.md).

**In Obsidian:** build and install the plugin as described in [obsidian/README.md](obsidian/README.md).

**In a terminal** (needs JDK 21):

```
cd parser
./gradlew installDist
alias trening=$PWD/cli/build/install/trening/bin/trening
trening --dir ../examples check          # parse everything, list problems
trening --dir ../examples next --log     # the next session, with a log block to fill in
trening --dir ../examples history squat  # every squat session with estimated 1RM
trening --dir ../examples volume 4       # working sets per muscle, last 4 weeks
trening --dir ../examples combined       # every session in one file
```

## Documentation

- [docs/syntax.md](docs/syntax.md): the file format for programs, logs and body measurements.
- [app/README.md](app/README.md): the Android app, how to install it and how releases work.
- [obsidian/README.md](obsidian/README.md): the Obsidian plugin.
- [parser/README.md](parser/README.md): the parser, the command line tool and how to build them.
- [ios/README.md](ios/README.md): the iPhone app, how to build and install it.
- [docs/ios-notes.md](docs/ios-notes.md): research and plan for the iPhone app.

## Status

Working:
- the syntax;
- the parser and command line tool;
- next-session progression with deloads;
- the Android app (v0.11): sessions, rest timer with a floating countdown, history, volume by day, week or month, combined logs, maxes, body log with charts of bodyweight, waist and any other measurement, four home-screen widgets, backups;
- the Obsidian plugin (v0.6);
- the iPhone app (new, not yet tried on a phone).

Ideas, not being worked on:
- a coach mode: a separate mode for an in-person coach running several clients.

All data in `examples/` is made up.
