package training.syntax

/** One body measurement over time: its column name, unit and one value per day (the last entry of a day wins). */
data class BodySeries(val name: String, val unit: String, val points: List<Pair<Day, Double>>) {
    val label: String get() = bodyLabel(name)
}

private val KNOWN_ORDER = listOf("bw", "waist", "hips", "chest", "neck", "arm", "arml", "armr", "thigh", "calf", "rhr", "sleep")

/** The unit of a body log column (see the body log table in docs/syntax.md); "" for a custom one. */
fun bodyUnit(name: String, weightUnit: String = "kg"): String = when (name.lowercase()) {
    "bw" -> weightUnit
    "waist", "hips", "chest", "neck", "arm", "arml", "armr", "thigh", "calf" -> "cm"
    "rhr" -> "bpm"
    "sleep" -> "h"
    else -> ""
}

/** A display name: "Bodyweight", "Waist", "Arm (left)", "Resting heart rate", or the column capitalised. */
fun bodyLabel(name: String): String = when (name.lowercase()) {
    "bw" -> "Bodyweight"
    "arml" -> "Arm (left)"
    "armr" -> "Arm (right)"
    "rhr" -> "Resting heart rate"
    else -> name.replaceFirstChar { it.uppercase() }
}

/** Every measurement with at least one value, bodyweight first, then the usual ones, then custom ones as they appear. */
fun bodySeries(ws: Workspace, weightUnit: String = "kg"): List<BodySeries> {
    val byName = linkedMapOf<String, MutableMap<Day, Double>>()
    for (e in ws.body) for ((k, v) in e.values) byName.getOrPut(k) { linkedMapOf() }[e.date] = v
    val names = byName.keys.sortedBy { KNOWN_ORDER.indexOf(it).let { i -> if (i < 0) KNOWN_ORDER.size else i } }
    return names.map { n -> BodySeries(n, bodyUnit(n, weightUnit), byName.getValue(n).entries.sortedBy { it.key }.map { it.key to it.value }) }
}

/**
 * Adds a line for [date] with [values] to a body log text (null: a new file). Columns follow the file's
 * last header (none: `bw waist`); a name not among them starts a new header that keeps the old columns
 * and adds it, so earlier lines read the same. Missing values in the middle are `-`, trailing ones left off.
 * Only the given values are written: the parser takes the last value per measurement per day, so an
 * earlier line the same day keeps its other values.
 * Each value gets as many decimals as that measurement has had before (80 -> `80.0` after `79.5`),
 * looked up in [text], then in [previous] (last year's file, for the first entry of a year).
 */
fun addBodyEntry(text: String?, date: Day, values: Map<String, Double>, previous: String? = null): String {
    require(values.isNotEmpty()) { "no values" }
    val want = values.mapKeys { it.key.lowercase() }
    val columns = text?.replace("\r\n", "\n")?.split('\n')?.map { it.trim() }?.lastOrNull { it.startsWith("# ") }
        ?.substring(2)?.trim()?.split(Regex("""\s+"""))?.map { it.lowercase() } ?: listOf("bw", "waist")
    val added = want.keys.filter { it !in columns }
    val all = columns + added
    val header = if (added.isEmpty()) "" else "# " + all.joinToString(" ") + "\n"
    val last = all.indexOfLast { it in want }
    val mmdd = date.month.toString().padStart(2, '0') + date.day.toString().padStart(2, '0')
    val used = bodyDecimals(previous) + bodyDecimals(text)
    val line = (listOf(mmdd) + all.take(last + 1).map { c -> want[c]?.let { fmtDecimals(it, used[c] ?: 0) } ?: "-" }).joinToString(" ")
    val base = text?.trimEnd()?.let { if (it.isEmpty()) "" else it + "\n" } ?: ""
    return base + header + line + "\n"
}

/** True for a name usable as a body log column: a letter, then letters or digits. */
fun isBodyColumn(name: String): Boolean = Regex("""^[a-zA-Z][a-zA-Z0-9]*$""").matches(name)

private val plainNumber = Regex("""^\d+(?:\.(\d+))?$""")

/** The most decimals each column of a body log text has used, by column name. */
internal fun bodyDecimals(text: String?): Map<String, Int> {
    val most = mutableMapOf<String, Int>()
    var columns = listOf("bw", "waist")
    for (raw in text?.split('\n') ?: emptyList()) {
        val t = raw.trim()
        if (t.startsWith("# ")) { columns = t.substring(2).trim().split(Regex("""\s+""")).map { it.lowercase() }; continue }
        val words = t.split(Regex("""\s+"""))
        if (words.size < 2 || !Regex("""^\d{4}$""").matches(words[0])) continue
        words.drop(1).forEachIndexed { i, w ->
            val c = columns.getOrNull(i) ?: return@forEachIndexed
            val m = plainNumber.matchEntire(w) ?: return@forEachIndexed
            val d = m.groupValues[1].length
            if (d > (most[c] ?: 0)) most[c] = d
        }
    }
    return most
}

/** [v] with at least [decimals] decimals (`80` -> `80.0`), never cutting the ones it has. */
internal fun fmtDecimals(v: Double, decimals: Int): String {
    val s = fmtNum(v)
    val has = s.substringAfter('.', "").length
    if (decimals <= has) return s
    return (if ('.' in s) s else "$s.") + "0".repeat(decimals - has)
}
