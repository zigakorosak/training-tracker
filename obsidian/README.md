# Obsidian plugin

Shows your training inside Obsidian, from a data folder in your vault: the next session, a log to fill in, history, volume and combined logs. It runs on desktop and on mobile Obsidian (Android and iPhone). It uses the same parser as the app and the command line tool, compiled to JavaScript.

## What it does

Open it with the dumbbell icon in the ribbon or the command **Open training view**. The view has five tabs (four with the fill-in form off).

**Next:**
- Shows the next session of a program: each weight and where it came from ("+2.5 from 80"), sets, rest, the last result and notes.
- **Another session:** the session name is a dropdown with every session of the current meso; pick one to train it instead of the one due. It keeps the same meso and week, with that session's own weights.
- **Skip:** writes today's log with only the session's header (`# DATE SESSION #skipped`), so the program moves on and no weights change, as the app's Skip does.
- Lines of a superset share a box, and with several programs a dropdown picks one.
- **Create today's log** writes `logs/YYYY-MM-DD.md` with every line and weight ready. Fill in the `[ ]` as you go, for example `[@82.5 6,6,5]`.
- If today's file exists, the session is added to it. If the session is already there, the file just opens.

**Log** (the **Fill-in form** setting, on by default; turn it off to type the `[ ]` yourself):
- A form for the log you are doing: today's log, the log open in the editor, or the newest one.
- Each exercise gets a weight field and one field per set, with the target as a placeholder. The check button fills empty sets with their targets, and `+` adds a set to an open-ended line.
- **Save** writes what you did into the `[ ]` of each line and leaves the rest of the line as written. A set you leave empty is saved as not done (`-`), and a line with nothing entered is saved as skipped. Values that would not parse are refused, and nothing is saved.
- With nothing entered at all, Save leaves the log as it is: a plan that does not count yet, the same as a log made with the form off and never filled in.
- You can save partway through. Sets saved as not done come back as empty fields, so fill them in later and save again.
- Entries are kept until you save, even if Obsidian closes.
- **Create today's log** opens this form instead of the file (and the Log tab has the same button when there is no log yet).

**History:**
- Every exercise you have logged, with a search box.
- Tap one for its sessions, best estimated 1RM and a chart (tap a point to read it).
- A `nocount` line with a weight and no result shows as "Start here".

**Volume:** hard sets per muscle tag, a column per day, week or month; **All sets** adds the `nocount` sets as +N in a second colour. Choose the range (any number of days, weeks or months, or all), the end date (‹ › page through earlier ranges) and the last column: this period, the average per period or the total. The choice is kept, and the app offers the same.

**Problems:** parse errors and warnings. Tap one to open the file at that line.

**Body:** a chart of one measurement at a time (bodyweight, waist, arm, or any column in the body log) over the last month, 3 or 6 months, year, or all of it. Above it: the latest value, the change over the range, low and high; below it, every entry with the change from the one before. Dates are spaced by time. Hover or tap the chart to read a point.

**Log body measurements** (button on the Body tab and under the next session, or the command **Log today's body measurements**): a field for bodyweight and every measurement logged before, with the last value as a hint, plus buttons to add waist, hips, arm and others, or any one-word name. Only filled-in fields are saved, as one line in `body/bw-YYYY.md`, as the app does.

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
5. **Fill-in form** is on: you enter sets in fields. Turn it off to type the `[ ]` in the file instead.

If your vault syncs, including its `.obsidian` folder, the plugin reaches your phone too.

The plugin never updates itself: rebuild and copy it to get a new version.

## Development

`src/main.ts` is the whole plugin. `esbuild` bundles it with the Kotlin parser from `../parser/core` (built by `:core:jsProductionLibraryDistribution`). The parser's tests run on JavaScript as well as the JVM (`./gradlew :core:allTests`).
