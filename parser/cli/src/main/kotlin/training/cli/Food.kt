package training.cli

import training.nutrition.*
import training.syntax.Day
import training.syntax.Severity
import java.io.File
import kotlin.system.exitProcess

internal const val FOOD_USAGE = """  food check            parse every nutrition file and list errors and warnings
  food day [YYYY-MM-DD] totals for one day, with coverage (default: the last logged day)
  food avg [DAYS]       average per complete day over the last DAYS logged days' range (default 7)
      nutrition files are read from DIR/nutrition/ when it exists, else from DIR
"""

/** Every nutrition file under [root], keyed by path relative to it. */
fun readNutrition(root: File): Map<String, String> = buildMap {
    for (sub in listOf("foods", "recipes", "logs")) {
        val d = root.resolve(sub)
        d.walkTopDown().filter { it.isFile && it.name.endsWith(".md") }.forEach { put("$sub/" + it.relativeTo(d).invariantSeparatorsPath, it.readText()) }
    }
    for (f in listOf("pantry.md", "shopping.md")) root.resolve(f).takeIf { it.isFile }?.let { put(f, it.readText()) }
}

fun food(dir: File, args: List<String>) {
    val root = dir.resolve("nutrition").takeIf { it.isDirectory } ?: dir
    val k = Kitchen(readNutrition(root))
    when (args.firstOrNull()) {
        "check" -> {
            k.diagnostics.forEach { println(it) }
            val e = k.diagnostics.count { it.severity == Severity.ERROR }
            println("${k.days.size} days, ${k.foods.size} foods, ${k.recipes.size} recipes; $e errors, ${k.diagnostics.size - e} warnings")
            exitProcess(if (e > 0) 1 else 0)
        }
        "day" -> {
            val date = args.getOrNull(1)?.let { Day.parse(it) ?: run { System.err.println("bad date"); exitProcess(2) } }
                ?: k.days.lastOrNull()?.date ?: run { println("no days logged"); return }
            val t = Totals(k).day(date) ?: run { println("$date: nothing logged"); return }
            println("$date" + (if (t.day.partial) " (partial)" else ""))
            printTotal(t.total)
            if (t.notCounted.isNotEmpty()) {
                println("\nNot counted:")
                t.notCounted.forEach { println("  ${t.day.file}:${it.line.line} ${it.line.name.ifEmpty { "(values)" }}: ${it.problem}") }
            }
        }
        "avg" -> {
            val n = args.getOrNull(1)?.toIntOrNull() ?: 7
            val to = k.days.lastOrNull()?.date ?: run { println("no days logged"); return }
            val from = to.plusDays(-(n - 1).toLong())
            val (avg, days) = Totals(k).average(from, to)
            println("$from to $to: $n-day average, $days complete day${if (days == 1) "" else "s"} logged")
            if (days > 0) printTotal(avg)
        }
        else -> { System.err.print(FOOD_USAGE); exitProcess(2) }
    }
}

private fun num(v: Double) = when {
    v >= 100 -> "%.0f".format(v)
    v >= 10 -> "%.1f".format(v)
    else -> "%.2f".format(v)
}

private fun printTotal(c: Contribution) {
    val kcal = c.values["kcal"]
    println("Energy ${kcal?.let { "%.0f".format(it) } ?: "-"} kcal" + if (c.estimatedKcal > 0) " (${"%.0f".format(c.estimatedKcal)} estimated)" else "")
    println("%-26s %10s %8s %6s %9s".format("", "amount", "ref", "% ref", "covered"))
    for (n in Nutrients.all.drop(1)) {
        val v = c.values[n.key]
        val cov = c.coverage(n.key)
        val bor = c.borrowedShare(n.key)?.takeIf { it > 0 }
        val amount = v?.let { num(it) + " " + n.unit } ?: "not measured"
        val ref = n.reference?.let { num(it) } ?: ""
        val pct = if (v != null && n.reference != null) "%.0f%%".format(100 * v / n.reference!!) else ""
        val covered = cov?.let { "%.0f%%".format(100 * it) + (bor?.let { b -> " (%.0f%% borrowed)".format(100 * b) } ?: "") } ?: ""
        println("%-26s %10s %8s %6s %9s".format(n.label, amount, ref, pct, covered))
    }
}
