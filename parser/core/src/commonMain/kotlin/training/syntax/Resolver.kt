package training.syntax

import kotlin.math.floor
import kotlin.math.round

// Works out the next session of a program from the program file and the logs
// (spec: Progression, History and jumps, Program structure, Settings changes).
// State is never stored: everything here is recomputed from the files.

/** Where the next session sits in the program; meso and micro are 1-based. */
data class Position(val meso: Int, val micro: Int, val session: String)

sealed interface ResolvedLoad {
    /** A load in the program unit. [how] says where it came from, for display. */
    data class Value(val kg: List<Double>, val how: String) : ResolvedLoad

    /** Picked on the day: first time, `@rpe`, or the needed value is missing. */
    /**
     * Picked on the day. [askJump] marks a progression that should go up but has no jump: the step the
     * lifter picks, divided by [jumpsPerStep], becomes the exercise's jump (spec: History and jumps).
     */
    data class Choose(val why: String, val askJump: Boolean = false, val jumpsPerStep: Int = 1) : ResolvedLoad
}

data class PrescribedLine(
    val source: ExerciseLine,
    val name: String,
    /** Sets for this micro, with the current rep stage filled in. */
    val sets: SetSpec?,
    /** Current stage reps when the line uses rep stages (`3x2-3`). */
    val stage: Int?,
    val load: ResolvedLoad?,
    val rest: Duration,
    val miniRest: Duration?,
    val jump: Double?,
    val progression: String,
    /** Position in a `steps` cycle (1-based) that this session uses. */
    val stepPosition: Int?,
    /** True when the load went up from the last session. */
    val progressed: Boolean,
    val last: HistoryRow?,
    val alternatives: List<PrescribedLine>,
    val notes: List<String>,
)

data class NextSession(
    val program: Program,
    val position: Position,
    val date: Day,
    /** Session-wide settings for the log header (spec: Resolved settings). */
    val rest: Duration,
    val progression: String,
    val bodyweight: Double?,
    /** True when [bodyweight] came from the preamble, not the body log; the log header then records `bw=`. */
    val bodyweightFromPreamble: Boolean,
    /** True when the program has waves, micro patterns or several mesos, so the header records `mesoM.N`. */
    val recordsPosition: Boolean,
    /** A deload session: scheduled by a `d` in the meso pattern, or asked for. */
    val deload: Boolean,
    val deloadProfile: DeloadProfile,
    val lines: List<PrescribedLine>,
    val notes: List<String>,
    /** `nocount` / `noask` on the session or meso heading: written on the log header. */
    val noCount: Boolean = false,
    val noAsk: Boolean = false,
)

/**
 * What a deload changes (preamble `deload: sets -50% load -10% pct -10%`):
 * set counts and kg loads scale by a percentage, percentage loads lose points.
 * Default: half the sets, same weights.
 */
data class DeloadProfile(val setsPercent: Double = -50.0, val loadPercent: Double = 0.0, val pctPoints: Double = 0.0) {
    fun sets(n: Int) = maxOf(1, floor(n * (1 + setsPercent / 100) + 0.5).toInt())

    override fun toString() = buildList {
        if (setsPercent != 0.0) add("sets ${fmtNum(setsPercent)}%")
        if (loadPercent != 0.0) add("load ${fmtNum(loadPercent)}%")
        if (pctPoints != 0.0) add("pct ${fmtNum(pctPoints)}%")
    }.joinToString(" ").ifEmpty { "no change" }

    companion object {
        fun parse(s: String?): DeloadProfile {
            if (s.isNullOrBlank()) return DeloadProfile()
            val w = s.lowercase().split(Regex("""\s+"""))
            fun value(key: String) = w.indexOf(key).takeIf { it >= 0 }?.let { w.getOrNull(it + 1) }?.removeSuffix("%")?.toDoubleOrNull() ?: 0.0
            return DeloadProfile(value("sets"), value("load"), value("pct"))
        }
    }
}

private const val FALLBACK_REST = 120.0
private const val FALLBACK_ROUND = 2.5
private const val FALLBACK_TM = 90.0
private const val FALLBACK_MYO_REST = 15.0

