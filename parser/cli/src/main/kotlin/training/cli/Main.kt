package training.cli

import training.syntax.*
import java.io.File
import kotlin.system.exitProcess

private const val USAGE = """usage: trening [--dir DIR] COMMAND

DIR is the data folder (logs/, programs/, body/); default: current folder.

commands:
  check                 parse every file and list errors and warnings
  volume [WEEKS]        working sets per muscle tag, last WEEKS weeks (default 8)
  history EXERCISE      every logged session of one exercise, with best set and estimated 1RM
  next [options]        the next session of a program: loads, sets, stages, rest
      --program NAME    program name or file (default: the only one, or the one last logged)
      --date YYYY-MM-DD date of the session (default: today)
      --deload          make it a deload (default: as the meso pattern says)
      --no-deload       skip a scheduled deload
      --log             also print a log block to fill in
  runs                  stretches of training that belong to one program, numbered
  combined [options]    every session in a date range in one file, with the state at the end on top
      --from YYYY-MM-DD first day (default: first logged day)
      --to YYYY-MM-DD   last day (default: last logged day)
      --run N           the range of run N from `runs`
      --write           write it to generated/log-FROM-to-TO.md instead of printing it
  exercises [options]   one note per exercise: what is in force now (program line, next load, jump, max, tags)
                        and its history; lists them unless --write
      --program NAME    program for the "Now" part (default: the one last trained)
      --write           write them to exercises/Name.md, replacing the notes made before
      --show NAME       print the note of one exercise
"""

fun readDir(dir: File): Map<String, String> = buildMap {
        dir.resolve("logs").walkTopDown().onEnter { !it.name.equals(IGNORE_FOLDER, ignoreCase = true) }.filter { it.isFile }.forEach { put("logs/" + it.relativeTo(dir.resolve("logs")).invariantSeparatorsPath, it.readText()) }
        dir.resolve("programs").walkTopDown().onEnter { !it.name.equals(IGNORE_FOLDER, ignoreCase = true) }.filter { it.isFile }.forEach { put("programs/" + it.relativeTo(dir.resolve("programs")).invariantSeparatorsPath, it.readText()) }
        dir.resolve("body").listFiles { f -> f.isFile && f.name.matches(Regex("""bw-\d{4}\.md""")) }?.forEach { put("body/" + it.name, it.readText()) }
}

fun loadDir(dir: File): Workspace = Workspace.load(readDir(dir))

fun main(argv: Array<String>) {
    val args = argv.toMutableList()
    var dir = File(".")
    val di = args.indexOf("--dir")
    if (di >= 0) {
        dir = File(args.getOrNull(di + 1) ?: run { System.err.print(USAGE); exitProcess(2) })
        args.removeAt(di); args.removeAt(di)
    }
    if (args.isEmpty() || args[0] in setOf("-h", "--help", "help")) { print(USAGE); return }
    if (!dir.resolve("logs").isDirectory) { System.err.println("no logs/ folder in ${dir.absolutePath}"); exitProcess(2) }
    val files = readDir(dir)
    val ws = Workspace.load(files)
    when (args[0]) {
        "check" -> exitProcess(check(ws))
        "volume" -> volume(ws, args.getOrNull(1)?.toIntOrNull() ?: 8)
        "history" -> {
            if (args.size < 2) { System.err.print(USAGE); exitProcess(2) }
            printHistory(ws, args.drop(1).joinToString(" "))
        }
        "next" -> printNext(ws, args.drop(1))
        "runs" -> programRuns(ws).forEachIndexed { i, r ->
            println("${i + 1}. ${r.label}: ${r.from} to ${r.to}, ${r.sessions} session${if (r.sessions == 1) "" else "s"}" + if (r.program == null) " (no program file)" else "")
        }
        "combined" -> combined(dir, ws, files, args.drop(1))
        "exercises" -> exercises(dir, ws, args.drop(1))
        else -> { System.err.print(USAGE); exitProcess(2) }
    }
}

private fun opt(args: List<String>, name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }

