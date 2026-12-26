package training.syntax

/** Where a run of tokens appears; each place allows a different subset. */
enum class Place { LINE, ALTERNATIVE, HEADING, SESSION }

/** Collects diagnostics for one file. */
class Reporter(val file: String) {
    val diagnostics = mutableListOf<Diagnostic>()
    fun error(line: Int, msg: String) { diagnostics += Diagnostic(file, line, msg) }
    fun warn(line: Int, msg: String) { diagnostics += Diagnostic(file, line, msg, Severity.WARNING) }
}

internal val NUM = """\d+(?:\.\d+)?"""
private val setStart = Regex("""^(\d+|\?)x.""")
private val inheritedSetStart = Regex("""^x(\d|\?$|\?(s|sec|min|h)$|myo\d|rpe\d)""")
private val modifierStart = Regex("""^(r|t|tm|j|e|cap)\d""")
private val longForms = setOf("rest", "tempo", "jump", "every")
/** `x/x/x/d`: one letter per micro, `d` = deload. */
internal val microPattern = Regex("""^[xd](/[xd])+$""")

fun parseDuration(s: String): Duration? {
    val m = Regex("""^($NUM)(s|sec|min|h)?$""").matchEntire(s.lowercase()) ?: return null
    val v = m.groupValues[1].toDouble()
    return Duration(
        when (m.groupValues[2]) {
            "min" -> v * 60
            "h" -> v * 3600
            else -> v
        }
    )
}

/** `rest 2min`, `tempo 3010`, `jump 2.5`, `every 1min`: only a valid value makes the word a token ("Box jump 3x5" is a name). */
internal fun longFormValue(word: String, next: String): Boolean = when (word) {
    "rest", "every" -> parseDuration(next) != null
    "jump" -> next.toDoubleOrNull() != null
    "tempo" -> Regex("""^[0-9xX]{4}$""").matches(next)
    else -> false
}

/** Does this word end a name (spec: Exercise line → Name)? */
internal fun isTokenStart(word: String, next: String?, place: Place): Boolean {
    val w = word.lowercase()
    if (w.startsWith("@") || w.startsWith("#")) return true
    if (w == "nodeload" && place != Place.SESSION) return true
    if (w == "nocount") return true
    if (w == "noask") return true
    if (w == "count" && (place == Place.LINE || place == Place.ALTERNATIVE)) return true
    if (setStart.containsMatchIn(w) || inheritedSetStart.containsMatchIn(w)) return true
    if (modifierStart.containsMatchIn(w)) return true
    if (w in longForms && next != null && longFormValue(w, next)) return true
    if (place == Place.SESSION && (w == "deload" || Regex("""^meso\d+\.\d+$""").matches(w))) return true
    if (place == Place.HEADING || place == Place.SESSION) {
        if ('=' in w) return true
    }
    if (place == Place.HEADING && microPattern.matches(w)) return true
    return false
}

/** Result of reading the tokens after a name. */
internal class TokenRun {
    var load: Load? = null
    var sets: SetSpec? = null
    var settings = Settings()
    val tags = mutableListOf<String>()
    var micros: Int? = null
    var deloads: Set<Int> = emptySet()
    var deload = false
    var meso: Pair<Int, Int>? = null
}

/** Splits words into name words and token words (the name ends at the first token). */
internal fun splitName(words: List<String>, place: Place): Pair<String, List<String>> {
    var i = 0
    while (i < words.size && !isTokenStart(words[i], words.getOrNull(i + 1), place)) i++
    return words.subList(0, i).joinToString(" ") to words.subList(i, words.size)
}

