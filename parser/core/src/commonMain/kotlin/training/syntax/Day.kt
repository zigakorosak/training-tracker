package training.syntax

/** Calendar date without time zone; kept dependency-free so it works on every target. */
data class Day(val year: Int, val month: Int, val day: Int) : Comparable<Day> {
    val epochDay: Long
        get() {
            val y = (if (month <= 2) year - 1 else year).toLong()
            val era = (if (y >= 0) y else y - 399) / 400
            val yoe = y - era * 400
            val mp = (month + 9) % 12
            val doy = (153 * mp + 2) / 5 + day - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            return era * 146097 + doe - 719468
        }

    /** 1 = Monday … 7 = Sunday. */
    val dayOfWeek: Int get() = ((epochDay + 3).mod(7L) + 1).toInt()

    fun plusDays(n: Long) = fromEpochDay(epochDay + n)

    /** Monday of this date's week. */
    fun weekStart() = plusDays(-(dayOfWeek - 1).toLong())

    /** First day of this date's month. */
    fun monthStart() = Day(year, month, 1)

    /** [n] calendar months on; the day is cut to the month's last day when it has fewer (31 Mar + 1 = 30 Apr). */
    fun plusMonths(n: Long): Day {
        val total = year * 12L + (month - 1) + n
        val y = Math.floorDiv(total, 12L).toInt()
        val m = (total - y * 12L).toInt() + 1
        val last = Day(if (m == 12) y + 1 else y, if (m == 12) 1 else m + 1, 1).plusDays(-1).day
        return Day(y, m, minOf(day, last))
    }

    override fun compareTo(other: Day) = epochDay.compareTo(other.epochDay)

    override fun toString() =
        "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"

    companion object {
        private val re = Regex("""(\d{4})-(\d{2})-(\d{2})""")

        fun parse(s: String): Day? {
            val m = re.matchEntire(s) ?: return null
            val (y, mo, d) = m.destructured
            val day = Day(y.toInt(), mo.toInt(), d.toInt())
            if (day.month !in 1..12 || day.day !in 1..31) return null
            return if (fromEpochDay(day.epochDay) == day) day else null
        }

        fun fromEpochDay(e: Long): Day {
            val z = e + 719468
            val era = (if (z >= 0) z else z - 146096) / 146097
            val doe = z - era * 146097
            val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
            val y = yoe + era * 400
            val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            val mp = (5 * doy + 2) / 153
            val d = doy - (153 * mp + 2) / 5 + 1
            val m = if (mp < 10) mp + 3 else mp - 9
            return Day((if (m <= 2) y + 1 else y).toInt(), m.toInt(), d.toInt())
        }
    }
}

private object Math {
    fun floorMod(a: Long, b: Long): Long = ((a % b) + b) % b
    fun floorDiv(a: Long, b: Long): Long = (a - floorMod(a, b)) / b
}
