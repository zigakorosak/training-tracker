package training.app

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import training.syntax.Day
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import training.syntax.IGNORE_FOLDER

/**
 * The data folder (logs/, programs/, body/), read and written with plain file access.
 * The folder is usually synced with Syncthing, so files written here show up on the computer too.
 */
class DataFolder(val root: File) {

    /** Every file the parser reads, keyed by path relative to the root. */
    fun readAll(): Map<String, String> = buildMap {
        for (dir in listOf("logs", "programs")) {
            val d = File(root, dir)
            // never descends into an `ignore` folder
            d.walkTopDown().onEnter { !it.name.equals(IGNORE_FOLDER, ignoreCase = true) }
                .filter { it.isFile && it.name.endsWith(".md") }.forEach {
                put("$dir/" + it.relativeTo(d).invariantSeparatorsPath, it.readText())
            }
        }
        File(root, "body").listFiles { f -> f.isFile && f.name.matches(Regex("""bw-\d{4}\.md""")) }
            ?.forEach { put("body/" + it.name, it.readText()) }
    }

    /** Writes a session log to logs/YYYY-MM-DD.md: one file per day, a second session of the day added below the first. */
    fun writeLog(date: Day, text: String): File = appendToLog(date, text.trimEnd() + "\n")

    /** Adds a block (a session, or settings changes) to logs/YYYY-MM-DD.md, creating the file when the day has none. */
    fun appendToLog(date: Day, block: String): File {
        val f = File(File(root, "logs").apply { mkdirs() }, "$date.md")
        val old = if (f.exists()) f.readText().trimEnd() else ""
        f.writeText(if (old.isEmpty()) block else "$old\n\n$block")
        return f
    }

    /** The body log for [year] (body/bw-YYYY.md), or null when there is none. */
    fun readBody(year: Int): String? = File(root, "body/bw-$year.md").takeIf { it.isFile }?.readText()

    fun writeBody(year: Int, text: String): File =
        File(File(root, "body").apply { mkdirs() }, "bw-$year.md").also { it.writeText(text) }

    /**
     * Zips the whole folder into [dest] as training-YYYY-MM-DD.zip (-2, -3 … when that day has one),
     * the folder itself at the top of the zip. Syncthing's `.stversions` (old copies) is left out, and so is
     * [dest] when it lies inside the folder. Written to a temporary name first, so a failed backup leaves no
     * half zip behind.
     */
    private val backupName = Regex("training-.*\\.zip(\\.part)?")

    fun backup(dest: File, date: Day): File {
        dest.mkdirs()
        var out = File(dest, "training-$date.zip")
        var n = 2
        while (out.exists()) out = File(dest, "training-$date-${n++}.zip")
        val tmp = File(dest, out.name + ".part")
        val skip = dest.canonicalFile
        try {
            ZipOutputStream(FileOutputStream(tmp).buffered()).use { zip ->
                root.walkTopDown()
                    .onEnter { it == root || (it.name != ".stversions" && it.canonicalFile != skip) }
                    // backups kept in the data folder itself are not zipped again
                    .filter { it.isFile && !(it.parentFile?.canonicalFile == skip && backupName.matches(it.name)) }
                    .forEach { f ->
                        zip.putNextEntry(ZipEntry(root.name + "/" + f.relativeTo(root).invariantSeparatorsPath).apply { time = f.lastModified() })
                        f.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
            }
            check(tmp.renameTo(out)) { "could not name the zip ${out.name}" }
        } finally {
            tmp.delete()
        }
        return out
    }

    companion object {
        /**
         * Turns a folder picked with the system picker (a tree URI) into a file path:
         * `primary:Sync/x` → /storage/emulated/0/Sync/x, `ABCD-1234:x` → /storage/ABCD-1234/x.
         */
        fun pathFromTreeUri(uri: Uri): String? {
            val id = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
            val volume = id.substringBefore(':')
            val rel = id.substringAfter(':', "")
            val base = if (volume.equals("primary", ignoreCase = true)) "/storage/emulated/0" else "/storage/$volume"
            return if (rel.isEmpty()) base else "$base/$rel"
        }
    }
}

/** Small key-value settings: the chosen folder and the in-progress session draft. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("training", Context.MODE_PRIVATE)

    var folder: String?
        get() = sp.getString("folder", null)
        set(v) = sp.edit().putString("folder", v).apply()

    /** File of the program last opened (as Program.file). */
    var program: String?
        get() = sp.getString("program", null)
        set(v) = sp.edit().putString("program", v).apply()