internal fun readTokens(words: List<String>, place: Place, line: Int, r: Reporter): TokenRun {
    val run = TokenRun()
    var s = run.settings
    var i = 0
    fun once(what: String, present: Boolean) { if (present) r.error(line, "$what given twice") }
    while (i < words.size) {
        val word = words[i]
        val w = word.lowercase()
        val next = words.getOrNull(i + 1)
        i++
        when {
            w.startsWith("#") -> {
                if (w.length == 1) r.error(line, "empty tag") else run.tags += w.substring(1)
            }
            w.startsWith("@") -> {
                if (place == Place.HEADING || place == Place.SESSION) { r.error(line, "load not allowed here: $word"); continue }
                once("load", run.load != null)
                run.load = parseLoad(word.substring(1), line, r)
            }
            place == Place.HEADING && Regex("""^x\d+$""").matches(w) -> run.micros = w.substring(1).toInt()
            place == Place.HEADING && microPattern.matches(w) -> {
                val marks = w.split('/')
                run.micros = marks.size
                run.deloads = marks.withIndex().filter { it.value == "d" }.map { it.index + 1 }.toSet()
            }
            setStart.containsMatchIn(w) || inheritedSetStart.containsMatchIn(w) -> {
                if (place == Place.HEADING || place == Place.SESSION) { r.error(line, "sets not allowed here: $word"); continue }
                once("sets", run.sets != null)
                run.sets = parseSets(word, line, r)
            }
            w in longForms && next != null && longFormValue(w, next) -> { i++; s = applyModifier(w.first().toString(), next, s, line, r) }
            w.startsWith("tm") && Regex("""^tm$NUM%$""").matches(w) -> s = s.copy(tm = w.substring(2, w.length - 1).toDouble())
            w.startsWith("cap") -> s = applyModifier("cap", w.substring(3), s, line, r)
            modifierStart.containsMatchIn(w) -> s = applyModifier(w.substring(0, 1), w.substring(1), s, line, r)
            w == "all" -> s = s.copy(everyAll = true)
            w == "nodeload" && place != Place.SESSION -> s = s.copy(noDeload = true)
            w == "nocount" -> s = s.copy(noCount = true)
            w == "noask" -> s = s.copy(noAsk = true)
            w == "count" && (place == Place.LINE || place == Place.ALTERNATIVE) -> s = s.copy(count = true)
            Regex("""^p([a-z]\w*|\d+)(\(.*\))?(\.\d+)?$""").matches(w) -> s = s.copy(progression = w.substring(1))
            place == Place.SESSION && w == "deload" -> run.deload = true
            place == Place.SESSION && Regex("""^meso\d+\.\d+$""").matches(w) -> {
                val (a, b) = w.removePrefix("meso").split('.')
                run.meso = a.toInt() to b.toInt()
            }
            (place == Place.HEADING || place == Place.SESSION) && '=' in w -> {
                val k = w.substringBefore('=')
                s = s.copy(values = s.values + (k to word.substringAfter('=')))
            }
            else -> r.error(line, "unknown token: $word")
        }
    }
    run.settings = s
    return run
}

private fun applyModifier(key: String, value: String, s: Settings, line: Int, r: Reporter): Settings {
    fun dur(): Duration? = parseDuration(value) ?: run { r.error(line, "bad duration for $key: $value"); null }
    return when (key) {
        "r" -> s.copy(rest = dur())
        "e" -> s.copy(every = dur())
        "cap" -> s.copy(cap = dur())
        "t" -> if (Regex("""^[0-9xX]{4}$""").matches(value)) s.copy(tempo = value.uppercase())
        else { r.error(line, "tempo must be 4 digits or X: $value"); s }
        "j" -> value.toDoubleOrNull()?.let { s.copy(jump = it) } ?: run { r.error(line, "bad jump: $value"); s }
        else -> s
    }
}

