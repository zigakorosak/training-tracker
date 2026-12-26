package training.syntax

// Parsed form of the files described in docs/syntax.md.
// The parser never throws on bad input: it keeps what it can and reports Diagnostics.

enum class Severity { ERROR, WARNING }

data class Diagnostic(val file: String, val line: Int, val message: String, val severity: Severity = Severity.ERROR) {
    override fun toString() = "$file:$line: ${severity.name.lowercase()}: $message"
}

/** Durations are kept in seconds. */
data class Duration(val seconds: Double)

sealed interface Load {
    /** `@`: working weight from history. */
    data object Working : Load

    /** `@100`, `@100,105,110`. */
    data class Fixed(val values: List<Double>) : Load

    /** `@70%`, `@110%sn`. */
    data class Percent(val percent: Double, val alias: String?) : Load

    /** `@70%,75%,80%`, `@65%sn,70%sn`: one percentage per set. */
    data class Percents(val values: List<Percent>) : Load

    /** `@bw`, `@bw+20`, `@bw-20`, `@bw65%`, `@bw65%+20`. [percent] is null for full bodyweight. */
    data class Bodyweight(val percent: Double?, val offset: Double) : Load

    /** `@rpe8`. */
    data class Rpe(val rpe: Double) : Load

    /** `@70%/+5%*2/60%`: per-micro values, `*N` already expanded, steps kept as written. */
    data class Wave(val steps: List<String>) : Load
}

sealed interface Target {
    /** `10`, `5rpe9`. */
    data class Reps(val reps: Int, val rpeCap: Double? = null) : Target

    /** `2-3`: rep stages. */
    data class Stages(val low: Int, val high: Int) : Target

    /** `1+2`: complex. */
    data class Complex(val parts: List<Int>) : Target

    /** `30s`, `20min`. */
    data class Timed(val seconds: Double) : Target

    /** `500m`. */
    data class Distance(val metres: Double) : Target

    /** `rpe8`: reps until RPE 8. */
    data class RpeTarget(val rpe: Double) : Target

    /** `myo10`, `myo10(r20s)`: rest-pause set with activation target. */
    data class Myo(val target: Int, val miniRest: Duration?) : Target

    /**
     * `20..1`, `1..5..1`, `20..2:2`, `10..1(r30..5s)`: a ladder, one set made of rungs done one after another.
     * [restFrom]..[restTo] is the rest between rungs, changing evenly from the first gap to the last; none = straight on.
     */
    data class Ladder(val rungs: List<Int>, val step: Int = 1, val restFrom: Duration? = null, val restTo: Duration? = null) : Target {
        /** Rest after rung [rung] (0-based), in whole seconds; 0 after the last rung or with no rest. */
        fun restAfter(rung: Int): Long {
            val gaps = rungs.size - 1
            val from = restFrom ?: return 0
            if (rung < 0 || rung >= gaps) return 0
            val to = restTo ?: from
            val f = if (gaps <= 1) 0.0 else rung.toDouble() / (gaps - 1)
            return kotlin.math.round(from.seconds + (to.seconds - from.seconds) * f).toLong().coerceAtLeast(0)
        }
    }

    /** `?`: as many reps as possible (`3x?`, or one set of `3x5,5,?`). */
    data object Max : Target

    /** `?min`, `?s`: open-ended time, stopped by hand (a warm-up as long as it takes); logged in [unit]. */
    data class OpenTimed(val unit: String) : Target
}

/**
 * `3x10`, `3x5,5,3`, `?x5`, `x8`.
 * [count] is null when open (`?x`) or not yet inherited; [inherited] marks `x8`.
 * [targets] has one value (all sets) or exactly [count] values.
 */
data class SetSpec(
    val count: Int?,
    val open: Boolean,
    val inherited: Boolean,
    val targets: List<Target>,
    val wave: List<String>? = null,
) {
    fun targetFor(set: Int): Target? = if (targets.size == 1) targets[0] else targets.getOrNull(set)
}

sealed interface SetResult {
    data class Reps(val reps: Int) : SetResult

    /** `10+5+3+1` (rest-pause), `2+1` (complex) or `6+12` (rounds + reps of an open group); the line's SetSpec says which. */
    data class Parts(val parts: List<Int>) : SetResult

    /** `ooo`, `oox`: make/miss per rep. */
    data class MakeMiss(val marks: String) : SetResult {
        val made get() = marks.count { it == 'o' }
    }

    data class Timed(val seconds: Double) : SetResult
    data class Distance(val metres: Double) : SetResult

    /** `-`: a planned set that was not done. */
    data object Missed : SetResult
}

/** Everything inside `[ ]` on a log line. */
data class Result(
    val substitute: String?,
    val loads: List<Load>,
    val sets: List<SetResult>,
    val rpe: List<Double>,
    val hold: Boolean,
    val position: String?,
    val tags: List<String>,
    val note: String?,
)