/** `!` settings in force on a date (spec: Settings changes). */
class LoggedSettings(ws: Workspace, date: Day) {
    val maxes = mutableMapOf<String, Pair<Double, Double?>>()
    val liftTm = mutableMapOf<String, Double>()
    val jumps = mutableMapOf<String, Double>()
    /** Key -> the name as written in the `!` line (aliases applied), for display. */
    val names = mutableMapOf<String, String>()
    var tm: Double? = null
    var rest: Duration? = null
    var progression: String? = null
    var unit: String? = null

    init {
        for (s in ws.sessions) {
            if (s.date > date) break
            for (e in s.entries) {
                val st = (e as? Entry.Setting)?.setting ?: continue
                apply(ws, st)
            }
        }
    }

    private fun apply(ws: Workspace, st: SettingLine) {
        val words = st.args.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        fun nameAndRest(): Pair<String, List<String>> {
            val i = words.indexOfFirst { it.first().isDigit() || Regex("""^[@jJ]\d""").containsMatchIn(it) }
            return if (i < 0) words.joinToString(" ") to emptyList()
            else words.subList(0, i).joinToString(" ") to words.subList(i, words.size).mapIndexed { j, w ->
                if (j == 0 && !w.first().isDigit()) w.substring(1) else w
            }
        }
        when (st.key) {
            "" -> { tm = null; rest = null; progression = null; unit = null }
            // `!all`: back to a clean slate: every logged max, tm, jump and fallback (aliases and tags in Workspace/Analysis)
            "all" -> { tm = null; rest = null; progression = null; unit = null; maxes.clear(); liftTm.clear(); jumps.clear() }
            "max" -> {
                val (name, rest) = nameAndRest()
                val k = ws.key(name)
                names[k] = ws.canonical(name)
                val v = rest.firstOrNull()?.toDoubleOrNull()
                if (v == null) maxes.remove(k) else maxes[k] = v to rest.getOrNull(1)?.let { pct(it) }
            }
            "tm" -> {
                val (name, rest) = nameAndRest()
                if (name.isEmpty()) tm = rest.firstOrNull()?.let { pct(it) }
                else rest.firstOrNull()?.let { pct(it) }?.let { liftTm[ws.key(name)] = it } ?: liftTm.remove(ws.key(name))
            }
            "jump" -> {
                val (name, rest) = nameAndRest()
                names[ws.key(name)] = ws.canonical(name)
                rest.firstOrNull()?.toDoubleOrNull()?.let { jumps[ws.key(name)] = it } ?: jumps.remove(ws.key(name))
            }
            "rest" -> rest = words.firstOrNull()?.let { parseDuration(it) }
            "progression" -> progression = words.firstOrNull()?.lowercase()?.removePrefix("p")
            "unit" -> unit = words.firstOrNull()
        }
    }

    private fun pct(s: String) = s.lowercase().removePrefix("tm").removeSuffix("%").toDoubleOrNull()
}

/** A progression name resolved to its rule. */
sealed interface Rule {
    data class Double(val jumps: Int, val jump: kotlin.Double?) : Rule
    data object Hold : Rule
    data class Steps(val name: String, val steps: List<Int>, val jump: kotlin.Double?) : Rule
}

internal fun resolveRule(p: String, preamble: Map<String, Any>, depth: Int = 0): Rule {
    val name = p.substringBefore('(').substringBefore('.').lowercase()
    val args = p.substringAfter('(', "").substringBefore(')')
    val argJump = Regex("""j($NUM)""").find(args)?.groupValues?.get(1)?.toDouble()
    name.toIntOrNull()?.let { return if (it == 0) Rule.Hold else Rule.Double(it, argJump) }
    when (name) {
        "double" -> return Rule.Double(1, argJump)
        "hold" -> return Rule.Hold
    }
    val def = preamble.list("progressions").map { it.trim() }
        .firstOrNull { it.substringBefore(' ').lowercase() == name }?.substringAfter(' ', "")
    if (def != null && depth < 4) {
        val words = def.trim().split(Regex("""\s+"""))
        val defJump = Regex("""^j($NUM)$""").let { re -> words.firstNotNullOfOrNull { re.matchEntire(it)?.groupValues?.get(1)?.toDouble() } }
        return when (words[0].lowercase()) {
            "steps" -> Rule.Steps(name, words.drop(1).mapNotNull { it.toIntOrNull() }, argJump ?: defJump)
            "double" -> Rule.Double(1, argJump ?: defJump)
            "hold" -> Rule.Hold
            else -> resolveRule(words[0], preamble, depth + 1)
        }
    }
    return Rule.Double(1, argJump)
}

