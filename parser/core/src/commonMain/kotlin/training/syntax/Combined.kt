package training.syntax

// The combined log (spec: Combined log): every session between two dates in one file, copied
// as written, with the state at the end of the range on top. Program runs suggest ranges.

/**
 * A stretch of logged sessions that belong together: the same program (or, for sessions that match
 * no program file, the same session name), with no break longer than [RUN_GAP_DAYS].
 * [program] is the program's name, or null when the run was grouped by session name only.
 */
data class ProgramRun(val label: String, val program: String?, val from: Day, val to: Day, val sessions: Int)

/** A gap longer than this between two sessions of a run starts a new run. */
const val RUN_GAP_DAYS = 28

/**
 * The program a logged session was most likely run from: its session name must be a session of the
 * program, and at least one of its exercises must be in it. The program sharing the most exercises wins.
 */
fun programOf(ws: Workspace, s: Session): Program? {
    val name = s.name?.lowercase() ?: return null
    val logged = s.exercises.map { ws.key(it.result?.substitute ?: it.name) }.toSet()
    return ws.programs.mapNotNull { p ->
        val r = Resolver(ws, p)
        val names = p.mesos.flatMap { m -> m.sessions.map { it.name } + r.rotation(m) }.map { it.lowercase() }
        if (name !in names) return@mapNotNull null
        val planned = p.mesos.flatMap { it.sessions }.flatMap { it.exercises }
            .flatMap { listOf(it) + it.alternatives }.map { ws.key(it.name) }.toSet()
        val shared = logged.count { it in planned }
        if (logged.isNotEmpty() && shared == 0) null else p to shared
    }.maxByOrNull { it.second }?.first
}

/** Runs of training, oldest first. Settings-only blocks, `nocount` sessions and logs never filled in neither start nor break a run. */
fun programRuns(ws: Workspace): List<ProgramRun> {
    val runs = mutableListOf<ProgramRun>()
    for (s in ws.sessions) {
        if (s.name == null || s.settings.noCount || s.exercises.isEmpty() || !trained(s)) continue
        val p = programOf(ws, s)
        val label = p?.name ?: s.name
        val last = runs.lastOrNull()
        if (last != null && last.label == label && last.program == p?.name && s.date.epochDay - last.to.epochDay <= RUN_GAP_DAYS) {
            runs[runs.size - 1] = last.copy(to = s.date, sessions = last.sessions + 1)
        } else {
            runs += ProgramRun(label, p?.name, s.date, s.date, 1)
        }
    }
    return runs
}

/** Where the combined log for a range is written, relative to the data folder. */
fun combinedLogPath(from: Day, to: Day) = "generated/log-$from-to-$to.md"

/**
 * Every session from [from] to [to] (inclusive), copied from the log files as written, oldest first,
 * under a summary of the state at the end of the range. [files] are the same path -> text pairs the
 * workspace was loaded from. Ignored files and folders are left out, as everywhere else.
 */
fun combinedLog(ws: Workspace, files: Map<String, String>, from: Day, to: Day, today: Day): String {
    val sessions = ws.sessions.filter { it.date in from..to }
    val out = StringBuilder()
    out.append("// generated on $today from logs/ -- edits here are lost when it is made again\n\n")
    out.append("# Combined log $from to $to\n\n")
    val trainedSessions = sessions.filter { it.name != null && !it.settings.noCount && trained(it) }
    val programs = trainedSessions.mapNotNull { programOf(ws, it)?.name }.distinct()
    out.append("- Sessions: ${trainedSessions.size}")
    if (programs.isNotEmpty()) out.append(" (${programs.joinToString(", ")})")
    out.append("\n")
    state(ws, sessions, to).forEach { out.append(it).append('\n') }
    out.append("\n---\n")

    val text = files.mapValues { (_, t) -> t.replace("\r\n", "\n").split('\n') }
    val starts = ws.sessions.groupBy { it.file }.mapValues { (_, ss) -> ss.map { it.line }.sorted() }
    for (s in sessions) {
        val lines = text[s.file] ?: continue
        val next = starts[s.file]!!.firstOrNull { it > s.line } ?: (lines.size + 1)
        val block = lines.subList(s.line - 1, next - 1).toMutableList()
        while (block.isNotEmpty() && block.last().isBlank()) block.removeAt(block.size - 1)
        // A file-wide `nocount: true` preamble is not copied, so the header carries it.
        if (s.settings.noCount && block.isNotEmpty() && !Regex("""(^|\s)nocount(\s|$)""").containsMatchIn(block[0])) {
            block[0] = block[0].trimEnd() + " nocount"
        }
        out.append('\n').append(block.joinToString("\n")).append('\n')
    }
    return out.toString()
}

