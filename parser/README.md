# Parser

Kotlin Multiplatform. The parser and analysis live in shared code (`core/`, common Kotlin only, no `java.*`), so the Android app, the desktop CLI (`cli/`) and a later Obsidian plugin compiled to JS can all use it.

```
core/src/commonMain/kotlin/training/syntax/
  Model.kt        parsed data types
  LineParser.kt   exercise lines, tokens, loads, sets, [results]
  FileParsers.kt  logs, programs (with YAML preamble), body log
  Workspace.kt    a whole data folder: sessions, programs, body log, aliases
  Analysis.kt     sets done, weekly volume per muscle tag, history and estimated 1RM
  Resolver.kt     next session of a program: position, loads, rep stages, steps, waves, %, bodyweight
  LogWriter.kt    a session + results → log text with resolved settings
  Day.kt          dates without a library
cli/              desktop command-line tool (JVM)
```

## Build and run

Needs JDK 21; `./gradlew` downloads Gradle and Kotlin on first use.

```
./gradlew test          # unit tests + every file in ../examples must parse
./gradlew test -Pcorpus=/path/to/data   # same check on your own data folder
./gradlew installDist   # builds cli/build/install/trening/bin/trening
trening --dir ../examples check
trening --dir ../examples volume 4
trening --dir ../examples history squat
trening --dir ../examples next --log           # next session + a log block to fill in
```

The parser never throws on bad input: it keeps what it can and returns diagnostics (`file:line: error: …`). Analysis only reports numbers; it never labels a lift as stalled (see the spec, Progression).

## Not done yet

- `next:` program chaining, `e`/`cap` timing, `!` prompts (raise max, new jump).
- The generated combined log with current state on top.
- JS target for Obsidian. The Android app is in `../app` (built from this Gradle project when an Android SDK is set up).
