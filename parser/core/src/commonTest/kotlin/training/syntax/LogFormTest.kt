package training.syntax

import kotlin.test.*

class LogFormTest {
    private val log = """
        # 2026-12-13 Lower B r2min pdouble
        A. Deadlift @ 3x5 r3min #back j2.5 [@152.5] // keep the bar close

        B. Leg extension @ 1xmyo12(r15s) #quads [@57.5 12+5+3]

        C. Plank 3x45s []
        D. Pull-up @bw+10 ?x5 [@bw+10 5,5 hold #pain/elbow]
    """.trimIndent()

    @Test fun formReadsLines() {
        val s = logForm(log, "logs/x.md").single()
        assertEquals("2026-12-13 Lower B", s.title)
        val (a, b, c, d) = s.lines
        assertEquals(listOf(2, 3, true, "152.5"), listOf(a.line, a.count, a.weighted, a.load))
        assertEquals(listOf("5", "5", "5"), a.quick)
        assertEquals(listOf("", "", ""), a.values)
        assertEquals(listOf("12+5+3"), b.values)
        assertFalse(b.numeric)
        assertFalse(c.weighted)
        assertEquals(listOf("45s", "45s", "45s"), c.quick)
        assertTrue(d.open)
        assertEquals(listOf("5", "5"), d.values)
        assertEquals("bw+10", d.load)
    }

    @Test fun fillReplacesOnlyTheBracket() {
        val lines = log.lines()
        assertEquals("A. Deadlift @ 3x5 r3min #back j2.5 [@155 5,5,-] // keep the bar close", fillLine(lines[1], "155", listOf("5", "5", "")))
        assertEquals("A. Deadlift @ 3x5 r3min #back j2.5 [@155 5,-,4] // keep the bar close", fillLine(lines[1], "155", listOf("5", "", "4")))
        assertEquals("A. Deadlift @ 3x5 r3min #back j2.5 [@152.5 -,-,-] // keep the bar close", fillLine(lines[1], "152.5", listOf("", "", "")))
        assertEquals("C. Plank 3x45s [45s,45s,40s]", fillLine(lines[5], "", listOf("45s", "45s", "40s")))
        assertEquals("D. Pull-up @bw+10 ?x5 [@bw+10 5,5,4 hold #pain/elbow]", fillLine(lines[6], "bw+10", listOf("5", "5", "4")))
        assertNull(fillLine(lines[1], "155", listOf("five", "", "")))
    }
}