fun parseLoad(v: String, line: Int, r: Reporter): Load? {
    val s = v.lowercase()
    if (s.isEmpty()) return Load.Working
    if ('/' in s) return Load.Wave(expandWave(v))
    Regex("""^rpe($NUM)$""").matchEntire(s)?.let { return Load.Rpe(it.groupValues[1].toDouble()) }
    if (s.startsWith("bw")) {
        val m = Regex("""^bw(?:($NUM)%)?(?:([+-])($NUM))?$""").matchEntire(s)
        if (m == null) { r.error(line, "bad bodyweight load: @$v (the sign after bw is required)"); return null }
        val pct = m.groupValues[1].takeIf { it.isNotEmpty() }?.toDouble()
        val off = m.groupValues[3].takeIf { it.isNotEmpty() }?.toDouble() ?: 0.0
        return Load.Bodyweight(pct, if (m.groupValues[2] == "-") -off else off)
    }
    Regex("""^($NUM)%([a-z][\w-]*)?$""").matchEntire(s)?.let {
        return Load.Percent(it.groupValues[1].toDouble(), it.groupValues[2].takeIf { a -> a.isNotEmpty() })
    }
    val parts = s.split(',')
    if (parts.size > 1 && parts.any { '%' in it }) {
        val ps = parts.map { p -> Regex("""^($NUM)%([a-z][\w-]*)?$""").matchEntire(p) }
        if (ps.any { it == null }) { r.error(line, "bad load: @$v (one load per set: all kg or all %)"); return null }
        return Load.Percents(ps.map { Load.Percent(it!!.groupValues[1].toDouble(), it.groupValues[2].takeIf { a -> a.isNotEmpty() }) })
    }
    val nums = parts.map { it.toDoubleOrNull() }
    if (nums.any { it == null }) { r.error(line, "bad load: @$v"); return null }
    return Load.Fixed(nums.map { it!! })
}

/** `70%/+5%*2/60%` → [70%, +5%, +5%, 60%]. */
internal fun expandWave(v: String): List<String> = v.split('/').flatMap { step ->
    val m = Regex("""^(.*)\*(\d+)$""").matchEntire(step)
    if (m != null) List(m.groupValues[2].toInt()) { m.groupValues[1] } else listOf(step)
}

fun parseSets(word: String, line: Int, r: Reporter): SetSpec? {
    val w = word.lowercase()
    val xi = w.indexOf('x')
    val countPart = w.substring(0, xi)
    val valuePart = word.substring(xi + 1)
    val open = countPart == "?"
    val inherited = countPart.isEmpty()
    val count = if (open || inherited) null else countPart.toInt()
    if (count == 0) { r.error(line, "zero sets: $word"); return null }
    if ('/' in valuePart) {
        val steps = expandWave(valuePart)
        return SetSpec(count, open, inherited, listOfNotNull(parseTarget(steps[0].substringAfter('x'), line, r)), steps)
    }
    val targets = valuePart.split(',').map { parseTarget(it, line, r) ?: return null }
    if (count != null && targets.size != 1 && targets.size != count) {
        r.error(line, "$word: $count sets need 1 or $count values, got ${targets.size}")
        return null
    }
    if (targets.size > 1 && targets.any { it is Target.Myo }) {
        r.error(line, "$word: give one myo target for all sets")
    }
    if (targets.any { it is Target.Ladder } && !targets.all { it is Target.Ladder }) {
        r.error(line, "$word: a ladder line takes only ladders (10..1), one or one per set")
    }
    return SetSpec(count, open, inherited, targets)
}

private val reTarget = Regex("""^(\d+)$""")
private val reCap = Regex("""^(\d+)rpe($NUM)$""")
private val reRange = Regex("""^(\d+)-(\d+)$""")
private val reComplex = Regex("""^\d+(\+\d+)+$""")
private val reMyo = Regex("""^myo(\d+)?(?:\((.*)\))?$""")
private val reLadder = Regex("""^(\d+(?:\.\.\d+)+)(?::(\d+))?(?:\((.*)\))?$""")

/** Rungs of `20..1`, `1..5..1`, `20..2` with [step]; null (and an error) when a run does not land on its end. */
internal fun ladderRungs(ends: List<Int>, step: Int, v: String, line: Int, r: Reporter): List<Int>? {
    if (step < 1) { r.error(line, "ladder step must be 1 or more: $v"); return null }
    if (ends.any { it < 1 }) { r.error(line, "ladder rungs must be 1 or more: $v"); return null }
    val out = mutableListOf(ends[0])
    for ((a, b) in ends.zipWithNext()) {
        if (a == b) { r.error(line, "ladder repeats $a: $v"); return null }
        if ((a - b) % step != 0) { r.error(line, "ladder $a..$b does not land on $b in steps of $step: $v"); return null }
        val d = if (b > a) step else -step
        var x = a
        while (x != b) { x += d; out += x }
    }
    return out
}

