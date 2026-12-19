package training.nutrition

import training.syntax.Day

// How totals are worked out (spec): each line becomes grams, then nutrients from the food's `per`
// values; every total carries its coverage, the share of the day's weight (without water) in which
// that nutrient was measured or borrowed.

/**
 * What a line, a recipe or a day adds up to. [weight] is the eaten weight without water; [covered]
 * and [borrowed] give, per nutrient, how much of that weight had it measured (or borrowed via `like`).
 */
data class Contribution(
    val values: Map<String, Double> = emptyMap(),
    val weight: Double = 0.0,
    val covered: Map<String, Double> = emptyMap(),
    val borrowed: Map<String, Double> = emptyMap(),
    /** Energy from estimated amounts or values (`@~150g`, `kcal~900`). */
    val estimatedKcal: Double = 0.0,
) {
    operator fun plus(o: Contribution) = Contribution(
        merge(values, o.values), weight + o.weight, merge(covered, o.covered), merge(borrowed, o.borrowed), estimatedKcal + o.estimatedKcal,
    )

    operator fun times(f: Double) = Contribution(
        values.mapValues { it.value * f }, weight * f, covered.mapValues { it.value * f }, borrowed.mapValues { it.value * f }, estimatedKcal * f,
    )

    fun estimated() = copy(estimatedKcal = values["kcal"] ?: 0.0)

    /** Share of the weight in which [key] was measured or borrowed; null when nothing with a weight was eaten. */
    fun coverage(key: String): Double? = if (weight <= 0) null else ((covered[key] ?: 0.0) / weight).coerceIn(0.0, 1.0)

    fun borrowedShare(key: String): Double? = if (weight <= 0) null else ((borrowed[key] ?: 0.0) / weight).coerceIn(0.0, 1.0)

    companion object {
        private fun merge(a: Map<String, Double>, b: Map<String, Double>) =
            (a.keys + b.keys).associateWith { (a[it] ?: 0.0) + (b[it] ?: 0.0) }
    }
}

/** A line of the day and what it added, or why it (or part of it) was not counted. */
data class LineTotal(val line: FoodLine, val contribution: Contribution?, val problem: String? = null)

data class DayTotals(val day: FoodDay, val lines: List<LineTotal>, val total: Contribution) {
    /** Lines eaten but not counted (unknown food, no amount), with the reason. */
    val notCounted get() = lines.filter { it.problem != null }
}

private class NotCounted(msg: String) : Exception(msg)

/** Works out totals over a [Kitchen]. */
class Totals(private val k: Kitchen) {

    fun day(d: FoodDay): DayTotals {
        val lines = d.lines.map { l ->
            if (Kitchen.eatenAs(l) == null) LineTotal(l, null)
            else try {
                val missing = mutableListOf<String>()
                val c = eaten(l, d.date, missing)
                LineTotal(l, c, missing.takeIf { it.isNotEmpty() }?.joinToString("; ", "not counted: "))
            } catch (e: NotCounted) {
                LineTotal(l, null, e.message)
            }
        }
        return DayTotals(d, lines, lines.mapNotNull { it.contribution }.fold(Contribution()) { a, b -> a + b })
    }

    fun day(date: Day): DayTotals? = k.day(date)?.let { day(it) }

    /** Average per complete day (not `partial`) in [from]..[to]; returns (average, days counted). */
    fun average(from: Day, to: Day): Pair<Contribution, Int> {
        val complete = k.days.filter { it.date in from..to && !it.partial }
        if (complete.isEmpty()) return Contribution() to 0
        val sum = complete.map { day(it).total }.fold(Contribution()) { a, b -> a + b }
        return sum * (1.0 / complete.size) to complete.size
    }

