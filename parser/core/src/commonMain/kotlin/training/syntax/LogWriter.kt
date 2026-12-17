package training.syntax

// Writes a session to log text (spec: Logs, Log line, Resolved settings):
// the program line copied unchanged, the defaults that applied written in as tokens,
// and what was done in [ ]. Lines without a result are written without brackets (not done).

fun fmtDuration(d: Duration): String {
    val s = d.seconds
    return if (s >= 60 && s % 60 == 0.0) "${fmtNum(s / 60)}min" else "${fmtNum(s)}s"
}

private fun fmtLoad(l: Load): String = when (l) {
    is Load.Fixed -> l.values.joinToString(",") { fmtNum(it) }
    is Load.Bodyweight -> "bw" + (l.percent?.let { "${fmtNum(it)}%" } ?: "") +
        (if (l.offset > 0) "+${fmtNum(l.offset)}" else if (l.offset < 0) "-${fmtNum(-l.offset)}" else "")
    else -> ""
}

fun renderSetResult(v: SetResult): String = when (v) {
    is SetResult.Reps -> v.reps.toString()
    is SetResult.Parts -> v.parts.joinToString("+")
    is SetResult.MakeMiss -> v.marks
    is SetResult.Timed -> fmtDuration(Duration(v.seconds))
    SetResult.Missed -> "-"
    is SetResult.Distance -> if (v.metres >= 1000 && v.metres % 1000 == 0.0) "${fmtNum(v.metres / 1000)}km" else "${fmtNum(v.metres)}m"
}

fun renderResult(r: Result): String {
    val parts = mutableListOf<String>()
    r.substitute?.let { parts += it }
    if (r.loads.isNotEmpty()) {
        val texts = r.loads.map { fmtLoad(it) }
        parts += "@" + (if (texts.distinct().size == 1) texts[0] else texts.joinToString(","))
    }
    if (r.sets.isNotEmpty()) parts += r.sets.joinToString(",") { renderSetResult(it) }
    if (r.rpe.isNotEmpty()) parts += "rpe" + r.rpe.joinToString(",") { fmtNum(it) }
    if (r.hold) parts += "hold"
    r.position?.let { parts += "p$it" }
    r.tags.forEach { parts += "#$it" }
    r.note?.let { parts += "// $it" }
    return "[" + parts.joinToString(" ") + "]"
}

/**
 * The program line as written, plus resolved line settings (myo mini-set rest, jump when the load went up).
 * A line that was not done gets no resolved settings: only what the session used is recorded.
 */
fun resolvedLineText(p: PrescribedLine, done: Boolean = true): String {
    val raw = p.source.raw
    val ci = commentStart(raw)
    var body = (if (ci >= 0) raw.substring(0, ci) else raw).trim()
    val bi = body.indexOf('[')
    if (bi >= 0) body = body.substring(0, bi).trim()
    // a deload changes the set count: the log states the count that was prescribed that day
    val from = p.source.sets
    val to = p.sets
    if (from != null && to != null && from.wave == null && from.count != null && to.count != null && from.count != to.count) {
        body = body.split(' ').joinToString(" ") { word ->
            val m = Regex("""^${from.count}x(.+)$""", RegexOption.IGNORE_CASE).matchEntire(word) ?: return@joinToString word
            val values = m.groupValues[1].split(',')
            "${to.count}x" + (if (values.size > 1) values.take(to.count).joinToString(",") else values[0])
        }
    }
    // from the session or meso heading: written on the line, so the log reads the same without the program
    val words = body.lowercase().split(Regex("""\s+"""))
    if (p.source.settings.noCount && "nocount" !in words) body += " nocount"
    if (p.source.settings.noAsk && "noask" !in words) body += " noask"
    if (!done) return body
    p.miniRest?.let { rest ->
        val myo = p.source.sets?.targets?.firstOrNull() as? Target.Myo
        if (myo != null && myo.miniRest == null) {
            body = body.replace(Regex("""\b(\d*x)myo(\d+)(?!\()""", RegexOption.IGNORE_CASE), "$1myo$2(r${fmtDuration(rest)})")
        }
    }
    if (p.progressed && p.jump != null && p.source.settings.jump == null) body += " j${fmtNum(p.jump)}"
    return body
}

/** Header with the session-wide settings that applied. */
fun sessionHeader(s: NextSession, extraTags: List<String> = emptyList()): String {
    val parts = mutableListOf("#", s.date.toString(), s.position.session)
    if (s.deload) parts += "deload"
    if (s.recordsPosition) parts += "meso${s.position.meso}.${s.position.micro}"
    parts += "r${fmtDuration(s.rest)}"
    parts += "p${s.progression}"
    if (s.bodyweightFromPreamble && s.bodyweight != null) parts += "bw=${fmtNum(s.bodyweight)}"
    extraTags.forEach { parts += "#$it" }
    return parts.joinToString(" ")
}

/**
 * The full log block. [results] is parallel to [NextSession.lines]; null = not done.
 * A steps progression gets its position written into the result.
 */
fun renderSession(s: NextSession, results: List<Result?>, tags: List<String> = emptyList()): String {
    val out = StringBuilder(sessionHeader(s, tags)).append('\n')
    s.lines.forEachIndexed { i, p ->
        // a blank line between exercises; a superset stays together (spec: Writing style)
        val g = p.source.group
        if (i > 0 && (g == null || g != s.lines[i - 1].source.group)) out.append('\n')
        var r = results.getOrNull(i)
        var line = resolvedLineText(p, done = r != null)
        if (r != null && p.stepPosition != null && r.position == null) r = r.copy(position = "${resolveRuleName(p.progression)}.${p.stepPosition}")
        if (r != null) line += " " + renderResult(r)
        p.source.comment?.let { line += " // $it" }
        out.append(line).append('\n')
    }
    return out.toString()
}

private fun resolveRuleName(p: String) = p.substringBefore('(').substringBefore('.')

/** A result holding only the prescribed load, as a starting point to fill in. */
fun templateResult(p: PrescribedLine): Result? {
    val loads: List<Load> = when (val l = p.load) {
        is ResolvedLoad.Value -> when (val src = p.source.load) {
            is Load.Bodyweight -> listOf(src)
            // one load per set (`@100,105`, `@70%,75%`): one logged load per set
            else -> l.kg.map { Load.Fixed(listOf(it)) }
        }
        else -> emptyList()
    }
    return Result(null, loads, emptyList(), emptyList(), false, null, emptyList(), null)
}

/** A set target in short text, as the CLI and the Obsidian plugin show it: `8`, `8-12`, `myo12`, `max`. */
fun describeTarget(t: Target): String = when (t) {
    is Target.Reps -> t.reps.toString() + (t.rpeCap?.let { "rpe${fmtNum(it)}" } ?: "")
    is Target.Stages -> "${t.low}-${t.high}"
    is Target.Complex -> t.parts.joinToString("+")
    is Target.Timed -> fmtDuration(Duration(t.seconds))
    is Target.Distance -> "${fmtNum(t.metres)}m"
    is Target.RpeTarget -> "rpe${fmtNum(t.rpe)}"
    is Target.Myo -> "myo${t.target}"
    Target.Max -> "max"
}

/** `3x8-12`, `?x10`: set count and targets. */
fun setsText(s: SetSpec?): String = s?.let { (it.count?.toString() ?: "?") + "x" + it.targets.joinToString(",") { t -> describeTarget(t) } } ?: ""

