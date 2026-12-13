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
 * [raw] with its bracket replaced by [load] and [values]: empty values at the end are left out, an empty
 * value between entered ones becomes `-` (not done), and with no values the bracket keeps only the load. Substitute, RPE, hold, tags and
 * note already in the bracket are kept. Null when the result would not parse.
 */
fun fillLine(raw: String, load: String, values: List<String>): String? {
    val old = parseLog("# 2000-01-01\n$raw", "form").value.firstOrNull()?.exercises?.firstOrNull() ?: return null
    val ci = commentStart(raw)
    var body = (if (ci >= 0) raw.substring(0, ci) else raw).trimEnd()
    val comment = if (ci >= 0) " " + raw.substring(ci).trim() else ""
    val bi = body.lastIndexOf('[')
    if (bi >= 0 && body.endsWith("]")) body = body.substring(0, bi).trimEnd()

    val v = values.map { it.trim().replace(" ", "") }
    // sets not entered yet are left out, as when typing by hand; a gap between entered sets is a set not done
    val sets = v.dropLastWhile { it.isEmpty() }.map { it.ifEmpty { "-" } }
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
    val line = body + " [" + parts.joinToString(" ") + "]" + comment
    val check = parseLog("# 2000-01-01\n$line", "form")
    if (check.diagnostics.any { it.severity == Severity.ERROR }) return null
    return line
}
