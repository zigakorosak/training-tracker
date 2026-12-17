package training.syntax

// Exercise notes: one generated file per exercise (`exercises/Name.md`) with what is in force for it
// now (program line, next prescription, jump, max, tags) and its whole logged history. They are made
// from logs/ and programs/ on request, never read back, so editing one changes nothing.

/** Folder the exercise notes are written to, relative to the data folder. */
const val EXERCISES_FOLDER = "exercises"

/** Preamble key that marks a file as a generated exercise note, so stale ones can be removed safely. */
const val EXERCISE_NOTE_MARK = "generated: trening exercises"

/** True when [text] is an exercise note this generator wrote (and may overwrite or delete). */
fun isExerciseNote(text: String) = text.replace("\r\n", "\n").split('\n').take(12).any { it.trim() == EXERCISE_NOTE_MARK }

/** File name for an exercise: characters Obsidian or the file system refuse become `-`. */
fun exerciseFileName(name: String) = name.replace(Regex("""[\\/:*?"<>|#^\[\]]"""), "-").trim().trimEnd('.') + ".md"

/**
 * Tags in force per exercise key at the end of the logs, as volume counts them: the latest tags on a log line
 * or `!tags`, else the tags of the same exercise in a program file. An empty list means `#none`.
 */
fun exerciseTags(ws: Workspace): Map<String, List<String>> {
    val out = programTags(ws).toMutableMap()
    val sticky = mutableMapOf<String, List<String>>()
    for (s in ws.sessions) for (entry in s.entries) {
        if ((entry as? Entry.Setting)?.setting?.key == "all") sticky.clear()
        (entry as? Entry.Setting)?.setting?.tags()?.let { (name, tags) ->
            val k = ws.key(name)
            if (tags.isEmpty()) sticky.remove(k) else sticky[k] = if (tags == listOf("none")) emptyList() else tags
        }
        val ex = (entry as? Entry.Exercise)?.ex ?: continue
        if (ex.tags.isNotEmpty() && ex.result?.substitute == null) sticky[ws.key(ex.name)] = if (ex.tags == listOf("none")) emptyList() else ex.tags
    }
    out.putAll(sticky)
    return out
}

/**
 * The exercise notes for [ws] on [today]: file path (`exercises/Name.md`) to text. Every exercise with a
 * logged line gets one, and so does every exercise of [program] (default: the program of the last trained session).
 */
fun exerciseNotes(ws: Workspace, today: Day, program: Program? = null): Map<String, String> {
    val prog = program ?: ws.sessions.lastOrNull { it.name != null && it.exercises.isNotEmpty() && trained(it) }?.let { programOf(ws, it) }
    val prescribed = prog?.let { upcoming(ws, it, today) } ?: emptyMap()
    val tags = exerciseTags(ws)
    val logged = LoggedSettings(ws, today)

    val names = linkedMapOf<String, String>()
    for ((name, _) in loggedExercises(ws)) names.getOrPut(ws.key(name)) { name }
    for ((k, p) in prescribed) names.getOrPut(k) { ws.canonical(p.second.name) }

    val out = linkedMapOf<String, String>()
    val taken = mutableSetOf<String>()
    for ((k, name) in names) {
        val path = "$EXERCISES_FOLDER/" + exerciseFileName(name)
        // two names that only differ in refused characters or case: the first keeps the file
        if (!taken.add(path.lowercase())) continue
        out[path] = exerciseNote(ws, today, name, prog, prescribed[k], tags[k], logged)
    }
    return out.entries.sortedBy { it.key.lowercase() }.associate { it.key to it.value }
}

/** The next prescription of every exercise in [program]: key to (position, line), from the next session on. */
private fun upcoming(ws: Workspace, program: Program, today: Day): Map<String, Pair<Position, PrescribedLine>> {
    val r = Resolver(ws, program)
    val (pos, _) = r.nextPosition(today)
    val meso = program.mesos.getOrNull(pos.meso - 1) ?: return emptyMap()
    val rot = r.rotation(meso)
    val start = rot.indexOfFirst { it.equals(pos.session, ignoreCase = true) }.coerceAtLeast(0)
    val len = r.microsOf(meso)
    val out = linkedMapOf<String, Pair<Position, PrescribedLine>>()
    // the sessions still to come in this micro, then the ones before it in the next micro
    for (i in rot.indices) {
        val j = (start + i) % rot.size
        val micro = if (j < start) (pos.micro + 1).let { if (len != null) it.coerceAtMost(len) else it } else pos.micro
        val p = Position(pos.meso, micro, rot[j])
        for (line in r.next(today, p).lines) {
            out.getOrPut(ws.key(line.name)) { p to line }
            for (a in line.alternatives) out.getOrPut(ws.key(a.name)) { p to a }
        }
    }
    return out
}