/** The summary lines: next session of each program, maxes and jumps in force, last weight of each exercise. */
private fun state(ws: Workspace, sessions: List<Session>, to: Day): List<String> {
    val lines = mutableListOf<String>()
    val logged = LoggedSettings(ws, to)

    val used = ws.programs.filter { p -> sessions.any { programOf(ws, it) == p } }
    val next = used.map { p ->
        val r = Resolver(ws, p)
        val (pos, _) = r.nextPosition(to)
        val where = if (r.recordsPosition) " (meso ${pos.meso}, micro ${pos.micro})" else ""
        "  - ${p.name}: ${pos.session}$where"
    }
    if (next.isNotEmpty()) { lines += "- Next session:"; lines += next }

    val maxes = linkedMapOf<String, String>()
    for (p in used) for (m in p.preamble.list("maxes").mapNotNull { parseMaxEntry(it) }) {
        maxes[ws.key(m.name)] = "${m.name} @${fmtNum(m.load)}" + (m.tm?.let { " tm${fmtNum(it)}%" } ?: "")
    }
    val written = buildMap<String, String> {
        for (p in ws.programs) for (m in p.mesos) for (ps in m.sessions) for (ex in ps.exercises) getOrPut(ws.key(ex.name)) { ws.canonical(ex.name) }
        for (ls in ws.sessions) for (ex in ls.exercises) getOrPut(ws.key(ex.name)) { ws.canonical(ex.name) }
    }
    fun nameOf(k: String, shown: Map<String, String>) =
        shown[k]?.substringBefore(" @")?.substringBeforeLast(" j") ?: written[k] ?: logged.names[k] ?: ws.canonical(k)
    // a program's own max wins over a logged one, as in the resolver
    val fromPrograms = maxes.keys.toSet()
    for ((k, v) in logged.maxes) if (k !in fromPrograms) maxes[k] = "${nameOf(k, maxes)} @${fmtNum(v.first)}" + (v.second?.let { " tm${fmtNum(it)}%" } ?: "")
    // training max as the resolver picks it: the program's, else the logged max's own, else `!tm Name`
    for ((k, shown) in maxes.toList()) {
        if (Regex(""" tm[\d.]+%$""").containsMatchIn(shown)) continue
        (logged.maxes[k]?.second ?: logged.liftTm[k])?.let { maxes[k] = "$shown tm${fmtNum(it)}%" }
    }
    if (maxes.isNotEmpty()) { lines += "- Maxes:"; maxes.values.forEach { lines += "  - $it" } }

    val jumps = linkedMapOf<String, String>()
    for (p in used) for ((n, j) in p.preamble.list("jumps").mapNotNull { parseJumpEntry(it) }) jumps[ws.key(n)] = "$n j${fmtNum(j)}"
    val jumpsFromPrograms = jumps.keys.toSet()
    for ((k, j) in logged.jumps) if (k !in jumpsFromPrograms) jumps[k] = "${nameOf(k, jumps)} j${fmtNum(j)}"
    if (jumps.isNotEmpty()) { lines += "- Jumps:"; jumps.values.forEach { lines += "  - $it" } }

    val names = sessions.flatMap { s -> s.exercises.map { ws.canonical(it.result?.substitute ?: it.name) } }.distinctBy { it.lowercase() }
    val last = names.mapNotNull { n ->
        val row = history(ws, n).lastOrNull { it.date <= to && it.line.result?.loads?.isNotEmpty() == true } ?: return@mapNotNull null
        val r = row.line.result!!.copy(substitute = null, rpe = emptyList(), hold = false, position = null, tags = emptyList(), note = null)
        "  - $n ${renderResult(r).removeSurrounding("[", "]")} (${row.date})"
    }
    if (last.isNotEmpty()) { lines += "- Last weights:"; lines += last }
    return lines
}
