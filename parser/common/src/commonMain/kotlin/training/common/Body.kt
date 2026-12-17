package training.common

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
fun bodySeries(body: List<BodyEntry>, weightUnit: String = "kg"): List<BodySeries> {
    val byName = linkedMapOf<String, MutableMap<Day, Double>>()
    for (e in body) for ((k, v) in e.values) byName.getOrPut(k) { linkedMapOf() }[e.date] = v
    val names = byName.keys.sortedBy { KNOWN_ORDER.indexOf(it).let { i -> if (i < 0) KNOWN_ORDER.size else i } }
    return names.map { n -> BodySeries(n, bodyUnit(n, weightUnit), byName.getValue(n).entries.sortedBy { it.key }.map { it.key to it.value }) }
}

/**
 * Adds a line for [date] with [values] to a body log text (null: a new file). Columns follow the file's
 * last header (none: `bw waist`); a name not among them starts a new header that keeps the old columns
 * and adds it, so earlier lines read the same. Missing values in the middle are `-`, trailing ones left off.
 * Only the given values are written: the parser takes the last value per measurement per day, so an
 * earlier line the same day keeps its other values.
 */
fun addBodyEntry(text: String?, date: Day, values: Map<String, Double>): String {
    require(values.isNotEmpty()) { "no values" }
    val want = values.mapKeys { it.key.lowercase() }
    val columns = text?.replace("\r\n", "\n")?.split('\n')?.map { it.trim() }?.lastOrNull { it.startsWith("# ") }
        ?.substring(2)?.trim()?.split(Regex("""\s+"""))?.map { it.lowercase() } ?: listOf("bw", "waist")
    val added = want.keys.filter { it !in columns }
    val all = columns + added
    val header = if (added.isEmpty()) "" else "# " + all.joinToString(" ") + "\n"
    val last = all.indexOfLast { it in want }
    val mmdd = date.month.toString().padStart(2, '0') + date.day.toString().padStart(2, '0')
    val line = (listOf(mmdd) + all.take(last + 1).map { c -> want[c]?.let { fmtNum(it) } ?: "-" }).joinToString(" ")
    val base = text?.trimEnd()?.let { if (it.isEmpty()) "" else it + "\n" } ?: ""
    return base + header + line + "\n"
}

/** True for a name usable as a body log column: a letter, then letters or digits. */
fun isBodyColumn(name: String): Boolean = Regex("""^[a-zA-Z][a-zA-Z0-9]*$""").matches(name)

data class BodyEntry(val line: Int, val date: Day, val values: Map<String, Double>)

/** `body/bw-2026.md`: `MMDD` + values in column order; `# bw waist …` sets the columns. */
fun parseBodyLog(text: String, file: String, year: Int): Parsed<List<BodyEntry>> {
    val r = Reporter(file)
    var columns = listOf("bw", "waist")
    val out = mutableListOf<BodyEntry>()
    textLines(text).forEachIndexed { idx, raw ->
        val n = idx + 1
        val t = raw.trim()
        if (t.isEmpty() || t.startsWith("//")) return@forEachIndexed
        if (t.startsWith("# ")) {
            columns = t.substring(2).trim().split(Regex("""\s+""")).map { it.lowercase() }
            return@forEachIndexed
        }
        val words = t.substringBefore("//").trim().split(Regex("""\s+"""))
        if (!Regex("""^\d{4}$""").matches(words[0])) { r.error(n, "body log line must start with MMDD: $t"); return@forEachIndexed }
        val date = Day.parse("$year-${words[0].substring(0, 2)}-${words[0].substring(2)}")
        if (date == null) { r.error(n, "bad date: ${words[0]}"); return@forEachIndexed }
        val values = linkedMapOf<String, Double>()
        words.drop(1).forEachIndexed { i, v ->
            val col = columns.getOrNull(i)
            when {
                col == null -> r.error(n, "more values than columns (${columns.joinToString(" ")})")
                v == "-" -> {}
                v.toDoubleOrNull() == null -> r.error(n, "bad value for $col: $v")
                else -> values[col] = v.toDouble()
            }
        }
        out += BodyEntry(n, date, values)
    }
    return Parsed(out, r.diagnostics.toList())
}

/** Latest bodyweight on or before [date] in the body log [body] (sorted by date), or null. */
fun bodyweight(body: List<BodyEntry>, date: Day): Double? =
    body.lastOrNull { it.date <= date && "bw" in it.values }?.values?.get("bw")