/** `r30s`, `r30..5s`, `r1min..30s`: rest between rungs; a bare first number takes the unit of the second. */
private fun ladderRest(arg: String): Pair<Duration, Duration?>? {
    if (!arg.startsWith("r")) return null
    val parts = arg.substring(1).split("..")
    if (parts.size > 2) return null
    val unit = Regex("""[a-z]+$""").find(parts.last())?.value ?: ""
    val from = parseDuration(if (parts.size == 2 && parts[0].toDoubleOrNull() != null) parts[0] + unit else parts[0]) ?: return null
    val to = if (parts.size == 2) parseDuration(parts[1]) ?: return null else null
    return from to to
}

/** Rungs of a logged ladder (`10..1`, `20..2:2`), or null if [v] is not one. */
internal fun loggedLadder(v: String, line: Int, r: Reporter): List<Int>? {
    val m = reLadder.matchEntire(v) ?: return null
    if (m.groupValues[3].isNotEmpty()) return null
    return ladderRungs(m.groupValues[1].split("..").map { it.toInt() }, m.groupValues[2].toIntOrNull() ?: 1, v, line, r)
}

/** A ladder as written: `10..1`, `1..5..1`, `20..2:2`; rungs that are no ladder are joined with `+`. */
fun ladderText(rungs: List<Int>): String {
    if (rungs.size < 3) return rungs.joinToString("+")
    val diffs = rungs.zipWithNext { a, b -> b - a }
    val step = kotlin.math.abs(diffs[0])
    if (step == 0 || diffs.any { kotlin.math.abs(it) != step }) return rungs.joinToString("+")
    val ends = mutableListOf(rungs[0])
    for (i in 1 until rungs.size - 1) if ((diffs[i - 1] > 0) != (diffs[i] > 0)) ends += rungs[i]
    ends += rungs.last()
    return ends.joinToString("..") + (if (step > 1) ":$step" else "")
}

fun parseTarget(v: String, line: Int, r: Reporter): Target? {
    val s = v.lowercase()
    if (s == "?") return Target.Max
    Regex("""^\?(s|sec|min|h)$""").matchEntire(s)?.let { return Target.OpenTimed(if (it.groupValues[1] == "sec") "s" else it.groupValues[1]) }
    reTarget.matchEntire(s)?.let { return Target.Reps(s.toInt()) }
    reCap.matchEntire(s)?.let { return Target.Reps(it.groupValues[1].toInt(), it.groupValues[2].toDouble()) }
    reRange.matchEntire(s)?.let {
        val lo = it.groupValues[1].toInt()
        val hi = it.groupValues[2].toInt()
        if (lo >= hi) { r.error(line, "rep stages must go up: $v"); return null }
        return Target.Stages(lo, hi)
    }
    if (reComplex.matches(s)) return Target.Complex(s.split('+').map { it.toInt() })
    reLadder.matchEntire(s)?.let {
        val step = it.groupValues[2].toIntOrNull() ?: 1
        val rungs = ladderRungs(it.groupValues[1].split("..").map { n -> n.toInt() }, step, v, line, r) ?: return null
        val arg = it.groupValues[3]
        var rest: Pair<Duration, Duration?>? = null
        if (arg.isNotEmpty()) {
            rest = ladderRest(arg)
            if (rest == null) r.error(line, "bad ladder argument: ($arg), expected (r30s) or (r30..5s)")
        }
        return Target.Ladder(rungs, step, rest?.first, rest?.second)
    }
    Regex("""^rpe($NUM)$""").matchEntire(s)?.let { return Target.RpeTarget(it.groupValues[1].toDouble()) }
    reMyo.matchEntire(s)?.let {
        if (it.groupValues[1].isEmpty()) { r.error(line, "myo needs a target: myo10"); return null }
        val arg = it.groupValues[2]
        var rest: Duration? = null
        if (arg.isNotEmpty()) {
            rest = if (arg.startsWith("r")) parseDuration(arg.substring(1)) else null
            if (rest == null) r.error(line, "bad myo argument: ($arg), expected (r20s)")
        }
        return Target.Myo(it.groupValues[1].toInt(), rest)
    }
    Regex("""^($NUM)(s|sec|min|h)$""").matchEntire(s)?.let { return Target.Timed(parseDuration(s)!!.seconds) }
    Regex("""^($NUM)(m|km)$""").matchEntire(s)?.let {
        val n = it.groupValues[1].toDouble()
        return Target.Distance(if (it.groupValues[2] == "km") n * 1000 else n)
    }
    r.error(line, "bad set value: $v")
    return null
}