private fun exerciseNote(
    ws: Workspace, today: Day, name: String, program: Program?, next: Pair<Position, PrescribedLine>?,
    tags: List<String>?, logged: LoggedSettings,
): String {
    val k = ws.key(name)
    val rows = history(ws, name)
    val lastRow = rows.lastOrNull { it.line.result?.loads?.isNotEmpty() == true } ?: rows.lastOrNull()
    val bestRow = rows.filter { it.best != null }.maxByOrNull { it.best!!.e1rm }
    val aliases = ws.aliases.filter { (a, canon) -> canon.equals(name, ignoreCase = true) && a != name.lowercase() }.keys.sorted()
    val max = program?.preamble?.list("maxes")?.mapNotNull { parseMaxEntry(it) }?.firstOrNull { ws.key(it.name) == k }
        ?.let { it.load to it.tm } ?: logged.maxes[k]
    val tm = max?.second ?: logged.liftTm[k]
    val line = next?.second
    val jump = line?.jump ?: logged.jumps[k]
        ?: ws.sessions.flatMap { s -> s.exercises.filter { ws.key(it.name) == k && it.settings.jump != null } }.lastOrNull()?.settings?.jump

    val o = StringBuilder()
    o.append("---\n")
    o.append(EXERCISE_NOTE_MARK).append('\n')
    if (aliases.isNotEmpty()) o.append("aliases: [${aliases.joinToString(", ")}]\n")
    if (!tags.isNullOrEmpty()) o.append("tags: [${tags.joinToString(", ")}]\n")
    if (line != null && program != null) {
        o.append("program: \"${program.name}\"\n")
        o.append("session: \"${next.first.session}\"\n")
        nextText(line)?.let { o.append("next: \"$it\"\n") }
    }
    jump?.let { o.append("jump: ${fmtNum(it)}\n") }
    max?.first?.let { o.append("max: ${fmtNum(it)}\n") }
    tm?.let { o.append("tm: ${fmtNum(it)}\n") }
    lastRow?.let { o.append("last: ${it.date}\n") }
    bestRow?.best?.let { o.append("best_e1rm: ${fmtNum(round1(it.e1rm))}\n") }
    o.append("sessions: ${rows.count { it.counted }}\n")
    o.append("---\n\n")
    o.append("// generated on $today from logs/ and programs/ by `trening exercises` -- edits here are lost when it is made again\n")

    o.append("\n## Now\n\n")
    if (line != null && program != null) {
        val pos = next.first
        o.append("- Program: ${program.name}, session ${pos.session}" + (if (Resolver(ws, program).recordsPosition) " (meso ${pos.meso}, micro ${pos.micro})" else "") + "\n")
        o.append("- Written as: `${line.source.raw.trim()}`\n")
        o.append("- Next: " + (nextText(line) ?: "-") + loadHow(line)?.let { "  ($it)" }.orEmpty() + "\n")
        val every = line.source.settings.every
        o.append("- " + listOfNotNull(
            if (every != null) "every ${fmtDuration(every)}" else "rest ${fmtDuration(line.rest)}",
            "progression ${line.progression}",
            line.stage?.let { "stage $it" },
            line.stepPosition?.let { "step $it" },
        ).joinToString(", ") + "\n")
        line.notes.forEach { o.append("- Note: $it\n") }
    } else {
        o.append("- Not in " + (program?.let { "the current program (${it.name})" } ?: "a program") + "\n")
    }
    o.append("- Jump: " + (jump?.let { fmtNum(it) } ?: "none known") + "\n")
    if (max?.first != null) o.append("- Max: @${fmtNum(max.first!!)}" + (tm?.let { " tm${fmtNum(it)}%" } ?: "") + "\n")
    o.append("- Tags: " + when {
        tags == null -> "none (not counted in volume)"
        tags.isEmpty() -> "#none"
        else -> tags.joinToString(" ") { "#$it" }
    } + "\n")
    if (aliases.isNotEmpty()) o.append("- Also logged as: ${aliases.joinToString(", ")}\n")
    lastRow?.let { o.append("- Last: ${it.date} " + (it.line.result?.let(::renderResult) ?: "") + (if (it.counted) "" else " (start here)") + "\n") }
    bestRow?.best?.let { o.append("- Best: ${fmtNum(it.load)} x ${it.reps}, e1RM ${fmtNum(round1(it.e1rm))} (${bestRow.date})\n") }

    o.append("\n## History\n\n")
    if (rows.isEmpty()) o.append("Nothing logged yet.\n")
    else {
        o.append("| Date | Session | Logged | Best set | e1RM |\n| --- | --- | --- | --- | --- |\n")
        for (r in rows.asReversed()) {
            val logged = r.line.result?.let(::renderResult) ?: ""
            val best = r.best?.let { "${fmtNum(it.load)} x ${it.reps}" } ?: if (r.counted) "" else "start here"
            val e1 = r.best?.let { fmtNum(round1(it.e1rm)) } ?: ""
            o.append("| ${r.date} | ${r.session.name ?: ""} | ${logged.trim().replace("|", "\\|")} | $best | $e1 |\n")
        }
    }
    return o.toString()
}

private fun round1(v: Double) = kotlin.math.round(v * 10) / 10

private fun nextText(p: PrescribedLine): String? {
    val load = when (val l = p.load) {
        is ResolvedLoad.Value -> "@" + l.kg.joinToString(",") { fmtNum(it) }
        is ResolvedLoad.Choose -> "@?"
        null -> null
    }
    return listOfNotNull(load, setsText(p.sets).takeIf { it.isNotEmpty() }).joinToString(" ").takeIf { it.isNotEmpty() }
}

private fun loadHow(p: PrescribedLine): String? = when (val l = p.load) {
    is ResolvedLoad.Value -> l.how
    is ResolvedLoad.Choose -> l.why
    null -> null
}
