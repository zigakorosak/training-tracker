package training.syntax

// Small pieces of state the app shows and changes: maxes in force, bodyweight lines, settings blocks.
// Changes are always new lines in the files (spec: Settings changes, Body measurements log).

/**
 * A max as a program uses it. [fromProgram] is true when the program's `maxes` sets it: that value wins
 * over logged `!max` lines for this program, so it is changed in the program file. [max] is null for a
 * lift the program loads by percentage that has no max yet.
 */
data class MaxInfo(val name: String, val max: Double?, val tm: Double?, val fromProgram: Boolean)

/** Maxes for [program] on [date]: its own, then logged ones, then lifts its percentage lines need. */
fun maxesFor(ws: Workspace, program: Program, date: Day): List<MaxInfo> {
    val logged = LoggedSettings(ws, date)
    val out = linkedMapOf<String, MaxInfo>()
    for (m in program.preamble.list("maxes").mapNotNull { parseMaxEntry(it) }) {
        val k = ws.key(m.name)
        // as the resolver: the program's tm, else the logged max's own, else `!tm Name`
        out[k] = MaxInfo(m.name, m.load, m.tm ?: logged.maxes[k]?.second ?: logged.liftTm[k], true)
    }
    val needed = program.mesos.flatMap { it.sessions }.flatMap { it.exercises }.flatMap { listOf(it) + it.alternatives }
        .mapNotNull { ex -> (ex.load as? Load.Percent)?.let { ws.canonical(it.alias ?: ex.name) } ?: ex.load.let { l ->
            (l as? Load.Wave)?.let { ws.canonical(ex.name) }?.takeIf { _ -> l.steps.any { it.contains('%') } }
        } }
    for (name in needed) {
        val k = ws.key(name)
        if (k in out) continue
        val v = logged.maxes[k]
        out[k] = MaxInfo(name, v?.first, v?.second ?: logged.liftTm[k], false)
    }
    for ((k, v) in logged.maxes) if (k !in out) out[k] = MaxInfo(logged.names[k] ?: ws.canonical(k), v.first, v.second ?: logged.liftTm[k], false)
    return out.values.toList()
}

/** A settings-only block (`# date` then `!` lines) to add to a log file. */
fun settingsBlock(date: Day, lines: List<String>): String = "# $date\n" + lines.joinToString("\n") + "\n"

/**
 * The body log [text] (null: no file yet) with a bodyweight for [date] added at the end, in the `bw`
 * column of the header in force there (columns before it get `-`). Without a header the columns are `bw waist`.
 */
fun addBodyweight(text: String?, date: Day, bw: Double): String {
    val columns = text?.replace("\r\n", "\n")?.split('\n')?.map { it.trim() }?.lastOrNull { it.startsWith("# ") }
        ?.substring(2)?.trim()?.split(Regex("""\s+"""))?.map { it.lowercase() } ?: listOf("bw", "waist")
    var col = columns.indexOf("bw")
    // no bw column: a new header keeps the old columns and adds bw, so later lines still read the same
    val header = if (col < 0) { col = columns.size; "# " + (columns + "bw").joinToString(" ") + "\n" } else ""
    val mmdd = date.month.toString().padStart(2, '0') + date.day.toString().padStart(2, '0')
    val line = (listOf(mmdd) + List(col) { "-" } + fmtNum(bw)).joinToString(" ")
    val base = text?.trimEnd()?.let { if (it.isEmpty()) "" else it + "\n" } ?: ""
    return base + header + line + "\n"
}

/**
 * True when [n] is the last session of its meso and the meso loads by percentage: the end of a wave,
 * when it is natural to look at the maxes. Nothing changes unless the lifter changes it.
 */
fun endsWave(r: Resolver, n: NextSession): Boolean {
    val meso = n.program.mesos.getOrNull(n.position.meso - 1) ?: return false
    val len = r.microsOf(meso) ?: return false
    val last = r.rotation(meso).lastOrNull() ?: return false
    val percent = meso.sessions.flatMap { it.exercises }.any { ex ->
        ex.load is Load.Percent || (ex.load as? Load.Wave)?.steps?.any { '%' in it } == true
    }
    return percent && n.position.micro == len && n.position.session.equals(last, ignoreCase = true)
}

/** The program a finished one continues with (`next:` in its preamble), if that file is there. */
fun nextProgram(ws: Workspace, program: Program): Program? {
    val want = (program.preamble["next"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return ws.programs.firstOrNull {
        it !== program && (it.file.endsWith("/$want") || it.file.endsWith("/$want.md") || it.name.equals(want, ignoreCase = true))
    }
}