    /** One log line as eaten: a substitute, another amount, a copied recipe, values on the line, or a food. */
    private fun eaten(l: FoodLine, date: Day, missing: MutableList<String>): Contribution {
        val (name, written) = Kitchen.eatenAs(l)!!
        val usual = written == null && (l.usual || (l.outcome as? Outcome.Eaten)?.usual == true)
        val amount = written ?: if (usual) k.usualAmount(name, date) ?: throw NotCounted("no usual amount yet: log it with one once") else null
        val est = amount?.estimated == true
        // a copied recipe: the indented lines are one serving
        if (l.parts.isNotEmpty() && (l.outcome as? Outcome.Eaten)?.substitute == null) {
            // a part that cannot be counted leaves the rest counted, and is named
            val serving = l.parts.mapNotNull { p ->
                try { line(p, 0) } catch (e: NotCounted) { missing += "${p.name.ifEmpty { "#" + p.slot }} (${e.message})"; null }
            }.fold(Contribution()) { a, b -> a + b }
            val servings = when {
                amount == null -> throw NotCounted("no amount")
                amount.unit == null -> amount.value
                amount.unit == "g" -> amount.value / (l.serving ?: rawGrams(l.parts).takeIf { it > 0 } ?: throw NotCounted("no serving weight"))
                else -> throw NotCounted("a recipe is logged by serving (@1) or in grams")
            }
            return (serving * servings).let { if (est) it.estimated() else it }
        }
        // values typed on the line: for that line only
        if (l.values.isNotEmpty()) {
            val grams = amount?.takeIf { it.unit == "g" }?.value ?: 0.0
            val values = l.values.mapValues { it.value.amount }.toMutableMap()
            fillEnergy(values)
            val water = values["water"] ?: 0.0
            val w = (grams - water).coerceAtLeast(0.0)
            val c = Contribution(values, w, values.keys.associateWith { w })
            return if (est || l.values.values.any { it.estimated }) c.estimated() else c
        }
        if (amount == null) throw NotCounted("no amount")
        val c = item(name, amount, l.cooked, 0)
        return if (est) c.estimated() else c
    }

    /** A recipe ingredient or a copied recipe part, at its amount. */
    private fun line(l: FoodLine, depth: Int): Contribution {
        if (l.optional) return Contribution()
        val amount = l.amount ?: return Contribution() // to taste: not counted
        if (l.slot != null) {
            val choices = k.tagged(l.slot)
            if (choices.isEmpty()) throw NotCounted("no food tagged #${l.slot}")
            return choices.map { item(it.name, amount, l.cooked, depth) }.fold(Contribution()) { a, b -> a + b } * (1.0 / choices.size)
        }
        return item(l.name, amount, l.cooked, depth)
    }

    /** A food or recipe by name, at [amount]. */
    private fun item(name: String, amount: Amount, cooked: Boolean, depth: Int): Contribution {
        if (depth > 8) throw NotCounted("a recipe that contains itself")
        return when (val x = k.find(name) ?: throw NotCounted("unknown food: $name")) {
            is Food -> food(x, amount, cooked)
            is Recipe -> recipe(x, amount, depth)
            else -> throw NotCounted("unknown food: $name")
        }
    }

    /** Raw weight of a recipe's lines, for grams without a yield. */
    private fun rawGrams(lines: List<FoodLine>): Double = lines.sumOf { l ->
        val a = l.amount ?: return@sumOf 0.0
        val f = k.food(l.name) ?: return@sumOf 0.0
        runCatching { grams(f, a) }.getOrDefault(0.0)
    }

    private fun recipe(r: Recipe, amount: Amount, depth: Int): Contribution {
        val whole = r.ingredients.map { l ->
            if (l.amount?.of != null) {
                // `@70%flour`: a share of the weight of the ingredient named or aliased `flour`
                val base = r.ingredients.firstOrNull { b -> b.amount?.of == null && matches(b.name, l.amount.of) }
                    ?: throw NotCounted("${r.name}: no ingredient ${l.amount.of}")
                val g = k.food(base.name)?.let { grams(it, base.amount!!) } ?: throw NotCounted("${r.name}: ${base.name} has no weight")
                line(l.copy(amount = Amount(g * l.amount.value / 100, "g")), depth + 1)
            } else line(l, depth + 1)
        }.fold(Contribution()) { a, b -> a + b }
        val servings = when (amount.unit) {
            null -> amount.value
            "g" -> amount.value / ((r.yieldGrams ?: rawGrams(r.ingredients).takeIf { it > 0 } ?: throw NotCounted("${r.name}: no weight")) / r.serves)
            else -> throw NotCounted("a recipe is logged by serving (@1) or in grams")
        }
        return whole * (servings / r.serves)
    }

    private fun matches(name: String, key: String): Boolean {
        if (name.equals(key, true)) return true
        val f = k.find(name)
        return f != null && f == k.find(key)
    }

    /** Grams of [f] in [a]; throws when the food has no such unit. */
    private fun grams(f: Food, a: Amount): Double = when (a.unit) {
        "g" -> a.value
        "ml" -> f.units.firstOrNull { it.name == "ml" }?.let { a.value * it.grams }
            ?: if (f.name.equals("water", true)) a.value else throw NotCounted("${f.name} has no ml unit (- ml 1.03g)")
        null -> f.units.firstOrNull()?.let { a.value * it.grams } ?: throw NotCounted("${f.name} has no unit for a bare count (- piece 50g)")
        else -> f.units.firstOrNull { it.name == a.unit || it.name == a.unit.removeSuffix("s") }?.let { a.value * it.grams }
            ?: throw NotCounted("${f.name} has no unit ${a.unit}")
    }

    private fun food(f: Food, a: Amount, cooked: Boolean): Contribution {
        val factor: Double
        var weight: Double
        if (f.per.unit == null) {
            // a dose (supplement): counted by number, adds no weight
            if (a.unit != null) throw NotCounted("${f.name} is counted in doses: @1")
            factor = a.value / f.per.value
            weight = 0.0
        } else {
            var g = grams(f, a)
            if (cooked) g = g * 100 / (f.cooked ?: throw NotCounted("${f.name} has no cooked value"))
            weight = g
            factor = when (f.per.unit) {
                "g" -> g / f.per.value
                else -> (f.units.firstOrNull { it.name == "ml" }?.let { g / it.grams } ?: if (f.name.equals("water", true)) g else
                    throw NotCounted("${f.name} has values per ml but no ml unit")) / f.per.value
            }
        }
        val values = f.values.mapValues { it.value * factor }.toMutableMap()
        fillEnergy(values)
        val water = values["water"] ?: 0.0
        weight = (weight - water).coerceAtLeast(0.0)
        val borrowed = borrow(f, factor, values)
        return Contribution(values, weight, values.keys.associateWith { weight }, borrowed.associateWith { weight })
    }

    /** `like`: nutrients this food lacks, averaged over the foods named; never energy or macros. Returns the keys borrowed. */
    private fun borrow(f: Food, factor: Double, values: MutableMap<String, Double>): Set<String> {
        if (f.like.isEmpty() || f.per.unit != "g") return emptySet()
        val likes = f.like.mapNotNull { k.food(it) }.filter { it.per.unit == "g" && it != f }
        if (likes.isEmpty()) return emptySet()
        val out = mutableSetOf<String>()
        for (n in Nutrients.all.map { it.key }) {
            if (n in values || n in Nutrients.macros) continue
            val have = likes.mapNotNull { l -> l.values[n]?.let { it / l.per.value } }
            if (have.isEmpty()) continue
            values[n] = have.average() * factor * f.per.value
            out += n
        }
        return out
    }

    /** Energy when not given: 4 kcal per g of protein and carbs, 9 of fat, 2 of fiber. */
    private fun fillEnergy(v: MutableMap<String, Double>) {
        if ("kcal" in v) return
        if (listOf("protein", "carbs", "fat").none { it in v }) return
        v["kcal"] = 4 * (v["protein"] ?: 0.0) + 4 * (v["carbs"] ?: 0.0) + 9 * (v["fat"] ?: 0.0) + 2 * (v["fiber"] ?: 0.0)
    }
}
