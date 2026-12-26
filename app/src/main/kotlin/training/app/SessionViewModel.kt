package training.app

import android.app.Application
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import training.syntax.*
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * One set as shown on screen: what was lifted and done, as text the log syntax understands.
 * On a ladder line (`1x10..1`) each rung is an entry of its own: [ladder] is the set it belongs to, [rung] its place.
 */
data class SetEntry(val load: String, val value: String, val done: Boolean = false, val ladder: Int? = null, val rung: Int? = null) {
    /** The round this entry is part of: its set, or for a rung its ladder. */
    fun round(index: Int) = ladder ?: index
}

/** The ladder of line [p]'s set [set], or null when the line has none. */
fun ladderOf(p: PrescribedLine, set: Int): Target.Ladder? = p.sets?.targetFor(set) as? Target.Ladder

/** "Set 2 of 3", or for a ladder "Rung 3 of 10" (plus "· ladder 1 of 2" when there are more). */
fun setLabel(p: PrescribedLine, l: LineState, k: Int): String {
    val e = l.sets[k]
    val ladder = e.ladder ?: return "Set ${k + 1} of ${l.sets.size}"
    val rungs = l.sets.count { it.ladder == ladder }
    val ladders = l.sets.mapNotNull { it.ladder }.distinct().size
    return "Rung ${(e.rung ?: 0) + 1} of $rungs" + if (ladders > 1) " · ladder ${ladder + 1} of $ladders" else ""
}

data class LineState(
    val sets: List<SetEntry>,
    val hold: Boolean = false,
    val note: String = "",
    /** Parse problem in what was entered, shown on the card. */
    val error: String? = null,
)

/** One set to do: [set] of line [line]. */
data class Step(val line: Int, val set: Int)

/** Consecutive lines with the same letter: a superset (or one line on its own). */
fun blocks(next: NextSession): List<IntRange> {
    val lines = next.lines
    val out = mutableListOf<IntRange>()
    var i = 0
    while (i < lines.size) {
        val g = lines[i].source.group
        var end = i + 1
        if (g != null) while (end < lines.size && lines[end].source.group == g) end++
        out += i until end
        i = end
    }
    return out
}

/**
 * The sets not done yet, in the order to do them: a line's sets one after another, a superset round by
 * round (A1, A2, A1, A2, …). Blocks in [skipped] (by first line) go last, in the order they were skipped.
 */
fun focusSteps(s: Screen.Session, skipped: List<Int> = emptyList()): List<Step> {
    fun stepsOf(block: IntRange): List<Step> {
        val rounds = block.maxOf { j -> s.lines[j].sets.withIndex().maxOfOrNull { (k, e) -> e.round(k) + 1 } ?: 0 }
        // a round: each line's entries of that round in order (one set, or every rung of a ladder)
        return (0 until rounds).flatMap { k ->
            block.flatMap { j -> s.lines[j].sets.withIndex().filter { (i, e) -> e.round(i) == k && !e.done }.map { Step(j, it.index) } }
        }
    }
    val bs = blocks(s.next)
    return bs.filter { it.first !in skipped }.flatMap(::stepsOf) +
        skipped.mapNotNull { f -> bs.firstOrNull { it.first == f } }.flatMap(::stepsOf)
}

/** One program on the home screen, with its next session. */
data class ProgramCard(
    val file: String,
    val name: String,
    val session: String,
    val meso: Int,
    val micro: Int,
    val deload: Boolean,
    val lastDone: Day?,
    val inProgress: Boolean,
    /** The program has ended and its preamble names the next one: (file, name). */
    val continueWith: Pair<String, String>? = null,
)

sealed interface Screen {
    data object PickFolder : Screen
    data object NeedPermission : Screen
    data object Loading : Screen
    data class Problem(val message: String) : Screen
    /**
     * One program at a time ([selected], picked among [programs]), bodyweight and history.
     * [maxesHint]: the session just saved ended a wave, so the message offers the maxes screen.
     */
    data class Home(
        val programs: List<ProgramCard>,
        val selected: String,
        val message: String? = null,
        val progress: ProgressSummary? = null,
        val maxesHint: Boolean = false,
        val bodyweight: Pair<Day, Double>? = null,
    ) : Screen {
        val program: ProgramCard get() = programs.firstOrNull { it.file == selected } ?: programs.first()
    }

    /** Data folder, backups, floating timer, updates. */
    data object Settings : Screen

    /** Maxes of one program, with the best estimated 1RM of the last 8 weeks next to each (numbers only). */
    data class Maxes(val programFile: String, val programName: String, val maxes: List<MaxInfo>, val recentBest: Map<String, Double>) : Screen

    /** History: the exercise list, volume and the combined log, or one exercise when [exercise] is set. */
    data class History(val ws: Workspace, val exercise: String? = null, val tab: Int = 0) : Screen
    data class Session(
        val next: NextSession,
        val lines: List<LineState>,
        val sessions: List<String>,
        val diagnostics: List<Diagnostic>,
        val message: String? = null,
    ) : Screen
}

class SessionViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private val _screen = MutableStateFlow<Screen>(Screen.Loading)
    val screen: StateFlow<Screen> = _screen

    private var workspace: Workspace? = null
    /** The texts [workspace] was parsed from (path -> text), for the combined log. */
    private var files: Map<String, String> = emptyMap()

    /** Focus page: supersets/lines put off for later (first line of each block), and the last set ticked there. */
    var skipped by mutableStateOf(listOf<Int>())
        private set
    var lastDone by mutableStateOf<Step?>(null)
        private set
    var focusView by mutableStateOf(prefs.focus)
        private set

    fun showFocus(focus: Boolean) { focusView = focus; prefs.focus = focus }

    /** Puts the block holding [line] after everything else on the focus page. */
    fun skip(line: Int) {
        val s = _screen.value as? Screen.Session ?: return
        val first = blocks(s.next).first { line in it }.first
        skipped = skipped - first + first
    }
    private var program: Program? = null

    private var resumed = false

    /** First start resumes today's unfinished session; after that it shows the program list. */
    fun start() {
        when {
            !Environment.isExternalStorageManager() -> _screen.value = Screen.NeedPermission
            prefs.folder == null -> _screen.value = Screen.PickFolder
            else -> home(resume = !resumed).also { resumed = true }
        }
    }

    private suspend fun readWorkspace(): Workspace? {
        val folder = prefs.folder ?: run { _screen.value = Screen.PickFolder; return null }
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(folder)
                require(File(dir, "logs").isDirectory || File(dir, "programs").isDirectory) {
                    "There is no logs or programs folder in $folder"
                }
                val all = DataFolder(dir).readAll()
                all to Workspace.load(all)
            }
        }
        return result.getOrElse { _screen.value = Screen.Problem(it.message ?: it.toString()); null }
            ?.let { (all, ws) -> files = all; workspace = ws; ws }
    }

    private fun sessionNames(p: Program) = p.mesos.flatMap { m -> m.sessions.map { it.name.lowercase() } }.toSet()

    /** The home screen: the selected program with its next session, bodyweight and history. */
    fun home(message: String? = null, resume: Boolean = false, maxesHint: Boolean = false) {
        if (_screen.value !is Screen.Home) _screen.value = Screen.Loading
        viewModelScope.launch { showHome(message, resume, maxesHint) }
    }

    /** The bodyweight dialog is open (from the tile, or straight away from the bodyweight widget). */
    var askBodyweight by mutableStateOf(false)

    /** Picks the program the home screen (and the widget) shows. */
    fun selectProgram(file: String) {
        prefs.program = file
        (_screen.value as? Screen.Home)?.let { _screen.value = it.copy(selected = file, message = null, maxesHint = false) }
        BaseWidget.refreshAll(getApplication())
    }

    /** Where a widget tap leads: the session, the volume page, the bodyweight dialog or home. */
    fun openFrom(target: String) {
        resumed = true
        when {
            !Environment.isExternalStorageManager() -> _screen.value = Screen.NeedPermission
            prefs.folder == null -> _screen.value = Screen.PickFolder
            // a session in progress is resumed, whichever program it belongs to; else the selected program
            target == TARGET_SESSION -> viewModelScope.launch {
                val ws = readWorkspace() ?: return@launch
                val draftName = restoredSessionName(today())?.lowercase()
                val p = ws.programs.firstOrNull { draftName != null && draftName in sessionNames(it) }
                    ?: ws.programs.firstOrNull { it.file == prefs.program } ?: pickProgram(ws)
                if (p != null) openProgram(p.file) else home()
            }
            target == TARGET_VOLUME -> openHistory(tab = 1, reload = true)
            target == TARGET_BODYWEIGHT -> { askBodyweight = true; home() }
            else -> home()
        }
    }

    fun openSettings() { _screen.value = Screen.Settings }

    private var backupPath by mutableStateOf(prefs.backupFolder)
    val backupFolder: String get() = backupPath ?: defaultBackupFolder().path
    val backupIsDefault: Boolean get() = backupPath == null
    var lastBackup by mutableStateOf(prefs.lastBackup)
        private set
    val folder: String? get() = prefs.folder

    /** A folder picked for backups; null goes back to the Download folder. */
    fun backupFolderPicked(path: String?) { prefs.backupFolder = path; backupPath = path }

    /** A short message for the screen on show (snackbar), cleared once shown. */
    var notice by mutableStateOf<String?>(null)

    fun noticeShown() { notice = null }

    var backingUp by mutableStateOf(false)
        private set

    /** Zips the data folder into the backup folder (the Download folder unless changed in Settings). */
    fun backup() {
        val folder = prefs.folder ?: return
        if (backingUp) return
        backingUp = true
        viewModelScope.launch {
            val dest = File(backupFolder)
            val result = withContext(Dispatchers.IO) { runCatching { DataFolder(File(folder)).backup(dest, today()) } }
            backingUp = false
            notice = result.fold(
                { f -> prefs.lastBackup = System.currentTimeMillis(); lastBackup = prefs.lastBackup; "Backup saved: ${f.name} (${sizeText(f.length())}) in ${dest.name}" },
                { "Backup failed: ${it.message}" },
            )
        }
    }

    private fun defaultBackupFolder() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    /** Pull to refresh on the home screen: reads the folder again (new or changed files). */
    suspend fun refreshHome() = showHome()

    private suspend fun showHome(message: String? = null, resume: Boolean = false, maxesHint: Boolean = false) {
        run {
            val ws = readWorkspace() ?: return
            if (ws.programs.isEmpty()) return run { _screen.value = Screen.Problem("No program in ${prefs.folder}/programs") }
            val date = today()
            val draftName = restoredSessionName(date)?.lowercase()
            if (resume && draftName != null) {
                val p = ws.programs.firstOrNull { it.file == prefs.program && draftName in sessionNames(it) }
                    ?: ws.programs.firstOrNull { draftName in sessionNames(it) }
                if (p != null) return openProgram(p.file)
            }
            val cards = ws.programs.mapNotNull { p ->
                runCatching {
                    val next = Resolver(ws, p).next(date)
                    val names = sessionNames(p)
                    ProgramCard(
                        file = p.file,
                        name = p.name,
                        session = next.position.session,
                        meso = next.position.meso,
                        micro = next.position.micro,
                        deload = next.deload,
                        lastDone = ws.sessions.lastOrNull { it.name?.lowercase() in names && trained(it) }?.date,
                        inProgress = draftName != null && draftName in names,
                        continueWith = if (next.notes.any { it.startsWith("program finished") }) nextProgram(ws, p)?.let { it.file to it.name } else null,
                    )
                }.getOrNull()
            }
            if (cards.isEmpty()) return run { _screen.value = Screen.Problem("No program in ${prefs.folder}/programs could be read") }
            // the program picked (or last started), then one with a session in progress, then the one logged last
            val selected = prefs.program?.takeIf { f -> cards.any { it.file == f } }
                ?: cards.firstOrNull { it.inProgress }?.file
                ?: pickProgram(ws)?.file?.takeIf { f -> cards.any { it.file == f } }
                ?: cards.first().file
            val bw = ws.body.lastOrNull { "bw" in it.values }?.let { it.date to it.values.getValue("bw") }
            _screen.value = Screen.Home(cards, selected, message, progressSummary(ws, date), maxesHint, bw)
        }
    }

    // ---- history ---------------------------------------------------------------------------------

    /** [reload]: read the folder again (opened from a widget, files may have synced meanwhile). */
    fun openHistory(tab: Int = 0, reload: Boolean = false) {
        viewModelScope.launch {
            val ws = (if (reload) null else workspace) ?: readWorkspace() ?: return@launch
            _screen.value = Screen.History(ws, tab = tab)
        }
    }

    fun historyTab(tab: Int) { (_screen.value as? Screen.History)?.let { _screen.value = it.copy(tab = tab) } }
    fun openExercise(name: String) { (_screen.value as? Screen.History)?.let { _screen.value = it.copy(exercise = name) } }
    /**
     * Writes generated/log-FROM-to-TO.md (replacing an older one) and hands back its path and text.
     * The parser never reads generated/, so it does not count twice.
     */
    fun writeCombined(from: Day, to: Day, done: (path: String, text: String) -> Unit) {
        val ws = workspace ?: return
        val folder = prefs.folder ?: return
        viewModelScope.launch {
            val rel = combinedLogPath(from, to)
            val text = withContext(Dispatchers.Default) { combinedLog(ws, files, from, to, today()) }
            val ok = withContext(Dispatchers.IO) {
                runCatching { File(folder, rel).apply { parentFile?.mkdirs() }.writeText(text) }.isSuccess
            }
            if (ok) done(rel, text)
        }
    }

    fun closeExercise() { (_screen.value as? Screen.History)?.let { _screen.value = it.copy(exercise = null) } }

    fun openProgram(file: String) {
        // a draft belongs to one program's session; starting another program replaces it
        val draftName = prefs.draft?.let { parseLog(it, "draft").value.firstOrNull()?.name?.lowercase() }
        val target = workspace?.programs?.firstOrNull { it.file == file }
        if (draftName != null && target != null && draftName !in sessionNames(target)) prefs.draft = null
        prefs.program = file
        load()
    }

    fun folderPicked(path: String) {
        prefs.folder = path
        start()
    }

    private fun today(): Day = LocalDate.now().let { Day(it.year, it.monthValue, it.dayOfMonth) }

    /** Reads the folder, resolves the next session (or [session] if given) and restores a draft of it. */
    fun load(session: String? = null, message: String? = null) {
        _screen.value = Screen.Loading
        viewModelScope.launch {
            val ws = readWorkspace() ?: return@launch
            val prog = ws.programs.firstOrNull { it.file == prefs.program } ?: pickProgram(ws)
                ?: return@launch run { _screen.value = Screen.Problem("No program in ${prefs.folder}/programs") }
            program = prog
            val resolver = Resolver(ws, prog)
            val date = today()
            var next = resolver.next(date)
            if (session != null) next = resolver.next(date, next.position.copy(session = session))
            else restoredSessionName(date)?.takeIf { it != next.position.session }?.let {
                next = resolver.next(date, next.position.copy(session = it))
            }
            val restored = restoreDraft(next)
            val lines = restored ?: next.lines.map { defaultState(it) }
            skipped = emptyList(); lastDone = null
            // the clock belongs to the draft: none (or yesterday's) means no workout is on
            if (restored == null) clearWorkout() else prefs.workoutStart?.let { WorkoutClock.show(getApplication(), it) }
            val names = prog.mesos.getOrNull(next.position.meso - 1)?.sessions?.map { it.name } ?: emptyList()
            _screen.value = Screen.Session(next, lines, names, ws.diagnostics, message)
        }
    }

    private fun pickProgram(ws: Workspace): Program? {
        if (ws.programs.size <= 1) return ws.programs.firstOrNull()
        val names = { p: Program -> p.mesos.flatMap { m -> m.sessions.map { it.name.lowercase() } }.toSet() }
        val last = ws.sessions.lastOrNull { s -> ws.programs.any { s.name?.lowercase() in names(it) } }
        return ws.programs.firstOrNull { last?.name?.lowercase() in names(it) } ?: ws.programs.first()
    }

    // ---- defaults -------------------------------------------------------------------------------

    private fun defaultLoad(p: PrescribedLine, set: Int): String {
        // bodyweight lines log "bw+10" whether or not a bodyweight is known
        (p.source.load as? Load.Bodyweight)?.let { src ->
            return "bw" + (if (src.offset > 0) "+${fmtNum(src.offset)}" else if (src.offset < 0) "-${fmtNum(-src.offset)}" else "")
        }
        val l = p.load as? ResolvedLoad.Value ?: return ""
        return fmtNum(l.kg.getOrElse(set) { l.kg.first() })
    }

    private fun defaultValue(p: PrescribedLine, set: Int): String = when (val t = p.sets?.targetFor(set)) {
        is Target.Reps -> t.reps.toString()
        is Target.Myo -> t.target.toString()
        is Target.Max -> "" // as many as possible: filled in when it's done
        is Target.Complex -> t.parts.joinToString("+")
        is Target.Timed -> fmtDuration(Duration(t.seconds))
        is Target.Distance -> fmtNum(t.metres) // shown with an "m" label; the log gets "20m"
        is Target.Stages -> t.low.toString()
        else -> ""
    }

    private fun defaultState(p: PrescribedLine): LineState {
        val n = p.sets?.count ?: 1
        return LineState((0 until n).flatMap { ladderEntries(p, it) ?: listOf(SetEntry(defaultLoad(p, it), defaultValue(p, it))) })
    }

    /** Set [set] of a ladder line as one entry per rung, or null when the line is no ladder. */
    private fun ladderEntries(p: PrescribedLine, set: Int, load: String = defaultLoad(p, set)): List<SetEntry>? =
        ladderOf(p, set)?.rungs?.mapIndexed { j, n -> SetEntry(load, n.toString(), ladder = set, rung = j) }

    // ---- editing --------------------------------------------------------------------------------

    private fun update(change: (Screen.Session) -> Screen.Session) {
        val s = _screen.value as? Screen.Session ?: return
        val updated = change(s).let { it.copy(lines = it.lines.mapIndexed { i, l -> validate(it.next.lines[i], l) }) }
        _screen.value = updated
        prefs.draft = renderSession(updated.next, results(updated))
    }

    private fun updateLine(line: Int, f: (LineState) -> LineState) =
        update { s -> s.copy(lines = s.lines.mapIndexed { i, l -> if (i == line) f(l) else l }, message = null) }

    fun editSet(line: Int, set: Int, load: String? = null, value: String? = null) = updateLine(line) { l ->
        l.copy(sets = l.sets.mapIndexed { i, e -> if (i == set) e.copy(load = load ?: e.load, value = value ?: e.value) else e })
    }

    fun addSet(line: Int) {
        val p = (_screen.value as? Screen.Session)?.next?.lines?.getOrNull(line) ?: return
        updateLine(line) { l ->
            val last = l.sets.lastOrNull() ?: SetEntry("", "")
            val n = last.ladder
            // a ladder line gets one more whole ladder, as planned, at the last weight
            val more = n?.let { (ladderOf(p, n + 1) ?: ladderOf(p, n))?.rungs }
                ?.mapIndexed { j, reps -> SetEntry(last.load, reps.toString(), ladder = n + 1, rung = j) }
            l.copy(sets = l.sets + (more ?: listOf(last.copy(done = false))))
        }
    }

    /**
     * Saves what was done in a set and marks it done. A changed weight carries to the later sets of the
     * line that still had the old one, so the next set starts from what was actually lifted.
     */
    fun complete(line: Int, set: Int, load: String, value: String) {
        val s = _screen.value as? Screen.Session ?: return
        val old = s.lines.getOrNull(line)?.sets?.getOrNull(set)?.load ?: return
        updateLine(line) { l ->
            l.copy(sets = l.sets.mapIndexed { i, e ->
                when {
                    i == set -> e.copy(load = load, value = value)
                    i > set && !e.done && e.load == old -> e.copy(load = load)
                    else -> e
                }
            })
        }
        toggleDone(line, set)
    }

    fun removeSet(line: Int) = updateLine(line) { l ->
        val last = l.sets.lastOrNull()?.ladder
        when {
            // a ladder line drops its last whole ladder, keeping at least one
            last != null -> if (last > 0) l.copy(sets = l.sets.filter { it.ladder != last }) else l
            l.sets.size > 1 -> l.copy(sets = l.sets.dropLast(1))
            else -> l
        }
    }

    fun setHold(line: Int, hold: Boolean) = updateLine(line) { it.copy(hold = hold) }

    fun setNote(line: Int, note: String) = updateLine(line) { it.copy(note = note) }

    /**
     * Marks a set done (or not). Done starts the rest timer. In a superset, while a later line still has
     * this round's set to do, only a rest written on this line counts (`A. Bench r30s` = 30 s before the
     * next exercise); with none, go straight on. The round's rest comes after its last line.
     */
    fun toggleDone(line: Int, set: Int) {
        val s = _screen.value as? Screen.Session ?: return
        val nowDone = !(s.lines.getOrNull(line)?.sets?.getOrNull(set) ?: return).done
        updateLine(line) { l -> l.copy(sets = l.sets.mapIndexed { i, e -> if (i == set) e.copy(done = nowDone) else e }) }
        lastDone = if (nowDone) Step(line, set) else null
        if (!nowDone) return
        markStarted()
        prefs.lastSetAt = System.currentTimeMillis()
        // the last set of the workout: nothing left to rest for
        val after = _screen.value as? Screen.Session ?: return
        val lastSet = after.lines.all { l -> l.sets.all { it.done } }
        val p = s.next.lines[line]
        val block = blocks(s.next).first { line in it }
        val entry = s.lines[line].sets[set]
        val round = entry.round(set)
        fun pending(j: Int) = s.lines[j].sets.withIndex().any { (k, e) -> e.round(k) == round && !e.done }
        val partnerPending = block.any { j -> j > line && pending(j) }
        val every = p.source.settings.every
        // a ladder rung with rungs still to go: the rung rest, or straight on
        val rungLeft = entry.ladder != null && s.lines[line].sets.withIndex().any { (k, e) -> k != set && e.ladder == entry.ladder && !e.done }
        val rest: Pair<Long, String>? = when {
            every != null -> every.seconds.toLong() to "${p.name}: next set on the clock"
            rungLeft -> ladderOf(p, entry.ladder!!)?.restAfter(entry.rung ?: 0)?.takeIf { it > 0 }?.let { it to "Rest, then the next rung" }
            partnerPending -> innerRest(p)?.let { r ->
                val nextName = s.next.lines[block.first { j -> j > line && pending(j) }].name
                r.seconds.toLong() to "Rest, then $nextName"
            }
            p.rest.seconds > 0 -> p.rest.seconds.toLong() to "Rest after ${p.name}"
            else -> null
        }.takeUnless { lastSet }
        // a timed set (2x15s) counts the set down first, then the rest
        val work = if (timedSets) setSeconds(p, s.lines[line].sets[set].value, set) else null
        when {
            work != null -> RestTimerService.start(getApplication(), work, "${p.name}: set ${set + 1}", rest)
            rest != null -> startTimer(rest.first, rest.second)
        }
    }

    /** Seconds of a timed set: what is in its field, else the program's target. */
    private fun setSeconds(p: PrescribedLine, value: String, set: Int): Long? {
        val targets = p.sets?.targets ?: return null
        val t = targets.getOrNull(set) ?: targets.lastOrNull()
        if (t !is Target.Timed) return null
        val typed = value.trim().let { v -> v.toDoubleOrNull() ?: parseDuration(v)?.seconds }
        return (typed ?: t.seconds).toLong().takeIf { it > 0 }
    }

    var timedSets by mutableStateOf(prefs.timedSets)
        private set

    fun toggleTimedSets(on: Boolean) { prefs.timedSets = on; timedSets = on }

    // ---- workout clock and stopwatch ---------------------------------------------------------------

    /** Wall-clock ms when the workout in progress started, or null before its first set or timer. */
    var workoutStart by mutableStateOf(prefs.workoutStart)
        private set

    /** A running stopwatch on an open-ended timed set (`1x?min`). */
    data class Stopwatch(val line: Int, val set: Int, val start: Long)

    var stopwatch by mutableStateOf(prefs.stopwatch?.split(',')?.mapNotNull { it.toLongOrNull() }
        ?.takeIf { it.size == 3 }?.let { Stopwatch(it[0].toInt(), it[1].toInt(), it[2]) })
        private set

    /** The workout starts with the first thing done: a set marked done or a timer started. */
    private fun markStarted() {
        if (prefs.workoutStart != null) return
        val now = System.currentTimeMillis()
        prefs.workoutStart = now
        workoutStart = now
        WorkoutClock.show(getApplication(), now)
    }

    private fun clearWorkout() {
        prefs.workoutStart = null; prefs.lastSetAt = null; prefs.stopwatch = null
        workoutStart = null; stopwatch = null
        WorkoutClock.cancel(getApplication())
    }

    /** First set (or timer) to last set marked done, as clock times for the log header; null if no set was done. */
    private fun workoutTime(): SessionTime? {
        val start = prefs.workoutStart ?: return null
        val end = prefs.lastSetAt ?: return null
        fun clock(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).let { it.hour * 60 + it.minute }
        return SessionTime(clock(start), clock(end))
    }

    fun startStopwatch(line: Int, set: Int) {
        markStarted()
        val sw = Stopwatch(line, set, System.currentTimeMillis())
        prefs.stopwatch = "${sw.line},${sw.set},${sw.start}"
        stopwatch = sw
    }

    /** Stops the stopwatch and marks its set done with the time, in the line's unit (`?min` whole minutes, `?s` seconds). */
    fun stopStopwatch() {
        val sw = stopwatch ?: return
        val s = _screen.value as? Screen.Session ?: return
        prefs.stopwatch = null
        stopwatch = null
        val e = s.lines.getOrNull(sw.line)?.sets?.getOrNull(sw.set) ?: return
        val secs = ((System.currentTimeMillis() - sw.start) / 1000).coerceAtLeast(1)
        val unit = (s.next.lines[sw.line].sets?.targetFor(sw.set) as? Target.OpenTimed)?.unit
        val value = if (unit == "s") "${secs}s" else "${Math.round(secs / 60.0).coerceAtLeast(1)}min"
        complete(sw.line, sw.set, e.load, value)
    }

    fun startTimer(seconds: Long, label: String) = RestTimerService.start(getApplication(), seconds, label)
    fun stopTimer() = RestTimerService.stop(getApplication())

    // ---- results --------------------------------------------------------------------------------

    /**
     * The bracket text for a line, or null when no set is done. Sets not done are `-`, so a single
     * done set out of several is not read as "every set" (spec: Log line).
     */
    private fun resultText(p: PrescribedLine, l: LineState): String? {
        if (l.sets.none { it.done }) return null
        val metres = p.sets?.targets?.firstOrNull() is Target.Distance
        // a ladder line: one value per ladder, its done rungs as `10..1` or `10+9+7`; a ladder not started is `-`
        val sets = if (l.sets.any { it.ladder != null }) l.sets.groupBy { it.ladder ?: -1 }.values.map { rungs ->
            val done = rungs.filter { it.done }
            val reps = done.map { it.value.trim().toIntOrNull() ?: 0 }
            SetEntry(rungs.first().load, if (reps.isEmpty()) "" else ladderText(reps), done = done.isNotEmpty())
        } else l.sets
        var values = sets.map { e ->
            if (!e.done) "-" else e.value.trim().ifEmpty { "0" }.let { if (metres && it.toDoubleOrNull() != null) "${it}m" else it }
        }
        while (values.size > 2 && values.last() == "-") values = values.dropLast(1)
        val loads = sets.take(values.size).map { it.load.trim() }.filter { it.isNotEmpty() }
        val parts = mutableListOf<String>()
        if (loads.isNotEmpty()) parts += "@" + (if (loads.distinct().size == 1) loads[0] else loads.joinToString(","))
        parts += values.joinToString(",")
        if (l.hold) parts += "hold"
        if (l.note.isNotBlank()) parts += "// " + l.note.trim()
        return parts.joinToString(" ")
    }

    private fun result(p: PrescribedLine, l: LineState): Pair<Result?, String?> {
        val text = resultText(p, l) ?: return null to null
        val r = Reporter("app")
        val res = parseResult(text, 1, r)
        return res to r.diagnostics.firstOrNull()?.message
    }

    private fun validate(p: PrescribedLine, l: LineState) = l.copy(error = result(p, l).second)

    private fun results(s: Screen.Session) = s.lines.mapIndexed { i, l -> result(s.next.lines[i], l).first }

    /** True when every planned set is done and reached its target: the moment to ask increase or hold. */
    fun allTargetsHit(s: Screen.Session, line: Int): Boolean {
        val p = s.next.lines[line]
        val l = s.lines[line]
        // only a line with a weight to raise asks go up / hold (not timed drills, stretches or RPE-loaded work)
        if (p.source.load == null || p.source.load is Load.Rpe) return false
        val planned = p.sets?.count ?: return false
        if (l.sets.count { it.done } < planned) return false
        if (l.sets.any { it.ladder != null && !it.done }) return false
        val r = result(p, l.copy(hold = false)).first ?: return false
        return fullHit(p.source.copy(sets = p.sets, result = r), p.sets)
    }

    /**
     * Skips the next session of [card]'s program without training: writes a header with no exercise
     * lines (spec: a header with no exercise lines marks that session as done), so the program moves
     * on and no weights change.
     */
    fun skipSession(card: ProgramCard) {
        val folder = prefs.folder ?: return
        val date = today()
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching { DataFolder(File(folder)).writeLog(date, "# $date ${card.session} #skipped") }
            }
            saved.onSuccess {
                BaseWidget.refreshAll(getApplication())
                home(message = "Skipped ${card.session}")
            }.onFailure { home(message = "Could not save: ${it.message}") }
        }
    }

    fun finish() {
        val s = _screen.value as? Screen.Session ?: return
        val folder = prefs.folder ?: return
        val next = s.next.copy(lines = s.next.lines.mapIndexed { i, p -> askedJump(p, s.lines[i])?.let { j -> p.copy(progressed = true, jump = j) } ?: p })
        val text = renderSession(next, results(s), time = workoutTime())
        val wave = workspace?.let { ws -> endsWave(Resolver(ws, s.next.program), s.next) } == true
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { runCatching { DataFolder(File(folder)).writeLog(s.next.date, text) } }
            saved.onSuccess {
                prefs.draft = null
                stopTimer()
                clearWorkout()
                BaseWidget.refreshAll(getApplication())
                home(message = if (wave) "Saved logs/${it.name}. That was the last session of the wave" else "Saved logs/${it.name}", maxesHint = wave)
            }.onFailure {
                _screen.value = s.copy(message = "Could not save: ${it.message}")
            }
        }
    }

    /**
     * A weight chosen by hand where the plan had none because no jump is known (spec: History and jumps,
     * "ask once"): the step from the last session becomes the exercise's jump, written as `j` on the line.
     */
    private fun askedJump(p: PrescribedLine, l: LineState): Double? {
        val choose = p.load as? ResolvedLoad.Choose ?: return null
        if (p.jump != null || !choose.askJump) return null
        val last = p.last?.line?.result?.loads?.mapNotNull { (it as? Load.Fixed)?.values?.maxOrNull() }?.maxOrNull() ?: return null
        val used = l.sets.firstOrNull { it.done }?.load?.trim()?.toDoubleOrNull() ?: return null
        // `p2` steps two jumps at a time, a steps cycle several: the jump is one of them
        val step = (used - last) / choose.jumpsPerStep
        return if (step > 0) Math.round(step * 100) / 100.0 else null
    }

    // ---- maxes, bodyweight, floating timer --------------------------------------------------------

    /** The maxes screen for [file] (default: the program last opened). */
    fun openMaxes(file: String? = null) {
        viewModelScope.launch {
            val ws = readWorkspace() ?: return@launch
            val p = ws.programs.firstOrNull { it.file == (file ?: prefs.program) } ?: pickProgram(ws) ?: return@launch
            val date = today()
            val list = maxesFor(ws, p, date)
            val since = date.plusDays(-56)
            val best = list.associate { m ->
                m.name to (history(ws, m.name).filter { it.date >= since }.mapNotNull { it.best?.e1rm }.maxOrNull() ?: 0.0)
            }.filterValues { it > 0 }
            _screen.value = Screen.Maxes(p.file, p.name, list, best)
        }
    }

    /** Writes `!max Name @value [tmN%]` in a settings block of today's log; it applies from today on. */
    fun setMax(name: String, max: Double, tm: Double?) {
        val folder = prefs.folder ?: return
        val s = _screen.value as? Screen.Maxes ?: return
        val line = "!max $name @${fmtNum(max)}" + (tm?.let { " tm${fmtNum(it)}%" } ?: "")
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { DataFolder(File(folder)).appendToLog(today(), settingsBlock(today(), listOf(line))) }.isSuccess }
            if (ok) BaseWidget.refreshAll(getApplication())
            openMaxes(s.programFile)
        }
    }

    /** Every body measurement logged so far (bodyweight first), for the dialog's fields and hints. */
    fun bodyNow(): List<BodySeries> = workspace?.let { bodySeries(it) } ?: emptyList()

    /**
     * Adds a line for today with [values] (column name to number) to body/bw-YYYY.md. From History it
     * stays there with the new numbers; anywhere else it goes home.
     */
    fun logBody(values: Map<String, Double>) {
        val folder = prefs.folder ?: return
        if (values.isEmpty()) return
        val date = today()
        val history = _screen.value as? Screen.History
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val f = DataFolder(File(folder))
                    // last year's file sets the decimals for the first entry of a year
                    f.writeBody(date.year, addBodyEntry(f.readBody(date.year), date, values, previous = f.readBody(date.year - 1)))
                }.isSuccess
            }
            if (ok) BaseWidget.refreshAll(getApplication())
            val text = if (!ok) "Could not save the body log" else "Saved " + values.entries.joinToString(", ") { (k, v) ->
                val unit = bodyUnit(k)
                bodyLabel(k).lowercase() + " " + fmtNum(v) + if (unit.isEmpty()) "" else " $unit"
            }
            if (history != null) { openHistory(history.tab, reload = true); notice = text } else home(message = text)
        }
    }

    /** Body page: the measurement shown and how many months back (0: all). Kept between visits. */
    var bodyMetric by mutableStateOf(prefs.bodyMetric)
        private set
    var bodyMonths by mutableStateOf(prefs.bodyMonths)
        private set

    fun showBody(metric: String = bodyMetric, months: Int = bodyMonths) {
        bodyMetric = metric; bodyMonths = months
        prefs.bodyMetric = metric; prefs.bodyMonths = months
    }

    /** How the volume page counts: kept between visits. */
    var volumeRange by mutableStateOf(
        VolumeRange(VolumePeriod.of(prefs.volPeriod), prefs.volLength, VolumePeriod.of(prefs.volUnit), VolumeNumber.of(prefs.volNumber)),
    )
        private set

    fun setVolume(v: VolumeRange) {
        volumeRange = v
        prefs.volPeriod = v.period.key; prefs.volLength = v.length; prefs.volUnit = v.unit.key; prefs.volNumber = v.number.key
    }

    var volumeAll by mutableStateOf(prefs.volAll)
        private set

    fun showAllSets(on: Boolean) { prefs.volAll = on; volumeAll = on }

    var bubble by mutableStateOf(prefs.bubble)
        private set

    fun toggleBubble(on: Boolean) { prefs.bubble = on; bubble = on }

    fun discardDraft() {
        prefs.draft = null
        clearWorkout()
        load()
    }

    fun switchSession(name: String) {
        prefs.draft = null
        clearWorkout()
        load(session = name)
    }

    // ---- draft ----------------------------------------------------------------------------------

    private fun restoredSessionName(date: Day): String? =
        prefs.draft?.let { parseLog(it, "draft").value.firstOrNull() }?.takeIf { it.date == date }?.name

    /** Rebuilds the screen state from today's draft, if it is for this session. */
    private fun restoreDraft(next: NextSession): List<LineState>? {
        val draft = prefs.draft ?: return null
        val s = parseLog(draft, "draft").value.firstOrNull() ?: return null
        if (s.date != next.date || !s.name.equals(next.position.session, ignoreCase = true)) return null
        val logged = s.exercises
        if (logged.size != next.lines.size) return null
        return next.lines.mapIndexed { i, p ->
            val base = defaultState(p)
            val r = logged[i].result ?: return@mapIndexed base
            val values = r.sets.map {
                when (it) {
                    SetResult.Missed -> null
                    is SetResult.Distance -> fmtNum(it.metres)
                    else -> renderSetResult(it)
                }
            }
            val loads = r.loads.map { l ->
                when (l) {
                    is Load.Fixed -> fmtNum(l.values.first())
                    is Load.Bodyweight -> "bw" + (if (l.offset > 0) "+${fmtNum(l.offset)}" else if (l.offset < 0) "-${fmtNum(-l.offset)}" else "")
                    else -> ""
                }
            }
            if (base.sets.any { it.ladder != null }) {
                // a ladder: the logged rungs are done, the ones after them still to do
                val ladders = (0 until maxOf(p.sets?.count ?: 1, r.sets.size)).flatMap { k ->
                    val load = loads.getOrElse(k) { loads.lastOrNull() ?: defaultLoad(p, k) }
                    val plan = ladderEntries(p, k, load) ?: base.sets.filter { it.ladder == k }
                    val got = (r.sets.getOrNull(k) as? SetResult.Parts)?.parts ?: (r.sets.getOrNull(k) as? SetResult.Reps)?.let { listOf(it.reps) } ?: emptyList()
                    plan.mapIndexed { j, e -> if (j < got.size) e.copy(value = got[j].toString(), done = true) else e } +
                        got.drop(plan.size).mapIndexed { j, n -> SetEntry(load, n.toString(), done = true, ladder = k, rung = plan.size + j) }
                }
                return@mapIndexed LineState(ladders, hold = r.hold, note = r.note ?: "")
            }
            val done = values.mapIndexed { j, v ->
                val load = loads.getOrElse(j) { loads.lastOrNull() ?: "" }
                if (v == null) base.sets.getOrElse(j) { SetEntry(load, "") } else SetEntry(load, v, done = true)
            }
            val rest = base.sets.drop(done.size)
            LineState(done + rest, hold = r.hold, note = r.note ?: "")
        }
    }
}

/** A rest written on a superset line that is not its last: the pause before the next exercise of the round. */
fun innerRest(p: PrescribedLine) = p.source.settings.rest?.takeIf { it.seconds > 0 }

const val TARGET_SESSION = "session"
const val TARGET_VOLUME = "volume"
const val TARGET_BODYWEIGHT = "bodyweight"

fun sizeText(bytes: Long): String = when {
    bytes >= 1 shl 20 -> "%.1f MB".format(bytes / 1048576.0)
    else -> "${(bytes + 1023) / 1024} KB"
}

/** The home screen's history button: working sets this week (Monday on) and the most recent exercises. */
data class ProgressSummary(val weekSets: Int, val recent: List<String>)

fun progressSummary(ws: Workspace, today: Day): ProgressSummary? {
    val recent = loggedExercises(ws)
    if (recent.isEmpty()) return null
    val week = weeklyVolume(ws).lastOrNull { it.week == today.weekStart() }
    val sets = week?.let { it.sets.values.sum() + it.untagged.values.sum() } ?: 0
    return ProgressSummary(sets, recent.take(4).map { it.first })
}