class Resolver(val ws: Workspace, val program: Program) {
    private val pre = program.preamble

    private val preMaxes: Map<String, MaxEntry> =
        pre.list("maxes").mapNotNull { parseMaxEntry(it) }.associateBy { ws.key(it.name) }
    private val preJumps: Map<String, Double> =
        pre.list("jumps").mapNotNull { parseJumpEntry(it) }.associate { ws.key(it.first) to it.second }

    private fun preString(key: String) = pre[key] as? String

    /**
     * Rotation from the preamble, else the session names of the meso in file order. Plain text
     * (`rotation: A B`, as Obsidian may store it) splits on commas, else on spaces unless it is one session's name.
     */
    fun rotation(meso: Meso): List<String> = when (val r = pre["rotation"]) {
        is List<*> -> r.map { it.toString() }
        is String -> when {
            ',' in r -> r.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            meso.sessions.any { it.name.equals(r.trim(), ignoreCase = true) } -> listOf(r.trim())
            else -> r.trim().split(Regex("""\s+"""))
        }
        else -> meso.sessions.map { it.name }
    }

    /** How many micros a meso lasts: its `x`, else its longest wave, else open-ended (null). */
    fun microsOf(meso: Meso): Int? = meso.micros ?: meso.sessions.flatMap { it.exercises }
        .maxOfOrNull { ex -> maxOf((ex.load as? Load.Wave)?.steps?.size ?: 0, ex.sets?.wave?.size ?: 0) }?.takeIf { it > 0 }

    private val hasWaves = program.mesos.any { m -> m.sessions.any { s -> s.exercises.any { it.load is Load.Wave || it.sets?.wave != null } } }
    val recordsPosition = program.mesos.size > 1 || hasWaves || program.mesos.any { it.deloads.isNotEmpty() }
    val deloadProfile = DeloadProfile.parse(preString("deload"))
    /** Step that % and deload loads round to: preamble `round`, default 2.5. */
    val rounding = preString("round")?.toDoubleOrNull()?.takeIf { it > 0 } ?: FALLBACK_ROUND
    private fun roundLoad(v: Double) = round(v / rounding) * rounding

    /**
     * The next position. The last logged session whose name is in the rotation decides it;
     * `mesoM.N` on its header gives the micro (missing → meso 1, micro 1).
     */
    fun nextPosition(before: Day): Pair<Position, List<String>> {
        val notes = mutableListOf<String>()
        if (program.mesos.isEmpty()) return Position(1, 1, "") to listOf("program has no sessions")
        val names = program.mesos.flatMap { m -> rotation(m) }.map { it.lowercase() }.toSet()
        val last = ws.sessions.lastOrNull { it.date <= before && it.name?.lowercase() in names && trained(it) }
        if (last == null) {
            val first = rotation(program.mesos[0]).firstOrNull() ?: ""
            notes += "no logged session from this program yet: starting at the beginning"
            return Position(1, 1, first) to notes
        }
        var meso = last.meso?.first ?: 1
        var micro = last.meso?.second ?: 1
        val m = program.mesos.getOrElse(meso - 1) { program.mesos.last() }
        val rot = rotation(m)
        val i = rot.indexOfFirst { it.equals(last.name, ignoreCase = true) }
        var next = i + 1
        if (next >= rot.size) {
            next = 0
            micro++
            val len = microsOf(m)
            if (len != null && micro > len) {
                micro = 1
                meso++
                if (meso > program.mesos.size) {
                    notes += "program finished" + (preString("next")?.let { ": continue with $it" } ?: "; repeating the last meso")
                    meso = program.mesos.size
                }
            }
        }
        val rot2 = rotation(program.mesos[meso - 1])
        return Position(meso, micro, rot2[next.coerceAtMost(rot2.size - 1)]) to notes
    }

