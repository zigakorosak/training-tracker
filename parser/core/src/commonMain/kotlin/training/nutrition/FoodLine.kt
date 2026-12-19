package training.nutrition

import training.syntax.Day
import training.syntax.Reporter

// One food line means the same thing in a recipe, a diet, a log, the pantry and the shopping list
// (spec: Food line): an optional meal letter, the name, `@` and the amount, then tokens in any order.

/**
 * An amount (spec: Amounts). [unit] is `g`, `ml`, a named unit (`slice`), or null for a bare count
 * (`@2`: the food's first unit, a dose or a recipe serving). [of] is set for a ratio (`@70%flour`):
 * [value] is then a percentage of that ingredient's weight.
 */
data class Amount(val value: Double, val unit: String?, val estimated: Boolean = false, val of: String? = null) {
    override fun toString(): String {
        val v = fmt(value)
        return "@" + (if (estimated) "~" else "") + when {
            of != null -> "$v%$of"
            unit == null -> v
            else -> v + unit
        }
    }
}

/** A value typed on a line (`kcal~900`, `iron=2mg`), for the amount on that line. */
data class LineValue(val amount: Double, val estimated: Boolean)

/** What actually happened, from `[ ]` at the end of a log line (spec: What counts as eaten). */
sealed interface Outcome {
    /** `[]`: planned, not eaten yet. */
    data object Planned : Outcome

    /** `[-]`: planned, skipped. */
    data object Skipped : Outcome

    /** `[@200g]`, `[Skyr @250g 08:10 // note]`: eaten, maybe another amount, food or time. */
    data class Eaten(val substitute: String?, val amount: Amount?, val usual: Boolean, val time: Int?, val note: String?) : Outcome
}

data class FoodLine(
    val line: Int,
    /** `A.`: the meal it belongs to; null for a line that stands on its own. */
    val meal: Char?,
    /** As written, without `[[ ]]`; for `[[Quark|skyr]]` the target, Quark. Empty for a slot. */
    val name: String,
    /** `#vegetable @250g` in a recipe: any food with this tag. */
    val slot: String? = null,
    val amount: Amount? = null,
    /** Bare `@`: the usual amount, the last one logged for this food. */
    val usual: Boolean = false,
    /** Minutes after midnight (`07:30`). */
    val time: Int? = null,
    val values: Map<String, LineValue> = emptyMap(),
    /** `( A | B @200g )`: alternatives in order of preference. */
    val alternatives: List<FoodLine> = emptyList(),
    val optional: Boolean = false,
    val noScale: Boolean = false,
    val cooked: Boolean = false,
    /** `serving=310g`: what one serving of a recipe weighed. */
    val serving: Double? = null,
    /** `bb=2026-12-20`: best before. */
    val bestBefore: Day? = null,
    val tags: List<String> = emptyList(),
    val outcome: Outcome? = null,
    val comment: String? = null,
    /** Indented lines below a recipe line in a log: one serving of that recipe as eaten that day. */
    val parts: List<FoodLine> = emptyList(),
)

private val reMeal = Regex("""^([A-Za-z])\.\s+""")
private val reTime = Regex("""^(\d{1,2}):(\d{2})$""")
private val reAttached = Regex("""^(kcal|protein|carbs|fat|fiber|p|c|f)(~?)(\d+(?:\.\d+)?)$""", RegexOption.IGNORE_CASE)
private val reKeyValue = Regex("""^([a-z_0-9]+)=(~?)(.+)$""", RegexOption.IGNORE_CASE)
private val reAmount = Regex("""^@(~?)(\d+(?:\.\d+)?|\d+/\d+)([a-z]*)$""", RegexOption.IGNORE_CASE)
private val reRatio = Regex("""^@(~?)(\d+(?:\.\d+)?)%(\S+)$""", RegexOption.IGNORE_CASE)
private val flags = setOf("opt", "noscale", "cooked")

internal fun fmt(v: Double) = if (v == v.toLong().toDouble()) v.toLong().toString() else ((kotlin.math.round(v * 1000) / 1000).toString())

/** Units with a fixed size: weights to g, volumes to ml. */
internal val fixedUnits = mapOf(
    "g" to ("g" to 1.0), "kg" to ("g" to 1000.0),
    "ml" to ("ml" to 1.0), "l" to ("ml" to 1000.0), "dl" to ("ml" to 100.0),
    "tsp" to ("ml" to 5.0), "tbsp" to ("ml" to 15.0),
)

