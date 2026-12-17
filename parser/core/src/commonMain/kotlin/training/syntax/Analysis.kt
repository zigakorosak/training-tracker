package training.syntax

// Read-only views over a Workspace. These only report numbers: they never label a lift as
// stalled or suggest a change (see spec, Progression: "The parser never flags stalls").

/** Sets actually done on a log line: one value = every set, N values = N sets; a myo set counts [myoWeight]. */
fun setsDone(ex: ExerciseLine, myoWeight: Int = 3): Int {
    val res = ex.result ?: return 0
    val spec = ex.sets
    val n = when {
        res.sets.isEmpty() -> 0
        res.sets.size == 1 && res.sets[0] != SetResult.Missed && spec?.count != null -> spec.count
        else -> res.sets.count { it != SetResult.Missed }
    }
    val myo = spec?.targets?.any { it is Target.Myo } == true
    return if (myo) n * myoWeight else n
}

/**
 * Working sets of one period: [week] is the period's first day (a Monday for weeks). [sets] and [untagged]
 * are hard sets; [easy] and [easyUntagged] the sets of `nocount` lines, kept apart for an all-sets view.
 */
data class WeekVolume(
    val week: Day,
    val sets: Map<String, Int>,
    val untagged: Map<String, Int>,
    val easy: Map<String, Int> = emptyMap(),
    val easyUntagged: Map<String, Int> = emptyMap(),
)

/** Working sets per muscle tag per week (Monday start). */
fun weeklyVolume(ws: Workspace): List<WeekVolume> = volume(ws) { it.weekStart() }

/**
 * Working sets per muscle tag per period; [period] maps a day to the first day of its period
 * (`{ it }` for days, `Day::weekStart`, `Day::monthStart`).
 * Tags come from log lines and `!tags` settings and are sticky per exercise; exercises never tagged
 * in the logs fall back to the tags of the same exercise in a program file. `#none` = counts nowhere.
 */
fun volume(ws: Workspace, period: (Day) -> Day): List<WeekVolume> {
    val programTags = mutableMapOf<String, List<String>>()
    for (p in ws.programs) for (m in p.mesos) for (s in m.sessions) for (ex in s.exercises) {
        if (ex.tags.isNotEmpty()) {
            val tags = ex.tags.filter { it != "none" }
            programTags[ws.key(ex.name)] = tags
            for (a in ex.alternatives) programTags.getOrPut(ws.key(a.name)) { a.tags.filter { it != "none" } }
        }
    }
    val sticky = mutableMapOf<String, List<String>>()
    class Acc { val sets = mutableMapOf<String, Int>(); val untagged = mutableMapOf<String, Int>(); val easy = mutableMapOf<String, Int>(); val easyUntagged = mutableMapOf<String, Int>() }
    val weeks = mutableMapOf<Long, Acc>()
    for (s in ws.sessions) for (entry in s.entries) {
        if ((entry as? Entry.Setting)?.setting?.key == "all") sticky.clear()
        (entry as? Entry.Setting)?.setting?.tags()?.let { (name, tags) ->
            val k = ws.key(name)
            when {
                tags.isEmpty() -> sticky.remove(k)
                tags == listOf("none") -> sticky[k] = emptyList()
                else -> sticky[k] = tags
            }
        }
        val ex = (entry as? Entry.Exercise)?.ex ?: continue
        val name = ex.result?.substitute ?: ex.name
        val k = ws.key(name)
        if (ex.tags.isNotEmpty() && ex.result?.substitute == null) {
            sticky[k] = if (ex.tags == listOf("none")) emptyList() else ex.tags
        }
        if (!counts(s, ex)) continue
        val n = setsDone(ex)
        if (n == 0) continue
        val tags = sticky[k] ?: programTags[k]
        val acc = weeks.getOrPut(period(s.date).epochDay) { Acc() }
        // a nocount line is training, just not hard sets
        val hard = !ex.settings.noCount
        val tagged = if (hard) acc.sets else acc.easy
        val untagged = if (hard) acc.untagged else acc.easyUntagged
        if (tags == null) untagged[ws.canonical(name)] = (untagged[ws.canonical(name)] ?: 0) + n
        for (t in tags ?: emptyList()) tagged[t] = (tagged[t] ?: 0) + n
    }
    return weeks.entries.sortedBy { it.key }.map { (e, v) -> WeekVolume(Day.fromEpochDay(e), v.sets, v.untagged, v.easy, v.easyUntagged) }
}

data class SetPoint(val load: Double, val reps: Int) {
    /** Epley; a single is its own max. */
    val e1rm: Double get() = if (reps <= 1) load else load * (1 + reps / 30.0)
}

