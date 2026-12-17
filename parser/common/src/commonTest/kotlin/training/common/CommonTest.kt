package training.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommonTest {
    @Test fun days() {
        val d = Day.parse("2026-12-17")!!
        assertEquals(4, d.dayOfWeek)
        assertEquals("2026-12-14", d.weekStart().toString())
        assertEquals(Day(2027, 2, 28), Day(2027, 1, 31).plusMonths(1))
        assertNull(Day.parse("2026-02-30"))
    }

    @Test fun durationsAndNumbers() {
        assertEquals(120.0, parseDuration("2min")!!.seconds)
        assertEquals(90.0, parseDuration("90")!!.seconds)
        assertEquals("2.5", fmtNum(2.5))
        assertEquals("80", fmtNum(80.0))
        assertEquals(6, commentStart("Squat [a // b] // note") - 9)
    }

    @Test fun preambleChecksAreTheCallers() {
        val r = Reporter("f.md")
        val seen = mutableListOf<String>()
        val y = parseYaml(listOf("a: 1", "tags: [x, y]", "items:", "  - one", "listed: no"), 2, r, setOf("listed")) { k, item, _, _ -> seen += "$k=$item" }
        assertEquals("1", y["a"])
        assertEquals(listOf("x", "y"), y.list("tags"))
        assertEquals(listOf("one"), y.list("items"))
        assertEquals(listOf("tags=x", "tags=y", "items=one"), seen)
        assertEquals(listOf(6), r.diagnostics.map { it.line }, "a listKeys field written as plain text")
        assertTrue(isIgnored("---\nignore: yes\n---\n"))
        assertTrue(isIgnoredPath("logs/Ignore/a.md"))
    }

    @Test fun bodyLog() {
        val p = parseBodyLog("# bw waist\n1217 80.5 -\n1218 80 82", "body/bw-2026.md", 2026)
        assertEquals(emptyList(), p.diagnostics)
        assertEquals(80.5, bodyweight(p.value, Day(2026, 12, 17)))
        assertEquals(listOf("bw", "waist"), bodySeries(p.value).map { it.name })
    }
}