/** `@250g`, `@2`, `@2slice`, `@1/2`, `@~150g`, `@70%flour`; null when it is not an amount. Weights and volumes come back in g and ml. */
fun parseAmount(t: String): Amount? {
    reRatio.matchEntire(t)?.let { return Amount(it.groupValues[2].toDouble(), "%", it.groupValues[1] == "~", it.groupValues[3].lowercase()) }
    val m = reAmount.matchEntire(t) ?: return null
    val est = m.groupValues[1] == "~"
    val n = m.groupValues[2]
    val v = if ('/' in n) n.split('/').let { (a, b) -> if (b.toDouble() == 0.0) return null else a.toDouble() / b.toDouble() } else n.toDouble()
    val u = m.groupValues[3].lowercase()
    if (u.isEmpty()) return Amount(v, null, est)
    fixedUnits[u]?.let { (base, f) -> return Amount(v * f, base, est) }
    return Amount(v, u, est)
}

private fun parseTime(t: String): Int? {
    val m = reTime.matchEntire(t) ?: return null
    val h = m.groupValues[1].toInt()
    val mm = m.groupValues[2].toInt()
    return if (h < 24 && mm < 60) h * 60 + mm else null
}

/** `[[Quark]]`, `[[Quark|skyr]]` -> Quark; anything else unchanged. */
private fun unlink(name: String): String {
    val t = name.trim()
    if (!t.startsWith("[[") || !t.endsWith("]]")) return t
    return t.substring(2, t.length - 2).substringBefore('|').trim()
}

/** A word that is a token rather than part of a name, on a line without `@`. */
private fun isToken(w: String) =
    w.startsWith("@") || w.startsWith("#") || w.lowercase() in flags || parseTime(w) != null ||
        reAttached.matches(w) || reKeyValue.matches(w) || w.startsWith("(")

/** Splits off a `[ ]` result at the end, which is not a `[[wikilink]]`. Returns (rest, inside) or (text, null). */
private fun splitOutcome(text: String): Pair<String, String?> {
    val t = text.trimEnd()
    if (!t.endsWith("]") || t.endsWith("]]")) return t to null
    var depth = 0
    for (i in t.indices.reversed()) {
        when (t[i]) {
            ']' -> depth++
            '[' -> {
                depth--
                if (depth == 0) {
                    if (i > 0 && t[i - 1] == '[') return t to null
                    return t.substring(0, i).trimEnd() to t.substring(i + 1, t.length - 1).trim()
                }
            }
        }
    }
    return t to null
}

/** Splits off a `//` comment, outside wikilinks. */
private fun splitComment(text: String): Pair<String, String?> {
    val i = text.indexOf("//")
    if (i < 0) return text to null
    return text.substring(0, i).trimEnd() to text.substring(i + 2).trim().ifEmpty { null }
}

/**
 * Parses one food line. [allowMeal] is false in recipes, where letters are not used.
 * Never throws: problems go to [r] and the line keeps what could be read.
 */
