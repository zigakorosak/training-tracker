package training.nutrition

import training.syntax.Day
import training.syntax.Parsed
import training.syntax.Reporter
import training.syntax.parseYaml

// Food, recipe, log, pantry and shopping files (spec: nutrition-syntax.md).

/** A unit of a food: `- slice 30g` = one slice weighs 30 g; `- ml 1.05g` = 1 ml weighs 1.05 g. */
data class FoodUnit(val name: String, val grams: Double)

data class Food(
    val file: String,
    val name: String,
    val aliases: List<String>,
    /** Values are for this amount: 100 g (default), 100 ml, or one dose (`per: 1`). */
    val per: Amount,
    /** Nutrient key to amount, in the nutrient's unit, for [per]. */
    val values: Map<String, Double>,
    val units: List<FoodUnit>,
    /** Cooked weight as % of raw, for `cooked` lines. */
    val cooked: Double?,
    /** Foods that supply nutrients this one lacks; energy and macros are never borrowed. */
    val like: List<String>,
    val tags: List<String>,
)

data class Recipe(
    val file: String,
    val name: String,
    val aliases: List<String>,
    val serves: Double,
    /** Cooked weight of the whole recipe in g; needed to log it in grams. */
    val yieldGrams: Double?,
    val tags: List<String>,
    val ingredients: List<FoodLine>,
)

/** One day of the food log. Blocks with the same date are one day. */
data class FoodDay(
    val file: String,
    val line: Int,
    val date: Day,
    /** Not fully logged: left out of averages. */
    val partial: Boolean,
    val tags: List<String>,
    val settings: Map<String, String>,
    val lines: List<FoodLine>,
)

/** A pantry or shopping item; [section] is the heading above it, [done] the checkbox on the shopping list. */
data class ListItem(val section: String?, val line: FoodLine, val done: Boolean = false)

private fun lines(text: String) = text.replace("\r\n", "\n").split('\n')

private fun baseName(file: String) = file.substringAfterLast('/').removeSuffix(".md")

/** Splits off a `---` preamble: (preamble map, first body line index). */
private fun preamble(all: List<String>, r: Reporter): Pair<Map<String, Any>, Int> {
    if (all.firstOrNull()?.trim() != "---") return emptyMap<String, Any>() to 0
    val end = all.drop(1).indexOfFirst { it.trim() == "---" }
    if (end < 0) { r.error(1, "preamble has no closing ---"); return emptyMap<String, Any>() to 0 }
    return parseYaml(all.subList(1, end + 1), 2, r) to end + 2
}

/** A preamble list, written as `- ` items or `[a, b]`. */
private fun list(v: Any?): List<String> = when (v) {
    null -> emptyList()
    is List<*> -> v.map { it.toString().trim() }.filter { it.isNotEmpty() }
    else -> v.toString().trim().let { t ->
        // `[a, b]` is a list; a plain value is one item, so a name with a comma (`Rice, dry`) stays whole
        if (t.startsWith("[") && t.endsWith("]")) splitQuoted(t.substring(1, t.length - 1)) else listOf(t).filter { it.isNotEmpty() }
    }
}

/** `a, "Rice, dry", b`: commas outside quotes split. */
private fun splitQuoted(s: String): List<String> {
    val out = mutableListOf<String>()
    val cur = StringBuilder()
    var quote: Char? = null
    for (ch in s) {
        when {
            quote != null && ch == quote -> quote = null
            quote == null && (ch == '"' || ch == '\'') -> quote = ch
            quote == null && ch == ',' -> { out += cur.toString().trim(); cur.clear() }
            else -> cur.append(ch)
        }
    }
    out += cur.toString().trim()
    return out.filter { it.isNotEmpty() }
}

private fun number(v: Any?): Double? = v?.toString()?.trim()?.toDoubleOrNull()

/** The line of a preamble key, for messages (the preamble parser does not keep it). */
private fun keyLine(all: List<String>, key: String) = all.indexOfFirst { it.trimStart().startsWith("$key:") }.let { if (it < 0) 1 else it + 1 }

fun parseFood(text: String, file: String): Parsed<Food> {
    val r = Reporter(file)
    val all = lines(text)
    val (pre, _) = preamble(all, r)
    val values = linkedMapOf<String, Double>()
    var units = emptyList<FoodUnit>()
    var per = Amount(100.0, "g")
    var cooked: Double? = null
    var salt: Double? = null
    for ((k, v) in pre) {
        val n = keyLine(all, k)
        when (val key = k.lowercase()) {
            "aliases", "like", "tags", "store", "brand", "source", "ignore", "url", "barcode" -> {}
            "per" -> per = when (val s = v.toString().trim()) {
                "1" -> Amount(1.0, null)
                else -> parseAmount("@$s")?.takeIf { it.unit == "g" || it.unit == "ml" } ?: run { r.error(n, "per is 100g, 100ml or 1 (one dose): $s"); per }
            }
            "units" -> units = list(v).mapNotNull { item ->
                val m = Regex("""^(\S+)\s+(\d+(?:\.\d+)?)g$""").matchEntire(item)
                if (m == null) { r.error(n, "units entry is - name weight, e.g. - slice 30g: $item"); null }
                else FoodUnit(m.groupValues[1].lowercase(), m.groupValues[2].toDouble())
            }
            "cooked" -> cooked = v.toString().trim().removeSuffix("%").toDoubleOrNull()?.takeIf { it > 0 }
                ?: run { r.error(n, "cooked is the cooked weight as % of raw, e.g. 72%"); null }
            "salt" -> salt = number(v) ?: run { r.error(n, "salt takes a number of g"); null }
            else -> {
                val nk = Nutrients.key(key)
                when {
                    nk == null -> {} // any other property is ignored (spec: Nutrients)
                    number(v) == null -> r.error(n, "$k takes a number")
                    else -> values[nk] = number(v)!!
                }
            }
        }
    }
    // salt is read as sodium, unless sodium is given
    if (salt != null && "sodium" !in values) values["sodium"] = salt * Nutrients.SODIUM_PER_G_SALT
    return Parsed(Food(file, baseName(file), list(pre["aliases"]), per, values, units, cooked, list(pre["like"]), list(pre["tags"])), r.diagnostics)
}

