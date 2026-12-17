package training.syntax

import training.common.*

/** A calendar period: one bar (or column) of volume, or the unit of a volume range. Weeks start on Monday. */
enum class VolumePeriod(val key: String, val one: String, val many: String, val adjective: String) {
    DAY("day", "day", "days", "Daily"),
    WEEK("week", "week", "weeks", "Weekly"),
    MONTH("month", "month", "months", "Monthly");

    /** First day of the period [d] is in. */
    fun start(d: Day): Day = when (this) {
        DAY -> d
        WEEK -> d.weekStart()
        MONTH -> d.monthStart()
    }

    fun plus(d: Day, n: Long): Day = when (this) {
        DAY -> d.plusDays(n)
        WEEK -> d.plusDays(7 * n)
        MONTH -> d.plusMonths(n)
    }

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } ?: WEEK }
}

/** The number given for each muscle: the latest period, the average per period, or the total of the range. */
enum class VolumeNumber(val key: String) {
    LATEST("latest"), AVERAGE("average"), TOTAL("total");

    fun of(counts: List<Int>): Double = when (this) {
        LATEST -> counts.lastOrNull()?.toDouble() ?: 0.0
        TOTAL -> counts.sum().toDouble()
        AVERAGE -> if (counts.isEmpty()) 0.0 else kotlin.math.round(counts.sum() * 10.0 / counts.size) / 10
    }

    /** "this week's", "the average per week", "the total of the range": as in "The number is …". */
    fun describe(period: VolumePeriod, latestIsNow: Boolean): String = when (this) {
        LATEST -> if (latestIsNow) "this ${period.one}'s" else "the last ${period.one}'s of the range"
        AVERAGE -> "the average per ${period.one}"
        TOTAL -> "the total of the range"
    }

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } ?: LATEST }
}

/**
 * What a volume view counts: a bar per [period] over the last [length] [unit]s (0: since the first log),
 * each muscle with its [number]. Ranges follow the calendar: "8 weeks" is this week and the 7 before it,
 * "6 months" this month and the 5 before, so every bar is a whole period. The app and the Obsidian plugin share this.
 */
data class VolumeRange(val period: VolumePeriod, val length: Int, val unit: VolumePeriod, val number: VolumeNumber) {

    /** First days of the periods of the range ending [end], oldest first; [first] (the first log) for "all". At most 1000, the newest. */
    fun periods(end: Day, first: Day?): List<Day> {
        val from = if (length <= 0) first ?: end else unit.plus(unit.start(end), -(length - 1).toLong())
        val stop = period.start(minOf(from, end))
        val out = mutableListOf<Day>()
        var d = period.start(end)
        while (d >= stop && out.size < 1000) { out += d; d = period.plus(d, -1) }
        return out.asReversed()
    }

    /** The last day of the range [n] ranges after the one ending [end]; whole periods, so months do not drift. */
    fun shiftEnd(end: Day, n: Long): Day =
        if (length <= 0) end else unit.plus(unit.plus(unit.start(end), n * length), 1).plusDays(-1)

    /** "Weekly · last 8 weeks", "Monthly · since the first log". */
    fun describe(): String = "${period.adjective} · " +
        if (length <= 0) "since the first log" else "last $length ${if (length == 1) unit.one else unit.many}"

    companion object { val DEFAULT = VolumeRange(VolumePeriod.WEEK, 8, VolumePeriod.WEEK, VolumeNumber.LATEST) }
}

/** One muscle's working sets per period of a [VolumeTable]; [easy]: its `nocount` sets, in an all-sets table. */
data class VolumeRow(val tag: String, val counts: List<Int>, val easy: List<Int> = emptyList()) {
    /** Hard plus `nocount` sets per period. */
    val totals: List<Int> get() = if (easy.isEmpty()) counts else counts.zip(easy) { a, b -> a + b }
}

/** Working sets per muscle for the periods of a range; rows sorted by the latest period, then the total. */
data class VolumeTable(val periods: List<Day>, val rows: List<VolumeRow>, val untagged: List<Pair<String, Int>>)

/**
 * [all]: `volume(ws, range.period::start)` by period start, when the caller keeps it between calls.
 * [withEasy]: all sets, the `nocount` ones in each row's [VolumeRow.easy]; otherwise hard sets only.
 */
fun volumeTable(ws: Workspace, range: VolumeRange, end: Day, all: Map<Day, WeekVolume>? = null, withEasy: Boolean = false): VolumeTable {
    val byPeriod = all ?: volume(ws) { range.period.start(it) }.associateBy { it.week }
    val periods = range.periods(end, ws.sessions.firstOrNull()?.date)
    val tags = periods.flatMap { (byPeriod[it]?.sets?.keys ?: emptySet()) + (if (withEasy) byPeriod[it]?.easy?.keys ?: emptySet() else emptySet()) }.toSet()
    val rows = tags.map { t ->
        VolumeRow(t, periods.map { byPeriod[it]?.sets?.get(t) ?: 0 }, if (withEasy) periods.map { byPeriod[it]?.easy?.get(t) ?: 0 } else emptyList())
    }.sortedWith(compareByDescending<VolumeRow> { it.totals.last() }.thenByDescending { it.totals.sum() })
    val untagged = periods.flatMap { (byPeriod[it]?.untagged?.entries ?: emptySet()) + (if (withEasy) byPeriod[it]?.easyUntagged?.entries ?: emptySet() else emptySet()) }
        .groupBy({ it.key }, { it.value }).map { it.key to it.value.sum() }.sortedByDescending { it.second }
    return VolumeTable(periods, rows, untagged)
}
