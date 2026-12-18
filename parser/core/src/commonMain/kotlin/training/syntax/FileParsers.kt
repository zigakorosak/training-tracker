package training.syntax

data class Parsed<T>(val value: T, val diagnostics: List<Diagnostic>)

private fun lines(text: String) = text.replace("\r\n", "\n").split('\n')

private fun isHeading(t: String, level: Int) = t.startsWith("#".repeat(level) + " ")

/** A line inside a session or program session: comment, `!` setting or exercise. */
private fun parseBodyLine(t: String, n: Int, r: Reporter, allowSettings: Boolean): Entry? = when {
    t.startsWith("//") -> Entry.Comment(n, t.substring(2).trim())
    t.startsWith("!") -> {
        if (!allowSettings) { r.error(n, "! settings belong in logs, not programs"); null }
        else {
            val body = t.substring(1).trim()
            val setting = SettingLine(n, body.substringBefore(' ').lowercase(), body.substringAfter(' ', "").trim())
            setting.tags()?.let { (name, _) ->
                if (name.isEmpty()) r.error(n, "!tags needs an exercise name")
                val i = setting.args.indexOf('#')
                if (i >= 0 && setting.args.substring(i).split(Regex("""\s+""")).any { !it.startsWith("#") || it.length < 2 })
                    r.error(n, "!tags: everything after the name must be #tags")
            }
            if (setting.key == "all" && setting.args.isNotEmpty()) r.warn(n, "!all takes nothing after it; it resets every setting")
            Entry.Setting(setting)
        }
    }
    else -> parseExerciseLine(t, n, r)?.let { Entry.Exercise(it) }
}

/**
 * Applies line-to-line rules inside one session: inherited set counts (`x8`, `?x`, `e`, `cap`)
 * and group letters that must not come back after another group.
 */
private fun finishBlock(entries: List<Entry>, r: Reporter): List<Entry> {
    var prev: ExerciseLine? = null
    val seen = mutableSetOf<Char>()
    var lastGroup: Char? = null
    return entries.map { e ->
        if (e !is Entry.Exercise) return@map e
        var ex = e.ex
        ex.group?.let { g ->
            if (g != lastGroup && g in seen) r.error(ex.line, "group $g comes back after another group")
            seen += g
        }
        lastGroup = ex.group
        val sets = ex.sets
        if (sets != null && sets.inherited) {
            val from = prev?.sets
            if (from == null || (from.count == null && !from.open)) r.error(ex.line, "x without a set count above it")
            else ex = ex.copy(sets = sets.copy(count = from.count, open = from.open))
        }
        val p = prev
        if (p != null && ex.group != null && ex.group == p.group) {
            ex = ex.copy(
                settings = ex.settings.copy(
                    every = ex.settings.every ?: p.settings.every,
                    cap = ex.settings.cap ?: p.settings.cap,
                )
            )
        }
        prev = ex
        e.copy(ex = ex)
    }
}

/**
 * A log may start with a preamble like a program's. `nocount: true` marks every session in the file
 * `nocount` (training, not hard sets); `ignore: true` skips the file.
 */
private fun logPreamble(all: List<String>, r: Reporter): Pair<Int, Boolean> {
    if (all.firstOrNull()?.trim() != "---") return 0 to false
    val end = all.drop(1).indexOfFirst { it.trim() == "---" }
    if (end < 0) { r.error(1, "preamble has no closing ---"); return 0 to false }
    val pre = parseYaml(all.subList(1, end + 1), 2, r)
    val noCount = (pre["nocount"] as? String)?.lowercase() in setOf("true", "yes")
    return end + 2 to noCount
}

