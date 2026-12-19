package training.app

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.StateFlow
import training.syntax.Day
import training.syntax.IGNORE_FOLDER

/**
 * What the shared screens need from the phone: files, settings, clocks, timers and notifications.
 * Android implements it in the app module, iPhone in iosMain. Optional features return null or false
 * where a platform does not have them (the updater, backups, the floating timer).
 */
interface Platform {
    val store: KeyValueStore

    /** The data folder chosen as [folder] (a path on Android, a bookmark key on iPhone). */
    fun files(folder: String): Files

    /** Android: the all-files permission is missing. */
    fun needsFilePermission(): Boolean = false

    /** Wall clock, epoch ms. */
    fun nowMillis(): Long

    /** Today in the phone's time zone. */
    fun today(): Day

    /** Minutes after local midnight of [epochMillis]. */
    fun minuteOfDay(epochMillis: Long): Int

    /** `Jan` (short) or `January`; [month] 1-12, in the phone's language. */
    fun monthName(month: Int, short: Boolean): String

    /** `Monday`; [dayOfWeek] 1 = Monday. */
    fun weekdayName(dayOfWeek: Int): String

    val timer: RestTimer

    /** The quiet "workout running" notification from [start] (epoch ms). */
    fun showWorkoutClock(start: Long)
    fun cancelWorkoutClock()

    /** Keeps the screen from sleeping while a session is open. */
    fun keepScreenOn(on: Boolean)

    /** Home screen widgets, after the data changed. */
    fun refreshWidgets() {}

    /** The phone has home screen widgets for the app (described in Settings). */
    val hasWidgets: Boolean get() = false

    /** Hands [text] to another app (share sheet). */
    fun share(subject: String, text: String)

    val versionName: String

    /** In-app updates from GitHub releases; null where the platform installs updates itself. */
    val updater: Updater? get() = null

    /** Zip backups of the data folder; null where not offered. */
    val backups: Backups? get() = null

    /** The floating rest timer over other apps; null where not offered. */
    val overlay: Overlay? get() = null

    /** The colour scheme from the wallpaper (Android 12+); null for the default one. */
    @Composable
    fun dynamicColors(dark: Boolean): ColorScheme? = null

    /** Where file work runs. */
    val io: CoroutineDispatcher
}

/** Files in the data folder, by path relative to it (`logs/2026-12-18.md`). */
interface Files {
    /** Paths (relative to the data folder, `logs/2026/x.md`) of every file below [dir], or empty when there is no such folder. */
    fun walk(dir: String): List<String>
    fun read(path: String): String?
    /** Writes [text], creating folders as needed. */
    fun write(path: String, text: String)
    fun isDirectory(dir: String): Boolean
    /** A name for messages: the folder's path or name. */
    val description: String
}

/**
 * The data folder (logs/, programs/, body/), read and written through [Files].
 * The folder is usually synced (Syncthing), so files written here show up on the computer too.
 */
class DataFolder(val files: Files) {

    /** Every file the parser reads, keyed by path relative to the root. */
    fun readAll(): Map<String, String> = buildMap {
        for (dir in listOf("logs", "programs")) {
            files.walk(dir).filter { it.endsWith(".md") && !it.split('/').dropLast(1).any { p -> p.equals(IGNORE_FOLDER, ignoreCase = true) } }
                .forEach { p -> files.read(p)?.let { put(p, it) } }
        }
        files.walk("body").filter { it.matches(Regex("""body/bw-\d{4}\.md""")) }.forEach { p -> files.read(p)?.let { put(p, it) } }
    }

    /** True when the folder holds a logs or programs folder. */
    fun looksRight() = files.isDirectory("logs") || files.isDirectory("programs")

    /** Writes a session log to logs/YYYY-MM-DD.md: one file per day, a second session of the day added below the first. Returns the file name. */
    fun writeLog(date: Day, text: String): String = appendToLog(date, text.trimEnd() + "\n")

    /** Adds a block (a session, or settings changes) to logs/YYYY-MM-DD.md, creating the file when the day has none. Returns the file name. */
    fun appendToLog(date: Day, block: String): String {
        val path = "logs/$date.md"
        val old = files.read(path)?.trimEnd() ?: ""
        files.write(path, if (old.isEmpty()) block else "$old\n\n$block")
        return "$date.md"
    }

    /** The body log for [year] (body/bw-YYYY.md), or null when there is none. */
    fun readBody(year: Int): String? = files.read("body/bw-$year.md")

    fun writeBody(year: Int, text: String) = files.write("body/bw-$year.md", text)
}

/** A running rest (or timed set) countdown: ends at [endsAt] on [RestTimer.clock]. */
data class Timer(val endsAt: Long, val totalSeconds: Long, val label: String)

interface RestTimer {
    val state: StateFlow<Timer?>

    /** The clock [Timer.endsAt] counts on, in ms. */
    fun clock(): Long

    fun start(seconds: Long, label: String)

    /** A timed set of [seconds], then [rest] (seconds, label) if any. */
    fun start(seconds: Long, label: String, rest: Pair<Long, String>?)

    fun stop()
}

interface Updater {
    sealed interface State {
        data class Available(val version: String, val url: String) : State
        data class Downloading(val version: String, val percent: Int) : State
        data class Installing(val version: String) : State
        data class Failed(val version: String, val url: String, val message: String) : State
    }

    val state: StateFlow<State?>

    /** Looks for a newer release; [force] ignores the daily limit. Returns the newest version found, or null. */
    suspend fun check(force: Boolean = false): String?
    suspend fun install(version: String, url: String)
    fun dismiss()
}

interface Backups {
    /** Where backups go when none was picked. */
    fun defaultFolder(): String

    /** Zips the data [folder] into [dest]; returns the zip's name and size in bytes. */
    fun backup(folder: String, dest: String, date: Day): Pair<String, Long>

    /** A short name of [dest] for messages. */
    fun folderName(dest: String): String
}

interface Overlay {
    fun canDraw(): Boolean
    /** Opens the system screen that grants drawing over other apps. */
    fun requestPermission()
}

/**
 * The platform, for formatting helpers that have no view model at hand (month names, today).
 * Set once by [SessionViewModel].
 */
internal object Env {
    lateinit var platform: Platform
}
