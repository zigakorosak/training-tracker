package training.syntax

import training.common.*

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

    @Test fun fillLogReadsLinesInTheirFile() {
        val text = "# 2026-12-13 A\r\nC. Power clean @70 6x2 e1min [@70]\r\nC. Burpee x8 []\r\n"
        val r = fillLog(text, "logs/x.md", listOf(LineEdit(2, "Power clean", "70", List(6) { "2" }), LineEdit(3, "Burpee", "", listOf("8", "8", "", "", "", ""))))
        assertNull(r.error)
        assertEquals("# 2026-12-13 A\r\nC. Power clean @70 6x2 e1min [@70 2,2,2,2,2,2]\r\nC. Burpee x8 [8,8,-,-,-,-]\r\n", r.text)
        // the file changed under the form: a line was added above
        val moved = fillLog("# 2026-12-13 A\nWarm-up 1x5 []\nC. Power clean @70 6x2 [@70]\n", "logs/x.md", listOf(LineEdit(2, "Power clean", "70", listOf("2"))))
        assertNull(moved.text)
        assertNotNull(moved.error)
        assertNotNull(fillLog(text, "logs/x.md", listOf(LineEdit(3, "Burpee", "", listOf("eight")))).error)
    }

    @Test fun askedJumpOnlyWhenProgressionNeedsOne() {
        val prog = "---\nprogram: P\n---\n## B\n### A\nCurl @ 2x10 p2\nRow @rpe8 3x8\n"
        val ws = Workspace.load(mapOf("programs/p.md" to prog, "logs/l.md" to "# 2026-01-01 A\nCurl @ 2x10 p2 [@15 10,10]\nRow @rpe8 3x8 [@50 8,8,8]\n"))
        val n = Resolver(ws, ws.programs.single()).next(Day.parse("2026-01-03")!!)
        val curl = n.lines.first { it.name == "Curl" }.load as ResolvedLoad.Choose
        assertTrue(curl.askJump); assertEquals(2, curl.jumpsPerStep)
        assertFalse((n.lines.first { it.name == "Row" }.load as ResolvedLoad.Choose).askJump)
    }
}