/** Index of the first `//` that is not inside `[ ]`, or -1. */
internal fun commentStart(s: String): Int {
    var depth = 0
    var i = 0
    while (i < s.length - 1) {
        when (s[i]) {
            '[' -> depth++
            ']' -> if (depth > 0) depth--
            '/' -> if (depth == 0 && s[i + 1] == '/') return i
        }
        i++
    }
    return -1
}

private val groupPrefix = Regex("""^([A-Z])\.\s+""")

fun parseExerciseLine(text: String, line: Int, r: Reporter): ExerciseLine? {
    var body = text.trim().removePrefix("- ").trim()
    val raw = body
    var comment: String? = null
    commentStart(body).takeIf { it >= 0 }?.let {
        comment = body.substring(it + 2).trim()
        body = body.substring(0, it).trim()
    }
    var result: Result? = null
    val bi = body.indexOf('[')
    if (bi >= 0) {
        val be = body.indexOf(']', bi)
        if (be < 0) { r.error(line, "missing ]"); return null }
        if (body.substring(be + 1).isNotBlank()) r.error(line, "text after ]: ${body.substring(be + 1).trim()}")
        result = parseResult(body.substring(bi + 1, be), line, r)
        body = body.substring(0, bi).trim()
    }
    var group: Char? = null
    groupPrefix.find(body)?.let {
        group = it.groupValues[1][0]
        body = body.substring(it.range.last + 1)
    }
    val alternatives = mutableListOf<ExerciseLine>()
    val ai = body.indexOf(" (")
    if (ai >= 0) {
        val ae = body.indexOf(')', ai)
        if (ae < 0) { r.error(line, "missing ) after alternatives"); return null }
        body.substring(ai + 2, ae).split('|').map { it.trim() }.forEach { alt ->
            if (alt.isEmpty()) r.error(line, "empty alternative")
            else parseAlternative(alt, line, r)?.let { alternatives += it }
        }
        body = body.substring(0, ai) + " " + body.substring(ae + 1)
    }
    val words = body.split(Regex("""\s+""")).filter { it.isNotEmpty() }
    val (name, tokenWords) = splitName(words, Place.LINE)
    if (name.isEmpty()) { r.error(line, "missing exercise name"); return null }
    if ('(' in name || ')' in name) r.error(line, "parentheses in a name; alternatives need a space before (")
    val run = readTokens(tokenWords, Place.LINE, line, r)
    val alts = alternatives.map { a ->
        a.copy(
            sets = a.sets ?: run.sets,
            settings = mergeSettings(a.settings, run.settings),
            tags = a.tags.ifEmpty { run.tags.toList() },
            load = a.load ?: Load.Working,
        )
    }
    return ExerciseLine(line, raw, group, name, alts, run.load, run.sets, run.settings, run.tags.toList(), comment, result)
}

private fun parseAlternative(text: String, line: Int, r: Reporter): ExerciseLine? {
    val words = text.split(Regex("""\s+"""))
    val (name, tokenWords) = splitName(words, Place.ALTERNATIVE)
    if (name.isEmpty()) { r.error(line, "alternative without a name: $text"); return null }
    val run = readTokens(tokenWords, Place.ALTERNATIVE, line, r)
    return ExerciseLine(line, text, null, name, emptyList(), run.load, run.sets, run.settings, run.tags.toList(), null, null)
}

/**
 * `nocount` and `noask` from a heading or log header, put on a line and its alternatives. A line marked
 * `count` stays hard sets (spec: Not counted).
 */
