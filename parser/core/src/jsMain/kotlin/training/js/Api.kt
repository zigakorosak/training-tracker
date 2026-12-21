@file:OptIn(ExperimentalJsExport::class)
@file:JsExport

package training.js

import training.syntax.*

// The API the Obsidian plugin uses (tracker/obsidian). Plain classes of strings, numbers and arrays,
// so the TypeScript side needs no Kotlin types. Numbers only: nothing here labels a lift as stalled.

class Problem(val file: String, val line: Int, val error: Boolean, val message: String)

class ProgramInfo(val file: String, val name: String)

class LineView(
    val group: String,
    val name: String,
    val sets: String,
    /** "82.5 kg", "?" when the app would ask, "" when the line has no load. */
    val load: String,
    /** Where the load came from ("+2.5 from 80") or why it is open ("first time: pick a weight"). */
    val how: String,
    /** Rest or clock, mini-set rest, stage, step. */
    val details: Array<String>,
    /** "13 Jan: [@80 8,8,7]", or "" with no history. */
    val last: String,
    val alternatives: Array<String>,
    val notes: Array<String>,
)

class NextView(
    val program: String,
    val session: String,
    val meso: Int,
    val micro: Int,
    val deload: Boolean,
    val date: String,
    val notes: Array<String>,
    val lines: Array<LineView>,
    /** The session as a log block to fill in, as the app would write it before results. */
    val logText: String,
    /** Every session of this meso, to train another one instead. */
    val sessions: Array<String>,
    /** The session the program has up next (differs from [session] when another one was chosen). */
    val due: String,
)

class ExerciseInfo(val name: String, val last: String, val sessions: Int, val bestE1rm: Double)

class HistoryItem(val date: String, val result: String, val best: String, val e1rm: Double, val counted: Boolean)

/**
 * Volume for a range: [periods] (first day of each column), [tags] with [counts] (tags x periods, row by row)
 * and each tag's [numbers] (latest, average or total as asked), [describe] ("Weekly · last 8 weeks") and
 * [numberLabel] ("average per week").
 */
class VolumeView(
    val periods: Array<String>, val tags: Array<String>, val counts: Array<IntArray>, val numbers: Array<String>,
    val untagged: Array<String>, val describe: String, val numberLabel: String,
    /** With all sets: each row's `nocount` sets per period (empty arrays otherwise); [numbers] then count both. */
    val easy: Array<IntArray>,
)

/** The body log [text] (null: no file yet) with today's [bw] added in its bw column (spec: Body log). */
fun addBodyweightText(text: String?, date: String, bw: Double): String? = Day.parse(date)?.let { addBodyweight(text, it, bw) }

/**
 * The body log [text] with an entry for [date]: [names] and [values] side by side (spec: Body measurements log).
 * Null when the date is bad, nothing is given or a name is not a word.
 */
fun addBodyText(text: String?, date: String, names: Array<String>, values: DoubleArray): String? {
    val d = Day.parse(date) ?: return null
    if (names.isEmpty() || names.size != values.size || !names.all { isBodyColumn(it) }) return null
    return addBodyEntry(text, d, names.indices.associate { names[it] to values[it] })
}

/** "Bodyweight", "Waist", … for a body log column. */
fun bodyLabelOf(name: String): String = bodyLabel(name)

/** "kg", "cm", "bpm", "h", or "" for a custom column. */
fun bodyUnitOf(name: String): String = bodyUnit(name)

/** True for a usable body log column name: a letter, then letters or digits. */
fun isBodyName(name: String): Boolean = isBodyColumn(name)

/** One body measurement: [dates] (YYYY-MM-DD) and [values] side by side, oldest first. */
class BodySeriesView(val name: String, val label: String, val unit: String, val dates: Array<String>, val values: DoubleArray)

/** Everything in a data folder. [paths] are relative to it (`logs/2026-01-05.md`); [texts] are the file contents. */
/** A stretch of training from one program; [program] is null when grouped by session name only. */
class RunView(val label: String, val program: String?, val from: String, val to: String, val sessions: Int)

class TrainingData(paths: Array<String>, texts: Array<String>) {
    private val files = paths.indices.associate { paths[it] to texts[it] }
    private val ws = Workspace.load(files)

    val problems: Array<Problem> = ws.diagnostics.map { Problem(it.file, it.line, it.severity == Severity.ERROR, it.message) }.toTypedArray()

    val summary: String = "${ws.sessions.size} sessions, ${ws.programs.size} programs, ${ws.body.size} body entries"

    fun programs(): Array<ProgramInfo> = ws.programs.map { ProgramInfo(it.file, it.name) }.toTypedArray()