    /** [deload] forces (true) or suppresses (false) a deload; null follows the meso pattern. */
    fun next(date: Day, position: Position? = null, deload: Boolean? = null): NextSession {
        val (pos, posNotes) = position?.let { it to emptyList() } ?: nextPosition(date)
        val notes = posNotes.toMutableList()
        val meso = program.mesos[pos.meso - 1]
        val session = meso.sessions.firstOrNull { it.name.equals(pos.session, ignoreCase = true) }
        val logged = LoggedSettings(ws, date)
        val baseRest = meso.settings.rest ?: preString("rest")?.let { parseDuration(it) } ?: logged.rest ?: Duration(FALLBACK_REST)
        val baseProg = meso.settings.progression ?: preString("progression")?.removePrefix("p") ?: logged.progression ?: "double"
        val bwLog = ws.bodyweight(date)
        val bwPre = (meso.settings.values["bw"] ?: preString("bw"))?.toDoubleOrNull()
        val bw = bwLog ?: bwPre
        if (session == null) {
            notes += "session ${pos.session} not found in meso ${meso.name}"
            return NextSession(program, pos, date, baseRest, baseProg, bw, bwLog == null && bwPre != null, recordsPosition, false, deloadProfile, emptyList(), notes)
        }
        val sessionRest = session.settings.rest ?: baseRest
        val sessionProg = session.settings.progression ?: baseProg
        // `nodeload` on the session or meso heading keeps the whole day normal
        val isDeload = (deload ?: (pos.micro in meso.deloads)) && !session.settings.noDeload && !meso.settings.noDeload
        if (isDeload) notes += "deload: $deloadProfile"
        else if (deload != false && pos.micro in meso.deloads) notes += "deload week, but this session is marked nodeload"
        val ctx = Ctx(date, pos, meso, session, logged, bw, sessionRest, sessionProg, isDeload)
        // `nocount` and `noask` on the session or meso heading apply to every line below it; the log header records them
        val headNoCount = session.settings.noCount || meso.settings.noCount
        val headNoAsk = session.settings.noAsk || meso.settings.noAsk
        val lines = session.exercises.map { ex -> resolveLine(inheritHead(ex, headNoCount, headNoAsk), ctx) }
        return NextSession(program, pos, date, sessionRest, sessionProg, bw, bwLog == null && bwPre != null && lines.any { it.source.load is Load.Bodyweight }, recordsPosition, isDeload, deloadProfile, lines, notes, headNoCount, headNoAsk)
    }

    private class Ctx(
        val date: Day, val pos: Position, val meso: Meso, val session: ProgramSession,
        val logged: LoggedSettings, val bw: Double?, val rest: Duration, val progression: String,
        val deload: Boolean,
    )