/** Tokens shared by exercise lines, headings and session headers. */
data class Settings(
    val rest: Duration? = null,
    val tempo: String? = null,
    val jump: Double? = null,
    val every: Duration? = null,
    val everyAll: Boolean = false,
    val cap: Duration? = null,
    val progression: String? = null,
    val tm: Double? = null,
    val values: Map<String, String> = emptyMap(),
    /** `nodeload`: keeps full dose and normal progression in a deload. */
    val noDeload: Boolean = false,
    /**
     * `nocount` (line, program heading, log date header or log preamble): training, but not hard sets; kept
     * out of hard-set volume and shown under all sets (spec: Not counted). A heading's applies to every line
     * below it that is not marked [count].
     */
    val noCount: Boolean = false,
    /** `noask` (line, program heading or log date header): the app ticks a set as planned without asking what was done. */
    val noAsk: Boolean = false,
    /** `count` (exercise line): hard sets even under a `nocount` heading or log header. */
    val count: Boolean = false,
)

data class ExerciseLine(
    val line: Int,
    val raw: String,
    val group: Char?,
    val name: String,
    val alternatives: List<ExerciseLine>,
    val load: Load?,
    val sets: SetSpec?,
    val settings: Settings,
    val tags: List<String>,
    val comment: String?,
    val result: Result?,
)

data class SettingLine(val line: Int, val key: String, val args: String) {
    /** `!tags Name #a #b` → Name to [a, b]; `!tags Name` → Name to [] (reset). */
    fun tags(): Pair<String, List<String>>? {
        if (key != "tags") return null
        val i = args.indexOf('#')
        val name = (if (i < 0) args else args.substring(0, i)).trim()
        val tags = if (i < 0) emptyList() else args.substring(i).split(Regex("""\s+""")).map { it.removePrefix("#").lowercase() }
        return name to tags
    }

    /** `!alias Name = a, b` → Name to [a, b]. */
    fun alias(): Pair<String, List<String>>? {
        if (key != "alias") return null
        val i = args.indexOf('=')
        if (i < 0) return args.trim() to emptyList()
        return args.substring(0, i).trim() to args.substring(i + 1).split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }
}

sealed interface Entry {
    val line: Int

    data class Exercise(val ex: ExerciseLine) : Entry {
        override val line get() = ex.line
    }

    data class Setting(val setting: SettingLine) : Entry {
        override val line get() = setting.line
    }

    data class Comment(override val line: Int, val text: String) : Entry
}

data class Session(
    val file: String,
    val line: Int,
    val date: Day,
    val name: String?,
    val deload: Boolean,
    val meso: Pair<Int, Int>?,
    val settings: Settings,
    val tags: List<String>,
    val entries: List<Entry>,
    /** `17:05-18:17` (or `17:05` while in progress) after the date: when the session started and ended. */
    val time: SessionTime? = null,
) {
    val exercises get() = entries.filterIsInstance<Entry.Exercise>().map { it.ex }
}

/** Clock times as minutes after midnight; [end] is null while the session is in progress. */
data class SessionTime(val start: Int, val end: Int?) {
    /** Length in minutes; a session past midnight wraps. */
    val minutes: Int? get() = end?.let { (it - start + 1440) % 1440 }

    override fun toString() = fmtClock(start) + (end?.let { "-" + fmtClock(it) } ?: "")

    companion object {
        private val re = Regex("""^(\d{1,2}):(\d{2})(?:-(\d{1,2}):(\d{2}))?$""")

        fun parse(s: String): SessionTime? {
            val m = re.matchEntire(s) ?: return null
            val g = m.groupValues
            fun mins(h: String, mm: String): Int? = if (h.toInt() < 24 && mm.toInt() < 60) h.toInt() * 60 + mm.toInt() else null
            val start = mins(g[1], g[2]) ?: return null
            if (g[3].isEmpty()) return SessionTime(start, null)
            return SessionTime(start, mins(g[3], g[4]) ?: return null)
        }
    }
}

fun fmtClock(minutes: Int) = (minutes / 60).toString().padStart(2, '0') + ":" + (minutes % 60).toString().padStart(2, '0')

data class ProgramSession(val line: Int, val name: String, val settings: Settings, val entries: List<Entry>) {
    val exercises get() = entries.filterIsInstance<Entry.Exercise>().map { it.ex }
}

/** [deloads] are the micros (1-based) marked `d` in a `x/x/x/d` heading pattern. */
data class Meso(
    val line: Int,
    val name: String,
    val micros: Int?,
    val settings: Settings,
    val sessions: List<ProgramSession>,
    val deloads: Set<Int> = emptySet(),
)

data class Program(val file: String, val preamble: Map<String, Any>, val mesos: List<Meso>) {
    val name get() = preamble["program"] as? String ?: file.substringAfterLast('/').removeSuffix(".md")
}

data class BodyEntry(val line: Int, val date: Day, val values: Map<String, Double>)