private fun pickProgram(ws: Workspace, wanted: String?): Program? {
    if (wanted != null) return ws.programs.firstOrNull { it.name.equals(wanted, true) || it.file.endsWith(wanted) || it.file.endsWith("$wanted.md") }
    if (ws.programs.size <= 1) return ws.programs.firstOrNull()
    val lastName = ws.sessions.lastOrNull { s -> s.name != null && ws.programs.any { p -> p.mesos.any { m -> m.sessions.any { it.name.equals(s.name, true) } } } }?.name
    return ws.programs.firstOrNull { p -> p.mesos.any { m -> m.sessions.any { it.name.equals(lastName, true) } } } ?: ws.programs.first()
}

private fun printNext(ws: Workspace, args: List<String>) {
    val program = pickProgram(ws, opt(args, "--program")) ?: run { System.err.println("no program found"); exitProcess(2) }
    val date = opt(args, "--date")?.let { Day.parse(it) ?: run { System.err.println("bad date"); exitProcess(2) } }
        ?: java.time.LocalDate.now().let { Day(it.year, it.monthValue, it.dayOfMonth) }
    val deload = if ("--deload" in args) true else if ("--no-deload" in args) false else null
    val next = Resolver(ws, program).next(date, deload = deload)
    val pos = next.position
    println("${program.name}: ${pos.session} (meso ${pos.meso}, micro ${pos.micro}) on $date" + if (next.deload) " — DELOAD" else "")
    next.notes.forEach { println("  note: $it") }
    println()
    for (p in next.lines) {
        val load = when (val l = p.load) {
            is ResolvedLoad.Value -> "@" + l.kg.joinToString(",") { fmtNum(it) } + "  (${l.how})"
            is ResolvedLoad.Choose -> "@?  (${l.why})"
            null -> ""
        }
        val sets = setsText(p.sets)
        val group = p.source.group?.let { "$it. " } ?: ""
        val extra = buildList {
            val every = p.source.settings.every
            add(if (every != null) "every ${fmtDuration(every)}" else "rest ${fmtDuration(p.rest)}")
            p.source.settings.cap?.let { add("cap ${fmtDuration(it)}") }
            p.miniRest?.let { add("mini-sets ${fmtDuration(it)}") }
            p.stage?.let { add("stage $it") }
            p.stepPosition?.let { add("step $it") }
        }.joinToString(", ")
        println("$group${p.name}  $sets  $load".trimEnd())
        println("    $extra" + (p.last?.let { "; last ${it.date}: ${it.line.result?.let(::renderResult) ?: ""}" + if (it.counted) "" else " (start here)" } ?: ""))
        if (p.alternatives.isNotEmpty()) println("    or: " + p.alternatives.joinToString(" | ") { a -> a.name + ((a.load as? ResolvedLoad.Value)?.let { " @" + fmtNum(it.kg.first()) } ?: "") })
        p.notes.forEach { println("    note: $it") }
    }
    if ("--log" in args) {
        println("\n--- log ---")
        print(renderSession(next, next.lines.map { templateResult(it) }))
    }
}

private fun check(ws: Workspace): Int {
    ws.diagnostics.forEach { println(it) }
    val errors = ws.diagnostics.count { it.severity == Severity.ERROR }
    val lines = ws.sessions.sumOf { it.exercises.size }
    val progLines = ws.programs.sumOf { p -> p.mesos.sumOf { m -> m.sessions.sumOf { it.exercises.size } } }
    println(
        "${ws.sessions.size} sessions ($lines exercise lines), ${ws.programs.size} programs ($progLines lines), " +
            "${ws.body.size} body entries; $errors errors, ${ws.diagnostics.size - errors} warnings"
    )
    return if (errors > 0) 1 else 0
}

private fun volume(ws: Workspace, weeks: Int) {
    val rows = weeklyVolume(ws).takeLast(weeks)
    if (rows.isEmpty()) { println("no logged sets"); return }
    val muscles = rows.flatMap { it.sets.keys }.toSortedSet().toList()
    val w = (muscles.maxOfOrNull { it.length } ?: 6).coerceAtLeast(9)
    println("week of".padEnd(w) + rows.joinToString("") { it.week.toString().substring(5).padStart(7) })
    for (m in muscles) println(m.padEnd(w) + rows.joinToString("") { (it.sets[m]?.toString() ?: "·").padStart(7) })
    println("untagged".padEnd(w) + rows.joinToString("") { it.untagged.values.sum().toString().padStart(7) })
    println("\nA myo set counts as 3. Tags come from log lines and !tags, else from the same exercise in programs/.")
    val untagged = rows.flatMap { it.untagged.entries }.groupBy({ it.key }, { it.value }).mapValues { it.value.sum() }
    if (untagged.isNotEmpty()) {
        println("Untagged in these weeks: " + untagged.entries.sortedByDescending { it.value }.joinToString(", ") { "${it.key} ${it.value}" })
    }
}

