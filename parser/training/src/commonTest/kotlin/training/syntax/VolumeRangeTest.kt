package training.syntax

import training.common.*

import kotlin.test.Test
import kotlin.test.assertEquals

class VolumeRangeTest {
    private fun d(s: String) = Day.parse(s)!!

    @Test fun monthsAddAndClip() {
        assertEquals(d("2026-04-30"), d("2026-03-31").plusMonths(1))
        assertEquals(d("2025-12-15"), d("2026-01-15").plusMonths(-1))
        assertEquals(d("2024-02-29"), d("2023-12-31").plusMonths(2))
    }

    @Test fun calendarRangesHaveWholePeriods() {
        val wed = d("2026-12-16")
        val weeks = VolumeRange(VolumePeriod.WEEK, 8, VolumePeriod.WEEK, VolumeNumber.LATEST).periods(wed, null)
        assertEquals(8, weeks.size)
        assertEquals(d("2026-12-14"), weeks.last())
        val months = VolumeRange(VolumePeriod.MONTH, 6, VolumePeriod.MONTH, VolumeNumber.LATEST).periods(d("2026-12-13"), null)
        assertEquals(listOf(d("2026-07-01"), d("2026-08-01"), d("2026-09-01"), d("2026-10-01"), d("2026-11-01"), d("2026-12-01")), months)
        // daily bars over 4 weeks: the 3 weeks before this one, then this week up to the end day
        assertEquals(21 + 3, VolumeRange(VolumePeriod.DAY, 4, VolumePeriod.WEEK, VolumeNumber.LATEST).periods(wed, null).size)
        // all: from the first log
        assertEquals(3, VolumeRange(VolumePeriod.MONTH, 0, VolumePeriod.MONTH, VolumeNumber.LATEST).periods(d("2026-12-13"), d("2026-10-20")).size)
    }

    @Test fun shiftingDoesNotDrift() {
        val r = VolumeRange(VolumePeriod.WEEK, 1, VolumePeriod.MONTH, VolumeNumber.LATEST)
        val back = r.shiftEnd(d("2026-03-31"), -1)
        assertEquals(d("2026-02-28"), back)
        assertEquals(d("2026-03-31"), r.shiftEnd(back, 1))
    }

    @Test fun tableAndNumbers() {
        val log = "# 2026-12-01 A\nRow 3x10 #back [10,10,10]\n\n# 2026-12-09 A\nRow 3x10 #back [10,10,10]\nCurl 2x10 [10,10]\n"
        val ws = Workspace.load(mapOf("logs/l.md" to log))
        val t = volumeTable(ws, VolumeRange(VolumePeriod.WEEK, 3, VolumePeriod.WEEK, VolumeNumber.TOTAL), d("2026-12-13"))
        assertEquals(listOf(VolumeRow("back", listOf(0, 3, 3))), t.rows)
        assertEquals(listOf("Curl" to 2), t.untagged)
        assertEquals(6.0, VolumeNumber.TOTAL.of(t.rows[0].counts))
        assertEquals(2.0, VolumeNumber.AVERAGE.of(t.rows[0].counts))
        assertEquals(3.0, VolumeNumber.LATEST.of(t.rows[0].counts))
    }
}