    /** The program to show first: the one whose session was logged last, else the first. */
    fun defaultProgram(): String? {
        val last = ws.sessions.lastOrNull { s -> s.name != null && ws.programs.any { p -> p.mesos.any { m -> m.sessions.any { it.name.equals(s.name, true) } } } }?.name
        return (ws.programs.firstOrNull { p -> p.mesos.any { m -> m.sessions.any { it.name.equals(last, true) } } } ?: ws.programs.firstOrNull())?.file
    }

    /** Next session of [programFile] on [date] (YYYY-MM-DD); null for an unknown program or date. */
    fun next(programFile: String, date: String): NextView? = nextAs(programFile, date, "")

    /**
     * Like [next], with [session] (a session of the same meso; "" for the one due) in place of the one
     * due: same meso and micro, its own weights.
     */
    fun nextAs(programFile: String, date: String, session: String): NextView? {
        val program = ws.programs.firstOrNull { it.file == programFile } ?: return null
        val day = Day.parse(date) ?: return null
        val resolver = Resolver(ws, program)
        val due = resolver.nextPosition(day).first
        val names = program.mesos.getOrNull(due.meso - 1)?.sessions?.map { it.name } ?: emptyList()
        val chosen = names.firstOrNull { it.equals(session, ignoreCase = true) }
        val n = if (chosen == null || chosen.equals(due.session, ignoreCase = true)) resolver.next(day) else resolver.next(day, due.copy(session = chosen))
        val lines = n.lines.map { p ->
            val (load, how) = when (val l = p.load) {
                is ResolvedLoad.Value -> l.kg.joinToString(" / ") { fmtNum(it) } + " kg" to l.how
                is ResolvedLoad.Choose -> "?" to l.why
                null -> "" to ""
            }
            val details = buildList {
                val every = p.source.settings.every
                add(if (every != null) "every ${fmtDuration(every)}" else "rest ${fmtDuration(p.rest)}")
                p.source.settings.cap?.let { add("cap ${fmtDuration(it)}") }
                p.miniRest?.let { add("mini-sets ${fmtDuration(it)}") }
                p.stage?.let { add("stage $it") }
                p.stepPosition?.let { add("step $it") }
                p.source.settings.tempo?.let { add("tempo $it") }
            }
            LineView(
                group = p.source.group?.toString() ?: "",
                name = p.name,
                sets = setsText(p.sets),
                load = load,
                how = how,
                details = details.toTypedArray(),
                last = p.last?.let { r -> "${r.date}: " + (r.line.result?.let(::renderResult) ?: "") + if (r.counted) "" else " (start here)" } ?: "",
                alternatives = p.alternatives.map { a -> a.name + ((a.load as? ResolvedLoad.Value)?.let { " " + fmtNum(it.kg.first()) + " kg" } ?: "") }.toTypedArray(),
                notes = p.notes.toTypedArray(),
            )
        }
        return NextView(
            program = program.name,
            session = n.position.session,
            meso = n.position.meso,
            micro = n.position.micro,
            deload = n.deload,
            date = date,
            notes = n.notes.toTypedArray(),
            lines = lines.toTypedArray(),
            logText = renderSession(n, n.lines.map { templateResult(it) }),
            sessions = names.toTypedArray(),
            due = due.session,
        )
    }

    fun exercises(): Array<ExerciseInfo> = loggedExercises(ws).map { (name, last) ->
        val rows = history(ws, name).filter { it.counted }
        ExerciseInfo(name, last.toString(), rows.size, rows.mapNotNull { it.best?.e1rm }.maxOrNull() ?: 0.0)
    }.toTypedArray()

    /** Every logged line of one exercise, oldest first. */
    fun history(name: String): Array<HistoryItem> = history(ws, name).map { r ->
        HistoryItem(
            date = r.date.toString(),
            result = r.line.result?.let(::renderResult) ?: "",
            best = r.best?.let { "${fmtNum(it.load)} kg x ${it.reps}" } ?: "",
            e1rm = r.best?.e1rm ?: 0.0,
            counted = r.counted,
        )
    }.toTypedArray()

    fun canonical(name: String): String = ws.canonical(name)