    private fun resolveLine(ex: ExerciseLine, c: Ctx): PrescribedLine {
        val notes = mutableListOf<String>()
        val k = ws.key(ex.name)
        // deloaded lines never feed progression (a `nodeload` line in a deload session still does)
        val rows = history(ws, ex.name).filter { it.date <= c.date && (!it.session.deload || it.line.settings.noDeload) }
        val lineDeload = c.deload && !ex.settings.noDeload
        val last = rows.lastOrNull()
        val rest = ex.settings.rest ?: c.rest
        val progName = ex.settings.progression ?: c.progression
        val rule = resolveRule(progName, pre)
        val ruleJump = when (rule) { is Rule.Double -> rule.jump; is Rule.Steps -> rule.jump; else -> null }
        val jump = ex.settings.jump ?: ruleJump ?: c.session.settings.jump ?: c.meso.settings.jump ?: preJumps[k]
            ?: stickyJump(k, c.logged) ?: preString("jump")?.toDoubleOrNull()
        var sets = setsForMicro(ex.sets, c.pos.micro, ex.line, notes)
        val myo = sets?.targets?.firstOrNull() as? Target.Myo
        val miniRest = myo?.let { it.miniRest ?: Duration(FALLBACK_MYO_REST) }

        var stage: Int? = null
        var progressed = false
        var stepPos: Int? = null
        var load: ResolvedLoad? = when (val l = loadForMicro(ex.load, c.pos.micro)) {
            null -> null
            is Load.Fixed -> ResolvedLoad.Value(l.values, "fixed")
            is Load.Rpe -> ResolvedLoad.Choose("pick the weight for RPE ${fmtNum(l.rpe)}")
            is Load.Bodyweight -> c.bw?.let { bw ->
                ResolvedLoad.Value(listOf(bw * (l.percent ?: 100.0) / 100 + l.offset), "bodyweight ${fmtNum(bw)}")
            } ?: ResolvedLoad.Choose("no bodyweight logged yet")
            is Load.Percent -> percentLoad(if (lineDeload) l.copy(percent = l.percent + deloadProfile.pctPoints) else l, ex, c, notes)
            is Load.Percents -> {
                val each = l.values.map { p -> percentLoad(if (lineDeload) p.copy(percent = p.percent + deloadProfile.pctPoints) else p, ex, c, notes) }
                each.firstOrNull { it is ResolvedLoad.Choose }
                    ?: ResolvedLoad.Value(each.map { (it as ResolvedLoad.Value).kg.first() }, l.values.joinToString(", ") { fmtNum(it.percent) + "%" } + " of " + (each.first() as ResolvedLoad.Value).how.substringAfter(" of "))
            }
            is Load.Wave -> ResolvedLoad.Choose("bad wave")
            Load.Working -> {
                val stages = sets?.targets?.firstOrNull() as? Target.Stages
                if (last == null) { stage = stages?.low; ResolvedLoad.Choose("first time: pick a weight") }
                else {
                    val lastKg = topLoad(last)
                    if (lastKg == null) ResolvedLoad.Choose("last session has no load")
                    else when {
                        stages != null -> {
                            val (st, bump) = stageState(rows, stages)
                            stage = if (bump) stages.low else st
                            if (bump) stepUp(lastKg, jump, 1, notes).also { progressed = it.second }.first
                            else ResolvedLoad.Value(listOf(lastKg), "same weight, stage ${stage}")
                        }
                        rule is Rule.Hold -> ResolvedLoad.Value(listOf(lastKg), "hold")
                        rule is Rule.Steps -> {
                            val prev = last.line.result?.position?.substringAfter('.')?.toIntOrNull()
                            val hit = fullHit(last.line, sets)
                            val p = when {
                                prev == null -> 1
                                hit -> prev % rule.steps.size.coerceAtLeast(1) + 1
                                else -> prev
                            }
                            stepPos = p
                            val step = rule.steps.getOrNull(p - 1) ?: 0
                            if (prev == null || !hit) ResolvedLoad.Value(listOf(lastKg), if (prev == null) "start of ${rule.name}" else "repeat step $p")
                            else if (jump == null) ResolvedLoad.Choose("next weight? (no jump known for ${ex.name})", askJump = step > 0, jumpsPerStep = maxOf(1, step))
                            else {
                                progressed = step != 0
                                ResolvedLoad.Value(listOf(lastKg + step * jump), "step $p: ${if (step >= 0) "+" else ""}$step jump")
                            }
                        }
                        rule is Rule.Double && fullHit(last.line, sets) -> stepUp(lastKg, jump?.let { it * rule.jumps }, rule.jumps, notes).also { progressed = it.second }.first
                        else -> ResolvedLoad.Value(listOf(lastKg), if (last.line.result?.hold == true) "held last time" else "same weight")
                    }
                }
            }
        }
        if (stage != null && sets != null) sets = sets.copy(targets = listOf(Target.Reps(stage!!)))
        if (lineDeload) {
            val d = deloadProfile
            sets = sets?.let { s -> s.count?.let { n -> val m = d.sets(n); s.copy(count = m, targets = if (s.targets.size > 1) s.targets.take(m) else s.targets) } ?: s }
            if (progressed && last != null) {
                // no progression in a deload: back to the last weight (and the stage it was at)
                val lastKg = topLoad(last)!!
                load = ResolvedLoad.Value(listOf(lastKg), "last weight")
                progressed = false
                stepPos = null
                (ex.sets?.targets?.firstOrNull() as? Target.Stages)?.let { st -> stage = st.high; sets = sets?.copy(targets = listOf(Target.Reps(st.high))) }
            }
            if (load is ResolvedLoad.Value && d.loadPercent != 0.0 && ex.load !is Load.Percent && ex.load !is Load.Percents && ex.load !is Load.Bodyweight) {
                val v = load as ResolvedLoad.Value
                load = ResolvedLoad.Value(v.kg.map { roundLoad(it * (1 + d.loadPercent / 100)) }, "${v.how}, deload ${fmtNum(d.loadPercent)}%")
            }
        }
        val alts = ex.alternatives.map { resolveLine(it.copy(alternatives = emptyList()), c) }
        return PrescribedLine(ex, ex.name, sets, stage, load, rest, miniRest, jump, progName, stepPos, progressed, last, alts, notes)
    }