fun parseLog(text: String, file: String): Parsed<List<Session>> {
    val r = Reporter(file)
    val all = lines(text)
    val (start, fileNoCount) = logPreamble(all, r)
    val sessions = mutableListOf<Session>()
    var header: Session? = null
    val entries = mutableListOf<Entry>()
    fun close() {
        header?.let { h ->
            val settings = if (fileNoCount) h.settings.copy(noCount = true) else h.settings
            // the header's nocount and noask belong to every line of the session
            val block = finishBlock(entries.toList(), r).map { e ->
                if (e is Entry.Exercise) Entry.Exercise(inheritHead(e.ex, settings.noCount, settings.noAsk)) else e
            }
            sessions += h.copy(settings = settings, entries = block)
        }
        entries.clear()
    }
    all.forEachIndexed { idx, rawLine ->
        val n = idx + 1
        val t = rawLine.trim()
        if (t.isEmpty() || idx < start) return@forEachIndexed
        if (isHeading(t, 1)) {
            close()
            header = parseSessionHeader(t.substring(2).trim(), n, file, r)
            return@forEachIndexed
        }
        if (header == null) {
            if (!t.startsWith("//")) r.error(n, "line before the first # date header")
            return@forEachIndexed
        }
        if (Regex("""^#{2,} """).containsMatchIn(t)) { r.error(n, "logs only use # date headers"); return@forEachIndexed }
        parseBodyLine(t, n, r, allowSettings = true)?.let { entries += it }
    }
    close()
    return Parsed(sessions, r.diagnostics.toList())
}

private fun parseSessionHeader(text: String, n: Int, file: String, r: Reporter): Session? {
    val words = text.split(Regex("""\s+"""))
    val date = Day.parse(words[0])
    if (date == null) { r.error(n, "header must start with a date (YYYY-MM-DD): # $text"); return null }
    // a clock time right after the date: `17:05-18:17`, or `17:05` while in progress
    var rest = words.drop(1)
    val time = rest.firstOrNull()?.takeIf { Regex("""^\d{1,2}:\d{2}(-.*)?$""").matches(it) }?.let { w ->
        rest = rest.drop(1)
        SessionTime.parse(w) ?: run { r.error(n, "bad session time: $w, expected 17:05-18:17"); null }
    }
    val (name, tokenWords) = splitName(rest, Place.SESSION)
    val run = readTokens(tokenWords, Place.SESSION, n, r)
    return Session(file, n, date, name.ifEmpty { null }, run.deload, run.meso, run.settings, run.tags.toList(), emptyList(), time)
}

/**
 * `ignore: true` (or `yes`) in a program's or log's preamble: the whole file is skipped, as if it were not there
 * (spec: Program preamble). Read before parsing, so an unfinished program's errors don't show either.
 */
fun isIgnored(text: String): Boolean {
    val all = lines(text)
    if (all.firstOrNull()?.trim() != "---") return false
    val key = Regex("""^ignore\s*:\s*(\S+)$""", RegexOption.IGNORE_CASE)
    for (l in all.drop(1)) {
        val t = l.trim()
        if (t == "---") break
        key.matchEntire(t)?.let { return it.groupValues[1].lowercase() in setOf("true", "yes") }
    }
    return false
}

fun parseProgram(text: String, file: String): Parsed<Program> {
    val r = Reporter(file)
    val all = lines(text)
    var start = 0
    var preamble: Map<String, Any> = emptyMap()
    if (all.firstOrNull()?.trim() == "---") {
        val end = all.drop(1).indexOfFirst { it.trim() == "---" }
        if (end < 0) r.error(1, "preamble has no closing ---")
        else {
            preamble = parseYaml(all.subList(1, end + 1), 2, r)
            start = end + 2
        }
    }
    data class MesoB(val line: Int, val name: String, val micros: Int?, val settings: Settings, val sessions: MutableList<ProgramSession>, val deloads: Set<Int> = emptySet())
    val mesos = mutableListOf<MesoB>()
    var session: Triple<Int, String, Settings>? = null
    val entries = mutableListOf<Entry>()
    fun closeSession() {
        session?.let { (line, name, s) ->
            if (mesos.isEmpty()) mesos += MesoB(line, "", null, Settings(), mutableListOf())
            mesos.last().sessions += ProgramSession(line, name, s, finishBlock(entries.toList(), r))
        }
        session = null
        entries.clear()
    }
    for (idx in start until all.size) {
        val n = idx + 1
        val t = all[idx].trim()
        when {
            t.isEmpty() -> {}
            isHeading(t, 1) -> {}
            isHeading(t, 2) || isHeading(t, 3) -> {
                closeSession()
                val level = if (isHeading(t, 3)) 3 else 2
                val words = t.substring(level + 1).trim().split(Regex("""\s+"""))
                val (name, tokenWords) = splitName(words, Place.HEADING)
                val run = readTokens(tokenWords, Place.HEADING, n, r)
                if (name.isEmpty()) r.error(n, "heading without a name")
                if (level == 2) mesos += MesoB(n, name, run.micros, run.settings, mutableListOf(), run.deloads)
                else {
                    if (run.micros != null) r.error(n, "x or a micro pattern on a session heading; they belong on ## headings")
                    session = Triple(n, name, run.settings)
                }
            }
            t.startsWith("####") -> r.error(n, "headings deeper than ### are not used")
            session == null -> if (!t.startsWith("//")) r.error(n, "line outside a ### session")
            else -> parseBodyLine(t, n, r, allowSettings = false)?.let { entries += it }
        }
    }
    closeSession()
    val program = Program(file, preamble, mesos.map { Meso(it.line, it.name, it.micros, it.settings, it.sessions.toList(), it.deloads) })
    return Parsed(program, r.diagnostics.toList())
}