fun inheritHead(ex: ExerciseLine, noCount: Boolean, noAsk: Boolean): ExerciseLine {
    if (!noCount && !noAsk) return ex
    fun apply(s: Settings) = s.copy(noCount = (s.noCount || noCount) && !s.count, noAsk = s.noAsk || noAsk)
    return ex.copy(settings = apply(ex.settings), alternatives = ex.alternatives.map { it.copy(settings = apply(it.settings)) })
}

/** Fields set in [a] win over [b]. */
fun mergeSettings(a: Settings, b: Settings) = Settings(
    rest = a.rest ?: b.rest,
    tempo = a.tempo ?: b.tempo,
    jump = a.jump ?: b.jump,
    every = a.every ?: b.every,
    everyAll = a.everyAll || b.everyAll,
    cap = a.cap ?: b.cap,
    progression = a.progression ?: b.progression,
    tm = a.tm ?: b.tm,
    values = b.values + a.values,
    noDeload = a.noDeload || b.noDeload,
    noCount = a.noCount || b.noCount,
    noAsk = a.noAsk || b.noAsk,
    count = a.count || b.count,
)

private val reMarks = Regex("""^[ox]+$""")
private val reParts = Regex("""^\d+(\+\d+)+$""")

fun parseResult(text: String, line: Int, r: Reporter): Result {
    var body = text.trim()
    var note: String? = null
    body.indexOf("//").takeIf { it >= 0 }?.let {
        note = body.substring(it + 2).trim()
        body = body.substring(0, it).trim()
    }
    val words = body.split(Regex("""\s+""")).filter { it.isNotEmpty() }
    var i = 0
    fun looksLikeValue(w: String) = w.startsWith("@") || w.startsWith("#") || w.first().isDigit() || w.startsWith("-") ||
        reMarks.matches(w.substringBefore(',')) || w.startsWith("rpe") || w == "hold" || Regex("""^p\w+\.\d+$""").matches(w)
    while (i < words.size && !looksLikeValue(words[i].lowercase())) i++
    val substitute = words.subList(0, i).joinToString(" ").takeIf { it.isNotEmpty() }
    val loads = mutableListOf<Load>()
    val sets = mutableListOf<SetResult>()
    val rpe = mutableListOf<Double>()
    val tags = mutableListOf<String>()
    var hold = false
    var position: String? = null
    for (word in words.subList(i, words.size)) {
        val w = word.lowercase()
        when {
            w.startsWith("@") -> w.substring(1).split(',').forEach { v ->
                if (v.startsWith("bw")) parseLoad(v, line, r)?.let { loads += it }
                else v.toDoubleOrNull()?.let { loads += Load.Fixed(listOf(it)) } ?: r.error(line, "bad logged load: @$v")
            }
            w.startsWith("#") -> tags += w.substring(1)
            w == "hold" -> hold = true
            w.startsWith("rpe") -> w.substring(3).split(',').forEach { v ->
                v.toDoubleOrNull()?.let { rpe += it } ?: r.error(line, "bad rpe: $v")
            }
            Regex("""^p\w+\.\d+$""").matches(w) -> position = w.substring(1)
            else -> w.split(',').forEach { v -> parseSetResult(v, line, r)?.let { sets += it } }
        }
    }
    return Result(substitute, loads, sets, rpe, hold, position, tags, note)
}

private fun parseSetResult(v: String, line: Int, r: Reporter): SetResult? {
    if (v == "-") return SetResult.Missed
    if (v.toIntOrNull() != null) return SetResult.Reps(v.toInt())
    if (reParts.matches(v)) return SetResult.Parts(v.split('+').map { it.toInt() })
    if (".." in v) return loggedLadder(v, line, r)?.let { SetResult.Parts(it) } ?: run { r.error(line, "bad logged ladder: $v"); null }
    if (reMarks.matches(v)) return SetResult.MakeMiss(v)
    Regex("""^($NUM)(s|sec|min|h)$""").matchEntire(v)?.let { return SetResult.Timed(parseDuration(v)!!.seconds) }
    Regex("""^($NUM)(m|km)$""").matchEntire(v)?.let {
        val n = it.groupValues[1].toDouble()
        return SetResult.Distance(if (it.groupValues[2] == "km") n * 1000 else n)
    }
    r.error(line, "bad logged value: $v")
    return null
}