    /**
     * Working sets per muscle tag: a column per [period] (day, week, month) over the last [length] [unit]s
     * ending [endDate] (0: since the first log), with each muscle's [number] (latest, average, total).
     * [all]: hard and `nocount` sets; otherwise hard sets only. Shared with the app (VolumeRange), so both count the same.
     */
    fun volume(endDate: String, period: String, length: Int, unit: String, number: String, all: Boolean): VolumeView {
        val end = Day.parse(endDate) ?: return VolumeView(emptyArray(), emptyArray(), emptyArray(), emptyArray(), emptyArray(), "", "", emptyArray())
        val range = VolumeRange(VolumePeriod.of(period), length, VolumePeriod.of(unit), VolumeNumber.of(number))
        val t = volumeTable(ws, range, end, withEasy = all)
        return VolumeView(
            t.periods.map { it.toString() }.toTypedArray(),
            t.rows.map { it.tag }.toTypedArray(),
            t.rows.map { it.counts.toIntArray() }.toTypedArray(),
            t.rows.map { fmtNum(range.number.of(if (all) it.totals else it.counts)) }.toTypedArray(),
            t.untagged.map { "${it.first} (${it.second})" }.toTypedArray(),
            range.describe(),
            range.number.describe(range.period, false),
            t.rows.map { r -> IntArray(t.periods.size) { r.easy.getOrElse(it) { 0 } } }.toTypedArray(),
        )
    }

    /** The end of the range [n] ranges after the one ending [endDate] (whole periods, months do not drift). */
    fun shiftVolumeEnd(endDate: String, length: Int, unit: String, n: Int): String {
        val end = Day.parse(endDate) ?: return endDate
        return VolumeRange(VolumePeriod.WEEK, length, VolumePeriod.of(unit), VolumeNumber.LATEST).shiftEnd(end, n.toLong()).toString()
    }

    /** The latest bodyweight on or before [date] in the body log, or null. */
    fun latestBodyweight(date: String): Double? = Day.parse(date)?.let { ws.bodyweight(it) }

    /** Every body measurement with a value, bodyweight first. */
    fun body(): Array<BodySeriesView> = bodySeries(ws).map { b ->
        BodySeriesView(b.name, b.label, b.unit, b.points.map { it.first.toString() }.toTypedArray(), b.points.map { it.second }.toDoubleArray())
    }.toTypedArray()

    /** The last week with any logged sets (YYYY-MM-DD of its Monday), or null. */
    fun lastVolumeWeek(): String? = weeklyVolume(ws).lastOrNull()?.week?.toString()

    /** Program runs, newest first: suggested ranges for a combined log. */
    fun runs(): Array<RunView> = programRuns(ws).reversed().map {
        RunView(it.label, it.program, it.from.toString(), it.to.toString(), it.sessions)
    }.toTypedArray()

    fun firstLogDay(): String? = ws.sessions.firstOrNull()?.date?.toString()
    fun lastLogDay(): String? = ws.sessions.lastOrNull()?.date?.toString()

    /** Null when a date does not parse. */
    fun combinedLog(from: String, to: String, today: String): String? {
        val f = Day.parse(from) ?: return null
        val t = Day.parse(to) ?: return null
        return training.syntax.combinedLog(ws, files, f, t, Day.parse(today) ?: t)
    }

    fun combinedLogPath(from: String, to: String): String? {
        val f = Day.parse(from) ?: return null
        val t = Day.parse(to) ?: return null
        return training.syntax.combinedLogPath(f, t)
    }
}

/** A log line as fill-in fields (see training.syntax.FormLine). */
class FormLineView(
    val line: Int,
    val group: String,
    val name: String,
    val sets: String,
    val count: Int,
    val open: Boolean,
    val targets: Array<String>,
    val quick: Array<String>,
    val weighted: Boolean,
    val numeric: Boolean,
    val load: String,
    val values: Array<String>,
)

class FormSessionView(val line: Int, val title: String, val lines: Array<FormLineView>)

/** Every session of a log file's text as fill-in fields. */
fun logFormOf(text: String, file: String): Array<FormSessionView> = logForm(text, file).map { s ->
    FormSessionView(s.line, s.title, s.lines.map { l ->
        FormLineView(l.line, l.group, l.name, l.sets, l.count, l.open, l.targets.toTypedArray(), l.quick.toTypedArray(),
            l.weighted, l.numeric, l.load, l.values.toTypedArray())
    }.toTypedArray())
}.toTypedArray()

class FillView(val text: String?, val error: String?)

/**
 * The log file [text] with the brackets of the given lines filled in (parallel arrays: line, exercise name,
 * load, set values). [FillView.error] says why nothing can be written, e.g. the file changed under the form.
 */
fun fillLogText(text: String, file: String, lines: IntArray, names: Array<String>, loads: Array<String>, values: Array<Array<String>>): FillView {
    val r = fillLog(text, file, lines.indices.map { LineEdit(lines[it], names[it], loads[it], values[it].toList()) })
    return FillView(r.text, r.error)
}