    private fun stepUp(lastKg: Double, jump: Double?, perStep: Int, notes: MutableList<String>): Pair<ResolvedLoad, Boolean> =
        if (jump == null) ResolvedLoad.Choose("next weight? last ${fmtNum(lastKg)}; no jump known", askJump = true, jumpsPerStep = perStep) to false
        else ResolvedLoad.Value(listOf(lastKg + jump), "+${fmtNum(jump)} from ${fmtNum(lastKg)}") to true

    private fun stickyJump(k: String, logged: LoggedSettings): Double? {
        val fromLines = ws.sessions.flatMap { s -> s.exercises.filter { ws.key(it.name) == k && it.settings.jump != null } }.lastOrNull()?.settings?.jump
        return logged.jumps[k] ?: fromLines
    }

    private fun percentLoad(l: Load.Percent, ex: ExerciseLine, c: Ctx, notes: MutableList<String>): ResolvedLoad {
        val k = ws.key(l.alias ?: ex.name)
        val pm = preMaxes[k]
        val max = pm?.load ?: c.logged.maxes[k]?.first
            ?: return ResolvedLoad.Choose("no max for ${ws.canonical(l.alias ?: ex.name)}: add !max")
        val tm = ex.settings.tm ?: c.session.settings.tm ?: c.meso.settings.tm
            ?: pm?.tm
            ?: c.logged.maxes[k]?.second ?: c.logged.liftTm[k]
            ?: preString("tm")?.removeSuffix("%")?.toDoubleOrNull() ?: c.logged.tm ?: FALLBACK_TM
        val kg = roundLoad(max * tm / 100 * l.percent / 100)
        return ResolvedLoad.Value(listOf(kg), "${fmtNum(l.percent)}% of ${fmtNum(max)} × tm ${fmtNum(tm)}%")
    }

    /** Replays every logged session with rep stages: returns the next stage and whether the load goes up. */
    private fun stageState(rows: List<HistoryRow>, range: Target.Stages): Pair<Int, Boolean> {
        var stage = range.low
        var bump = false
        for (r in rows) {
            val st = r.line.sets?.targets?.firstOrNull() as? Target.Stages
            if (st == null) { stage = range.low; bump = false; continue }
            if (bump) { stage = st.low; bump = false }
            stage = stage.coerceIn(st.low, st.high)
            val done = expandValues(r.line)
            val n = r.line.sets?.count ?: done.size
            val hit = r.line.result?.hold != true && done.size >= n && done.all { reps(it) >= stage }
            if (hit) { if (stage >= st.high) bump = true else stage++ }
        }
        return stage.coerceIn(range.low, range.high) to bump
    }

    private fun setsForMicro(spec: SetSpec?, micro: Int, line: Int, notes: MutableList<String>): SetSpec? {
        val wave = spec?.wave ?: return spec
        val r = Reporter("")
        var prev: SetSpec? = null
        for ((i, step) in wave.withIndex()) {
            val cur = if (step.startsWith("+") || step.startsWith("-")) prev?.let { relativeSets(it, step) }
            else parseSets(if ('x' in step.lowercase()) step else "${spec.count ?: 1}x$step", line, r)
            prev = cur ?: prev
            if (i == (micro - 1).coerceAtMost(wave.size - 1)) break
        }
        if (r.diagnostics.isNotEmpty()) notes += r.diagnostics.map { it.message }
        return prev?.copy(wave = null)
    }

    private fun relativeSets(prev: SetSpec, step: String): SetSpec {
        val d = parseTarget(step.substring(1), 0, Reporter("")) ?: return prev
        val sign = if (step.startsWith("-")) -1 else 1
        val t = prev.targets.map { t ->
            when {
                t is Target.Reps && d is Target.Reps -> t.copy(reps = t.reps + sign * d.reps)
                t is Target.Timed && d is Target.Timed -> Target.Timed(t.seconds + sign * d.seconds)
                t is Target.Distance && d is Target.Distance -> Target.Distance(t.metres + sign * d.metres)
                else -> t
            }
        }
        return prev.copy(targets = t)
    }

