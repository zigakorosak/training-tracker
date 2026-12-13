# Obsidian plugin

Shows your training inside Obsidian, from a data folder in your vault: the next session, a log to fill in, history, weekly volume and combined logs. It runs on desktop and on mobile Obsidian (Android and iPhone). It uses the same parser as the app and the command line tool, compiled to JavaScript.

## What it does

Open it with the dumbbell icon in the ribbon or the command **Open training view**. The view has four tabs, five with the fill-in form on.

**Next:**
- Shows the next session of a program: each weight and where it came from ("+2.5 from 80"), sets, rest, the last result and notes.
- Lines of a superset share a box, and with several programs a dropdown picks one.
- **Create today's log** writes `logs/YYYY-MM-DD.md` with every line and weight ready. Fill in the `[ ]` as you go, for example `[@82.5 6,6,5]`.
- If today's file exists, the session is added to it. If the session is already there, the file just opens.

**Log** (only with the **Fill-in form** setting on, which is off by default):
- A form for the log you are doing: today's log, the log open in the editor, or the newest one.
- Each exercise gets a weight field and one field per set, with the target as a placeholder. The check button fills empty sets with their targets, and `+` adds a set to an open-ended line.
- **Save** writes what you entered into the `[ ]` of each line and leaves the rest of the line as written. A set left empty is saved as `-` (not done) once the line has any set entered. Values that would not parse are refused, and nothing is saved.
- With the setting on, **Create today's log** opens this form instead of the file.

**History:**
- Every exercise you have logged, with a search box.
- Tap one for its sessions, best estimated 1RM and a chart (tap a point to read it).
- `nocount` lines show as "Not counted".

**Volume:** hard sets per muscle tag for 8 weeks. ‹ › pages through earlier weeks.

**Problems:** parse errors and warnings. Tap one to open the file at that line.

**Combined log** (button in History, or the command **Create combined log**):
- Writes every session between two dates into `generated/log-FROM-to-TO.md` and opens it.
- Pick the dates, or tap a suggested range: all logs, or each stretch of training on one program.
- The file starts with the next session, maxes and last weights at the end of the range.
- Making it again replaces it, and nothing reads `generated/` back, so no session counts twice.

The view refreshes whenever a file in the data folder changes. Numbers only: nothing labels a lift as stalled.

## Install

The plugin is not in the Obsidian community list. Build it and copy it into your vault:

1. Build it (needs a JDK 21 and Node): `scripts/build-obsidian.sh`. To build and copy in one step, pass the plugin folder: `scripts/build-obsidian.sh <vault>/.obsidian/plugins/training-tracker`.
2. Otherwise, copy `obsidian/dist/main.js`, `manifest.json` and `styles.css` to `<vault>/.obsidian/plugins/training-tracker/` yourself.
3. In Obsidian, open Settings > Community plugins and turn on **Training**.
4. In the plugin settings, set **Data folder** to the folder with `programs/`, `logs/` and `body/`, relative to the vault root. Leave it empty if those folders are at the root.
5. Optionally turn on **Fill-in form** to enter sets in fields instead of typing the `[ ]`.

If your vault syncs, including its `.obsidian` folder, the plugin reaches your phone too.

The plugin never updates itself: rebuild and copy it to get a new version.

## Development

`src/main.ts` is the whole plugin. `esbuild` bundles it with the Kotlin parser from `../parser/core` (built by `:core:jsProductionLibraryDistribution`). The parser's tests run on JavaScript as well as the JVM (`./gradlew :core:allTests`).
