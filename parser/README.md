# Parser and command line tool

The parser reads a data folder and works out everything the tools show: the next session, history, weekly volume and combined logs. It is Kotlin Multiplatform common code, with no `java.*`, so the same code runs in the Android app (JVM), the command line tool (JVM) and the Obsidian plugin (JavaScript).

The parser never throws on bad input. It keeps what it can and returns problems as `file:line: error: ...`. Analysis only reports numbers: it never labels a lift as stalled.

## Command line

Needs JDK 21. `./gradlew` downloads Gradle and Kotlin the first time.

```
./gradlew installDist                   # builds cli/build/install/trening/bin/trening
trening --dir DIR COMMAND
```

`DIR` is the data folder. The default is the current folder.

| Command | What it prints |
| --- | --- |
| `check` | every parse error and warning |
| `next` | the next session of a program: weights and where they came from, sets, rest, last result |
| `next --log` | the same, plus a log block to paste into `logs/` and fill in |
| `next --program NAME --date YYYY-MM-DD` | for a given program or date |
| `next --deload` / `--no-deload` | force or skip a deload |
| `history EXERCISE` | every logged session of one exercise, with best set and estimated 1RM |
| `volume [WEEKS]` | working sets per muscle tag per week (default 8 weeks) |
| `runs` | numbered stretches of training on one program, to pick a combined log range from |
| `combined` | every session from the first to the last logged day in one file, state on top |
| `combined --from DATE --to DATE` | only that range |
| `combined --run N` | the range of run N from `runs` |
| `combined --write` | write it to `generated/log-FROM-to-TO.md` instead of printing it |
| `exercises` | list the exercise notes it would make |
| `exercises --show NAME` | print the note of one exercise |
| `exercises --write` | write one note per exercise to `exercises/Name.md`, replacing the ones made before |

Try it on the example folder:

```
trening --dir ../examples check
trening --dir ../examples next --log
trening --dir ../examples runs
trening --dir ../examples combined --run 1
```

## Tests

```
./gradlew :core:allTests                       # unit tests on the JVM and on Node
./gradlew test                                 # also checks that every file in ../examples parses
./gradlew test -Pcorpus=/path/to/data          # the same check on your own data folder
```

## Code

```
core/src/commonMain/kotlin/training/syntax/
  Model.kt        parsed data types
  LineParser.kt   exercise lines: tokens, loads, sets, [results]
  FileParsers.kt  logs, programs (with their YAML preamble), body log
  Workspace.kt    a whole data folder: sessions, programs, body log, aliases
  Resolver.kt     the next session: position, loads, rep stages, steps, waves, percentages, bodyweight, deloads
  LogWriter.kt    a finished session to log text
  Analysis.kt     sets done, weekly volume, history and estimated 1RM
  Combined.kt     program runs and the combined log
  Exercises.kt    exercise notes: one generated file per exercise with its state and history
  State.kt        maxes in force, bodyweight lines, settings blocks, end of a wave, the next program
  LogForm.kt      log lines as form fields, and fields back into the [ ] (Obsidian fill-in form)
  Day.kt          dates without a library
core/src/jsMain/  the JavaScript API used by the Obsidian plugin
cli/              the command line tool
```

The Android app in `../app` is built from this Gradle project when an Android SDK is set up.

## Not done yet

- `e` and `cap` timing in the resolver (the app times EMOM intervals itself).
