package training.syntax

/**
 * Everything in a data folder, parsed: `logs/`, `programs/`, `body/bw-YYYY.md`.
 * Takes file contents rather than paths so it works with any file API (JVM, Android SAF, Obsidian).
 */
/** A folder named `ignore` (any case) anywhere in the data folder is never read (spec: Overview). */
const val IGNORE_FOLDER = "ignore"

fun isIgnoredPath(path: String): Boolean = path.split('/').dropLast(1).any { it.equals(IGNORE_FOLDER, ignoreCase = true) }

class Workspace(
    val sessions: List<Session>,
    val programs: List<Program>,
    val body: List<BodyEntry>,
    val diagnostics: List<Diagnostic>,
) {
    /**
     * Lowercased name or alias → canonical display name, from `maxes` items in program preambles
     * (`- Back squat @140 sq`) and `!alias` lines in logs. Aliases say two names are one lift, so they apply everywhere.
     */
    val aliases: Map<String, String> = buildMap {
        for (p in programs) for (m in p.preamble.list("maxes").mapNotNull { parseMaxEntry(it) }) {
            put(m.name.lowercase(), m.name)
            for (a in m.aliases) put(a.lowercase(), m.name)
        }
        val fromPrograms = toMap()
        for (s in sessions) for (e in s.entries) {
            // `!all` drops the aliases logs added; the programs' own stay
            if ((e as? Entry.Setting)?.setting?.key == "all") { clear(); putAll(fromPrograms); continue }
            val (name, variants) = (e as? Entry.Setting)?.setting?.alias() ?: continue
            if (variants.isEmpty()) { // `!alias Name` clears its aliases
                val canon = get(name.lowercase()) ?: name
                keys.filter { get(it) == canon && it != canon.lowercase() }.forEach { remove(it) }
                continue
            }
            put(name.lowercase(), name)
            for (v in variants) put(v.lowercase(), name)
        }
    }

    fun canonical(name: String): String = aliases[name.trim().lowercase()] ?: name.trim()
    fun key(name: String) = canonical(name).lowercase()

    /**
     * Latest bodyweight on or before [date] from the body log. The preamble `bw` fallback in the spec
     * belongs to the program a session was run from, so history views leave it out.
     */
    fun bodyweight(date: Day): Double? =
        body.lastOrNull { it.date <= date && "bw" in it.values }?.values?.get("bw")

    companion object {
        /** [files] maps a path relative to the data folder (e.g. `logs/2026-12-09.md`) to its text. */
        fun load(files: Map<String, String>): Workspace {
            val sessions = mutableListOf<Session>()
            val programs = mutableListOf<Program>()
            val body = mutableListOf<BodyEntry>()
            val diags = mutableListOf<Diagnostic>()
            for ((path, text) in files.entries.sortedBy { it.key }) {
                val base = path.substringAfterLast('/')
                when {
                    !path.endsWith(".md") || isIgnoredPath(path) -> {}
                    path.startsWith("logs/") && isIgnored(text) -> {}
                    path.startsWith("logs/") -> parseLog(text, path).let { sessions += it.value; diags += it.diagnostics }
                    path.startsWith("programs/") && isIgnored(text) -> {}
                    path.startsWith("programs/") -> parseProgram(text, path).let { programs += it.value; diags += it.diagnostics }
                    path.startsWith("body/") && Regex("""^bw-(\d{4})\.md$""").matches(base) ->
                        parseBodyLog(text, path, base.substring(3, 7).toInt()).let { body += it.value; diags += it.diagnostics }
                }
            }
            sessions.sortWith(compareBy<Session> { it.date }.thenBy { it.file }.thenBy { it.line })
            body.sortBy { it.date }
            return Workspace(sessions, programs, body, diags)
        }
    }
}