fun parseFoodLine(raw: String, n: Int, r: Reporter, allowMeal: Boolean = true): FoodLine? {
    var t = raw.trim().removePrefix("- ").trim()
    if (t.isEmpty() || t.startsWith("//")) return null
    var meal: Char? = null
    reMeal.find(t)?.let { m ->
        if (!allowMeal) r.error(n, "meal letters are for logs and diets; recipes use plain lines")
        meal = m.groupValues[1].uppercase()[0]
        t = t.substring(m.range.last + 1)
    }
    val (beforeOutcome, inside) = splitOutcome(t)
    val (body, comment) = splitComment(beforeOutcome)
    val outcome = inside?.let { parseOutcome(it, n, r) }
    // alternatives: one ( ... | ... ) group
    var rest = body
    var alternatives = emptyList<FoodLine>()
    val open = rest.indexOf('(')
    if (open >= 0) {
        val close = rest.indexOf(')', open)
        if (close < 0) r.error(n, "( without a closing )")
        else {
            alternatives = rest.substring(open + 1, close).split('|').mapNotNull { a ->
                parseFoodLine(a, n, r, allowMeal = false)?.takeIf { it.name.isNotEmpty() || it.slot != null }
            }
            if (alternatives.isEmpty()) r.error(n, "empty alternatives ( )")
            rest = (rest.substring(0, open) + " " + rest.substring(close + 1)).trim()
        }
    }
    val words = rest.split(Regex("""\s+""")).filter { it.isNotEmpty() }
    // the name runs up to @ (with one), or up to the first token (without)
    val at = rest.indexOf('@')
    val nameText: String
    val tokens: List<String>
    if (at >= 0) {
        nameText = rest.substring(0, at).trim()
        tokens = rest.substring(at).split(Regex("""\s+""")).filter { it.isNotEmpty() }
    } else {
        val k = words.indexOfFirst { isToken(it) && !it.startsWith("[[") }.let { if (it < 0) words.size else it }
        nameText = words.take(k).joinToString(" ")
        tokens = words.drop(k)
    }
    // a slot: the line starts with #tag (`#vegetable @250g`)
    var slot: String? = null
    var name = unlink(nameText)
    if (Regex("""^#\S+$""").matches(name)) { slot = name.substring(1).lowercase(); name = "" }
    var amount: Amount? = null
    var usual = false
    var time: Int? = null
    val values = linkedMapOf<String, LineValue>()
    var opt = false
    var noScale = false
    var cooked = false
    var serving: Double? = null
    var bb: Day? = null
    val tags = mutableListOf<String>()
    for ((i, w) in tokens.withIndex()) {
        val lw = w.lowercase()
        when {
            w == "@" -> if (amount != null || usual) r.error(n, "two amounts on one line") else usual = true
            w.startsWith("@") -> {
                val a = parseAmount(w)
                when {
                    a == null -> r.error(n, "bad amount: $w (e.g. @250g, @2, @1tbsp, @~150g)")
                    amount != null || usual -> r.error(n, "two amounts on one line")
                    else -> amount = a
                }
            }
            w.startsWith("#") && w.length > 1 -> {
                if (name.isEmpty() && slot == null && i == 0) slot = w.substring(1).lowercase() else tags += w.substring(1)
            }
            lw == "opt" -> opt = true
            lw == "noscale" -> noScale = true
            lw == "cooked" -> cooked = true
            parseTime(w) != null -> time = parseTime(w)
            reAttached.matches(w) -> {
                val m = reAttached.matchEntire(w)!!
                val key = Nutrients.key(m.groupValues[1])!!
                values[key] = LineValue(m.groupValues[3].toDouble(), m.groupValues[2] == "~")
            }
            reKeyValue.matches(w) -> {
                val m = reKeyValue.matchEntire(w)!!
                val k = m.groupValues[1].lowercase()
                val est = m.groupValues[2] == "~"
                val v = m.groupValues[3]
                when (k) {
                    "serving" -> serving = parseAmount("@$v")?.takeIf { it.unit == "g" }?.value
                        ?: run { r.error(n, "serving= takes a weight: serving=310g"); null }
                    "bb" -> bb = Day.parse(v) ?: run { r.error(n, "bb= takes a date: bb=2026-12-20"); null }
                    "salt" -> lineValue(v, "g", n, r, w)?.let { values["sodium"] = LineValue(it * Nutrients.SODIUM_PER_G_SALT, est) }
                    else -> {
                        val key = Nutrients.key(k)
                        if (key == null) r.error(n, "unknown nutrient: $k")
                        else lineValue(v, Nutrients[key]!!.unit, n, r, w)?.let { values[key] = LineValue(it, est) }
                    }
                }
            }
            else -> r.error(n, "unknown token: $w")
        }
    }
    if (name.isEmpty() && slot == null && values.isEmpty()) {
        r.error(n, "food line without a name")
        return null
    }
    if ('[' in name || ']' in name) r.error(n, "a name cannot contain [ or ]: $name")
    return FoodLine(
        n, meal, name, slot, amount, usual, time, values, alternatives, opt, noScale, cooked, serving, bb, tags,
        outcome, comment,
    )
}

/** `2mg`, `0.3`: a number, with the nutrient's own unit if one is written. */
private fun lineValue(v: String, unit: String, n: Int, r: Reporter, token: String): Double? {
    val m = Regex("""^(\d+(?:\.\d+)?)([a-z]*)$""", RegexOption.IGNORE_CASE).matchEntire(v)
    if (m == null) { r.error(n, "bad value: $token"); return null }
    val u = m.groupValues[2].lowercase()
    if (u.isNotEmpty() && u != unit) { r.error(n, "$token: the unit is $unit"); return null }
    return m.groupValues[1].toDouble()
}

/** The inside of `[ ]`: empty = planned, `-` = skipped, else what was eaten. */
private fun parseOutcome(inside: String, n: Int, r: Reporter): Outcome {
    if (inside.isEmpty()) return Outcome.Planned
    if (inside == "-") return Outcome.Skipped
    val (body, note) = splitComment(inside)
    val words = body.split(Regex("""\s+""")).filter { it.isNotEmpty() }
    val k = words.indexOfFirst { it.startsWith("@") || parseTime(it) != null || it.startsWith("#") }.let { if (it < 0) words.size else it }
    val sub = words.take(k).joinToString(" ").ifEmpty { null }?.let { unlink(it) }
    var amount: Amount? = null
    var usual = false
    var time: Int? = null
    for (w in words.drop(k)) {
        when {
            w == "@" -> usual = true
            w.startsWith("@") -> amount = parseAmount(w) ?: run { r.error(n, "bad amount in [ ]: $w"); null }
            parseTime(w) != null -> time = parseTime(w)
            w.startsWith("#") -> {}
            else -> r.error(n, "unknown token in [ ]: $w")
        }
    }
    return Outcome.Eaten(sub, amount, usual, time, note)
}
