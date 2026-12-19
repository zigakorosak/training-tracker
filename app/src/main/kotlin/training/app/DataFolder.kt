package training.app

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import training.syntax.Day
import training.syntax.IGNORE_FOLDER
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The data folder on Android: plain file access (the app has the all-files permission). */
class FileFiles(val root: File) : Files {
    override fun walk(dir: String): List<String> {
        val d = File(root, dir)
        if (!d.isDirectory) return emptyList()
        // never descends into an `ignore` folder
        return d.walkTopDown().onEnter { it == d || !it.name.equals(IGNORE_FOLDER, ignoreCase = true) }
            .filter { it.isFile }.map { "$dir/" + it.relativeTo(d).invariantSeparatorsPath }.toList()
    }

    override fun read(path: String): String? = File(root, path).takeIf { it.isFile }?.readText()

    override fun write(path: String, text: String) {
        File(root, path).apply { parentFile?.mkdirs() }.writeText(text)
    }

    override fun isDirectory(dir: String) = File(root, dir).isDirectory

    override val description: String get() = root.path
}

/** Zip backups into a folder (the Download folder unless another is picked). */
object ZipBackups : Backups {
    override fun defaultFolder(): String = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).path

    override fun folderName(dest: String): String = File(dest).name

    override fun backup(folder: String, dest: String, date: Day): Pair<String, Long> =
        ZipWriter(File(folder)).backup(File(dest), date).let { it.name to it.length() }
}

private class ZipWriter(val root: File) {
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
}

object TreeUri {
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

/** SharedPreferences as the shared [KeyValueStore]. */
class SharedPrefsStore(context: Context) : KeyValueStore {
    private val sp = context.getSharedPreferences("training", Context.MODE_PRIVATE)
    override fun getString(key: String, default: String?) = sp.getString(key, default)
    override fun getBoolean(key: String, default: Boolean) = sp.getBoolean(key, default)
    override fun getInt(key: String, default: Int) = sp.getInt(key, default)
    override fun getLong(key: String, default: Long) = sp.getLong(key, default)
    override fun putString(key: String, value: String?) = sp.edit().putString(key, value).apply()
    override fun putBoolean(key: String, value: Boolean) = sp.edit().putBoolean(key, value).apply()
    override fun putInt(key: String, value: Int) = sp.edit().putInt(key, value).apply()
    override fun putLong(key: String, value: Long) = sp.edit().putLong(key, value).apply()
    override fun remove(vararg keys: String) = sp.edit().apply { keys.forEach { remove(it) } }.apply()
}

/** The app's settings, read from SharedPreferences. */
fun Prefs(context: Context) = Prefs(SharedPrefsStore(context))

/** A data folder path as Android [FileFiles]. */
fun dataFolder(path: String) = DataFolder(FileFiles(File(path)))
