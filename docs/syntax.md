# Syntax

This is the file format the training tracker reads and writes: programs, session logs and body measurements. Every file is plain markdown, so it reads well in any text editor or in Obsidian, and the parser reads the same files to work out progression, volume and history.

- **Programs** are written by hand. The tools only read them.
- **Logs** are the only history. The tools read all of them on every start (about 10,000 lines a year parse in milliseconds), and there is no database or cache.
- **State** (the next weight, the next session) is always worked out from programs and logs, never stored separately.

```
training/
  programs/      programs, written by hand; read only
  logs/          one file per day: its sessions and settings blocks; the source of truth
  body/          body measurements, one file per year (bw-2026.md)
  generated/     combined logs, made on request; never read
```

A folder named `ignore` anywhere inside (`logs/ignore/`, `programs/ignore/old/`) is never read: a place for old programs, drafts and logs kept out of history. A single program or log file can also be switched off with `ignore: true` in its preamble.

**Contents**

- [Writing style](#writing-style)
- [Program preamble](#program-preamble)
- [Exercise line](#exercise-line): groups and supersets, alternatives, timed groups
- [Load](#load)
- [Sets, reps and RPE](#sets-reps-and-rpe): rest-pause sets, ladders, rep stages
- [Modifiers and comments](#modifiers-and-comments)
- [History and jumps](#history-and-jumps)
- [Progression](#progression)
- [Program structure](#program-structure): heading tokens, waves
- [Logs](#logs): log line, resolved settings, not counted, combined log
- [Settings changes](#settings-changes)
- [Tags](#tags)
- [Body measurements log](#body-measurements-log)
- [Design decisions](#design-decisions)

### Writing style

Good practice for programs, logs and notes. The parser does not require either rule.

- Put a blank line between exercises. Lines of one superset stay on consecutive lines, so the group reads as one block:

```
A. Back squat @ 3x5 r3min

B. Chest supported row @ 3x10
B. Incline db press @ 3x10

C. Plank 3x45s
```

- Use only characters on a normal keyboard: `->` not an arrow, `-` for ranges (`8-12`), `x` not a times sign, `>=`, `...`. The app writes logs the same way.

## Program preamble

The preamble is YAML frontmatter; every field is optional and falls back to a default.

```yaml
---
program: Example Program
unit: kg
bw: 82
rest: 120s
rotation: [A, B]
tm: 90%
progression: double
round: 2.5
deload: sets -40% pct -10%
maxes:
  - Back Squat @140 sq squat
  - Snatch @95 tm100% sn
jumps:
  - Back Squat j2.5
  - DB Curl j2.5
progressions:
  - slow double j1
  - saw steps +1 +1 +1 -3
---
```

List fields (`rotation`, `maxes`, `jumps`, `progressions`) take one `- ` item per line, indented or not, which is how Obsidian stores list properties; `rotation` may also be `[A, B]`. Items are written like an exercise line and never contain `:` (Obsidian would read `Name: 140` as a nested map and refuse to show the properties); the old `Name: value` form is an error that says how to rewrite it. Loads take `@` and jumps take `j`, as on exercise lines.

| Field | Meaning | Default |
| --- | --- | --- |
| program | program name | file name |
| ignore | `true`: the parser skips the whole file (no program, no errors), e.g. a draft or an old program kept for reference | false |
| unit | unit of bare numbers after @ | kg |
| bw | bodyweight used when the body log has no entry on or before the session date | none (log it in the body log, or with Log bodyweight in the app) |
| rest | rest when a line has no r | 120s |
| rotation | session order: a list, or plain text split on commas (`A, B`) or, with no commas, on spaces (`A B`) | sessions in file order |
| tm | training max as % of true max; per lift with `tmN%` after the load in `maxes` | 90% |
| maxes | `- Name @load tmN% aliases`: true max, optional training max, then one-word aliases; the max overrides logged maxes for this program, the aliases apply everywhere | — |
| jumps | per-exercise increment, `- Name jN` | none (app asks) |
| jump | increment for exercises with no other jump | none |
| progression | default progression for `@` lines | double |
| progressions | named progressions, `- name base args` | — |
| deload | what a deload changes: `sets -N%` (set counts, rounded, at least 1), `load -N%` (kg loads), `pct -N%` (percentage loads lose N points) | `sets -50%`: half the sets, same weights |
| round | step that percentage and deload loads round to | 2.5 |
| next | program file to continue with when this one ends | — |

With `rest` set in the preamble (or on a heading), lines need no `r` of their own: write `r` only where the rest differs. The one exception is an earlier line of a superset, where no `r` means going straight on to the next exercise (see Groups and supersets).

There is no config file. Preamble settings belong to their program only; settings that carry across programs are `!` lines in the logs (see Settings changes). Always enter true maxes; the training max is applied by the app. Olympic lifts usually need `tm100%`.

## Exercise line

An exercise line is an optional group prefix, the name, then tokens in any order.

```
A. Back Squat @100 3x5 r3min t30X1 j2.5 // comment
```

- **Plain lines**, no list marker needed; an optional leading ` -  ` is accepted.
- **Group prefix** `A.` is optional; a line without one is its own group.
- **Name** ends at the first of: `@`, a spaced `  ( `, `#`, a set token (`Nx`, `?x`, `xN`), or a modifier followed by a number (`r`, `t`, `tm`, `j`, `e`, `cap`, or their long forms `rest`, `tempo`, `jump`, `every`). `p` tokens cannot end a name and must follow another token.
- **Names** cannot contain parentheses or words that look like tokens (a letter `r/t/j/e/x` followed by a digit, or `3x`).
- **Tokens** after the name are recognised by prefix, so their order is free.
- **Case never matters anywhere.** Names match case-insensitively and display as first written.
- **Decimals** use `.`; a comma always separates list values.

### Groups and supersets

- Consecutive lines with the same letter form a superset; three or more form a giant set.
- The letter is optional: a line without one stands on its own, as a warm-up usually does (`Warm-up 1x?min nocount`).
- Sets alternate within the group; rest after a round comes from the last line in the group.
- Only the first line of a superset needs the set count. The lines after it can start at `x` (`x10`), which takes the count from the line above:

```
A. Bench Press @60 3x8
A. Row @50 x10
```

- The same exercise twice under one letter is also a superset, which gives drop sets:

```
A. Curl @20 3x10
A. Curl @14 3x8
```

- Backoffs use a new letter (`B. Back Squat @90 3x5`); analysis still counts them under the same exercise.
- A letter reappearing after a different group is a parse error.
- Each line inherits structural values from the line above: set count (`Nx`/`?x`), `e`, `cap`. Load, reps, tempo, jump, progression and rest are not inherited.
- `x8` means inherited set count, 8 reps; `x?` inherited count, as many reps as you can; `x?s` (or `x?min`) inherited count, each set timed until you stop it.
- Rest on a line is rest after that exercise's set: on an earlier line of a superset it is the pause before the next exercise (`A. Bench r30s` then `A. Row`: 30 s, then row), and with no `r` there you go straight on (default rests do not apply there); rest after a round comes from the last line.

### Alternatives

Alternatives go in a spaced `  ( ) ` group anywhere on the line, separated by `|`, in order of preference.

```
A. Back Squat (Leg Press | Split Squat 3x8 | Hack Squat @60) @100 3x5
```

- An alternative inherits every unspecified field except load; an unspecified load means `@` (that exercise's working weight).
- `(` attached to a token is arguments (`pdouble(j1)`); `(` attached to a name is a parse error.

### Timed groups

EMOM, intervals and "as many rounds as possible" blocks are ordinary groups with timing tokens; there are no block headers.

```
C. Power Clean @70% 6x2 e1min
C. Burpee x8

D. Pull-up @bw ?x5 cap10min
D. Push-up @bw65% x10
D. Air Squat @bw x15

E. Bike 8x20s r10s
```

| Token | Meaning |
| --- | --- |
| `e1min`, `every 1min`, `e90s` | each set starts on the clock at this interval; inherited, so exercises alternate slots |
| `all` | with `e`: the whole round shares one slot |
| `?x` | open number of sets or rounds (as many rounds as possible) |
| `cap10min` | ends the group after this time |

C is an alternating 12-minute EMOM, D as many rounds as possible in 10 minutes, E a Tabata. The result of an open group is logged as rounds + reps on the first line, e.g. `[6+12]`.

## Load

Load is a single `@` token; bare numbers use the preamble unit.

| Syntax | Meaning |
| --- | --- |
| no @ | unspecified, chosen on the day |
| `@` | working weight from logs; none found -> chosen on the day |
| `@100` | fixed load |
| `@0` | nothing on the bar |
| `@100,105,110` | one load per set |
| `@70%,75%,80%` | one percentage per set; each may name its max: `@65%sn,70%sn`. All kg or all %, not mixed |
| `@70%` | 70% of this exercise's training max |
| `@110%sn` | 110% of the training max with alias `sn` (alias is one token) |
| `@bw` | bodyweight exercise, no added load |
| `@bw+20` | bodyweight + 20 |
| `@bw-20` | assisted, bodyweight - 20 |
| `@bw65%` | 65% of bodyweight (push-ups) |
| `@bw65%+20` | 65% of bodyweight + 20 |
| `@rpe8` | weight chosen to hit RPE 8 for the given reps |

The sign after `bw` is always required. Best practice is to write `@bw` on bodyweight exercises; the parser does not check history for it.

## Sets, reps and RPE

Sets are always written `Nx` followed by one value or exactly N comma-separated values; any other count is an error.

| Syntax | Meaning |
| --- | --- |
| `3x10` | 3 sets of 10; with double progression, the target every set must reach |
| `3x5,5,3` | reps per set |
| `5x1+2` | complex, e.g. Snatch + OHS (1 + 2 = 3 reps per set) |
| `3x30s`, `1x20min`, `6x500m` | time or distance; unit required; `min` = minutes, `m` = metres |
| `1x?min`, `1x?s` | open-ended time: the app runs a stopwatch until you stop it and logs the time in that unit (`[12min]`); e.g. a warm-up as long as the day needs. Never progresses |
| `x8` | inherited set count (within a group), 8 reps; also `xmyo12`, `xrpe8` |
| `?x5` | open number of sets or rounds of 5 (as many rounds as possible) |
| `3x?` | 3 sets of as many reps as possible |
| `3x5,5,?` | 5, 5, then as many reps as possible |
| `3xrpe8` | reps until RPE 8 |
| `3x5rpe9` | up to 5 reps, stop at RPE 9 |
| `3x5rpe9,5rpe9,3` | RPE cap per set; applies only where written |
| `2xmyo10` | rest-pause sets, activation target 10 (see Rest-pause sets) |
| `1x10..1` | a ladder: 10, 9, 8 … 1 in a row (see Ladders) |

`?` as a set value means as many reps as possible: the log records what was done (`[@bw 12,10,9]`). It never blocks progression and never triggers it on its own: in `3x5,5,?` the line steps up when the 5s are hit and the `?` set is done; a line of only `?` sets (`3x?`) keeps its weight until changed by hand. Not to be confused with `?x`, an open number of sets.

### Rest-pause sets

`myo` makes each set a rest-pause set (myo-reps, DoggCrapp and plain rest-pause are treated as the same thing).

| Syntax | Meaning |
| --- | --- |
| `2xmyo10` | 2 rest-pause sets. Each set: an activation set to failure, then mini-sets to failure with the same load and 15 s rest, until a mini-set gets 1 rep or fewer. Target 10 = activation reps |
| `2xmyo10(r20s)` | rest between mini-sets; `r` on the line stays the rest between rest-pause sets |

- The target is required: `myo` alone is a parse error.
- Double progression looks only at the activation sets: the load goes up when every activation set reaches the target. Mini-sets are recorded but never decide progression.
- The log joins the activation set and its mini-sets with `+`, one value per rest-pause set: `[@50 10+5+3+1,8+4+2+1]`. A `myo` line is never a complex, so `+` is unambiguous.
- For volume, one rest-pause set counts as 3 sets.

### Ladders

`..` makes each set a ladder: rungs done one after another with the same load, the reps changing by one each rung (a down set, a countdown).

| Syntax | Meaning |
| --- | --- |
| `1x10..1` | one ladder: 10, 9, 8 … 1 |
| `2x10..1` | two ladders; `r` on the line is the rest between them |
| `1x20..10` | stop at 10 |
| `1x1..10` | up |
| `1x1..5..1` | pyramid: 1 … 5 … 1 |
| `1x20..2:2` | steps of 2: 20, 18 … 2; the run must land on its end |
| `1x10..1(r20s)` | 20 s rest between rungs |
| `1x10..1(r30..5s)` | rest between rungs from 30 s after the first to 5 s before the last, evenly, rounded to the second |
| `1x10..1 e1min` | each rung starts on the clock |

- No rest between rungs by default: straight on.
- A ladder line takes only ladders: one for every set or one per set (`2x10..1,8..1`). `-` stays rep stages (`3x8-12`).
- Double progression: the load goes up when every rung of every ladder is done; `phold` (or `p0`) keeps it.
- The log has one value per ladder: `[@bw 10..1]` for a full ladder, `[@bw 10..4]` when it stopped at 4, `[@bw 10+9+7]` for rungs that are not a run. The app writes it this way.
- For volume, one ladder counts as 3 sets, however many rungs.

### Rep stages

A rep range is a stage progression: the load stays and the reps climb together, one stage at a time.

| Syntax | Meaning |
| --- | --- |
| `3x2-3` | start at 3x2; when every set makes its reps, next time 3x3; when every set makes 3, +1 jump and back to 3x2 |
| `3x8-12` | the same, in steps of one rep: 3x8, 3x9 ... 3x12, then +1 jump and 3x8 |

- The current stage is not written in the program; it comes from history, the same way the working weight does. A missed stage repeats.
- The log line keeps the range and the brackets hold the reps done: `A. Snatch @60 3x2-3 [@60 3,3,3]`.
- `hold` works as in double progression: the stage stays.
- Under double progression a fixed target (`3x10`) does the job a classic rep range would; ranges always mean stages.

A bare number always means reps. RPE fills whichever slot is open: `@rpe8 3x5` picks the weight, `@80 3xrpe8` picks the reps.

## Modifiers and comments

Modifiers take a short or long keyword, with or without a space.

| Modifier | Forms | Notes |
| --- | --- | --- |
| Rest | `r90`, `r90s`, `r90sec`, `r2min`, `rest 2min`, `r0` | bare number = seconds; `m` is never minutes; missing -> default by precedence (headings, preamble, logged, 120s); not inherited within groups |
| Every | `e1min`, `e90s`, `every 1min`, add `all` for one slot per round | set starts on a clock instead of rest after; inherited |
| Cap | `cap10min` | ends a group after this time; inherited |
| Tempo | `t3010`, `t30X1`, `tempo 3010` | `X`/`x` = explosive |
| Jump | `j2.5`, `jump2.5` | sticky: applies to all later lines of that exercise until changed |
| Progression | `pdouble`, `pdouble(j1)`, `phold`/`p0`, `psaw`, `p2` | name = built-in or preamble progression; number = jumps per progression; lines without `@` never progress |
| Not counted | `nocount`, `count` | training, but not hard sets (shown under All sets); on a line, a program heading, a log date header or a log preamble (every line below it); `count` on a line overrides it; see Not counted |
| No asking | `noask` | the app ticks a set as planned without asking what was done (lines not meant to progress: neck, grip, prehab); on an exercise line, a program `##`/`###` heading or a log date header (every line below it); edit the set by hand if it differs |
| Comment | `// text` | works in program and log files |

## History and jumps

History is the log folder, scanned in full; it supplies working weights, sticky jumps and any query (PRs, lower weights, tags).

Jump resolution, most specific first:

1. `j` on the line
2. `j` on the session or meso heading
3. `jumps` in the preamble
4. sticky value from history (log lines and `!jump`)
5. `jump` in the preamble, if set
6. ask once: "next weight?" -> the answer is logged and the difference becomes the exercise's jump

An asked value is stored in the session log with a comment:

```
A. Curl @17.5 3x10 j2.5 // asked: progressed from 15
```

The parser does not flag program loads below history (deloads are deliberate). The app shows the last result next to each prescription instead, and flags only large jumps above history (roughly +15-20%) as likely typos.

## Progression

Progressions are named rules with arguments, resolved line -> session heading -> meso heading -> preamble; double progression is the default for every `@` line with reps.

**Built-in**

| Name | Rule |
| --- | --- |
| `double` | when every set reaches the target reps, the app asks right after the last set: **increase** (+1 jump next session) or **hold** (same weight) |
| `hold` | never progresses |
| `steps` | fixed sequence of jump changes that repeats, e.g. `steps +1 +1 +1 -3` |

Fixed loads (`@100`), percentages (`@75%`) and RPE loads (`@rpe8`) do not progress on the line; percentages move with the max.

**Preamble definitions** use line-style arguments: `slow: double j1`, `saw: steps +1 +1 +1 -3`. A third level (real logic, e.g. a JS function) is reserved and not designed.

**Steps position** is written into the log (`psaw.3`), so a cycle survives missed sessions and program edits.

**The parser never flags stalls; nothing changes without confirmation.**

A session that looks the same or worse is not evidence of a stall: performance depends on what came earlier in the session, and a technique reset or form cleanup can lower the numbers while the muscle is hit more effectively. Only the lifter can judge that, so the tools report numbers and never label a lift as stalled or suggest a deload or a lower max.

- double: a set that misses the target simply does not trigger the increase prompt.
- Targets are always the current program line's: the logged reps are compared with them, not with the prescription copied into the old log. A raised target (3x8 -> 3x10) keeps the weight until the new target is reached, and hand-written logs that record what was done as the prescription work the same way.
- percentage: missed reps are logged as performed; the training max changes only when edited.
- steps/custom: missing the target keeps the cycle on the current step.
- Deloads are scheduled with a `d` in the meso pattern (`## Base x/x/x/d`) or taken on demand; either way the session header is marked (`# 2026-12-14 A deload meso1.4`) and the `deload` profile (default: half the sets, same weights) is applied at runtime. The program file is never edited.
- `nodeload` keeps full dose: on an exercise line it exempts that line (mobility, stretching, a lift you want to keep pushing), and the line progresses as usual; on a `###` session heading it exempts the whole day, which is then not marked as a deload; on a `##` meso heading, the whole meso. The token is copied into the log like the rest of the line, so history knows the line was not deloaded.
- In a deload log the line carries that day's set count (`3x5` -> `2x5`), so the log means the same if the profile changes later; loads are in the brackets as always.
- A deload never moves progression: loads stay at the last normal session (no increase, no new stage or step), and deload sessions are skipped when the next weights are worked out.

## Program structure

A program is sessions grouped into mesocycles; settings live on heading lines as tokens, and per-microcycle variation lives inline with `/`.

- **Microcycle** = one pass through the rotation (A -> B -> C), not a calendar week.
- **Mesocycle** = a `##` section lasting a set number of micros.
- **Macrocycle** = the whole chain of mesos; `next: file.md` in the preamble chains to another file when one file gets too big.

```
## Accumulation x4 tm85% r90
### A r2min
A. Snatch @70%/+5%*2/60% 5x3

B. Back Squat @75%/80%/85%/65% 3x5

C. Row 1x20min/+2min*2/20min
### B
...
## Intensification x3 tm90%
...
```

### Heading tokens

- The heading name ends at the first token, as on exercise lines.
- `x4` on a meso heading = 4 micros. Without it, the meso lasts as long as its `/` waves, or runs indefinitely if it has none.
- `x/x/x/d` on a meso heading = 4 micros, the 4th a deload; any mix of `x` (normal) and `d` (deload) works. When the last meso ends, it starts again, so a single `## Base x/x/x/d` cycles three normal micros and a deload.
- Every other token is a default for everything below the heading: `r`, `j`, `p`, `tm`, `e`, `nodeload`.
- Settings without a token use `key=value`: `## Peak x2 bw=80`.
- Layering follows the precedence in Settings changes.
- `tm85%` (training max) and `t3010` (tempo) are different tokens; tempo never contains `m`.

### Waves with `/`

- `/` separates values per micro: `@70%/75%/80%/60%`, `3x5/4x3/3x2`.
- A relative value applies to the previous step: `+5%`, `+1`, `+2min`.
- `*N` repeats a step: `@70%/+5%*2/60%` = 70, 75, 80, 60.
- On a % base, `+5%` adds percentage points (70% -> 75%); on a kg base it multiplies (100 -> 105); `+5` adds 5 kg.
- All `/` lists on a line have the same length or a single value.
- A wave whose length differs from the meso's `x` is a parse error.
- Position is stored in the session header: `# 2026-12-08 A meso2.3` = meso 2, micro 3.
- At the end of a wave on a % program, the app may prompt to raise maxes; nothing changes without confirmation.

## Logs

The app writes one file per day (`logs/YYYY-MM-DD.md`), a second session of the day added below the first; those files are the source of truth and can be edited freely.

- Each session is a self-contained block starting with a header, so blocks work equally as separate files or concatenated:

```
# 2026-12-07 A
A. Back Squat @100 3x5
```

- The parser reads every `.md` file in `logs/` and splits on headers.
- `generated/` holds combined logs (see Combined log); the parser never reads it.

Session header format: `# YYYY-MM-DD [HH:MM-HH:MM] [session] [deload] [nocount] [noask] [mesoM.N] [setting tokens] [#tags]`. Only the date is required; a header without a session holds settings changes only. The time range right after the date is when the session ran, written by the app: from the first set done (or timer started) to the last set marked done, e.g. `# 2026-12-18 17:05-18:17 Lower B`; a start alone (`17:05`) is also accepted. Optional in hand-written logs.

### Log line

A log line is the program line copied unchanged, plus any resolved settings (see Resolved settings), with everything entered during the session in `[ ]` at the end.

```
# 2026-12-07 A
A. Back Squat @ 3x10 [@100 10,10,10 hold]

B. Curl @rpe8 3x12 [@15,15,12.5 12,12,12 rpe8,9,9 // grip gave out]

C. Snatch + OHS @80% 5x1+2 [@76 ooo,ooo,oox,ooo,ooo]

D. Back Squat @ 3x10 [Leg Press @140 10,10,9]
```

- Inside `[ ]` the same token syntax applies, minus `Nx`: resolved load, reps per set, RPE, make/miss.
- Counts follow program rules: one value = all sets, N values = one per set; unentered values are left out.
- `-` marks a planned set that was not done: `[@100 5,-,-]` is one set of 5 out of three (a single `5` would mean all three).
- A line is done when at least one set has a value. A bracket with only a load (`[@100]`, as a new log is written for you to fill in) or only sets not done (`[@100 -,-,-]`) is a plan or a skipped line: it adds no history, no volume and no working weight.
- A session counts, and moves the program on, when at least one of its lines is done. A log that was created and never filled in is still a plan, so the same session stays next. A header with no exercise lines (`# 2026-12-07 B`) marks that session as done. The app's **Skip session** writes one, tagged: `# 2026-12-07 B #skipped`; weights stay where they were.
- Make/miss is per rep: `o` made, `x` missed; complexes in complex order.
- Rest-pause sets log as activation + mini-sets: `[@50 10+5+3+1]`.
- Ladders log one value per ladder: `[@bw 10..1,10..6]`.
- Loads are stored resolved (kg), so later max changes never alter history.
- `hold` records a hold decision; a full hit without it means the weight was increased.
- A name before the first token means a substitute: results count for the substitute's history, and the programmed exercise treats the session as skipped.
- `//` inside the brackets is an exercise note.

### Resolved settings

The app writes every default that applied as if the program had written it, so a log means the same thing after the program, its preamble, `!` lines or the app's built-in defaults change.

- Only what the session used: myo mini-set rest only if a myo line was done, a jump only on lines that progressed, `bw=` only when a bodyweight load was resolved without a body-log entry.
- Session-wide values go on the session header as heading tokens; line values go on the line, after the copied program tokens, only when they differ from the header.
- A value already in the program line is not repeated.

```
# 2026-12-11 Full r120s pdouble
A. Leg press @ 1xmyo10(r15s) j10 [@180 12+6+4+2+1]

B. Curl @ 3x10 j2.5 [@15 10,10,10]
```

- Hand-written and legacy logs may leave all of this out; the parser then resolves settings with the normal precedence.

### Not counted

`nocount` marks easy work, such as prehab, planks, band work or warm-ups: it is training, but should not add to your hard-set volume. A `nocount` line:

- is training like any line: it sets the working weight, counts for progression, makes best sets and moves the program on;
- leaves the hard-set volume: its sets are kept apart and show only in the volume page's All sets view, in their own colour.

It means the same wherever it is written; written higher up, it applies to every line below it. `count` on a line keeps that line hard sets anyway, so a mostly easy day needs `nocount` once on its heading and `count` on the few lines that are real work.

| Where | Form | Applies to |
| --- | --- | --- |
| Exercise line | `Plank 3x30s nocount` | that line |
| Program heading | `### Home nocount` | every line of that session (`###`) or meso (`##`) |
| Log date header | `# 2026-12-16 Home nocount` | every line of that session |
| Log preamble | `nocount: true` | every session in the file |
| Exercise line | `Gripper @70 4x10 count` | that line, even under a `nocount` heading or header |

The app writes a program heading's `nocount` (and `noask`) on the log's date header, so the log means the same without the program. Two sessions on one day are two blocks, each with its own header (see Logs), so a `nocount` header marks only its own session.

A line without a result is shorthand for "start at this weight": `Bench press @80 nocount` makes the next `Bench press @` session start at 80 kg without going up. Give a result when you know what you did, and progression treats it like any session: `Bench press @80 3x8 nocount [@80 8,8,8]` with a double progression of 3x8 starts the next session one jump higher. A session moves a program on only when its header names one of the program's sessions, so a header with only a date (`# 2026-01-04`) feeds weights without moving anything.

A starting-weights file, written by hand:

```
---
nocount: true
---
// Starting weights for Upper Lower, from my last block in another app.
# 2026-01-04

Bench press @80 3x8 [@80 8,8,8]

Back squat @100

Romanian deadlift @90 3x10 [@90 10,10,9]

Lateral raise @8 #side-delts
```

- Put it in `logs/` under any name (`logs/2026-01-04-start.md`). The date only orders it: date it before the first session it should feed.
- Working weights come from kg loads; a bodyweight line (`Pull-up @bw+10`) is kept in history but does not set a weight for `Pull-up @`.
- `nocount: true` makes every line `nocount`: lines without a result are "start here", and lines with one are history that adds no hard sets.
- Add `#tags` if the exercise is not in any program yet; they stay with the exercise (see Tags).
- Leave the session name off the header, so no program moves on.
- Not the same as `ignore: true`: an ignored file is never read at all (no weights, no history), while this one sets the starting point.

### Combined log

A combined log puts every session between two dates into one file, to read a whole block at once or to send it to someone. The app, the Obsidian plugin and the command line tool (`trening combined`) all make it.

- It is written to `generated/log-FROM-to-TO.md`, for example `generated/log-2026-01-05-to-2026-02-27.md`. Making the same range again replaces the file.
- Nothing reads `generated/`, so a combined log never counts twice. Edit the files in `logs/`, not the combined log.
- Sessions are copied as written, oldest first. A file-wide `nocount: true` is added to each of its session headers, so the copy still means the same.
- On top is the state at the end of the range: the number of sessions, the next session of each program used, maxes and jumps in force, and the last weight and reps of every exercise in the range.

```
// generated on 2026-12-13 from logs/ -- edits here are lost when it is made again

# Combined log 2026-01-05 to 2026-01-13

- Sessions: 6 (Upper Lower Example)
- Next session:
  - Upper Lower Example: Lower B (meso 1, micro 1)
- Maxes:
  - Back squat @140
- Last weights:
  - Back squat @110 7,7,7 (2026-01-12)
  - Bench press @85 6,6,6 (2026-01-13)

---

# 2026-01-05 Lower A r120s pdouble
A. Back squat @ 3x5-8 r3min #quads #glutes [@110 6,6,6]
...
```

**Suggested ranges.** The tools offer each stretch of training on one program as a range:

- A session belongs to a program when its name is a session of that program and at least one of its exercises is in it. If several programs match, the one sharing the most exercises wins.
- Sessions that match no program file are grouped by session name (for example `legacy`).
- A new stretch starts when the program changes or after a gap of more than 28 days.
- Settings-only blocks and sessions without a name neither start nor break a stretch.

## Settings changes

Settings that carry across programs (maxes, training maxes, aliases, jumps) are `!` lines in the logs; the current state is all of them read in date order.

```
# 2026-12-08
!max Back Squat @140
!max Snatch @95 tm100%
!alias Back Squat = sq, squat

# 2026-12-10 A
!max Back Squat @145
A. Back Squat @ 3x8 [@110 8,8,8]
```

- A block with a date and no session name holds changes outside training, such as initial setup.
- Keys: `!all`, `!max Name @load [tmN%]`, `!tm Name N%`, `!alias Name = a, b`, `!jump Name jN`, `!tags Name #a #b`, and the fallback settings `!unit`, `!rest`, `!tm N%`, `!progression`.
- A change applies from its session on. The app writes `!` lines when you confirm a prompt (raise max, lower training max, new jump); you can also write them by hand.
- A value present sets; no value resets: `!tm Snatch` resets the training max for Snatch, `!max Snatch` removes that max, `!alias Back Squat` clears its aliases, `!tags Pullup` clears its muscle tags.
- A bare `!` resets every setting that has a hard-coded value; maxes, aliases, jumps and muscle tags are only reset by name.
- `!all` resets everything logged: every max, training max, jump, alias, muscle tag and fallback setting, as if no `!` line came before it. Aliases and maxes written in a program stay, since the program sets them. Use it to start over, then set the new values below it.
- Aliases match names (so `Squat` counts as Back Squat history) and act as max shortcuts (`@70%sq`). They are usually written in the program's `maxes` (`- Back Squat @140 sq squat`); `!alias` in a log is for aliases with spaces or for a lift with no max. Either way they apply to every program and all history.
- The `@` in `!max` and the `j` in `!jump` may be left out (`!max Back Squat 140`), as older logs do.
- Hard-coded fallbacks: kg, rest 120s, training max 90%, double progression, rotation in file order.

**Precedence:** line -> session heading -> meso heading -> program preamble -> logged `!` changes -> hard-coded fallbacks.

The current state (maxes, jumps, working weights, program position) can be read at the top of a combined log; change it only with `!` lines.

## Tags

Tags are Obsidian-style `#word` tokens; where a tag is written decides what it describes.

| Place | Meaning | Example |
| --- | --- | --- |
| Session header (log) | state of the whole session | `# 2026-12-08 A #sleep-bad #fasted` |
| Inside `[ ]` (log) | state of that exercise that day | `[@100 10,9,8 #pain/knee]` |
| Program line (optional) | primary muscle groups, for volume counting | `C. DB Row @ 3x10 #back` |

- A tag ends at whitespace; case does not matter; `-` and `_` are allowed.
- Nested tags use `/` (`#pain/knee`); filtering on `#pain` finds all of them. A token starting with `#` is always a tag, so this never clashes with waves.
- `#` followed by a space is a markdown heading, never a tag.
- Volume counting: each muscle tag gets one full set per completed set, no fractions; a rest-pause (`myo`) set or a ladder counts as 3. Tag only primary movers.
- Program-line tags are copied into every log line, like the rest of the prescription. They are sticky: once an exercise has muscle tags, later lines without tags reuse the latest ones from the logs. Writing new tags replaces the old set; #none clears it. `!tags Name #a #b` sets them without a log line, for exercises outside any program (e.g. legacy logs); `!tags Name #none` marks an exercise as counting toward no muscle, such as technique or weightlifting work. Only tags outside \[ \] count as muscle tags, so state tags like #pain/knee never become sticky.
- Untagged programs simply have no volume view.
- Tags on individual sets are not supported.

## Body measurements log

Body measurements live in `body/`, one file per year (`body/bw-2026.md`), one line per day: `MMDD` followed by values in column order.

```
# bw waist arm chest
1208 80.4 88 36.5
1215 80.0 87.5 - 101
```

- Decimals use `.` everywhere, in this file and in all program and log lines; a comma always means a list.
- The header line is optional; without it the columns are `bw waist`.
- A new header line partway through the file applies from there on.
- A value missing at the end is left off; one missing in the middle is written `-`.
- Several entries on one day: the last one wins.
- `@bw` uses the latest `bw` on or before the session date, then the preamble `bw`; with neither, the weight is entered on the day.

| Column | Unit |
| --- | --- |
| `bw` | preamble unit (kg) |
| `waist`, `hips`, `chest`, `neck` | cm |
| `arm`, `thigh`, `calf` | cm, one side; `armL`/`armR` for both |
| `rhr` | resting heart rate, bpm |
| `sleep` | hours |
| any other word | custom number, no unit |

## Design decisions

Choices that shape the syntax, and the reasons where they are not obvious:

- Stage progressions are rep ranges (`3x2-3`), see Rep stages.
- Deloads have a default profile and are scheduled with `x/x/x/d` meso patterns.
- Percentage and deload loads round to 2.5 kg unless the preamble sets `round`.
- Old training typed in from another source uses the session name `legacy` (a header with only a date holds settings), and each line writes what was done as its prescription, e.g. `Bs @110 3x6 [@110 6]`.
- Per-side work is not marked; a comment is enough when it matters (`2x30s // per side`).
- Uneven weight steps (cable stacks) need no syntax: the weight is entered by hand or when the app asks for the next weight.