    private fun loadForMicro(load: Load?, micro: Int): Load? {
        if (load !is Load.Wave) return load
        val r = Reporter("")
        var cur: Load? = null
        for ((i, step) in load.steps.withIndex()) {
            cur = if ((step.startsWith("+") || step.startsWith("-")) && cur != null) relativeLoad(cur, step) else parseLoad(step, 0, r)
            if (i == (micro - 1).coerceAtMost(load.steps.size - 1)) break
        }
        return cur
    }

    /** On a % base `+5%` adds points; on a kg base `+5%` multiplies and `+5` adds kg. */
    private fun relativeLoad(prev: Load, step: String): Load {
        val sign = if (step.startsWith("-")) -1 else 1
        val body = step.substring(1)
        val pct = body.endsWith("%")
        val v = body.removeSuffix("%").toDoubleOrNull() ?: return prev
        return when (prev) {
            is Load.Percent -> prev.copy(percent = prev.percent + sign * v)
            is Load.Percents -> Load.Percents(prev.values.map { it.copy(percent = it.percent + sign * v) })
            is Load.Fixed -> Load.Fixed(prev.values.map { if (pct) roundLoad(it * (1 + sign * v / 100)) else it + sign * v })
            else -> prev
        }
    }
}

/** Logged set values with one value standing for every set. */
internal fun expandValues(ex: ExerciseLine): List<SetResult> {
    val res = ex.result ?: return emptyList()
    val n = ex.sets?.count
    return if (res.sets.size == 1 && n != null && n > 1) List(n) { res.sets[0] } else res.sets
}

/** Reps that count toward a target: the activation set of a rest-pause set, made reps of make/miss. */
internal fun reps(v: SetResult): Int = when (v) {
    is SetResult.Reps -> v.reps
    is SetResult.Parts -> v.parts.first()
    is SetResult.MakeMiss -> v.made
    else -> 0
}

/**
 * Did every set on this logged line reach [target] (spec: double progression)? `hold` means no.
 * The target defaults to the line's own; the resolver passes the current program's, so a changed
 * target, or a legacy line that wrote what was done as its prescription, is judged against the plan.
 */
fun fullHit(ex: ExerciseLine, target: SetSpec? = ex.sets): Boolean {
    val spec = target ?: return false
    val res = ex.result ?: return false
    if (res.hold) return false
    val n = spec.count ?: return false
    // only max-rep sets: nothing to reach, so no automatic step up
    if (spec.targets.all { it is Target.Max || it is Target.OpenTimed }) return false
    val done = expandValues(ex)
    if (done.size < n) return false
    return done.withIndex().all { (i, v) ->
        when (val t = spec.targetFor(i)) {
            is Target.Reps -> reps(v) >= t.reps
            is Target.Myo -> reps(v) >= t.target
            is Target.Ladder -> when (v) {
                is SetResult.Parts -> v.parts.size >= t.rungs.size && t.rungs.withIndex().all { (k, n) -> v.parts[k] >= n }
                is SetResult.Reps -> t.rungs.size == 1 && v.reps >= t.rungs[0]
                else -> false
            }
            is Target.Max -> reps(v) >= 1 // a max-rep set among others counts once it's done
            is Target.Complex -> when (v) {
                is SetResult.MakeMiss -> 'x' !in v.marks
                is SetResult.Parts -> v.parts.sum() >= t.parts.sum()
                else -> false
            }
            is Target.Timed -> v is SetResult.Timed && v.seconds >= t.seconds
            is Target.OpenTimed -> v is SetResult.Timed
            is Target.Distance -> v is SetResult.Distance && v.metres >= t.metres
            else -> false
        }
    }
}

/** Heaviest logged load on a line, or null. Bodyweight loads keep their offset only. */
internal fun topLoad(row: HistoryRow): Double? =
    row.line.result?.loads?.mapNotNull { (it as? Load.Fixed)?.values?.maxOrNull() }?.maxOrNull()

fun fmtNum(v: Double) = if (v == v.toLong().toDouble()) v.toLong().toString() else ((round(v * 100) / 100).toString())
