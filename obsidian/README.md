# Obsidian plugin

Shows the next session, history and weekly volume from a training data folder inside your vault, and writes a log to fill in. It runs on desktop and on mobile Obsidian (Android and iPhone). It uses the same parser as the app and the CLI, compiled to JavaScript and bundled into `main.js`.

## What it does

- **Next**: the next session of a program with loads and where they came from ("+2.5 from 80"), sets, rest, the last result and notes. Supersets share a box. With several programs, a dropdown picks one.
- **Create today's log** (button or command): writes `logs/YYYY-MM-DD.md` with every line of the session and its weight. Fill in the `[ ]` as you go (`[@82.5 6,6,5]`). If today's file exists, the session is added to it; if it is already there, the file just opens.
- **History**: every logged exercise with a search box; tap one for its sessions, best estimated 1RM and a small e1RM chart (tap a point to read it). `nocount` lines show as "Not counted".
- **Volume**: hard sets per muscle tag for 8 weeks; < > page through earlier weeks.
- **Problems**: parse errors and warnings; tap one to open the file at that line. The command "Check training files" does the same.
- It reads the folder again whenever a file in it changes.
- Numbers only: nothing labels a lift as stalled.

## Install

1. Build it: `scripts/build-obsidian.sh` (needs a JDK and Node).
2. Copy `obsidian/dist/main.js`, `manifest.json` and `styles.css` to `<vault>/.obsidian/plugins/training-tracker/`, or pass that folder to the script.
3. In Obsidian, go to Settings > Community plugins, turn on **Training**, and set **Data folder** to the folder with `logs/`, `programs/` and `body/` (relative to the vault root; empty = the vault root).

The plugin does not update itself. Rebuild and copy it when you want a new version.
