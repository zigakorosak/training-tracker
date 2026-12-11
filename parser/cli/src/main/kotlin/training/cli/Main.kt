package training.cli

import training.syntax.*
import java.io.File
import kotlin.system.exitProcess

private const val USAGE = """usage: trening [--dir DIR] COMMAND

DIR is the data folder (logs/, programs/, bw-YYYY.md); default: current folder.

commands:
  check                 parse every file and list errors and warnings
  volume [WEEKS]        hard sets per muscle tag, last WEEKS weeks (default 8)
  history EXERCISE      every logged session of one exercise, with best set and estimated 1RM
"""

fun loadDir(dir: File): Workspace {
    val files = buildMap {
        dir.resolve("logs").walkTopDown().filter { it.isFile }.forEach { put("logs/" + it.relativeTo(dir.resolve("logs")).invariantSeparatorsPath, it.readText()) }
        dir.resolve("programs").walkTopDown().filter { it.isFile }.forEach { put("programs/" + it.relativeTo(dir.resolve("programs")).invariantSeparatorsPath, it.readText()) }
        dir.listFiles { f -> f.isFile && f.name.matches(Regex("""bw-\d{4}\.md""")) }?.forEach { put(it.name, it.readText()) }
    }
    return Workspace.load(files)
}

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
    val ws = loadDir(dir)
    when (args[0]) {
        "check" -> exitProcess(check(ws))
        "volume" -> volume(ws, args.getOrNull(1)?.toIntOrNull() ?: 8)
        "history" -> {
            if (args.size < 2) { System.err.print(USAGE); exitProcess(2) }
            printHistory(ws, args.drop(1).joinToString(" "))
        }
        else -> { System.err.print(USAGE); exitProcess(2) }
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
        val best = r.best?.let { "${fmt(it.load)} x ${it.reps}".padEnd(12) + "e1RM ${fmt(it.e1rm)}" } ?: ""
        val logged = r.line.raw.substringAfter('[', "").substringBefore(']')
        println("${r.date}  ${best.padEnd(24)}  [$logged]")
    }
}