private fun fmt(d: Double) = if (d == d.toLong().toDouble()) d.toLong().toString() else "%.1f".format(d)

private fun printHistory(ws: Workspace, name: String) {
    val rows = history(ws, name)
    if (rows.isEmpty()) { println("no logged sessions for ${ws.canonical(name)}"); return }
    println("${ws.canonical(name)}: ${rows.size} sessions")
    for (r in rows) {
        val best = r.best?.let { "${fmt(it.load)} x ${it.reps}".padEnd(12) + "e1RM ${fmt(it.e1rm)}" } ?: if (r.counted) "" else "start here"
        val logged = r.line.result?.let { renderResult(it) } ?: ""
        println("${r.date}  ${best.padEnd(24)}  $logged")
    }
}

private fun combined(dir: File, ws: Workspace, files: Map<String, String>, args: List<String>) {
    fun day(s: String?) = s?.let { Day.parse(it) ?: run { System.err.println("not a date: $it"); exitProcess(2) } }
    if (ws.sessions.isEmpty()) { System.err.println("no logged sessions"); exitProcess(1) }
    val run = opt(args, "--run")?.let { n ->
        programRuns(ws).getOrNull((n.toIntOrNull() ?: 0) - 1) ?: run { System.err.println("no run $n; see `trening runs`"); exitProcess(2) }
    }
    val from = day(opt(args, "--from")) ?: run?.from ?: ws.sessions.first().date
    val to = day(opt(args, "--to")) ?: run?.to ?: ws.sessions.last().date
    if (to < from) { System.err.println("--to is before --from"); exitProcess(2) }
    val today = java.time.LocalDate.now().let { Day(it.year, it.monthValue, it.dayOfMonth) }
    val text = combinedLog(ws, files, from, to, today)
    if ("--write" in args) {
        val f = dir.resolve(combinedLogPath(from, to))
        f.parentFile.mkdirs()
        f.writeText(text)
        println("wrote ${f.path}")
    } else print(text)
}

private fun exercises(dir: File, ws: Workspace, args: List<String>) {
    val program = opt(args, "--program")?.let { pickProgram(ws, it) ?: run { System.err.println("no program ${opt(args, "--program")}"); exitProcess(2) } }
    val today = java.time.LocalDate.now().let { Day(it.year, it.monthValue, it.dayOfMonth) }
    val notes = exerciseNotes(ws, today, program)
    opt(args, "--show")?.let { want ->
        val path = "$EXERCISES_FOLDER/" + exerciseFileName(ws.canonical(want))
        print(notes.entries.firstOrNull { it.key.equals(path, ignoreCase = true) }?.value ?: run { System.err.println("no note for $want"); exitProcess(1) })
        return
    }
    if ("--write" !in args) { notes.keys.forEach { println(it) }; println("${notes.size} exercises; add --write to write them"); return }
    val folder = dir.resolve(EXERCISES_FOLDER)
    folder.mkdirs()
    var removed = 0
    // only notes this command wrote are replaced or removed; any other file in the folder is left alone
    folder.listFiles { f -> f.isFile && f.name.endsWith(".md") }?.forEach { f ->
        if ("$EXERCISES_FOLDER/${f.name}" !in notes && isExerciseNote(f.readText())) { f.delete(); removed++ }
    }
    var skipped = 0
    for ((path, text) in notes) {
        val f = dir.resolve(path)
        if (f.exists() && !isExerciseNote(f.readText())) { System.err.println("kept ${f.path}: not a generated note"); skipped++; continue }
        if (!f.exists() || f.readText() != text) f.writeText(text)
    }
    println("wrote ${notes.size - skipped} notes to ${folder.path}" + (if (removed > 0) ", removed $removed old" else ""))
}
