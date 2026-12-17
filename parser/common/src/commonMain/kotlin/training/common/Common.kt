package training.common

import kotlin.math.round

// Shared by every parser: the parsers never throw on bad input; they keep what they can and report Diagnostics.

enum class Severity { ERROR, WARNING }

data class Diagnostic(val file: String, val line: Int, val message: String, val severity: Severity = Severity.ERROR) {
    override fun toString() = "$file:$line: ${severity.name.lowercase()}: $message"
}

/** Durations are kept in seconds. */
data class Duration(val seconds: Double)

data class Parsed<T>(val value: T, val diagnostics: List<Diagnostic>)

/** Collects diagnostics for one file. */
class Reporter(val file: String) {
    val diagnostics = mutableListOf<Diagnostic>()
    fun error(line: Int, msg: String) { diagnostics += Diagnostic(file, line, msg) }
    fun warn(line: Int, msg: String) { diagnostics += Diagnostic(file, line, msg, Severity.WARNING) }
}

/** A plain decimal number: `80`, `2.5`. */
val NUM = """\d+(?:\.\d+)?"""

/** `90`, `90s`, `90sec`, `2min`, `1h`; a bare number is seconds. */
fun parseDuration(s: String): Duration? {
    val m = Regex("""^($NUM)(s|sec|min|h)?$""").matchEntire(s.lowercase()) ?: return null
    val v = m.groupValues[1].toDouble()
    return Duration(
        when (m.groupValues[2]) {
            "min" -> v * 60
            "h" -> v * 3600
            else -> v
        }
    )
}

/** Index of the first `//` that is not inside `[ ]`, or -1. */
fun commentStart(s: String): Int {
    var depth = 0
    var i = 0
    while (i < s.length - 1) {
        when (s[i]) {
            '[' -> depth++
            ']' -> if (depth > 0) depth--
            '/' -> if (depth == 0 && s[i + 1] == '/') return i
        }
        i++
    }
    return -1
}

/** A number as written in files: no `.0`, at most two decimals. */
fun fmtNum(v: Double) = if (v == v.toLong().toDouble()) v.toLong().toString() else ((round(v * 100) / 100).toString())

/** The lines of a file's text, whatever its line endings. */
fun textLines(text: String) = text.replace("\r\n", "\n").split('\n')
