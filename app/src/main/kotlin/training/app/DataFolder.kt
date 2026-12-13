package training.app

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import training.syntax.Day
import java.io.File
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

    /** Writes a session log as logs/YYYY-MM-DD.md, or -2, -3 … when that day already has one. */
    fun writeLog(date: Day, text: String): File {
        val logs = File(root, "logs").apply { mkdirs() }
        var f = File(logs, "$date.md")
        var n = 2
        while (f.exists()) f = File(logs, "$date-${n++}.md")
        f.writeText(text)
        return f
    }

    /** Adds a block (settings changes) to logs/YYYY-MM-DD.md, creating the file when the day has none. */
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
    var bubble: Boolean
        get() = sp.getBoolean("bubble", false)
        set(v) = sp.edit().putBoolean("bubble", v).apply()

    /** The session being logged, as log text, so a killed app can pick it up again. */
    var draft: String?
        get() = sp.getString("draft", null)
        set(v) = sp.edit().putString("draft", v).apply()
}