/** Preamble fields whose value is a list of `- ` items, each in exercise-line style (spec: Program preamble). */
private val listFields = setOf("maxes", "jumps", "progressions", "rotation")

/**
 * The small YAML subset the preamble uses: `key: value`, `key: [a, b]`, and `key:` followed by `- item` lines
 * (indented or not), which is how Obsidian writes list properties. Items carry no `:`, so Obsidian keeps them
 * as plain text; `maxes`, `jumps` and `progressions` items are checked here so errors point at their line.
 */
internal fun parseYaml(lines: List<String>, firstLine: Int, r: Reporter): Map<String, Any> {
    val out = linkedMapOf<String, Any>()
    var listKey: String? = null
    lines.forEachIndexed { i, raw ->
        val n = firstLine + i
        if (raw.isBlank() || raw.trimStart().startsWith("#")) return@forEachIndexed
        val t = raw.trim()
        if (t == "-" || t.startsWith("- ")) {
            val k = listKey
            if (k == null) { r.error(n, "- item without a key: above it"); return@forEachIndexed }
            val item = unquote(t.substring(1).trim())
            if (item.isEmpty()) return@forEachIndexed
            if (Regex(""":(\s|$)""").containsMatchIn(item)) {
                r.error(n, "no : inside list items (Obsidian reads them as a map): write - ${item.replaceFirst(Regex(""":\s*"""), " ")}")
                return@forEachIndexed
            }
            checkItem(k, item, n, r)
            @Suppress("UNCHECKED_CAST")
            (out[k] as MutableList<String>) += item
            return@forEachIndexed
        }
        val ci = t.indexOf(':')
        if (raw.first().isWhitespace() && listKey != null) {
            val hint = if (ci < 0) t else {
                val name = t.substring(0, ci).trim()
                val v = t.substring(ci + 1).trim()
                when (listKey) {
                    "maxes" -> "$name @$v"
                    "jumps" -> "$name j$v"
                    else -> "$name $v"
                }
            }
            r.error(n, "write list items as - $hint")
            return@forEachIndexed
        }
        if (ci < 0) { r.error(n, "preamble line needs key: value"); return@forEachIndexed }
        val k = t.substring(0, ci).trim()
        val v = unquote(t.substring(ci + 1).trim())
        if (v.isEmpty()) {
            listKey = k
            out[k] = mutableListOf<String>()
        } else {
            listKey = null
            out[k] = if (v.startsWith("[") && v.endsWith("]"))
                v.substring(1, v.length - 1).split(',').map { unquote(it.trim()) }.filter { it.isNotEmpty() }
                    .onEach { checkItem(k, it, n, r) }
            else v.also { if (k in listFields && k != "rotation") r.error(n, "$k is a list: put each entry on its own - line") }
        }
    }
    return out
}

private fun unquote(s: String) =
    if (s.length >= 2 && (s.first() == '"' && s.last() == '"' || s.first() == '\'' && s.last() == '\'')) s.substring(1, s.length - 1) else s

private fun checkItem(key: String, item: String, n: Int, r: Reporter) {
    when (key) {
        "maxes" -> if (parseMaxEntry(item) == null) r.error(n, "maxes entry is Name @load, then optional tmN% and aliases: $item")
        "jumps" -> if (parseJumpEntry(item) == null) r.error(n, "jumps entry is Name jN, e.g. Lateral raise j1: $item")
        "progressions" -> if (item.split(Regex("""\s+""")).size < 2) r.error(n, "progressions entry is name base args, e.g. slow double j1: $item")
    }
}

/** A `maxes` item: `Back squat @140 tm90% sq squat` (true max, optional training max, one-word aliases). */
data class MaxEntry(val name: String, val load: Double, val tm: Double?, val aliases: List<String>)

fun parseMaxEntry(item: String): MaxEntry? {
    val words = item.split(Regex("""[\s,]+""")).filter { it.isNotEmpty() }
    val i = words.indexOfFirst { it.startsWith("@") }
    if (i < 1) return null
    val load = words[i].substring(1).toDoubleOrNull() ?: return null
    var tm: Double? = null
    val aliases = mutableListOf<String>()
    for (w in words.drop(i + 1)) {
        val m = Regex("""^tm(\d+(?:\.\d+)?)%$""", RegexOption.IGNORE_CASE).matchEntire(w)
        if (m != null) tm = m.groupValues[1].toDouble() else aliases += w
    }
    return MaxEntry(words.subList(0, i).joinToString(" "), load, tm, aliases)
}

/** A `jumps` item: `Lateral raise j1`. */
fun parseJumpEntry(item: String): Pair<String, Double>? {
    val words = item.split(Regex("""\s+"""))
    if (words.size < 2) return null
    val v = Regex("""^j(\d+(?:\.\d+)?)$""", RegexOption.IGNORE_CASE).matchEntire(words.last())?.groupValues?.get(1)?.toDouble() ?: return null
    return words.dropLast(1).joinToString(" ") to v
}

/** A preamble list field as strings, whether written as `[a, b]`, `- ` items or (rotation only) plain text. */
@Suppress("UNCHECKED_CAST")
fun Map<String, Any>.list(key: String): List<String> = when (val v = this[key]) {
    is List<*> -> v as List<String>
    is String -> listOf(v)
    else -> emptyList()
}

/** `body/bw-2026.md`: `MMDD` + values in column order; `# bw waist …` sets the columns. */
fun parseBodyLog(text: String, file: String, year: Int): Parsed<List<BodyEntry>> {
    val r = Reporter(file)
    var columns = listOf("bw", "waist")
    val out = mutableListOf<BodyEntry>()
    lines(text).forEachIndexed { idx, raw ->
        val n = idx + 1
        val t = raw.trim()
        if (t.isEmpty() || t.startsWith("//")) return@forEachIndexed
        if (isHeading(t, 1)) {
            columns = t.substring(2).trim().split(Regex("""\s+""")).map { it.lowercase() }
            return@forEachIndexed
        }
        val words = t.substringBefore("//").trim().split(Regex("""\s+"""))
        if (!Regex("""^\d{4}$""").matches(words[0])) { r.error(n, "body log line must start with MMDD: $t"); return@forEachIndexed }
        val date = Day.parse("$year-${words[0].substring(0, 2)}-${words[0].substring(2)}")
        if (date == null) { r.error(n, "bad date: ${words[0]}"); return@forEachIndexed }
        val values = linkedMapOf<String, Double>()
        words.drop(1).forEachIndexed { i, v ->
            val col = columns.getOrNull(i)
            when {
                col == null -> r.error(n, "more values than columns (${columns.joinToString(" ")})")
                v == "-" -> {}
                v.toDoubleOrNull() == null -> r.error(n, "bad value for $col: $v")
                else -> values[col] = v.toDouble()
            }
        }
        out += BodyEntry(n, date, values)
    }
    return Parsed(out, r.diagnostics.toList())
}
