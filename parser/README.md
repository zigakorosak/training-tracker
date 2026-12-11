# Parser

Kotlin Multiplatform. The parser and analysis live in shared code (`core/`, common Kotlin only, no `java.*`), so the Android app, the desktop CLI (`cli/`) and a later Obsidian plugin compiled to JS can all use it.

```
core/src/commonMain/kotlin/training/syntax/
  Model.kt        parsed data types
  LineParser.kt   exercise lines, tokens, loads, sets, [results]
  FileParsers.kt  logs, programs (with YAML preamble), body log
  Workspace.kt    a whole data folder: sessions, programs, body log, aliases
  Analysis.kt     sets done, weekly volume per muscle tag, history and estimated 1RM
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
```

The parser never throws on bad input: it keeps what it can and returns diagnostics (`file:line: error: …`). Analysis only reports numbers; it never labels a lift as stalled (see the spec, Progression).

## Not done yet

- Resolving programs into the next session: waves, percentages, progression state, rotation. Waves are parsed but kept as written.
- Writing logs (resolved settings, `!` lines), the generated combined log.
- JS target for Obsidian; the Android app (needs the Android SDK).
- Exercises without muscle tags (in a log line, a `!tags` line or a program) show as "untagged" in `volume`.
