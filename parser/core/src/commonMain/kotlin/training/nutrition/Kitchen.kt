package training.nutrition

import training.syntax.Day
import training.syntax.Diagnostic
import training.syntax.Severity
import training.syntax.isIgnored

/**
 * Every nutrition file, parsed, with names resolved (spec: Food line, case never matters).
 * [files] maps paths relative to the nutrition folder (`foods/quark.md`, `logs/2026-12-17.md`,
 * `pantry.md`) to their text. A folder named `ignore` and files with `ignore: true` are skipped.
 */
class Kitchen(files: Map<String, String>) {
    val foods = mutableListOf<Food>()
    val recipes = mutableListOf<Recipe>()
    /** Days in date order; blocks with the same date are joined into one day. */
    val days: List<FoodDay>
    val pantry = mutableListOf<ListItem>()
    val shopping = mutableListOf<ListItem>()
    val diagnostics = mutableListOf<Diagnostic>()

    /** Name or alias (lowercase) -> matches, by level: 0 = foods/, 1 = recipes/, 2 = subfolders of foods/. */
    private val index = mutableMapOf<String, MutableList<Pair<Int, Any>>>()

    init {
        val blocks = mutableListOf<FoodDay>()
        for ((path, text) in files.entries.sortedBy { it.key }.map { it.key to it.value }) {
            if (!path.endsWith(".md") || path.split('/').dropLast(1).any { it.equals("ignore", true) } || isIgnored(text)) continue
            when {
                path.startsWith("foods/") -> parseFood(text, path).let { p ->
                    diagnostics += p.diagnostics; foods += p.value
                    add(p.value.name, p.value.aliases, if (path.count { it == '/' } == 1) 0 else 2, p.value)
                }
                path.startsWith("recipes/") -> parseRecipe(text, path).let { p ->
                    diagnostics += p.diagnostics; recipes += p.value
                    add(p.value.name, p.value.aliases, 1, p.value)
                }
                path.startsWith("logs/") -> parseFoodLog(text, path).let { p -> diagnostics += p.diagnostics; blocks += p.value }
                path == "pantry.md" -> parseItemList(text, path).let { p -> diagnostics += p.diagnostics; pantry += p.value }
                path == "shopping.md" -> parseItemList(text, path).let { p -> diagnostics += p.diagnostics; shopping += p.value }
            }
        }
        days = blocks.groupBy { it.date }.entries.sortedBy { it.key }.map { (_, bs) ->
            bs.first().copy(
                partial = bs.any { it.partial },
                tags = bs.flatMap { it.tags }.distinct(),
                settings = bs.fold(linkedMapOf()) { m, b -> m.apply { putAll(b.settings) } },
                lines = bs.flatMap { it.lines },
            )
        }
        // two files answering to one name at the same level
        for ((name, hits) in index) {
            val top = hits.minOf { it.first }
            val same = hits.filter { it.first == top }.map { fileOf(it.second) }.distinct()
            if (same.size > 1) diagnostics += Diagnostic(same.first(), 1, "\"$name\" names ${same.size} files: ${same.joinToString(", ")}")
        }
        checkLines()
    }

    private fun fileOf(x: Any) = when (x) { is Food -> x.file; is Recipe -> x.file; else -> "" }

    private fun add(name: String, aliases: List<String>, level: Int, item: Any) {
        for (n in (listOf(name) + aliases).map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()) {
            index.getOrPut(n) { mutableListOf() } += level to item
        }
    }

    /** The food or recipe a name means, or null when there is none. */
    fun find(name: String): Any? {
        val hits = index[name.trim().lowercase()] ?: return null
        val top = hits.minOf { it.first }
        return hits.first { it.first == top }.second
    }

    fun food(name: String) = find(name) as? Food
    fun recipe(name: String) = find(name) as? Recipe

    /** Foods tagged [tag], for recipe slots. */
    fun tagged(tag: String) = foods.filter { f -> f.tags.any { it.equals(tag, true) } }

    fun day(date: Day) = days.firstOrNull { it.date == date }

    /**
     * The usual amount of a food: the last one logged before [date] (spec: Amounts, bare `@`).
     */
    fun usualAmount(name: String, date: Day): Amount? {
        val key = find(name) ?: name.lowercase()
        for (d in days.asReversed()) {
            if (d.date >= date) continue
            for (l in d.lines.asReversed()) {
                val eaten = eatenAs(l) ?: continue
                if ((find(eaten.first) ?: eaten.first.lowercase()) == key && eaten.second != null) return eaten.second
            }
        }
        return null
    }

    /** Unknown names in logs are kept and listed as not counted; in recipes they are warnings. */
    private fun checkLines() {
        for (rec in recipes) for (l in rec.ingredients) {
            if (l.name.isNotEmpty() && find(l.name) == null && !l.optional)
                diagnostics += Diagnostic(rec.file, l.line, "unknown food: ${l.name}", Severity.WARNING)
            if (l.slot != null && tagged(l.slot).isEmpty())
                diagnostics += Diagnostic(rec.file, l.line, "no food is tagged #${l.slot}", Severity.WARNING)
        }
        for (d in days) for (l in d.lines) {
            val name = eatenAs(l)?.first ?: continue
            if (find(name) == null && l.values.isEmpty() && l.parts.isEmpty())
                diagnostics += Diagnostic(d.file, l.line, "unknown food, not counted: $name", Severity.WARNING)
            if (l.parts.isEmpty() && find(name) is Recipe)
                diagnostics += Diagnostic(d.file, l.line, "recipe without its ingredients below it: the current recipe is used", Severity.WARNING)
        }
    }

    companion object {
        /** (name, amount) as eaten, or null when the line was not eaten (planned or skipped). */
        fun eatenAs(l: FoodLine): Pair<String, Amount?>? = when (val o = l.outcome) {
            null -> l.name to l.amount
            Outcome.Planned, Outcome.Skipped -> null
            is Outcome.Eaten -> (o.substitute ?: l.name) to (o.amount ?: l.amount)
        }
    }
}

fun Kitchen.errors() = diagnostics.filter { it.severity == Severity.ERROR }