fun parseRecipe(text: String, file: String): Parsed<Recipe> {
    val r = Reporter(file)
    val all = lines(text)
    val (pre, start) = preamble(all, r)
    val serves = pre["serves"]?.let { number(it)?.takeIf { s -> s > 0 } ?: run { r.error(keyLine(all, "serves"), "serves takes a number"); null } } ?: 1.0
    val yieldG = pre["yield"]?.let { y -> parseAmount("@$y")?.takeIf { it.unit == "g" }?.value ?: run { r.error(keyLine(all, "yield"), "yield is a weight, e.g. 620g"); null } }
    val ingredients = mutableListOf<FoodLine>()
    var section: String? = null
    for (i in start until all.size) {
        val n = i + 1
        val t = all[i].trim()
        when {
            t.isEmpty() || t.startsWith("//") -> {}
            t.startsWith("## ") -> section = t.substring(3).trim().lowercase()
            t.startsWith("#") && t.getOrNull(1).let { it == '#' || it == ' ' } -> {} // # title, ### group
            section == "ingredients" -> parseFoodLine(t, n, r, allowMeal = false)?.let { ingredients += it }
            else -> {} // steps and notes are free text
        }
    }
    if (ingredients.isEmpty()) r.warn(1, "no ## Ingredients")
    return Parsed(Recipe(file, baseName(file), list(pre["aliases"]), serves, yieldG, list(pre["tags"]), ingredients), r.diagnostics)
}

private val reDayHeader = Regex("""^#\s+(\d{4}-\d{2}-\d{2})(.*)$""")

/** A log file: one or more `# YYYY-MM-DD` blocks. Indented lines below a recipe line are its parts. */
fun parseFoodLog(text: String, file: String): Parsed<List<FoodDay>> {
    val r = Reporter(file)
    val all = lines(text)
    val (_, start) = preamble(all, r)
    val days = mutableListOf<FoodDay>()
    var header: FoodDay? = null
    val body = mutableListOf<FoodLine>()
    val meals = mutableListOf<Char>()
    fun close() {
        header?.let { days += it.copy(lines = body.toList()) }
        header = null; body.clear(); meals.clear()
    }
    for (i in start until all.size) {
        val n = i + 1
        val raw = all[i]
        val t = raw.trim()
        if (t.isEmpty() || t.startsWith("//")) continue
        val h = reDayHeader.matchEntire(t)
        if (h != null) {
            close()
            val date = Day.parse(h.groupValues[1])
            if (date == null) { r.error(n, "bad date: ${h.groupValues[1]}"); continue }
            var partial = false
            val tags = mutableListOf<String>()
            val settings = linkedMapOf<String, String>()
            for (w in h.groupValues[2].trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }) {
                when {
                    w == "partial" -> partial = true
                    w.startsWith("#") -> tags += w.substring(1)
                    '=' in w -> settings[w.substringBefore('=').lowercase()] = w.substringAfter('=')
                    else -> r.error(n, "unknown header token: $w (a day header is # YYYY-MM-DD [partial] [key=value] [#tags])")
                }
            }
            header = FoodDay(file, n, date, partial, tags, settings, emptyList())
            continue
        }
        if (t.startsWith("#")) { r.error(n, "headings in a food log are days: # YYYY-MM-DD"); continue }
        if (header == null) { r.error(n, "line before the first # YYYY-MM-DD"); continue }
        if (t.startsWith("!")) continue // settings (!diet, !target) come with diets; read later
        val l = parseFoodLine(t, n, r) ?: continue
        val indented = raw.first().isWhitespace()
        if (indented && body.isNotEmpty()) {
            val parent = body.removeAt(body.lastIndex)
            body += parent.copy(parts = parent.parts + l)
            continue
        }
        if (indented) r.warn(n, "indented line without a recipe line above it")
        l.meal?.let { m ->
            if (meals.lastOrNull() != m) {
                if (m in meals) r.error(n, "meal $m comes back after another meal")
                meals += m
            }
        }
        body += l
    }
    close()
    return Parsed(days, r.diagnostics)
}

/** `pantry.md`: food lines under free headings. `shopping.md`: `- [ ]` / `- [x]` lines. */
fun parseItemList(text: String, file: String): Parsed<List<ListItem>> {
    val r = Reporter(file)
    val out = mutableListOf<ListItem>()
    var section: String? = null
    for ((i, raw) in lines(text).withIndex()) {
        val n = i + 1
        val t = raw.trim()
        when {
            t.isEmpty() || t.startsWith("//") -> {}
            t.startsWith("#") -> section = t.trimStart('#').trim()
            else -> {
                val m = Regex("""^- \[([ xX])]\s*(.*)$""").matchEntire(t)
                val text2 = m?.groupValues?.get(2) ?: t
                // not food (kitchen paper) is fine: any name works
                parseFoodLine(text2, n, r, allowMeal = false)?.let { out += ListItem(section, it, m?.groupValues?.get(1)?.lowercase() == "x") }
            }
        }
    }
    return Parsed(out, r.diagnostics)
}