    /** Session view: true for the one-exercise focus page, false for the full list. */
    var focus: Boolean
        get() = sp.getBoolean("focus", true)
        set(v) = sp.edit().putBoolean("focus", v).apply()

    /** Floating rest timer over other apps while the app is in the background (needs the overlay permission). */
    /** Done on a timed set (`2x15s`) first counts the set down, then the rest. */
    var timedSets: Boolean
        get() = sp.getBoolean("timedSets", true)
        set(v) = sp.edit().putBoolean("timedSets", v).apply()

    var bubble: Boolean
        get() = sp.getBoolean("bubble", false)
        set(v) = sp.edit().putBoolean("bubble", v).apply()

    /** Where backups go; null: the phone's Download folder. */
    var backupFolder: String?
        get() = sp.getString("backup_folder", null)
        set(v) = sp.edit().putString("backup_folder", v).apply()

    /** When the last backup was made (epoch ms), 0 for never. */
    var lastBackup: Long
        get() = sp.getLong("last_backup", 0)
        set(v) = sp.edit().putLong("last_backup", v).apply()

    /** Volume page: bars per [volPeriod] (day, week, month) over the last [volLength] [volUnit]s; the number shown is [volNumber]. */
    var volPeriod: String
        get() = sp.getString("vol_period", "week")!!
        set(v) = sp.edit().putString("vol_period", v).apply()
    var volLength: Int
        get() = sp.getInt("vol_length", 8)
        set(v) = sp.edit().putInt("vol_length", v).apply()
    var volUnit: String
        get() = sp.getString("vol_unit", "week")!!
        set(v) = sp.edit().putString("vol_unit", v).apply()
    var volNumber: String
        get() = sp.getString("vol_number", "latest")!!
        set(v) = sp.edit().putString("vol_number", v).apply()
    /** Volume page: all sets, the `nocount` ones in their own colour, instead of hard sets only. */
    var volAll: Boolean
        get() = sp.getBoolean("vol_all", false)
        set(v) = sp.edit().putBoolean("vol_all", v).apply()

    /** Body page: the measurement shown (a body log column) and how many months back, 0 for all. */
    var bodyMetric: String
        get() = sp.getString("body_metric", "bw")!!
        set(v) = sp.edit().putString("body_metric", v).apply()
    var bodyMonths: Int
        get() = sp.getInt("body_months", 3)
        set(v) = sp.edit().putInt("body_months", v).apply()

    /** Widget [id]: background shown, and its opacity in percent. */
    fun widgetBackground(id: Int) = sp.getBoolean("widget_${id}_bg", true)
    fun widgetOpacity(id: Int) = sp.getInt("widget_${id}_alpha", 100)
    fun setWidget(id: Int, background: Boolean, opacity: Int) =
        sp.edit().putBoolean("widget_${id}_bg", background).putInt("widget_${id}_alpha", opacity).apply()
    /** Body measurements a Bodyweight or Overview widget draws, up to three; bodyweight by default. */
    fun widgetBody(id: Int): List<String> =
        sp.getString("widget_${id}_body", null)?.split(',')?.filter { it.isNotBlank() }?.ifEmpty { null } ?: listOf("bw")
    fun setWidgetBody(id: Int, names: List<String>) = sp.edit().putString("widget_${id}_body", names.joinToString(",")).apply()
    fun forgetWidget(id: Int) = sp.edit().remove("widget_${id}_bg").remove("widget_${id}_alpha").remove("widget_${id}_body").apply()

    /** The session being logged, as log text, so a killed app can pick it up again. */
    var draft: String?
        get() = sp.getString("draft", null)
        set(v) = sp.edit().putString("draft", v).apply()

    /** When the workout in progress started (wall clock ms): its first set done or first timer started. */
    var workoutStart: Long?
        get() = sp.getLong("workout_start", 0).takeIf { it > 0 }
        set(v) = sp.edit().putLong("workout_start", v ?: 0).apply()

    /** When the last set of the workout in progress was marked done (wall clock ms): the workout's end. */
    var lastSetAt: Long?
        get() = sp.getLong("last_set_at", 0).takeIf { it > 0 }
        set(v) = sp.edit().putLong("last_set_at", v ?: 0).apply()

    /** A running stopwatch on an open-ended timed set (`1x?min`): "line,set,startMs". */
    var stopwatch: String?
        get() = sp.getString("stopwatch", null)
        set(v) = sp.edit().putString("stopwatch", v).apply()
}
