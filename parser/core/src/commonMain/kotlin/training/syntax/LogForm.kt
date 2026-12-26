package training.syntax

// Filling in a log line from fields instead of typing the [ ] (the Obsidian plugin's fill-in form).
// The form reads a log file's lines and writes back only the bracket; the rest of the line stays as written.

/**
 * One exercise line of a log as form fields. [count] is the number of set fields (at least 1;
 * open counts like `?x5` start from what was entered). [targets] has one text per set for placeholders,
 * [quick] the value a "fill with targets" button may enter (empty when the target is not a plain value).
 */
data class FormLine(
    val line: Int,
    val group: String,
    val name: String,
    val sets: String,
    val count: Int,
    val open: Boolean,
    val targets: List<String>,
    val quick: List<String>,
    val weighted: Boolean,
    val numeric: Boolean,
    val load: String,
    val values: List<String>,
)

data class FormSession(val line: Int, val title: String, val lines: List<FormLine>)

/** Every session of a log file as form fields; settings-only blocks are left out. */
fun logForm(text: String, file: String): List<FormSession> =
    parseLog(text, file).value.filter { it.exercises.isNotEmpty() }.map { s ->
        FormSession(s.line, "${s.date}" + (s.name?.let { " $it" } ?: ""), s.exercises.map { formLine(it) })
    }

private fun formLine(ex: ExerciseLine): FormLine {
    val spec = ex.sets
    val res = ex.result
    val entered = res?.sets?.map { if (it == SetResult.Missed) "" else renderSetResult(it) } ?: emptyList()
    val count = maxOf(spec?.count ?: 0, entered.size, 1)
    val targets = (0 until count).map { i -> spec?.targetFor(i)?.let { describeTarget(it) } ?: "" }
    val quick = (0 until count).map { i ->
        when (val t = spec?.targetFor(i)) {
            is Target.Reps -> t.reps.toString()
            is Target.Complex -> t.parts.joinToString("+")
            is Target.Ladder -> ladderText(t.rungs)
            is Target.Timed -> fmtDuration(Duration(t.seconds))
            is Target.Distance -> "${fmtNum(t.metres)}m"
            else -> ""
        }
    }
    // one value for several sets means every set
    val values = if (entered.size == 1 && count > 1 && res?.sets?.first() != SetResult.Missed) List(count) { entered[0] }
    else entered + List(count - entered.size) { "" }
    val loadText = res?.let { renderResult(it.copy(substitute = null, sets = emptyList(), rpe = emptyList(), hold = false, position = null, tags = emptyList(), note = null)) }
        ?.removeSurrounding("[", "]")?.removePrefix("@") ?: ""
    val numeric = spec == null || spec.targets.all { it is Target.Reps || it is Target.Stages || it is Target.RpeTarget || it == Target.Max }
    return FormLine(
        line = ex.line,
        group = ex.group?.toString() ?: "",
        name = ex.name,
        sets = setsText(spec),
        count = count,
        open = spec?.open == true || spec?.count == null,
        targets = targets,
        quick = quick,
        weighted = ex.load != null || res?.loads?.isNotEmpty() == true,
        numeric = numeric,
        load = loadText,
        values = values,
    )
}

/**
 * [raw] with its bracket replaced by [load] and [values]; an empty value is a set not done (`-`).
 * The caller decides whether to save at all: a form with nothing entered leaves the log as it is.
 * Standalone: the line is read on its own, so an inherited set count (`x8`) needs [fillLog].
 */
fun fillLine(raw: String, load: String, values: List<String>): String? {
    if (values.any { badValue(it) }) return null
    val old = parseLog("# 2000-01-01\n$raw", "form").value.firstOrNull()?.exercises?.firstOrNull() ?: return null
    val line = rewrite(raw, old, load, values)
    val check = parseLog("# 2000-01-01\n$line", "form")
    return if (check.diagnostics.any { it.severity == Severity.ERROR }) null else line
}

/** One line of the form to write: [line] must still hold the exercise [name]. */
data class LineEdit(val line: Int, val name: String, val load: String, val values: List<String>)

/** The new file text, or what went wrong (then nothing is written). */
data class FillResult(val text: String?, val error: String?)

/**
 * [text] (a whole log file) with the brackets of [edits] filled in. Lines are read in their file, so a
 * superset's `x8` keeps the count from the line above. Each edit's line must still hold its exercise:
 * when the file changed since the form was drawn, nothing is written. Line endings are kept.
 */
fun fillLog(text: String, file: String, edits: List<LineEdit>): FillResult {
    val crlf = "\r\n" in text
    val lines = text.replace("\r\n", "\n").split('\n').toMutableList()
    val byLine = parseLog(text, file).value.flatMap { it.exercises }.associateBy { it.line }
    for (e in edits) {
        e.values.firstOrNull { badValue(it) }?.let { return FillResult(null, "${e.name}: \"$it\" is not a set result; nothing was saved") }
        val old = byLine[e.line]
        if (old == null || old.name != e.name || e.line > lines.size) {
            return FillResult(null, "The log changed since the form was shown; nothing was saved. Look at it again and save.")
        }
        lines[e.line - 1] = rewrite(lines[e.line - 1], old, e.load, e.values)
    }
    val out = lines.joinToString(if (crlf) "\r\n" else "\n")
    val edited = edits.associateBy { it.line }
    parseLog(out, file).diagnostics.firstOrNull { it.severity == Severity.ERROR && it.line in edited }?.let { d ->
        return FillResult(null, "${edited[d.line]!!.name}: these values cannot be read (${d.message}); nothing was saved")
    }
    return FillResult(out, null)
}

/** A set field must hold one set result (`8`, `10+5+3`, `45s`, `ooo`): not a name, load or list. */
private fun badValue(v: String): Boolean {
    val t = v.trim().replace(" ", "")
    if (t.isEmpty()) return false
    if (',' in t) return true
    val r = Reporter("form")
    val res = parseResult(t, 1, r)
    return r.diagnostics.isNotEmpty() || res.substitute != null || res.loads.isNotEmpty() || res.sets.size != 1
}

private fun rewrite(raw: String, old: ExerciseLine, load: String, values: List<String>): String {
    val ci = commentStart(raw)
    var body = (if (ci >= 0) raw.substring(0, ci) else raw).trimEnd()
    val comment = if (ci >= 0) " " + raw.substring(ci).trim() else ""
    val bi = body.lastIndexOf('[')
    if (bi >= 0 && body.endsWith("]")) body = body.substring(0, bi).trimEnd()
    // saving is "this is what I did": a set with nothing entered was not done
    val sets = values.map { it.trim().replace(" ", "").ifEmpty { "-" } }
    val r = old.result
    val parts = mutableListOf<String>()
    r?.substitute?.let { parts += it }
    val l = load.trim().removePrefix("@").replace(" ", "")
    if (l.isNotEmpty()) parts += "@$l"
    if (sets.isNotEmpty()) parts += sets.joinToString(",")
    if (r != null) {
        val extras = renderResult(r.copy(substitute = null, loads = emptyList(), sets = emptyList())).removeSurrounding("[", "]")
        if (extras.isNotEmpty()) parts += extras
    }
    return body + " [" + parts.joinToString(" ") + "]" + comment
}
