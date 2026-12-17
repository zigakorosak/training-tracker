package training.common

// The preamble (YAML frontmatter) and ignore rules, the same for every kind of file.

/** A folder named `ignore` (any case) anywhere in the data folder is never read (spec: Overview). */
const val IGNORE_FOLDER = "ignore"

fun isIgnoredPath(path: String): Boolean = path.split('/').dropLast(1).any { it.equals(IGNORE_FOLDER, ignoreCase = true) }

/**
 * `ignore: true` (or `yes`) in a program's or log's preamble: the whole file is skipped, as if it were not there
 * (spec: Program preamble). Read before parsing, so an unfinished program's errors don't show either.
 */
fun isIgnored(text: String): Boolean {
    val all = textLines(text)
    if (all.firstOrNull()?.trim() != "---") return false
    val key = Regex("""^ignore\s*:\s*(\S+)$""", RegexOption.IGNORE_CASE)
    for (l in all.drop(1)) {
        val t = l.trim()
        if (t == "---") break
        key.matchEntire(t)?.let { return it.groupValues[1].lowercase() in setOf("true", "yes") }
    }
    return false
}

/**
 * The small YAML subset the preamble uses: `key: value`, `key: [a, b]`, and `key:` followed by `- item` lines
 * (indented or not), which is how Obsidian writes list properties. Items carry no `:`, so Obsidian keeps them
 * as plain text. [checkItem] checks each list item so errors point at its line; [listKeys] must be written as lists.
 */
fun parseYaml(
    lines: List<String>, firstLine: Int, r: Reporter,
    listKeys: Set<String> = emptySet(),
    checkItem: (key: String, item: String, line: Int, r: Reporter) -> Unit = { _, _, _, _ -> },
): Map<String, Any> {
    val out = linkedMapOf<String, Any>()
    var listKey: String? = null
    lines.forEachIndexed { i, raw ->
        val n = firstLine + i
        if (raw.isBlank() || raw.trimStart().startsWith("#")) return@forEachIndexed
        val t = raw.trim()
        if (t == "-" || t.startsWith("- ")) {
            val k = listKey
            if (k == null) { r.error(n, "- item without a key: above it"); return@forEachIndexed }
            val item = unquote(t.substring(1).trim())
            if (item.isEmpty()) return@forEachIndexed
            if (Regex(""":(\s|$)""").containsMatchIn(item)) {
                r.error(n, "no : inside list items (Obsidian reads them as a map): write - ${item.replaceFirst(Regex(""":\s*"""), " ")}")
                return@forEachIndexed
            }
            checkItem(k, item, n, r)
            @Suppress("UNCHECKED_CAST")
            (out[k] as MutableList<String>) += item
            return@forEachIndexed
        }
        val ci = t.indexOf(':')
        if (raw.first().isWhitespace() && listKey != null) {
            val hint = if (ci < 0) t else {
                val name = t.substring(0, ci).trim()
                val v = t.substring(ci + 1).trim()
                when (listKey) {
                    "maxes" -> "$name @$v"
                    "jumps" -> "$name j$v"
                    else -> "$name $v"
                }
            }
            r.error(n, "write list items as - $hint")
            return@forEachIndexed
        }
        if (ci < 0) { r.error(n, "preamble line needs key: value"); return@forEachIndexed }
        val k = t.substring(0, ci).trim()
        val v = unquote(t.substring(ci + 1).trim())
        if (v.isEmpty()) {
            listKey = k
            out[k] = mutableListOf<String>()
        } else {
            listKey = null
            out[k] = if (v.startsWith("[") && v.endsWith("]"))
                v.substring(1, v.length - 1).split(',').map { unquote(it.trim()) }.filter { it.isNotEmpty() }
                    .onEach { checkItem(k, it, n, r) }
            else v.also { if (k in listKeys) r.error(n, "$k is a list: put each entry on its own - line") }
        }
    }
    return out
}

private fun unquote(s: String) =
    if (s.length >= 2 && (s.first() == '"' && s.last() == '"' || s.first() == '\'' && s.last() == '\'')) s.substring(1, s.length - 1) else s

/** A preamble list field as strings, whether written as `[a, b]`, `- ` items or (rotation only) plain text. */
@Suppress("UNCHECKED_CAST")
fun Map<String, Any>.list(key: String): List<String> = when (val v = this[key]) {
    is List<*> -> v as List<String>
    is String -> listOf(v)
    else -> emptyList()
}