/**
 * A logged line was done when at least one set has a value. A bracket with only a load (`[@100]`, as a
 * new log is written) or only sets not done (`[@100 -,-,-]`) is a plan or a skipped line: no history.
 */
fun done(ex: ExerciseLine) = ex.result?.sets?.any { it != SetResult.Missed } == true

/**
 * A session was trained unless it has exercise lines and none was done: a log created and never filled
 * in is still a plan. A bare header (`# 2026-01-08 B`) still marks that session as done.
 */
fun trained(s: Session) = s.exercises.isEmpty() || s.exercises.any { done(it) }

/**
 * False in a `nocount` session (log date header or log preamble): it sets working weights but is not
 * training (spec: Not counted). A `nocount` line is training that is not hard sets: it counts here and
 * only leaves the hard-set volume.
 */
@Suppress("UNUSED_PARAMETER")
fun counts(s: Session, ex: ExerciseLine) = !s.settings.noCount

/** [best] is null on rows that are not [counted]: they never make a best set or an estimated 1RM. */
data class HistoryRow(val date: Day, val session: Session, val line: ExerciseLine, val best: SetPoint?, val counted: Boolean = true)

/**
 * Every logged line for one exercise (aliases applied), with its best set by estimated 1RM.
 * A `nocount` line with a plain load and no result (`Bench press @80 nocount`) stands for "start here":
 * it gets a held result at that load, so the next session repeats it.
 */
fun history(ws: Workspace, exercise: String): List<HistoryRow> {
    val k = ws.key(exercise)
    return ws.sessions.flatMap { s ->
        s.exercises.filter { ws.key(it.result?.substitute ?: it.name) == k }.mapNotNull { ex ->
            val counted = counts(s, ex)
            val line = when {
                done(ex) -> ex
                (!counted || ex.settings.noCount) && (ex.load is Load.Fixed || ex.load is Load.Bodyweight || ex.result?.loads?.isNotEmpty() == true) -> {
                    val loads = ex.result?.loads?.takeIf { it.isNotEmpty() } ?: listOf(ex.load!!)
                    ex.copy(result = Result(null, loads, emptyList(), emptyList(), hold = true, position = null, tags = emptyList(), note = null))
                }
                else -> return@mapNotNull null
            }
            HistoryRow(s.date, s, line, if (counted) bestSet(ws, s.date, line) else null, counted)
        }
    }
}

/** Every exercise with a logged line (canonical names), most recently done first. */
fun loggedExercises(ws: Workspace): List<Pair<String, Day>> {
    val last = linkedMapOf<String, Pair<String, Day>>()
    for (s in ws.sessions) for (ex in s.exercises) {
        if (!done(ex) && counts(s, ex) && !ex.settings.noCount) continue
        val name = ws.canonical(ex.result?.substitute ?: ex.name)
        last.remove(name.lowercase()) // re-insert, so the same day keeps log order
        last[name.lowercase()] = name to s.date
    }
    return last.values.reversed().sortedByDescending { it.second.epochDay }
}

/** Absolute load for each logged set; bodyweight loads use the body log. */
fun setPoints(ws: Workspace, date: Day, ex: ExerciseLine): List<SetPoint> {
    val res = ex.result ?: return emptyList()
    val spec = ex.sets
    val values = if (res.sets.size == 1 && (spec?.count ?: 1) > 1) List(spec!!.count!!) { res.sets[0] } else res.sets
    val complex = spec?.targets?.any { it is Target.Complex } == true
    return values.mapIndexedNotNull { i, v ->
        val load = loadValue(ws, date, res.loads.getOrNull(i) ?: res.loads.lastOrNull()) ?: return@mapIndexedNotNull null
        val reps = when (v) {
            is SetResult.Reps -> v.reps
            is SetResult.Parts -> if (complex) 1 else v.parts.first()
            is SetResult.MakeMiss -> if (v.made > 0) 1 else 0
            else -> return@mapIndexedNotNull null
        }
        if (reps <= 0) null else SetPoint(load, reps)
    }
}

fun bestSet(ws: Workspace, date: Day, ex: ExerciseLine): SetPoint? = setPoints(ws, date, ex).maxByOrNull { it.e1rm }

private fun loadValue(ws: Workspace, date: Day, l: Load?): Double? = when (l) {
    is Load.Fixed -> l.values.firstOrNull()
    is Load.Bodyweight -> ws.bodyweight(date)?.let { bw -> bw * (l.percent ?: 100.0) / 100 + l.offset }
    else -> null
}
